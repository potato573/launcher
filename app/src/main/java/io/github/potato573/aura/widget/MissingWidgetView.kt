package io.github.potato573.aura.widget

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.ui.Palette
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/** Stands in for a widget whose app was removed or which failed to load. */
@SuppressLint("ViewConstructor")
class MissingWidgetView(context: Context, palette: Palette) : TextView(context) {
    init {
        setText(R.string.widget_unavailable)
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Fonts.sans(500)
        setTextColor(palette.textSecondary)
        background = roundRect(palette.glassPanel, dp(20f), palette.glassStroke, dp(1))
        setPadding(dp(12), dp(12), dp(12), dp(12))
        isLongClickable = true
    }
}
