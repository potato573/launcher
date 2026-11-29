package io.github.potato573.aura.model

/** Gestures on empty home screen space. */
enum class HomeGesture(val id: String, val default: HomeAction) {
    SWIPE_UP("swipe_up", HomeAction.DRAWER),
    SWIPE_DOWN("swipe_down", HomeAction.NOTIFICATIONS),
    DOUBLE_TAP("double_tap", HomeAction.NONE),
    PINCH("pinch", HomeAction.SETTINGS),
}

/** What a home gesture does. [minSdk] hides actions the phone cannot do. */
enum class HomeAction(val id: String, val minSdk: Int = 26) {
    NONE("none"),
    DRAWER("drawer"),
    SEARCH("search"),
    NOTIFICATIONS("notifications"),
    QUICK_SETTINGS("quick_settings"),
    WIDGETS("widgets"),
    WALLPAPER("wallpaper"),
    SETTINGS("settings"),
    LOCK_SCREEN("lock_screen");

    companion object {
        fun of(id: String?, fallback: HomeAction): HomeAction = entries.firstOrNull { it.id == id } ?: fallback
    }
}
