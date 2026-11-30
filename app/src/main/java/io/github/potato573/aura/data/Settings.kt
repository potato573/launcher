package io.github.potato573.aura.data

import android.content.Context
import android.content.SharedPreferences
import io.github.potato573.aura.model.ClockStyle
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.IconShape
import io.github.potato573.aura.model.IconTheme
import io.github.potato573.aura.model.TiltMath
import io.github.potato573.aura.model.HomeAction
import io.github.potato573.aura.model.HomeGesture
import io.github.potato573.aura.ui.Palette

/**
 * Every user preference, stored locally in SharedPreferences. Each setting listed here is
 * read by the UI; nothing is stored that is not used.
 */
class Settings(context: Context) {

    private val appContext = context.applicationContext

    /** True while the phone is turned sideways: home grid sizes then come from the landscape pair. */
    val isLandscape: Boolean
        get() = appContext.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    enum class DrawerSort(val id: String) { AZ("az"), ZA("za"), NEWEST("newest") }

    enum class Theme(val id: String) { SYSTEM("system"), LIGHT("light"), DARK("dark") }

    /** How home pages move while swiping. */
    enum class PageEffect(val id: String) {
        SLIDE("slide"), ZOOM("zoom"), TILT("tilt"), CUBE("cube"), FLIP("flip"), DEPTH("depth"), FADE("fade"), FAN("fan"),
    }

    /** Tempo of all animations. */
    enum class Speed(val id: String, val factor: Float) {
        CALM("calm", 0.8f), NORMAL("normal", 1f), SNAPPY("snappy", 1.3f)
    }

