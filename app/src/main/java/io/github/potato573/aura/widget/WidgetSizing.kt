package io.github.potato573.aura.widget

import kotlin.math.ceil

/** Cell arithmetic for widgets. Pure, so it is unit-tested. */
object WidgetSizing {

    /** Cells needed to show [sizePx] when one cell is [cellPx]; a 5% tolerance avoids an extra cell. */
    fun span(sizePx: Int, cellPx: Int, max: Int): Int {
        if (cellPx <= 0 || sizePx <= 0) return 1
        return ceil(sizePx / cellPx.toFloat() - 0.05f).toInt().coerceIn(1, maxOf(1, max))
    }

    data class Bounds(val minX: Int, val minY: Int, val maxX: Int, val maxY: Int, val resizeX: Boolean, val resizeY: Boolean)

    /**
     * Allowed spans. [defaultX]/[defaultY] is the size the widget asks for; a direction the
     * widget cannot resize in is fixed at that size.
     */
    fun bounds(defaultX: Int, defaultY: Int, minX: Int, minY: Int, maxX: Int, maxY: Int, resizeX: Boolean, resizeY: Boolean, cols: Int, rows: Int): Bounds {
        fun axis(default: Int, min: Int, max: Int, can: Boolean, limit: Int): Pair<Int, Int> {
            val d = default.coerceIn(1, limit)
            if (!can) return d to d
            val lo = min.coerceIn(1, d)
            val hi = (if (max <= 0) limit else max).coerceIn(d, limit)
            return lo to hi
        }
        val (x0, x1) = axis(defaultX, minX, maxX, resizeX, cols)
        val (y0, y1) = axis(defaultY, minY, maxY, resizeY, rows)
        return Bounds(x0, y0, x1, y1, resizeX && x0 < x1, resizeY && y0 < y1)
    }
}
