package io.github.potato573.aura.search

/**
 * System settings pages that a few typed letters can open: "wifi", "bluetooth", "baterai"...
 * Words are in Indonesian and English. Pure Kotlin; the screen turns [action] into an intent.
 */
object SystemSettings {

    class Page(val id: String, val action: String, val words: List<String>)

    val PAGES = listOf(
        Page("wifi", "android.settings.WIFI_SETTINGS", listOf("wifi", "wi-fi", "internet")),
        Page("bluetooth", "android.settings.BLUETOOTH_SETTINGS", listOf("bluetooth")),
        Page("data", "android.settings.DATA_ROAMING_SETTINGS", listOf("data seluler", "seluler", "mobile data", "data")),
        Page("hotspot", "android.settings.TETHER_SETTINGS", listOf("hotspot", "tethering")),
        Page("battery", "android.intent.action.POWER_USAGE_SUMMARY", listOf("baterai", "battery", "daya")),
        Page("display", "android.settings.DISPLAY_SETTINGS", listOf("layar", "display", "kecerahan", "brightness")),
        Page("sound", "android.settings.SOUND_SETTINGS", listOf("suara", "sound", "volume", "nada")),
        Page("apps", "android.settings.APPLICATION_SETTINGS", listOf("aplikasi", "apps", "applications")),
        Page("storage", "android.settings.INTERNAL_STORAGE_SETTINGS", listOf("penyimpanan", "storage", "memori")),
        Page("location", "android.settings.LOCATION_SOURCE_SETTINGS", listOf("lokasi", "location", "gps")),
        Page("security", "android.settings.SECURITY_SETTINGS", listOf("keamanan", "security", "kunci layar", "sidik jari")),
        Page("date", "android.settings.DATE_SETTINGS", listOf("tanggal", "waktu", "date", "time", "jam")),
        Page("language", "android.settings.LOCALE_SETTINGS", listOf("bahasa", "language")),
        Page("notifications", "android.settings.NOTIFICATION_SETTINGS", listOf("notifikasi", "notification")),
        Page("airplane", "android.settings.AIRPLANE_MODE_SETTINGS", listOf("pesawat", "airplane", "mode pesawat")),
        Page("nfc", "android.settings.NFC_SETTINGS", listOf("nfc")),
        Page("accessibility", "android.settings.ACCESSIBILITY_SETTINGS", listOf("aksesibilitas", "accessibility")),
        Page("developer", "android.settings.APPLICATION_DEVELOPMENT_SETTINGS", listOf("opsi pengembang", "developer")),
    )

    /** Pages whose words start with [query] (at least 2 letters), best first, at most [max]. */
    fun match(query: String, max: Int = 2): List<Page> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        return PAGES.mapNotNull { p ->
            val rank = p.words.minOfOrNull { w ->
                when {
                    w == q -> 0
                    w.startsWith(q) -> 1
                    w.split(' ').any { it.startsWith(q) } -> 2
                    else -> 9
                }
            } ?: 9
            if (rank < 9) p to rank else null
        }.sortedBy { it.second }.take(max).map { it.first }
    }
}
