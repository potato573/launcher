package io.github.potato573.aura.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.data.Settings.PageEffect
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect
import java.util.Calendar

/**
 * A live miniature of the home screen for the settings. It is built from the same parts as
 * the real one (clock, icon tiles, folder, page dots, dock, search pill) laid out at the
 * real screen size and scaled down, so every home setting shows up here the way it will on
 * the phone. Tapping it swipes to the second page and back with the chosen page effect.
 */
@SuppressLint("ViewConstructor")
class PreviewPhone(context: Context, private val palette: Palette) : FrameLayout(context) {

    private val screenW = resources.displayMetrics.widthPixels
    private val screenH = resources.displayMetrics.heightPixels

    // ---- Parts of the screen ---------------------------------------------------------
    private val clock = ClockView(context).apply {
        fixedTime = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 9)
        }.timeInMillis
    }
    private val clockBlock = FrameLayout(context).apply {
        setPadding(0, dp(12), 0, 0)
        addView(clock, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    }
    private val pageArea = object : FrameLayout(context) {
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) post { populate(); requestIcons() }
        }
    }
    private val pages = List(2) { FrameLayout(context) }
    private val indicator = PageIndicator(context).apply { count = 2 }
    private val dock = DockView(context)
    private val searchText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Fonts.sans(450)
        text = context.getString(R.string.search_hint)
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(12)
    }
    private val searchPill = FrameLayout(context).apply {
        setPadding(dp(20), 0, dp(20), 0)
        addView(searchText, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }
    private val statusTime = TextView(context).apply {
        text = "10:09"
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Fonts.sans(600)
    }
    private val statusBar = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(22), 0, dp(22), 0)
        addView(statusTime, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(View(context).apply { background = roundRect(0xCCFFFFFF.toInt(), dp(3f)) }, LinearLayout.LayoutParams(dp(22), dp(11)))
    }
    private val stage = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        addView(statusBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(30)))
        addView(clockBlock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(pageArea, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(indicator, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(4), 0, dp(10))
        })
        addView(dock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
        addView(searchPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply {
            setMargins(dp(16), 0, dp(16), dp(12))
        })
        addView(View(context), LinearLayout.LayoutParams(1, dp(16)))
    }

    // ---- State -----------------------------------------------------------------------
    private var columns = 4
    private var rows = 4
    private var labels = true
    private var iconPercent = 100
    private var badgeOn = true
    private var bitmaps: List<Bitmap?> = emptyList()
    private var names: List<CharSequence> = emptyList()
    private var effect = PageEffect.SLIDE
    private var speed = 1f
    private var pos = 0f
    private var anim: ValueAnimator? = null

    /** Called with how many icons are wanted and their edge in pixels, to fetch them. */
    var onNeedIcons: ((count: Int, sizePx: Int) -> Unit)? = null

    init {
        clipChildren = true
        clipToOutline = true
        background = wallpaperBackground()
        pages.forEach { pageArea.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)) }
        addView(stage, LayoutParams(screenW, screenH))
        stage.pivotX = 0f
        stage.pivotY = 0f
        isClickable = true
        setOnClickListener { play() }
        val white = 0xFFFFFFFF.toInt()
        val sub = 0xE6FFFFFF.toInt()
        clock.setColors(white, sub, Palette.blend(palette.accent, -1, 0.35f), withShadow = true)
        indicator.color = white
        val icon = context.getDrawable(R.drawable.ic_search)?.mutate()
        icon?.setTint(sub)
        searchText.setTextColor(sub)
        searchText.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
    }

    private fun wallpaperBackground(): GradientDrawable {
        var top = palette.accent
        var bottom = Palette.blend(palette.accent, Color.BLACK, 0.6f)
        if (Build.VERSION.SDK_INT >= 27) {
            try {
                WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.let { wc ->
                    top = wc.primaryColor.toArgb()
                    bottom = (wc.secondaryColor ?: wc.primaryColor).toArgb().let { Palette.blend(it, Color.BLACK, 0.35f) }
                }
            } catch (e: Exception) {
                // No wallpaper colors: keep the accent gradient.
            }
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
            cornerRadius = dp(Radius.CARD_F)
        }
    }

    // ---- Public API ------------------------------------------------------------------

    /** Copies everything the home screen shows from the settings. */
    fun apply(s: Settings) {
        columns = s.homeColumns
        rows = s.homeRows
        labels = s.homeLabels
        iconPercent = s.iconScale
        badgeOn = s.badges
        IconView.badgesEnabled = s.badges
        IconView.badgeNumbers = s.badgeNumbers
        clock.style = s.clockStyle
        clock.sizePercent = s.clockScale
        clock.align = s.clockAlign
        clockBlock.setPadding(0, dp(12) + dp(2) * s.clockOffset, 0, 0)
        clockBlock.visibility = if (s.showClock) VISIBLE else GONE
        searchPill.visibility = if (s.showSearch) VISIBLE else GONE
        dock.visibility = if (s.showDock) VISIBLE else GONE
        indicator.dotsEnabled = s.showIndicator
        indicator.count = 2
        val (pillBg, pillStroke) = DockView.glassColors(false, palette.opacity)
        searchPill.background = roundRect(pillBg, dp(25f), pillStroke, dp(1))
        dock.setSurface(false, palette.opacity)
        dock.iconSize = baseIcon()
        effect = s.pageEffect
        speed = s.animSpeed.factor
        populate()
        applyPos()
    }

    fun setEffect(e: PageEffect, speedFactor: Float) {
        effect = e
        speed = speedFactor
        applyPos()
    }

    /** Number of icons [setIcons] expects: two pages, one folder (4) and the dock (4). */
    fun neededCount() = columns * rows * 2 + 8

    fun setIcons(bitmaps: List<Bitmap?>, names: List<CharSequence>) {
        this.bitmaps = bitmaps
        this.names = names
        populate()
    }

    private fun baseIcon() = dp(54) * iconPercent / 100

    /** Edge, in real screen pixels, of the icons the home screen would draw here. */
    fun iconPx(): Int {
        val cw = (screenW - dp(16)) / columns
        return minOf(baseIcon(), (cw * 0.8f).toInt()).coerceAtLeast(dp(24))
    }

    fun requestIcons() = onNeedIcons?.invoke(neededCount(), iconPx())

    // ---- Layout ----------------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (w.toLong() * screenH / screenW).toInt()
        val k = w.toFloat() / screenW
        stage.scaleX = k
        stage.scaleY = k
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
    }

    private fun populate() {
        val w = pageArea.width
        val h = pageArea.height
        if (w <= 0 || h <= 0) return
        val padX = dp(8)
        val cw = (w - padX * 2) / columns
        val ch = h / rows
        val size = iconPx().coerceAtMost((ch * 0.7f).toInt())
        val perPage = columns * rows
        pages.forEachIndexed { p, page ->
            page.removeAllViews()
            for (i in 0 until perPage) {
                val idx = p * perPage + i
                val col = i % columns
                val row = i / columns
                val tile = IconView(context).apply {
                    iconSize = size
                    showLabel = labels
                    isClickable = false
                    isLongClickable = false
                }
                val folder = p == 0 && i == perPage - 1 && perPage > 2
                if (folder) {
                    val first = perPage * 2
                    tile.showPreview(null, "Folder", List(4) { bitmaps.getOrNull(first + it) })
                } else {
                    val bmp = bitmaps.getOrNull(idx) ?: continue
                    tile.showPreview(bmp, (names.getOrNull(idx) ?: ""), badge = if (badgeOn && p == 0 && i == 1) 3 else 0)
                }
                page.addView(tile, LayoutParams(cw, ch).apply {
                    leftMargin = padX + col * cw
                    topMargin = row * ch
                })
            }
        }
        // Dock: four apps after the folder's four.
        dock.removeAllViews()
        val dockStart = perPage * 2 + 4
        for (i in 0 until 4) {
            val bmp = bitmaps.getOrNull(dockStart + i) ?: continue
            dock.addView(IconView(context).apply {
                iconSize = baseIcon()
                showLabel = false
                isClickable = false
                showPreview(bmp, "")
            })
        }
        applyPos()
    }

    private fun applyPos() {
        val w = pageArea.width.toFloat()
        val h = pageArea.height.toFloat()
        if (w == 0f) return
        pages.forEachIndexed { i, page ->
            val off = i - pos
            PageEffects.apply(page, off, w, h, effect)
            // The home screen moves pages by scrolling; here they move by translation.
            page.translationX += off * w
        }
        indicator.position = pos
    }

    /** Swipes to the second page and back. */
    fun play() {
        anim?.cancel()
        val ms = (520 / speed).toLong()
        anim = ValueAnimator.ofFloat(0f, 1f, 1f, 0f).apply {
            duration = ms * 2 + 450
            interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
            addUpdateListener {
                pos = it.animatedValue as Float
                applyPos()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        anim?.cancel()
        pos = 0f
    }

    companion object {
        fun hint(context: Context, palette: Palette, text: CharSequence) = TextView(context).apply {
            this.text = text
            setTextColor(palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, TypeScale.LABEL)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
}
