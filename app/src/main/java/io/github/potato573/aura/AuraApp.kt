package io.github.potato573.aura

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Build
import android.os.Process
import android.provider.MediaStore
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.data.AppRepository
import io.github.potato573.aura.data.IconCache
import io.github.potato573.aura.data.LayoutStore
import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.icons.IconCustomizations
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.HomeLayout
import io.github.potato573.aura.model.ThemePreset
import io.github.potato573.aura.model.ThemePresets
import io.github.potato573.aura.ui.WallpaperBlur
import io.github.potato573.aura.ui.ClockView
import io.github.potato573.aura.widget.AuraWidgetHost

/**
 * Process-wide singletons. Created lazily-cheap: nothing here touches the disk except the
 * small layout file, and app loading starts on a worker thread.
 */
class AuraApp : Application() {

    val io: Handler by lazy { LayoutStore.newWorker() }
    private val iconWorker: Handler by lazy {
        val t = HandlerThread("aura-icons", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        Handler(t.looper)
    }

    val settings by lazy { Settings(this) }
    val portraitStore by lazy {
        // Before the layout is read: keep a copy of the previous version's file.
        try {
            val code = if (Build.VERSION.SDK_INT >= 28) packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
            else @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0).versionCode
            LayoutStore(this, io).also { it.snapshotForUpgrade(code) }
        } catch (e: Exception) {
            LayoutStore(this, io)
        }
    }
    /** The landscape home: its own pages and dock. It starts as a copy of the portrait one (apps, folders, AURA's widgets). */
    val landscapeStore by lazy {
        LayoutStore(this, io, "layout_landscape.json") {
            val p = portraitStore.layout
            p.copy(items = p.items.filter { it !is io.github.potato573.aura.model.WidgetItem || it.provider.startsWith("aura/") })
                .reflow(settings.landscapeColumns, settings.landscapeRows)
        }
    }

    /** The store of the orientation the phone is in right now. */
    val layoutStore: LayoutStore get() = if (settings.isLandscape) landscapeStore else portraitStore

    /** True once the landscape home exists on disk (it is created the first time it is needed). */
    val hasLandscapeLayout: Boolean get() = java.io.File(filesDir, "layout_landscape.json").exists()

    /** Both homes, for things that concern every layout (an app was uninstalled...). */
    private fun stores(): List<LayoutStore> =
        if (hasLandscapeLayout) listOf(portraitStore, landscapeStore) else listOf(portraitStore)

    val customizations by lazy { IconCustomizations(this) }
    val icons by lazy { IconCache(this, iconWorker, customizations) }
    val widgetHost by lazy { AuraWidgetHost(this) }
    val apps by lazy {
        AppRepository(this, io) { key -> customizations.label(key) }.also { repo ->
            repo.onEntriesReplaced = { keys ->
                icons.invalidate(keys)
                // An icon pack itself may have been installed or updated.
                icons.forgetPacks()
            }
            repo.addRemovalListener { removed -> stores().forEach { st -> st.update { it.removeApps(removed) } } }
            repo.addPackageRemovalListener { pkg, serial ->
                // The provider app is gone: its widgets cannot come back, free their ids too.
                val gone = stores().flatMap { it.layout.widgets() }.filter { it.providerPackage == pkg && it.userSerial == serial }
                gone.forEach { widgetHost.deleteSafely(it.widgetId) }
                stores().forEach { st -> st.update { it.removeWidgetsOf(pkg, serial).removeShortcutsOf(pkg, serial) } }
            }
            repo.addListener(::seedFirstRun)
            repo.addListener(::pruneOnce)
        }
    }

    private var pruned = false

    /**
     * Removes home items whose app was uninstalled while AURA was not running. Only apps that
     * the package manager confirms are gone are removed, never apps that are just temporarily
     * unavailable (for example on unmounted storage).
     */
    private fun pruneOnce(list: List<AppEntry>) {
        if (pruned || list.isEmpty()) return
        pruned = true
        val present = list.mapTo(HashSet()) { it.key }
        val mySerial = apps.serialOf(Process.myUserHandle())
        val gone = stores().flatMap { it.layout.allKeys() }.toSet().filter { key ->
            key !in present && key.userSerial == mySerial && !isInstalled(key.packageName)
        }.toSet()
        if (gone.isNotEmpty()) stores().forEach { st -> st.update { it.removeApps(gone) } }
    }

