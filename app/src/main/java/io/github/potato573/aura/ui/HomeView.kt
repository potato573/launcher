package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/**
 * Static structure of the home screen, top to bottom:
 * clock and date, paged favourites, page dots, (optional) default-launcher card, dock,
 * search pill. Content is bound by [LauncherActivity].
 */
@SuppressLint("ViewConstructor")
class HomeView(context: Context) : LinearLayout(context) {

    val clock = ClockView(context)

    val clockBlock = FrameLayout(context).apply {
        setPadding(0, dp(12), 0, 0)
        addView(clock, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    }

    val music = MusicView(context, live = true).apply { visibility = GONE }

    val workspace = Workspace(context)
    val indicator = PageIndicator(context)
    val dock = DockView(context)

    val promptText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Fonts.sans(500)
        text = context.getString(R.string.default_prompt_title)
    }
    val promptAction = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Fonts.sans(650)
        text = context.getString(R.string.default_prompt_action)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        isClickable = true
        isFocusable = true
    }
    val promptClose = ImageView(context).apply {
        setImageResource(R.drawable.ic_close)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(R.string.dismiss)
        isClickable = true
        isFocusable = true
    }
    val prompt = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), 0, dp(4), 0)
        minimumHeight = dp(52)
        addView(promptText, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(promptAction, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(promptClose, LayoutParams(dp(44), dp(44)))
        visibility = GONE
    }

    val searchText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Fonts.sans(450)
        text = context.getString(R.string.search_hint)
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(12)
    }
    val searchPill = FrameLayout(context).apply {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.search_hint)
        setPadding(dp(20), 0, dp(20), 0)
        addView(searchText, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(clockBlock, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(music, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(dp(16), dp(4), dp(16), dp(8))
        })
        addView(workspace, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(indicator, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(4), 0, dp(10))
        })
        addView(prompt, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), 0, dp(16), dp(12))
        })
        addView(dock, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
        addView(searchPill, LayoutParams(LayoutParams.MATCH_PARENT, dp(50)).apply {
            setMargins(dp(16), 0, dp(16), dp(12))
        })
    }

    /**
     * [darkText] is true for light wallpapers. Text then switches to near-black with no
     * shadow; on dark wallpapers it is white with a soft shadow for legibility.
     */
    /** Colours for a clock face (the top one or the one on the grid). */
    fun styleClock(c: ClockView, darkText: Boolean, palette: Palette) {
        val fg = if (darkText) DesignTokens.ON_WALLPAPER_DARK else DesignTokens.ON_WALLPAPER_LIGHT
        val sub = if (darkText) 0xCC15161A.toInt() else 0xE6FFFFFF.toInt()
        c.setColors(fg, sub, if (darkText) palette.accent else Palette.blend(palette.accent, -1, 0.35f), withShadow = !darkText)
    }

    fun applyWallpaperContrast(darkText: Boolean, palette: Palette) {
        val fg = if (darkText) DesignTokens.ON_WALLPAPER_DARK else DesignTokens.ON_WALLPAPER_LIGHT
        val sub = if (darkText) 0xCC15161A.toInt() else 0xE6FFFFFF.toInt()
        styleClock(clock, darkText, palette)
        indicator.color = fg
        music.setColors(darkText, palette)
        dock.setSurface(darkText, palette.opacity)
        val (pillBg, pillStroke) = DockView.glassColors(darkText, palette.opacity)
        searchPill.background = roundRect(pillBg, dp(25f), pillStroke, dp(1))
        searchText.setTextColor(sub)
        val icon = context.getDrawable(R.drawable.ic_search)?.mutate()
        icon?.setTint(sub)
        searchText.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)

        prompt.background = roundRect(palette.surfaceRaised, dp(Radius.CARD_F), palette.glassStroke, dp(1))
        prompt.elevation = dp(4f)
        promptText.setTextColor(palette.textPrimary)
        promptAction.setTextColor(palette.accentOnSurface)
        promptClose.setColorFilter(palette.textSecondary)
    }

    /** The player sits either right under the clock or just above the dock area. */
    fun setMusicPlace(place: io.github.potato573.aura.model.MusicPlace) {
        val top = place == io.github.potato573.aura.model.MusicPlace.TOP
        val atTop = indexOfChild(music) == indexOfChild(clockBlock) + 1
        if (top == atTop) return
        val lp = music.layoutParams
        removeView(music)
        addView(music, if (top) indexOfChild(clockBlock) + 1 else indexOfChild(prompt), lp)
    }

    fun setSections(clock: Boolean, search: Boolean, dockVisible: Boolean) {
        clockBlock.visibility = if (clock) View.VISIBLE else View.GONE
        searchPill.visibility = if (search) View.VISIBLE else View.GONE
        dock.visibility = if (dockVisible) View.VISIBLE else View.GONE
    }
}
