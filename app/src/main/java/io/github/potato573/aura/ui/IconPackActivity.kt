package io.github.potato573.aura.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.icons.IconPack
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp

/**
 * Pick an icon pack. Every row previews the same few apps as they would look with that pack
 * and the current icon shape, so the choice is made by eye, not by name.
 */
class IconPackActivity : Activity() {

    private val app by lazy { AuraApp.of(this) }
    private lateinit var palette: Palette
    private lateinit var ui: SettingsUi
    private lateinit var group: LinearLayout
    private val radios = ArrayList<Pair<String?, RadioButton>>()
    private val worker by lazy { Handler(HandlerThread("aura-packs").apply { start() }.looper) }
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = Palette.from(this, app.settings)
        ui = SettingsUi(this, palette)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ui.narrow(list)
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            addView(list)
        }
        list.addView(ui.title(getString(R.string.icon_pack), getString(R.string.icon_pack_help)))
        group = ui.group(list)
        addRow(null, getString(R.string.icon_pack_none), null)
        val more = ui.group(list)
        more.addView(ui.action(getString(R.string.icon_pack_get)) { openStore() }.first)
        setContentView(scroll)
        ui.applyWindow(scroll, Glass.maxRadius(this, app.settings))

        worker.post {
            val packs = IconPack.installed(this)
            // Parse each pack here so its icon count can be shown without blocking the UI.
            val counts = packs.map { it.filter.components.size }
            main.post {
                if (isDestroyed) return@post
                packs.forEachIndexed { i, p -> addRow(p.packageName, p.label, getString(R.string.icon_pack_count, counts[i])) }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.looper.quitSafely()
    }

    private fun sampleApps(): List<AppEntry> {
        val all = app.apps.apps
        val dock = app.layoutStore.layout.dock.mapNotNull { app.apps.get(it) }
        return (dock + all).distinctBy { it.key }.take(PREVIEW_COUNT)
    }

    private fun addRow(pkg: String?, label: String, summary: String?) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(16), dp(14))
            isClickable = true
            background = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(palette.pressed), null, android.graphics.drawable.ColorDrawable(0xFFFFFFFF.toInt()),
            )
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = label
            setTextColor(palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Fonts.sans(500)
        })
        if (summary != null) texts.addView(TextView(this).apply {
            text = summary
            setTextColor(palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Fonts.sans(400)
        })
        val radio = RadioButton(this).apply {
            isClickable = false
            isFocusable = false
            buttonTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(palette.accent, palette.textSecondary),
            )
            isChecked = app.settings.iconPack == pkg
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        top.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(radio)
        row.addView(top)

        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        val size = dp(40)
        val slots = sampleApps().map {
            ImageView(this).also { iv -> strip.addView(iv, LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(12) }) }
        }
        row.addView(strip)
        val cfg = app.icons.config.copy(pack = pkg, themed = if (pkg == null) app.settings.themedIcons else false)
        app.icons.preview(sampleApps(), cfg, size) { bmps: List<Bitmap?> ->
            bmps.forEachIndexed { i, b -> if (i < slots.size && b != null) slots[i].setImageBitmap(b) }
        }
        row.contentDescription = label
        row.setOnClickListener {
            app.settings.iconPack = pkg
            app.icons.forgetPacks()
            radios.forEach { (p, r) -> r.isChecked = p == pkg }
        }
        radios += pkg to radio
        group.addView(row)
    }

    private fun openStore() {
        val q = Uri.encode("icon pack")
        for (uri in listOf("market://search?q=$q&c=apps", "https://play.google.com/store/search?q=$q&c=apps")) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                // Try the web link next.
            }
        }
    }

    private companion object {
        const val PREVIEW_COUNT = 5
    }
}
