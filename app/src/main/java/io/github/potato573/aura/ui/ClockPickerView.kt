package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.model.ClockStyle
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/** Bottom sheet with a live preview of every clock face, two per row. */
@SuppressLint("ViewConstructor")
class ClockPickerView(
    context: Context,
    palette: Palette,
    current: ClockStyle,
    bottomInset: Int,
    private val onPick: (ClockStyle) -> Unit,
    private val onDismissed: () -> Unit,
) : FrameLayout(context) {

    /** The tappable cards, in [ClockStyle] order. */
    val cards = ArrayList<LinearLayout>()

    init {
        isClickable = true
        // Light dim only: the clock on the home screen is the live preview of the size.
        setBackgroundColor(0x33000000)
        val names = resources.getStringArray(R.array.clock_styles)
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (pair in ClockStyle.entries.chunked(2)) {
            val row = LinearLayout(context)
            for (style in pair) {
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundRect(
                        palette.field, dp(20f),
                        if (style == current) palette.accentOnSurface else 0, if (style == current) dp(2) else 0,
                    )
                    setPadding(dp(6), dp(10), dp(6), dp(10))
                    isClickable = true
                    isFocusable = true
                    isSelected = style == current
                    contentDescription = names[style.ordinal]
                    setOnClickListener {
                        onPick(style)
                        dismiss()
                    }
                }
                val preview = ClockView(context).apply {
                    this.style = style
                    setColors(palette.textPrimary, palette.textSecondary, palette.accentOnSurface, withShadow = false)
                    isClickable = false
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                card.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(80)))
                card.addView(TextView(context).apply {
                    text = names[style.ordinal]
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Fonts.sans(550)
                    setTextColor(palette.textPrimary)
                })
                cards += card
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
                setText(R.string.clock_picker_title)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Fonts.sans(600)
                setTextColor(palette.textPrimary)
                setPadding(dp(8), 0, dp(8), dp(8))
            })
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
            })
        }
        val height = (resources.displayMetrics.heightPixels * 0.62f).toInt()
        addView(sheet, LayoutParams(LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM))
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
        // A touch outside the sheet closes the picker.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) dismiss()
        return true
    }
}
