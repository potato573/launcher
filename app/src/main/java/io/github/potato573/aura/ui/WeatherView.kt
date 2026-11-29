package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import io.github.potato573.aura.R
import io.github.potato573.aura.data.Weather
import io.github.potato573.aura.util.Fonts
import kotlin.math.roundToInt

/**
 * AURA's own weather card for the home grid: temperature, a drawn sky symbol, the place and
 * today's high and low. Without location access it shows how to turn it on. Like the clock it
 * is a grid item and scales its drawing to the area it is given.
 */
@SuppressLint("ViewConstructor")
class WeatherView(context: Context) : View(context), Fitted {
    override fun fitAspect(): Float = 300f / 136f

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && !fittedHit(this, fitAspect(), e.x, e.y)) return false
        return super.dispatchTouchEvent(e)
    }

    var reading: Weather.Reading? = null
        set(value) { field = value; invalidate() }
    /** True when location access is missing, so the card explains what to do. */
    var needsPermission = false
        set(value) { field = value; invalidate() }
    var loading = false
        set(value) { field = value; invalidate() }
    var celsius = true
        set(value) { field = value; invalidate() }

    private var fg = 0xFFFFFFFF.toInt()
    private var sub = 0xCCFFFFFF.toInt()
    private var bg = 0x2BFFFFFF
    private var stroke = 0x29FFFFFF
    private var accent = 0xFFFFC23D.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(300) }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(600) }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(450) }
    private val rect = RectF()
    private val path = Path()

    init {
        isClickable = true
        isFocusable = true
    }

    fun setColors(darkWallpaperText: Boolean, palette: Palette) {
        fg = if (darkWallpaperText) DesignTokens.ON_WALLPAPER_DARK else DesignTokens.ON_WALLPAPER_LIGHT
        sub = if (darkWallpaperText) 0xB315161A.toInt() else 0xCCFFFFFF.toInt()
        val c = DockView.glassColors(darkWallpaperText, palette.opacity)
        bg = c.first
        stroke = c.second
        invalidate()
    }

    private fun deg(c: Double): String = (if (celsius) c else c * 9 / 5 + 32).roundToInt().toString() + "°"

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val dw = 300f
        val dh = 136f
        val sc = minOf(w / dw, h / dh)
        canvas.save()
        canvas.translate((w - dw * sc) / 2f, (h - dh * sc) / 2f)
        canvas.scale(sc, sc)
        rect.set(0f, 0f, dw, dh)
        fill.color = bg
        canvas.drawRoundRect(rect, 26f, 26f, fill)
        edge.color = stroke
        edge.strokeWidth = 1f
        canvas.drawRoundRect(rect, 26f, 26f, edge)

        val r = reading
        if (r == null) {
            drawSky(canvas, Weather.Sky.PARTLY, true, 62f, 68f, 0.9f)
            text.color = fg
            text.textSize = 17f
            val msg = context.getString(
                when {
                    needsPermission -> R.string.weather_need_location
                    loading -> R.string.weather_loading
                    else -> R.string.weather_unavailable
                },
            )
            val lines = msg.split('\n')
            lines.forEachIndexed { i, l ->
                val t = if (i == 0) text else small.also { it.color = sub; it.textSize = 13f }
                canvas.drawText(TextUtils.ellipsize(l, t, 170f, TextUtils.TruncateAt.END).toString(), 118f, 62f + i * 24f, t)
            }
            canvas.restore()
            return
        }
        val sky = Weather.sky(r.code)
        drawSky(canvas, sky, r.isDay, 236f, 60f, 1f)
        big.color = fg
        big.textSize = 58f
        canvas.drawText(deg(r.temp), 22f, 74f, big)
        text.color = fg
        text.textSize = 16f
        val place = r.city.ifBlank { context.getString(skyName(sky)) }
        canvas.drawText(TextUtils.ellipsize(place, text, 180f, TextUtils.TruncateAt.END).toString(), 24f, 104f, text)
        small.color = sub
        small.textSize = 13f
        val desc = (if (r.city.isNotBlank()) context.getString(skyName(sky)) + "  ·  " else "") + "↑" + deg(r.high) + "  ↓" + deg(r.low)
        canvas.drawText(TextUtils.ellipsize(desc, small, 260f, TextUtils.TruncateAt.END).toString(), 24f, 124f, small)
        canvas.restore()
    }

    private fun skyName(s: Weather.Sky) = when (s) {
        Weather.Sky.CLEAR -> R.string.sky_clear
        Weather.Sky.PARTLY -> R.string.sky_partly
        Weather.Sky.CLOUDY -> R.string.sky_cloudy
        Weather.Sky.FOG -> R.string.sky_fog
        Weather.Sky.DRIZZLE -> R.string.sky_drizzle
        Weather.Sky.RAIN -> R.string.sky_rain
        Weather.Sky.SNOW -> R.string.sky_snow
        Weather.Sky.STORM -> R.string.sky_storm
    }

    /** A simple drawn symbol centred at ([cx], [cy]); no image assets. */
    private fun drawSky(c: Canvas, sky: Weather.Sky, day: Boolean, cx: Float, cy: Float, k: Float) {
        val sunny = sky == Weather.Sky.CLEAR || sky == Weather.Sky.PARTLY
        if (sunny) {
            val sx = if (sky == Weather.Sky.PARTLY) cx - 14f * k else cx
            val sy = if (sky == Weather.Sky.PARTLY) cy - 12f * k else cy
            if (day) {
                fill.color = accent
                c.drawCircle(sx, sy, 17f * k, fill)
                line.color = accent
                line.strokeWidth = 3.5f * k
                for (i in 0 until 8) {
                    val a = Math.PI * i / 4
                    c.drawLine(
                        sx + (25f * k * Math.cos(a)).toFloat(), sy + (25f * k * Math.sin(a)).toFloat(),
                        sx + (32f * k * Math.cos(a)).toFloat(), sy + (32f * k * Math.sin(a)).toFloat(), line,
                    )
                }
            } else {
                // Crescent moon: a disc with a smaller disc cut out of it.
                fill.color = 0xFFEDE6C8.toInt()
                path.reset()
                path.addCircle(sx, sy, 17f * k, Path.Direction.CW)
                val cut = Path().apply { addCircle(sx + 9f * k, sy - 7f * k, 14f * k, Path.Direction.CW) }
                path.op(cut, Path.Op.DIFFERENCE)
                c.drawPath(path, fill)
            }
            if (sky == Weather.Sky.CLEAR) return
        }
        // Cloud.
        fill.color = if (sky == Weather.Sky.STORM || sky == Weather.Sky.RAIN) 0xFFB7C0CC.toInt() else 0xFFF1F3F6.toInt()
        val x = cx + (if (sunny) 6f * k else 0f)
        val y = cy + (if (sunny) 6f * k else 0f)
        c.drawCircle(x - 14f * k, y + 2f * k, 13f * k, fill)
        c.drawCircle(x + 2f * k, y - 7f * k, 17f * k, fill)
        c.drawCircle(x + 18f * k, y + 3f * k, 12f * k, fill)
        rect.set(x - 27f * k, y + 2f * k, x + 30f * k, y + 15f * k)
        c.drawRoundRect(rect, 7f * k, 7f * k, fill)
        line.strokeWidth = 3f * k
        when (sky) {
            Weather.Sky.RAIN, Weather.Sky.DRIZZLE -> {
                line.color = 0xFF6FB7FF.toInt()
                val n = if (sky == Weather.Sky.RAIN) 3 else 2
                for (i in 0 until n) {
                    val lx = x - 14f * k + i * 14f * k
                    c.drawLine(lx, y + 21f * k, lx - 4f * k, y + 31f * k, line)
                }
            }
            Weather.Sky.SNOW -> {
                fill.color = 0xFFFFFFFF.toInt()
                for (i in 0 until 3) c.drawCircle(x - 14f * k + i * 14f * k, y + 25f * k, 3f * k, fill)
            }
            Weather.Sky.STORM -> {
                fill.color = accent
                path.reset()
                path.moveTo(x + 2f * k, y + 14f * k)
                path.lineTo(x - 8f * k, y + 30f * k)
                path.lineTo(x, y + 30f * k)
                path.lineTo(x - 5f * k, y + 42f * k)
                path.lineTo(x + 10f * k, y + 24f * k)
                path.lineTo(x + 2f * k, y + 24f * k)
                path.close()
                c.drawPath(path, fill)
            }
            Weather.Sky.FOG -> {
                line.color = 0xCCF1F3F6.toInt()
                for (i in 0 until 2) c.drawLine(x - 24f * k, y + 22f * k + i * 7f * k, x + 26f * k, y + 22f * k + i * 7f * k, line)
            }
            else -> Unit
        }
    }

    companion object {
        const val WIDGET_ID = -103
        const val PROVIDER = "aura/weather"
    }
}
