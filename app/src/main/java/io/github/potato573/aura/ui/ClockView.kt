package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import io.github.potato573.aura.model.ClockSizing
import io.github.potato573.aura.model.ClockStyle
import io.github.potato573.aura.model.ClockWords
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Every clock face, drawn on a fixed [W] x [H] design area that is scaled to the view, so
 * the home screen and the picker previews are the same drawing. It redraws once a minute
 * (the system time tick) and only while attached.
 */
@SuppressLint("ViewConstructor")
class ClockView(context: Context) : View(context), Fitted {

    var style = ClockStyle.CLASSIC
        set(value) {
            field = value
            requestLayout()
            refresh()
        }

    /** Left, centre or right across the screen. */
    var align = io.github.potato573.aura.model.ClockAlign.AUTO
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    /** On the home grid: the face is scaled to fill whatever area the grid gives it. */
    override fun fitAspect(): Float = (style.right - style.left) / H

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && !fittedHit(this, fitAspect(), e.x, e.y)) return false
        return super.dispatchTouchEvent(e)
    }

    var embedded = false
        set(value) {
            if (field != value) { field = value; requestLayout(); invalidate() }
        }

    /** Size in percent of the normal clock. */
    var sizePercent = 100
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    /** Fixed time for previews and tests; null follows the system clock. */
    var fixedTime: Long? = null
        set(value) {
            field = value
            refresh()
        }

    private var fg = 0xFFFFFFFF.toInt()
    private var sub = 0xE6FFFFFF.toInt()
    private var accent = DesignTokens.ACCENT_DEFAULT
    private var shadow = true

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    /** Where the date was last drawn, in view pixels; taps there open the calendar. */
    private val dateArea = RectF()
    private var tapOnDate = false
    var onTimeClick: (() -> Unit)? = null
    var onDateClick: (() -> Unit)? = null

    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    private val ticks = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refresh()
    }

    init {
        setOnClickListener { if (tapOnDate) onDateClick?.invoke() else onTimeClick?.invoke() }
        refresh()
    }

    fun setColors(primary: Int, secondary: Int, highlight: Int, withShadow: Boolean) {
        fg = primary
        sub = secondary
        accent = highlight
        shadow = withShadow
        invalidate()
    }

    private fun now(): Calendar = Calendar.getInstance().apply { fixedTime?.let { timeInMillis = it } }

    private fun format(skeleton: String, date: Date): String =
        SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), Locale.getDefault()).format(date)

    private fun refresh() {
        val date = now().time
        contentDescription = DateFormat.getTimeFormat(context).format(date) + ", " + format("EEEEdMMMM", date)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.registerReceiver(
            ticks,
            IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            },
        )
        refresh()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        context.unregisterReceiver(ticks)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) refresh()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (embedded) {
            setMeasuredDimension(w, MeasureSpec.getSize(heightMeasureSpec))
            return
        }
        val h = (H * fit(w).scale).toInt()
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    private fun fit(width: Int) =
        ClockSizing.fit(style, sizePercent, min(width / W, dp(1f)), width.toFloat(), W, align)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) tapOnDate = dateArea.contains(event.x, event.y)
        return super.onTouchEvent(event)
    }

    // ---- Drawing helpers (design units) -----------------------------------------------

    private fun text(
        c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int,
        weight: Int = 450, align: Paint.Align = Paint.Align.LEFT, isDate: Boolean = false, maxWidth: Float = W - 40f,
    ) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.typeface = Fonts.sans(weight)
        paint.textSize = size
        paint.textAlign = align
        paint.fontFeatureSettings = "tnum"
        val measured = paint.measureText(s)
        if (measured > maxWidth) paint.textSize = size * maxWidth / measured
        if (shadow) paint.setShadowLayer(6f, 0f, 1f, 0x40000000) else paint.clearShadowLayer()
        c.drawText(s, x, y, paint)
        if (isDate) {
            val width = paint.measureText(s)
            val left = when (align) {
                Paint.Align.CENTER -> x - width / 2
                Paint.Align.RIGHT -> x - width
                else -> x
            }
            dateArea.set(
                offsetX + (left - 8f) * scale, offsetY + (y - size - 6f) * scale,
                offsetX + (left + width + 8f) * scale, offsetY + (y + 10f) * scale,
            )
        }
    }

    private fun block(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.clearShadowLayer()
        box.set(l, t, r, b)
        c.drawRoundRect(box, radius, radius, paint)
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = width
        paint.color = color
        paint.clearShadowLayer()
        c.drawLine(x1, y1, x2, y2, paint)
    }

    private fun soft(color: Int) = (color and 0x00FFFFFF) or 0x33000000

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        if (embedded) {
            // Fill the grid area: the face's own extent fits the width, the design height fits the height.
            val span = style.right - style.left
            scale = min(width / span, height / H).coerceAtLeast(0.1f)
            offsetX = (width - span * scale) / 2f - style.left * scale
            offsetY = (height - H * scale) / 2f
        } else {
            val fit = fit(width)
            // A parent shorter than asked for (the picker's previews) shrinks the face further.
            scale = min(fit.scale, height / H)
            offsetX = if (scale >= fit.scale - 0.01f * fit.scale) fit.offsetX else (width - W * scale) / 2f
            offsetY = 0f
        }
        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        dateArea.setEmpty()
        draw(canvas, now())
        canvas.restore()
    }

    private fun draw(c: Canvas, cal: Calendar) {
        val date = cal.time
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val is24 = DateFormat.is24HourFormat(context)
        val hh = if (is24) "%02d".format(hour) else (if (hour % 12 == 0) 12 else hour % 12).toString()
        val mm = "%02d".format(minute)
        val time = "$hh:$mm"
        val long = format("EEEEdMMMM", date)
        val mid = W / 2

        when (style) {
            ClockStyle.CLASSIC -> {
                text(c, time, 28f, 100f, 76f, fg, 250)
                text(c, long, 30f, 132f, 17f, sub, isDate = true, maxWidth = 224f)
            }
            ClockStyle.CENTER -> {
                text(c, time, mid, 108f, 96f, fg, 100, Paint.Align.CENTER)
                text(c, long, mid, 140f, 16f, sub, align = Paint.Align.CENTER, isDate = true, maxWidth = 240f)
            }
            ClockStyle.STACK -> {
                text(c, "%02d".format(hh.toInt()), 28f, 80f, 82f, fg, 800)
                text(c, mm, 28f, 154f, 82f, accent, 800)
                text(c, format("EEEE", date), W - 28f, 120f, 18f, fg, 600, Paint.Align.RIGHT)
                text(c, format("dMMMM", date), W - 28f, 146f, 16f, sub, align = Paint.Align.RIGHT, isDate = true)
            }
            ClockStyle.ANALOG -> {
                val cx = 100f
                val cy = 84f
                for (i in 0 until 12) {
                    val a = Math.toRadians(i * 30.0)
                    val inner = if (i % 3 == 0) 58f else 64f
                    line(c, cx + inner * sin(a).toFloat(), cy - inner * cos(a).toFloat(),
                        cx + 70f * sin(a).toFloat(), cy - 70f * cos(a).toFloat(), if (i % 3 == 0) 3.5f else 2f, fg)
                }
                val ha = Math.toRadians((hour % 12) * 30.0 + minute * 0.5)
                val ma = Math.toRadians(minute * 6.0)
                line(c, cx, cy, cx + 36f * sin(ha).toFloat(), cy - 36f * cos(ha).toFloat(), 7f, fg)
                line(c, cx, cy, cx + 56f * sin(ma).toFloat(), cy - 56f * cos(ma).toFloat(), 4f, accent)
                block(c, cx - 5f, cy - 5f, cx + 5f, cy + 5f, 5f, accent)
                text(c, format("EEEE", date), 196f, 80f, 22f, fg, 600, maxWidth = 148f)
                text(c, format("dMMMM", date), 196f, 108f, 17f, sub, isDate = true, maxWidth = 148f)
            }
            ClockStyle.WORDS -> {
                val language = Locale.getDefault().language
                val words = ClockWords.lines(hour, minute, language == "in" || language == "id")
                text(c, words.first, 28f, 62f, 46f, fg, 800)
                text(c, words.second, 28f, 108f, 40f, fg, 250)
                text(c, long, 30f, 146f, 15f, sub, isDate = true, maxWidth = 260f)
            }
            ClockStyle.CARDS -> {
                for ((i, value) in listOf(hh, mm).withIndex()) {
                    val l = 54f + i * 132f
                    block(c, l, 16f, l + 120f, 126f, 18f, 0xE61B1C20.toInt())
                    text(c, value, l + 60f, 96f, 70f, 0xFFF3F4F6.toInt(), 600, Paint.Align.CENTER, maxWidth = 100f)
                    block(c, l, 70f, l + 120f, 72f, 0f, 0x80000000.toInt())
                }
                text(c, long, mid, 154f, 15f, sub, align = Paint.Align.CENTER, isDate = true, maxWidth = 260f)
            }
            ClockStyle.PIXEL -> {
                val cell = 17f
                val digits = "%02d".format(hh.toInt()) + mm
                var x = 28f
                for ((i, d) in digits.withIndex()) {
                    val bits = DIGITS[d - '0']
                    for (row in 0 until 5) for (col in 0 until 3) {
                        val on = bits[row * 3 + col] == '1'
                        val l = x + col * cell
                        val t = 24f + row * cell
                        block(c, l, t, l + cell - 3f, t + cell - 3f, 2f, if (on) fg else soft(fg))
                    }
                    x += 3 * cell + 14f
                    if (i == 1) {
                        block(c, x - 3f, 43f, x + 8f, 54f, 2f, accent)
                        block(c, x - 3f, 77f, x + 8f, 88f, 2f, accent)
                        x += 24f
                    }
                }
                text(c, long, 28f, 142f, 16f, sub, 600, isDate = true)
            }
            ClockStyle.RING -> {
                val cx = mid
                val cy = 84f
                box.set(cx - 74f, cy - 74f, cx + 74f, cy + 74f)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 8f
                paint.clearShadowLayer()
                paint.color = soft(fg)
                c.drawOval(box, paint)
                paint.color = accent
                c.drawArc(box, -90f, minute * 6f, false, paint)
                text(c, time, cx, 88f, 40f, fg, 600, Paint.Align.CENTER, maxWidth = 120f)
                text(c, format("EEEdMMM", date), cx, 113f, 14f, sub, align = Paint.Align.CENTER, isDate = true, maxWidth = 112f)
            }
            ClockStyle.DAY -> {
                val passed = (hour * 60 + minute) / 1440f
                text(c, time, 28f, 82f, 68f, fg, 600)
                text(c, long, 30f, 112f, 16f, sub, isDate = true)
                block(c, 30f, 130f, W - 30f, 140f, 5f, soft(fg))
                block(c, 30f, 130f, 30f + (W - 60f) * passed, 140f, 5f, accent)
                text(c, "${(passed * 100).toInt()}%", W - 30f, 112f, 16f, fg, 600, Paint.Align.RIGHT)
            }
            ClockStyle.OUTLINE -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = fg
                paint.typeface = Fonts.sans(800)
                paint.textSize = 88f
                paint.textAlign = Paint.Align.LEFT
                paint.fontFeatureSettings = "tnum"
                paint.clearShadowLayer()
                c.drawText(time, 28f, 100f, paint)
                paint.style = Paint.Style.FILL
                text(c, long, 30f, 134f, 17f, sub, isDate = true, maxWidth = 260f)
            }
            ClockStyle.DUO -> {
                text(c, hh, 28f, 98f, 84f, fg, 150, maxWidth = 140f)
                text(c, mm, 168f, 98f, 84f, accent, 850, maxWidth = 150f)
                text(c, long, 30f, 134f, 17f, sub, isDate = true, maxWidth = 280f)
            }
            ClockStyle.MINI -> {
                text(c, time, mid, 82f, 44f, fg, 500, Paint.Align.CENTER, maxWidth = 200f)
                text(c, long, mid, 108f, 15f, sub, align = Paint.Align.CENTER, isDate = true, maxWidth = 240f)
            }
            ClockStyle.DOTS -> {
                val cx = mid
                val cy = 84f
                val current = hour % 12
                for (i in 0 until 12) {
                    val a = Math.toRadians(i * 30.0)
                    val on = i == current
                    val r = if (on) 8f else 4.5f
                    val x = cx + 68f * sin(a).toFloat()
                    val y = cy - 68f * cos(a).toFloat()
                    block(c, x - r, y - r, x + r, y + r, r, if (on) accent else soft(fg))
                }
                text(c, time, cx, 92f, 38f, fg, 600, Paint.Align.CENTER, maxWidth = 100f)
            }
            ClockStyle.WEEK -> {
                text(c, time, 28f, 84f, 64f, fg, 300)
                text(c, long, 30f, 112f, 15f, sub, isDate = true, maxWidth = 280f)
                val today = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday = 0
                val day = Calendar.getInstance().apply {
                    timeInMillis = cal.timeInMillis
                    add(Calendar.DAY_OF_MONTH, -today)
                }
                for (i in 0 until 7) {
                    val x = 28f + i * 44f
                    val isToday = i == today
                    if (isToday) block(c, x - 2f, 124f, x + 36f, 156f, 16f, accent)
                    text(c, format("EEEEE", day.time).uppercase(), x + 17f, 146f, 15f,
                        if (isToday) 0xFFFFFFFF.toInt() else sub, 650, Paint.Align.CENTER, maxWidth = 30f)
                    day.add(Calendar.DAY_OF_MONTH, 1)
                }
            }
            ClockStyle.ARC -> {
                val cx = mid
                val cy = 118f
                box.set(cx - 96f, cy - 96f, cx + 96f, cy + 96f)
                val passed = (hour * 60 + minute) / 1440f
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = 9f
                paint.clearShadowLayer()
                paint.color = soft(fg)
                c.drawArc(box, 180f, 180f, false, paint)
                paint.color = accent
                c.drawArc(box, 180f, 180f * passed, false, paint)
                text(c, time, cx, 108f, 46f, fg, 600, Paint.Align.CENTER, maxWidth = 140f)
                text(c, long, cx, 140f, 14f, sub, align = Paint.Align.CENTER, isDate = true, maxWidth = 200f)
            }
            ClockStyle.NEON -> {
                paint.style = Paint.Style.FILL
                paint.color = fg
                paint.typeface = Fonts.sans(300)
                paint.textSize = 86f
                paint.textAlign = Paint.Align.LEFT
                paint.fontFeatureSettings = "tnum"
                paint.setShadowLayer(20f, 0f, 0f, accent)
                c.drawText(time, 28f, 100f, paint)
                c.drawText(time, 28f, 100f, paint)
                text(c, long, 30f, 134f, 17f, accent, 500, isDate = true, maxWidth = 260f)
            }
            ClockStyle.BINARY -> {
                val digits = "%02d".format(hh.toInt()) + mm
                for ((i, d) in digits.withIndex()) {
                    val v = d - '0'
                    val x = 52f + i * 62f + if (i >= 2) 20f else 0f
                    for (bit in 0 until 4) {
                        val on = (v shr (3 - bit)) and 1 == 1
                        val y = 20f + bit * 26f
                        block(c, x, y, x + 20f, y + 20f, 10f, if (on) (if (i < 2) fg else accent) else soft(fg))
                    }
                }
                text(c, long, 52f, 142f, 15f, sub, isDate = true, maxWidth = 260f)
            }
            ClockStyle.CALENDAR -> {
                text(c, format("d", date), 28f, 112f, 104f, accent, 800, maxWidth = 128f)
                text(c, format("EEEE", date), 166f, 52f, 21f, fg, 600, maxWidth = 166f)
                text(c, format("MMMMy", date), 166f, 78f, 16f, sub, isDate = true, maxWidth = 166f)
                text(c, time, 166f, 124f, 40f, fg, 250, maxWidth = 166f)
            }
        }
    }

    companion object {
        /** Marks the clock placed on the home grid (stored as a widget with these values). */
        const val WIDGET_ID = -101
        const val PROVIDER = "aura/clock"
        const val W = 360f
        const val H = 168f

        /** 3 x 5 bitmaps for the pixel face. */
        private val DIGITS = listOf(
            "111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
            "111100111001111", "111100111101111", "111001001001001", "111101111101111", "111101111001111",
        )
    }
}
