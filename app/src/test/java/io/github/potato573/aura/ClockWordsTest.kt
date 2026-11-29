package io.github.potato573.aura

import io.github.potato573.aura.model.ClockWords
import org.junit.Assert.assertEquals
import org.junit.Test

class ClockWordsTest {

    @Test
    fun spellsIndonesianAndEnglish() {
        assertEquals("tujuh" to "dua belas", ClockWords.lines(19, 12, true))
        assertEquals("dua belas" to "tepat", ClockWords.lines(0, 0, true))
        assertEquals("sebelas" to "nol lima", ClockWords.lines(11, 5, true))
        assertEquals("one" to "forty-five", ClockWords.lines(13, 45, false))
    }
}
