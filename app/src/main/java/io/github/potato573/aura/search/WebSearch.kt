package io.github.potato573.aura.search

import java.net.URLEncoder

/** Places a typed query can be sent to. Pure Kotlin so the addresses are unit-tested. */
enum class WebSearch(private val base: String) {
    GOOGLE("https://www.google.com/search?q="),
    PLAY_STORE("https://play.google.com/store/search?q="),
    YOUTUBE("https://www.youtube.com/results?search_query=");

    fun url(query: String): String = base + URLEncoder.encode(query.trim(), "UTF-8")
}
