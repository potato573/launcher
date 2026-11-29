package io.github.potato573.aura.ui

import android.app.Activity
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.Toast
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.anim.Motion
import io.github.potato573.aura.anim.Spring
import io.github.potato573.aura.anim.SpringAnimator
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.data.IconCache
import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.model.AppItem
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.DropLogic
import io.github.potato573.aura.model.FolderItem
import io.github.potato573.aura.model.HomeItem
import io.github.potato573.aura.model.HomeAction
import io.github.potato573.aura.model.HomeGesture
import io.github.potato573.aura.model.HomeLayout
import io.github.potato573.aura.model.ShortcutItem
import io.github.potato573.aura.model.WidgetItem
import io.github.potato573.aura.util.Edges
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.imeBottomCompat
import io.github.potato573.aura.util.lerp
import io.github.potato573.aura.util.progress
import io.github.potato573.aura.util.systemBarsCompat
import kotlin.math.abs

/**
 * The home screen. Framework [Activity] (no AppCompat) to keep startup lean.
 *
 * Rendering is event-driven: nothing animates or redraws unless the user touches the screen,
 * the app list changes or the clock ticks (TextClock only ticks while visible).
 */
class LauncherActivity : Activity(), LauncherRoot.Host {

    private val app by lazy { AuraApp.of(this) }
    private val settings get() = app.settings
    private val usage by lazy { io.github.potato573.aura.data.AppUsage(this) }
    private val store get() = app.layoutStore

    /** The store whose changes this screen is currently bound to (portrait and landscape have their own). */
    private var listenedStore: io.github.potato573.aura.data.LayoutStore? = null

    private fun syncStore() {
        val now = store
        if (listenedStore === now) return
        listenedStore?.flush()
        listenedStore?.removeListener(layoutListener)
        now.addListener(layoutListener)
        listenedStore = now
    }
    private val repo get() = app.apps
    private val icons get() = app.icons
    private lateinit var actions: AppActions

    private lateinit var root: LauncherRoot
    private lateinit var home: HomeView
    private lateinit var drawer: DrawerView
    private lateinit var palette: Palette

    private var popup: PopupMenuView? = null
    private var openFolder: FolderView? = null
    private var clockPicker: ClockPickerView? = null
    private var musicPicker: MusicPickerView? = null
    private var folderPicker: FolderPickerView? = null

    // ---- Widgets ------------------------------------------------------------------------

    private val widgetHost get() = app.widgetHost
    private val widgetManager by lazy { android.appwidget.AppWidgetManager.getInstance(this) }
    /** Live widget views by widget id, reused across rebinds so widgets keep their state. */
    private val widgetViews = HashMap<Int, View>()
    private var widgetPicker: WidgetPickerView? = null
    private var widgetEditor: WidgetEditView? = null
    private var pendingWidgetId = -1
    private var pendingWidgetPage = 0
    private lateinit var drag: DragController
    private var resumed = false
    private var launchedFromDrawer = false
    private var wallpaperDarkText = false
    private var navInsets = Edges.NONE
    private val main = Handler(Looper.getMainLooper())

    // ---- Glass blur -------------------------------------------------------------------

    private var blurOn = false
    private var imageBlur = false
    private lateinit var blurView: WallpaperBlurView
    private lateinit var tiltView: TiltWallpaperView
    private var tiltWasActive = false
    private var lastTiltRevision = -1
    private val tiltOn: Boolean get() = ::tiltView.isInitialized && tiltView.active
    private var blurMax = 0
    private var lastBlurRadius = -1
    private var lastHomeBlur = -1f
    private var popupLevel = 0f
    private var folderLevel = 0f
    private var stopWatchingBlur: () -> Unit = {}

    // ---- Drawer motion ----------------------------------------------------------------

    override var drawerProgress = 0f
        private set

    // ---- App launch motion ---------------------------------------------------------------

    /** 0 = launcher at rest, 1 = launcher pushed back behind a starting app. */
    private val launchSpring by lazy {
        SpringAnimator(Spring.STIFFNESS_MEDIUM, 0.9f, 0.002f, root) { applyLaunchMotion(it) }
    }
    private var leftForApp = false
    private val launchSafety = Runnable {
        // The app never took over (it crashed or was blocked): bring the launcher back.
        if (!leftForApp) endLaunchMotion()
    }

    private fun applyLaunchMotion(p: Float) {
        // The home recedes slightly while the app grows out of the icon, then returns with
        // a soft overshoot when the user comes back.
        val s = 1f - 0.06f * p
        root.scaleX = s
        root.scaleY = s
        root.alpha = 1f - 0.55f * p
    }

    /** The launcher zooms gently towards the viewer while the app opens out of its icon. */
    private fun startLaunchMotion(from: View) {
        val r = anchorRect(from)
        root.pivotX = r.centerX().toFloat()
        root.pivotY = r.centerY().toFloat()
        root.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        launchSpring.spring.dampingRatio = 1f
        launchSpring.animateTo(1f) { root.setLayerType(View.LAYER_TYPE_NONE, null) }
        main.removeCallbacks(launchSafety)
        main.postDelayed(launchSafety, 1500)
    }

    /** Settles the launcher back to normal (springs in when it comes into view again). */
    private fun endLaunchMotion() {
        main.removeCallbacks(launchSafety)
        if (launchSpring.spring.value <= 0.001f && root.alpha == 1f) return
        root.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        launchSpring.spring.dampingRatio = 0.72f
        launchSpring.animateTo(0f) { root.setLayerType(View.LAYER_TYPE_NONE, null) }
    }

    private val drawerSpring by lazy {
        SpringAnimator(Spring.STIFFNESS_MEDIUM, 0.9f, 0.0005f, root) { applyDrawerProgress(it) }
    }

    // ---- Lifecycle --------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actions = AppActions(this)
        palette = Palette.from(this, settings)
        setupWindow()

        root = LauncherRoot(this)
        // Bottom layer: the tilt wallpaper (gone unless the feature is on and has pictures).
        tiltView = TiltWallpaperView(this)
        root.addView(tiltView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        home = HomeView(this)
        drawer = DrawerView(this, icons)
        root.addView(home, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        blurView = WallpaperBlurView(this)
        root.addView(blurView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        WallpaperBlur.load(this) { if (!isDestroyed) { applyLandscapeBackground(); applySettings() } }
        root.addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.host = this
        drag = DragController(root, dragHost)
        root.touchInterceptor = { slideSelect(it) || drag.onTouch(it) }
        setContentView(root)
        // Keep focus off the (hidden) search field until the drawer is opened.
        root.isFocusableInTouchMode = true
        root.requestFocus()

        wireHome()
        wireDrawer()
        root.setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) applyDrawerProgress(drawerProgress)
        }

        applySettings()
        applyDrawerProgress(0f)

        widgetHost.onProvidersChanged = { bindHome(store.layout) }
        if (savedInstanceState == null) cleanUpWidgetIds()
        settings.addListener(settingsListener)
        io.github.potato573.aura.badge.Badges.addListener(badgeListener)
        syncStore()
        if (!repo.isLoaded) {
            val overlay = LoadingOverlay(this, getString(R.string.loading_apps))
            root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            overlay.begin()
            loadingOverlay = overlay
        }
        repo.addListener(appsListener)
        repo.start()
        observeWallpaper()
        // Battery saver and some system settings switch window blur off and on at runtime.
        stopWatchingBlur = Glass.watchAvailability(this) { applySettings() }
    }

    override fun onStart() {
        super.onStart()
        widgetHost.startSafely()
        if (AppActions.hasNotificationAccess(this)) io.github.potato573.aura.music.MediaState.attach(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PENDING_WIDGET, pendingWidgetId)
        outState.putInt(STATE_PENDING_PAGE, pendingWidgetPage)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        pendingWidgetId = savedInstanceState.getInt(STATE_PENDING_WIDGET, -1)
        pendingWidgetPage = savedInstanceState.getInt(STATE_PENDING_PAGE, 0)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        applyLandscapeBackground()
        tiltView.start()
        // New pictures were picked while the settings were open: they are not a setting, so check here.
        if (settings.tiltWallpaper && TiltWallpaperStore.revision != lastTiltRevision) {
            settingsDirty = false
            applySettings()
        } else if (settingsDirty) {
            settingsDirty = false
            applyChanges()
        }
        leftForApp = false
        refreshCalendarEvents()
        refreshWeather(force = false)
        // In case the uninstall dialog gave no result at all.
        pendingUninstall?.let { watchUninstall(it); pendingUninstall = null }
        endLaunchMotion()
        updateDefaultPrompt()
        reconnectBadges()
    }

    /** After an update the system may not rebind the listener on its own: ask once. */
    private fun reconnectBadges() {
        if (!settings.badges || io.github.potato573.aura.badge.Badges.connected) return
        if (!AppActions.hasNotificationAccess(this)) return
        try {
            android.service.notification.NotificationListenerService.requestRebind(
                android.content.ComponentName(this, io.github.potato573.aura.badge.BadgeService::class.java),
            )
        } catch (e: Exception) {
            // Not allowed right now; the system binds it on its own later.
        }
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        tiltView.stop()
        if (launchSpring.spring.value > 0.001f || launchSpring.spring.target > 0.5f) leftForApp = true
        store.flush()
    }

    override fun onStop() {
        super.onStop()
        // Coming back from an app should land on home, not the drawer it was opened from.
        if (launchedFromDrawer) {
            launchedFromDrawer = false
            closeDrawer(animate = false)
        }
        popup?.dismiss()
        openFolder?.close(animate = false)
        clockPicker?.dismiss()
        musicPicker?.dismiss()
        folderPicker?.dismiss()
        widgetPicker?.dismiss()
        widgetEditor?.close()
        widgetHost.stopSafely()
        io.github.potato573.aura.music.MediaState.detach()
    }

