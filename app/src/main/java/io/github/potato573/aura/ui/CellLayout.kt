package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import io.github.potato573.aura.util.dp

/** One home page: a fixed grid of [columns] x [rows] equal cells. */
@SuppressLint("ViewConstructor")
class CellLayout(context: Context) : ViewGroup(context) {

    class LayoutParams(var cellX: Int, var cellY: Int, var spanX: Int = 1, var spanY: Int = 1, var fx: Int = 0, var fy: Int = 0) : ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)

    /** Icon width on this page; AURA's own grid items keep inside the line the icons make. */
    var iconPx = 0
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    /** Space between a cell's edge and the icon inside it; the outer limit for free items. */
    fun edgeInset(): Int = if (iconPx > 0 && cellWidth > iconPx) (cellWidth - iconPx) / 2 else 0

    private fun isOwnItem(c: View) = c is MusicView || c is ClockView || c is CalendarView
    private fun insetLeft(c: View, lp: LayoutParams) = if (isOwnItem(c) && lp.cellX == 0) edgeInset() else 0
    private fun insetRight(c: View, lp: LayoutParams) = if (isOwnItem(c) && lp.cellX + lp.spanX >= columns) edgeInset() else 0

    var columns = 4
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }
    var rows = 4
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    val cellWidth: Int get() = if (columns == 0) 0 else (width - paddingLeft - paddingRight) / columns
    val cellHeight: Int get() = if (rows == 0) 0 else (height - paddingTop - paddingBottom) / rows

    /** Cell highlighted as a drop target while dragging; null when none. */
    private var dropCell: Pair<Int, Int>? = null
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dropRect = RectF()

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
    }

    fun setDropHighlight(x: Int, y: Int, color: Int) {
        val next = x to y
        if (dropCell == next && dropPaint.color == color) return
        dropCell = next
        dropPaint.color = color
        invalidate()
    }

    fun clearDropHighlight() {
        if (dropCell != null) {
            dropCell = null
            invalidate()
        }
    }

    fun childAt(x: Int, y: Int): View? {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams as LayoutParams
            if (x >= lp.cellX && x < lp.cellX + lp.spanX && y >= lp.cellY && y < lp.cellY + lp.spanY) return c
        }
        return null
    }

    /** Cell under local point ([px], [py]), clamped into the grid. */
    fun cellAt(px: Float, py: Float): Pair<Int, Int> {
        val cw = cellWidth.coerceAtLeast(1)
        val ch = cellHeight.coerceAtLeast(1)
        val x = ((px - paddingLeft) / cw).toInt().coerceIn(0, columns - 1)
        val y = ((py - paddingTop) / ch).toInt().coerceIn(0, rows - 1)
        return x to y
    }

    fun cellRect(x: Int, y: Int, out: Rect, spanX: Int = 1, spanY: Int = 1) {
        val l = paddingLeft + x * cellWidth
        val t = paddingTop + y * cellHeight
        out.set(l, t, l + cellWidth * spanX, t + cellHeight * spanY)
    }

    /**
     * When above 0 the grid is exactly this tall whatever its parent offers. Inside a ScrollView
     * the parent offers its own viewport height, which would squeeze every row into it.
     */
    var forcedHeight = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (forcedHeight > 0) forcedHeight else MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight) / columns.coerceAtLeast(1)
        val ch = (h - paddingTop - paddingBottom) / rows.coerceAtLeast(1)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams as LayoutParams
            c.measure(
                MeasureSpec.makeMeasureSpec((cw * lp.spanX - insetLeft(c, lp) - insetRight(c, lp)).coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((ch * lp.spanY).coerceAtLeast(0), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = cellWidth
        val ch = cellHeight
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams as LayoutParams
            val x = paddingLeft + lp.cellX * cw
            val y = paddingTop + lp.cellY * ch
            val sx = cw * lp.fx / 100
            val sy = ch * lp.fy / 100
            c.layout(x + insetLeft(c, lp) + sx, y + sy, x + cw * lp.spanX - insetRight(c, lp) + sx, y + ch * lp.spanY + sy)
        }
    }

    private val blockTmp = Rect()
    private val probe = RectF()
    private val drawnTmp = RectF()

    /** Where an app (icon + label) dropped in cell ([x], [y]) would draw, in this view's coordinates. */
    fun appRectAt(x: Int, y: Int, out: RectF) {
        val l = paddingLeft + x * cellWidth
        val t = paddingTop + y * cellHeight
        val sample = (0 until childCount).map { getChildAt(it) }.firstOrNull { it is IconView && it.width > 0 && !it.isBig } as IconView?
        if (sample != null) {
            sample.blockBounds(blockTmp)
            val cx = l + cellWidth / 2f
            val cy = t + (sample.height.coerceAtMost(cellHeight)) / 2f + (blockTmp.exactCenterY() - sample.height / 2f)
            out.set(cx - blockTmp.width() / 2f, cy - blockTmp.height() / 2f, cx + blockTmp.width() / 2f, cy + blockTmp.height() / 2f)
        } else {
            val inset = dp(10f)
            out.set(l + inset, t + inset, l + cellWidth - inset, t + cellHeight - inset)
        }
    }

    /**
     * True when an app in cell ([x], [y]) would sit on the drawing of one of AURA's own widgets.
     * Those widgets only claim cells loosely: the empty part of their area takes apps.
     */
    fun drawingCovers(x: Int, y: Int): Boolean {
        appRectAt(x, y, probe)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c !is Fitted || c.visibility != VISIBLE) continue
            drawnTmp.set(c.left.toFloat(), c.top.toFloat(), c.right.toFloat(), c.bottom.toFloat())
            val a = c.fitAspect()
            if (a > 0f && drawnTmp.height() > 0f) {
                if (drawnTmp.width() / drawnTmp.height() > a) drawnTmp.inset((drawnTmp.width() - drawnTmp.height() * a) / 2f, 0f)
                else drawnTmp.inset(0f, (drawnTmp.height() - drawnTmp.width() / a) / 2f)
            }
            drawnTmp.inset(dp(2f), dp(2f))
            if (RectF.intersects(drawnTmp, probe)) return true
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        val cell = dropCell ?: return
        val l = paddingLeft + cell.first * cellWidth
        val t = paddingTop + cell.second * cellHeight
        // Hug the app (icon + label) instead of painting the whole, taller grid cell.
        var sample: IconView? = null
        var occupant: IconView? = null
        for (i in 0 until childCount) {
            val c = getChildAt(i) as? IconView ?: continue
            if (sample == null && !c.isBig) sample = c
            val lp = c.layoutParams as LayoutParams
            if (cell.first == lp.cellX && cell.second == lp.cellY) occupant = c
        }
        val ref = occupant ?: sample
        if (ref != null && ref.width > 0) {
            ref.blockBounds(blockTmp)
            val bw = blockTmp.width().toFloat()
            val bh = blockTmp.height().toFloat()
            val cx = l + cellWidth / 2f
            val cy = if (occupant != null) ref.top + blockTmp.exactCenterY() else t + cellHeight / 2f
            dropRect.set(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2)
        } else {
            val inset = dp(6f)
            dropRect.set(l + inset, t + inset, l + cellWidth - inset, t + cellHeight - inset)
        }
        val r = dp(Radius.CONTROL_F)
        canvas.drawRoundRect(dropRect, r, r, dropPaint)
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is LayoutParams
    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = LayoutParams(0, 0)
    override fun shouldDelayChildPressedState() = false
}
