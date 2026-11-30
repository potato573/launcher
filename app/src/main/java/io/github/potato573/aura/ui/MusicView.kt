package io.github.potato573.aura.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import io.github.potato573.aura.R
import io.github.potato573.aura.model.MusicStyle
import io.github.potato573.aura.music.MediaState
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The music player card. Live mode follows [MediaState]: it grows in when a player starts,
 * dips out and in when the song changes, and shrinks away when the session ends. Demo mode
 * shows fixed sample data (settings preview). Every look is drawn here so they share colours,
 * controls and tap handling.
 */
@SuppressLint("ViewConstructor")
class MusicView(context: Context, private val live: Boolean, private val embedded: Boolean = false) : View(context), Fitted {
    override fun fitAspect(): Float =
        (if (style.widthDp > 0) style.widthDp else 340).toFloat() / style.heightDp

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && !fittedHit(this, fitAspect(), e.x, e.y)) return false
        return super.dispatchTouchEvent(e)
    }

    var style = MusicStyle.PILL
        set(v) { if (field != v) { field = v; requestLayout(); invalidate(); syncSpin() } }

    /** Master switch from settings; the card is also hidden while there is no session. */
    var wanted = true
        set(v) { if (field != v) { field = v; update() } }
    /** True while a song is on show in the bar (not the grid card). */
    val present: Boolean get() = live && !embedded && wanted && MediaState.track != null
    var onPresence: (() -> Unit)? = null
        set(v) { field = v; update() }

    /** What is drawn. Kept after the session ends so the card can shrink away with its content. */
    private var track: MediaState.Track? = if (live) null else DEMO

    private var fg = 0xFFFFFFFF.toInt()
    private var sub = 0xE6FFFFFF.toInt()
    private var bg = 0x2BFFFFFF
    private var stroke = 0x29FFFFFF
    private var darkText = false
    private var ink = fg
    private var inkOn = DesignTokens.ON_WALLPAPER_DARK

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(650) }
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.sans(450) }
    private val tmp = RectF()
    private val rc = RectF()
    private val path = Path()
    private val shape = Path()
    private val clip = Path()

    private val prevR = RectF()
    private val playR = RectF()
    private val nextR = RectF()

    private val appIcons = HashMap<String, Bitmap?>()

    // ---- State and transitions --------------------------------------------------------

    private var reveal = if (live && !embedded) 0f else 1f
    private var revealAnim: ValueAnimator? = null
    private var swapAnim: ValueAnimator? = null
    private var swapAlpha = 1f
    private var swapShift = 0f

    private val listener: () -> Unit = { update() }

    private fun key(t: MediaState.Track) = t.pkg + "|" + t.title + "|" + t.artist

    /** Reads the current session and moves the card to match: appear, swap song, or leave. */
    private fun update() {
        if (!live) return
        if (embedded) {
            // On the grid the card is always there; without a session it shows a dimmed sample.
            track = MediaState.track
            alpha = if (track == null) 0.5f else 1f
            invalidate(); syncSpin(); scheduleTick()
            return
        }
        val now = MediaState.track
        if (wanted && now != null) {
            val shownNow = track
            when {
                shownNow == null || reveal < 0.01f && revealAnim == null -> {
                    track = now
                    animateReveal(1f)
                }
                swapAnim != null -> Unit // the running swap picks up the newest song itself
                key(shownNow) != key(now) && reveal > 0.5f -> swapTo()
                else -> { track = now; if (revealTarget != 1f) animateReveal(1f) }
            }
        } else if (revealTarget != 0f) {
            animateReveal(0f)
        }
        invalidate()
        syncSpin()
        scheduleTick()
        onPresence?.invoke()
    }

    private var revealTarget = if (live && !embedded) 0f else 1f

    private fun animateReveal(to: Float) {
        revealTarget = to
        revealAnim?.cancel()
        val a = ValueAnimator.ofFloat(reveal, to).apply {
            duration = if (to > reveal) 340L else 260L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { reveal = it.animatedValue as Float; applyReveal() }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (revealAnim === animation) revealAnim = null
                    if (!cancelled && to == 0f) { track = null; syncSpin() }
                }
            })
        }
        revealAnim = a
        a.start()
    }

    private fun applyReveal() {
        val want = if (!live || reveal > 0.002f) VISIBLE else GONE
        if (visibility != want) visibility = want
        alpha = reveal * swapAlpha
        requestLayout()
    }

    /** Old song slides out and fades, the new one slides in from the other side. */
    private fun swapTo() {
        val d = dp(14f)
        var swapped = false
        swapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 380L
            addUpdateListener {
                val p = it.animatedValue as Float
                if (p < 0.4f) {
                    val k = p / 0.4f
                    swapAlpha = 1f - k; swapShift = -d * k
                } else {
                    if (!swapped) { swapped = true; track = MediaState.track ?: track; syncSpin() }
                    val k = (p - 0.4f) / 0.6f
                    swapAlpha = k; swapShift = d * (1f - k)
                }
                translationX = swapShift
                alpha = reveal * swapAlpha
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    swapAnim = null; swapAlpha = 1f; swapShift = 0f
                    translationX = 0f; alpha = reveal
                    update()
                }
            })
        }
        swapAnim?.start()
    }

    // ---- Disc spin and progress ticking -----------------------------------------------

    private var spin = 0f
    private var spinning = false
    private val spinTick = object : Runnable {
        override fun run() {
            if (!spinning) return
            spin = (spin + 1.1f) % 360f
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun syncSpin() {
        val want = style == MusicStyle.DISC && track?.playing == true && isAttachedToWindow && reveal > 0f
        if (want && !spinning) { spinning = true; postOnAnimation(spinTick) }
        else if (!want && spinning) { spinning = false; removeCallbacks(spinTick) }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (visibility == VISIBLE && style.hasProgress && track?.playing == true) MediaState.refreshPosition()
        }
    }

    private fun scheduleTick() {
        removeCallbacks(tick)
        if (live && style.hasProgress && track?.playing == true && isAttachedToWindow) postDelayed(tick, 1000)
    }

    fun setColors(darkWallpaperText: Boolean, palette: Palette) {
        darkText = darkWallpaperText
        fg = if (darkWallpaperText) DesignTokens.ON_WALLPAPER_DARK else DesignTokens.ON_WALLPAPER_LIGHT
        sub = if (darkWallpaperText) 0xB315161A.toInt() else 0xCCFFFFFF.toInt()
        val c = DockView.glassColors(darkWallpaperText, palette.opacity)
        bg = c.first
        stroke = c.second
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (live) {
            MediaState.addListener(listener)
            update()
        }
        syncSpin()
    }

    override fun onDetachedFromWindow() {
        if (live) MediaState.removeListener(listener)
        removeCallbacks(tick)
        spinning = false
        removeCallbacks(spinTick)
        revealAnim?.cancel()
        swapAnim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val full = MeasureSpec.getSize(widthMeasureSpec)
        if (embedded) {
            setMeasuredDimension(full, MeasureSpec.getSize(heightMeasureSpec))
            return
        }
        val w = if (style.widthDp > 0) min(full, dp(style.widthDp)) else full
        setMeasuredDimension(w, (dp(style.heightDp) * reveal).toInt())
    }

    // ---- Touch ------------------------------------------------------------------------

    private var downX = 0f
    private var downY = 0f
    private var longFired = false
    private var sc = 1f
    private var ox = 0f
    private var oy = 0f

    private val longPress = Runnable { longFired = true; performLongClick() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!live) return false
        val slop = dp(10)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; longFired = false
                if (isLongClickable) postDelayed(longPress, 480)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(e.x - downX) > slop || kotlin.math.abs(e.y - downY) > slop) removeCallbacks(longPress)
                return true
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (longFired) return true
                if (kotlin.math.abs(e.x - downX) > slop || kotlin.math.abs(e.y - downY) > slop) return true
                val x = (e.x - ox) / sc
                val y = (e.y - oy) / sc
                val pad = dp(6f)
                fun hit(r: RectF) = !r.isEmpty && x in r.left - pad..r.right + pad && y in r.top - pad..r.bottom + pad
                when {
                    hit(playR) -> MediaState.playPause()
                    hit(prevR) -> MediaState.previous()
                    hit(nextR) -> MediaState.next()
                    else -> MediaState.open(context)
                }
                performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    // ---- Shapes -----------------------------------------------------------------------

    private var sheen: LinearGradient? = null
    private var sheenH = -1f

    /** Frosted fill for [p]: the glass colour, a faint light from the top, a brighter edge. */
    private fun glassShape(c: Canvas, p: Path, b: RectF, soft: Boolean = false) {
        fill.color = if (soft) Palette.withAlpha(bg, 0.55f) else bg
        c.drawPath(p, fill)
        if (sheenH != b.height() || sheen == null) {
            sheenH = b.height()
            sheen = LinearGradient(0f, 0f, 0f, max(1f, sheenH), 0x30FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        c.save()
        c.clipPath(p)
        c.translate(0f, b.top)
        fill.shader = sheen
        c.drawRect(b.left, 0f, b.right, b.height(), fill)
        fill.shader = null
        c.restore()
        line.strokeWidth = dp(1f); line.color = stroke
        c.drawPath(p, line)
    }

    private fun glassRound(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, soft: Boolean = false) {
        rc.set(l + dp(0.5f), t + dp(0.5f), r - dp(0.5f), b - dp(0.5f))
        shape.reset(); shape.addRoundRect(rc, rad, rad, Path.Direction.CW)
        glassShape(c, shape, rc, soft)
    }

    private fun divider(c: Canvas, x: Float, cy: Float, len: Float) {
        fill.color = Palette.withAlpha(ink, 0.28f)
        c.drawRect(x, cy - len / 2, x + dp(1f), cy + len / 2, fill)
    }

    private fun shadow(on: Boolean) {
        val s = on && !darkText
        for (p in arrayOf(title, body)) if (s) p.setShadowLayer(dp(3f), 0f, dp(1f), 0x66000000) else p.clearShadowLayer()
    }

    // ---- Drawing ----------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val t = track ?: (if (embedded) DEMO else return)
        // On the grid the card is drawn at its natural size and scaled to fill its cells.
        val w = if (embedded) (if (style.widthDp > 0) dp(style.widthDp) else dp(340)).toFloat() else width.toFloat()
        val h = dp(style.heightDp).toFloat()
        prevR.setEmpty(); playR.setEmpty(); nextR.setEmpty()
        ink = fg; inkOn = if (darkText) 0xFFFFFFFF.toInt() else DesignTokens.ON_WALLPAPER_DARK
        shadow(style == MusicStyle.BUBBLE || style == MusicStyle.WAVE || style == MusicStyle.HEX)
        canvas.save()
        if (embedded) {
            sc = min(width / w, height / h).coerceIn(0.2f, 3f)
            ox = (width - w * sc) / 2f; oy = (height - h * sc) / 2f
            canvas.translate(ox, oy); canvas.scale(sc, sc)
            canvas.clipRect(0f, 0f, w, h)
        } else {
            sc = 1f; ox = 0f; oy = 0f
            canvas.clipRect(0f, 0f, w, height.toFloat().coerceAtLeast(h * reveal))
        }
        when (style) {
            MusicStyle.PILL -> drawPill(canvas, t, w, h)
            MusicStyle.SLIM -> drawSlim(canvas, t, w, h)
            MusicStyle.CARD -> drawCard(canvas, t, w, h)
            MusicStyle.BUBBLE -> drawBubble(canvas, t, w, h)
            MusicStyle.WAVE -> drawWave(canvas, t, w, h)
            MusicStyle.SQUARE -> drawSquare(canvas, t, w, h)
            MusicStyle.CIRCLE -> drawCircle(canvas, t, w, h)
            MusicStyle.DISC -> drawDisc(canvas, t, w, h)
            MusicStyle.POSTER -> drawPoster(canvas, t, w, h)
            MusicStyle.LEAF -> drawLeaf(canvas, t, w, h)
            MusicStyle.HEX -> drawHex(canvas, t, w, h)
            MusicStyle.STACK -> drawStack(canvas, t, w, h)
            MusicStyle.BAR -> drawBar(canvas, t, w, h)
            MusicStyle.NOTCH -> drawNotch(canvas, t, w, h)
            MusicStyle.BADGE -> drawBadge(canvas, t, w, h)
        }
        canvas.restore()
    }

    private fun drawPill(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, w, h, h / 2f)
        val pad = dp(8f)
        val art = h - 2 * pad
        artRound(c, t, pad, pad, art, dp(17f))
        val dx = pad + art + dp(10f)
        divider(c, dx, h / 2f, h * 0.5f)
        val controlsW = controls(c, t.playing, w - dp(14f), h / 2f, dp(44f), dp(32f), dp(2f), disc = true)
        val tx = dx + dp(11f)
        val tw = w - controlsW - tx - dp(14f)
        labelRow(c, t, tx, h / 2f - dp(15f), tw)
        lines(c, t, tx, h / 2f + dp(5f), tw, 16f, 12.5f, dp(17f))
    }

    private fun drawSlim(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, w, h, h / 2f, soft = true)
        val d = dp(38f)
        val ix = dp(12f)
        val cy = h / 2f - dp(4f)
        fill.color = Palette.withAlpha(fg, 0.16f)
        c.drawCircle(ix + d / 2, cy, d / 2 + dp(2f), fill)
        artRound(c, t, ix, cy - d / 2, d, d / 2)
        val dx = ix + d + dp(12f)
        divider(c, dx, cy, dp(30f))
        val controlsW = controls(c, t.playing, w - dp(12f), cy, dp(38f), dp(32f), 0f, disc = false)
        val tx = dx + dp(12f)
        val tw = w - controlsW - tx - dp(16f)
        lines(c, t, tx, cy - dp(1f), tw, 14.5f, 12f, dp(16f))
        progress(c, t, tx, h - dp(9f), w - dp(22f), dp(2.5f))
    }

    private fun drawCard(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, w, h, dp(32f))
        val pad = dp(14f)
        val art = h - 2 * pad
        artRound(c, t, pad, pad, art, dp(Radius.CARD_F))
        val tx = pad + art + dp(16f)
        val cy = h / 2f
        val tw = w - tx - dp(64f)
        labelRow(c, t, tx, cy - dp(26f), tw)
        lines(c, t, tx, cy + dp(6f), tw, 22f, 14f, dp(22f))
        single(c, t.playing, w - dp(34f), cy, dp(44f))
    }

    private fun drawBubble(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, h, h, h / 2f)
        val d = h - dp(10f)
        artRound(c, t, (h - d) / 2f, (h - d) / 2f, d, d / 2f)
        val dx = h + dp(8f)
        divider(c, dx, h / 2f, h * 0.55f)
        val controlsW = controls(c, t.playing, w - dp(4f), h / 2f, dp(38f), dp(32f), 0f, disc = false)
        val tx = dx + dp(12f)
        lines(c, t, tx, h / 2f - dp(1f), w - controlsW - tx - dp(10f), 15.5f, 12.5f, dp(17f))
    }

    private fun drawWave(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        val art = h - dp(12f)
        val x0 = dp(4f)
        artRound(c, t, x0, (h - art) / 2f, art, dp(16f))
        val pillH = dp(42f)
        val pillW = dp(112f)
        glassRound(c, w - pillW - dp(2f), (h - pillH) / 2f, w - dp(2f), (h + pillH) / 2f, pillH / 2f)
        controls(c, t.playing, w - dp(10f), h / 2f, dp(32f), dp(28f), dp(2f), disc = false)
        val tx = x0 + art + dp(12f)
        lines(c, t, tx, h / 2f - dp(1f), w - pillW - tx - dp(12f), 15.5f, 12.5f, dp(17f))
    }

    /** Cover on top, title under it, controls at the bottom; a square tile. */
    private fun drawSquare(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, w, h, dp(30f))
        val pad = dp(12f)
        rc.set(pad, pad, w - pad, pad + dp(98f))
        clip.reset(); clip.addRoundRect(rc, dp(20f), dp(20f), Path.Direction.CW)
        cover(c, t, RectF(rc), clip)
        centred(c, t.title, title, w / 2f, pad + dp(98f) + dp(26f), w - 2 * pad, 15.5f, fg)
        centred(c, t.artist, body, w / 2f, pad + dp(98f) + dp(44f), w - 2 * pad, 12.5f, sub)
        controls(c, t.playing, (w + dp(108f)) / 2f, h - dp(24f), dp(40f), dp(30f), dp(4f), disc = false)
    }

    /** Round cover with a progress ring around it and the controls on top. */
    private fun drawCircle(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        val cx = w / 2f; val cy = h / 2f; val r = w / 2f
        tmp.set(0f, 0f, w, h)
        shape.reset(); shape.addOval(tmp, Path.Direction.CW)
        glassShape(c, shape, tmp)
        val inset = dp(9f)
        rc.set(inset, inset, w - inset, h - inset)
        clip.reset(); clip.addOval(rc, Path.Direction.CW)
        cover(c, t, RectF(rc), clip)
        fill.color = 0x73000000
        c.drawCircle(cx, cy, r - inset, fill)
        line.strokeWidth = dp(3.5f)
        val rr = r - dp(4.5f)
        tmp.set(cx - rr, cy - rr, cx + rr, cy + rr)
        line.color = 0x40FFFFFF
        c.drawArc(tmp, 0f, 360f, false, line)
        if (t.duration > 0 && t.progress > 0f) {
            line.color = 0xFFFFFFFF.toInt()
            c.drawArc(tmp, -90f, 360f * t.progress, false, line)
        }
        ink = 0xFFFFFFFF.toInt()
        controls(c, t.playing, cx + dp(64f), cy - dp(8f), dp(46f), dp(30f), dp(10f), disc = false)
        centred(c, t.title, title, cx, cy + dp(40f), dp(104f), 11.5f, 0xFFFFFFFF.toInt())
    }

    /** A record that turns while the song plays; its label is the cover. */
    private fun drawDisc(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        val r = h / 2f - dp(2f)
        val dcx = h / 2f; val dcy = h / 2f
        glassRound(c, dcx, dp(16f), w, h - dp(16f), dp(28f))
        c.save()
        c.rotate(spin, dcx, dcy)
        fill.color = 0xFF121216.toInt()
        c.drawCircle(dcx, dcy, r, fill)
        line.strokeWidth = dp(0.8f)
        line.color = 0x22FFFFFF
        for (k in intArrayOf(55, 66, 77, 88)) c.drawCircle(dcx, dcy, r * k / 100f, line)
        line.strokeWidth = dp(5f); line.color = 0x16FFFFFF
        tmp.set(dcx - r * 0.78f, dcy - r * 0.78f, dcx + r * 0.78f, dcy + r * 0.78f)
        c.drawArc(tmp, -60f, 36f, false, line)
        c.drawArc(tmp, 120f, 36f, false, line)
        val lr = r * 0.42f
        rc.set(dcx - lr, dcy - lr, dcx + lr, dcy + lr)
        clip.reset(); clip.addOval(rc, Path.Direction.CW)
        cover(c, t, RectF(rc), clip)
        fill.color = 0xFF0B0B0E.toInt()
        c.drawCircle(dcx, dcy, dp(3.5f), fill)
        c.restore()
        val controlsW = controls(c, t.playing, w - dp(12f), h / 2f, dp(40f), dp(30f), dp(2f), disc = false)
        val tx = dcx + r + dp(10f)
        lines(c, t, tx, h / 2f - dp(1f), w - controlsW - tx - dp(10f), 15.5f, 12.5f, dp(17f))
    }

    /** Tall poster: the cover fills it, text and controls sit on a dark fade. */
    private fun drawPoster(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        rc.set(0f, 0f, w, h)
        clip.reset(); clip.addRoundRect(rc, dp(28f), dp(28f), Path.Direction.CW)
        cover(c, t, RectF(rc), clip)
        c.save()
        c.clipPath(clip)
        fill.shader = LinearGradient(0f, h * 0.38f, 0f, h, 0x00000000, 0xDD000000.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * 0.38f, w, h, fill)
        fill.shader = null
        c.restore()
        line.strokeWidth = dp(1f); line.color = stroke
        tmp.set(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f))
        c.drawRoundRect(tmp, dp(28f), dp(28f), line)
        val white = 0xFFFFFFFF.toInt()
        ink = white; inkOn = DesignTokens.ON_WALLPAPER_DARK
        val pad = dp(14f)
        title.textSize = dp(15.5f); title.color = white
        body.textSize = dp(12.5f); body.color = 0xCCFFFFFF.toInt()
        c.drawText(ellipsize(t.title, title, w - 2 * pad), pad, h - dp(64f), title)
        c.drawText(ellipsize(t.artist, body, w - 2 * pad), pad, h - dp(47f), body)
        controls(c, t.playing, (w + dp(100f)) / 2f, h - dp(24f), dp(36f), dp(28f), dp(4f), disc = false)
    }

    /** Leaf: two opposite corners are large, the other two small. */
    private fun drawLeaf(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        rc.set(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f))
        val big = dp(40f); val small = dp(14f)
        shape.reset()
        shape.addRoundRect(rc, floatArrayOf(big, big, small, small, big, big, small, small), Path.Direction.CW)
        glassShape(c, shape, rc)
        val pad = dp(12f)
        val art = h - 2 * pad
        rc.set(pad, pad, pad + art, pad + art)
        clip.reset()
        clip.addRoundRect(rc, floatArrayOf(dp(28f), dp(28f), dp(10f), dp(10f), dp(28f), dp(28f), dp(10f), dp(10f)), Path.Direction.CW)
        cover(c, t, RectF(rc), clip)
        val controlsW = controls(c, t.playing, w - dp(16f), h / 2f, dp(42f), dp(30f), dp(2f), disc = true)
        val tx = pad + art + dp(14f)
        lines(c, t, tx, h / 2f - dp(1f), w - controlsW - tx - dp(18f), 16f, 12.5f, dp(18f))
    }

    /** Hexagon cover with no card behind it; text floats on the wallpaper. */
    private fun drawHex(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        val d = dp(66f)
        val cx = dp(6f) + d / 2f; val cy = h / 2f
        clip.reset()
        for (k in 0 until 6) {
            val a = Math.toRadians((-90 + 60 * k).toDouble())
            val x = cx + d / 2f * cos(a).toFloat(); val y = cy + d / 2f * sin(a).toFloat()
            if (k == 0) clip.moveTo(x, y) else clip.lineTo(x, y)
        }
        clip.close()
        rc.set(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f)
        cover(c, t, RectF(rc), clip)
        line.strokeWidth = dp(1.6f); line.color = Palette.withAlpha(fg, 0.7f)
        c.drawPath(clip, line)
        val controlsW = controls(c, t.playing, w - dp(4f), h / 2f, dp(38f), dp(30f), 0f, disc = false)
        val tx = cx + d / 2f + dp(14f)
        lines(c, t, tx, h / 2f - dp(1f), w - controlsW - tx - dp(8f), 15.5f, 12.5f, dp(17f))
    }

    /** Cover with two cards peeking out behind it, like a pile of records. */
    private fun drawStack(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, w, h, dp(Radius.SHEET_F))
        val pad = dp(14f)
        val art = dp(62f)
        val y = (h - art) / 2f
        fill.color = Palette.withAlpha(fg, 0.14f)
        tmp.set(pad + dp(16f), y + dp(10f), pad + art + dp(16f), y + art - dp(10f))
        c.drawRoundRect(tmp, dp(12f), dp(12f), fill)
        fill.color = Palette.withAlpha(fg, 0.24f)
        tmp.set(pad + dp(8f), y + dp(5f), pad + art + dp(8f), y + art - dp(5f))
        c.drawRoundRect(tmp, dp(14f), dp(14f), fill)
        artRound(c, t, pad, y, art, dp(16f))
        val controlsW = controls(c, t.playing, w - dp(14f), h / 2f, dp(40f), dp(30f), dp(2f), disc = true)
        val tx = pad + art + dp(30f)
        lines(c, t, tx, h / 2f - dp(1f), w - controlsW - tx - dp(14f), 15.5f, 12.5f, dp(17f))
    }

    /** Slim bar with square-ish corners and the song on one line. */
    private fun drawBar(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, w, h, dp(12f))
        val art = h - dp(12f)
        artRound(c, t, dp(6f), dp(6f), art, dp(8f))
        val controlsW = controls(c, t.playing, w - dp(6f), h / 2f - dp(1f), dp(34f), dp(28f), 0f, disc = false)
        val tx = dp(6f) + art + dp(10f)
        title.textSize = dp(13.5f); title.color = fg
        val text = if (t.artist.isBlank()) t.title else t.title + "  ·  " + t.artist
        c.drawText(ellipsize(text, title, w - controlsW - tx - dp(8f)), tx, h / 2f + dp(3.5f), title)
        progress(c, t, tx, h - dp(4f), w - dp(14f), dp(2f))
    }

    /** Cut corners instead of round ones. */
    private fun drawNotch(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        val a = dp(18f); val b = dp(6f)
        rc.set(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f))
        val l = rc.left; val tp = rc.top; val r = rc.right; val bt = rc.bottom
        shape.reset()
        shape.moveTo(l + a, tp); shape.lineTo(r - b, tp); shape.lineTo(r, tp + b); shape.lineTo(r, bt - a)
        shape.lineTo(r - a, bt); shape.lineTo(l + b, bt); shape.lineTo(l, bt - b); shape.lineTo(l, tp + a)
        shape.close()
        glassShape(c, shape, rc)
        val pad = dp(10f)
        val art = h - 2 * pad
        artRound(c, t, pad, pad, art, dp(8f))
        val controlsW = controls(c, t.playing, w - dp(14f), h / 2f - dp(3f), dp(38f), dp(30f), dp(2f), disc = false)
        val tx = pad + art + dp(12f)
        val tw = w - controlsW - tx - dp(16f)
        lines(c, t, tx, h / 2f - dp(6f), tw, 15f, 12f, dp(16f))
        progress(c, t, tx, h - dp(8f), w - dp(22f), dp(2.5f))
    }

    /** Small rounded tile: cover and one play button. */
    private fun drawBadge(c: Canvas, t: MediaState.Track, w: Float, h: Float) {
        glassRound(c, 0f, 0f, w, h, dp(32f))
        val pad = dp(9f)
        artRound(c, t, pad, pad, w - 2 * pad, dp(24f))
        val d = dp(36f)
        val cx = w - pad - d / 2f - dp(4f); val cy = h - pad - d / 2f - dp(4f)
        fill.color = 0xE6FFFFFF.toInt()
        c.drawCircle(cx, cy, d / 2f, fill)
        fill.color = DesignTokens.ON_WALLPAPER_DARK
        if (t.playing) pauseIcon(c, cx, cy, d * 0.3f) else playIcon(c, cx, cy, d * 0.3f)
        playR.set(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f)
    }

    // ---- Parts ------------------------------------------------------------------------

    private fun ellipsize(s: CharSequence, p: TextPaint, width: Float): String =
        TextUtils.ellipsize(s, p, max(0f, width), TextUtils.TruncateAt.END).toString()

    /** Title with the artist under it; [y] is the title baseline. */
    private fun lines(c: Canvas, t: MediaState.Track, x: Float, y: Float, width: Float, titleSp: Float, artistSp: Float, gap: Float) {
        title.textSize = dp(titleSp); title.color = fg
        body.textSize = dp(artistSp); body.color = sub
        c.drawText(ellipsize(t.title, title, width), x, y, title)
        if (t.artist.isNotBlank()) c.drawText(ellipsize(t.artist, body, width), x, y + gap, body)
    }

    private fun centred(c: Canvas, s: String, p: TextPaint, cx: Float, y: Float, width: Float, sp: Float, color: Int) {
        if (s.isBlank()) return
        p.textSize = dp(sp); p.color = color; p.textAlign = Paint.Align.CENTER
        c.drawText(ellipsize(s, p, width), cx, y, p)
        p.textAlign = Paint.Align.LEFT
    }

    /** Small app icon and the player's name, baseline at [y]. */
    private fun labelRow(c: Canvas, t: MediaState.Track, x: Float, y: Float, width: Float) {
        val d = dp(15f)
        rc.set(x, y - d + dp(2f), x + d, y + dp(2f))
        clip.reset(); clip.addOval(rc, Path.Direction.CW)
        val icon = appIconOf(t.pkg, d.toInt())
        coverBitmap(c, icon, RectF(rc), clip, d)
        body.textSize = dp(11.5f); body.color = sub
        c.drawText(ellipsize(appLabel(t), body, width - d - dp(6f)), x + d + dp(5f), y, body)
    }

    private fun appLabel(t: MediaState.Track): String =
        if (t.pkg.isEmpty()) context.getString(R.string.music_demo_app) else try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(t.pkg, 0)).toString()
        } catch (e: Exception) { "" }

    /** Square cover with rounded corners. */
    private fun artRound(c: Canvas, t: MediaState.Track, x: Float, y: Float, size: Float, r: Float) {
        rc.set(x, y, x + size, y + size)
        clip.reset(); clip.addRoundRect(rc, r, r, Path.Direction.CW)
        cover(c, t, RectF(rc), clip)
    }

    /** The song's cover cropped to [dest], else the player's icon, else a note. */
    private fun cover(c: Canvas, t: MediaState.Track, dest: RectF, clipPath: Path) {
        val bmp = t.art ?: appIconOf(t.pkg, max(dest.width(), dest.height()).toInt())
        coverBitmap(c, bmp, dest, clipPath, min(dest.width(), dest.height()))
    }

    private fun coverBitmap(c: Canvas, bmp: Bitmap?, dest: RectF, clipPath: Path, size: Float) {
        c.save()
        c.clipPath(clipPath)
        if (bmp != null) {
            val aspect = dest.width() / dest.height()
            var sw = bmp.width.toFloat(); var sh = sw / aspect
            if (sh > bmp.height) { sh = bmp.height.toFloat(); sw = sh * aspect }
            val sx = (bmp.width - sw) / 2f; val sy = (bmp.height - sh) / 2f
            fill.color = 0xFFFFFFFF.toInt()
            c.drawBitmap(bmp, android.graphics.Rect(sx.toInt(), sy.toInt(), (sx + sw).toInt(), (sy + sh).toInt()), dest, fill)
        } else {
            fill.color = Palette.withAlpha(fg, 0.18f)
            c.drawRect(dest, fill)
            note(c, dest.centerX(), dest.centerY(), size * 0.5f)
        }
        c.restore()
    }

    private fun appIconOf(pkg: String, size: Int): Bitmap? {
        if (pkg.isEmpty() || size <= 0) return null
        return appIcons.getOrPut("$pkg|$size") {
            try {
                val d = context.packageManager.getApplicationIcon(pkg)
                Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                    val cv = Canvas(it); d.setBounds(0, 0, size, size); d.draw(cv)
                }
            } catch (e: Exception) { null }
        }
    }

    /** A plain music note, used when there is no cover or icon. */
    private fun note(c: Canvas, cx: Float, cy: Float, s: Float) {
        fill.color = ink
        val r = s * 0.2f
        c.drawCircle(cx - s * 0.18f, cy + s * 0.28f, r, fill)
        val stem = RectF(cx - s * 0.18f + r - dp(1.6f), cy - s * 0.4f, cx - s * 0.18f + r + dp(1.6f), cy + s * 0.28f)
        c.drawRect(stem, fill)
        path.reset()
        path.moveTo(stem.left, cy - s * 0.4f)
        path.lineTo(cx + s * 0.34f, cy - s * 0.2f)
        path.lineTo(cx + s * 0.34f, cy - s * 0.02f)
        path.lineTo(stem.left, cy - s * 0.2f + dp(1f))
        path.close()
        c.drawPath(path, fill)
    }

    private fun progress(c: Canvas, t: MediaState.Track, x0: Float, y: Float, x1: Float, th: Float) {
        if (x1 <= x0) return
        tmp.set(x0, y - th / 2, x1, y + th / 2)
        fill.color = Palette.withAlpha(ink, 0.28f)
        c.drawRoundRect(tmp, th, th, fill)
        val p = if (t.duration > 0) t.progress else 0f
        if (p > 0f) {
            tmp.right = x0 + (x1 - x0) * p
            fill.color = ink
            c.drawRoundRect(tmp, th, th, fill)
            c.drawCircle(tmp.right, y, th * 1.6f, fill)
        }
    }

    /**
     * Previous, play/pause, next, right edge at [right]. With [disc] the play button is a filled
     * circle, otherwise plain icons. Returns the total width used.
     */
    private fun controls(c: Canvas, playing: Boolean, right: Float, cy: Float, play: Float, side: Float, gap: Float, disc: Boolean): Float {
        var x = right
        nextR.set(x - side, cy - side / 2, x, cy + side / 2); x -= side + gap
        playR.set(x - play, cy - play / 2, x, cy + play / 2); x -= play + gap
        prevR.set(x - side, cy - side / 2, x, cy + side / 2)
        if (disc) {
            fill.color = ink
            c.drawCircle(playR.centerX(), playR.centerY(), play / 2f, fill)
            fill.color = inkOn
        } else fill.color = ink
        val ps = play * (if (disc) 0.36f else 0.34f)
        if (playing) pauseIcon(c, playR.centerX(), playR.centerY(), ps) else playIcon(c, playR.centerX(), playR.centerY(), ps)
        fill.color = ink
        skipIcon(c, prevR.centerX(), prevR.centerY(), side * 0.34f, back = true)
        skipIcon(c, nextR.centerX(), nextR.centerY(), side * 0.34f, back = false)
        return right - prevR.left
    }

    /** Only the play/pause icon, centred on [cx]. */
    private fun single(c: Canvas, playing: Boolean, cx: Float, cy: Float, size: Float) {
        playR.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)
        fill.color = ink
        if (playing) pauseIcon(c, cx, cy, size * 0.34f) else playIcon(c, cx, cy, size * 0.34f)
    }

    private fun playIcon(c: Canvas, cx: Float, cy: Float, s: Float) {
        path.reset()
        path.moveTo(cx - s * 0.4f, cy - s * 0.6f)
        path.lineTo(cx + s * 0.6f, cy)
        path.lineTo(cx - s * 0.4f, cy + s * 0.6f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun pauseIcon(c: Canvas, cx: Float, cy: Float, s: Float) {
        val bw = s * 0.34f
        tmp.set(cx - s * 0.5f, cy - s * 0.6f, cx - s * 0.5f + bw, cy + s * 0.6f)
        c.drawRoundRect(tmp, bw / 3, bw / 3, fill)
        tmp.set(cx + s * 0.5f - bw, cy - s * 0.6f, cx + s * 0.5f, cy + s * 0.6f)
        c.drawRoundRect(tmp, bw / 3, bw / 3, fill)
    }

    private fun skipIcon(c: Canvas, cx: Float, cy: Float, s: Float, back: Boolean) {
        val d = if (back) -1f else 1f
        path.reset()
        path.moveTo(cx + d * s * 0.35f, cy)
        path.lineTo(cx - d * s * 0.55f, cy - s * 0.7f)
        path.lineTo(cx - d * s * 0.55f, cy + s * 0.7f)
        path.close()
        c.drawPath(path, fill)
        val bw = s * 0.26f
        val bx = cx + d * s * 0.6f
        tmp.set(bx - bw / 2, cy - s * 0.7f, bx + bw / 2, cy + s * 0.7f)
        c.drawRoundRect(tmp, bw / 3, bw / 3, fill)
    }

    companion object {
        /** Marks the player placed on the home grid (stored as a widget with these values). */
        const val WIDGET_ID = -100
        const val PROVIDER = "aura/music"
        private val DEMO = MediaState.Track("", "Moonlight", "Kali Uchis", null, true, 83_000, 210_000)
    }
}
