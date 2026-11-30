package io.github.potato573.aura.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.model.ThemePreset
import io.github.potato573.aura.model.ThemePresets
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import java.io.File
import java.util.concurrent.Executors

/**
 * Ready-made themes. Pick a wallpaper and one tap sets the wallpaper, the colours that match
 * it and, if wanted, the compact setup (4 x 6, smallest clock and icons) and a home screen
 * filled with the apps people use most. The look never resizes or rearranges anything by itself.
 */
class ThemeTemplateActivity : Activity() {

    private val app by lazy { AuraApp.of(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private var arrange = true
    private var compact = true
    private var busy = false
    private lateinit var overlay: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.from(this, app.settings)
        val ui = SettingsUi(this, palette)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ui.narrow(list)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(list)
        }
        val root = FrameLayout(this)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        ui.applyWindow(scroll, Glass.maxRadius(this, app.settings))

        list.addView(ui.title(getString(R.string.theme_template_title), getString(R.string.theme_template_sub)))
        val options = ui.group(list)
        options.addView(ui.toggle(getString(R.string.theme_arrange), getString(R.string.theme_arrange_summary), arrange) { arrange = it })
        options.addView(ui.toggle(getString(R.string.theme_compact), getString(R.string.theme_compact_summary), compact) { compact = it })

        val gap = dp(12)
        val cardW = (resources.displayMetrics.widthPixels - dp(40) - gap) / 2
        val cardH = (cardW * 1.7f).toInt()
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }
        for (pair in ThemePresets.ALL.chunked(2)) {
            val row = LinearLayout(this)
            for ((i, preset) in pair.withIndex()) {
                row.addView(card(preset, cardW, cardH, palette), LinearLayout.LayoutParams(cardW, cardH).apply {
                    if (i == 0) marginEnd = gap
                    bottomMargin = gap
                })
            }
            grid.addView(row)
        }
        list.addView(grid)

        overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xB3000000.toInt())
            isClickable = true
            visibility = View.GONE
            addView(DotSpinner(this@ThemeTemplateActivity))
            addView(TextView(this@ThemeTemplateActivity).apply {
                setText(R.string.theme_applying)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Fonts.sans(500)
                setPadding(dp(24), dp(14), dp(24), 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
    }

    private fun card(preset: ThemePreset, w: Int, h: Int, palette: Palette): View {
        val frame = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = getString(preset.name)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(Radius.CARD_F))
            }
            setOnClickListener { confirm(preset) }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        worker.execute {
            val bmp = try {
                assets.open("themes/${preset.asset}").use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })
                }
            } catch (e: Exception) { null }
            image.post { if (!isDestroyed) image.setImageBitmap(bmp) }
        }
        frame.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xAA000000.toInt()))
        }, FrameLayout.LayoutParams(-1, h / 3, Gravity.BOTTOM))
        frame.addView(TextView(this).apply {
            setText(preset.name)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Fonts.sans(600)
            setPadding(dp(14), 0, dp(14), dp(14))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
        frame.addView(View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(preset.accent); setStroke(dp(2), Color.WHITE) }
        }, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(12), dp(12), 0) })
        return frame
    }

    private fun confirm(preset: ThemePreset) {
        if (busy) return
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.theme_confirm_title, getString(preset.name)))
            .setMessage(confirmBody())
            .setNegativeButton(R.string.permission_close, null)
            .setPositiveButton(R.string.theme_apply) { _, _ -> apply(preset) }
            .show()
    }

    /** Says exactly what will change: always the look, the compact setup only when it applies, the layout only when asked. */
    private fun confirmBody(): String = buildString {
        append(getString(R.string.theme_confirm_visual))
        if (compact || arrange) append(' ').append(getString(R.string.theme_confirm_compact))
        if (arrange) append(' ').append(getString(R.string.theme_confirm_arrange))
    }

    private fun apply(preset: ThemePreset) {
        busy = true
        overlay.visibility = View.VISIBLE
        worker.execute {
            val file = try {
                File(cacheDir, "theme_wallpaper.jpg").also { f ->
                    assets.open("themes/${preset.asset}").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                }
            } catch (e: Exception) { null }
            runOnUiThread {
                if (file == null) return@runOnUiThread finishWith(false)
                // The wallpaper goes to the system and the blur is rebuilt in the background; the theme
                // and the home layout are applied at once instead of waiting for that.
                io.github.potato573.aura.ui.WallpaperBlur.applyAsWallpaper(
                    applicationContext, Uri.fromFile(file), WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
                ) { }
                finishWith(true, preset)
            }
        }
    }

    private fun finishWith(ok: Boolean, preset: ThemePreset? = null) {
        busy = false
        overlay.visibility = View.GONE
        if (!ok || preset == null) {
            Toast.makeText(this, R.string.theme_failed, Toast.LENGTH_LONG).show()
            return
        }
        app.applyThemeSettings(preset)
        // The starter layout is built for the compact grid, so filling the home implies it.
        if (compact || arrange) app.applyCompactSetup()
        if (arrange) app.applyStarterLayout(ThemePresets.COLUMNS, ThemePresets.ROWS)
        Toast.makeText(this, R.string.theme_done, Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }
}
