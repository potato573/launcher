package io.github.potato573.aura

import io.github.potato573.aura.model.ClockAlign
import io.github.potato573.aura.model.ClockSizing
import io.github.potato573.aura.model.ClockStyle
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockSizingTest {

    @Test
    fun everyFaceStaysOnScreenAtEverySize() {
        for (style in ClockStyle.entries) for (percent in 60..150 step 5) for (width in listOf(720f, 1080f, 2000f)) {
            val fit = ClockSizing.fit(style, percent, minOf(width / 360f, 3f), width, 360f)
            assertTrue("$style $percent $width left", fit.offsetX + style.left * fit.scale >= -0.5f)
            assertTrue("$style $percent $width right", fit.offsetX + style.right * fit.scale <= width + 0.5f)
        }
    }

    @Test
    fun smallerSettingMakesItSmaller() {
        val small = ClockSizing.fit(ClockStyle.CLASSIC, 60, 3f, 1080f, 360f)
        val big = ClockSizing.fit(ClockStyle.CLASSIC, 150, 3f, 1080f, 360f)
        assertTrue(small.scale < 3f && big.scale > 3f)
    }

    @Test
    fun alignmentPlacesTheFaceLeftCentreRightAndOnScreen() {
        for (style in ClockStyle.entries) for (percent in listOf(60, 100, 150)) {
            val l = ClockSizing.fit(style, percent, 3f, 1080f, 360f, ClockAlign.LEFT)
            val c = ClockSizing.fit(style, percent, 3f, 1080f, 360f, ClockAlign.CENTER)
            val r = ClockSizing.fit(style, percent, 3f, 1080f, 360f, ClockAlign.RIGHT)
            // Order only holds when the face fits inside the 20-unit side margins; wider faces overlap them.
            if (l.scale * (style.right - style.left) <= 1080f - 120f) assertTrue("$style $percent order", l.offsetX <= c.offsetX + 0.5f && c.offsetX <= r.offsetX + 0.5f)
            for (f in listOf(l, c, r)) {
                assertTrue(f.offsetX + style.left * f.scale >= -0.5f)
                assertTrue(f.offsetX + style.right * f.scale <= 1080f + 0.5f)
            }
        }
    }
}