    private val sp: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val listeners = LinkedHashSet<() -> Unit>()
    private val spListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        listeners.toList().forEach { it() }
    }

    init {
        sp.registerOnSharedPreferenceChangeListener(spListener)
    }

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    var theme: Theme
        get() = Theme.entries.firstOrNull { it.id == sp.getString(K_THEME, null) } ?: Theme.SYSTEM
        set(value) = sp.edit().putString(K_THEME, value.id).apply()

    var pageEffect: PageEffect
        get() = PageEffect.entries.firstOrNull { it.id == sp.getString(K_EFFECT, null) } ?: PageEffect.SLIDE
        set(value) = sp.edit().putString(K_EFFECT, value.id).apply()

    var animSpeed: Speed
        get() = Speed.entries.firstOrNull { it.id == sp.getString(K_SPEED, null) } ?: Speed.NORMAL
        set(value) = sp.edit().putString(K_SPEED, value.id).apply()

    var haptics: Boolean
        get() = sp.getBoolean(K_HAPTICS, true)
        set(value) = sp.edit().putBoolean(K_HAPTICS, value).apply()

    /** The wallpaper drifts with the pages (parallax). */
    var wallpaperScroll: Boolean
        get() = sp.getBoolean(K_WP_SCROLL, true)
        set(value) = sp.edit().putBoolean(K_WP_SCROLL, value).apply()

    /** A wallpaper of 2-3 pictures that cross-fade as the phone is turned (see TiltWallpaperView). */
    var tiltWallpaper: Boolean
        get() = sp.getBoolean(K_TILT_WP, false)
        set(value) = sp.edit().putBoolean(K_TILT_WP, value).apply()

    /** Degrees of turn for the full change from the first to the last picture. */
    var tiltRange: Int
        get() = sp.getInt(K_TILT_RANGE, TiltMath.DEFAULT_RANGE).coerceIn(TiltMath.MIN_RANGE, TiltMath.MAX_RANGE)
        set(value) = sp.edit().putInt(K_TILT_RANGE, value.coerceIn(TiltMath.MIN_RANGE, TiltMath.MAX_RANGE)).apply()

    /** The picture also shifts a little with the turn, for depth. */
    var tiltParallax: Boolean
        get() = sp.getBoolean(K_TILT_PARALLAX, true)
        set(value) = sp.edit().putBoolean(K_TILT_PARALLAX, value).apply()

    /** Swaps left and right, for phones whose sensor turns the other way. */
    /** Pictures change as vertical slats that flip one after another (true) or cross-fade (false). */
    var tiltSlats: Boolean
        get() = sp.getBoolean(K_TILT_SLATS, true)
        set(value) = sp.edit().putBoolean(K_TILT_SLATS, value).apply()

    var tiltInvert: Boolean
        get() = sp.getBoolean(K_TILT_INVERT, false)
        set(value) = sp.edit().putBoolean(K_TILT_INVERT, value).apply()

    var showIndicator: Boolean
        get() = sp.getBoolean(K_INDICATOR, true)
        set(value) = sp.edit().putBoolean(K_INDICATOR, value).apply()

    var drawerLabels: Boolean
        get() = sp.getBoolean(K_DRAWER_LABELS, true)
        set(value) = sp.edit().putBoolean(K_DRAWER_LABELS, value).apply()

    var clockStyle: ClockStyle
        get() = ClockStyle.of(sp.getString(K_CLOCK_STYLE, null))
        set(value) = sp.edit().putString(K_CLOCK_STYLE, value.id).apply()

    /** Clock size in percent. Wide faces stop growing at the screen edges. */
    var clockScale: Int
        get() = sp.getInt(K_CLOCK_SCALE, 100).coerceIn(MIN_CLOCK_SCALE, MAX_CLOCK_SCALE)
        set(value) = sp.edit().putInt(K_CLOCK_SCALE, value.coerceIn(MIN_CLOCK_SCALE, MAX_CLOCK_SCALE)).apply()

    var clockAlign: io.github.potato573.aura.model.ClockAlign
        get() = io.github.potato573.aura.model.ClockAlign.of(sp.getString(K_CLOCK_ALIGN, null))
        set(value) = sp.edit().putString(K_CLOCK_ALIGN, value.id).apply()

    /** How far the clock sits below the top, 0..100 (each step is 2 dp). */
    var clockOffset: Int
        get() = sp.getInt(K_CLOCK_OFFSET, 0).coerceIn(0, 100)
        set(value) = sp.edit().putInt(K_CLOCK_OFFSET, value.coerceIn(0, 100)).apply()

    /** Music player card on the home screen (shown only while a player has a session). */
    /** Hide the clock while the music bar is on show, so the top of the home is not crowded. */
    var musicHidesClock: Boolean
        get() = sp.getBoolean(K_MUSIC_CLOCK, true)
        set(value) = sp.edit().putBoolean(K_MUSIC_CLOCK, value).apply()

    var musicShow: Boolean
        get() = sp.getBoolean(K_MUSIC_SHOW, true)
        set(value) = sp.edit().putBoolean(K_MUSIC_SHOW, value).apply()

    var musicStyle: io.github.potato573.aura.model.MusicStyle
        get() = io.github.potato573.aura.model.MusicStyle.of(sp.getString(K_MUSIC_STYLE, null))
        set(value) = sp.edit().putString(K_MUSIC_STYLE, value.id).apply()

    var musicPlace: io.github.potato573.aura.model.MusicPlace
        get() = io.github.potato573.aura.model.MusicPlace.of(sp.getString(K_MUSIC_PLACE, null))
        set(value) = sp.edit().putString(K_MUSIC_PLACE, value.id).apply()

    /** Accent taken from the wallpaper's main colour (Android 8.1+), like Material You. */
    var accentAuto: Boolean
        get() = sp.getBoolean(K_ACCENT_AUTO, false)
        set(value) = sp.edit().putBoolean(K_ACCENT_AUTO, value).apply()

    /** Row of the most used apps at the top of the app drawer. */
    var drawerSuggest: Boolean
        get() = sp.getBoolean(K_DRAWER_SUGGEST, true)
        set(value) = sp.edit().putBoolean(K_DRAWER_SUGGEST, value).apply()

    var accent: Int
        get() = sp.getInt(K_ACCENT, Palette.ACCENTS.first())
        set(value) = sp.edit().putInt(K_ACCENT, value).apply()

    /** Grid size of the home. Portrait and landscape each keep their own pair, and their own layout. */
    var homeColumns: Int
        get() = sp.getInt(if (isLandscape) K_HOME_COLUMNS_LAND else K_HOME_COLUMNS, if (isLandscape) 7 else 4).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        set(value) = sp.edit().putInt(if (isLandscape) K_HOME_COLUMNS_LAND else K_HOME_COLUMNS, value.coerceIn(MIN_COLUMNS, MAX_COLUMNS)).apply()

    val portraitColumns: Int get() = sp.getInt(K_HOME_COLUMNS, 4).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    val portraitRows: Int get() = sp.getInt(K_HOME_ROWS, 4).coerceIn(MIN_ROWS, MAX_ROWS)
    val landscapeColumns: Int get() = sp.getInt(K_HOME_COLUMNS_LAND, 7).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    val landscapeRows: Int get() = sp.getInt(K_HOME_ROWS_LAND, 3).coerceIn(MIN_ROWS, MAX_ROWS)

    var homeRows: Int
        get() = sp.getInt(if (isLandscape) K_HOME_ROWS_LAND else K_HOME_ROWS, if (isLandscape) 3 else 4).coerceIn(MIN_ROWS, MAX_ROWS)
        set(value) = sp.edit().putInt(if (isLandscape) K_HOME_ROWS_LAND else K_HOME_ROWS, value.coerceIn(MIN_ROWS, MAX_ROWS)).apply()

    /**
     * Writes the portrait grid whatever the phone's orientation is right now. [homeColumns] and
     * [homeRows] follow the current orientation, so a ready-made setup must not use them.
     */
    fun setPortraitGrid(columns: Int, rows: Int) {
        sp.edit()
            .putInt(K_HOME_COLUMNS, columns.coerceIn(MIN_COLUMNS, MAX_COLUMNS))
            .putInt(K_HOME_ROWS, rows.coerceIn(MIN_ROWS, MAX_ROWS))
            .apply()
    }

    /** Writes the portrait icon size whatever the current orientation is (see [setPortraitGrid]). */
    fun setPortraitIconScale(value: Int) {
        sp.edit().putInt(K_ICON_SCALE, value.coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE)).apply()
    }

    /** Portrait and landscape each keep their own value; landscape starts from a fitting default. */
    val portraitDrawerColumns: Int get() = sp.getInt(K_DRAWER_COLUMNS, 4).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    var drawerColumns: Int
        get() = if (isLandscape) sp.getInt(K_DRAWER_COLUMNS_LAND, (portraitDrawerColumns * 18 / 10)).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        else portraitDrawerColumns
        set(value) = sp.edit().putInt(if (isLandscape) K_DRAWER_COLUMNS_LAND else K_DRAWER_COLUMNS, value.coerceIn(MIN_COLUMNS, MAX_COLUMNS)).apply()

    /** Icon size in percent of the default 54dp. */
    val portraitIconScale: Int get() = sp.getInt(K_ICON_SCALE, 100).coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE)
    var iconScale: Int
        get() = if (isLandscape) sp.getInt(K_ICON_SCALE_LAND, portraitIconScale * 78 / 100).coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE)
        else portraitIconScale
        set(value) = sp.edit().putInt(if (isLandscape) K_ICON_SCALE_LAND else K_ICON_SCALE, value.coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE)).apply()

    /** Strength of the background blur behind open panels, 0 (off) to 100. Android 12+ only. */
    /** Blur the wallpaper ourselves instead of asking the system (for phones where that does nothing). */
    var blurImage: Boolean
        get() = sp.getBoolean(K_BLUR_IMAGE, false)
        set(value) = sp.edit().putBoolean(K_BLUR_IMAGE, value).apply()

    var blurStrength: Int
        get() = sp.getInt(K_BLUR, 40).coerceIn(0, 100)
        set(value) = sp.edit().putInt(K_BLUR, value.coerceIn(0, 100)).apply()

    /** How see-through the glass panels are, in percent. */
    var glassTransparency: Int
        get() = sp.getInt(K_GLASS, 70).coerceIn(MIN_TRANSPARENCY, MAX_TRANSPARENCY)
        set(value) = sp.edit().putInt(K_GLASS, value.coerceIn(MIN_TRANSPARENCY, MAX_TRANSPARENCY)).apply()

    /** Hide the system navigation bar; a swipe from the bottom edge brings it back briefly. */
    /** With the bar hidden: also hide it again at once if a swipe brings it back. */
    var navAlwaysHidden: Boolean
        get() = sp.getBoolean(K_NAV_ALWAYS, false)
        set(value) = sp.edit().putBoolean(K_NAV_ALWAYS, value).apply()

    /** The "your phone will not hide the buttons" notice was shown once already. */
    var navWarned: Boolean
        get() = sp.getBoolean(K_NAV_WARNED, false)
        set(value) = sp.edit().putBoolean(K_NAV_WARNED, value).apply()

    var hideNavBar: Boolean
        get() = sp.getBoolean(K_HIDE_NAV, false)
        set(value) = sp.edit().putBoolean(K_HIDE_NAV, value).apply()

    /** Follow the phone's rotation (landscape too). Off keeps the launcher upright. */
    var rotate: Boolean
        get() = sp.getBoolean(K_ROTATE, true)
        set(value) = sp.edit().putBoolean(K_ROTATE, value).apply()

    /** 0 follows the sensor, 1 stays portrait, 2 stays landscape. Older installs map from the on/off switch. */
    var orientationMode: Int
        get() = sp.getInt(K_ORIENTATION, if (rotate) 0 else 1).coerceIn(0, 2)
        set(value) = sp.edit().putInt(K_ORIENTATION, value.coerceIn(0, 2)).putBoolean(K_ROTATE, value == 0).apply()

    val portraitHomeLabels: Boolean get() = sp.getBoolean(K_HOME_LABELS, true)
    var homeLabels: Boolean
        get() = if (isLandscape) sp.getBoolean(K_HOME_LABELS_LAND, portraitHomeLabels) else portraitHomeLabels
        set(value) = sp.edit().putBoolean(if (isLandscape) K_HOME_LABELS_LAND else K_HOME_LABELS, value).apply()

    var showDock: Boolean
        get() = sp.getBoolean(K_SHOW_DOCK, true)
        set(value) = sp.edit().putBoolean(K_SHOW_DOCK, value).apply()

    /** Month calendar on the home grid (a movable, resizable item). */
    var folderStyle: io.github.potato573.aura.model.FolderStyle
        get() = io.github.potato573.aura.model.FolderStyle.of(sp.getString(K_FOLDER_STYLE, null))
        set(value) = sp.edit().putString(K_FOLDER_STYLE, value.id).apply()

    /** How closed folders look on the home screen. */
    var folderLook: io.github.potato573.aura.model.FolderLook
        get() = io.github.potato573.aura.model.FolderLook.of(sp.getString(K_FOLDER_LOOK, null))
        set(value) = sp.edit().putString(K_FOLDER_LOOK, value.id).apply()

    /** Columns in an open folder; 0 picks by how many apps it holds. */
    var folderColumns: Int
        get() = sp.getInt(K_FOLDER_COLUMNS, 0).coerceIn(0, 5)
        set(value) = sp.edit().putInt(K_FOLDER_COLUMNS, value.coerceIn(0, 5)).apply()

    var showCalendar: Boolean
        get() = sp.getBoolean(K_CALENDAR, false)
        set(value) = sp.edit().putBoolean(K_CALENDAR, value).apply()

    var showClock: Boolean
        get() = sp.getBoolean(K_SHOW_CLOCK, true)
        set(value) = sp.edit().putBoolean(K_SHOW_CLOCK, value).apply()

    /** Search pill on home. Off by default: search lives at the bottom of the drawer. */
    var showSearch: Boolean
        get() = sp.getBoolean(K_SHOW_SEARCH, false)
        set(value) = sp.edit().putBoolean(K_SHOW_SEARCH, value).apply()

    var iconShape: IconShape
        get() = IconShape.of(sp.getString(K_ICON_SHAPE, null))
        set(value) = sp.edit().putString(K_ICON_SHAPE, value.id).apply()

    /** Package of the selected icon pack, or null for the system icons. */
    var iconPack: String?
        get() = sp.getString(K_ICON_PACK, null)?.takeIf { it.isNotBlank() }
        set(value) = sp.edit().putString(K_ICON_PACK, value.orEmpty()).apply()

    /** Monochrome icons tinted to the accent (Android 13+, apps that provide one). */
    /** Games keep the icon they shipped with: no shape, theme colours or pack. */
    var keepGameIcons: Boolean
        get() = sp.getBoolean(K_KEEP_GAME_ICONS, true)
        set(value) = sp.edit().putBoolean(K_KEEP_GAME_ICONS, value).apply()

    var iconCustomColor: Int
        get() = sp.getInt(K_ICON_CUSTOM, DEFAULT_ICON_CUSTOM)
        set(value) = sp.edit().putInt(K_ICON_CUSTOM, value or (0xFF shl 24)).apply()

    var themedIcons: Boolean
        get() = sp.getBoolean(K_THEMED_ICONS, false)
        set(value) = sp.edit().putBoolean(K_THEMED_ICONS, value).apply()

    /** Colour set for themed icons, an id from [IconTheme]. */
    var iconTint: String
        get() = IconTheme.of(sp.getString(K_ICON_TINT, null))
        set(value) = sp.edit().putString(K_ICON_TINT, IconTheme.of(value)).apply()

    /** Notification badges on icons. Needs notification access; off if not granted. */
    var badges: Boolean
        get() = sp.getBoolean(K_BADGES, true)
        set(value) = sp.edit().putBoolean(K_BADGES, value).apply()

    /** Show the number instead of a dot. */
    var badgeNumbers: Boolean
        get() = sp.getBoolean(K_BADGE_NUMBERS, false)
        set(value) = sp.edit().putBoolean(K_BADGE_NUMBERS, value).apply()

    var drawerSort: DrawerSort
        get() = DrawerSort.entries.firstOrNull { it.id == sp.getString(K_DRAWER_SORT, null) } ?: DrawerSort.AZ
        set(value) = sp.edit().putString(K_DRAWER_SORT, value.id).apply()

    /** Show the keyboard as soon as the app drawer opens. */
    var drawerKeyboard: Boolean
        get() = sp.getBoolean(K_DRAWER_KEYBOARD, false)
        set(value) = sp.edit().putBoolean(K_DRAWER_KEYBOARD, value).apply()

    var hiddenApps: Set<ComponentKey>
        get() = sp.getStringSet(K_HIDDEN, emptySet()).orEmpty().mapNotNull { ComponentKey.parse(it) }.toSet()
        set(value) = sp.edit().putStringSet(K_HIDDEN, value.map { it.serialize() }.toSet()).apply()

    /** Apps that ask for the phone's screen lock (PIN, pattern, fingerprint) before opening from AURA. */
    var lockedApps: Set<ComponentKey>
        get() = sp.getStringSet(K_LOCKED, emptySet()).orEmpty().mapNotNull { ComponentKey.parse(it) }.toSet()
        set(value) = sp.edit().putStringSet(K_LOCKED, value.map { it.serialize() }.toSet()).apply()

    fun setLocked(key: ComponentKey, locked: Boolean) {
        lockedApps = if (locked) lockedApps + key else lockedApps - key
    }

    /** Hidden apps are also left out of search results. */
    var hiddenOutOfSearch: Boolean
        get() = sp.getBoolean(K_HIDDEN_SEARCH, false)
        set(value) = sp.edit().putBoolean(K_HIDDEN_SEARCH, value).apply()

    /** Search also lists contacts (needs the contacts permission). */
    var searchContacts: Boolean
        get() = sp.getBoolean(K_SEARCH_CONTACTS, false)
        set(value) = sp.edit().putBoolean(K_SEARCH_CONTACTS, value).apply()

    /** The calendar widget shows the phone's events (needs the calendar permission). */
    var calendarEvents: Boolean
        get() = sp.getBoolean(K_CAL_EVENTS, false)
        set(value) = sp.edit().putBoolean(K_CAL_EVENTS, value).apply()

    /** AURA's weather card is on the home grid. */
    var showWeather: Boolean
        get() = sp.getBoolean(K_WEATHER_SHOW, false)
        set(value) = sp.edit().putBoolean(K_WEATHER_SHOW, value).apply()

    /** Weather unit: true = Celsius. */
    var weatherCelsius: Boolean
        get() = sp.getBoolean(K_WEATHER_C, true)
        set(value) = sp.edit().putBoolean(K_WEATHER_C, value).apply()

    /** Last weather reading, cached so the widget shows something offline. */
    var weatherCache: String?
        get() = sp.getString("weather_cache", null)
        set(value) = sp.edit().putString("weather_cache", value).apply()

    /** Clock and music moved from the fixed top strip onto the grid (done once). */
    var widgetsOnGrid: Boolean
        get() = sp.getBoolean("widgets_on_grid", false)
        set(value) = sp.edit().putBoolean("widgets_on_grid", value).apply()

    /** True once the person has changed anything about the music player. */
    fun musicTouched(): Boolean = sp.contains(K_MUSIC_SHOW) || sp.contains(K_MUSIC_STYLE) || sp.contains(K_MUSIC_PLACE)

    /** One-time repair of a first run that left the home without apps (0.24.0 bug). */
    var starterRepaired: Boolean
        get() = sp.getBoolean("starter_repaired", false)
        set(value) = sp.edit().putBoolean("starter_repaired", value).apply()

    var dockSeeded: Boolean
        get() = sp.getBoolean(K_DOCK_SEEDED, false)
        set(value) = sp.edit().putBoolean(K_DOCK_SEEDED, value).apply()

    /** The "make AURA your home screen" card was dismissed by the user. */
    var defaultPromptDismissed: Boolean
        get() = sp.getBoolean(K_PROMPT_DISMISSED, false)
        set(value) = sp.edit().putBoolean(K_PROMPT_DISMISSED, value).apply()

    fun homeAction(gesture: HomeGesture): HomeAction = HomeAction.of(sp.getString(K_HOME_GESTURE + gesture.id, null), gesture.default)

    fun setHomeAction(gesture: HomeGesture, action: HomeAction) =
        sp.edit().putString(K_HOME_GESTURE + gesture.id, action.id).apply()

    fun setHidden(key: ComponentKey, hidden: Boolean) {
        hiddenApps = if (hidden) hiddenApps + key else hiddenApps - key
    }

    /** Values included in a backup. Only user-facing preferences, never internal state. */
    fun export(): Map<String, Any> = linkedMapOf(
        K_THEME to theme.id,
        K_EFFECT to pageEffect.id,
        K_SPEED to animSpeed.id,
        K_HAPTICS to haptics,
        K_WP_SCROLL to wallpaperScroll,
        K_TILT_WP to tiltWallpaper,
        K_TILT_RANGE to tiltRange,
        K_TILT_PARALLAX to tiltParallax,
        K_TILT_INVERT to tiltInvert,
        K_TILT_SLATS to tiltSlats,
        K_INDICATOR to showIndicator,
        K_DRAWER_LABELS to drawerLabels,
        K_ACCENT to accent,
        K_CLOCK_STYLE to clockStyle.id,
        K_CLOCK_SCALE to clockScale,
        K_CLOCK_ALIGN to clockAlign.id,
        K_CLOCK_OFFSET to clockOffset,
        K_MUSIC_SHOW to musicShow,
        K_MUSIC_CLOCK to musicHidesClock,
        K_MUSIC_STYLE to musicStyle.id,
        K_MUSIC_PLACE to musicPlace.id,
        K_HOME_COLUMNS to sp.getInt(K_HOME_COLUMNS, 4).coerceIn(MIN_COLUMNS, MAX_COLUMNS),
        K_HOME_ROWS to sp.getInt(K_HOME_ROWS, 4).coerceIn(MIN_ROWS, MAX_ROWS),
        K_HOME_COLUMNS_LAND to landscapeColumns,
        K_HOME_ROWS_LAND to landscapeRows,
        K_DRAWER_COLUMNS to portraitDrawerColumns,
        K_DRAWER_COLUMNS_LAND to sp.getInt(K_DRAWER_COLUMNS_LAND, portraitDrawerColumns * 18 / 10).coerceIn(MIN_COLUMNS, MAX_COLUMNS),
        K_ICON_SCALE to portraitIconScale,
        K_ICON_SCALE_LAND to sp.getInt(K_ICON_SCALE_LAND, portraitIconScale * 78 / 100).coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE),
        K_ORIENTATION to orientationMode,
        K_HOME_LABELS_LAND to sp.getBoolean(K_HOME_LABELS_LAND, portraitHomeLabels),
        K_BLUR to blurStrength,
        K_BLUR_IMAGE to blurImage,
        K_GLASS to glassTransparency,
        K_HIDE_NAV to hideNavBar,
        K_ROTATE to rotate,
        K_NAV_ALWAYS to navAlwaysHidden,
        K_HOME_LABELS to portraitHomeLabels,
        K_SHOW_DOCK to showDock,
        K_SHOW_CLOCK to showClock,
        K_ACCENT_AUTO to accentAuto,
        K_DRAWER_SUGGEST to drawerSuggest,
        K_HIDDEN_SEARCH to hiddenOutOfSearch,
        K_SEARCH_CONTACTS to searchContacts,
        K_CAL_EVENTS to calendarEvents,
        K_WEATHER_C to weatherCelsius,
        K_WEATHER_SHOW to showWeather,
        K_LOCKED to lockedApps.joinToString("\n") { it.serialize() },
        K_CALENDAR to showCalendar,
        K_FOLDER_STYLE to folderStyle.id,
        K_FOLDER_COLUMNS to folderColumns,
        K_FOLDER_LOOK to folderLook.id,
        K_SHOW_SEARCH to showSearch,
        K_DRAWER_KEYBOARD to drawerKeyboard,
        K_ICON_SHAPE to iconShape.id,
        K_ICON_PACK to iconPack.orEmpty(),
        K_THEMED_ICONS to themedIcons,
        K_KEEP_GAME_ICONS to keepGameIcons,
        K_ICON_TINT to iconTint,
        K_ICON_CUSTOM to iconCustomColor,
        K_BADGES to badges,
        K_BADGE_NUMBERS to badgeNumbers,
        K_DRAWER_SORT to drawerSort.id,
    ) + HomeGesture.entries.associate { K_HOME_GESTURE + it.id to homeAction(it).id }

    /** Applies backed-up values; unknown keys and wrong types are ignored, ranges are clamped. */
    fun import(values: Map<String, Any>, hidden: Set<ComponentKey>) {
        val e = sp.edit()
        for ((k, v) in values) {
            if (k.startsWith(K_HOME_GESTURE)) {
                if (v is String && HomeAction.entries.any { it.id == v } &&
                    HomeGesture.entries.any { K_HOME_GESTURE + it.id == k }
                ) e.putString(k, v)
                continue
            }
            when (k) {
                K_THEME -> if (v is String && Theme.entries.any { it.id == v }) e.putString(k, v)
                K_EFFECT -> if (v is String && PageEffect.entries.any { it.id == v }) e.putString(k, v)
                K_SPEED -> if (v is String && Speed.entries.any { it.id == v }) e.putString(k, v)
                K_HAPTICS, K_WP_SCROLL, K_INDICATOR, K_DRAWER_LABELS -> if (v is Boolean) e.putBoolean(k, v)
                K_TILT_WP, K_TILT_PARALLAX, K_TILT_INVERT, K_TILT_SLATS -> if (v is Boolean) e.putBoolean(k, v)
                K_TILT_RANGE -> if (v is Int) e.putInt(k, v.coerceIn(TiltMath.MIN_RANGE, TiltMath.MAX_RANGE))
                K_CLOCK_STYLE -> if (v is String && ClockStyle.entries.any { it.id == v }) e.putString(k, v)
                K_CLOCK_ALIGN -> if (v is String && io.github.potato573.aura.model.ClockAlign.entries.any { it.id == v }) e.putString(k, v)
                K_MUSIC_SHOW -> if (v is Boolean) e.putBoolean(k, v)
                K_MUSIC_CLOCK, K_CALENDAR -> if (v is Boolean) e.putBoolean(k, v)
                K_FOLDER_STYLE -> if (v is String && io.github.potato573.aura.model.FolderStyle.entries.any { it.id == v }) e.putString(k, v)
                K_FOLDER_LOOK -> if (v is String && io.github.potato573.aura.model.FolderLook.entries.any { it.id == v }) e.putString(k, v)
                K_FOLDER_COLUMNS -> if (v is Int) e.putInt(k, v.coerceIn(0, 5))
                K_MUSIC_STYLE -> if (v is String && io.github.potato573.aura.model.MusicStyle.entries.any { it.id == v }) e.putString(k, v)
                K_MUSIC_PLACE -> if (v is String && io.github.potato573.aura.model.MusicPlace.entries.any { it.id == v }) e.putString(k, v)
                K_CLOCK_OFFSET -> if (v is Int) e.putInt(k, v.coerceIn(0, 100))
                K_CLOCK_SCALE -> if (v is Int) e.putInt(k, v.coerceIn(MIN_CLOCK_SCALE, MAX_CLOCK_SCALE))
                K_ICON_SHAPE -> if (v is String && IconShape.entries.any { it.id == v }) e.putString(k, v)
                K_DRAWER_SORT -> if (v is String && DrawerSort.entries.any { it.id == v }) e.putString(k, v)
                K_ICON_TINT -> if (v is String && v in IconTheme.IDS) e.putString(k, v)
                K_ICON_PACK -> if (v is String && v.length < 256) e.putString(k, v)
                K_ACCENT, K_ICON_CUSTOM -> if (v is Int) e.putInt(k, v)
                K_HOME_COLUMNS, K_HOME_COLUMNS_LAND, K_DRAWER_COLUMNS, K_DRAWER_COLUMNS_LAND -> if (v is Int) e.putInt(k, v.coerceIn(MIN_COLUMNS, MAX_COLUMNS))
                K_HOME_ROWS, K_HOME_ROWS_LAND -> if (v is Int) e.putInt(k, v.coerceIn(MIN_ROWS, MAX_ROWS))
                K_ICON_SCALE, K_ICON_SCALE_LAND -> if (v is Int) e.putInt(k, v.coerceIn(MIN_ICON_SCALE, MAX_ICON_SCALE))
                K_BLUR -> if (v is Int) e.putInt(k, v.coerceIn(0, 100))
                K_BLUR_IMAGE -> if (v is Boolean) e.putBoolean(k, v)
                K_GLASS -> if (v is Int) e.putInt(k, v.coerceIn(MIN_TRANSPARENCY, MAX_TRANSPARENCY))
                K_ORIENTATION -> if (v is Int) e.putInt(k, v.coerceIn(0, 2))
                K_HIDE_NAV, K_ROTATE, K_NAV_ALWAYS, K_HOME_LABELS, K_HOME_LABELS_LAND, K_SHOW_DOCK, K_SHOW_CLOCK, K_SHOW_SEARCH, K_DRAWER_KEYBOARD, K_THEMED_ICONS, K_KEEP_GAME_ICONS, K_BADGES, K_BADGE_NUMBERS, K_ACCENT_AUTO, K_DRAWER_SUGGEST, K_HIDDEN_SEARCH, K_SEARCH_CONTACTS, K_CAL_EVENTS, K_WEATHER_C, K_WEATHER_SHOW ->
                    if (v is Boolean) e.putBoolean(k, v)
            }
        }
        (values[K_LOCKED] as? String)?.let { v ->
            e.putStringSet(K_LOCKED, v.split('\n').mapNotNull { ComponentKey.parse(it)?.serialize() }.toSet())
        }
        e.putStringSet(K_HIDDEN, hidden.map { it.serialize() }.toSet())
        e.putBoolean(K_DOCK_SEEDED, true)
        e.apply()
    }

    companion object {
        private const val FILE = "aura_settings"
        const val K_THEME = "theme"
        const val K_ACCENT = "accent"
        const val K_HOME_GESTURE = "home_gesture_"
        const val K_CLOCK_SCALE = "clock_scale"
        const val K_CLOCK_ALIGN = "clock_align"
        const val K_CLOCK_OFFSET = "clock_offset"
        const val K_MUSIC_SHOW = "music_show"
        const val K_MUSIC_CLOCK = "music_hides_clock"
        // Starts with "clock_" so a change takes the light apply path.
        const val K_CALENDAR = "clock_calendar"
        const val K_FOLDER_STYLE = "folder_style"
        const val K_FOLDER_COLUMNS = "folder_columns"
        const val K_FOLDER_LOOK = "folder_look"
        const val K_MUSIC_STYLE = "music_style"
        const val K_MUSIC_PLACE = "music_place"
        const val MIN_CLOCK_SCALE = 60
        const val MAX_CLOCK_SCALE = 150
        const val K_CLOCK_STYLE = "clock_style"
        const val K_EFFECT = "page_effect"
        const val K_SPEED = "anim_speed"
        const val K_HAPTICS = "haptics"
        const val K_WP_SCROLL = "wallpaper_scroll"
        const val K_TILT_WP = "tilt_wallpaper"
        const val K_TILT_RANGE = "tilt_range"
        const val K_TILT_PARALLAX = "tilt_parallax"
        const val K_TILT_INVERT = "tilt_invert"
        const val K_TILT_SLATS = "tilt_slats"
        const val K_INDICATOR = "show_indicator"
        const val K_DRAWER_LABELS = "drawer_labels"
        const val K_HOME_COLUMNS = "home_columns"
        const val K_HOME_ROWS = "home_rows"
        const val K_HOME_COLUMNS_LAND = "home_columns_land"
        const val K_HOME_ROWS_LAND = "home_rows_land"
        const val K_DRAWER_COLUMNS = "drawer_columns"
        const val K_ICON_SCALE = "icon_scale"
        const val K_ICON_SCALE_LAND = "icon_scale_land"
        const val K_DRAWER_COLUMNS_LAND = "drawer_columns_land"
        const val K_HOME_LABELS_LAND = "home_labels_land"
        const val K_ORIENTATION = "orientation_mode"
        const val K_BLUR = "blur_strength"
        const val K_BLUR_IMAGE = "blur_image"
        const val K_GLASS = "glass_transparency"
        const val K_HIDE_NAV = "hide_nav_bar"
        const val K_ROTATE = "rotate_home"
        const val K_NAV_ALWAYS = "nav_always_hidden"
        const val K_NAV_WARNED = "nav_warned"
        const val K_HOME_LABELS = "home_labels"
        const val K_SHOW_DOCK = "show_dock"
        const val K_SHOW_CLOCK = "show_clock"
        const val K_ACCENT_AUTO = "accent_auto"
        const val K_DRAWER_SUGGEST = "drawer_suggest"
        const val K_SHOW_SEARCH = "show_search_home"
        const val K_ICON_SHAPE = "icon_shape"
        const val K_ICON_PACK = "icon_pack"
        const val K_THEMED_ICONS = "themed_icons"
        const val K_KEEP_GAME_ICONS = "keep_game_icons"
        const val K_ICON_TINT = "icon_tint"
        const val K_ICON_CUSTOM = "icon_custom_color"
        const val K_BADGES = "badges"
        const val K_BADGE_NUMBERS = "badge_numbers"
        const val K_DRAWER_SORT = "drawer_sort"
        const val K_DRAWER_KEYBOARD = "drawer_keyboard"
        const val K_HIDDEN = "hidden_apps"
        const val K_LOCKED = "locked_apps"
        const val K_HIDDEN_SEARCH = "hidden_out_of_search"
        const val K_SEARCH_CONTACTS = "search_contacts"
        const val K_CAL_EVENTS = "calendar_events"
        const val K_WEATHER_C = "weather_celsius"
        const val K_WEATHER_SHOW = "weather_show"
        const val K_DOCK_SEEDED = "dock_seeded"
        const val K_PROMPT_DISMISSED = "default_prompt_dismissed"

        const val MIN_COLUMNS = 3
        const val MAX_COLUMNS = 8
        const val MIN_ROWS = 3
        const val MAX_ROWS = 6
        /** The colour of the "custom" icon theme until the person picks one. */
        val DEFAULT_ICON_CUSTOM: Int = 0xFF3D6BE0.toInt()

        const val MIN_ICON_SCALE = 80
        const val MAX_ICON_SCALE = 120
        const val MIN_TRANSPARENCY = 10
        const val MAX_TRANSPARENCY = 100
    }
}
