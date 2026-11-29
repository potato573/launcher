package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.potato573.aura.R
import io.github.potato573.aura.anim.Spring
import io.github.potato573.aura.anim.SpringAnimator
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.data.IconCache
import io.github.potato573.aura.model.FolderItem
import io.github.potato573.aura.model.FolderStyle
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect
import kotlin.math.ceil

/**
 * An open folder: a card that grows out of the folder icon, with an editable name and the
 * folder's apps. Apps can be launched, long-pressed for their menu, or dragged back out.
 */
@SuppressLint("ViewConstructor")
class FolderView(
    context: Context,
    private val palette: Palette,
    private val icons: IconCache,
    val folder: FolderItem,
    private val apps: List<AppEntry>,
    private val iconSize: Int,
    private val style: FolderStyle = FolderStyle.CARD,
    forcedColumns: Int = 0,
) : FrameLayout(context) {

    var onLaunch: ((AppEntry, IconView) -> Unit)? = null
    var onLongPress: ((AppEntry, IconView) -> Unit)? = null
    var onRename: ((String) -> Unit)? = null
    var onClosed: (() -> Unit)? = null

    /** Open amount, 0..1, every frame (drives the background blur). */
    var onProgress: ((Float) -> Unit)? = null

    private val title = EditText(context).apply {
        setText(folder.title)
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = Fonts.sans(500)
        setTextColor(palette.textPrimary)
        setHintTextColor(palette.textSecondary)
        hint = context.getString(R.string.folder_name_hint)
        gravity = Gravity.CENTER
        background = null
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                commitTitle()
                v.clearFocus()
                hideKeyboard()
                true
            } else {
                false
            }
        }
    }

    private val grid = CellLayout(context)
    /** Turned sideways the screen is wide and short: more columns, fewer rows. */
    private val sideways = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    private val columns = when {
        sideways -> minOf(if (apps.size <= 12) 6 else 8, apps.size.coerceAtLeast(1))
        forcedColumns > 0 -> minOf(forcedColumns, apps.size.coerceAtLeast(1))
        style == FolderStyle.WIDE -> minOf(4, apps.size.coerceAtLeast(1))
        apps.size <= 4 -> 2
        apps.size <= 9 -> 3
        else -> 4
    }
    private val gridScroll = android.widget.ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
    }
    private val rows = ceil(apps.size / columns.toFloat()).toInt().coerceAtLeast(1)
    private val cellW = if (style == FolderStyle.WIDE) {
        ((context.resources.displayMetrics.widthPixels - dp(72)) / columns).coerceAtLeast(iconSize)
    } else {
        iconSize + dp(36)
    }
    private val cellH = iconSize + dp(40)

    val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = when (style) {
            FolderStyle.FLOAT -> null
            FolderStyle.SHEET -> android.graphics.drawable.GradientDrawable().apply {
                setColor(palette.glassPanel)
                setStroke(dp(1), palette.glassStroke)
                val r = dp(32f)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            else -> roundRect(palette.glassPanel, dp(32f), palette.glassStroke, dp(1))
        }
        if (style == FolderStyle.SHEET) gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        setPadding(dp(12), dp(16), dp(12), dp(16))
    }

    /** Height of the card once measured; the sheet slides by this much. */
    private var cardH = 0

    private var closing = false
    private val anim = SpringAnimator(Spring.STIFFNESS_MEDIUM, 0.82f, 0.002f, this) { p ->
        if (style == FolderStyle.SHEET) {
            card.alpha = 1f
            card.translationY = (1f - p.coerceIn(0f, 1f)) * cardH
        } else {
            card.alpha = p.coerceIn(0f, 1f)
            val s = 0.6f + 0.4f * p
            card.scaleX = s
            card.scaleY = s
        }
        // With real blur behind, a light dim is enough; without it the dim does more work.
        val dim = if (style == FolderStyle.FLOAT) 0.4f else if (palette.blur) 0.12f else 0.3f
        setBackgroundColor(Palette.withAlpha(0xFF000000.toInt(), dim * p.coerceIn(0f, 1f)))
        onProgress?.invoke(p.coerceIn(0f, 1f))
    }

    init {
        isClickable = true
        grid.columns = columns
        grid.rows = rows
        // Cells keep their size; a tall folder scrolls inside the card.
        grid.forcedHeight = cellH * rows
        apps.forEachIndexed { i, app ->
            val v = IconView(context)
            v.iconSize = iconSize
            if (style == FolderStyle.FLOAT) v.setColors(0xFFFFFFFF.toInt(), onWallpaper = true) else v.setColors(palette.textPrimary, onWallpaper = false)
            v.item = app
            v.bindApp(app, icons)
            v.setOnClickListener { onLaunch?.invoke(app, v) }
            v.setOnLongClickListener { onLongPress?.invoke(app, v); true }
            grid.addView(v, CellLayout.LayoutParams(i % columns, i / columns))
        }
        if (style == FolderStyle.FLOAT) title.setTextColor(0xFFFFFFFF.toInt())
        card.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        gridScroll.addView(grid, LayoutParams(cellW * columns, cellH * rows))
        card.addView(gridScroll, LinearLayout.LayoutParams(cellW * columns, cellH * rows).apply { topMargin = dp(8) })
        addView(card, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** Opens centred on screen, growing from [anchor] (root coordinates). */
    fun open(root: ViewGroup, anchor: Rect, bottomInset: Int = 0) {
        root.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Large folders scroll inside the card instead of running off screen.
        val maxGrid = (root.height * if (sideways) 0.45f else if (style == FolderStyle.SHEET) 0.5f else 0.6f).toInt()
        (gridScroll.layoutParams as LinearLayout.LayoutParams).height = minOf(cellH * rows, maxGrid)
        if (style == FolderStyle.SHEET) {
            card.setPadding(dp(12), dp(16), dp(12), dp(16) + bottomInset)
            card.measure(
                MeasureSpec.makeMeasureSpec(root.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(root.height, MeasureSpec.AT_MOST),
            )
            cardH = card.measuredHeight
            (card.layoutParams as LayoutParams).apply {
                width = LayoutParams.MATCH_PARENT
                gravity = Gravity.BOTTOM
                leftMargin = 0
                topMargin = 0
            }
            anim.snapTo(0f)
            card.setLayerType(LAYER_TYPE_HARDWARE, null)
            anim.animateTo(1f) { card.setLayerType(LAYER_TYPE_NONE, null) }
            return
        }
        card.measure(
            MeasureSpec.makeMeasureSpec(root.width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(root.height, MeasureSpec.AT_MOST),
        )
        val w = card.measuredWidth
        val h = card.measuredHeight
        val x = ((root.width - w) / 2).coerceAtLeast(0)
        val y = ((root.height - h) / 2 - dp(24)).coerceAtLeast(root.paddingTop)
        (card.layoutParams as LayoutParams).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = x
            topMargin = y
        }
        card.pivotX = (anchor.centerX() - x).toFloat()
        card.pivotY = (anchor.centerY() - y).toFloat()
        anim.snapTo(0f)
        card.setLayerType(LAYER_TYPE_HARDWARE, null)
        anim.animateTo(1f) { card.setLayerType(LAYER_TYPE_NONE, null) }
    }

    private fun commitTitle() {
        val t = title.text.toString().trim()
        if (t != folder.title) onRename?.invoke(t)
    }

    private fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
    }

    /** Closes the folder; [animate] = false removes it at once (e.g. when a drag starts). */
    fun close(animate: Boolean = true) {
        if (closing) return
        closing = true
        commitTitle()
        hideKeyboard()
        if (!animate) {
            anim.cancel()
            (parent as? ViewGroup)?.removeView(this)
            onClosed?.invoke()
            return
        }
        anim.spring.dampingRatio = 1f
        anim.spring.stiffness = Spring.STIFFNESS_HIGH
        anim.animateTo(0f) {
            (parent as? ViewGroup)?.removeView(this)
            onClosed?.invoke()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Touch on the dimmed area outside the card closes the folder.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) close()
        return true
    }
}
