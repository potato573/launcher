package io.github.potato573.aura.model

/**
 * Outline every app icon is cut to, so icons from different apps look like one family.
 * [cornerFraction] is the corner radius as a fraction of the icon edge; [SYSTEM] keeps
 * whatever shape the system (or the app) drew.
 */
enum class IconShape(val id: String, val cornerFraction: Float) {
    /** Rounded square: corners clearly soft, sides still straight. The default. */
    ROUNDED("rounded", 0.24f),
    SOFT("soft", 0.34f),
    CIRCLE("circle", 0.5f),
    SYSTEM("system", -1f);

    fun radius(size: Float): Float = if (cornerFraction < 0) 0f else size * cornerFraction

    companion object {
        val DEFAULT = ROUNDED
        fun of(id: String?): IconShape = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
