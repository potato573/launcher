package io.github.potato573.aura.model

/** How a closed folder looks on the home screen. Applies to every folder. */
enum class FolderLook(val id: String) {
    /** Rounded tile that follows the icon shape. */
    TILE("tile"),
    /** Round disc. */
    CIRCLE("circle"),
    /** Clear glass with only an outline. */
    OUTLINE("outline"),
    /** No background: the four apps sit loose. */
    BARE("bare"),
    /** A tile with two more tiles peeking out behind it. */
    STACK("stack");

    companion object {
        fun of(id: String?): FolderLook = entries.firstOrNull { it.id == id } ?: TILE
    }
}
