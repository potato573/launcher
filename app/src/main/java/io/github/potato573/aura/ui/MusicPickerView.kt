package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.model.MusicStyle
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/**
 * Bottom sheet with a live sample of every music-player look, two per row. Picking one changes
 * the player on the home screen at once and the sheet stays open, so looks can be compared
 * against the real thing behind the light dim. A touch outside closes it.
 */
@SuppressLint("ViewConstructor")
class MusicPickerView(
    context: Context,
    private val palette: Palette,
    current: MusicStyle,
    bottomInset: Int,
    /** Shown only when the player sits on the grid: opens move/resize mode. */
    private val onEdit: (() -> Unit)?,
    private val onPick: (MusicStyle) -> Unit,
    private val onDismissed: () -> Unit,
) : FrameLayout(context) {

    private val cards = ArrayList<Pair<MusicStyle, LinearLayout>>()

    init {
        isClickable = true
        setBackgroundColor(0x33000000)
        val names = listOf(
            R.string.music_pill, R.string.music_slim, R.string.music_card, R.string.music_bubble, R.string.music_wave,
            R.string.music_square, R.string.music_circle, R.string.music_disc, R.string.music_poster, R.string.music_leaf,
            R.string.music_hex, R.string.music_stack, R.string.music_bar, R.string.music_notch, R.string.music_badge,
        )
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (pair in MusicStyle.entries.chunked(2)) {
            val row = LinearLayout(context)
            for (style in pair) {
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(6), dp(6), dp(6), dp(10))
                    isClickable = true
                    isFocusable = true
                    contentDescription = context.getString(names[style.ordinal])
                    setOnClickListener {
                        onPick(style)
                        mark(style)
                    }
                }
                val stage = FrameLayout(context).apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        DesignTokens.pickerGradient(),
                    ).apply { cornerRadius = dp(16f) }
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    val sample = MusicView(context, live = false, embedded = true).apply {
                        this.style = style
                        setColors(false, palette)
                        isClickable = false
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    addView(sample, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                }
                card.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104)))
                card.addView(TextView(context).apply {
                    text = context.getString(names[style.ordinal])
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Fonts.sans(550)
                    setTextColor(palette.textPrimary)
                    setPadding(0, dp(8), 0, 0)
                })
                cards += style to card
                row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(5), dp(5), dp(5), dp(5))
                })
            }
            list.addView(row, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = roundRect(palette.surfaceRaised, dp(28f))
            setPadding(dp(11), dp(16), dp(11), bottomInset + dp(8))
            addView(TextView(context).apply {
                setText(R.string.music_picker_title)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Fonts.sans(600)
                setTextColor(palette.textPrimary)
                setPadding(dp(8), 0, dp(8), dp(8))
            })
            if (onEdit != null) {
                addView(TextView(context).apply {
                    setText(R.string.music_move_resize)
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    typeface = Fonts.sans(600)
                    setTextColor(palette.accentOnSurface)
                    background = roundRect(palette.field, dp(Radius.CARD_F))
                    isClickable = true
                    setOnClickListener { dismiss(); onEdit.invoke() }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply {
                    setMargins(dp(5), 0, dp(5), dp(6))
                })
            }
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
            })
        }
        val height = (resources.displayMetrics.heightPixels * 0.62f).toInt()
        addView(sheet, LayoutParams(LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM))
        mark(current)
    }

    private fun mark(style: MusicStyle) {
        for ((s, card) in cards) {
            val on = s == style
            card.background = roundRect(palette.field, dp(20f), if (on) palette.accentOnSurface else 0, if (on) dp(2) else 0)
            card.isSelected = on
        }
    }

    fun show(root: ViewGroup) {
        root.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        alpha = 0f
        animate().alpha(1f).setDuration(160).start()
    }

    fun dismiss() {
        val parent = parent as? ViewGroup ?: return
        animate().cancel()
        parent.removeView(this)
        onDismissed()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) dismiss()
        return true
    }
}
