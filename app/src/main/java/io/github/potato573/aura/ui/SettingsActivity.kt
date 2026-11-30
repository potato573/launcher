package io.github.potato573.aura.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.model.TiltMath
import io.github.potato573.aura.data.BackupManager
import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.model.IconShape
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every control here changes something visible; there are no placeholder settings. */
class SettingsActivity : Activity() {

    private val settings by lazy { AuraApp.of(this).settings }
    private lateinit var defaultSummary: TextView
    private lateinit var hiddenSummary: TextView
    private lateinit var iconPackSummary: TextView
    private lateinit var badgeAccessSummary: TextView
    private var themeKey = ""

    private var stopWatchingBlur: () -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WallpaperBlur.load(this) { if (!isDestroyed) refreshBlurSummary() }
        build()
        settings.addListener(previewListener)
        window.decorView.post { updatePreviews() }
        // Battery saver can switch blur off while this screen is open: redraw to match.
        stopWatchingBlur = Glass.watchAvailability(this) { if (!isDestroyed) recreate() }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopWatchingBlur()
        settings.removeListener(previewListener)
    }

    // ---- Live previews ------------------------------------------------------------------

    private val app by lazy { AuraApp.of(this) }
    private var iconSig = ""
    private var blurSummary: TextView? = null
    private val tiltSummaries = arrayOfNulls<TextView>(TiltMath.MAX_LAYERS)

    private fun refreshTiltSummaries() {
        for (slot in 0 until TiltMath.MAX_LAYERS) {
            tiltSummaries[slot]?.apply {
                text = getString(if (TiltWallpaperStore.hasSlot(this@SettingsActivity, slot)) R.string.tilt_slot_set else R.string.tilt_slot_empty)
                visibility = android.view.View.VISIBLE
            }
        }
    }

    private fun refreshBlurSummary() {
        blurSummary?.text = when {
            WallpaperBlur.source == WallpaperBlur.Source.PICKED -> getString(R.string.blur_pick_picked)
            WallpaperBlur.source == WallpaperBlur.Source.COLORS ->
                getString(if (WallpaperBlur.pickedStale) R.string.blur_pick_stale else R.string.blur_pick_colors)
            WallpaperBlur.bitmap != null -> getString(R.string.blur_pick_system)
            else -> getString(R.string.blur_pick_failed)
        }
    }
    private val phones = ArrayList<PreviewPhone>()
    private val drawerPreviews = ArrayList<DrawerPreview>()
    private val glassPreviews = ArrayList<GlassPreview>()

    private fun previewBox(v: android.view.View, hPad: Int = 16): android.view.View =
        android.widget.LinearLayout(this).apply {
            setPadding(dp(hPad), dp(16), dp(hPad), dp(8))
            addView(v, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        }

    private fun drawerPreview(palette: Palette): android.view.View {
        previewPalette = palette
        val dp = DrawerPreview(this, palette)
        dp.apply(settings)
        dp.onNeedIcons = { count, size -> loadDrawerIcons(dp, count, size) }
        drawerPreviews += dp
        return previewBox(dp)
    }

    private fun loadDrawerIcons(p: DrawerPreview, count: Int, size: Int) {
        val apps = sampleApps(count)
        app.icons.preview(apps, iconConfigOf(settings, previewPalette), size) { bmps ->
            if (!isDestroyed) p.setIcons(bmps, apps.map { it.label })
        }
    }

    private fun glassPreview(palette: Palette): android.view.View {
        val g = GlassPreview(this, palette)
        g.apply(settings)
        glassPreviews += g
        return previewBox(g)
    }
    private val strips = ArrayList<List<android.widget.ImageView>>()
    private val tintViews = ArrayList<Pair<String, android.view.View>>()
    private var themedSwitch: android.widget.Switch? = null
    private lateinit var previewPalette: Palette
    private val refreshPreviews = Runnable { updatePreviews() }
    private val previewListener: () -> Unit = {
        window.decorView.removeCallbacks(refreshPreviews)
        window.decorView.postDelayed(refreshPreviews, 40)
    }

    private fun sampleApps(n: Int): List<io.github.potato573.aura.data.AppEntry> {
        val repo = app.apps
        val home = app.layoutStore.layout.allKeys().mapNotNull { repo.get(it) }
        val hidden = settings.hiddenApps
        return (home + repo.apps.filter { it.key !in hidden }).distinctBy { it.key }.take(n)
    }

    private fun findSwitch(v: android.view.View): android.widget.Switch? {
        if (v is android.widget.Switch) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findSwitch(v.getChildAt(i))?.let { return it }
        return null
    }

    /** A row of the user's own apps drawn exactly as the home screen will draw them. */
    private fun iconStrip(palette: Palette): android.view.View {
        previewPalette = palette
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(16), dp(18), dp(16), dp(10))
        }
        val views = List(6) {
            android.widget.ImageView(this).also { iv ->
                row.addView(iv, android.widget.LinearLayout.LayoutParams(0, dp(52), 1f))
                iv.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            }
        }
        strips += views
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(row)
            addView(PreviewPhone.hint(this@SettingsActivity, palette, getString(R.string.preview_icons_hint)))
        }
        return box
    }

    private fun previewPhone(palette: Palette): PreviewPhone {
        previewPalette = palette
        val phone = PreviewPhone(this, palette)
        phone.setEffect(settings.pageEffect, settings.animSpeed.factor)
        phone.onNeedIcons = { count, size -> loadPhoneIcons(phone, count, size) }
        phone.contentDescription = getString(R.string.preview_play)
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(80), dp(16), dp(80), dp(8))
            addView(phone, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(PreviewPhone.hint(this@SettingsActivity, palette, getString(R.string.preview_play)))
        }
        phones += phone
        phone.apply(settings)
        return phone
    }

    private fun loadPhoneIcons(phone: PreviewPhone, count: Int, size: Int) {
        val apps = sampleApps(count)
        app.icons.preview(apps, iconConfigOf(settings, previewPalette), (size * 0.6f).toInt().coerceAtLeast(dp(24)) ) { bmps ->
            if (!isDestroyed) phone.setIcons(bmps, apps.map { it.label })
        }
    }

    private fun updatePreviews() {
        if (isDestroyed || !::previewPalette.isInitialized) return
        val cfg = iconConfigOf(settings, previewPalette)
        for (views in strips) {
            val apps = sampleApps(views.size)
            val size = dp(46) * settings.iconScale / 100
            app.icons.preview(apps, cfg, size) { bmps ->
                views.forEachIndexed { i, iv -> iv.setImageBitmap(bmps.getOrNull(i)) }
            }
        }
        // Icons are re-rendered only when something that changes them did; clock, dock and
        // toggle changes just re-lay the miniature out.
        val sig = with(settings) {
            "$iconShape/$iconPack/$themedIcons/$keepGameIcons/$iconCustomColor/$iconTint/$iconScale/$homeColumns/$homeRows/$drawerColumns/${hiddenApps.size}"
        }
        val iconsChanged = sig != iconSig
        iconSig = sig
        for (p in phones) {
            p.setEffect(settings.pageEffect, settings.animSpeed.factor)
            p.apply(settings)
            if (iconsChanged) loadPhoneIcons(p, p.neededCount(), p.iconPx())
        }
        for (d in drawerPreviews) {
            d.apply(settings)
            if (iconsChanged) loadDrawerIcons(d, d.neededCount(), d.iconPx())
        }
        for (g in glassPreviews) g.apply(settings)
        val on = settings.tintChoiceVisible()
        for ((id, v) in tintViews) {
            v.isSelected = id == settings.iconTint && on
            v.alpha = if (settings.themedIcons) 1f else 0.45f
            v.invalidate()
        }
        themedSwitch?.let { if (it.isChecked != settings.themedIcons) it.isChecked = settings.themedIcons }
    }

    private fun Settings.tintChoiceVisible() = themedIcons

    /** Colour sets for themed icons; picking one also turns themed icons on. */
    private fun tintChips(palette: Palette): android.view.View {
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), dp(14))
        }
        box.addView(android.widget.TextView(this).apply {
            text = getString(R.string.icon_tint)
            setTextColor(palette.textPrimary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = io.github.potato573.aura.util.Fonts.sans(450)
        })
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        val accentTint = io.github.potato573.aura.model.IconTheme.fromAccent(palette.accent, palette.isDark)
        for (id in io.github.potato573.aura.model.IconTheme.IDS) {
            val chip = TintChip(this, id, accentTint, palette, settings.iconCustomColor)
            chip.contentDescription = tintName(id)
            chip.setOnClickListener {
                if (id == io.github.potato573.aura.model.IconTheme.CUSTOM) {
                    pickCustomColor(chip)
                    return@setOnClickListener
                }
                settings.iconTint = id
                if (!settings.themedIcons) settings.themedIcons = true
            }
            tintViews += id to chip
            row.addView(chip, android.widget.LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) })
        }
        box.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })
        return box
    }

    /** Own colour for icons: three sliders (hue, richness, brightness) with a live swatch. */
    private fun pickCustomColor(chip: TintChip) {
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(settings.iconCustomColor, it) }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(4))
        }
        val swatch = android.view.View(this)
        fun current() = android.graphics.Color.HSVToColor(hsv)
        fun paint() {
            swatch.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(Radius.CONTROL).toFloat()
                setColor(current())
            }
        }
        box.addView(swatch, android.widget.LinearLayout.LayoutParams(-1, dp(72)))
        fun slider(label: Int, max: Int, start: Int, onChange: (Int) -> Unit) {
            box.addView(android.widget.TextView(this).apply {
                setText(label)
                setPadding(0, dp(12), 0, 0)
            })
            box.addView(android.widget.SeekBar(this).apply {
                this.max = max
                progress = start
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) { onChange(p); paint() }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
                })
            })
        }
        slider(R.string.color_hue, 360, hsv[0].toInt()) { hsv[0] = it.toFloat() }
        slider(R.string.color_richness, 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f }
        slider(R.string.color_brightness, 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f }
        paint()
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.icon_custom_title)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settings.iconCustomColor = current()
                chip.setCustom(settings.iconCustomColor)
                settings.iconTint = io.github.potato573.aura.model.IconTheme.CUSTOM
                if (!settings.themedIcons) settings.themedIcons = true
            }
            .show()
    }

    private fun tintName(id: String): String {
        val res = resources.getIdentifier("tint_$id", "string", packageName)
        return if (res != 0) getString(res) else id
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun build() {
        val palette = Palette.from(this, settings)
        themeKey = themeSig(palette)
        val ui = SettingsUi(this, palette)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ui.narrow(list)
        val scroll = ScrollView(this).apply {
            id = R.id.settings_scroll
            isFillViewport = true
            clipToPadding = false
            addView(list)
        }
        // The window's insets controller only exists once there is content.
        setContentView(scroll)
        ui.applyWindow(scroll, Glass.maxRadius(this, settings))

        val title = page?.let { pageTitle(it) }
        if (title == null) {
            list.addView(ui.title(getString(R.string.app_name), getString(R.string.settings_title)))
        } else {
            list.addView(ui.title(title))
        }

        var group = ui.group(list)
        if (page != null) list.removeView(group)
        if (page == null) {
            mainPage(ui, list, group)
        }

        if (page == "appearance") {
            group = ui.group(list)
            group.addView(iconStrip(palette))
            val themes = Settings.Theme.entries
            group.addView(ui.segmented(
                getString(R.string.theme),
                listOf(getString(R.string.theme_system), getString(R.string.theme_light), getString(R.string.theme_dark)),
                themes.indexOf(settings.theme),
            ) { settings.theme = themes[it]; restyleIfNeeded() })
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                group.addView(ui.toggle(getString(R.string.accent_auto), getString(R.string.accent_auto_summary), settings.accentAuto) {
                    settings.accentAuto = it
                    restyleIfNeeded()
                })
            }
            group.addView(ui.swatches(getString(R.string.accent), Palette.ACCENTS, settings.accent) {
                // Picking a colour by hand means the person wants that one.
                settings.accentAuto = false
                settings.accent = it
                restyleIfNeeded()
            })
            group.addView(ui.slider(
                getString(R.string.icon_size), settings.iconScale, Settings.MIN_ICON_SCALE, Settings.MAX_ICON_SCALE, 5,
                { getString(R.string.icon_size_value, it) },
            ) { settings.iconScale = it })
            val shapes = IconShape.entries
            group.addView(ui.segmented(
                getString(R.string.icon_shape),
                listOf(getString(R.string.shape_rounded), getString(R.string.shape_soft), getString(R.string.shape_circle), getString(R.string.shape_system)),
                shapes.indexOf(settings.iconShape),
            ) { settings.iconShape = shapes[it] })
            val (packRow, packSum) = ui.action(getString(R.string.icon_pack), "") {
                startActivity(Intent(this, IconPackActivity::class.java))
            }
            iconPackSummary = packSum
            group.addView(packRow)
            group.addView(ui.toggle(
                getString(R.string.themed_icons),
                getString(R.string.themed_icons_summary),
                settings.themedIcons,
            ) { settings.themedIcons = it }.also { themedSwitch = findSwitch(it) })
            group.addView(tintChips(palette))
            group.addView(ui.toggle(getString(R.string.keep_game_icons), getString(R.string.keep_game_icons_summary), settings.keepGameIcons) { settings.keepGameIcons = it })
        }
        if (page == "glass") {
            group = ui.group(list)
            group.addView(glassPreview(palette))
            val canBlur = Glass.isBlurAvailable(this)
            group.addView(ui.slider(
                getString(R.string.blur_strength), settings.blurStrength, 0, 100, 10,
                { if (it == 0) getString(R.string.blur_off) else getString(R.string.icon_size_value, it) },
                summary = if (canBlur) getString(R.string.blur_summary) else getString(R.string.blur_unavailable),
                enabled = canBlur || WallpaperBlur.bitmap != null,
            ) {
                settings.blurStrength = it
                Glass.setWindowBlur(this, if (it > 0) Glass.maxRadius(this, settings) else 0)
                restyleIfNeeded()
            })
            group.addView(ui.toggle(getString(R.string.blur_image), getString(R.string.blur_image_summary), settings.blurImage) {
                settings.blurImage = it
            })
            val (pickRow, pickSum) = ui.action(getString(R.string.wallpaper_change), "") {
                startActivity(Intent(this, WallpaperSetActivity::class.java))
            }
            blurSummary = pickSum
            group.addView(pickRow)
            refreshBlurSummary()
            group.addView(ui.slider(
                getString(R.string.glass_transparency), settings.glassTransparency,
                Settings.MIN_TRANSPARENCY, Settings.MAX_TRANSPARENCY, 5,
                { getString(R.string.icon_size_value, it) },
                summary = getString(R.string.glass_transparency_summary),
            ) {
                settings.glassTransparency = it
                restyleIfNeeded()
            })
        }
        if (page == "motion") {
            group = ui.group(list)
            val motionPreview = previewPhone(palette)
            group.addView(motionPreview.parent as android.view.View)
            val effects = Settings.PageEffect.entries
            group.addView(ui.segmented(
                getString(R.string.page_effect),
                listOf(
                    getString(R.string.effect_slide), getString(R.string.effect_zoom), getString(R.string.effect_tilt),
                    getString(R.string.effect_cube), getString(R.string.effect_flip), getString(R.string.effect_depth),
                    getString(R.string.effect_fade), getString(R.string.effect_fan),
                ),
                effects.indexOf(settings.pageEffect),
                scrollable = true,
            ) {
                settings.pageEffect = effects[it]
                motionPreview.setEffect(effects[it], settings.animSpeed.factor)
                motionPreview.play()
            })
            val speeds = Settings.Speed.entries
            group.addView(ui.segmented(
                getString(R.string.anim_speed),
                listOf(getString(R.string.speed_calm), getString(R.string.speed_normal), getString(R.string.speed_snappy)),
                speeds.indexOf(settings.animSpeed),
            ) {
                settings.animSpeed = speeds[it]
                motionPreview.setEffect(settings.pageEffect, speeds[it].factor)
                motionPreview.play()
            })
            group.addView(ui.toggle(getString(R.string.haptics), getString(R.string.haptics_summary), settings.haptics) {
                settings.haptics = it
            })
        }
        if (page == "home") {
            group = ui.group(list)
            group.addView(previewPhone(palette).parent as android.view.View)
            group.addView(ui.stepper(getString(R.string.home_columns), settings.homeColumns, Settings.MIN_COLUMNS, Settings.MAX_COLUMNS) {
                settings.homeColumns = it
            })
            group.addView(ui.stepper(getString(R.string.home_rows), settings.homeRows, Settings.MIN_ROWS, Settings.MAX_ROWS) {
                settings.homeRows = it
            })
            group.addView(ui.toggle(getString(R.string.home_labels), checked = settings.homeLabels) { settings.homeLabels = it })
            group.addView(ui.toggle(getString(R.string.show_search), checked = settings.showSearch) { settings.showSearch = it })
            group.addView(ui.toggle(getString(R.string.show_indicator), getString(R.string.show_indicator_summary), settings.showIndicator) {
                settings.showIndicator = it
            })
            group.addView(ui.toggle(getString(R.string.wallpaper_scroll), getString(R.string.wallpaper_scroll_summary), settings.wallpaperScroll) {
                settings.wallpaperScroll = it
            })
            group.addView(ui.toggle(getString(R.string.tilt_wallpaper), getString(R.string.tilt_wallpaper_summary), settings.tiltWallpaper) {
                settings.tiltWallpaper = it
            })
            val slotTitles = intArrayOf(R.string.tilt_slot_left, R.string.tilt_slot_2, R.string.tilt_slot_3, R.string.tilt_slot_right)
            for (slot in 0 until TiltMath.MAX_LAYERS) {
                val (row, sum) = ui.action(getString(slotTitles[slot]), "") {
                    launch(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),
                        REQ_TILT_BASE + slot,
                    )
                }
                row.setOnLongClickListener {
                    TiltWallpaperStore.clearSlot(this, slot) {
                        TiltWallpaperStore.release()
                        if (!isDestroyed) refreshTiltSummaries()
                    }
                    true
                }
                tiltSummaries[slot] = sum
                group.addView(row)
            }
            refreshTiltSummaries()
            group.addView(ui.slider(
                getString(R.string.tilt_range), settings.tiltRange, TiltMath.MIN_RANGE, TiltMath.MAX_RANGE, 5,
                { getString(R.string.tilt_degrees, it) },
                summary = getString(R.string.tilt_range_summary),
            ) { settings.tiltRange = it })
            group.addView(ui.toggle(getString(R.string.tilt_parallax), getString(R.string.tilt_parallax_summary), settings.tiltParallax) {
                settings.tiltParallax = it
            })
            group.addView(ui.toggle(getString(R.string.tilt_slats), getString(R.string.tilt_slats_summary), settings.tiltSlats) {
                settings.tiltSlats = it
            })
            group.addView(ui.toggle(getString(R.string.tilt_invert), getString(R.string.tilt_invert_summary), settings.tiltInvert) {
                settings.tiltInvert = it
            })
            group.addView(ui.footnote(getString(R.string.tilt_footnote)))
            group.addView(ui.segmented(getString(R.string.rotate_home),
                listOf(getString(R.string.orient_auto), getString(R.string.orient_portrait), getString(R.string.orient_landscape)),
                settings.orientationMode) { settings.orientationMode = it })
            group.addView(ui.footnote(getString(R.string.rotate_home_summary)))
            group.addView(ui.toggle(getString(R.string.hide_nav_bar), getString(R.string.hide_nav_bar_summary), settings.hideNavBar) {
                settings.hideNavBar = it
                if (it) settings.navWarned = false
            })
            group.addView(ui.toggle(getString(R.string.nav_always), getString(R.string.nav_always_summary), settings.navAlwaysHidden) {
                settings.navAlwaysHidden = it
            })
            group.addView(ui.footnote(getString(R.string.nav_phone_hint)))
            group.addView(ui.toggle(getString(R.string.show_dock), checked = settings.showDock) { settings.showDock = it })
            group.addView(ui.action(getString(R.string.home_gestures), getString(R.string.home_gestures_summary)) {
                startActivity(Intent(this, HomeGestureActivity::class.java))
            }.first)
        }
        if (page == "widgets") {
            // Adding, moving, resizing and removing happen on the home screen, the same for
            // every widget; this page holds only what cannot be done there.
            group = ui.group(list)
            group.addView(ui.footnote(getString(R.string.widgets_hint)))

            list.addView(ui.section(getString(R.string.own_clock)))
            group = ui.group(list)
            group.addView(ui.toggle(getString(R.string.on_home), checked = settings.showClock) { settings.showClock = it })
            val clockStyles = io.github.potato573.aura.model.ClockStyle.entries
            group.addView(ui.segmented(
                getString(R.string.clock_style),
                resources.getStringArray(R.array.clock_styles).toList(),
                clockStyles.indexOf(settings.clockStyle),
                scrollable = true,
            ) { settings.clockStyle = clockStyles[it] })

            list.addView(ui.section(getString(R.string.own_music)))
            group = ui.group(list)
            group.addView(ui.toggle(getString(R.string.on_home), getString(R.string.music_on_home_summary), settings.musicShow) { settings.musicShow = it })
            val styles = io.github.potato573.aura.model.MusicStyle.entries
            val sample = MusicView(this, live = false).apply { style = settings.musicStyle; setColors(false, palette) }
            group.addView(musicStage(sample))
            group.addView(ui.segmented(
                getString(R.string.music_style),
                listOf(
                    R.string.music_pill, R.string.music_slim, R.string.music_card, R.string.music_bubble, R.string.music_wave,
                    R.string.music_square, R.string.music_circle, R.string.music_disc, R.string.music_poster, R.string.music_leaf,
                    R.string.music_hex, R.string.music_stack, R.string.music_bar, R.string.music_notch, R.string.music_badge,
                ).map { getString(it) },
                styles.indexOf(settings.musicStyle),
                scrollable = true,
            ) { settings.musicStyle = styles[it]; sample.style = styles[it] })
            val (accessRow, accessSum) = ui.action(getString(R.string.badge_access), "") { notificationAccessFlow() }
            badgeAccessSummary = accessSum
            group.addView(accessRow)

            list.addView(ui.section(getString(R.string.own_calendar)))
            group = ui.group(list)
            group.addView(ui.toggle(getString(R.string.on_home), checked = settings.showCalendar) { settings.showCalendar = it })
            group.addView(ui.toggle(getString(R.string.agenda_allow), getString(R.string.agenda_allow_summary), settings.calendarEvents) {
                settings.calendarEvents = it
                if (it) needPermission(android.Manifest.permission.READ_CALENDAR, REQ_PERM_CALENDAR)
            })

            list.addView(ui.section(getString(R.string.own_weather)))
            group = ui.group(list)
            group.addView(ui.toggle(getString(R.string.on_home), getString(R.string.weather_source), settings.showWeather) {
                settings.showWeather = it
                if (it) needPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION, REQ_PERM_LOCATION)
            })
            group.addView(ui.toggle(getString(R.string.weather_fahrenheit), checked = !settings.weatherCelsius) { settings.weatherCelsius = !it })
        }
        if (page == "badges") {
            group = ui.group(list)
            val (accessRow, accessSum) = ui.action(getString(R.string.badge_access), "") { notificationAccessFlow() }
            badgeAccessSummary = accessSum
            group.addView(accessRow)
            group.addView(ui.toggle(getString(R.string.badges), getString(R.string.badges_summary), settings.badges) { settings.badges = it })
            group.addView(ui.segmented(
                getString(R.string.badge_style),
                listOf(getString(R.string.badge_dot), getString(R.string.badge_number)),
                if (settings.badgeNumbers) 1 else 0,
            ) { settings.badgeNumbers = it == 1 })
        }
        if (page == "drawer") {
            group = ui.group(list)
            group.addView(drawerPreview(palette))
            val sorts = Settings.DrawerSort.entries
            group.addView(ui.segmented(
                getString(R.string.drawer_sort),
                listOf(getString(R.string.sort_az), getString(R.string.sort_za), getString(R.string.sort_newest)),
                sorts.indexOf(settings.drawerSort),
            ) { settings.drawerSort = sorts[it] })
            group.addView(ui.toggle(getString(R.string.drawer_suggest), getString(R.string.drawer_suggest_summary), settings.drawerSuggest) {
                settings.drawerSuggest = it
            })
            group.addView(ui.stepper(getString(R.string.drawer_columns), settings.drawerColumns, Settings.MIN_COLUMNS, Settings.MAX_COLUMNS) {
                settings.drawerColumns = it
            })
            group.addView(ui.toggle(getString(R.string.drawer_labels), checked = settings.drawerLabels) {
                settings.drawerLabels = it
            })
            group.addView(ui.toggle(getString(R.string.drawer_keyboard), getString(R.string.drawer_keyboard_summary), settings.drawerKeyboard) {
                settings.drawerKeyboard = it
            })
            val (hiddenRow, hidSum) = ui.action(getString(R.string.hidden_apps), "") {
                startActivity(Intent(this, HiddenAppsActivity::class.java))
            }
            hiddenSummary = hidSum
            group.addView(hiddenRow)
            group.addView(ui.toggle(getString(R.string.hidden_out_of_search), getString(R.string.hidden_out_of_search_summary), settings.hiddenOutOfSearch) {
                settings.hiddenOutOfSearch = it
            })
            val (lockRow, lockSum) = ui.action(getString(R.string.locked_apps), "") {
                startActivity(Intent(this, HiddenAppsActivity::class.java).putExtra(HiddenAppsActivity.EXTRA_LOCK, true))
            }
            lockedSummary = lockSum
            group.addView(lockRow)
            group.addView(ui.toggle(getString(R.string.search_contacts), getString(R.string.search_contacts_summary), settings.searchContacts) {
                settings.searchContacts = it
                if (it) needPermission(android.Manifest.permission.READ_CONTACTS, REQ_PERM_CONTACTS)
            })
            group.addView(ui.action(getString(R.string.usage_title), getString(R.string.usage_summary)) {
                startActivity(Intent(this, UsageActivity::class.java))
            }.first)
        }
        if (page == "system") {
            group = ui.group(list)
            group.addView(ui.action(getString(R.string.backup), getString(R.string.backup_summary)) { startBackup() }.first)
            group.addView(ui.action(getString(R.string.restore), getString(R.string.restore_summary)) { startRestore() }.first)
        }

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            null
        }
        if (page == null) list.addView(ui.footnote(getString(R.string.version, version ?: "?")))
        refreshSummaries()
    }

    private val page: String? by lazy {
        // Old links to the clock and music pages land on the one widget page.
        intent.getStringExtra(EXTRA_PAGE)?.let { if (it == "clock" || it == "music") "widgets" else it }?.takeIf { it in PAGES }
    }

    /** One live sample of the chosen look on a soft backdrop, so the glass reads like on a wallpaper. */
    private fun musicStage(sample: MusicView): android.view.View {
        val d = resources.displayMetrics.density
        return android.widget.FrameLayout(this).apply {
            setPadding((16 * d).toInt(), (26 * d).toInt(), (16 * d).toInt(), (26 * d).toInt())
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                DesignTokens.pickerGradient(),
            ).apply { cornerRadius = 24f * d }
            addView(sample, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
            layoutParams = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            }
        }
    }

    private fun pageTitle(id: String): String = getString(resources.getIdentifier("section_$id", "string", packageName))

    /** The first screen: default-launcher status, then one row per category, like system Settings. */
    private fun mainPage(ui: SettingsUi, list: LinearLayout, first: LinearLayout) {
        val (defaultRow, defSum) = ui.action(getString(R.string.default_launcher), "") {
            AppActions.requestDefaultLauncher(this)
        }
        defaultSummary = defSum
        first.addView(defaultRow)
        val results = ui.group(list)
        (results.layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        results.visibility = android.view.View.GONE
        val palette = Palette.from(this, settings)
        val box = android.widget.EditText(this).apply {
            hint = getString(R.string.settings_search)
            setSingleLine()
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            background = io.github.potato573.aura.util.roundRect(palette.field, 24f * resources.displayMetrics.density)
            setPadding(dp(18), 0, dp(18), 0)
        }
        first.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply {
            setMargins(dp(14), dp(10), dp(14), dp(4))
        })
        val catGroups = ArrayList<android.view.View>()
        box.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {
                val q = e?.toString()?.trim().orEmpty().lowercase()
                results.removeAllViews()
                results.visibility = if (q.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                catGroups.forEach { it.visibility = if (q.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE }
                if (q.isEmpty()) return
                val hits = SEARCH_INDEX.filter { (res, _) -> getString(res).lowercase().contains(q) }
                if (hits.isEmpty()) results.addView(ui.footnote(getString(R.string.settings_search_none)))
                for ((res, id) in hits) {
                    val (icon, color) = PAGE_STYLE.getValue(id)
                    results.addView(ui.category(icon, color, getString(res), pageTitle(id)) {
                        startActivity(Intent(this@SettingsActivity, SettingsActivity::class.java).putExtra(EXTRA_PAGE, id))
                    })
                }
            }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })
        val themeGroup = ui.group(list)
        catGroups += themeGroup
        (themeGroup.layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        themeGroup.addView(ui.category(R.drawable.ic_wallpaper, 0xFFEC4899.toInt(), getString(R.string.theme_template_title), getString(R.string.theme_template_summary)) {
            startActivity(Intent(this, ThemeTemplateActivity::class.java))
        })
        val groups = listOf(
            listOf("appearance", "glass", "motion"),
            listOf("home", "widgets", "drawer", "badges"),
            listOf("system"),
        )
        for (ids in groups) {
            val g = ui.group(list)
            catGroups += g
            (g.layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
            for (id in ids) {
                val (icon, color) = PAGE_STYLE.getValue(id)
                val sumId = resources.getIdentifier("page_${id}_summary", "string", packageName)
                g.addView(ui.category(icon, color, pageTitle(id), if (sumId != 0) getString(sumId) else null) {
                    startActivity(Intent(this, SettingsActivity::class.java).putExtra(EXTRA_PAGE, id))
                })
            }
        }
    }

    /** Theme, accent and glass changes rebuild the screen in place with the new palette. */
    /** Only light/dark and accent restyle the settings screen; glass sliders must not rebuild it. */
    private fun themeSig(p: Palette) = "${p.isDark}/${p.accent}"

    private fun restyleIfNeeded() {
        if (themeSig(Palette.from(this, settings)) != themeKey) recreate()
    }

    override fun onResume() {
        super.onResume()
        if (themeKey.isNotEmpty() && themeSig(Palette.from(this, settings)) != themeKey) {
            recreate()
            return
        }
        refreshSummaries()
        refreshBlurSummary()
        PermissionFlow.onResume(this, PermissionFlow.NOTIFICATION_ACCESS)
    }

    private fun refreshSummaries() {
        if (::defaultSummary.isInitialized) {
            defaultSummary.text = getString(
                if (AppActions.isDefaultLauncher(this)) R.string.default_launcher_yes else R.string.default_launcher_no,
            )
            defaultSummary.visibility = android.view.View.VISIBLE
        }
        if (::hiddenSummary.isInitialized) refreshHidden()
        if (::iconPackSummary.isInitialized) refreshPack()
        if (::badgeAccessSummary.isInitialized) refreshBadgeAccess()
    }

    private lateinit var lockedSummary: TextView

    private fun refreshHidden() {
        if (::lockedSummary.isInitialized) {
            val n = settings.lockedApps.size
            lockedSummary.text = if (n == 0) getString(R.string.locked_apps_summary_none) else getString(R.string.locked_apps_summary, n)
            lockedSummary.visibility = android.view.View.VISIBLE
        }
        val hidden = settings.hiddenApps.size
        hiddenSummary.text = if (hidden == 0) getString(R.string.hidden_apps_summary_none) else getString(R.string.hidden_apps_summary, hidden)
        hiddenSummary.visibility = android.view.View.VISIBLE
    }

    private fun refreshPack() {
        val pack = settings.iconPack
        iconPackSummary.text = if (pack == null) getString(R.string.icon_pack_none) else try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pack, 0))
        } catch (e: Exception) {
            getString(R.string.icon_pack_none)
        }
        iconPackSummary.visibility = android.view.View.VISIBLE
    }

    /** One row, one tap: manage when on, numbered steps ending in "enable" when off. */
    private fun notificationAccessFlow() = PermissionFlow.start(this, PermissionFlow.NOTIFICATION_ACCESS)

    private fun refreshBadgeAccess() {
        badgeAccessSummary.text = getString(
            if (AppActions.hasNotificationAccess(this)) R.string.badge_access_on else R.string.badge_access_off,
        )
        badgeAccessSummary.visibility = android.view.View.VISIBLE
    }

    private fun startBackup() {
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "aura-backup-$stamp.json")
        launch(intent, REQ_BACKUP)
    }

    private fun startRestore() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
        launch(intent, REQ_RESTORE)
    }

    private fun launch(intent: Intent, request: Int) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, request)
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == AppActions.REQUEST_HOME_ROLE) {
            refreshSummaries()
            return
        }
        val uri = data?.data
        if (requestCode in REQ_TILT_BASE until REQ_TILT_BASE + TiltMath.MAX_LAYERS) {
            if (resultCode == RESULT_OK && uri != null) {
                TiltWallpaperStore.setSlot(this, requestCode - REQ_TILT_BASE, uri) { ok ->
                    if (!isDestroyed) {
                        if (ok) {
                            // The launcher reads the new pictures when it comes back to the front.
                            TiltWallpaperStore.release()
                            refreshTiltSummaries()
                        } else {
                            Toast.makeText(this, R.string.tilt_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            return
        }
        if (requestCode == REQ_BLUR_IMAGE) {
            if (resultCode == RESULT_OK && uri != null) {
                WallpaperBlur.setPicked(this, uri) {
                    if (!isDestroyed) {
                        settings.blurImage = true
                        refreshBlurSummary()
                        recreate()
                    }
                }
            }
            return
        }
        if (resultCode != RESULT_OK || uri == null) return
        val backup = BackupManager(this)
        when (requestCode) {
            REQ_BACKUP -> backup.export(uri) { ok ->
                Toast.makeText(applicationContext, if (ok) R.string.backup_done else R.string.backup_failed, Toast.LENGTH_SHORT).show()
            }
            REQ_RESTORE -> backup.import(uri) { ok, r ->
                val msg = if (ok && r != null) {
                    getString(R.string.restore_report, r.apps, r.folders, r.widgets) +
                        (if (r.missingApps > 0) "\n" + getString(R.string.restore_missing, r.missingApps) else "") +
                        (if (r.lostWidgets > 0) "\n" + getString(R.string.restore_lost_widgets, r.lostWidgets) else "") +
                        (if (r.landscapeRestored) "\n" + getString(R.string.restore_landscape) else "")
                } else getString(R.string.restore_failed)
                Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
                if (ok && !isDestroyed) recreate()
            }
        }
    }

    private fun needPermission(permission: String, request: Int) {
        if (checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(permission), request)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (ok) return
        // Without the permission the feature cannot work: switch it back off so the screen tells the truth.
        when (requestCode) {
            REQ_PERM_CALENDAR -> settings.calendarEvents = false
            REQ_PERM_CONTACTS -> settings.searchContacts = false
        }
        Toast.makeText(this, R.string.perm_denied, Toast.LENGTH_LONG).show()
        if (!isDestroyed) recreate()
    }

    companion object {
        private const val REQ_PERM_CALENDAR = 71
        private const val REQ_PERM_CONTACTS = 72
        private const val REQ_PERM_LOCATION = 73
        const val EXTRA_PAGE = "page"
        private val PAGES = setOf("appearance", "glass", "motion", "home", "widgets", "badges", "drawer", "system")
        private val PAGE_STYLE = mapOf(
            "appearance" to (R.drawable.ic_palette to 0xFF3B82F6.toInt()),
            "glass" to (R.drawable.ic_blur to 0xFF8B5CF6.toInt()),
            "motion" to (R.drawable.ic_motion to 0xFFF97316.toInt()),
            "home" to (R.drawable.ic_home to 0xFF22C55E.toInt()),
            "widgets" to (R.drawable.ic_widgets to 0xFFF59E0B.toInt()),
            "drawer" to (R.drawable.ic_apps to 0xFF14B8A6.toInt()),
            "badges" to (R.drawable.ic_bell to 0xFFEF4444.toInt()),
            "system" to (R.drawable.ic_settings to 0xFF8E8E98.toInt()),
        )
        /** Every setting by name, for the search box on the first screen. */
        private val SEARCH_INDEX = listOf(
            R.string.theme to "appearance", R.string.accent to "appearance", R.string.accent_auto to "appearance", R.string.drawer_suggest to "drawer", R.string.icon_shape to "appearance",
            R.string.icon_size to "appearance", R.string.icon_pack to "appearance", R.string.themed_icons to "appearance",
            R.string.blur_strength to "glass", R.string.blur_image to "glass", R.string.glass_transparency to "glass",
            R.string.page_effect to "motion", R.string.anim_speed to "motion", R.string.haptics to "motion",
            R.string.home_columns to "home", R.string.home_rows to "home", R.string.home_labels to "home",
            R.string.show_search to "home", R.string.show_indicator to "home", R.string.wallpaper_scroll to "home", R.string.tilt_wallpaper to "home",
            R.string.hide_nav_bar to "home", R.string.show_dock to "home", R.string.home_gestures to "home",
            R.string.own_clock to "widgets", R.string.own_music to "widgets", R.string.own_calendar to "widgets",
            R.string.clock_style to "widgets", R.string.music_style to "widgets", R.string.widgets to "widgets",
            R.string.drawer_sort to "drawer", R.string.drawer_columns to "drawer", R.string.drawer_labels to "drawer",
            R.string.drawer_keyboard to "drawer", R.string.hidden_apps to "drawer",
            R.string.badges to "badges", R.string.badge_style to "badges", R.string.badge_access to "badges",
            R.string.backup to "system", R.string.restore to "system",
        )
        private const val REQ_BLUR_IMAGE = 9
        private const val REQ_TILT_BASE = 20 // 20..22, one per picture slot
        private const val REQ_BACKUP = 7
        private const val REQ_RESTORE = 8
    }
}
