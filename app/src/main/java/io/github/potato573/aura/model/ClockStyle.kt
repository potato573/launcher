package io.github.potato573.aura.model

/** The clock faces offered on the home screen. [id] is what is stored and backed up. */
enum class ClockStyle(
    val id: String,
    /** Horizontal extent of the drawing in design units; limits how far it can be enlarged. */
    val left: Float,
    val right: Float,
    val centred: Boolean = false,
) {
    CLASSIC("classic", 20f, 260f),
    CENTER("center", 55f, 305f, centred = true),
    STACK("stack", 20f, 344f),
    ANALOG("analog", 24f, 346f),
    WORDS("words", 20f, 300f),
    CARDS("cards", 46f, 314f, centred = true),
    PIXEL("pixel", 20f, 320f),
    RING("ring", 98f, 262f, centred = true),
    DAY("day", 20f, 340f),
    CALENDAR("calendar", 20f, 340f),
    OUTLINE("outline", 20f, 300f),
    DUO("duo", 20f, 320f),
    MINI("mini", 55f, 305f, centred = true),
    DOTS("dots", 98f, 262f, centred = true),
    WEEK("week", 20f, 340f),
    ARC("arc", 80f, 280f, centred = true),
    NEON("neon", 20f, 300f),
    BINARY("binary", 40f, 320f);

    companion object {
        fun of(id: String?): ClockStyle = entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}
