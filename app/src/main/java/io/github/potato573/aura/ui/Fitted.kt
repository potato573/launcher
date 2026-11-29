package io.github.potato573.aura.ui

/** A home item that draws at a fixed width:height ratio, so its edit frame can hug the drawing. */
interface Fitted {
    /** Width divided by height of what is actually drawn. */
    fun fitAspect(): Float
}

/**
 * True when ([x], [y]) falls on what a [Fitted] view on the home grid actually draws. Its view is
 * the whole cell area, which may overlap a neighbour's drawing; touches outside the drawing are
 * left for whatever sits underneath.
 */
fun fittedHit(v: android.view.View, aspect: Float, x: Float, y: Float): Boolean {
    if (v.parent !is CellLayout || aspect <= 0f || v.width <= 0 || v.height <= 0) return true
    var l = 0f; var t = 0f; var r = v.width.toFloat(); var b = v.height.toFloat()
    if (r / b > aspect) { val inset = (r - b * aspect) / 2f; l += inset; r -= inset }
    else { val inset = (b - r / aspect) / 2f; t += inset; b -= inset }
    return x >= l && x <= r && y >= t && y <= b
}
