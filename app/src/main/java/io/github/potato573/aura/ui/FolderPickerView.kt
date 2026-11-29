package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.model.FolderLook
import io.github.potato573.aura.model.FolderStyle
import android.graphics.Bitmap
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/**
 * Bottom sheet for how folders look. [Mode.HOME] picks the closed folder on the home screen,
 * [Mode.INSIDE] picks the open layout and its columns. Every option is drawn with the real apps
 * of the folder that was held, so the choice can be judged without opening anything; changes
 * also apply at once behind the sheet. A touch outside closes it.
 */
@SuppressLint("ViewConstructor")
class FolderPickerView(
    context: Context,
    private val palette: Palette,
    private val mode: Mode,
    style: FolderStyle,
    look: FolderLook,
    columns: Int,
    bottomInset: Int,
    private val previews: List<Bitmap?>,
    private val tileColor: Int,
    private val corner: Float,
    private val onStyle: (FolderStyle) -> Unit,
    private val onLook: (FolderLook) -> Unit,
    private val onColumns: (Int) -> Unit,
    private val onDismissed: () -> Unit,
) : FrameLayout(context) {

    enum class Mode { HOME, INSIDE }

    private val cards = ArrayList<Pair<FolderStyle, LinearLayout>>()
    private val lookCards = ArrayList<Pair<FolderLook, LinearLayout>>()
    private val chips = ArrayList<Pair<Int, TextView>>()
    private val sketches = ArrayList<Sketch>()

    init {
        isClickable = true
        setBackgroundColor(0x33000000)
        val names = mapOf(
            FolderStyle.CARD to R.string.folder_card,
            FolderStyle.SHEET to R.string.folder_sheet,
            FolderStyle.FLOAT to R.string.folder_float,
            FolderStyle.WIDE to R.string.folder_wide,
        )
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = roundRect(palette.surfaceRaised, dp(28f))
            setPadding(dp(11), dp(16), dp(11), bottomInset + dp(12))
            addView(label(context.getString(if (mode == Mode.HOME) R.string.folder_look_title else R.string.folder_picker_title), 18f, 600).apply { setPadding(dp(8), 0, dp(8), dp(8)) })
        }
        if (mode == Mode.HOME) {
            val lookNames = mapOf(
                FolderLook.TILE to R.string.look_tile,
                FolderLook.CIRCLE to R.string.look_circle,
                FolderLook.OUTLINE to R.string.look_outline,
                FolderLook.BARE to R.string.look_bare,
                FolderLook.STACK to R.string.look_stack,
            )
            for (group in FolderLook.entries.chunked(3)) {
                val row = LinearLayout(context)
                for (l in group) {
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(6), dp(6), dp(6), dp(10))
                        isClickable = true
                        isFocusable = true
                        contentDescription = context.getString(lookNames.getValue(l))
                        setOnClickListener { onLook(l); markLook(l) }
                    }
                    card.addView(Glyph(context, l), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(92)))
                    card.addView(label(context.getString(lookNames.getValue(l)), 13f, 550).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(8), 0, 0)
                    })
                    lookCards += l to card
                    row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(dp(4), dp(4), dp(4), dp(4))
                    })
                }
                // A short last row keeps its cards the same width as the others.
                repeat(3 - group.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
                sheet.addView(row, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
        } else {
            for (pair in FolderStyle.entries.chunked(2)) {
                val row = LinearLayout(context)
                for (s in pair) {
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(6), dp(6), dp(6), dp(10))
                        isClickable = true
                        isFocusable = true
                        contentDescription = context.getString(names.getValue(s))
                        setOnClickListener { onStyle(s); markStyle(s) }
                    }
                    val sketch = Sketch(context, s, previews).also { sketches += it; it.columns = columns }
                    card.addView(sketch, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104)))
                    card.addView(label(context.getString(names.getValue(s)), 13f, 550).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(8), 0, 0)
                    })
                    cards += s to card
                    row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    })
                }
                sheet.addView(row, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            sheet.addView(label(context.getString(R.string.folder_columns), 14f, 600).apply { setPadding(dp(8), dp(10), dp(8), dp(6)) })
            val colRow = LinearLayout(context)
            for (n in 0..5) {
                val chip = label(if (n == 0) context.getString(R.string.folder_columns_auto) else n.toString(), 14f, 600).apply {
                    gravity = Gravity.CENTER
                    isClickable = true
                    setOnClickListener { onColumns(n); markColumns(n); sketches.forEach { it.columns = n } }
                }
                chips += n to chip
                colRow.addView(chip, LinearLayout.LayoutParams(0, dp(42), if (n == 0) 1.6f else 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
            }
            sheet.addView(colRow, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        addView(sheet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        if (mode == Mode.HOME) markLook(look) else { markStyle(style); markColumns(columns) }
    }

    private fun markLook(look: FolderLook) {
        for ((l, card) in lookCards) {
            val on = l == look
            card.background = roundRect(palette.field, dp(20f), if (on) palette.accentOnSurface else 0, if (on) dp(2) else 0)
            card.isSelected = on
        }
    }

    /** One closed-folder look on a wallpaper-like backdrop, drawn by the same code as the home. */
    private inner class Glyph(context: Context, private val look: FolderLook) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.shader = android.graphics.LinearGradient(0f, 0f, w, h, DesignTokens.pickerGradient(), null, android.graphics.Shader.TileMode.CLAMP)
            r.set(0f, 0f, w, h)
            c.drawRoundRect(r, dp(16f).toFloat(), dp(16f).toFloat(), p)
            p.shader = null
            val size = minOf(w, h) * 0.66f
            r.set((w - size) / 2f, (h - size) / 2f, (w + size) / 2f, (h + size) / 2f)
            FolderGlyph.draw(c, look, r, corner, tileColor, 0x33FFFFFF, previews)
        }
    }

    private fun label(text: String, sp: Float, weight: Int) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = Fonts.sans(weight)
        setTextColor(palette.textPrimary)
    }

    private fun markStyle(style: FolderStyle) {
        for ((s, card) in cards) {
            val on = s == style
            card.background = roundRect(palette.field, dp(20f), if (on) palette.accentOnSurface else 0, if (on) dp(2) else 0)
            card.isSelected = on
        }
    }

    private fun markColumns(n: Int) {
        for ((c, chip) in chips) {
            val on = c == n
            chip.background = roundRect(if (on) palette.accentOnSurface else palette.field, dp(21f))
            chip.setTextColor(if (on) 0xFFFFFFFF.toInt() else palette.textPrimary)
            chip.isSelected = on
        }
    }

    /** Small drawing of one open-folder layout, filled with the held folder's real apps. */
    private class Sketch(context: Context, private val style: FolderStyle, private val apps: List<Bitmap?>) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val r = RectF()
        private val src = android.graphics.Rect()

        /** 0 = the layout's own default. */
        var columns = 0
            set(v) { if (field != v) { field = v; invalidate() } }

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.shader = android.graphics.LinearGradient(0f, 0f, w, h, DesignTokens.pickerGradient(), null, android.graphics.Shader.TileMode.CLAMP)
            r.set(0f, 0f, w, h)
            c.drawRoundRect(r, dp(16f), dp(16f), p)
            p.shader = null
            val panel = 0x66FFFFFF
            val auto: Int
            when (style) {
                FolderStyle.CARD -> { r.set(w * .22f, h * .16f, w * .78f, h * .78f); auto = 2 }
                FolderStyle.SHEET -> { r.set(w * .08f, h * .46f, w * .92f, h + dp(20f)); auto = 3 }
                FolderStyle.WIDE -> { r.set(w * .06f, h * .3f, w * .94f, h * .72f); auto = 4 }
                FolderStyle.FLOAT -> { r.set(0f, 0f, 0f, 0f); auto = 3 }
            }
            val cols = if (columns > 0) columns else auto
            if (style != FolderStyle.FLOAT) {
                p.color = panel
                c.drawRoundRect(r, dp(10f), dp(10f), p)
            } else {
                p.color = 0x55000000
                c.drawRoundRect(RectF(0f, 0f, w, h), dp(16f), dp(16f), p)
                r.set(w * .12f, h * .22f, w * .88f, h * .78f)
            }
            val rows = 2
            val cw = r.width() / cols
            val ch = if (style == FolderStyle.SHEET) h * .18f else r.height() / rows
            val d = minOf(cw, ch) * 0.5f
            val total = if (apps.isEmpty()) cols * rows else minOf(apps.size, cols * rows)
            for (i in 0 until total) {
                val row = i / cols
                val col = i % cols
                val cx = r.left + cw * (col + .5f)
                val cy = r.top + dp(8f) + ch * (row + .5f)
                if (cy + d / 2 >= h) continue
                val bmp = apps.getOrNull(i)
                if (bmp != null) {
                    src.set(0, 0, bmp.width, bmp.height)
                    c.drawBitmap(bmp, src, RectF(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2), p)
                } else {
                    p.color = 0xFFFFFFFF.toInt()
                    c.drawRoundRect(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2, d * .3f, d * .3f, p)
                }
            }
        }

        private fun dp(v: Float) = v * resources.displayMetrics.density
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
