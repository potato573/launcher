package io.github.potato573.aura.model

/**
 * Colour sets for themed icons: a two-stop tile gradient and the glyph colour. [ACCENT]
 * follows the user's accent, [MULTI] gives every app one of the light sets (chosen from its
 * package, so it never changes between runs) for a colourful but still uniform home.
 */
object IconTheme {

    class Tint(val id: String, val top: Int, val bottom: Int, val glyph: Int)

    const val ACCENT = "accent"
    const val MULTI = "multi"
    const val CUSTOM = "custom"

    val PRESETS: List<Tint> = listOf(
        Tint("sea", 0xFFDCEBFF.toInt(), 0xFFB4D0FF.toInt(), 0xFF1D4E9E.toInt()),
        Tint("dusk", 0xFFFFE3CC.toInt(), 0xFFFFB49C.toInt(), 0xFF9A3B1E.toInt()),
        Tint("forest", 0xFFDDF2DF.toInt(), 0xFFAEDDB6.toInt(), 0xFF1F6B34.toInt()),
        Tint("lavender", 0xFFEEE6FF.toInt(), 0xFFC9B8FF.toInt(), 0xFF5232A8.toInt()),
        Tint("rose", 0xFFFFE2EB.toInt(), 0xFFFFB3CB.toInt(), 0xFFA22355.toInt()),
        Tint("mint", 0xFFDBF8F1.toInt(), 0xFFA8E8D8.toInt(), 0xFF0E6B5A.toInt()),
        Tint("citrus", 0xFFFFF2C8.toInt(), 0xFFFFCF72.toInt(), 0xFF8A5600.toInt()),
        Tint("coffee", 0xFFF1E6DA.toInt(), 0xFFD6BDA2.toInt(), 0xFF5C3D22.toInt()),
        Tint("snow", 0xFFFFFFFF.toInt(), 0xFFE6EAF1.toInt(), 0xFF2E3440.toInt()),
        Tint("night", 0xFF323B5C.toInt(), 0xFF1A2036.toInt(), 0xFFB4C6FF.toInt()),
        Tint("charcoal", 0xFF3C3C42.toInt(), 0xFF222226.toInt(), 0xFFEDEDF0.toInt()),
        // Stronger, saturated sets with a white glyph.
        Tint("ocean", 0xFF3B82F6.toInt(), 0xFF1D4ED8.toInt(), 0xFFFFFFFF.toInt()),
        Tint("ruby", 0xFFF43F5E.toInt(), 0xFFBE123C.toInt(), 0xFFFFFFFF.toInt()),
        Tint("grape", 0xFFA855F7.toInt(), 0xFF6D28D9.toInt(), 0xFFFFFFFF.toInt()),
        Tint("emerald", 0xFF34D399.toInt(), 0xFF047857.toInt(), 0xFFFFFFFF.toInt()),
        Tint("amber", 0xFFFBBF24.toInt(), 0xFFD97706.toInt(), 0xFF3B2300.toInt()),
        Tint("graphite", 0xFF6B7280.toInt(), 0xFF374151.toInt(), 0xFFFFFFFF.toInt()),
    )

    /** Light sets used by [MULTI]; dark ones would look like holes next to them. */
    private val MULTI_SET = PRESETS.take(8)

    val IDS: List<String> = listOf(ACCENT, MULTI) + PRESETS.map { it.id } + CUSTOM

    fun of(id: String?): String = if (id in IDS) id!! else ACCENT

    fun preset(id: String): Tint? = PRESETS.firstOrNull { it.id == id }

    /** Tint for one app under [MULTI]; stable for the same [key]. */
    fun multiFor(key: String): Tint = MULTI_SET[Math.floorMod(key.hashCode(), MULTI_SET.size)]

    /** The person's own colour as the tile; the glyph is white or near-black, whichever reads better. */
    fun custom(color: Int): Tint {
        val r = color shr 16 and 0xFF
        val g = color shr 8 and 0xFF
        val b = color and 0xFF
        fun lift(c: Int) = c + ((255 - c) * 0.22f).toInt()
        val top = (0xFF shl 24) or (lift(r) shl 16) or (lift(g) shl 8) or lift(b)
        val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        return Tint(CUSTOM, top, color or (0xFF shl 24), if (lum > 0.6f) 0xFF22262E.toInt() else 0xFFFFFFFF.toInt())
    }

    /** Gradient and glyph derived from a single accent colour. */
    fun fromAccent(accent: Int, dark: Boolean): Tint {
        fun mix(a: Int, b: Int, t: Float): Int {
            val r = ((a shr 16 and 0xFF) * (1 - t) + (b shr 16 and 0xFF) * t).toInt()
            val g = ((a shr 8 and 0xFF) * (1 - t) + (b shr 8 and 0xFF) * t).toInt()
            val bl = ((a and 0xFF) * (1 - t) + (b and 0xFF) * t).toInt()
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        return if (dark) {
            Tint(ACCENT, mix(accent, black, 0.62f), mix(accent, black, 0.8f), mix(accent, white, 0.6f))
        } else {
            Tint(ACCENT, mix(accent, white, 0.88f), mix(accent, white, 0.7f), mix(accent, black, 0.42f))
        }
    }
}
