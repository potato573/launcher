package io.github.potato573.aura

import io.github.potato573.aura.search.WebSearch
import org.junit.Assert.assertEquals
import org.junit.Test

class WebSearchTest {

    @Test
    fun queryIsTrimmedAndEncoded() {
        assertEquals("https://www.google.com/search?q=apa+itu+launcher", WebSearch.GOOGLE.url("  apa itu launcher "))
        assertEquals("https://www.youtube.com/results?search_query=a%26b%3Dc%23", WebSearch.YOUTUBE.url("a&b=c#"))
    }
}
