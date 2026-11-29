package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.anim.Spring
import io.github.potato573.aura.anim.SpringAnimator
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/**
 * Long-press menu: app shortcuts as rows, system actions as a compact row of buttons.
 * Lives inside the launcher window (not a PopupWindow) so it can grow out of the icon with
 * a spring and be dismissed by any touch outside it.
 */
@SuppressLint("ViewConstructor")
class PopupMenuView(context: Context, private val palette: Palette) : FrameLayout(context) {

    class Entry(val icon: Drawable?, val label: CharSequence, val tintIcon: Boolean = true, val onClick: () -> Unit)

    var onDismissed: (() -> Unit)? = null

    /** Open amount, 0..1, every frame (drives the background blur). */
    var onProgress: ((Float) -> Unit)? = null

    /**
     * The card's own tint, tied straight to the transparency setting (0% = dense, 100% = clear),
     * instead of the denser fallback the other panels use, so moving the slider is always visible here.
     */
    private fun cardFill(): Int {
        val a = (palette.opacity * 1.6f).coerceIn(0f, 0.92f)
        return Palette.withAlpha(if (palette.isDark) 0xFF1E2025.toInt() else 0xFF2A2D33.toInt(), a)
    }

    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(cardFill(), dp(24f), palette.glassStroke, dp(1))
        // No shadow: under a translucent card it would show through as a grey smudge.
        clipToOutline = true
        setPadding(0, dp(6), 0, dp(6))
    }
    private var dismissing = false
    private var choosing = false

    /** Little pointer from the card to the icon it belongs to. */
    private var arrow: View? = null

    /** The held icon: a sharp, slightly raised copy sits above the blurred screen while the original is hidden. */
    private var ghost: View? = null
    private var focus: View? = null
    private var focusAlpha = 1f

    private class ArrowView(context: Context, private val fillColor: Int, private val lineColor: Int, private val down: Boolean) : View(context) {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1f).toFloat(); color = lineColor; strokeJoin = Paint.Join.ROUND }
        private val shape = android.graphics.Path()
        private val edge = android.graphics.Path()
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val tipY = if (down) h - 1f else 1f
            val baseY = if (down) 0f else h
            val r = w * 0.08f
            shape.rewind()
            shape.moveTo(0f, baseY)
            shape.lineTo(w / 2f - r, tipY - (if (down) r else -r))
            shape.quadTo(w / 2f, tipY, w / 2f + r, tipY - (if (down) r else -r))
            shape.lineTo(w, baseY)
            shape.close()
            c.drawPath(shape, fillPaint)
            edge.rewind()
            edge.moveTo(0f, baseY)
            edge.lineTo(w / 2f - r, tipY - (if (down) r else -r))
            edge.quadTo(w / 2f, tipY, w / 2f + r, tipY - (if (down) r else -r))
            edge.lineTo(w, baseY)
            c.drawPath(edge, linePaint)
        }
    }

    /** Draws the held icon itself (on the hardware canvas, so its hardware bitmaps show), apart from the blurred screen. */
    private class GhostView(context: Context, private val source: View) : View(context) {
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) { source.draw(c) }
    }

    private fun restoreFocus() {
        focus?.alpha = focusAlpha
        focus = null
    }

    // Radial menu: its buttons, where each one sits relative to the middle, and the slide-select state.
    private val radialButtons = ArrayList<Pair<View, Entry>>()
    private val radialDirs = ArrayList<Pair<Float, Float>>()
    private var radialRing = 0f
    private var hovered = -1

    /** True while the finger that opened the menu is still down and can slide onto a button. */
    var sliding = false

    /** Haptic tick when the finger moves onto another button. */
    var onTick: (() -> Unit)? = null

    /** The wave's front: centre x, centre y and radius while it spreads; a negative radius when it is done. */
    var onReveal: ((Float, Float, Float) -> Unit)? = null

    /** Fill and edge of the glass the home widgets use, so the drops match those panels exactly. */
    var glass: Pair<Int, Int>? = null

    private fun tempo(ms: Long) = (ms / io.github.potato573.aura.anim.Motion.speed.coerceIn(0.4f, 2.5f)).toLong()

    private val anim = SpringAnimator(Spring.STIFFNESS_MEDIUM, 0.78f, 0.002f, this) { p ->
        card.alpha = p.coerceIn(0f, 1f)
        val s = 0.86f + 0.14f * p
        card.scaleX = s
        card.scaleY = s
        arrow?.let { it.alpha = p.coerceIn(0f, 1f); it.scaleX = s; it.scaleY = s }
        onProgress?.invoke(p.coerceIn(0f, 1f))
    }

    init {
        isClickable = true
        isFocusable = true
        addView(card, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** Shows the menu near [anchor] (in [root] coordinates). */
    fun show(root: ViewGroup, anchor: Rect, shortcuts: List<Entry>, actions: List<Entry>, minTop: Int = 0, circular: Boolean = false, focusView: View? = null) {
        // A row of many buttons grows with its count so every label fits; the menu never overflows the screen.
        val width = dp(248)
        shortcuts.forEach { card.addView(shortcutRow(it), LinearLayout.LayoutParams(width, dp(48))) }
        if (shortcuts.isNotEmpty() && actions.isNotEmpty()) {
            card.addView(View(context).apply { setBackgroundColor(palette.divider) },
                LinearLayout.LayoutParams(width, dp(1)).apply { setMargins(0, dp(6), 0, dp(6)) })
        }
        // Only the home menu (hold on empty screen) is a circle: the buttons sit on a ring around the middle.
        val radial = circular && shortcuts.isEmpty() && actions.size >= 3
        if (radial) {
            // Landscape screens are short: the ring shrinks to fit.
            val ring = minOf(dp(88), ((root.height - dp(96)) / 2 - dp(44)).coerceAtLeast(dp(56)))
            val d = 2 * ring + dp(88)
            // No panel: the buttons are drops of liquid that part from one blob and float on their own.
            card.background = null
            card.setPadding(0, 0, 0, 0)
            val disc = FrameLayout(context)
            radialRing = ring.toFloat()
            actions.forEachIndexed { i, e ->
                val a = -Math.PI / 2 + 2 * Math.PI * i / actions.size
                val b = radialButton(e)
                radialButtons += b to e
                radialDirs += Math.cos(a).toFloat() to Math.sin(a).toFloat()
                disc.addView(b, FrameLayout.LayoutParams(dp(72), dp(72)).apply {
                    leftMargin = (d / 2 + ring * Math.cos(a) - dp(36)).toInt()
                    topMargin = (d / 2 + ring * Math.sin(a) - dp(36)).toInt()
                })
            }
            disc.addView(LiquidView(context, radialButtons.map { it.first }, ring.toFloat(), palette, glass), 0, FrameLayout.LayoutParams(d, d))
            card.addView(disc, LinearLayout.LayoutParams(d, d))
            // Once they have parted, every drop drifts gently, each on its own rhythm.
            postDelayed({ startDrift() }, tempo(650L))
        } else if (actions.isNotEmpty()) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            actions.forEach { row.addView(actionButton(it), LinearLayout.LayoutParams(0, dp(68), 1f)) }
            card.addView(row, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        root.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        card.measure(
            MeasureSpec.makeMeasureSpec(root.width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(root.height, MeasureSpec.AT_MOST),
        )
        val cw = card.measuredWidth
        val ch = card.measuredHeight
        val margin = dp(12)
        val gap = if (radial) dp(8) else dp(14)
        // A menu of only buttons (the home menu) sits in the middle of the screen, not at the finger.
        val centered = shortcuts.isEmpty()
        val x = ((if (centered) root.width / 2 else anchor.centerX()) - cw / 2).coerceIn(margin, (root.width - cw - margin).coerceAtLeast(margin))
        val above = anchor.top - gap - ch
        val y = if (radial) ((root.height - ch) / 2).coerceAtLeast(minTop) else if (above >= minTop + margin) above else (anchor.bottom + gap).coerceAtMost(root.height - ch - margin)
        (card.layoutParams as LayoutParams).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = x
            topMargin = y
        }
        // A pointer toward the icon, when the card sits clearly above or below it.
        if (!radial && cw > 0) {
            val aw = dp(20)
            val ah = dp(10)
            val above2 = y + ch <= anchor.top
            val below2 = y >= anchor.bottom
            if (above2 || below2) {
                val a = ArrowView(context, cardFill(), palette.glassStroke, down = above2)
                val ax = (anchor.centerX() - aw / 2).coerceIn(x + dp(20), (x + cw - dp(20) - aw).coerceAtLeast(x + dp(20)))
                addView(a, LayoutParams(aw, ah).apply {
                    gravity = Gravity.TOP or Gravity.START
                    leftMargin = ax
                    topMargin = if (above2) y + ch - dp(1) else y - ah + dp(1)
                })
                a.pivotX = aw / 2f
                a.pivotY = if (above2) ah.toFloat() else 0f
                a.alpha = 0f
                arrow = a
            }
        }
        // The held icon stays sharp and a little larger while everything else blurs behind it.
        if (focusView != null && focusView.width > 0 && focusView.height > 0) {
            val loc = IntArray(2)
            val rl = IntArray(2)
            focusView.getLocationInWindow(loc)
            root.getLocationInWindow(rl)
            val g = GhostView(context, focusView)
            addView(g, 0, LayoutParams(focusView.width, focusView.height).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = loc[0] - rl[0]
                topMargin = loc[1] - rl[1]
            })
            focusAlpha = focusView.alpha
            focusView.alpha = 0f
            focus = focusView
            ghost = g
            g.animate().scaleX(1.14f).scaleY(1.14f).setStartDelay(0).setDuration(tempo(260))
                .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
        }
        card.pivotX = if (radial) cw / 2f else (anchor.centerX() - x).toFloat().coerceIn(0f, cw.toFloat())
        card.pivotY = if (radial) ch / 2f else if (y < anchor.top) ch.toFloat() else 0f
        anim.snapTo(0f)
        anim.animateTo(1f)
        // A wave spreads from the middle of the circle, as the circle opens.
        if (radial) {
            val ox = x + cw / 2f
            val oy = y + ch / 2f
            val wave = WaveView(context, ox, oy, kotlin.math.hypot(maxOf(ox, root.width - ox), maxOf(oy, root.height - oy)))
            wave.onFront = { r -> onReveal?.invoke(ox, oy, r) }
            addView(wave, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            wave.start { removeView(wave); onReveal?.invoke(ox, oy, -1f) }
            nudgeBehind(root, ox, oy, wave.reach)
        }
        // The buttons pop out from the middle one after another.
        radialButtons.forEachIndexed { i, (b, _) ->
            val (dx, dy) = radialDirs[i]
            b.translationX = -radialRing * dx
            b.translationY = -radialRing * dy
            b.scaleX = 0.3f
            b.scaleY = 0.3f
            b.alpha = 0f
            b.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(tempo(50L + i * 40L)).setDuration(tempo(340))
                .setInterpolator(android.view.animation.OvershootInterpolator(1.5f)).start()
        }
        ready = radialButtons.isEmpty()
        if (!ready) postDelayed({
            ready = true
            // A finger that is still down (hold and slide, or resting) lights the button under it right away.
            if (sliding && (lastHoverX != 0f || lastHoverY != 0f)) hover(lastHoverX, lastHoverY)
        }, tempo(140L))
    }

    private var drift: android.animation.ValueAnimator? = null

    private fun startDrift() {
        if (dismissing || choosing || radialButtons.isEmpty() || drift != null) return
        val amp = dp(2.6f)
        drift = android.animation.ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = (6500 / io.github.potato573.aura.anim.Motion.speed.coerceIn(0.4f, 2.5f)).toLong()
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            val t0 = System.currentTimeMillis()
            addUpdateListener {
                if (dismissing || choosing) { cancel(); return@addUpdateListener }
                val ph = it.animatedValue as Float
                val ramp = ((System.currentTimeMillis() - t0) / 700f).coerceIn(0f, 1f)
                radialButtons.forEachIndexed { i, (b, _) ->
                    b.translationX = (Math.cos(ph + i * 1.05) * amp * ramp).toFloat()
                    b.translationY = (Math.sin(ph + i * 0.8 + 1.3) * amp * ramp).toFloat()
                }
            }
            start()
        }
    }

    /**
     * Draws the liquid behind the buttons: one blob in the middle that stretches necks to the
     * drops as they part and pinches off, and each drop as a soft glass bead.
     */
    private class LiquidView(
        context: Context,
        private val drops: List<View>,
        private val ring: Float,
        palette: Palette,
        glass: Pair<Int, Int>?,
    ) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1f).toFloat(); color = palette.glassStroke }
        private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = android.graphics.Path()
        private val tmp = android.graphics.Path()
        private val blob = context.dp(32f).toFloat()
        private val pts = FloatArray(24)
        private var sheenK = 1f

        /** A soft, slowly wobbling closed shape instead of a perfect circle. */
        private fun wobble(out: android.graphics.Path, cx: Float, cy: Float, r: Float, seed: Float, t: Float) {
            val n = 12
            for (i in 0 until n) {
                val a = (2 * Math.PI * i / n).toFloat()
                val rad = r * (1f + 0.09f * Math.sin(2.0 * a + t * 1.7 + seed) .toFloat() + 0.06f * Math.sin(3.0 * a - t * 1.3 + seed * 1.7).toFloat())
                pts[2 * i] = cx + rad * Math.cos(a.toDouble()).toFloat()
                pts[2 * i + 1] = cy + rad * Math.sin(a.toDouble()).toFloat()
            }
            out.rewind()
            out.moveTo((pts[0] + pts[2 * (n - 1)]) / 2f, (pts[1] + pts[2 * (n - 1) + 1]) / 2f)
            for (i in 0 until n) {
                val j = (i + 1) % n
                out.quadTo(pts[2 * i], pts[2 * i + 1], (pts[2 * i] + pts[2 * j]) / 2f, (pts[2 * i + 1] + pts[2 * j + 1]) / 2f)
            }
            out.close()
        }
        private var loop: android.animation.ValueAnimator? = null

        init {
            // Clear white glass, like the other panels, whatever the theme.
            // The same glass as the home panels: it follows the theme and the transparency setting.
            fill.color = glass?.first ?: Palette.withAlpha(0xFFFFFFFF.toInt(), 0.17f)
            edge.color = glass?.second ?: 0x29FFFFFF
            sheenK = 0f
            isClickable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            loop = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1000
                repeatCount = android.animation.ValueAnimator.INFINITE
                addUpdateListener { invalidate() }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            loop?.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            val mx = width / 2f
            val my = height / 2f
            val breakAt = ring * 0.85f
            var sSum = 0f
            for (b in drops) sSum += (kotlin.math.hypot(b.left + b.width / 2f + b.translationX - mx, b.top + b.height / 2f + b.translationY - my) / breakAt).coerceIn(0f, 1f)
            val r0 = blob * (1f - sSum / drops.size).coerceIn(0f, 1f)
            val t = (System.currentTimeMillis() % 200000L) / 1000f * 1.6f
            path.rewind()
            if (r0 > 1f) wobble(path, mx, my, r0, 0.4f, t)
            drops.forEachIndexed { idx, b ->
                                val px = b.left + b.width / 2f + b.translationX
                val py = b.top + b.height / 2f + b.translationY
                val rp = b.width / 2f * b.scaleX
                wobble(tmp, px, py, rp, idx * 1.9f, t)
                path.op(tmp, android.graphics.Path.Op.UNION)
                val dx = px - mx
                val dy = py - my
                val d = kotlin.math.hypot(dx, dy)
                if (r0 > 2f && d in 1f..breakAt) {
                    val ux = dx / d
                    val uy = dy / d
                    val nx = -uy
                    val ny = ux
                    val sd = d / breakAt
                    val pinch = minOf(r0, rp) * 0.9f * (1f - sd) * (1f - sd)
                    val wc = r0 * 0.9f
                    val wp = rp * 0.8f
                    val qx = (mx + px) / 2f
                    val qy = (my + py) / 2f
                    tmp.rewind()
                    tmp.moveTo(mx + nx * wc, my + ny * wc)
                    tmp.quadTo(qx + nx * pinch, qy + ny * pinch, px + nx * wp, py + ny * wp)
                    tmp.lineTo(px - nx * wp, py - ny * wp)
                    tmp.quadTo(qx - nx * pinch, qy - ny * pinch, mx - nx * wc, my - ny * wc)
                    tmp.close()
                    path.op(tmp, android.graphics.Path.Op.UNION)
                }
            }
            c.drawPath(path, fill)
            c.drawPath(path, edge)
            // A soft light on the upper half of each bead gives it body.
            drops.forEachIndexed { idx, b ->
                                val px = b.left + b.width / 2f + b.translationX
                val py = b.top + b.height / 2f + b.translationY
                val rp = b.width / 2f * b.scaleX
                sheen.shader = android.graphics.LinearGradient(0f, py - rp, 0f, py + rp, intArrayOf(((0x30 * sheenK).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF, 0x00FFFFFF, ((0x0A * sheenK).toInt().coerceIn(0, 255) shl 24)), floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
                wobble(tmp, px, py, rp, idx * 1.9f, t)
                c.drawPath(tmp, sheen)
            }
        }
    }

    /**
     * As the ring passes an icon or widget it gives way a little, away from the middle, then
     * settles back. Timing follows the ring: a thing at distance d is reached when e(t) = d / reach.
     */
    private fun nudgeBehind(root: ViewGroup, ox: Float, oy: Float, reach: Float) {
        val targets = ArrayList<View>()
        fun walk(v: View) {
            if (v === this || v.visibility != VISIBLE) return
            if (v is ViewGroup) {
                val own = v is CellLayout || v is DockView
                for (i in 0 until v.childCount) {
                    val c = v.getChildAt(i)
                    if (own) { if (c.visibility == VISIBLE) targets += c } else walk(c)
                }
            }
        }
        walk(root)
        val speed = io.github.potato573.aura.anim.Motion.speed.coerceIn(0.4f, 2.5f)
        val total = 700f / speed
        val loc = IntArray(2)
        val push = dp(6f)
        for (v in targets) {
            v.getLocationOnScreen(loc)
            val cx = loc[0] + v.width / 2f
            val cy = loc[1] + v.height / 2f
            val rootLoc = IntArray(2).also { root.getLocationOnScreen(it) }
            if (cx < rootLoc[0] || cx > rootLoc[0] + root.width || cy < rootLoc[1] || cy > rootLoc[1] + root.height) continue
            val dx = cx - ox
            val dy = cy - oy
            val d = kotlin.math.hypot(dx, dy)
            if (d >= reach) continue
            val t = 1f - kotlin.math.sqrt(1f - (d / reach).coerceIn(0f, 1f))
            val k = push * (1f - 0.5f * d / reach) / d.coerceAtLeast(1f)
            val tx = v.translationX
            val ty = v.translationY
            v.animate().cancel()
            v.animate().translationX(tx + dx * k).translationY(ty + dy * k)
                .setStartDelay((t * total).toLong()).setDuration((110 / speed).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .withEndAction {
                    v.animate().translationX(tx).translationY(ty).setStartDelay(0).setDuration((320 / speed).toLong())
                        .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
                }.start()
        }
    }

    /** Index of the radial button under screen position ([rawX], [rawY]), or -1. */
    private fun buttonAt(rawX: Float, rawY: Float, always: Boolean = false): Int {
        if (!ready && !always) return -1
        val loc = IntArray(2)
        var hit = -1
        var best = Float.MAX_VALUE
        radialButtons.forEachIndexed { i, (b, _) ->
            b.getLocationOnScreen(loc)
            // Where the button will rest, so a touch counts even while it is still popping out.
            val cx = loc[0] + b.width * b.scaleX / 2f - b.translationX
            val cy = loc[1] + b.height * 1f * b.scaleY / 2f - b.translationY
            val d = kotlin.math.hypot(rawX - cx, rawY - cy)
            if (d < dp(50f) && d < best) { best = d; hit = i }
        }
        return hit
    }

    /** Buttons react only once they have finished popping out. */
    private var ready = false
    private var swallowing = false

    private var lastHoverX = 0f
    private var lastHoverY = 0f
    private var slideX = 0f
    private var slideY = 0f
    private var slideTravelled = false

    /** Finger at screen position ([rawX], [rawY]) while sliding: lights the button under it. */
    fun hover(rawX: Float, rawY: Float) {
        if (radialButtons.isEmpty() || choosing || dismissing) return
        lastHoverX = rawX
        lastHoverY = rawY
        if (!slideTravelled) {
            if (slideX == 0f && slideY == 0f) { slideX = rawX; slideY = rawY }
            else if (kotlin.math.hypot(rawX - slideX, rawY - slideY) > dp(14f)) slideTravelled = true
        }
        val hit = buttonAt(rawX, rawY)
        if (hit == hovered) return
        if (hovered >= 0) light(radialButtons[hovered].first, false)
        hovered = hit
        if (hit >= 0) {
            light(radialButtons[hit].first, true)
            onTick?.invoke()
        }
    }

    private fun light(b: View, on: Boolean) {
        b.isPressed = on
        b.animate().cancel()
        b.animate().scaleX(if (on) 1.3f else 1f).scaleY(if (on) 1.3f else 1f).setStartDelay(0)
            .setDuration(tempo(if (on) 160 else 120))
            .setInterpolator(if (on) android.view.animation.OvershootInterpolator(2f) else android.view.animation.DecelerateInterpolator()).start()
    }

    /**
     * The finger lifted. On a lit button: that action runs. Slid away from the buttons and let
     * go outside them: cancelled, the menu folds away. Lifted without having moved at all (the
     * press that opened the menu): the menu simply stays.
     */
    fun finishSlide(rawX: Float = lastHoverX, rawY: Float = lastHoverY) {
        // If nothing is lit but the finger lifted on a button, that button counts.
        val i = if (hovered >= 0) hovered else if (ready && (rawX != 0f || rawY != 0f)) buttonAt(rawX, rawY) else -1
        val travelled = slideTravelled
        resetSlide()
        if (i >= 0 && i < radialButtons.size) {
            val (b, e) = radialButtons[i]
            b.isPressed = false
            choose(e, b)
        } else if (travelled) {
            dismiss()
        }
    }

    fun cancelSlide() {
        if (hovered >= 0 && hovered < radialButtons.size) light(radialButtons[hovered].first, false)
        resetSlide()
    }

    private fun resetSlide() {
        sliding = false
        ownGesture = false
        hovered = -1
        slideX = 0f
        slideY = 0f
        slideTravelled = false
        lastHoverX = 0f
        lastHoverY = 0f
    }

    /** True while a touch that began on a button (after the menu opened) is being handled by the menu itself. */
    var ownGesture = false
        private set

    /** A new touch that lands on a circular-menu button is a slide-select gesture of its own. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (radialButtons.isEmpty() || dismissing || choosing) return super.dispatchTouchEvent(ev)
        if (!ready) {
            // While the buttons are still moving, a touch on one does nothing; outside them it cancels as usual.
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) swallowing = buttonAt(ev.rawX, ev.rawY, always = true) >= 0
            if (swallowing) {
                if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swallowing = false
                return true
            }
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (buttonAt(ev.rawX, ev.rawY) < 0) return super.dispatchTouchEvent(ev)
                resetSlide()
                ownGesture = true
                sliding = true
                slideTravelled = true
                hover(ev.rawX, ev.rawY)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (ownGesture) { hover(ev.rawX, ev.rawY); return true }
            MotionEvent.ACTION_UP -> if (ownGesture) { finishSlide(ev.rawX, ev.rawY); return true }
            MotionEvent.ACTION_CANCEL -> if (ownGesture) { cancelSlide(); return true }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** Soft rings that spread out from the press point and fade, like ripples on water. */
    private class WaveView(context: Context, private val cx: Float, private val cy: Float, val reach: Float) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var t = 0f
        private val band = context.dp(64).toFloat()
        var onFront: ((Float) -> Unit)? = null

        init {
            isClickable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun start(onEnd: () -> Unit) {
            val speed = io.github.potato573.aura.anim.Motion.speed.coerceIn(0.4f, 2.5f)
            android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = (700 / speed).toLong()
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener {
                    t = it.animatedValue as Float
                    val e = 1f - (1f - t) * (1f - t)
                    onFront?.invoke(e * reach)
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) { onEnd() }
                })
            }.start()
        }

        override fun onDraw(c: Canvas) {
            // One single ring: spreads out with an ease-out and fades away.
            if (t <= 0f || t >= 1f) return
            val e = 1f - (1f - t) * (1f - t)
            val r = (e * reach).coerceAtLeast(band * 0.3f)
            val a = ((1f - t) * 0.3f * 255).toInt()
            val w = minOf(band, r)
            paint.shader = android.graphics.RadialGradient(
                cx, cy, r,
                intArrayOf(0x00FFFFFF, 0x00FFFFFF, (a shl 24) or 0xFFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, ((r - w) / r).coerceIn(0f, 0.97f), ((r - w * 0.25f) / r).coerceIn(0.01f, 0.99f), 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
            c.drawCircle(cx, cy, r, paint)
        }
    }

    /** The panel a little darker, so white writing reads on any wallpaper. */
    private fun shade(c: Int): Int {
        val f = 0.68f
        return (c and 0xFF000000.toInt()) or
            (((c shr 16 and 0xFF) * f).toInt() shl 16) or (((c shr 8 and 0xFF) * f).toInt() shl 8) or ((c and 0xFF) * f).toInt()
    }

    private fun shortcutRow(e: Entry) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), 0, dp(16), 0)
        background = pressable()
        isClickable = true
        addView(ImageView(context).apply {
            setImageDrawable(e.icon)
            if (e.tintIcon) setColorFilter(0xFFFFFFFF.toInt())
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(TextView(context).apply {
            text = e.label
            setTextColor(0xFFFFFFFF.toInt())
            setShadowLayer(dp(2f), 0f, dp(0.5f), 0x66000000)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Fonts.sans(450)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        setOnClickListener { choose(e) }
    }

    private fun radialButton(e: Entry) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(palette.pressed), null,
            roundRect(0xFF000000.toInt(), dp(36f)),
        )
        isClickable = true
        contentDescription = e.label
        addView(ImageView(context).apply {
            setImageDrawable(e.icon)
            setColorFilter(0xFFFFFFFF.toInt())
        }, LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(TextView(context).apply {
            text = e.label
            setTextColor(0xFFFFFFFF.toInt())
            setShadowLayer(dp(2f), 0f, dp(0.5f), 0x66000000)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Fonts.sans(500)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(4), 0)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(3)
        })
        setOnClickListener { choose(e, this) }
    }

    private fun actionButton(e: Entry) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = pressable()
        isClickable = true
        contentDescription = e.label
        addView(ImageView(context).apply {
            setImageDrawable(e.icon)
            setColorFilter(0xFFFFFFFF.toInt())
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        addView(TextView(context).apply {
            text = e.label
            setTextColor(0xFFFFFFFF.toInt())
            setShadowLayer(dp(2f), 0f, dp(0.5f), 0x66000000)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Fonts.sans(500)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(2), 0, dp(2), 0)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        setOnClickListener { choose(e) }
    }

    private fun pressable() = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(palette.pressed), null,
        roundRect(0xFF000000.toInt(), dp(16f)),
    )

    private fun choose(e: Entry, button: View? = null) {
        if (dismissing || choosing) return
        if (button != null && radialButtons.isNotEmpty()) {
            // The chosen button swells while the others sink back, then the action runs.
            choosing = true
            radialButtons.forEach { (b, _) ->
                if (b !== button) b.animate().alpha(0.25f).scaleX(0.85f).scaleY(0.85f).setStartDelay(0).setDuration(tempo(130)).start()
            }
            button.animate().cancel()
            button.animate().scaleX(1.35f).scaleY(1.35f).setStartDelay(0).setDuration(tempo(150))
                .setInterpolator(android.view.animation.OvershootInterpolator(2.4f)).start()
            // Not tied to the animator's end callback, which can be skipped: the action always runs.
            post {
                choosing = false
                dismiss()
                e.onClick()
            }
            return
        }
        dismiss()
        e.onClick()
    }

    fun dismiss() {
        if (dismissing) return
        dismissing = true
        // A radial menu folds back into its middle.
        radialButtons.forEachIndexed { i, (b, _) ->
            if (choosing) return@forEachIndexed
            val (dx, dy) = radialDirs[i]
            b.animate().cancel()
            // The drops rush back into the middle and fuse into one blob; only the icons fade on the way.
            b.animate().translationX(-radialRing * dx).translationY(-radialRing * dy).scaleX(0.6f).scaleY(0.6f).alpha(0f)
                .setStartDelay(0).setDuration(tempo(150)).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
        ghost?.animate()?.scaleX(1f)?.scaleY(1f)?.setStartDelay(0)?.setDuration(tempo(150))?.setInterpolator(android.view.animation.DecelerateInterpolator())?.start()
        anim.spring.dampingRatio = 1f
        anim.spring.stiffness = Spring.STIFFNESS_HIGH
        val fold = {
            anim.animateTo(0f) {
                restoreFocus()
                (parent as? ViewGroup)?.removeView(this)
                onDismissed?.invoke()
            }
        }
        // The blob stays a moment so the merge is seen, then the whole menu fades.
        if (radialButtons.isNotEmpty()) postDelayed({ fold() }, tempo(110L)) else fold()
    }

    val isDismissing: Boolean get() = dismissing

    /** Removes the menu without animation (a drag is starting from the same icon). */
    fun dismissNow() {
        if (dismissing && parent == null) return
        dismissing = true
        anim.cancel()
        restoreFocus()
        (parent as? ViewGroup)?.removeView(this)
        onDismissed?.invoke()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) dismiss()
        return true
    }
}
