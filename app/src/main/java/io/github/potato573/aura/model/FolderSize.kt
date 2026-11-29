package io.github.potato573.aura.model

/** How big a folder is on the home grid: one cell, or a 2x2 tile that shows its apps. */
enum class FolderSize(val id: String, val span: Int) {
    REGULAR("regular", 1),
    LARGE("large", 2),
    XXL("xxl", 2);

    companion object {
        fun of(id: String?): FolderSize = entries.firstOrNull { it.id == id } ?: REGULAR
    }
}
