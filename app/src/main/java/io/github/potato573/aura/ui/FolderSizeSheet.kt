package io.github.potato573.aura.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.model.FolderLook
import io.github.potato573.aura.model.FolderSize
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/**
 * Dark bottom sheet that sets how big a folder is on the home: a preview of the folder over a
 * colourful backdrop, then three sizes (regular, enlarged, XXL). The check applies, the cross
 * (or a touch outside) cancels. Nothing changes on the home until the check is pressed.
 */
@SuppressLint("ViewConstructor")
class FolderSizeSheet(
    context: Context,
    private val accent: Int,
    private val look: FolderLook,
    private val corner: Float,
    private val tileColor: Int,
    private val placeholder: Int,
    private val bitmaps: List<Bitmap?>,
    current: FolderSize,
    private val bottomInset: Int,
    private val onApply: (FolderSize) -> Unit,
    private val onClosed: () -> Unit,
) : FrameLayout(context) {

    private var chosen = current
    private val preview = Preview(context)
    private val tiles = ArrayList<Pair<FolderSize, View>>()
    private val labels = ArrayList<Pair<FolderSize, TextView>>()
    private val sheet: LinearLayout
    private var closing = false

    init {
        isClickable = true
        setBackgroundColor(0x40000000)
        setOnClickListener { close() }
        sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = roundRect(0xFF1E1F22.toInt(), dp(Radius.SHEET_F)).also { }
            setPadding(dp(16), dp(10), dp(16), bottomInset + dp(20))
        }
        // Grab handle.
        sheet.addView(View(context).apply { background = roundRect(0x55FFFFFF, dp(2f)) }, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        })
        val head = FrameLayout(context)
        head.addView(text(context.getString(R.string.folder_size_title), 18f, 550, 0xFFFFFFFF.toInt()).apply { gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, dp(48)))
        head.addView(text("\u2715", 20f, 400, 0xFFFFFFFF.toInt()).apply {
            gravity = Gravity.CENTER
            setOnClickListener { close() }
        }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START))
        head.addView(text("\u2713", 22f, 400, 0xFFFFFFFF.toInt()).apply {
            gravity = Gravity.CENTER
            setOnClickListener { val c = chosen; close(); onApply(c) }
        }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END))
        sheet.addView(head, LinearLayout.LayoutParams(-1, dp(48)))
        sheet.addView(preview, LinearLayout.LayoutParams(-1, dp(210)).apply { topMargin = dp(8) })
        sheet.addView(text(context.getString(R.string.folder_size_label), 13f, 450, 0xFF8E9096.toInt()).apply { setPadding(dp(4), dp(20), 0, dp(10)) })
        val row = LinearLayout(context)
        val names = mapOf(
            FolderSize.REGULAR to R.string.folder_size_regular,
            FolderSize.LARGE to R.string.folder_size_large,
            FolderSize.XXL to R.string.folder_size_xxl,
        )
        for (size in FolderSize.entries) {
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener { chosen = size; mark(); preview.animateTo() }
            }
            val tile = Schematic(context, size)
            tiles += size to tile
            col.addView(tile, LinearLayout.LayoutParams(dp(82), dp(82)))
            val label = text(context.getString(names.getValue(size)), 13f, 450, 0xFFFFFFFF.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
            labels += size to label
            col.addView(label, LinearLayout.LayoutParams(-2, -2))
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        sheet.addView(row, LinearLayout.LayoutParams(-1, -2))
        addView(sheet, LayoutParams(-1, -2, Gravity.BOTTOM))
        mark()
    }

    private fun text(s: CharSequence, sp: Float, weight: Int, color: Int) = TextView(context).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = Fonts.sans(weight)
    }

    private fun mark() {
        for ((s, v) in tiles) {
            v.background = if (s == chosen) android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(20f); setColor(0); setStroke(dp(3), accent)
            } else null
        }
        for ((s, l) in labels) l.setTextColor(if (s == chosen) accent else 0xFFFFFFFF.toInt())
    }

    fun show(root: ViewGroup) {
        root.addView(this, ViewGroup.LayoutParams(-1, -1))
        alpha = 0f
        post {
            sheet.translationY = sheet.height.toFloat()
            animate().alpha(1f).setDuration(160).start()
            sheet.animate().translationY(0f).setDuration(280).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
    }

    fun close() {
        if (closing) return
        closing = true
        sheet.animate().translationY(sheet.height.toFloat()).setDuration(200).start()
        animate().alpha(0f).setDuration(200).withEndAction { (parent as? ViewGroup)?.removeView(this); onClosed() }.start()
    }

    /** The folder as it will look, on a purple-to-blue backdrop; it grows or shrinks when another size is picked. */
    private inner class Preview(context: Context) : View(context) {
        private val back = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private val rect = RectF()
        private var shown = chosen.span.toFloat() * (if (chosen == FolderSize.REGULAR) 0.5f else 1f)
        private var anim: ValueAnimator? = null

        private fun targetSize() = if (chosen == FolderSize.REGULAR) 0.5f else 1f
        private var morph = targetSize()

        fun animateTo() {
            anim?.cancel()
            val from = morph
            val to = targetSize()
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 260
                interpolator = android.view.animation.OvershootInterpolator(1.1f)
                addUpdateListener { morph = from + (to - from) * it.animatedValue as Float; invalidate() }
                start()
            }
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            box.set(0f, 0f, width.toFloat(), height.toFloat())
            back.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), intArrayOf(0xFFB06CFF.toInt(), 0xFF5B4CE0.toInt(), 0xFF1F4FB5.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(box, dp(Radius.CARD_F), dp(Radius.CARD_F), back)
            val side = dp(176f) * morph.coerceAtLeast(0.2f) * (if (morph < 0.99f) 0.62f else 1f)
            rect.set(width / 2f - side / 2f, height / 2f - side / 2f, width / 2f + side / 2f, height / 2f + side / 2f)
            if (chosen == FolderSize.REGULAR) {
                FolderGlyph.draw(c, look, rect, corner, tileColor, placeholder, bitmaps.take(4))
            } else {
                FolderGlyph.drawBig(c, chosen == FolderSize.XXL, rect, tileColor, placeholder, bitmaps.take(if (chosen == FolderSize.XXL) 9 else 7))
            }
        }
    }

    /** A small schematic of a size, like the choices in system folder settings. */
    private class Schematic(context: Context, private val size: FolderSize) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        override fun onDraw(c: Canvas) {
            p.color = 0xFF2C2D31.toInt()
            r.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawRoundRect(r, dp(20f), dp(20f), p)
            p.color = 0xFF6A6C72.toInt()
            val s = width.toFloat()
            fun sq(l: Float, t: Float, w: Float) { r.set(l, t, l + w, t + w); c.drawRoundRect(r, w * 0.28f, w * 0.28f, p) }
            when (size) {
                FolderSize.REGULAR -> {
                    val w = s * 0.14f; val g = s * 0.06f; val o = (s - (3 * w + 2 * g)) / 2f
                    for (i in 0 until 9) sq(o + (i % 3) * (w + g), o + (i / 3) * (w + g), w)
                }
                FolderSize.LARGE -> {
                    val w = s * 0.27f; val g = s * 0.07f; val o = (s - (2 * w + g)) / 2f
                    sq(o, o, w); sq(o + w + g, o, w); sq(o, o + w + g, w)
                    val m = w * 0.4f
                    for (i in 0 until 4) sq(o + w + g + (i % 2) * (m + w * 0.2f) + w * 0.0f, o + w + g + (i / 2) * (m + w * 0.2f), m)
                }
                FolderSize.XXL -> {
                    val w = s * 0.2f; val g = s * 0.05f; val o = (s - (3 * w + 2 * g)) / 2f
                    for (i in 0 until 8) sq(o + (i % 3) * (w + g), o + (i / 3) * (w + g), w)
                    val m = w * 0.4f
                    for (i in 0 until 4) sq(o + 2 * (w + g) + (i % 2) * (m + w * 0.2f), o + 2 * (w + g) + (i / 2) * (m + w * 0.2f), m)
                }
            }
        }
    }
}
