package io.github.potato573.aura.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import io.github.potato573.aura.anim.Motion
import io.github.potato573.aura.util.dp

/**
 * Shown over the home screen while the first app list is still being read. A white drop of
 * liquid splits into several that swirl and pull back together. It fades in
 * only after a short grace period, so a fast start never flashes it.
 */
class LoadingOverlay(context: Context, private val message: String) : View(context) {

    private val label = message.trimEnd('…', '.', ' ')
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.LEFT
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
        setShadowLayer(dp(3f), 0f, dp(1f), 0x66000000)
    }
    private var phase = 0f
    private var shown = 0f
    private var leaving = 0f
    private var finished = false

    private val loop = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    init {
        isClickable = true
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private companion object {
        const val DOTS = 40
        const val GOLDEN = 2.3999632f // 137.5 degrees in radians
    }

    /** Eases out past the end and settles back: the bloom overshoots a little. */
    private fun easeOutBack(u: Float): Float {
        val c1 = 1.4f
        val c3 = c1 + 1f
        val k = u - 1f
        return 1f + c3 * k * k * k + c1 * k * k
    }

    private fun tempo(ms: Long) = (ms / Motion.speed.coerceIn(0.4f, 2.5f)).toLong()

    /** Starts the wave; the overlay becomes visible after [grace] ms. */
    fun begin(grace: Long = 280L) {
        loop.start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = grace
            duration = tempo(260)
            addUpdateListener { if (!finished) { shown = it.animatedValue as Float; invalidate() } }
        }.start()
    }

    /** True once the overlay is clearly visible (so leaving it deserves an animation). */
    val isVisibleToUser: Boolean get() = shown > 0.15f

    /** Removes the overlay. [onReveal] runs when the tiles start to leave (play the home entry then). */
    fun finish(onReveal: () -> Unit, onGone: () -> Unit) {
        if (finished) return
        finished = true
        if (!isVisibleToUser) {
            loop.cancel()
            onReveal(); onGone()
            return
        }
        onReveal()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = tempo(380)
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { leaving = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { loop.cancel(); onGone() }
            })
        }.start()
    }

    override fun onDetachedFromWindow() {
        loop.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val fade = shown * (1f - leaving)
        if (fade <= 0.01f) return
        // A soft dark veil keeps the white dots readable over any wallpaper.
        c.drawColor(((fade * 0.38f * 255).toInt() shl 24))
        val cx = width / 2f
        val cy = height * 0.42f
        val reach = dp(34f)
        DotSpiral.draw(c, tile, cx, cy, reach * (1f + 0.9f * leaving), phase, fade, dp(1f))
        val dots = ".".repeat(((phase * 6f).toInt() % 3) + 1)
        text.color = 0xFFFFFFFF.toInt()
        text.alpha = (fade * 0.9f * 255).toInt()
        c.drawText(label + dots, cx - text.measureText("$label...") / 2f, cy + reach + dp(34f), text)
    }
}

/**
 * Liquid loading mark, shared by the start-up overlay and the spinners inside the app: one white
 * drop of liquid that stretches out into several, which swirl around and pull back together.
 * Same rhythm as before: a slow beat, then a fast spin through the middle.
 */
object DotSpiral {
    private const val DROPS = 6
    private val path = android.graphics.Path()
    private val one = android.graphics.Path()
    private val neck = android.graphics.Path()
    private val pts = FloatArray(24)

    /** A soft, gently moving closed shape instead of a perfect circle; [t] is in radians and loops with the animation. */
    private fun wobble(out: android.graphics.Path, cx: Float, cy: Float, r: Float, seed: Float, t: Float) {
        val n = 12
        for (i in 0 until n) {
            val a = (2.0 * Math.PI * i / n)
            val rad = r * (1f + 0.10f * Math.sin(2.0 * a + t + seed).toFloat() + 0.06f * Math.sin(3.0 * a - 2.0 * t + seed * 1.7).toFloat())
            pts[2 * i] = cx + rad * Math.cos(a).toFloat()
            pts[2 * i + 1] = cy + rad * Math.sin(a).toFloat()
        }
        out.rewind()
        out.moveTo((pts[0] + pts[2 * (n - 1)]) / 2f, (pts[1] + pts[2 * (n - 1) + 1]) / 2f)
        for (i in 0 until n) {
            val j = (i + 1) % n
            out.quadTo(pts[2 * i], pts[2 * i + 1], (pts[2 * i] + pts[2 * j]) / 2f, (pts[2 * i + 1] + pts[2 * j + 1]) / 2f)
        }
        out.close()
    }

    /** [phase] is 0..1 and loops; [unit] is one dp in pixels (unused: sizes follow [reach]). Drawn white. */
    fun draw(c: Canvas, paint: Paint, cx: Float, cy: Float, reach: Float, phase: Float, alpha: Float, unit: Float) {
        val tau = (2f * Math.PI).toFloat()
        // Each loop lingers slowly at its ends and whips through the middle: a slow beat, then a fast spin.
        val w = phase * phase * phase * (phase * (phase * 6f - 15f) + 10f)
        val spin = w * tau * 1.1f
        val b = 0.5f - 0.5f * kotlin.math.cos(w * tau)
        val sp = b * b * (3f - 2f * b)
        val t = phase * tau
        val core = reach * 0.34f * (1f + 0.22f * (1f - sp))
        val drop = reach * 0.17f * (0.92f + 0.2f * sp)
        val out = reach * 0.80f * sp
        path.rewind()
        wobble(path, cx, cy, core, 0.3f, t)
        for (i in 0 until DROPS) {
            val ang = i * tau / DROPS + spin + (1f - sp) * 0.9f
            val px = cx + out * kotlin.math.cos(ang)
            val py = cy + out * kotlin.math.sin(ang)
            wobble(one, px, py, drop, i * 1.9f, t)
            path.op(one, android.graphics.Path.Op.UNION)
            if (out > 1f) {
                // A strand pulls out of the core toward each drop, thinning as they part, never quite snapping.
                val nx = -kotlin.math.sin(ang)
                val ny = kotlin.math.cos(ang)
                val pinch = minOf(core, drop) * (0.95f - 0.8f * sp)
                val wc = core * 0.8f
                val wp = drop * 0.85f
                val qx = (cx + px) / 2f
                val qy = (cy + py) / 2f
                neck.rewind()
                neck.moveTo(cx + nx * wc, cy + ny * wc)
                neck.quadTo(qx + nx * pinch, qy + ny * pinch, px + nx * wp, py + ny * wp)
                neck.lineTo(px - nx * wp, py - ny * wp)
                neck.quadTo(qx - nx * pinch, qy - ny * pinch, cx - nx * wc, cy - ny * wc)
                neck.close()
                path.op(neck, android.graphics.Path.Op.UNION)
            }
        }
        paint.style = Paint.Style.FILL
        paint.color = ((alpha * 0.92f).coerceIn(0f, 1f) * 255).toInt() shl 24 or 0xFFFFFF
        c.drawPath(path, paint)
    }
}

/** A small stand-in for the system spinner: the same dots, looping quickly. */
class DotSpinner(context: Context, private val sizeDp: Float = 56f) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private val loop = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    override fun onMeasure(w: Int, h: Int) {
        val s = dp(sizeDp).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); loop.start() }
    override fun onDetachedFromWindow() { loop.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        DotSpiral.draw(c, paint, width / 2f, height / 2f, width * 0.46f, phase, 1f, dp(1f) * sizeDp / 56f)
    }
}