    override fun onDestroy() {
        super.onDestroy()
        settings.removeListener(settingsListener)
        io.github.potato573.aura.badge.Badges.removeListener(badgeListener)
        listenedStore?.removeListener(layoutListener)
        listenedStore = null
        repo.removeListener(appsListener)
        drawerSpring.cancel()
        main.removeCallbacks(launchSafety)
        stopWatchingBlur()
        if (Build.VERSION.SDK_INT >= 27) {
            try {
                WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallpaperListener as WallpaperManager.OnColorsChangedListener)
            } catch (e: Exception) {
                // Not registered (e.g. wallpaper service unavailable).
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Intent.ACTION_MAIN) return
        // Home button. If we were already in front, step back one level; otherwise reset
        // silently so the user returns to a clean home screen.
        val animate = resumed
        when {
            drag.isActive -> Unit
            widgetEditor != null -> widgetEditor?.close()
            widgetPicker != null -> widgetPicker?.dismiss()
            clockPicker != null -> clockPicker?.dismiss()
            musicPicker != null -> musicPicker?.dismiss()
            folderPicker != null -> folderPicker?.dismiss()
            popup != null -> popup?.dismiss()
            openFolder != null -> openFolder?.close(animate)
            drawerProgress > 0f -> closeDrawer(animate)
            home.workspace.currentPage != 0 -> home.workspace.snapToPage(0, animate)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // A launcher never finishes on back.
        when {
            drag.isActive -> Unit
            widgetEditor != null -> widgetEditor?.close()
            widgetPicker != null -> widgetPicker?.dismiss()
            clockPicker != null -> clockPicker?.dismiss()
            musicPicker != null -> musicPicker?.dismiss()
            folderPicker != null -> folderPicker?.dismiss()
            popup != null -> popup?.dismiss()
            openFolder != null -> openFolder?.close()
            drawerProgress > 0f -> closeDrawer()
            home.workspace.currentPage != 0 -> home.workspace.snapToPage(0)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Dark/light switch or rotation: refresh in place, no activity restart. Sizes are only
        // known after the new layout pass, so the home grid is bound once more then.
        openFolder?.close(animate = false)
        syncStore()
        applyLandscapeBackground()
        applySettings()
        home.post { home.post { if (!isFinishing) bindHome(store.layout) } }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == AppActions.REQUEST_HOME_ROLE) updateDefaultPrompt()
        if (requestCode == REQUEST_WALLPAPER_PICK) {
            val picked = data?.data
            if (resultCode == RESULT_OK && picked != null) {
                startActivity(Intent(this, WallpaperSetActivity::class.java).setData(picked)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
            return
        }
        if (requestCode == REQUEST_UNLOCK) {
            val p = pendingUnlock
            pendingUnlock = null
            if (resultCode == RESULT_OK && p != null) openNow(p.first, p.second, p.third)
        }
        if (requestCode == AppActions.REQUEST_UNINSTALL) {
            // Some systems report "cancelled" even after removing the app: always check.
            pendingUninstall?.let { watchUninstall(it) }
            pendingUninstall = null
        }
        onWidgetResult(requestCode, resultCode, data)
    }

    // ---- Uninstalling -----------------------------------------------------------------

    private var pendingUninstall: AppEntry? = null
    private var uninstallWatch: Runnable? = null

    /**
     * Back from the system uninstall dialog: check every quarter second for a few seconds
     * whether the app is gone, and if so take its icons away at once (with the remove
     * animation) instead of waiting for the system's slow broadcast.
     */
    private fun watchUninstall(entry: AppEntry) {
        uninstallWatch?.let { root.removeCallbacks(it) }
        val until = android.os.SystemClock.uptimeMillis() + 6000
        val tick = object : Runnable {
            override fun run() {
                if (isDestroyed) return
                val pkg = entry.key.packageName
                if (repo.get(entry.key) == null) return
                if (!repo.isInstalled(pkg, entry.user)) {
                    val views = ArrayList<View>()
                    for (page in home.workspace.pages) for (i in 0 until page.childCount) {
                        val c = page.getChildAt(i)
                        val it = (c as? IconView)?.item
                        if (it is AppItem && it.key.packageName == pkg || it is ComponentKey && it.packageName == pkg) views += c
                    }
                    for (i in 0 until home.dock.childCount) {
                        val c = home.dock.getChildAt(i)
                        if (((c as? IconView)?.item as? ComponentKey)?.packageName == pkg) views += c
                    }
                    if (views.isEmpty()) repo.forgetPackage(pkg, entry.user)
                    else {
                        var left = views.size
                        views.forEach { v -> playRemove(v) { if (--left == 0) repo.forgetPackage(pkg, entry.user) } }
                    }
                    return
                }
                if (android.os.SystemClock.uptimeMillis() < until) root.postDelayed(this, 250)
            }
        }
        uninstallWatch = tick
        root.post(tick)
    }

    // ---- Window & insets --------------------------------------------------------------

    private fun setupWindow() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    /**
     * Optionally hides the navigation bar (sticky immersive mode): it slides in on a swipe
     * from the bottom edge and hides itself again. This is what gives the buttonless look on
     * phones whose system does not allow full-screen gestures for third-party launchers.
     */
    private fun applyNavBarMode() {
        val hide = settings.hideNavBar
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (hide) {
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(WindowInsets.Type.navigationBars())
            } else {
                c.show(WindowInsets.Type.navigationBars())
            }
        } else {
            @Suppress("DEPRECATION")
            val flags = window.decorView.systemUiVisibility
            val nav = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (hide) flags or nav else flags and nav.inv()
        }
        root.requestApplyInsets()
        if (hide) window.decorView.postDelayed({ warnIfBarStays() }, 1600)
    }

    /**
     * Some phones (several Xiaomi/HyperOS builds) do not let a home app hide the buttons.
     * When the bar is still there well after we asked, say so once and point to the way out.
     */
    private fun warnIfBarStays() {
        if (isFinishing || isDestroyed || !settings.hideNavBar || settings.navWarned || Build.VERSION.SDK_INT < 30) return
        if (!hasWindowFocus()) return
        val insets = window.decorView.rootWindowInsets ?: return
        if (!insets.isVisible(WindowInsets.Type.navigationBars())) return
        settings.navWarned = true
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.nav_warn_title)
            .setMessage(R.string.nav_warn_body)
            .setPositiveButton(R.string.nav_warn_open) { _, _ ->
                try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (e: Exception) { }
            }
            .setNegativeButton(R.string.permission_close, null)
            .show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Another window (a dialog, the shade) may have brought the bar back.
        if (hasFocus && settings.hideNavBar) applyNavBarMode()
    }

    /** "Always hidden": a swipe may show the bar, but it goes away again at once. */
    private fun keepNavHidden(visible: Boolean) {
        if (visible && settings.hideNavBar && settings.navAlwaysHidden) {
            window.decorView.postDelayed({ if (settings.hideNavBar && settings.navAlwaysHidden) applyNavBarMode() }, 350)
        }
    }

    private fun applyInsets(insets: WindowInsets) {
        val bars = insets.systemBarsCompat()
        // With the navigation bar hidden the screen never makes room for it, even while a system
        // dialog shows it for a moment: otherwise the whole home screen jumps up and back.
        val navBottom = if (settings.hideNavBar) {
            0
        } else if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.stableInsetBottom
        }
        navInsets = Edges(bars.left, bars.top, bars.right, navBottom)
        if (Build.VERSION.SDK_INT >= 30) keepNavHidden(insets.isVisible(WindowInsets.Type.navigationBars()))
        home.setPadding(bars.left, bars.top, bars.right, navBottom)
        drawer.setPadding(bars.left, 0, bars.right, 0)
        drawer.setInsets(bars.top, maxOf(navBottom, insets.imeBottomCompat()))
    }

    private var lastLightBars: Boolean? = null

