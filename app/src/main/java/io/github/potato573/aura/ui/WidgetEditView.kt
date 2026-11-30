package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.anim.Spring
import io.github.potato573.aura.anim.SpringAnimator
import io.github.potato573.aura.model.Cell
import io.github.potato573.aura.model.WidgetItem
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect
import io.github.potato573.aura.widget.WidgetSizing
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Edit mode for one widget: a frame with resize handles around it and a small bar of
 * actions. Drag the widget to move it (hold at a screen edge to change page), drag a
 * handle to resize. The frame snaps to cells and turns red where the widget would not fit.
 */
@SuppressLint("ViewConstructor")
class WidgetEditView(
    context: Context,
    private val palette: Palette,
    private val host: Host,
    var item: WidgetItem,
    private val bounds: WidgetSizing.Bounds,
    private val widget: View,
) : FrameLayout(context) {

    interface Host {
        val workspace: Workspace
        val columns: Int
        val rows: Int
        val canReconfigure: Boolean
        /** AURA's clock and player: the bar offers their look instead of the app's settings. */
        val canStyle: Boolean
        fun style(item: WidgetItem)
        fun isFree(item: WidgetItem, cell: Cell, spanX: Int, spanY: Int): Boolean
        /** True when no other item claims those cells (AURA's widgets prefer such a place). */
        fun isEmpty(item: WidgetItem, cell: Cell, spanX: Int, spanY: Int): Boolean
        /** Applies the new place and size; the home is rebound afterwards. */
        fun commit(item: WidgetItem, cell: Cell, spanX: Int, spanY: Int, fx: Int, fy: Int)
        fun requestNewPage()
        fun pageHasItems(page: Int): Boolean
        fun remove(item: WidgetItem)
        fun reconfigure(item: WidgetItem)
        fun onClosed()
    }

    private enum class Mode { NONE, MOVE, LEFT, RIGHT, TOP, BOTTOM }

    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var started = false
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    /** Committed area and the one under the finger, in root coordinates. */
    private val frame = RectF()
    private val target = RectF()
    private var targetCell = item.cell
    private var targetX = item.spanX
    private var targetY = item.spanY
    private var targetOk = true
    private var targetFx = item.fx
    private var targetFy = item.fy
    private var hugX = 0f
    private var hugY = 0f
    private val baseRect = RectF()
    private val drawn = RectF()
    private val other = RectF()
    private val otherI = Rect()
    /** The lifted view is the whole cell area; the drawing sits this far inside it. */
    private var liftDx = 0f
    private var liftDy = 0f
    private var fitDx = 0f
    private var fitDy = 0f
    /** Free placement for every widget, the system's (Google...) as well as AURA's own. */
    private val fine: Boolean get() = true
    private val own: Boolean get() = item.provider.startsWith("aura/")
    private val start = RectF()

    var isMoving = false
        private set

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2f)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmp = Rect()
    private val edge = context.dp(28f)
    private var edgeDir = 0
    private var edgeSince = 0L
    private var closing = false

    private val appear = SpringAnimator(Spring.STIFFNESS_MEDIUM, 0.8f, 0.002f, this) {
        alpha = it.coerceIn(0f, 1f)
    }

    private val bar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = roundRect(palette.glassPanel, dp(Radius.CARD_F), palette.glassStroke, dp(1))
        setPadding(dp(4), dp(4), dp(4), dp(4))
        elevation = dp(2f)
    }

    init {
        setWillNotDraw(false)
        isClickable = true
        fun button(text: Int, action: () -> Unit) = TextView(context).apply {
            setText(text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Fonts.sans(600)
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
            minHeight = dp(40)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        // Same order for every widget: change it, remove it, done.
        if (host.canStyle) bar.addView(button(R.string.widget_style) { close(); host.style(item) })
        else if (host.canReconfigure) bar.addView(button(R.string.widget_reconfigure) { host.reconfigure(item); close() })
        bar.addView(button(R.string.widget_remove) { host.remove(item); close() })
        bar.addView(button(R.string.widget_done) { close() })
        addView(bar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun show(root: ViewGroup) {
        root.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        alpha = 0f
        post {
            refreshFrame()
            appear.animateTo(1f)
        }
    }

    /** Re-reads the committed position after the home was rebound. */
    fun refreshFrame() {
        if (!areaRect(item.cell, item.spanX, item.spanY, frame, item.fx, item.fy)) return close()
        target.set(frame)
        targetFx = item.fx
        targetFy = item.fy
        targetCell = item.cell
        targetX = item.spanX
        targetY = item.spanY
        targetOk = true
        placeBar()
        invalidate()
    }

    private fun page(index: Int): CellLayout? = host.workspace.pages.getOrNull(index)

    private fun offsetOf(view: View): IntArray {
        val v = IntArray(2)
        val me = IntArray(2)
        view.getLocationInWindow(v)
        getLocationInWindow(me)
        return intArrayOf(v[0] - me[0], v[1] - me[1])
    }

    /** Area of a cell range on its page, in this view's coordinates. False if not on screen. */
    private fun areaRect(cell: Cell, sx: Int, sy: Int, out: RectF, fx: Int = 0, fy: Int = 0): Boolean {
        val p = page(cell.page) ?: return false
        if (p.cellWidth <= 0) return false
        p.cellRect(cell.x, cell.y, tmp, sx, sy)
        if (item.provider.startsWith("aura/")) {
            // AURA's own items stop at the line the icons make, so the frame must too.
            val inset = p.edgeInset()
            if (cell.x == 0) tmp.left += inset
            if (cell.x + sx >= p.columns) tmp.right -= inset
        }
        val o = offsetOf(p)
        out.set((o[0] + tmp.left).toFloat(), (o[1] + tmp.top).toFloat(), (o[0] + tmp.right).toFloat(), (o[1] + tmp.bottom).toFloat())
        if (fine) out.offset(p.cellWidth * fx / 100f, p.cellHeight * fy / 100f)
        // The frame hugs what is drawn instead of the whole cell area around it.
        val rw = out.width()
        val rh = out.height()
        hugX = 0f
        hugY = 0f
        val aspect = (widget as? Fitted)?.fitAspect()
        if (aspect != null && aspect > 0f && out.width() > 0f && out.height() > 0f) {
            if (out.width() / out.height() > aspect) {
                val w = out.height() * aspect
                out.inset((out.width() - w) / 2f, 0f)
            } else {
                val h = out.width() / aspect
                out.inset(0f, (out.height() - h) / 2f)
            }
            hugX = (rw - out.width()) / 2f
            hugY = (rh - out.height()) / 2f
        }
        return true
    }

    private fun placeBar() {
        bar.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val lp = bar.layoutParams as LayoutParams
        val below = frame.bottom + dp(12)
        lp.leftMargin = (frame.centerX() - bar.measuredWidth / 2f).roundToInt().coerceIn(dp(8), (width - bar.measuredWidth - dp(8)).coerceAtLeast(dp(8)))
        lp.topMargin = if (below + bar.measuredHeight < height - dp(24)) below.toInt() else (frame.top - dp(12) - bar.measuredHeight).toInt().coerceAtLeast(dp(8))
        bar.layoutParams = lp
    }

    override fun onDraw(canvas: Canvas) {
        val r = dp(Radius.CARD_F)
        val area = if (mode == Mode.NONE) frame else target
        val color = if (targetOk) palette.accent else DesignTokens.DANGER
        fill.color = Palette.withAlpha(color, if (mode == Mode.NONE) 0.10f else 0.22f)
        canvas.drawRoundRect(area, r, r, fill)
        stroke.color = color
        canvas.drawRoundRect(area, r, r, stroke)
        if (mode != Mode.MOVE) {
            handle.color = 0xFFFFFFFF.toInt()
            val hr = dp(7f)
            for ((x, y, on) in handles(area)) {
                if (!on) continue
                canvas.drawCircle(x, y, hr, handle)
                canvas.drawCircle(x, y, hr, stroke)
            }
        }
    }

    private fun handles(a: RectF) = listOf(
        Triple(a.left, a.centerY(), bounds.resizeX),
        Triple(a.right, a.centerY(), bounds.resizeX),
        Triple(a.centerX(), a.top, bounds.resizeY),
        Triple(a.centerX(), a.bottom, bounds.resizeY),
    )

    private fun hit(x: Float, y: Float): Mode {
        val reach = dp(28f)
        val h = handles(frame)
        val modes = listOf(Mode.LEFT, Mode.RIGHT, Mode.TOP, Mode.BOTTOM)
        for (i in h.indices) if (h[i].third && abs(x - h[i].first) < reach && abs(y - h[i].second) < reach) return modes[i]
        return if (frame.contains(x, y)) Mode.MOVE else Mode.NONE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mode = hit(ev.x, ev.y)
                if (mode == Mode.NONE) {
                    close()
                    return true
                }
                downX = ev.x
                downY = ev.y
                start.set(frame)
                started = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE) return true
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!started && abs(dx) < slop && abs(dy) < slop) return true
                if (!started) {
                    started = true
                    if (mode == Mode.MOVE) lift()
                }
                if (mode == Mode.MOVE) drag(ev.x, ev.y, dx, dy) else resize(dx, dy)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = mode
                mode = Mode.NONE
                edgeDir = 0
                if (started && was != Mode.NONE) {
                    if (was == Mode.MOVE) drop()
                    if (targetOk && ev.actionMasked == MotionEvent.ACTION_UP) {
                        host.commit(item, targetCell, targetX, targetY, targetFx, targetFy)
                    } else {
                        host.commit(item, item.cell, item.spanX, item.spanY, item.fx, item.fy)
                    }
                    post { refreshFrame() }
                }
                invalidate()
            }
        }
        return true
    }

    /** The real widget leaves its page and follows the finger above everything else. */
    private fun lift() {
        isMoving = true
        val w = widget.width
        val h = widget.height
        (widget.parent as? ViewGroup)?.removeView(widget)
        addView(widget, 0, LayoutParams(w, h))
        run {
            val p = page(item.cell.page) ?: return@run
            val o = offsetOf(p)
            // How far the drawing sits inside the cell area, so a drag can be turned back into cells.
            fitDx = start.left - (o[0] + p.paddingLeft + item.cell.x * p.cellWidth + p.cellWidth * item.fx / 100f)
            fitDy = start.top - (o[1] + p.paddingTop + item.cell.y * p.cellHeight + p.cellHeight * item.fy / 100f)
        }
        liftDx = (w - start.width()) / 2f
        liftDy = (h - start.height()) / 2f
        widget.translationX = start.left - liftDx
        widget.translationY = start.top - liftDy
        widget.scaleX = 1.03f
        widget.scaleY = 1.03f
        widget.alpha = 0.92f
        bar.visibility = INVISIBLE
    }

    private fun drop() {
        removeView(widget)
        widget.translationX = 0f
        widget.translationY = 0f
        widget.scaleX = 1f
        widget.scaleY = 1f
        widget.alpha = 1f
        isMoving = false
        bar.visibility = VISIBLE
    }

    private fun drag(x: Float, y: Float, dx: Float, dy: Float) {
        widget.translationX = start.left + dx - liftDx
        widget.translationY = start.top + dy - liftDy
        edgeScroll(x)
        val pageIndex = host.workspace.currentPage
        val p = page(pageIndex) ?: return
        val o = offsetOf(p)
        val cw = p.cellWidth.coerceAtLeast(1)
        val ch = p.cellHeight.coerceAtLeast(1)
        if (fine) {
            // Free placement: the drawing goes wherever the finger puts it inside the page (and
            // inside the line the icons make), right up against its neighbours. The grid keeps a
            // claim on the nearest empty cells; the rest is a fine offset from them.
            val inset = if (own) p.edgeInset().toFloat() else 0f
            val left = o[0] + p.paddingLeft + inset
            val top = (o[1] + p.paddingTop).toFloat()
            val right = o[0] + p.paddingLeft + cw * host.columns - inset
            val bottom = (o[1] + p.paddingTop + ch * host.rows).toFloat()
            val w = start.width()
            val h = start.height()
            val l = (start.left + dx).coerceIn(left, (right - w).coerceAtLeast(left))
            val t = (start.top + dy).coerceIn(top, (bottom - h).coerceAtLeast(top))
            drawn.set(l, t, l + w, t + h)
            widget.translationX = l - liftDx
            widget.translationY = t - liftDy
            val cx = ((drawn.centerX() - o[0] - p.paddingLeft) / cw - item.spanX / 2f).roundToInt().coerceIn(0, host.columns - item.spanX)
            val cy = ((drawn.centerY() - o[1] - p.paddingTop) / ch - item.spanY / 2f).roundToInt().coerceIn(0, host.rows - item.spanY)
            val claim = nearestEmpty(pageIndex, cx, cy) ?: Cell(pageIndex, cx, cy)
            areaRect(claim, item.spanX, item.spanY, baseRect, 0, 0)
            val fx = ((drawn.centerX() - baseRect.centerX()) / cw * 100).roundToInt()
            val fy = ((drawn.centerY() - baseRect.centerY()) / ch * 100).roundToInt()
            setTarget(claim, item.spanX, item.spanY, fx, fy)
            // Red only when the drawing would cover an icon or another widget's drawing.
            if (coversOthers(p, o, drawn)) {
                targetOk = false
                invalidate()
            }
            return
        }
        val cx = ((start.left + dx - o[0] - p.paddingLeft) / cw).roundToInt().coerceIn(0, host.columns - item.spanX)
        val cy = ((start.top + dy - o[1] - p.paddingTop) / ch).roundToInt().coerceIn(0, host.rows - item.spanY)
        setTarget(Cell(pageIndex, cx, cy), item.spanX, item.spanY)
    }

    /** Closest cells to ([cx], [cy]) that nobody else claims, within two cells; null if none. */
    private fun nearestEmpty(page: Int, cx: Int, cy: Int): Cell? {
        var best: Cell? = null
        var bestD = Int.MAX_VALUE
        for (y in (cy - 2)..(cy + 2)) for (x in (cx - 2)..(cx + 2)) {
            if (x < 0 || y < 0 || x + item.spanX > host.columns || y + item.spanY > host.rows) continue
            val d = (x - cx) * (x - cx) + (y - cy) * (y - cy)
            if (d >= bestD) continue
            val c = Cell(page, x, y)
            if (host.isEmpty(item, c, item.spanX, item.spanY)) {
                best = c
                bestD = d
            }
        }
        return best
    }

    /** True when [r] (this view's coordinates) overlaps what another item on [p] draws. */
    private fun coversOthers(p: CellLayout, o: IntArray, r: RectF): Boolean {
        val tolerance = dp(2f)
        for (i in 0 until p.childCount) {
            val c = p.getChildAt(i)
            if (c === widget || c.visibility != VISIBLE) continue
            val x = o[0] + c.left.toFloat()
            val y = o[1] + c.top.toFloat()
            when (c) {
                is IconView -> {
                    c.iconBounds(otherI)
                    other.set(x + otherI.left, y + otherI.top, x + otherI.right, y + otherI.bottom)
                }
                is Fitted -> {
                    other.set(x, y, x + c.width, y + c.height)
                    val a = c.fitAspect()
                    if (a > 0f && other.height() > 0f) {
                        if (other.width() / other.height() > a) other.inset((other.width() - other.height() * a) / 2f, 0f)
                        else other.inset(0f, (other.height() - other.width() / a) / 2f)
                    }
                }
                else -> other.set(x, y, x + c.width, y + c.height)
            }
            other.inset(tolerance, tolerance)
            if (RectF.intersects(other, r)) return true
        }
        return false
    }

    private fun edgeScroll(x: Float) {
        val dir = when {
            x < edge -> -1
            x > width - edge -> 1
            else -> 0
        }
        val now = SystemClock.uptimeMillis()
        if (dir != edgeDir) {
            edgeDir = dir
            edgeSince = now
            return
        }
        val ws = host.workspace
        if (dir == 0 || now - edgeSince < 650 || ws.isScrolling()) return
        edgeSince = now
        val page = ws.currentPage
        if (dir > 0 && page == ws.pageCount - 1) {
            if (!host.pageHasItems(page)) return
            host.requestNewPage()
        }
        val next = (page + dir).coerceIn(0, ws.pageCount - 1)
        if (next != page) ws.snapToPage(next)
    }

    private fun resize(dx: Float, dy: Float) {
        val p = page(item.cell.page) ?: return
        val cw = p.cellWidth.coerceAtLeast(1).toFloat()
        val ch = p.cellHeight.coerceAtLeast(1).toFloat()
        var x0 = item.cell.x
        var y0 = item.cell.y
        var x1 = item.cell.x + item.spanX
        var y1 = item.cell.y + item.spanY
        when (mode) {
            Mode.LEFT -> x0 = (x0 + (dx / cw).roundToInt()).coerceIn(maxOf(0, x1 - bounds.maxX), x1 - bounds.minX)
            Mode.RIGHT -> x1 = (x1 + (dx / cw).roundToInt()).coerceIn(x0 + bounds.minX, minOf(host.columns, x0 + bounds.maxX))
            Mode.TOP -> y0 = (y0 + (dy / ch).roundToInt()).coerceIn(maxOf(0, y1 - bounds.maxY), y1 - bounds.minY)
            Mode.BOTTOM -> y1 = (y1 + (dy / ch).roundToInt()).coerceIn(y0 + bounds.minY, minOf(host.rows, y0 + bounds.maxY))
            else -> Unit
        }
        // A new size has a different amount of free room around the drawing: start centred.
        setTarget(Cell(item.cell.page, x0, y0), x1 - x0, y1 - y0, 0, 0)
    }

    private fun setTarget(cell: Cell, sx: Int, sy: Int, fx: Int = item.fx, fy: Int = item.fy) {
        targetFx = fx
        targetFy = fy
        targetCell = cell
        targetX = sx
        targetY = sy
        targetOk = host.isFree(item, cell, sx, sy)
        areaRect(cell, sx, sy, target, fx, fy)
    }

    fun close() {
        if (closing) return
        closing = true
        if (isMoving) {
            drop()
            host.commit(item, item.cell, item.spanX, item.spanY, item.fx, item.fy)
        }
        appear.cancel()
        (parent as? ViewGroup)?.removeView(this)
        host.onClosed()
    }
}
