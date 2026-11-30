package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import io.github.potato573.aura.model.IconTheme
import io.github.potato573.aura.util.dp

/** Round sample of one themed-icon colour set, with a ring when selected. */
@SuppressLint("ViewConstructor")
class TintChip(context: Context, private val id: String, private val accent: IconTheme.Tint, private val palette: Palette, private var customColor: Int = io.github.potato573.aura.data.Settings.DEFAULT_ICON_CUSTOM) : View(context) {

    fun setCustom(color: Int) {
        customColor = color
        if (width > 0) onSizeChanged(width, height, width, height)
        invalidate()
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
    }

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = minOf(w, h) / 2f
        fill.shader = if (id == IconTheme.MULTI) {
            val colors = IconTheme.PRESETS.take(8).map { it.bottom }.toIntArray()
            SweepGradient(w / 2f, h / 2f, colors + colors[0], null)
        } else {
            val t = when (id) {
                IconTheme.ACCENT -> accent
                IconTheme.CUSTOM -> IconTheme.custom(customColor)
                else -> IconTheme.preset(id) ?: accent
            }
            glyph.color = t.glyph
            LinearGradient(0f, h / 2f - r, 0f, h / 2f + r, t.top, t.bottom, Shader.TileMode.CLAMP)
        }
        if (id == IconTheme.MULTI) glyph.color = 0xFF2E3440.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - dp(4f)
        canvas.drawCircle(cx, cy, r, fill)
        canvas.drawCircle(cx, cy, r * 0.28f, glyph)
        if (isSelected) {
            ring.color = palette.accent
            canvas.drawCircle(cx, cy, r + dp(2f), ring)
        }
    }
}
