package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.sp

/** A–Z strip on the drawer's edge: touch or drag to jump to the apps that start with a letter. */
@SuppressLint("ViewConstructor")
class AlphaIndexView(context: Context) : View(context) {

    /** Called with the letter under the finger, or null when the finger lifts. */
    var onLetter: ((Char?) -> Unit)? = null
    var color = 0xFFFFFFFF.toInt()
        set(value) {
            field = value
            invalidate()
        }
    /** Raw screen Y of the finger while it touches the strip, NaN otherwise (the drawer ripples its apps with it). */
    var onFinger: ((Float) -> Unit)? = null
    private var active = -1
    private var fingerY = Float.NaN
    /** 0 = at rest, 1 = finger down: how strongly the letters bulge out. */
    private var bulge = 0f
    private var bulgeAnim: android.animation.ValueAnimator? = null

    private fun bulgeTo(target: Float) {
        bulgeAnim?.cancel()
        bulgeAnim = android.animation.ValueAnimator.ofFloat(bulge, target).apply {
            duration = if (target > bulge) 240L else 320L
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { bulge = it.animatedValue as Float; invalidate() }
            start()
        }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Fonts.sans(650)
        textSize = context.sp(10f)
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val step = height / LETTERS.length.toFloat()
        val fm = paint.fontMetrics
        val base = context.sp(10f)
        val reach = step * 3.6f
        for (i in LETTERS.indices) {
            val cy = step * (i + 0.5f)
            // A bell around the finger: letters near it swell and slide out to the left, like a wave.
            var w = 0f
            if (!fingerY.isNaN() && bulge > 0f) {
                val d = kotlin.math.abs(cy - fingerY) / reach
                if (d < 1f) { val k = 1f - d; w = k * k * (3f - 2f * k) * bulge }
            }
            paint.color = color
            paint.alpha = (150 + 105 * w).toInt().coerceAtMost(255)
            paint.isFakeBoldText = i == active
            paint.textSize = base * (1f + 0.9f * w)
            val fm2 = paint.fontMetrics
            canvas.drawText(LETTERS[i].toString(), width / 2f - context.dp(34f) * w, cy - (fm2.ascent + fm2.descent) / 2f, paint)
        }
        paint.textSize = base
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                // The drawer closes on a downward drag at its top; here the drag belongs to the strip.
                parent?.requestDisallowInterceptTouchEvent(true)
                val i = (event.y / height * LETTERS.length).toInt().coerceIn(0, LETTERS.length - 1)
                fingerY = event.y.coerceIn(0f, height.toFloat())
                if (bulge < 1f && bulgeAnim?.isRunning != true) bulgeTo(1f)
                onFinger?.invoke(event.rawY)
                invalidate()
                if (i != active) {
                    active = i
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    onLetter?.invoke(LETTERS[i])
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                active = -1
                bulgeTo(0f)
                onFinger?.invoke(Float.NaN)
                onLetter?.invoke(null)
                invalidate()
            }
        }
        return true
    }

    companion object {
        const val LETTERS = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"

        /** The strip letter an app label files under. */
        fun letterOf(label: CharSequence): Char {
            val c = label.firstOrNull { !it.isWhitespace() }?.uppercaseChar() ?: return '#'
            return if (c in 'A'..'Z') c else '#'
        }
    }
}
