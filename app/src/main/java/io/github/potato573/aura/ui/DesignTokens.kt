package io.github.potato573.aura.ui

/**
 * Shared design values that are not part of [Palette] (which depends on theme and accent).
 * Pure Kotlin on purpose: unit-tested on the JVM. See docs/AURA-design-token-plan.md.
 *
 * Colours here replace literals that were repeated with exactly the same value, so using
 * them changes nothing on screen. [Radius], [Spacing] and [TypeScale] are proposed scales for
 * later steps; nothing uses them yet.
 */
object DesignTokens {
    /** Text and icons drawn on a light wallpaper. */
    val ON_WALLPAPER_DARK: Int = 0xFF15161A.toInt()

    /** Text and icons drawn on a dark wallpaper. */
    val ON_WALLPAPER_LIGHT: Int = 0xFFFFFFFF.toInt()

    /** Errors, destructive targets and the notification badge. */
    val DANGER: Int = 0xFFE5484D.toInt()

    /** The default accent (first entry of Palette.ACCENTS, "Indigo"). */
    val ACCENT_DEFAULT: Int = 0xFF5468FF.toInt()

    /** The blue gradient behind the picker/preview tiles (a fresh array each call). */
    fun pickerGradient(): IntArray = intArrayOf(0xFF2563EB.toInt(), 0xFF60A5FA.toInt(), 0xFF3B4FD8.toInt())
}

/** Corner radii in dp (proposed; not applied yet). */
object Radius {
    const val CONTROL = 16
    const val CARD = 24
    const val SHEET = 28
}

/** Spacing steps in dp (proposed; not applied yet). */
object Spacing {
    const val XXS = 2
    const val XS = 4
    const val SM = 6
    const val MD = 8
    const val LG = 12
    const val XL = 16
    const val XXL = 20
    const val XXXL = 24
    const val HUGE = 32
}

/** Text sizes in sp (proposed; not applied yet). The clock keeps its own sizes. */
object TypeScale {
    const val CAPTION = 12f
    const val LABEL = 13f
    const val BODY = 14f
    const val BODY_STRONG = 15f
    const val TITLE = 16f
    const val HEADLINE = 20f
    const val DISPLAY = 24f
}
