package io.github.potato573.aura.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import io.github.potato573.aura.anim.Motion
import io.github.potato573.aura.util.dp
import kotlin.random.Random

/**
 * "Dust" removal: the icon comes apart into a grid of tiny squares (about 2.5-3 dp) that drift up
 * and to the right, shrinking and fading, starting from the left edge. Drawn by one overlay
 * view from a single snapshot of the icon, so it stays cheap even on slow phones.
 */
object DustEffect {

    /** A picture of [v] as it looks now; null when the system refuses (the caller falls back). */
    private fun snapshot(v: View): Bitmap? {
        if (v.width <= 0 || v.height <= 0) return null
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                // Icons are hardware bitmaps: record them and let the system make a hardware snapshot.
                val p = Picture()
                v.draw(p.beginRecording(v.width, v.height))
                p.endRecording()
                Bitmap.createBitmap(p)
            } else {
                Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Plays the effect for [v] inside [root] (both laid out). Returns false when no snapshot
     * could be made. [onStart] runs once the overlay covers the icon, so the layout can change
     * underneath straight away.
     */
    fun play(root: ViewGroup, v: View, onStart: () -> Unit): Boolean {
        val bmp = snapshot(v) ?: return false
        val loc = IntArray(2)
        val rootLoc = IntArray(2)
        v.getLocationInWindow(loc)
        root.getLocationInWindow(rootLoc)
        val overlay = Overlay(root.context, bmp, (loc[0] - rootLoc[0]).toFloat(), (loc[1] - rootLoc[1]).toFloat())
        root.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        onStart()
        overlay.start { root.removeView(overlay) }
        return true
    }

    private class Overlay(context: Context, private val bmp: Bitmap, private val x0: Float, private val y0: Float) : View(context) {
        private class Bit(
            val src: Rect, val delay: Float, val dur: Float,
            val dx: Float, val dy: Float, val rot: Float,
        )

        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val dst = RectF()
        private val bits = ArrayList<Bit>()
        private var t = 0f
        private val total: Float

        init {
            isClickable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            val size = maxOf(context.dp(2.5f).toInt(), bmp.width / 24)
            val cols = (bmp.width + size - 1) / size
            val rows = (bmp.height + size - 1) / size
            for (r in 0 until rows) for (c in 0 until cols) {
                val src = Rect(c * size, r * size, minOf(bmp.width, (c + 1) * size), minOf(bmp.height, (r + 1) * size))
                if (src.isEmpty) continue
                bits += Bit(
                    src = src,
                    // Left columns go first, so the icon blows away from left to right.
                    delay = c / cols.toFloat() * 420f + Random.nextFloat() * 240f,
                    dur = 800f + Random.nextFloat() * 500f,
                    dx = context.dp(25f + Random.nextFloat() * 70f),
                    dy = -context.dp(25f + Random.nextFloat() * 65f),
                    rot = -50f + Random.nextFloat() * 100f,
                )
            }
            total = bits.maxOfOrNull { it.delay + it.dur } ?: 0f
        }

        fun start(onEnd: () -> Unit) {
            val speed = Motion.speed.coerceIn(0.4f, 2.5f)
            ValueAnimator.ofFloat(0f, total).apply {
                duration = (total / speed).toLong()
                interpolator = LinearInterpolator()
                addUpdateListener { t = it.animatedValue as Float; invalidate() }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) = onEnd()
                })
                start()
            }
        }

        override fun onDraw(c: Canvas) {
            for (b in bits) {
                val p = ((t - b.delay) / b.dur).coerceIn(0f, 1f)
                if (p >= 1f) continue
                // Fast start, gentle end, like a puff of wind.
                val e = 1f - (1f - p) * (1f - p) * (1f - p)
                val cx = x0 + b.src.exactCenterX()
                val cy = y0 + b.src.exactCenterY()
                val s = 1f - 0.85f * e
                c.save()
                c.translate(b.dx * e, b.dy * e)
                c.rotate(b.rot * e, cx, cy)
                c.scale(s, s, cx, cy)
                paint.alpha = ((1f - p) * 255).toInt()
                dst.set(x0 + b.src.left, y0 + b.src.top, x0 + b.src.right, y0 + b.src.bottom)
                c.drawBitmap(bmp, b.src, dst, paint)
                c.restore()
            }
        }
    }
}
