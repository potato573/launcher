package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.view.View
import io.github.potato573.aura.util.Fonts
import java.util.Calendar
import java.util.Locale

/**
 * Month calendar for the home grid: month and year, the weekday letters, and the days with
 * today in the accent colour. With calendar access, days that have events get a small dot and a
 * tap lists the coming events. Like the clock and the player it is a grid item, so it moves and resizes
 * like any widget and scales its drawing to the area it is given.
 */
@SuppressLint("ViewConstructor")
class CalendarView(context: Context) : View(context), Fitted {
    override fun fitAspect(): Float = 300f / 252f

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && !fittedHit(this, fitAspect(), e.x, e.y)) return false
        return super.dispatchTouchEvent(e)
    }


    private var fg = 0xFFFFFFFF.toInt()
    private var sub = 0xCCFFFFFF.toInt()
    private var faint = 0x66FFFFFF
    private var bg = 0x2BFFFFFF
    private var stroke = 0x29FFFFFF
    private var accent = DesignTokens.ACCENT_DEFAULT
    private var accentText = 0xFFFFFFFF.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bold = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(650); textAlign = Paint.Align.LEFT }
    private val light = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(400); textAlign = Paint.Align.LEFT }
    private val cell = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(500); textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    /** Days of this month that have events (dots under the numbers). */
    var eventDays: Set<Int> = emptySet()
        set(value) {
            if (field != value) { field = value; invalidate() }
        }

    private val tick = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, millisToMidnight())
        }
    }

    init {
        isClickable = true
        isFocusable = true
    }

    fun setColors(darkWallpaperText: Boolean, palette: Palette) {
        fg = if (darkWallpaperText) DesignTokens.ON_WALLPAPER_DARK else DesignTokens.ON_WALLPAPER_LIGHT
        sub = if (darkWallpaperText) 0xB315161A.toInt() else 0xCCFFFFFF.toInt()
        faint = if (darkWallpaperText) 0x5515161A else 0x66FFFFFF
        val c = DockView.glassColors(darkWallpaperText, palette.opacity)
        bg = c.first
        stroke = c.second
        accent = palette.accent
        val lum = (0.299f * (accent shr 16 and 0xFF) + 0.587f * (accent shr 8 and 0xFF) + 0.114f * (accent and 0xFF)) / 255f
        accentText = if (lum > 0.62f) DesignTokens.ON_WALLPAPER_DARK else DesignTokens.ON_WALLPAPER_LIGHT
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private fun millisToMidnight(): Long {
        val now = Calendar.getInstance()
        val next = (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 1); set(Calendar.MILLISECOND, 0)
        }
        return (next.timeInMillis - now.timeInMillis).coerceAtLeast(1000L)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Drawn on a 300 x 252 design grid and scaled to fit, centred.
        val dw = 300f
        val dh = 252f
        val sc = minOf(w / dw, h / dh)
        val ox = (w - dw * sc) / 2f
        val oy = (h - dh * sc) / 2f
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(sc, sc)

        rect.set(0f, 0f, dw, dh)
        fill.color = bg
        canvas.drawRoundRect(rect, 26f, 26f, fill)
        edge.color = stroke
        edge.strokeWidth = 1f
        canvas.drawRoundRect(rect, 26f, 26f, edge)

        val cal = Calendar.getInstance()
        val today = cal.get(Calendar.DAY_OF_MONTH)
        val locale = Locale.getDefault()
        val monthName = cal.getDisplayName(Calendar.MONTH, Calendar.LONG, locale) ?: ""

        bold.color = fg
        bold.textSize = 24f
        canvas.drawText(monthName, 22f, 44f, bold)
        light.color = sub
        light.textSize = 15f
        val year = cal.get(Calendar.YEAR).toString()
        canvas.drawText(year, 22f + bold.measureText(monthName) + 10f, 44f, light)

        // Weekday letters, starting on the locale's first day.
        val first = cal.firstDayOfWeek
        val colW = (dw - 28f) / 7f
        cell.textSize = 12f
        cell.typeface = Fonts.sans(500)
        for (i in 0 until 7) {
            val dow = (first - 1 + i) % 7 + 1
            val probe = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_WEEK, dow) }
            val letter = (probe.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, locale) ?: "").take(1).uppercase(locale)
            cell.color = if (dow == Calendar.SUNDAY) accent else sub
            canvas.drawText(letter, 14f + colW * (i + 0.5f), 74f, cell)
        }

        // Days.
        val start = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        val offset = (start.get(Calendar.DAY_OF_WEEK) - first + 7) % 7
        val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val rowH = 28f
        cell.textSize = 15f
        for (d in 1..days) {
            val slot = offset + d - 1
            val col = slot % 7
            val row = slot / 7
            val cx = 14f + colW * (col + 0.5f)
            val cy = 98f + rowH * row
            val dow = (first - 1 + col) % 7 + 1
            if (d == today) {
                fill.color = accent
                canvas.drawCircle(cx, cy - 5f, 13f, fill)
                cell.color = accentText
                cell.typeface = Fonts.sans(700)
            } else {
                cell.color = if (dow == Calendar.SUNDAY) accent else fg
                cell.typeface = Fonts.sans(450)
            }
            canvas.drawText(d.toString(), cx, cy, cell)
            if (d in eventDays) {
                fill.color = if (d == today) accentText else accent
                canvas.drawCircle(cx, cy + (if (d == today) 3.5f else 6f), 2.2f, fill)
            }
        }
        canvas.restore()
    }

    companion object {
        const val WIDGET_ID = -102
        const val PROVIDER = "aura/calendar"
    }
}
