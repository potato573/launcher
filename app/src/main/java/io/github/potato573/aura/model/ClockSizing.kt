package io.github.potato573.aura.model

import kotlin.math.min

/** Where a clock face goes for a given size setting. Pure, so it is unit-tested. */
object ClockSizing {

    data class Fit(val scale: Float, val offsetX: Float)

    /**
     * [base] is the pixel size of one design unit at 100%, [width] the view width in pixels,
     * [designWidth] the design area's width. The face never leaves the screen.
     */
    fun fit(
        style: ClockStyle, percent: Int, base: Float, width: Float, designWidth: Float,
        align: ClockAlign = ClockAlign.AUTO,
    ): Fit {
        val scale = min(base * percent / 100f, width / (style.right - style.left))
        if (align != ClockAlign.AUTO && align != ClockAlign.FREE) {
            // The usual side margin (20 design units), then the face placed against it or centred.
            val side = (width - designWidth * base) / 2f + 20f * base
            val offset = when (align) {
                ClockAlign.LEFT -> side - style.left * scale
                ClockAlign.RIGHT -> width - side - style.right * scale
                else -> width / 2f - (style.left + style.right) / 2f * scale
            }
            val lo = -style.left * scale
            return Fit(scale, offset.coerceIn(lo, maxOf(lo, width - style.right * scale)))
        }
        val offset = if (style.centred) {
            width / 2f - (style.left + style.right) / 2f * scale
        } else {
            // Keep the left margin where it is at 100%, unless the right side would be cut.
            val margin = (width - designWidth * base) / 2f + style.left * base
            min(margin, width - (style.right - style.left) * scale) - style.left * scale
        }
        return Fit(scale, offset)
    }
}
