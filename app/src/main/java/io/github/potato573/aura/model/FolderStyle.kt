package io.github.potato573.aura.model

/** How an open folder looks. Applies to every folder. */
enum class FolderStyle(val id: String) {
    /** Card in the middle of the screen, growing out of the folder icon. */
    CARD("card"),
    /** Panel that slides up from the bottom edge. */
    SHEET("sheet"),
    /** No card at all: the apps float over the blurred home. */
    FLOAT("float"),
    /** Wide card with four columns across the screen. */
    WIDE("wide");

    companion object {
        fun of(id: String?): FolderStyle = entries.firstOrNull { it.id == id } ?: CARD
    }
}
