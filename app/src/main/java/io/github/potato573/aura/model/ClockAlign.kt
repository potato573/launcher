package io.github.potato573.aura.model

/** Where the clock sits across the screen. [AUTO] keeps each face's own placement; [FREE] puts the clock on the home grid like a widget. */
enum class ClockAlign(val id: String) {
    AUTO("auto"), LEFT("left"), CENTER("center"), RIGHT("right"), FREE("free");

    companion object {
        fun of(id: String?): ClockAlign = entries.firstOrNull { it.id == id } ?: AUTO
    }
}
