package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/** Miniature of the app drawer: the chosen columns and labels over the sheet, with the search bar. */
@SuppressLint("ViewConstructor")
class DrawerPreview(context: Context, private val palette: Palette) : LinearLayout(context) {

    private val grid = FrameLayout(context)
    private var columns = 4
    private var labels = true
    private var iconPercent = 100
    private var bitmaps: List<Bitmap?> = emptyList()
    private var names: List<CharSequence> = emptyList()
    var onNeedIcons: ((count: Int, sizePx: Int) -> Unit)? = null

    private val rowsShown = 4

    init {
        orientation = VERTICAL
        background = roundRect(palette.surface, dp(Radius.CARD_F), palette.glassStroke, dp(1))
        setPadding(dp(10), dp(14), dp(10), dp(10))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, dp(236)))
        addView(TextView(context).apply {
            text = context.getString(R.string.search_hint)
            setTextColor(palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Fonts.sans(450)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            background = roundRect(palette.field, dp(Radius.CONTROL_F))
        }, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(8) })
        grid.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) { populate(); requestIcons() } }
    }

    fun apply(s: Settings) {
        columns = s.drawerColumns
        labels = s.drawerLabels
        iconPercent = s.iconScale
        populate()
    }

    fun neededCount() = columns * rowsShown

    fun iconPx(): Int {
        val cw = (grid.width.takeIf { it > 0 } ?: dp(240)) / columns
        return minOf(dp(40) * iconPercent / 100, (cw * 0.72f).toInt()).coerceAtLeast(dp(16))
    }

    fun requestIcons() = onNeedIcons?.invoke(neededCount(), iconPx())

    fun setIcons(bitmaps: List<Bitmap?>, names: List<CharSequence>) {
        this.bitmaps = bitmaps
        this.names = names
        populate()
    }

    private fun populate() {
        grid.removeAllViews()
        val w = grid.width
        val h = grid.height
        if (w <= 0 || h <= 0) return
        val cw = w / columns
        val ch = h / rowsShown
        val size = iconPx().coerceAtMost((ch * 0.62f).toInt())
        for (i in 0 until columns * rowsShown) {
            val bmp = bitmaps.getOrNull(i) ?: continue
            val tile = IconView(context).apply {
                iconSize = size
                showLabel = labels
                isClickable = false
                setColors(palette.textPrimary, onWallpaper = false)
                showPreview(bmp, names.getOrNull(i) ?: "")
            }
            grid.addView(tile, FrameLayout.LayoutParams(cw, ch).apply {
                leftMargin = (i % columns) * cw
                topMargin = (i / columns) * ch
            })
        }
    }
}

/** Frosted-glass sample: striped backdrop, optionally blurred, under a panel with the chosen opacity. */
@SuppressLint("ViewConstructor")
class GlassPreview(context: Context, private val palette: Palette) : FrameLayout(context) {

    private val backdrop = FrameLayout(context)
    private val panel = TextView(context).apply {
        text = "Aa  ·  ${context.getString(R.string.search_hint)}"
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Fonts.sans(550)
        gravity = Gravity.CENTER
    }

    init {
        clipToOutline = true
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(palette.accent, Palette.blend(palette.accent, Color.BLACK, 0.55f))).apply {
            cornerRadius = dp(Radius.CARD_F)
        }
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFFF7A59.toInt(), 0xFF3DDC97.toInt())
        for (i in 0 until 8) {
            backdrop.addView(android.view.View(context).apply {
                background = roundRect(colors[i % colors.size], dp(14f))
            }, LayoutParams(dp(60), dp(60)).apply {
                leftMargin = dp(16 + i * 34)
                topMargin = dp(14 + (i % 2) * 40)
            })
        }
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, dp(64)).apply {
            gravity = Gravity.CENTER
            setMargins(dp(24), 0, dp(24), 0)
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(150), MeasureSpec.EXACTLY))
    }

    fun apply(s: Settings) {
        val (fill, stroke) = DockView.glassColors(false, 1f - s.glassTransparency / 100f)
        panel.background = roundRect(fill, dp(24f), stroke, dp(1))
        if (Build.VERSION.SDK_INT >= 31) {
            val r = s.blurStrength / 100f * dp(14f)
            backdrop.setRenderEffect(if (r > 0.5f) RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) else null)
        }
    }
}
