package io.github.potato573.aura

import io.github.potato573.aura.widget.WidgetSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WidgetSizingTest {

    @Test
    fun spans() {
        assertEquals(2, WidgetSizing.span(250, 200, 4))
        assertEquals(1, WidgetSizing.span(205, 200, 4))
        assertEquals(4, WidgetSizing.span(5000, 200, 4))
        assertEquals(1, WidgetSizing.span(100, 0, 4))
    }

    @Test
    fun boundsRespectTheGridAndTheWidget() {
        val b = WidgetSizing.bounds(4, 2, 2, 1, 0, 0, resizeX = true, resizeY = true, cols = 4, rows = 5)
        assertEquals(WidgetSizing.Bounds(2, 1, 4, 5, true, true), b)
        val fixed = WidgetSizing.bounds(2, 2, 1, 1, 4, 4, resizeX = false, resizeY = true, cols = 4, rows = 4)
        assertEquals(2, fixed.minX)
        assertEquals(2, fixed.maxX)
        assertFalse(fixed.resizeX)
    }
}