    private fun isInstalled(pkg: String): Boolean = try {
        packageManager.getApplicationInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * On the very first launch the home is set up complete: the first ready-made theme (colours,
     * wallpaper, compact grid), the dock, the common apps and the clock. Nothing to arrange.
     */
    private fun seedFirstRun(list: List<AppEntry>) {
        if (list.isEmpty()) return
        if (settings.dockSeeded) {
            // The first 0.24.0 build set the theme but left the home without apps: fill it once.
            if (!settings.starterRepaired) {
                settings.starterRepaired = true
                if (portraitStore.layout.allKeys().isEmpty()) {
                    applyStarterLayout(ThemePresets.COLUMNS, ThemePresets.ROWS, list)
                }
            }
            return
        }
        settings.dockSeeded = true
        settings.starterRepaired = true
        if (!portraitStore.isFresh) return
        val preset = ThemePresets.ALL.first()
        applyThemeSettings(preset)
        applyCompactSetup()
        applyStarterLayout(ThemePresets.COLUMNS, ThemePresets.ROWS, list)
        // A fresh install has no wallpaper worth keeping; the preset's picture goes on the home
        // and lock screen. Failure is harmless: the home then simply uses the current wallpaper.
        io.post {
            try {
                val f = java.io.File(cacheDir, "theme_wallpaper.jpg")
                assets.open("themes/${preset.asset}").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                android.os.Handler(mainLooper).post {
                    WallpaperBlur.applyAsWallpaper(
                        this, android.net.Uri.fromFile(f),
                        android.app.WallpaperManager.FLAG_SYSTEM or android.app.WallpaperManager.FLAG_LOCK,
                    ) { }
                }
            } catch (e: Exception) {
            }
        }
    }

    /** What a ready-made theme changes about the look: light mode and its accent. Nothing about layout or sizes. */
    fun applyThemeSettings(preset: ThemePreset) {
        settings.theme = Settings.Theme.LIGHT
        settings.accent = preset.accent
    }

    /**
     * The compact setup the ready-made themes were designed for: a 4 x 6 portrait grid, the
     * smallest clock and the smallest icons. Separate from the look so a theme can be applied
     * without resizing anything. It writes the portrait values even when the phone is sideways.
     */
    fun applyCompactSetup() {
        settings.setPortraitGrid(ThemePresets.COLUMNS, ThemePresets.ROWS)
        settings.clockScale = Settings.MIN_CLOCK_SCALE
        settings.setPortraitIconScale(Settings.MIN_ICON_SCALE)
    }

    /**
     * Replaces the whole home screen with the starter set for a ready-made theme: the phone,
     * messages, browser and camera in the dock, and the common apps (mail, chat, social,
     * maps, store, photos, banking...) on the first page. Only apps that are installed are used.
     */
    fun applyStarterLayout(cols: Int, rows: Int, installed: List<AppEntry> = apps.apps) {
        val list = installed
        val mySerial = apps.serialOf(Process.myUserHandle())
        val pm = packageManager
        fun byPackage(pkg: String) = list.firstOrNull { it.key.packageName == pkg && it.key.userSerial == mySerial }?.key
        fun resolve(intent: Intent): ComponentKey? {
            val pkg = try {
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            } catch (e: Exception) {
                null
            } ?: return null
            return byPackage(pkg)
        }
        val dockKeys = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        ).mapNotNull(::resolve).distinct()
        val homeKeys = (
            ThemePresets.IMPORTANT_PACKAGES.mapNotNull(::byPackage) +
                listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
                ).mapNotNull(::resolve)
            ).filter { it !in dockKeys }.distinct()
        // If the well-known apps are not found, fill with whatever is installed rather than leave
        // the home empty: the first apps by name, without AURA itself.
        val fallback = if (homeKeys.isEmpty()) {
            list.filter { it.key.packageName != packageName && it.key.userSerial == mySerial }.map { it.key }.distinct()
        } else {
            emptyList()
        }
        val dockUse = if (dockKeys.isEmpty()) fallback.take(4) else dockKeys
        val homeUse = if (homeKeys.isEmpty()) fallback.drop(dockUse.size) else homeKeys
        if (list.isEmpty() || (dockUse.isEmpty() && homeUse.isEmpty())) {
            android.os.Handler(mainLooper).post {
                android.widget.Toast.makeText(this, "Tata letak awal: daftar aplikasi kosong (${list.size})", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        portraitStore.update {
            var l = HomeLayout()
            dockUse.forEach { k -> l = l.addToDock(k, HomeLayout.MAX_DOCK) }
            // The clock takes the top two rows; the apps fill the rest of the first page.
            val clockRows = if (settings.showClock) 2 else 0
            homeUse.take(cols * (rows - clockRows)).forEach { k -> l = l.addApp(k, cols, rows) }
            if (settings.showClock) {
                l = l.insertWidgetRow(ClockView.WIDGET_ID, ClockView.PROVIDER, minOf(cols, 4), 2, 0, cols, rows)
            }
            l
        }
    }

    /** Applies a changed per-app icon or name everywhere. Main thread. */
    fun customizationChanged(key: ComponentKey) {
        icons.invalidate(setOf(key))
        apps.loadAll()
    }

    companion object {
        fun of(context: Context): AuraApp = context.applicationContext as AuraApp
    }
}