    private fun updateSystemBars() {
        val lightBars = if (drawerProgress > 0.5f) !palette.isDark else wallpaperDarkText
        // Called every animation frame: only talk to the window when the value flips.
        if (lightBars == lastLightBars) return
        lastLightBars = lightBars
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (lightBars) mask else 0, mask)
        } else {
            @Suppress("DEPRECATION")
            val base = window.decorView.systemUiVisibility and
                (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR).inv()
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (lightBars) {
                base or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            } else {
                base
            }
        }
    }

    // ---- Wallpaper contrast -----------------------------------------------------------

    private val wallpaperListener: Any? = if (Build.VERSION.SDK_INT >= 27) {
        WallpaperManager.OnColorsChangedListener { colors, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) {
                onWallpaperColors(colors)
                WallpaperBlur.load(this, force = true) { if (!isDestroyed) { applyLandscapeBackground(); applySettings() } }
            }
        }
    } else {
        null
    }

    private fun observeWallpaper() {
        if (Build.VERSION.SDK_INT < 27) return
        val wm = WallpaperManager.getInstance(this)
        try {
            wm.addOnColorsChangedListener(wallpaperListener as WallpaperManager.OnColorsChangedListener, main)
        } catch (e: Exception) {
            return
        }
        // getWallpaperColors is a binder call that may compute colours: keep it off the UI thread.
        app.io.post {
            val colors = try {
                wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            } catch (e: Exception) {
                null
            }
            main.post { if (!isDestroyed) onWallpaperColors(colors) }
        }
    }

    private fun onWallpaperColors(colors: WallpaperColors?) {
        // While the tilt wallpaper covers the system one, its own picture decides the text colour.
        if (tiltOn) return
        val dark = when {
            colors == null || Build.VERSION.SDK_INT < 27 -> false
            // The system's own hint (public since Android 12).
            Build.VERSION.SDK_INT >= 31 -> colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            // Older: a clearly light dominant colour means dark text reads better.
            else -> colors.primaryColor.luminance() > 0.62f
        }
        if (dark == wallpaperDarkText) return
        wallpaperDarkText = dark
        applyHomeColors()
        bindHome(store.layout)
    }

    // ---- Settings ---------------------------------------------------------------------

    /** Settings changed while another screen (the settings) is on top: apply once on return. */
    private var settingsDirty = false

    private val settingsListener: () -> Unit = {
        if (resumed) applyChanges() else settingsDirty = true
    }

    /** Clock and music-player settings only touch a few views; they must not redo the whole home. */
    /**
     * Clock, music and calendar are widgets on the grid like any other: one rule for adding,
     * holding, moving and removing. The old fixed strip at the top stays empty.
     */
    private fun applyClockMusic() {
        if (!::home.isInitialized) return
        moveWidgetsToGrid()
        home.clockBlock.visibility = View.GONE
        home.music.wanted = false
        clockGrid?.style = settings.clockStyle
        musicGrid?.style = settings.musicStyle
        syncGridItem(ClockView.PROVIDER, ClockView.WIDGET_ID, settings.showClock, 2)
        syncGridItem(MusicView.PROVIDER, MusicView.WIDGET_ID, settings.musicShow, 1)
        syncGridItem(CalendarView.PROVIDER, CalendarView.WIDGET_ID, settings.showCalendar, 3)
        syncGridItem(WeatherView.PROVIDER, WeatherView.WIDGET_ID, settings.showWeather, 2)
        weatherGrid?.celsius = settings.weatherCelsius
    }

    /**
     * One-time move from the fixed strip: the clock goes across the top of the first page and
     * the player under it (or onto the last row, if it sat at the bottom); icons move down.
     * A player the person never set up is not added; it can be added from the widget list.
     */
    private fun moveWidgetsToGrid() {
        if (settings.widgetsOnGrid) return
        settings.widgetsOnGrid = true
        val cols = settings.homeColumns
        val rows = settings.homeRows
        val hadClock = settings.showClock && settings.clockAlign != io.github.potato573.aura.model.ClockAlign.FREE
        val place = settings.musicPlace
        val keepMusic = settings.musicShow && settings.musicTouched()
        if (!keepMusic) settings.musicShow = false
        store.update { start ->
            var l = start
            var y = 0
            if (hadClock) {
                l = l.insertWidgetRow(ClockView.WIDGET_ID, ClockView.PROVIDER, minOf(cols, 4), 2, 0, cols, rows)
                y = 2
            }
            if (keepMusic && place != io.github.potato573.aura.model.MusicPlace.FREE) {
                val row = if (place == io.github.potato573.aura.model.MusicPlace.BOTTOM) rows - 1 else y
                l = l.insertWidgetRow(MusicView.WIDGET_ID, MusicView.PROVIDER, minOf(cols, 4), 1, row, cols, rows)
            }
            l
        }
    }

    private fun refreshClockVisibility() {
        if (::home.isInitialized) home.clockBlock.visibility = View.GONE
    }

    private var musicGrid: MusicView? = null

    /** The player as a grid item: one per layout, added or taken off as the setting says. */
    private fun syncGridItem(provider: String, widgetId: Int, want: Boolean, rowsSpan: Int) {
        if (!::home.isInitialized) return
        val has = store.layout.widgets().any { it.provider == provider }
        val cols = settings.homeColumns
        val rows = settings.homeRows
        if (want && !has) {
            store.update { it.addWidget(widgetId, provider, 0L, minOf(cols, 4), rowsSpan, cols, rows, home.workspace.currentPage) }
        } else if (!want && has) {
            store.update { l -> l.widgets().filter { it.provider == provider }.fold(l) { acc, w -> acc.remove(w.id) } }
        }
    }

    private var clockGrid: ClockView? = null

    private fun clockGridView(): View {
        val v = clockGrid ?: ClockView(this).apply {
            embedded = true
            style = settings.clockStyle
            onTimeClick = { actions.openAlarms() }
            onDateClick = { actions.openCalendar() }
            setOnLongClickListener { openWidgetEditor(ClockView.WIDGET_ID, it); true }
            home.styleClock(this, wallpaperDarkText, palette)
        }.also { clockGrid = it }
        (v.parent as? ViewGroup)?.removeView(v)
        return v
    }

    private var calendarGrid: CalendarView? = null

    private fun calendarGridView(): View {
        val v = calendarGrid ?: CalendarView(this).apply {
            setColors(wallpaperDarkText, palette)
            setOnClickListener { showAgenda(it) }
            setOnLongClickListener { openWidgetEditor(CalendarView.WIDGET_ID, it); true }
        }.also { calendarGrid = it; refreshCalendarEvents() }
        (v.parent as? ViewGroup)?.removeView(v)
        return v
    }

    // ---- Weather ------------------------------------------------------------------------

    private var weatherGrid: WeatherView? = null
    private var weatherBusy = false

    private fun weatherGridView(): View {
        val v = weatherGrid ?: WeatherView(this).apply {
            setColors(wallpaperDarkText, palette)
            celsius = settings.weatherCelsius
            reading = io.github.potato573.aura.data.Weather.Reading.decode(settings.weatherCache)
            setOnClickListener {
                if (!io.github.potato573.aura.data.Weather.allowed(this@LauncherActivity)) {
                    askPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION, REQ_PERM_LOCATION)
                } else refreshWeather(force = true)
            }
            setOnLongClickListener { openWidgetEditor(WeatherView.WIDGET_ID, it); true }
        }.also { weatherGrid = it; refreshWeather(force = false) }
        (v.parent as? ViewGroup)?.removeView(v)
        return v
    }

    /** Updates the weather card; a fresh reading is fetched when the last one is over 30 minutes old. */
    private fun refreshWeather(force: Boolean) {
        val view = weatherGrid ?: return
        val W = io.github.potato573.aura.data.Weather
        if (!W.allowed(this)) {
            view.needsPermission = true
            return
        }
        view.needsPermission = false
        val cached = io.github.potato573.aura.data.Weather.Reading.decode(settings.weatherCache)
        view.reading = cached
        if (weatherBusy) return
        if (!force && cached != null && System.currentTimeMillis() - cached.at < 30 * 60 * 1000L) return
        weatherBusy = true
        view.loading = cached == null
        withLocation { loc ->
            if (loc == null) {
                weatherBusy = false
                view.loading = false
                if (force) Snackbar.show(root, palette, getString(R.string.weather_location_off), navInsets.bottom)
                return@withLocation
            }
            val ctx = applicationContext
            app.io.post {
                val fresh = W.fetch(ctx, loc)
                runOnUiThread {
                    weatherBusy = false
                    if (fresh != null) settings.weatherCache = fresh.encode()
                    weatherGrid?.loading = false
                    weatherGrid?.reading = fresh ?: cached
                }
            }
        }
    }

    /** The phone's rough position: the last known one, or one fresh network fix. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun withLocation(done: (android.location.Location?) -> Unit) {
        io.github.potato573.aura.data.Weather.lastLocation(this)?.let { return done(it) }
        val lm = getSystemService(android.location.LocationManager::class.java) ?: return done(null)
        val provider = listOf(android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.FUSED_PROVIDER, android.location.LocationManager.GPS_PROVIDER)
            .firstOrNull { try { lm.isProviderEnabled(it) } catch (e: Exception) { false } } ?: return done(null)
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(provider, null, mainExecutor) { done(it) }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, object : android.location.LocationListener {
                    override fun onLocationChanged(location: android.location.Location) = done(location)
                    @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) = Unit
                    override fun onProviderEnabled(p: String) = Unit
                    override fun onProviderDisabled(p: String) = done(null)
                }, android.os.Looper.getMainLooper())
            }
        } catch (e: Exception) {
            done(null)
        }
    }

    // ---- Calendar agenda -------------------------------------------------------------

    private fun refreshCalendarEvents() {
        val view = calendarGrid ?: return
        if (!settings.calendarEvents || !io.github.potato573.aura.data.CalendarEvents.allowed(this)) {
            view.eventDays = emptySet()
            return
        }
        val ctx = applicationContext
        app.io.post {
            val days = io.github.potato573.aura.data.CalendarEvents.daysThisMonth(ctx)
            runOnUiThread { if (!isDestroyed) calendarGrid?.eventDays = days }
        }
    }

    /** Tap on the calendar: the coming events in AURA's own menu, or the offer to show them. */
    private fun showAgenda(v: View) {
        if (popup != null || drag.isActive) return
        val anchor = anchorRect(v)
        val open = PopupMenuView.Entry(getDrawable(R.drawable.ic_calendar), getString(R.string.agenda_open)) { actions.openCalendar() }
        if (!settings.calendarEvents || !io.github.potato573.aura.data.CalendarEvents.allowed(this)) {
            showPopup(anchor, listOf(PopupMenuView.Entry(getDrawable(R.drawable.ic_event), getString(R.string.agenda_allow)) {
                askPermission(android.Manifest.permission.READ_CALENDAR, REQ_PERM_CALENDAR)
            }), listOf(open))
            return
        }
        val ctx = applicationContext
        app.io.post {
            val events = io.github.potato573.aura.data.CalendarEvents.upcoming(ctx)
            runOnUiThread {
                if (isDestroyed || popup != null) return@runOnUiThread
                val day = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault())
                val time = android.text.format.DateFormat.getTimeFormat(this)
                val rows = events.map { e ->
                    val utc = java.util.TimeZone.getTimeZone("UTC")
                    val whenText = if (e.allDay) {
                        day.timeZone = utc
                        day.format(java.util.Date(e.begin)) + " · " + getString(R.string.agenda_all_day)
                    } else {
                        day.timeZone = java.util.TimeZone.getDefault()
                        day.format(java.util.Date(e.begin)) + " · " + time.format(java.util.Date(e.begin))
                    }
                    PopupMenuView.Entry(getDrawable(R.drawable.ic_event), "$whenText   ${e.title}") {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, e.id)))
                        } catch (x: Exception) { actions.openCalendar() }
                    }
                }.ifEmpty { listOf(PopupMenuView.Entry(getDrawable(R.drawable.ic_event), getString(R.string.agenda_empty)) { actions.openCalendar() }) }
                showPopup(anchor, rows, listOf(open))
            }
        }
    }

    private fun askPermission(permission: String, request: Int) {
        if (checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            onPermission(request, true)
        } else {
            requestPermissions(arrayOf(permission), request)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!ok) Snackbar.show(root, palette, getString(R.string.perm_denied), navInsets.bottom)
        onPermission(requestCode, ok)
    }

    private fun onPermission(request: Int, ok: Boolean) {
        when (request) {
            REQ_PERM_CALENDAR -> { settings.calendarEvents = ok; refreshCalendarEvents() }
            REQ_PERM_CONTACTS -> { settings.searchContacts = ok; drawer.contactsEnabled = ok }
            REQ_PERM_LOCATION -> refreshWeather(force = true)
        }
    }

    private fun musicGridView(): View {
        val v = musicGrid ?: MusicView(this, live = true, embedded = true).apply {
            style = settings.musicStyle
            setColors(wallpaperDarkText, palette)
            setOnLongClickListener { openWidgetEditor(MusicView.WIDGET_ID, it); true }
        }.also { musicGrid = it }
        (v.parent as? ViewGroup)?.removeView(v)
        return v
    }

    private var lastHeavySig: String? = null

    private fun heavySig(): String =
        settings.export().filterKeys { !it.startsWith("music_") && !it.startsWith("clock_") && !it.startsWith("folder_") }.toString()

    /** Full re-apply only when something other than clock or music changed. */
    private fun applyChanges() {
        if (::home.isInitialized && lastHeavySig != null && heavySig() == lastHeavySig) applyClockMusic() else applySettings()
    }

    /** Redraws icons (only their badges change; no rebind). */
    private val badgeListener: () -> Unit = { invalidateIcons(root) }

    private fun invalidateIcons(v: View) {
        if (v is IconView) v.invalidate()
        else if (v is ViewGroup) for (i in 0 until v.childCount) invalidateIcons(v.getChildAt(i))
    }

    private fun baseIconSize() = dp(54) * settings.iconScale / 100

    private val landscape: Boolean
        get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private val homeLabelsOn: Boolean get() = settings.homeLabels

    /** In landscape the wallpaper stays fixed to the phone's body: the same picture, turned back, behind the home. */
    private class BodyFixedWallpaper(private val bmp: android.graphics.Bitmap, private val rotation: Int) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            WallpaperBlur.drawBodyFixed(canvas, bmp, b.width().toFloat(), b.height().toFloat(), rotation, paint)
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
    }

    private fun applyLandscapeBackground() {
        if (!::root.isInitialized) return
        val sharp = WallpaperBlur.sharp
        if (!landscape || sharp == null) {
            if (root.background != null) root.background = null
            return
        }
        @Suppress("DEPRECATION")
        val rot = windowManager.defaultDisplay.rotation
        root.background = BodyFixedWallpaper(sharp, rot)
    }

    private fun applyOrientation() {
        applyLandscapeBackground()
        requestedOrientation = when (settings.orientationMode) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER
        }
    }

    private fun applySettings() {
        lastHeavySig = heavySig()
        palette = Palette.from(this, settings)
        lastLightBars = null
        applyNavBarMode()
        blurOn = palette.blur
        imageBlur = Glass.useImage(this, settings)
        blurView.strength = settings.blurStrength / 100f
        applyTilt()
        if (::home.isInitialized) updateBlurOffset(home.workspace.currentPage.toFloat())
        blurMax = Glass.maxRadius(this, settings)
        lastBlurRadius = -1
        lastHomeBlur = -1f
        updateBlur()
        drawer.applyPalette(palette)
        drawer.setColumns(settings.drawerColumns)
        drawer.setIconSize(baseIconSize())
        icons.setSize(baseIconSize())
        icons.setConfig(iconConfig())
        IconView.badgesEnabled = settings.badges
        IconView.badgeNumbers = settings.badgeNumbers
        IconView.badgeColor = palette.accent
        IconView.folderCorner = settings.iconShape.cornerFraction.takeIf { it >= 0 } ?: 0.24f
        IconView.folderLook = settings.folderLook
        applyOrientation()
        home.dock.iconSize = baseIconSize()
        applyClockMusic()
        home.setSections(false, settings.showSearch && !landscape, settings.showDock)
        refreshClockVisibility()
        Motion.speed = settings.animSpeed.factor
        home.workspace.effect = settings.pageEffect
        home.workspace.wallpaperScroll = settings.wallpaperScroll
        home.indicator.dotsEnabled = settings.showIndicator
        drawer.setLabels(settings.drawerLabels)
        drawer.contactsEnabled = settings.searchContacts
        applyHomeColors()
        val cols = settings.homeColumns
        val rows = settings.homeRows
        // A smaller grid must never lose items: reflow moves them to free cells/pages.
        store.update { it.reflow(cols, rows) }
        bindHome(store.layout)
        refreshDrawerApps()
        updateSystemBars()
    }

    private fun iconConfig(): IconCache.IconConfig = iconConfigOf(settings, palette)

    /** Switches the tilt wallpaper on or off and hands it the current settings and pictures. */
    private fun applyTilt() {
        val on = settings.tiltWallpaper
        // The pictures are only kept in memory while the feature is on.
        if (on && !TiltWallpaperStore.loadedOnce && !TiltWallpaperStore.loading && TiltWallpaperStore.filledSlots(this) > 0) {
            TiltWallpaperStore.load(this) { if (!isDestroyed) applySettings() }
        }
        tiltView.range = settings.tiltRange.toFloat()
        tiltView.parallax = settings.tiltParallax
        tiltView.inverted = settings.tiltInvert
        tiltView.slats = settings.tiltSlats
        tiltView.configure(on, TiltWallpaperStore.layers)
        if (!on && TiltWallpaperStore.layers.isNotEmpty()) TiltWallpaperStore.release()
        lastTiltRevision = TiltWallpaperStore.revision
        if (resumed) tiltView.start()
        val active = tiltView.active
        if (active) {
            wallpaperDarkText = TiltWallpaperStore.darkTop
        } else if (tiltWasActive) {
            refreshSystemWallpaperColors()
        }
        tiltWasActive = active
    }

    /** Back to the system wallpaper: read its colours again so text contrast matches it. */
    private fun refreshSystemWallpaperColors() {
        if (Build.VERSION.SDK_INT < 27) return
        val wm = WallpaperManager.getInstance(this)
        app.io.post {
            val colors = try {
                wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            } catch (e: Exception) {
                null
            }
            main.post { if (!isDestroyed) onWallpaperColors(colors) }
        }
    }

    private fun applyHomeColors() {
        home.applyWallpaperContrast(wallpaperDarkText, palette)
        musicGrid?.setColors(wallpaperDarkText, palette)
        clockGrid?.let { home.styleClock(it, wallpaperDarkText, palette) }
        calendarGrid?.setColors(wallpaperDarkText, palette)
        weatherGrid?.setColors(wallpaperDarkText, palette)
    }

    // ---- Data binding -----------------------------------------------------------------

    private val layoutListener: (HomeLayout) -> Unit = { bindHome(it) }
    private var loadingOverlay: LoadingOverlay? = null

    /** The first app list arrived: the loading screen leaves and the home screen pops in. */
    private fun endLoading() {
        val overlay = loadingOverlay ?: return
        loadingOverlay = null
        val animated = overlay.isVisibleToUser
        overlay.finish(onReveal = { if (animated) playHomeEntry() }, onGone = { root.removeView(overlay) })
    }

    private fun playHomeEntry() {
        val speed = Motion.speed.coerceIn(0.4f, 2.5f)
        listOf(home.workspace, home.dock).forEachIndexed { i, v ->
            v.alpha = 0f
            v.scaleX = 0.9f
            v.scaleY = 0.9f
            v.translationY = dp(18f)
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setStartDelay(((90L + i * 70L) / speed).toLong())
                .setDuration((520 / speed).toLong())
                .setInterpolator(android.view.animation.OvershootInterpolator(1.05f))
                .withEndAction { v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f; v.translationY = 0f }
                .start()
        }
    }

    private val appsListener: (List<AppEntry>) -> Unit = { list ->
        bindHome(store.layout)
        endLoading()
        refreshDrawerApps()
        // Warm icons: home first (visible right away), then the drawer.
        val layoutKeys = store.layout.allKeys()
        icons.preload(list.filter { it.key in layoutKeys } + list.filter { it.key !in layoutKeys })
    }

    private fun refreshDrawerApps() {
        val hidden = settings.hiddenApps
        val all = repo.apps
        val sorted = when (settings.drawerSort) {
            Settings.DrawerSort.AZ -> all
            Settings.DrawerSort.ZA -> all.asReversed()
            Settings.DrawerSort.NEWEST -> all.sortedByDescending { it.info.firstInstallTime }
        }
        val visible = sorted.filter { it.key !in hidden }
        drawer.setApps(visible, if (settings.hiddenOutOfSearch) visible else all)
        drawer.setSuggestions(if (settings.drawerSuggest) usage.top(visible, { it.key }, 8) else emptyList())
        drawer.indexed = settings.drawerSort == Settings.DrawerSort.AZ
    }

    private fun refreshSuggestions() {
        if (!settings.drawerSuggest) return drawer.setSuggestions(emptyList())
        val hidden = settings.hiddenApps
        drawer.setSuggestions(usage.top(repo.apps.filter { it.key !in hidden }, { it.key }, 8))
    }

    private fun homeLabelColor() = if (wallpaperDarkText) DesignTokens.ON_WALLPAPER_DARK else IconView.LABEL_ON_WALLPAPER
    private fun folderTileColor() = if (wallpaperDarkText) 0x40FFFFFF else 0x33FFFFFF

    private fun ensurePages(layout: HomeLayout) {
        val ws = home.workspace
        val pageCount = maxOf(1, layout.pageCount)
        while (ws.childCount < pageCount) {
            ws.addView(CellLayout(this).apply {
                columns = settings.homeColumns
                rows = settings.homeRows
                setPadding(dp(8), dp(8), dp(8), 0)
                isLongClickable = true
                setOnLongClickListener { v -> showHomeMenu(v); true }
                @Suppress("ClickableViewAccessibility")
                setOnTouchListener { _, ev ->
                    doubleTap.onTouchEvent(ev)
                    false
                }
            })
        }
        home.indicator.count = ws.childCount
    }

    private fun bindHome(layout: HomeLayout) {
        if (!::home.isInitialized) return
        // While an icon is in the air the grid must stay as the user sees it; only new pages
        // are added. The full rebind happens when the drag ends.
        if (::drag.isInitialized && (drag.isActive || drag.isArmed) || widgetEditor?.isMoving == true) {
            ensurePages(layout)
            return
        }
        val ws = home.workspace
        val cols = settings.homeColumns
        val rows = settings.homeRows
        val pageCount = maxOf(1, layout.pageCount)
        ensurePages(layout)
        while (ws.childCount > pageCount) ws.removeViewAt(ws.childCount - 1)
        val iconSize = fittedHomeIconSize()
        ws.pages.forEachIndexed { index, page ->
            page.columns = cols
            page.rows = rows
            page.iconPx = iconSize
            page.setPadding(dp(8), dp(8), dp(8), 0)
            page.removeAllViews()
            for (item in layout.itemsOn(index)) {
                val view = (if (item is WidgetItem) widgetView(item, page) else createHomeIcon(item, iconSize)) ?: continue
                page.addView(view, CellLayout.LayoutParams(item.cell.x, item.cell.y, item.spanX, item.spanY, (item as? WidgetItem)?.fx ?: 0, (item as? WidgetItem)?.fy ?: 0))
            }
        }
        val liveIds = layout.widgets().mapTo(HashSet()) { it.widgetId }
        widgetViews.keys.retainAll(liveIds)
        widgetEditor?.let { editor ->
            val current = layout.item(editor.item.id) as? WidgetItem
            if (current == null) editor.close() else {
                editor.item = current
                editor.post { editor.refreshFrame() }
            }
        }
        home.indicator.count = pageCount
        if (ws.currentPage >= pageCount) ws.snapToPage(pageCount - 1, animate = false)
        bindDock(layout)
    }

    /** Icons shrink if the user picked more rows/columns than comfortably fit the screen. */
    private fun fittedHomeIconSize(): Int {
        val base = baseIconSize()
        val page = home.workspace.pages.firstOrNull() ?: return base
        if (page.cellWidth <= 0 || page.cellHeight <= 0) return base
        val labelSpace = if (homeLabelsOn) dp(26) else dp(8)
        return minOf(base, page.cellWidth - dp(12), page.cellHeight - labelSpace).coerceAtLeast(if (landscape) dp(22) else dp(32))
    }

    private fun createHomeIcon(item: HomeItem, iconSize: Int): View? {
        val v = IconView(this)
        v.iconSize = iconSize
        v.showLabel = homeLabelsOn
        v.folderSize = (item as? FolderItem)?.size?.ordinal ?: 0
        v.setColors(homeLabelColor(), onWallpaper = true, folderColor = folderTileColor())
        v.item = item
        when (item) {
            is AppItem -> {
                val entry = repo.get(item.key) ?: return null
                v.bindApp(entry, icons)
                v.setOnClickListener { launch(entry, v, fromDrawer = false) }
                v.setOnLongClickListener { showAppMenu(entry, v, homeItem = item, inDock = false); true }
            }
            is FolderItem -> {
                val apps = item.apps.mapNotNull { repo.get(it) }
                if (apps.isEmpty()) return null
                v.bindFolder(item.title.ifEmpty { getString(R.string.folder_default_name) }, apps, icons)
                v.setOnClickListener { openFolder(item, v) }
                v.setOnLongClickListener { showFolderMenu(item, v); true }
            }
            is ShortcutItem -> {
                val user = repo.userFor(item.userSerial)
                val info = user?.let { actions.pinnedShortcut(item.packageName, item.shortcutId, it) }
                val bmp = info?.let { shortcutBitmap(it, iconSize) }
                v.showPreview(bmp, info?.shortLabel?.toString() ?: item.label)
                v.setOnClickListener { info?.let { i -> actions.startShortcut(i, v) } }
                v.setOnLongClickListener { showShortcutMenu(item, v, bmp); true }
            }
            is WidgetItem -> return null
        }
        return v
    }

    private val shortcutBitmaps = HashMap<String, Bitmap>()

    /** The shortcut's own icon, drawn once per size and kept so rebinding the home stays cheap. */
    private fun shortcutBitmap(info: android.content.pm.ShortcutInfo, size: Int): Bitmap? {
        val key = "${info.`package`}/${info.id}/$size"
        shortcutBitmaps[key]?.let { return it }
        val d = actions.shortcutIcon(info) ?: return null
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(android.graphics.Canvas(bmp))
        shortcutBitmaps[key] = bmp
        return bmp
    }

    private fun showShortcutMenu(item: ShortcutItem, v: IconView, bmp: Bitmap?) {
        if (popup != null || drag.isActive) return
        haptic(v)
        showPopup(anchorRect(v), emptyList(), listOf(
            PopupMenuView.Entry(getDrawable(R.drawable.ic_remove), getString(R.string.remove_from_home)) {
                playRemove(v) {
                    store.update { it.remove(item.id) }
                    repo.userFor(item.userSerial)?.let { actions.unpin(item.packageName, item.shortcutId, it) }
                }
            },
        ))
        drag.arm(DropLogic.Source.Grid(item.id), v, bmp, root.lastTouchX, root.lastTouchY)
    }

    private fun bindDock(layout: HomeLayout) {
        val dock = home.dock
        dock.removeAllViews()
        for (key in layout.dock) {
            val entry = repo.get(key) ?: continue
            val v = IconView(this)
            v.iconSize = baseIconSize()
            v.showLabel = false
            v.item = key
            v.bindApp(entry, icons)
            v.setColors(homeLabelColor(), onWallpaper = true)
            v.setOnClickListener { launch(entry, v, fromDrawer = false) }
            v.setOnLongClickListener { showAppMenu(entry, v, homeItem = null, inDock = true); true }
            dock.addView(v)
        }
        // An empty dock stays visible (as a quiet shelf) so apps can be dragged into it.
        dock.visibility = if (settings.showDock) View.VISIBLE else View.GONE
    }

    private fun wireHome() {
        home.clock.onTimeClick = { actions.openAlarms() }
        home.clock.onDateClick = { actions.openCalendar() }
        home.clock.setOnLongClickListener { v -> showClockPicker(v); true }
        home.music.setOnLongClickListener { v -> showMusicPicker(v, onGrid = false); true }
        home.music.onPresence = { refreshClockVisibility() }
        home.searchPill.setOnClickListener { openDrawer(withKeyboard = true) }
        home.workspace.onScroll = { pos ->
            home.indicator.position = pos
            updateBlurOffset(pos)
        }
        home.workspace.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) main.post { bindHome(store.layout) }
        }
        home.promptAction.setOnClickListener { AppActions.requestDefaultLauncher(this) }
        home.promptClose.setOnClickListener {
            settings.defaultPromptDismissed = true
            updateDefaultPrompt()
        }
    }

    private fun updateDefaultPrompt() {
        val show = !settings.defaultPromptDismissed && !AppActions.isDefaultLauncher(this)
        home.prompt.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun wireDrawer() {
        drawer.onLaunch = { entry, v -> launch(entry, v, fromDrawer = true) }
        drawer.onOpenSetting = { action ->
            val ok = try {
                startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: Exception) {
                // Some phones lack a page: the main settings screen is the safe fallback.
                try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)); true } catch (e2: Exception) { false }
            }
            if (ok) {
                drawer.hideKeyboard()
                launchedFromDrawer = true
            }
        }
        drawer.onWebSearch = { target, query ->
            if (actions.searchWeb(target, query)) {
                drawer.hideKeyboard()
                launchedFromDrawer = true
            }
        }
        drawer.onCategoryFolder = { title, apps -> askCategoryFolder(title, apps) }
        drawer.onLongPress = { entry, v -> showAppMenu(entry, v, homeItem = null, inDock = false, fromDrawer = true) }
    }

    // ---- Actions ----------------------------------------------------------------------

    private var pendingUnlock: Triple<AppEntry, View, Boolean>? = null

    private fun launch(entry: AppEntry, from: View, fromDrawer: Boolean) {
        if (entry.key in settings.lockedApps) {
            // App lock: the phone's own screen lock (PIN, pattern, fingerprint) confirms first.
            val km = getSystemService(android.app.KeyguardManager::class.java)
            @Suppress("DEPRECATION")
            val ask = if (km?.isDeviceSecure == true) km.createConfirmDeviceCredentialIntent(getString(R.string.lock_title, entry.label), null) else null
            if (ask != null) {
                pendingUnlock = Triple(entry, from, fromDrawer)
                @Suppress("DEPRECATION")
                startActivityForResult(ask, REQUEST_UNLOCK)
                return
            }
            Snackbar.show(root, palette, getString(R.string.lock_no_screen_lock), navInsets.bottom)
        }
        openNow(entry, from, fromDrawer)
    }

    private fun openNow(entry: AppEntry, from: View, fromDrawer: Boolean) {
        if (actions.launch(entry, from)) {
            if (fromDrawer) launchedFromDrawer = true
            usage.recordLaunch(entry.key)
        }
    }

    private var fingerDown = false
    private var popupSpatial = false
    private var popupFocus = false
    private var blurredViews: List<View> = emptyList()

    /**
     * A circular menu opens under a finger that is still down: sliding onto a button lights it,
     * lifting there chooses it. Returns true while the gesture belongs to the menu.
     */
    private fun slideSelect(ev: MotionEvent): Boolean {
        val m = popup
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fingerDown = true
                m?.sliding = false
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fingerDown = false
        }
        if (m == null || !m.sliding || m.ownGesture) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> m.hover(ev.rawX, ev.rawY)
            MotionEvent.ACTION_UP -> m.finishSlide()
            MotionEvent.ACTION_CANCEL -> m.cancelSlide()
        }
        return true
    }

    private fun haptic(v: View) {
        if (settings.haptics) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun anchorRect(v: View): Rect {
        val r = Rect()
        if (v is IconView) v.iconBounds(r) else r.set(0, 0, v.width, v.height)
        val vLoc = IntArray(2)
        val rootLoc = IntArray(2)
        v.getLocationInWindow(vLoc)
        root.getLocationInWindow(rootLoc)
        r.offset(vLoc[0] - rootLoc[0], vLoc[1] - rootLoc[1])
        return r
    }

    private fun showAppMenu(
        entry: AppEntry,
        v: IconView,
        homeItem: AppItem?,
        inDock: Boolean,
        fromDrawer: Boolean = false,
        folder: FolderItem? = null,
    ) {
        if (popup != null || drag.isActive) return
        haptic(v)
        val shortcuts = actions.shortcuts(entry).map { info ->
            PopupMenuView.Entry(actions.shortcutIcon(info), info.shortLabel ?: "", tintIcon = false) {
                launchedFromDrawer = fromDrawer
                actions.startShortcut(info, v)
            }
        }
        val list = ArrayList<PopupMenuView.Entry>()
        val layout = store.layout
        when {
            fromDrawer && !layout.contains(entry.key) -> list += PopupMenuView.Entry(getDrawable(R.drawable.ic_add), getString(R.string.add_to_home)) {
                addToHome(entry.key)
            }
            homeItem != null -> list += PopupMenuView.Entry(getDrawable(R.drawable.ic_remove), getString(R.string.remove_from_home)) {
                playRemove(v) { store.update { it.remove(homeItem.id) } }
            }
            inDock -> list += PopupMenuView.Entry(getDrawable(R.drawable.ic_remove), getString(R.string.remove_from_home)) {
                playRemove(v) { store.update { it.removeFromDock(entry.key) } }
            }
            folder != null -> list += PopupMenuView.Entry(getDrawable(R.drawable.ic_remove), getString(R.string.remove_from_home)) {
                playRemove(v) {
                    openFolder?.close(animate = false)
                    store.update { it.removeFromFolder(folder.id, entry.key, settings.homeColumns, settings.homeRows, toGrid = false) }
                }
            }
        }
        list += PopupMenuView.Entry(getDrawable(R.drawable.ic_edit), getString(R.string.edit_icon)) {
            startActivity(IconEditActivity.intent(this, entry.key))
        }
        list += PopupMenuView.Entry(getDrawable(R.drawable.ic_info), getString(R.string.app_info)) { actions.openAppInfo(entry) }
        if (fromDrawer) {
            list += PopupMenuView.Entry(getDrawable(R.drawable.ic_hide), getString(R.string.hide_app)) { hideApp(entry) }
        }
        if (actions.canUninstall(entry)) {
            list += PopupMenuView.Entry(getDrawable(R.drawable.ic_delete), getString(R.string.uninstall)) { pendingUninstall = entry; actions.uninstall(entry) }
        }
        showPopup(anchorRect(v), shortcuts, list, focus = v)
        val source = when {
            homeItem != null -> DropLogic.Source.Grid(homeItem.id)
            inDock -> DropLogic.Source.Dock(entry.key)
            folder != null -> DropLogic.Source.InFolder(folder.id, entry.key)
            fromDrawer && !layout.contains(entry.key) -> DropLogic.Source.External(entry.key)
            // Already on the home screen: dragging it out of the drawer moves it, wherever it is now.
            fromDrawer -> when {
                entry.key in layout.dock -> DropLogic.Source.Dock(entry.key)
                else -> layout.items.firstOrNull { it is AppItem && it.key == entry.key }?.let { DropLogic.Source.Grid(it.id) }
                    ?: layout.items.firstOrNull { it is FolderItem && entry.key in it.apps }?.let { DropLogic.Source.InFolder(it.id, entry.key) }
            }
            else -> null
        }
        if (source != null) drag.arm(source, v, icons.peek(entry.key), root.lastTouchX, root.lastTouchY)
    }

    /**
     * Removing an icon: it turns to dust that blows away to the upper right (see [DustEffect]).
     * The layout changes at once underneath the dust. If no snapshot can be made, the icon
     * shrinks away instead and the layout changes afterwards.
     */
    private fun playRemove(v: View, then: () -> Unit) {
        val played = DustEffect.play(root, v) {
            v.alpha = 0f
            then()
            // The view may be reused for another item after the rebind: show it again.
            v.post { v.alpha = 1f }
        }
        if (played) return
        val speed = Motion.speed.coerceIn(0.4f, 2.5f)
        v.animate().cancel()
        v.animate().scaleX(0f).scaleY(0f).alpha(0f).rotation(-14f).setDuration((280 / speed).toLong())
            .setInterpolator(android.view.animation.AccelerateInterpolator(1.2f))
            .withEndAction {
                then()
                v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f; v.rotation = 0f
            }.start()
    }

    /** "Smart folder": a drawer category becomes one folder on home (asked first). */
    private fun askCategoryFolder(title: String, apps: List<AppEntry>) {
        if (apps.size < 2) return
        Snackbar.show(root, palette, getString(R.string.cat_folder_ask, title), navInsets.bottom, getString(R.string.cat_folder_make)) {
            store.update { it.addFolder(title, apps.map { a -> a.key }, settings.homeColumns, settings.homeRows, home.workspace.currentPage) }
            Snackbar.show(root, palette, getString(R.string.cat_folder_done, title), navInsets.bottom)
        }
    }

    private fun showFolderMenu(folder: FolderItem, v: IconView) {
        if (popup != null || drag.isActive) return
        haptic(v)
        showPopup(anchorRect(v), emptyList(), listOf(
            PopupMenuView.Entry(getDrawable(R.drawable.ic_widgets), getString(R.string.folder_size_menu)) { showFolderSizeSheet(folder) },
            PopupMenuView.Entry(getDrawable(R.drawable.ic_widgets), getString(R.string.folder_look_menu)) { showFolderPicker(FolderPickerView.Mode.HOME, folder) },
            PopupMenuView.Entry(getDrawable(R.drawable.ic_widgets), getString(R.string.folder_style_menu)) { showFolderPicker(FolderPickerView.Mode.INSIDE, folder) },
            PopupMenuView.Entry(getDrawable(R.drawable.ic_remove), getString(R.string.remove_from_home)) {
                playRemove(v) { store.update { it.remove(folder.id) } }
            },
        ))
        drag.arm(DropLogic.Source.Grid(folder.id), v, null, root.lastTouchX, root.lastTouchY)
    }

    private fun openFolder(folder: FolderItem, v: IconView) {
        if (openFolder != null || drag.isActive) return
        val apps = folder.apps.mapNotNull { repo.get(it) }
        if (apps.isEmpty()) return
        val fv = FolderView(this, palette, icons, folder, apps, baseIconSize(), settings.folderStyle, settings.folderColumns)
        fv.onLaunch = { entry, iv -> launch(entry, iv, fromDrawer = false) }
        fv.onLongPress = { entry, iv -> showAppMenu(entry, iv, homeItem = null, inDock = false, folder = folder) }
        fv.onRename = { title -> store.update { it.renameFolder(folder.id, title) } }
        fv.onProgress = { p -> folderLevel = p; updateBlur() }
        fv.onClosed = {
            if (openFolder === fv) openFolder = null
            folderLevel = 0f
            updateBlur()
        }
        openFolder = fv
        fv.open(root, anchorRect(v), navInsets.bottom)
    }

    // ---- Drag and drop ----------------------------------------------------------------

    private val dragHost = object : DragController.Host {
        override val workspace: Workspace get() = home.workspace
        override val dock: DockView get() = home.dock
        override val dockEnabled: Boolean get() = settings.showDock
        override val columns: Int get() = settings.homeColumns
        override val rows: Int get() = settings.homeRows
        override val highlightColor: Int get() = palette.accent
        override val haptics: Boolean get() = settings.haptics

        override fun onDragStart(source: DropLogic.Source) {
            popup?.dismissNow()
            openFolder?.close(animate = false)
            if (drawerProgress > 0f) closeDrawer()
            // The lifted icon leaves a gap where it was (not for drawer apps: they stay listed).
            if (source !is DropLogic.Source.External) {
                findHomeView(source)?.alpha = 0f
            }
        }

        override fun occupantId(source: DropLogic.Source, target: DropLogic.Target): Long? =
            DropLogic.occupant(store.layout, source, target, columns, rows)?.id

        override fun landing(source: DropLogic.Source, target: DropLogic.Target.OnCell): io.github.potato573.aura.model.Cell? =
            DropLogic.landingCell(DropLogic.detach(store.layout, source, columns, rows).first, target.cell, columns, rows)

        override fun commitDrop(source: DropLogic.Source, target: DropLogic.Target): Boolean {
            val result = DropLogic.apply(store.layout, source, target, columns, rows, getString(R.string.folder_default_name))
                ?: return false
            store.update { result }
            return true
        }

        override fun onDragEnd() {
            // Drop empty pages left behind, keeping the user on the page they were looking at.
            val before = home.workspace.currentPage
            val trimmed = store.layout.trimPages()
            if (trimmed.pageCount != store.layout.pageCount) {
                store.update { trimmed }
                home.workspace.snapToPage(before.coerceAtMost(trimmed.pageCount - 1), animate = false)
            }
            bindHome(store.layout)
        }

        override fun requestNewPage() {
            store.update { it.addPage() }
        }

        override fun pageHasItems(page: Int): Boolean = store.layout.itemsOn(page).isNotEmpty()
    }

    /** The on-screen view currently showing [source], if any. */
    private fun findHomeView(source: DropLogic.Source): View? {
        when (source) {
            is DropLogic.Source.Grid -> for (page in home.workspace.pages) {
                for (i in 0 until page.childCount) {
                    val c = page.getChildAt(i)
                    if ((c as? IconView)?.let { (it.item as? HomeItem)?.id } == source.id) return c
                }
            }
            is DropLogic.Source.Dock -> for (i in 0 until home.dock.childCount) {
                val c = home.dock.getChildAt(i)
                if ((c as? IconView)?.item == source.key) return c
            }
            else -> Unit
        }
        return null
    }

    private fun showClockPicker(v: View) {
        if (clockPicker != null || popup != null || drawerProgress > 0f || drag.isActive) return
        haptic(v)
        val picker = ClockPickerView(
            this, palette, settings.clockStyle, navInsets.bottom,
            onPick = { settings.clockStyle = it },
            onDismissed = { clockPicker = null },
        )
        clockPicker = picker
        picker.show(root)
    }

    private fun showMusicPicker(v: View, onGrid: Boolean) {
        if (musicPicker != null || clockPicker != null || popup != null || drawerProgress > 0f || drag.isActive || widgetEditor != null) return
        haptic(v)
        val picker = MusicPickerView(
            this, palette, settings.musicStyle, navInsets.bottom,
            onEdit = null,
            onPick = { settings.musicStyle = it },
            onDismissed = { musicPicker = null },
        )
        musicPicker = picker
        picker.show(root)
    }

    private var folderSizeSheet: FolderSizeSheet? = null

    /** The size sheet: regular, enlarged (2x2) or XXL (2x2 with nine apps). */
    private fun showFolderSizeSheet(folder: FolderItem) {
        if (folderSizeSheet != null || folderPicker != null || drawerProgress > 0f || widgetEditor != null) return
        val bitmaps = folder.apps.mapNotNull { repo.get(it) }.take(9).map { icons.peek(it.key) }
        val sheet = FolderSizeSheet(
            this, palette.accent, settings.folderLook, IconView.folderCorner, folderTileColor(), 0x66FFFFFF, bitmaps,
            folder.size, navInsets.bottom,
            onApply = { size ->
                val before = store.layout.item(folder.id)?.cell
                store.update { it.setFolderSize(folder.id, size, settings.homeColumns, settings.homeRows) }
                val after = store.layout.item(folder.id)?.cell
                if (before != null && after != null && before.page != after.page) Snackbar.show(root, palette, getString(R.string.folder_size_moved), navInsets.bottom)
            },
            onClosed = { folderSizeSheet = null },
        )
        folderSizeSheet = sheet
        sheet.show(root)
    }

    private fun showFolderPicker(mode: FolderPickerView.Mode, folder: FolderItem) {
        if (folderPicker != null || musicPicker != null || clockPicker != null || drawerProgress > 0f || widgetEditor != null) return
        // The held folder's own apps, so every option is drawn the way this folder would look.
        val previews = folder.apps.mapNotNull { repo.get(it) }.take(8).map { icons.peek(it.key) }
        val picker = FolderPickerView(
            this, palette, mode, settings.folderStyle, settings.folderLook, settings.folderColumns, navInsets.bottom,
            previews, folderTileColor(), IconView.folderCorner,
            onStyle = { settings.folderStyle = it },
            onLook = {
                settings.folderLook = it
                IconView.folderLook = it
                invalidateFolderIcons()
            },
            onColumns = { settings.folderColumns = it },
            onDismissed = { folderPicker = null },
        )
        folderPicker = picker
        picker.show(root)
    }

    /** Repaints every closed folder on the home after the look changed. */
    private fun invalidateFolderIcons() {
        for (page in home.workspace.pages) for (i in 0 until page.childCount) page.getChildAt(i).invalidate()
    }

    private fun showHomeMenu(v: View) {
        if (popup != null || drawerProgress > 0f || drag.isActive) return
        haptic(v)
        val r = Rect(v.width / 2, v.height / 2, v.width / 2, v.height / 2)
        val anchor = anchorRect(v).let { full -> Rect(full.left + r.left, full.top + r.top, full.left + r.right, full.top + r.bottom) }
        showPopup(anchor, emptyList(), listOf(
            PopupMenuView.Entry(getDrawable(R.drawable.ic_wallpaper), getString(R.string.wallpaper)) {
                // The picture picker opens straight from here; the editor follows once a picture is chosen.
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }, REQUEST_WALLPAPER_PICK)
                } catch (e: Exception) {
                    startActivity(Intent(this, WallpaperSetActivity::class.java))
                }
            },
            PopupMenuView.Entry(getDrawable(R.drawable.ic_add), getString(R.string.home_apps_add)) {
                startActivity(Intent(this, HomeAppsActivity::class.java))
            },
            PopupMenuView.Entry(getDrawable(R.drawable.ic_widgets), getString(R.string.widgets)) { openWidgetPicker() },
            // Always reachable, even if every gesture and the search bar are switched off.
            PopupMenuView.Entry(getDrawable(R.drawable.ic_search), getString(R.string.open_drawer)) { openDrawer(withKeyboard = false) },
            PopupMenuView.Entry(getDrawable(R.drawable.ic_settings), getString(R.string.settings)) {
                startActivity(Intent(this, SettingsActivity::class.java))
            },
        ), circular = true)
    }

    private fun showPopup(anchor: Rect, shortcuts: List<PopupMenuView.Entry>, items: List<PopupMenuView.Entry>, circular: Boolean = false, focus: View? = null) {
        val menu = PopupMenuView(this, palette)
        menu.onProgress = { p -> popupLevel = p; updateBlur() }
        menu.onDismissed = {
            if (popup === menu) popup = null
            popupSpatial = false
            popupFocus = false
            blurView.reveal(0f, 0f, -1f)
            popupLevel = 0f
            updateBlur()
        }
        popup = menu
        popupSpatial = circular && shortcuts.isEmpty() && items.size >= 3
        menu.onReveal = { x, y, r -> blurView.reveal(x, y, r) }
        menu.onTick = { if (settings.haptics) root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        popupFocus = focus != null
        menu.glass = DockView.glassColors(wallpaperDarkText, palette.opacity)
        menu.show(root, anchor, shortcuts, items, minTop = navInsets.top, circular = circular, focusView = focus)
        // Only the circular menu (buttons only) can be slid onto while the finger is still down.
        menu.sliding = fingerDown && circular && shortcuts.isEmpty() && items.size >= 3
    }

    private fun addToHome(key: ComponentKey) {
        val cols = settings.homeColumns
        val rows = settings.homeRows
        val page = home.workspace.currentPage
        store.update { it.addApp(key, cols, rows, page) }
        Snackbar.show(root, palette, getString(R.string.added_to_home), navInsets.bottom)
    }

    private fun hideApp(entry: AppEntry) {
        settings.setHidden(entry.key, true)
        Snackbar.show(root, palette, getString(R.string.app_hidden, entry.label), maxOf(navInsets.bottom, 0),
            getString(R.string.undo)) { settings.setHidden(entry.key, false) }
    }

    // ---- Drawer -----------------------------------------------------------------------

    private fun openDrawer(withKeyboard: Boolean) {
        popup?.dismiss()
        onDrawerDragStart()
        drawerSpring.spring.dampingRatio = 0.88f
        drawerSpring.animateTo(1f, drawerSpring.velocity) { onDrawerSettled() }
        if (withKeyboard) drawer.focusSearch(true)
    }

    private fun closeDrawer(animate: Boolean = true) {
        drawer.hideKeyboard()
        if (!animate) {
            drawerSpring.snapTo(0f)
            onDrawerSettled()
            return
        }
        onDrawerDragStart()
        drawerSpring.spring.dampingRatio = 1f
        drawerSpring.animateTo(0f) { onDrawerSettled() }
    }

    private fun onDrawerSettled() {
        setAnimationLayers(false)
        if (drawerProgress <= 0f) {
            drawer.reset()
        } else if (drawerProgress >= 1f && settings.drawerKeyboard && !drawer.search.hasFocus()) {
            drawer.focusSearch(true)
        }
    }

    private var layersOn = false

    /** Hardware layers make alpha/scale changes during the motion nearly free for the GPU. */
    private fun setAnimationLayers(on: Boolean) {
        if (layersOn == on) return
        layersOn = on
        val type = if (on) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
        home.setLayerType(type, null)
        drawer.content.setLayerType(type, null)
    }

    private fun applyDrawerProgress(p: Float) {
        drawerProgress = p
        val h = root.height.toFloat()
        drawer.visibility = if (p > 0f) View.VISIBLE else View.INVISIBLE
        drawer.translationY = (1f - p) * h
        drawer.cornerRadius = dp(28f) * (1f - progress(p, 0.6f, 1f))
        drawer.content.alpha = progress(p, 0.1f, 0.6f)
        val homeFade = progress(p, 0f, 0.55f)
        home.alpha = 1f - homeFade
        val s = lerp(1f, 0.94f, p)
        home.scaleX = s
        home.scaleY = s
        home.visibility = if (p >= 1f) View.INVISIBLE else View.VISIBLE
        updateSystemBars()
        updateBlur()
    }

    /**
     * One blur level for the whole window: the most open of drawer, folder and menu (a menu
     * blurs less, it is a quick glance). The window call only happens when the pixel radius
     * changes, so a settled screen costs nothing.
     */
    /** Keeps the blurred copy lined up with the wallpaper the system is showing. */
    private fun updateBlurOffset(pos: Float) {
        val n = home.workspace.childCount
        blurView.xOffset = if (!settings.wallpaperScroll || n <= 1) 0.5f else (pos / (n - 1)).coerceIn(0f, 1f)
    }

    private fun updateBlur() {
        if (!::home.isInitialized) return
        // The folder's own level moves in coarse steps: re-blurring the window on every frame of
        // its spring is what made opening a folder stutter.
        val folderStep = Math.round(folderLevel * 4f) / 4f
        // The circular menu's blur spreads with its wave, which only the picture blur can do.
        val inView = popupSpatial && blurOn && WallpaperBlur.levels.isNotEmpty()
        val level = maxOf(drawerProgress, folderStep, if (inView) 0f else popupLevel * 0.6f)
        // The blur copies the system wallpaper, which the tilt wallpaper hides: dim instead.
        val tilt = tiltOn
        tiltView.dim = if (tilt) maxOf(drawerProgress, folderStep, popupLevel * 0.6f) else 0f
        val radius = if (!tilt && blurOn && !imageBlur) (level * blurMax).toInt() else 0
        blurView.level(
            if (tilt) 0f else if (imageBlur) maxOf(drawerProgress, folderStep * 0.9f, popupLevel * 0.5f)
            else if (inView) popupLevel * 0.9f else 0f,
        )
        if (radius != lastBlurRadius) {
            lastBlurRadius = radius
            Glass.setWindowBlur(this, radius)
        }
        // No blur on the home view itself any more: a render effect over the whole screen on every
        // frame was the main cost. The window blur and the dim already set the folder apart.
        // The held icon's menu blurs everything else, in coarse steps so it never stutters.
        val homeBlur = if (popupFocus) Math.round(popupLevel * 4f) / 4f * dp(9f) else 0f
        if (homeBlur != lastHomeBlur) {
            lastHomeBlur = homeBlur
            if (homeBlur > 0f) {
                val list = ArrayList<View>()
                list += home
                if (drawerProgress > 0.05f) list += drawer
                openFolder?.let { list += it }
                blurredViews.filter { it !in list }.forEach { Glass.setViewBlur(it, 0f) }
                blurredViews = list
            }
            blurredViews.forEach { Glass.setViewBlur(it, homeBlur) }
            if (homeBlur == 0f) blurredViews = emptyList()
        }
    }

    // ---- LauncherRoot.Host -------------------------------------------------------------

    override fun isGestureBlocked(): Boolean =
        popup != null || openFolder != null || clockPicker != null || musicPicker != null || folderPicker != null || widgetPicker != null || widgetEditor != null || drag.isActive || home.workspace.isScrolling()

    override fun isDrawerAtTop(): Boolean = drawer.isAtTop()

    override fun onDrawerDragStart() {
        // The most used apps may have changed since the drawer was last open.
        if (drawerProgress == 0f) refreshSuggestions()
        drawerSpring.cancel()
        drawerSpring.spring.value = drawerProgress
        home.pivotX = home.width / 2f
        home.pivotY = home.height * 0.4f
        setAnimationLayers(true)
    }

    override fun onDrawerDrag(progress: Float) {
        drawerSpring.spring.value = progress
        applyDrawerProgress(progress)
    }

    override fun onDrawerDragEnd(velocity: Float) {
        val open = when {
            abs(velocity) > 0.35f -> velocity > 0f
            else -> drawerProgress > 0.5f
        }
        if (open) {
            drawerSpring.spring.dampingRatio = 0.88f
            drawerSpring.animateTo(1f, velocity) { onDrawerSettled() }
        } else {
            drawer.hideKeyboard()
            drawerSpring.spring.dampingRatio = 1f
            drawerSpring.animateTo(0f, velocity) { onDrawerSettled() }
        }
    }

    override fun onSwipeDown() = runHomeAction(settings.homeAction(HomeGesture.SWIPE_DOWN))

    override val swipeUpOpensDrawer: Boolean
        get() = settings.homeAction(HomeGesture.SWIPE_UP) == HomeAction.DRAWER

    override fun onSwipeUp() = runHomeAction(settings.homeAction(HomeGesture.SWIPE_UP))

    override fun onPinch() = runHomeAction(settings.homeAction(HomeGesture.PINCH))

    private fun runHomeAction(action: HomeAction) {
        if (settings.haptics && action != HomeAction.NONE) root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when (action) {
            HomeAction.NONE -> Unit
            HomeAction.DRAWER -> openDrawer(withKeyboard = false)
            HomeAction.SEARCH -> openDrawer(withKeyboard = true)
            HomeAction.NOTIFICATIONS -> actions.expandStatusBar(settingsPanel = false)
            HomeAction.QUICK_SETTINGS -> actions.expandStatusBar(settingsPanel = true)
            HomeAction.WIDGETS -> openWidgetPicker()
            HomeAction.WALLPAPER -> startActivity(Intent(this, WallpaperSetActivity::class.java))
            HomeAction.SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
            HomeAction.LOCK_SCREEN -> if (!io.github.potato573.aura.data.ScreenLock.lock(this)) io.github.potato573.aura.data.ScreenLock.requestAccess(this)
        }
    }

    /** Double tap on empty grid space; taps on icons and widgets are left alone. */
    private val doubleTap by lazy {
        android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                if (isGestureBlocked() || drawerProgress > 0f) return false
                runHomeAction(settings.homeAction(HomeGesture.DOUBLE_TAP))
                return true
            }
        })
    }

    override fun isOnWidget(x: Float, y: Float): Boolean {
        val page = home.workspace.pages.getOrNull(home.workspace.currentPage) ?: return false
        val loc = IntArray(2)
        val rootLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        for (i in 0 until page.childCount) {
            val c = page.getChildAt(i)
            if (c !is android.appwidget.AppWidgetHostView) continue
            c.getLocationInWindow(loc)
            val l = loc[0] - rootLoc[0]
            val t = loc[1] - rootLoc[1]
            if (x >= l && x < l + c.width && y >= t && y < t + c.height) return true
        }
        return false
    }

    // ---- Widgets ------------------------------------------------------------------------

    /** Widget ids AURA holds but no longer shows (e.g. after a crash mid-setup) are freed. */
    private fun cleanUpWidgetIds() {
        val used = store.layout.widgets().mapTo(HashSet()) { it.widgetId }
        val held = try {
            widgetHost.appWidgetIds
        } catch (e: RuntimeException) {
            return
        }
        held.filter { it !in used && it != pendingWidgetId }.forEach(widgetHost::deleteSafely)
    }

    private fun cellSize(): Pair<Int, Int> {
        val page = home.workspace.pages.firstOrNull()
        return (page?.cellWidth ?: 0) to (page?.cellHeight ?: 0)
    }

    private fun defaultSpans(info: android.appwidget.AppWidgetProviderInfo): Pair<Int, Int> {
        val cols = settings.homeColumns
        val rows = settings.homeRows
        if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
            return info.targetCellWidth.coerceIn(1, cols) to info.targetCellHeight.coerceIn(1, rows)
        }
        val (cw, ch) = cellSize()
        @Suppress("DEPRECATION")
        val pad = android.appwidget.AppWidgetHostView.getDefaultPaddingForWidget(this, info.provider, null)
        return io.github.potato573.aura.widget.WidgetSizing.span(info.minWidth + pad.left + pad.right, cw, cols) to
            io.github.potato573.aura.widget.WidgetSizing.span(info.minHeight + pad.top + pad.bottom, ch, rows)
    }

    private fun boundsFor(item: WidgetItem): io.github.potato573.aura.widget.WidgetSizing.Bounds {
        if (item.provider.startsWith("aura/")) {
            return io.github.potato573.aura.widget.WidgetSizing.bounds(item.spanX, item.spanY, 1, 1, 0, 0, true, true, settings.homeColumns, settings.homeRows)
        }
        val info = widgetManager.getAppWidgetInfo(item.widgetId)
        val cols = settings.homeColumns
        val rows = settings.homeRows
        if (info == null) {
            return io.github.potato573.aura.widget.WidgetSizing.bounds(item.spanX, item.spanY, item.spanX, item.spanY, 0, 0, false, false, cols, rows)
        }
        val (cw, ch) = cellSize()
        val (dx, dy) = defaultSpans(info)
        val minX = io.github.potato573.aura.widget.WidgetSizing.span(if (info.minResizeWidth > 0) info.minResizeWidth else info.minWidth, cw, cols)
        val minY = io.github.potato573.aura.widget.WidgetSizing.span(if (info.minResizeHeight > 0) info.minResizeHeight else info.minHeight, ch, rows)
        val maxX = if (Build.VERSION.SDK_INT >= 31 && info.maxResizeWidth > 0) io.github.potato573.aura.widget.WidgetSizing.span(info.maxResizeWidth, cw, cols) else 0
        val maxY = if (Build.VERSION.SDK_INT >= 31 && info.maxResizeHeight > 0) io.github.potato573.aura.widget.WidgetSizing.span(info.maxResizeHeight, ch, rows) else 0
        val mode = info.resizeMode
        return io.github.potato573.aura.widget.WidgetSizing.bounds(
            maxOf(dx, item.spanX), maxOf(dy, item.spanY), minOf(minX, item.spanX), minOf(minY, item.spanY), maxX, maxY,
            mode and android.appwidget.AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0,
            mode and android.appwidget.AppWidgetProviderInfo.RESIZE_VERTICAL != 0,
            cols, rows,
        ).let {
            // The current size always stays allowed, even when the widget reports odd limits.
            it.copy(minX = minOf(it.minX, item.spanX), minY = minOf(it.minY, item.spanY), maxX = maxOf(it.maxX, item.spanX), maxY = maxOf(it.maxY, item.spanY))
        }
    }

    /** The live view for [item]; a stand-in when the widget is gone or fails to load. */
    private fun widgetView(item: WidgetItem, page: CellLayout): View {
        if (item.provider == MusicView.PROVIDER) return musicGridView()
        if (item.provider == ClockView.PROVIDER) return clockGridView()
        if (item.provider == CalendarView.PROVIDER) return calendarGridView()
        if (item.provider == WeatherView.PROVIDER) return weatherGridView()
        val cached = widgetViews[item.widgetId]
        val view = cached ?: run {
            val info = widgetManager.getAppWidgetInfo(item.widgetId)
            val made: View = try {
                if (info != null) widgetHost.createView(applicationContext, item.widgetId, info) else null
            } catch (e: RuntimeException) {
                android.util.Log.w("AuraWidgets", "Widget ${item.provider} failed", e)
                null
            } ?: io.github.potato573.aura.widget.MissingWidgetView(this, palette)
            if (made is io.github.potato573.aura.widget.LauncherWidgetView) {
                made.onLongPress = { v -> openWidgetEditor(v.appWidgetId, v) }
            } else {
                made.setOnLongClickListener { v -> openWidgetEditor(item.widgetId, v); true }
            }
            widgetViews[item.widgetId] = made
            made
        }
        (view.parent as? ViewGroup)?.removeView(view)
        if (view is android.appwidget.AppWidgetHostView && page.cellWidth > 0) {
            val d = resources.displayMetrics.density
            val w = (page.cellWidth * item.spanX / d).toInt()
            val h = (page.cellHeight * item.spanY / d).toInt()
            try {
                @Suppress("DEPRECATION")
                view.updateAppWidgetSize(null, w, h, w, h)
            } catch (e: RuntimeException) {
                android.util.Log.w("AuraWidgets", "Resize of ${item.provider} failed", e)
            }
        }
        return view
    }

    private fun openWidgetPicker() {
        if (widgetPicker != null) return
        popup?.dismissNow()
        val picker = WidgetPickerView(
            this, palette, navInsets.bottom, app.io,
            spans = ::defaultSpans,
            onPick = ::startAddWidget,
            onDismissed = { widgetPicker = null },
            own = ownWidgets(),
        )
        widgetPicker = picker
        picker.show(root)
    }

    /** AURA's clock, player and calendar for the widget list, with live samples. */
    private fun ownWidgets(): List<WidgetPickerView.Own> {
        val placed = store.layout.widgets().map { it.provider }.toSet()
        val cols = settings.homeColumns
        fun size(rows: Int) = getString(R.string.widget_size, minOf(cols, 4), rows)
        val clock = ClockView(this).apply {
            embedded = true
            style = settings.clockStyle
            home.styleClock(this, false, palette)
        }
        val music = MusicView(this, live = false, embedded = true).apply {
            style = settings.musicStyle
            setColors(false, palette)
        }
        val calendar = CalendarView(this).apply { setColors(false, palette) }
        val weather = WeatherView(this).apply {
            setColors(false, palette)
            reading = io.github.potato573.aura.data.Weather.Reading.decode(settings.weatherCache)
                ?: io.github.potato573.aura.data.Weather.Reading(27.0, 2, true, 31.0, 24.0, "", 0L)
        }
        return listOf(
            WidgetPickerView.Own(getString(R.string.own_clock), clock, size(2), ClockView.PROVIDER in placed) { settings.showClock = true },
            WidgetPickerView.Own(getString(R.string.own_music), music, size(1), MusicView.PROVIDER in placed) { settings.musicShow = true },
            WidgetPickerView.Own(getString(R.string.own_calendar), calendar, size(3), CalendarView.PROVIDER in placed) { settings.showCalendar = true },
            WidgetPickerView.Own(getString(R.string.own_weather), weather, size(2), WeatherView.PROVIDER in placed) { settings.showWeather = true },
        )
    }

    private fun startAddWidget(info: android.appwidget.AppWidgetProviderInfo) {
        val id = try {
            widgetHost.allocateAppWidgetId()
        } catch (e: RuntimeException) {
            return widgetFailed()
        }
        pendingWidgetId = id
        pendingWidgetPage = home.workspace.currentPage
        val bound = try {
            widgetManager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)
        } catch (e: RuntimeException) {
            false
        }
        if (bound) {
            configureOrPlace(id)
        } else {
            // The system asks the user once per provider app.
            val ask = Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(ask, REQ_BIND_WIDGET)
            } catch (e: android.content.ActivityNotFoundException) {
                discardPending()
                widgetFailed()
            }
        }
    }

    private fun configureOrPlace(id: Int) {
        val info = widgetManager.getAppWidgetInfo(id) ?: return run { discardPending(); widgetFailed() }
        val optional = Build.VERSION.SDK_INT >= 28 &&
            info.widgetFeatures and android.appwidget.AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure != null && !optional) {
            try {
                widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIGURE_WIDGET, null)
                return
            } catch (e: RuntimeException) {
                // Not exported or missing: place the widget without its setup screen.
            }
        }
        placeWidget(id)
    }

    private fun placeWidget(id: Int) {
        val info = widgetManager.getAppWidgetInfo(id) ?: return run { discardPending(); widgetFailed() }
        val (sx, sy) = defaultSpans(info)
        val cols = settings.homeColumns
        val rows = settings.homeRows
        val page = pendingWidgetPage
        pendingWidgetId = -1
        store.update { it.addWidget(id, info.provider.flattenToString(), repo.serialOf(info.profile), sx, sy, cols, rows, page) }
        val placed = store.layout.widgets().firstOrNull { it.widgetId == id } ?: return
        if (placed.cell.page != home.workspace.currentPage) home.workspace.snapToPage(placed.cell.page)
    }

    private fun discardPending() {
        if (pendingWidgetId > 0) widgetHost.deleteSafely(pendingWidgetId)
        pendingWidgetId = -1
    }

    private fun widgetFailed() {
        Snackbar.show(root, palette, getString(R.string.widget_failed), navInsets.bottom)
    }

    private fun onWidgetResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            REQ_BIND_WIDGET, REQ_CONFIGURE_WIDGET -> {
                val id = data?.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, -1)?.takeIf { it > 0 } ?: pendingWidgetId
                if (id <= 0) return
                if (pendingWidgetId <= 0) pendingWidgetId = id
                if (resultCode != RESULT_OK) return discardPending()
                if (requestCode == REQ_BIND_WIDGET) configureOrPlace(id) else placeWidget(id)
            }
            REQ_RECONFIGURE_WIDGET -> bindHome(store.layout)
        }
    }

    private fun openWidgetEditor(widgetId: Int, view: View) {
        if (widgetEditor != null || drag.isActive || popup != null) return
        val item = store.layout.widgets().firstOrNull { it.widgetId == widgetId } ?: return
        haptic(view)
        val info = widgetManager.getAppWidgetInfo(widgetId)
        val reconfigurable = info != null && Build.VERSION.SDK_INT >= 28 && info.configure != null &&
            info.widgetFeatures and android.appwidget.AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
        val editor = WidgetEditView(this, palette, object : WidgetEditView.Host {
            override val workspace: Workspace get() = home.workspace
            override val columns: Int get() = settings.homeColumns
            override val rows: Int get() = settings.homeRows
            override val canReconfigure: Boolean get() = reconfigurable
            override val canStyle: Boolean get() = item.provider == ClockView.PROVIDER || item.provider == MusicView.PROVIDER
            override fun style(item: WidgetItem) {
                if (item.provider == ClockView.PROVIDER) showClockPicker(clockGrid ?: home) else showMusicPicker(musicGrid ?: home, onGrid = false)
            }
            override fun isEmpty(item: WidgetItem, cell: io.github.potato573.aura.model.Cell, spanX: Int, spanY: Int) =
                store.layout.isAreaFree(cell, spanX, spanY, columns, rows, ignoreId = item.id, floating = item.provider.startsWith("aura/"))
            override fun isFree(item: WidgetItem, cell: io.github.potato573.aura.model.Cell, spanX: Int, spanY: Int) =
                // AURA's own widgets push what is in the way aside; only the grid edge stops them.
                if (item.provider.startsWith("aura/")) cell.x >= 0 && cell.y >= 0 && cell.x + spanX <= columns && cell.y + spanY <= rows
                else store.layout.isAreaFree(cell, spanX, spanY, columns, rows, ignoreId = item.id)
            override fun commit(item: WidgetItem, cell: io.github.potato573.aura.model.Cell, spanX: Int, spanY: Int, fx: Int, fy: Int) {
                store.update {
                    if (item.provider.startsWith("aura/")) it.placeWidgetPushing(item.id, cell, spanX, spanY, columns, rows, fx, fy)
                    else it.placeWidget(item.id, cell, spanX, spanY, columns, rows, fx, fy)
                }
                val before = home.workspace.currentPage
                val trimmed = store.layout.trimPages()
                if (trimmed.pageCount != store.layout.pageCount) {
                    store.update { trimmed }
                    home.workspace.snapToPage(before.coerceAtMost(trimmed.pageCount - 1), animate = false)
                }
                // Even an unchanged layout needs a rebind: a lifted widget must go back.
                bindHome(store.layout)
            }
            override fun requestNewPage() = store.update { it.addPage() }
            override fun pageHasItems(page: Int) = store.layout.itemsOn(page).isNotEmpty()
            override fun remove(item: WidgetItem) {
                store.update { it.remove(item.id) }
                if (item.provider == MusicView.PROVIDER) {
                    settings.musicShow = false
                    return
                }
                if (item.provider == CalendarView.PROVIDER) {
                    settings.showCalendar = false
                    return
                }
                if (item.provider == WeatherView.PROVIDER) {
                    settings.showWeather = false
                    return
                }
                if (item.provider == ClockView.PROVIDER) {
                    settings.showClock = false
                    return
                }
                widgetViews.remove(item.widgetId)
                widgetHost.deleteSafely(item.widgetId)
            }
            override fun reconfigure(item: WidgetItem) {
                try {
                    widgetHost.startAppWidgetConfigureActivityForResult(this@LauncherActivity, item.widgetId, 0, REQ_RECONFIGURE_WIDGET, null)
                } catch (e: RuntimeException) {
                    widgetFailed()
                }
            }
            override fun onClosed() {
                widgetEditor = null
            }
        }, item, boundsFor(item), view)
        widgetEditor = editor
        editor.show(root)
    }

    @Suppress("unused")
    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private companion object {
        const val REQUEST_UNLOCK = 43
        const val REQUEST_WALLPAPER_PICK = 44
        const val REQ_PERM_CALENDAR = 61
        const val REQ_PERM_CONTACTS = 62
        const val REQ_PERM_LOCATION = 63
        const val REQ_BIND_WIDGET = 51
        const val REQ_CONFIGURE_WIDGET = 52
        const val REQ_RECONFIGURE_WIDGET = 53
        const val STATE_PENDING_WIDGET = "pending_widget"
        const val STATE_PENDING_PAGE = "pending_widget_page"
    }
}
