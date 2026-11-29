package io.github.potato573.aura.model

import io.github.potato573.aura.R

/**
 * A ready-made look: a wallpaper that ships with the app plus the colours that suit it. Every
 * preset shares the same compact setup (4 columns, 6 rows, smallest clock and icons) and a
 * home screen filled with the apps most people reach for first.
 */
class ThemePreset(
    val id: String,
    val name: Int,
    /** File in assets/themes. */
    val asset: String,
    val accent: Int,
)

object ThemePresets {
    val ALL = listOf(
        ThemePreset("street", R.string.theme_street, "street.jpg", 0xFF2F7DE1.toInt()),
        ThemePreset("cat_wall", R.string.theme_cat_wall, "cat_wall.jpg", 0xFF4C9A4A.toInt()),
        ThemePreset("porch", R.string.theme_porch, "porch.jpg", 0xFFE08A2E.toInt()),
        ThemePreset("field", R.string.theme_field, "field.jpg", 0xFFD9A800.toInt()),
    )

    const val COLUMNS = 4
    const val ROWS = 6

    /** Packages looked for on the home screen, most useful first; only installed ones are used. */
    val IMPORTANT_PACKAGES = listOf(
        "com.google.android.gm", "com.whatsapp", "com.whatsapp.w4b", "com.instagram.android",
        "com.facebook.katana", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.google.android.youtube", "com.google.android.apps.maps", "com.android.vending",
        "com.google.android.apps.photos", "org.telegram.messenger", "com.spotify.music",
        "com.shopee.id", "com.tokopedia.tkpd", "com.gojek.app", "com.grabtaxi.passenger",
        "id.dana", "com.bca", "id.co.bri.brimo", "com.anthropic.claude", "com.openai.chatgpt",
        "com.google.android.apps.docs", "com.android.settings",
    )
}
