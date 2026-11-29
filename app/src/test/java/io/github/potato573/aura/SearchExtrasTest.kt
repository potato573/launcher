package io.github.potato573.aura

import io.github.potato573.aura.data.AppUsage
import io.github.potato573.aura.search.Calculator
import io.github.potato573.aura.search.SystemSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchExtrasTest {

    private fun calc(s: String) = Calculator.evaluate(s)?.let { Calculator.format(it) }

    @Test
    fun sums() {
        assertEquals("14", calc("2+3*4"))
        assertEquals("20", calc("(2+3)*4"))
        assertEquals("2,5".replace(',', '.'), calc("5/2"))
        assertEquals("3.5", calc("1,5 + 2"))
        assertEquals("12", calc("3x4"))
        assertEquals("1024", calc("2^10"))
        assertEquals("0.5", calc("50%"))
        assertEquals("1", calc("7%3"))
        assertEquals("-1", calc("2-3"))
    }

    @Test
    fun notSums() {
        assertNull(calc("whatsapp"))
        assertNull(calc("123"))
        assertNull(calc("-5"))
        assertNull(calc("1/0"))
        assertNull(calc("2+"))
        assertNull(calc("max 5"))
        assertNull(calc("(2+3"))
    }

    @Test
    fun settingsByName() {
        assertEquals("wifi", SystemSettings.match("wif").first().id)
        assertEquals("battery", SystemSettings.match("bater").first().id)
        assertEquals("bluetooth", SystemSettings.match("blue").first().id)
        assertTrue(SystemSettings.match("w").isEmpty())
        assertTrue(SystemSettings.match("zzz").isEmpty())
    }

    @Test
    fun usageFadesWithTime() {
        val week = 7L * 24 * 60 * 60 * 1000
        assertEquals(4.0, AppUsage.decayed(8.0, 0L + 1, week + 1), 1e-6)
        assertEquals(0.0, AppUsage.decayed(0.0, 1, 2), 0.0)
    }
}
