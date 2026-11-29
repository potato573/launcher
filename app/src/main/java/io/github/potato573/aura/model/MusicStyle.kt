package io.github.potato573.aura.model

/**
 * Looks for the music player on the home screen. Sizes are in dp: [heightDp] always, [widthDp]
 * only for shapes that are not full width (squares, circles, posters), which sit centred.
 */
enum class MusicStyle(val id: String, val heightDp: Int, val hasProgress: Boolean, val widthDp: Int = 0) {
    PILL("pill", 76, false),
    SLIM("slim", 64, true),
    CARD("card", 112, false),
    BUBBLE("bubble", 60, false),
    WAVE("wave", 64, false),
    SQUARE("square", 204, false, widthDp = 172),
    CIRCLE("circle", 152, true, widthDp = 152),
    DISC("disc", 112, false),
    POSTER("poster", 184, false, widthDp = 136),
    LEAF("leaf", 88, false),
    HEX("hex", 84, false),
    STACK("stack", 92, false),
    BAR("bar", 46, true),
    NOTCH("notch", 72, true),
    BADGE("badge", 104, false, widthDp = 104);

    companion object {
        fun of(id: String?): MusicStyle = entries.firstOrNull { it.id == id } ?: PILL
    }
}

/** Where the player sits on the home screen. */
enum class MusicPlace(val id: String) {
    TOP("top"), BOTTOM("bottom"), FREE("free");

    companion object {
        fun of(id: String?): MusicPlace = entries.firstOrNull { it.id == id } ?: TOP
    }
}
