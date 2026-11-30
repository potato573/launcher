package io.github.potato573.aura.ui

import android.app.Activity
import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import java.util.concurrent.Executors

/**
 * Change the wallpaper in one screen: pick a picture, see it full screen, choose where it goes
 * (home, lock screen or both) and press Apply. The same picture also becomes the source of the
 * glass blur. Work runs off the main thread with a visible progress, so the screen never looks
 * frozen, and a failure leaves the preview open to try again.
 */
class WallpaperSetActivity : Activity() {

    private var uri: Uri? = null
    private var target = WallpaperManager.FLAG_SYSTEM
    private var busy = false


    private lateinit var preview: EditView
    private lateinit var tiltLabel: TextView
    private lateinit var tiltBar: SeekBar
    private lateinit var overlay: View
    private lateinit var overlayText: TextView
    private lateinit var apply: TextView
    private lateinit var pickOther: TextView
    private val chips = ArrayList<TextView>()
    private val decoder = Executors.newSingleThreadExecutor()
    private var accent = DesignTokens.ACCENT_DEFAULT

    /** The phone's portrait shape, whichever way it is held right now (the saved wallpaper is always this shape). */
    private val portraitW get() = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
    private val portraitH get() = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
    private val sideLayout get() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accent = Palette.from(this, AuraApp.of(this).settings).accent
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.BLACK
        try {
            buildUi()
        } catch (e: Throwable) {
            Toast.makeText(applicationContext, "Editor wallpaper gagal: " + e.javaClass.simpleName + " " + (e.message ?: ""), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val saved = savedInstanceState?.getString(STATE_URI)
        if (saved != null) {
            uri = Uri.parse(saved)
            target = savedInstanceState.getInt(STATE_TARGET, target)
            showPreview(uri!!)
            selectTarget(target)
        } else if (intent?.data != null) {
            // Launched with a picture already chosen on the home screen.
            uri = intent.data
            showPreview(uri!!)
        } else {
            pick()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        uri?.let { outState.putString(STATE_URI, it.toString()) }
        outState.putInt(STATE_TARGET, target)
    }

    override fun onDestroy() {
        super.onDestroy()
        decoder.shutdownNow()
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        preview = EditView(this, portraitW, portraitH, sideLayout)

        // Dark fade under the controls so they read on any picture.
        val side = sideLayout
        if (side) {
            // Landscape: picture on the left, controls in their own column on the right.
        } else {
            root.addView(preview, FrameLayout.LayoutParams(-1, -1))
            root.addView(View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xCC000000.toInt()))
            }, FrameLayout.LayoutParams(-1, dp(260), Gravity.BOTTOM))
        }

        val close = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            background = roundBg(0x66000000, dp(Radius.CARD_F))
            contentDescription = getString(android.R.string.cancel)
            setOnClickListener { if (!busy) finish() }
        }
        val panelW = dp(330)
        if (side) {
            root.addView(preview, FrameLayout.LayoutParams(-1, -1).apply { rightMargin = panelW })
            root.addView(View(this).apply { setBackgroundColor(0xFF0E0E10.toInt()) },
                FrameLayout.LayoutParams(panelW, -1, Gravity.END))
        }
        root.addView(close, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply {
            if (side) setMargins(dp(12), dp(12), 0, 0) else setMargins(dp(16), dp(40), 0, 0)
        })

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(20))
        }
        val targets = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(0x55000000, dp(24f))
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val options = listOf(
            WallpaperManager.FLAG_SYSTEM to R.string.wallpaper_target_home,
            WallpaperManager.FLAG_LOCK to R.string.wallpaper_target_lock,
            (WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK) to R.string.wallpaper_target_both,
        )
        for ((flag, label) in options) {
            val chip = TextView(this).apply {
                text = getString(label)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Fonts.sans(550)
                tag = flag
                setOnClickListener { if (!busy) selectTarget(flag) }
            }
            chips += chip
            targets.addView(chip, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        // Edit tools: rotate a quarter turn, mirror, straighten with the slider, or start over.
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun tool(label: Int, onClick: () -> Unit) = TextView(this).apply {
            text = getString(label)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Fonts.sans(550)
            background = roundBg(0x55000000, dp(20f))
            isClickable = true
            setOnClickListener { if (!busy) onClick() }
        }
        tools.addView(tool(R.string.wallpaper_rotate) { preview.rotateRight() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) })
        tools.addView(tool(R.string.wallpaper_flip) { preview.flipH() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) })
        tools.addView(tool(R.string.wallpaper_reset) { preview.reset(); tiltBar.progress = TILT_ZERO; updateTiltLabel() }, LinearLayout.LayoutParams(0, dp(40), 1f))
        panel.addView(tools, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        val tiltRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(0x55000000, dp(24f))
            setPadding(dp(16), 0, dp(12), 0)
        }
        tiltLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Fonts.sans(550)
        }
        tiltBar = SeekBar(this).apply {
            max = TILT_ZERO * 2
            progress = TILT_ZERO
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) preview.setTilt((p - TILT_ZERO) / 10f)
                    updateTiltLabel()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        tiltRow.addView(tiltLabel, LinearLayout.LayoutParams(dp(96), -2))
        tiltRow.addView(tiltBar, LinearLayout.LayoutParams(0, dp(44), 1f))
        panel.addView(tiltRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        updateTiltLabel()
        panel.addView(targets, LinearLayout.LayoutParams(-1, -2))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pickOther = button(getString(R.string.wallpaper_pick_other), primary = false) { if (!busy) pick() }
        apply = button(getString(R.string.wallpaper_apply), primary = true) { applyNow() }
        actions.addView(pickOther, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(10) })
        actions.addView(apply, LinearLayout.LayoutParams(0, dp(52), 1.3f))
        panel.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        if (side) {
            panel.setPadding(dp(14), dp(10), dp(14), dp(10))
            val scroll = android.widget.ScrollView(this).apply { isFillViewport = true; addView(panel, FrameLayout.LayoutParams(-1, -2)) }
            root.addView(scroll, FrameLayout.LayoutParams(panelW, -1, Gravity.END))
        } else {
            root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }

        overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xB3000000.toInt())
            isClickable = true
            visibility = View.GONE
            addView(DotSpinner(this@WallpaperSetActivity))
            overlayText = TextView(this@WallpaperSetActivity).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Fonts.sans(500)
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                setPadding(dp(24), dp(14), dp(24), 0)
            }
            addView(overlayText, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        selectTarget(target)
        setActionsEnabled(false)
    }

    private fun updateTiltLabel() {
        tiltLabel.text = getString(R.string.wallpaper_tilt) + " " + "%+.1f°".format((tiltBar.progress - TILT_ZERO) / 10f)
    }

    private fun roundBg(color: Int, r: Float) = GradientDrawable().apply { setColor(color); cornerRadius = r }

    private fun button(text: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Fonts.sans(650)
        setTextColor(Color.WHITE)
        background = if (primary) roundBg(accent, dp(Radius.SHEET_F)) else GradientDrawable().apply {
            setColor(0x33FFFFFF); cornerRadius = dp(Radius.SHEET_F); setStroke(dp(1), 0x66FFFFFF)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun selectTarget(flag: Int) {
        target = flag
        for (c in chips) {
            val on = c.tag == flag
            c.setTextColor(if (on) Color.WHITE else 0xCCFFFFFF.toInt())
            c.background = if (on) roundBg(accent, dp(20f)) else null
        }
    }

    private fun setActionsEnabled(on: Boolean) {
        apply.isEnabled = on
        apply.alpha = if (on) 1f else 0.45f
    }

    private fun showBusy(text: String?) {
        busy = text != null
        overlay.visibility = if (text != null) View.VISIBLE else View.GONE
        if (text != null) overlayText.text = text
    }

    // ---- Picking and previewing -------------------------------------------------------

    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ)
        } catch (e: Exception) {
            Toast.makeText(applicationContext, R.string.cannot_open, Toast.LENGTH_SHORT).show()
            if (uri == null) finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val picked = data?.data
        if (requestCode != REQ || resultCode != RESULT_OK || picked == null) {
            if (uri == null) finish()
            return
        }
        uri = picked
        showPreview(picked)
    }

    /** Decodes a screen-sized copy off the main thread and shows it. */
    private fun showPreview(u: Uri) {
        showBusy(getString(R.string.wallpaper_loading))
        setActionsEnabled(false)
        val need = portraitH
        decoder.execute {
            val bmp: Bitmap? = try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= need) sample *= 2
                contentResolver.openInputStream(u)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
            } catch (e: Throwable) {
                null
            }
            runOnUiThread {
                if (isDestroyed || u != uri) return@runOnUiThread
                showBusy(null)
                if (bmp == null) {
                    Toast.makeText(applicationContext, R.string.wallpaper_failed, Toast.LENGTH_SHORT).show()
                    uri = null
                    pick()
                } else {
                    preview.setBitmap(bmp)
                    tiltBar.progress = TILT_ZERO
                    updateTiltLabel()
                    setActionsEnabled(true)
                }
            }
        }
    }

    // ---- Applying ---------------------------------------------------------------------

    private fun applyNow() {
        val u = uri ?: return
        if (busy) return
        showBusy(getString(R.string.wallpaper_applying))
        val (tp, _) = preview.transforms()
        val pw = portraitW
        val ph = portraitH
        val app = applicationContext
        WallpaperBlur.applyAsWallpaper(this, u, target, transform = { src ->
            runCatching { WallpaperFrame.landscapeFile(app).delete() }
            WallpaperFrame.render(src, tp, pw, ph)
        }) { ok ->
            if (isDestroyed) return@applyAsWallpaper
            if (ok) {
                Toast.makeText(applicationContext, R.string.wallpaper_changed, Toast.LENGTH_SHORT).show()
                finish()
            } else {
                showBusy(null)
                Toast.makeText(applicationContext, R.string.wallpaper_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private companion object {
        const val TILT_ZERO = 450
        const val REQ = 21
        const val STATE_URI = "uri"
        const val STATE_TARGET = "target"
    }
}

/** What the user did to the picture: quarter turns, mirror, tilt, zoom and where it is panned. */
data class WallpaperTransform(
    val quarterTurns: Int = 0,
    val flip: Boolean = false,
    val tilt: Float = 0f,
    val zoom: Float = 1f,
    /** Where the picture's centre sits relative to the frame's centre, as a fraction of the frame. */
    val ox: Float = 0f,
    val oy: Float = 0f,
)

/** The maths shared by the preview and the saved picture, so what you see is what you get. */
object WallpaperFrame {

    private fun angle(t: WallpaperTransform) = Math.toRadians((t.quarterTurns * 90 + t.tilt).toDouble())

    /** Smallest scale that still covers the whole frame at this angle. */
    fun minScale(t: WallpaperTransform, fw: Float, fh: Float, bw: Int, bh: Int): Float {
        val a = angle(t)
        val c = kotlin.math.abs(kotlin.math.cos(a)).toFloat()
        val s = kotlin.math.abs(kotlin.math.sin(a)).toFloat()
        return maxOf((fw * c + fh * s) / bw, (fw * s + fh * c) / bh)
    }

    /** Where AURA keeps the landscape picture (null-safe: the file may not exist). */
    fun landscapeFile(context: android.content.Context) = java.io.File(context.filesDir, "wallpaper_landscape.jpg")

    /** The offset in pixels, pulled back so the picture never leaves a gap inside the frame. */
    fun clampOffset(t: WallpaperTransform, fw: Float, fh: Float, bw: Int, bh: Int): Pair<Float, Float> {
        val a = angle(t)
        val cos = kotlin.math.cos(a).toFloat()
        val sin = kotlin.math.sin(a).toFloat()
        val s = t.zoom * minScale(t, fw, fh, bw, bh)
        val hw = bw * s / 2f
        val hh = bh * s / 2f
        val ex = (fw * kotlin.math.abs(cos) + fh * kotlin.math.abs(sin)) / 2f
        val ey = (fw * kotlin.math.abs(sin) + fh * kotlin.math.abs(cos)) / 2f
        val dx = t.ox * fw
        val dy = t.oy * fh
        val da = (dx * cos + dy * sin).coerceIn(-(hw - ex).coerceAtLeast(0f), (hw - ex).coerceAtLeast(0f))
        val db = (-dx * sin + dy * cos).coerceIn(-(hh - ey).coerceAtLeast(0f), (hh - ey).coerceAtLeast(0f))
        return (da * cos - db * sin) to (da * sin + db * cos)
    }

    fun matrix(t: WallpaperTransform, fw: Float, fh: Float, bw: Int, bh: Int): android.graphics.Matrix {
        val s = t.zoom * minScale(t, fw, fh, bw, bh)
        val (dx, dy) = clampOffset(t, fw, fh, bw, bh)
        return android.graphics.Matrix().apply {
            postTranslate(-bw / 2f, -bh / 2f)
            if (t.flip) postScale(-1f, 1f)
            postScale(s, s)
            postRotate(t.quarterTurns * 90f + t.tilt)
            postTranslate(fw / 2f + dx, fh / 2f + dy)
        }
    }

    /** Renders the edited picture at the screen's shape (up to 1.5x its size). */
    fun render(src: Bitmap, t: WallpaperTransform, screenW: Int, screenH: Int): Bitmap {
        val k = minOf(1.2f, 2560f / maxOf(screenW, screenH))
        val w = (screenW * k).toInt().coerceAtLeast(1)
        val h = (screenH * k).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(Color.BLACK)
        c.drawBitmap(src, matrix(t, w.toFloat(), h.toFloat(), src.width, src.height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG))
        return out
    }
}

/**
 * The preview: a frame in the shape of the screen. Drag to move the picture, pinch to zoom;
 * rotate, mirror and tilt come from the buttons. Outside the frame is dimmed.
 */
@android.annotation.SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class EditView(context: android.content.Context, private val screenW: Int, private val screenH: Int, private val side: Boolean) : View(context) {

    private var bmp: Bitmap? = null
    private var tPortrait = WallpaperTransform()
    private var tLandscape = WallpaperTransform()
    private var landscape = false
    private var t: WallpaperTransform
        get() = if (landscape) tLandscape else tPortrait
        set(v) { if (landscape) tLandscape = v else tPortrait = v }
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val dim = android.graphics.Paint().apply { color = 0x99000000.toInt() }
    private val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = context.dp(1.5f)
        color = 0xCCFFFFFF.toInt()
    }
    private var fl = 0f
    private var ft = 0f
    private var fw = 1f
    private var fh = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var lastCount = 0

    private val scaler = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
            t = t.copy(zoom = (t.zoom * d.scaleFactor).coerceIn(1f, 6f))
            settle()
            return true
        }
    })

    fun setBitmap(b: Bitmap) { bmp = b; tPortrait = WallpaperTransform(); tLandscape = WallpaperTransform(); invalidate() }
    fun transform() = t
    fun transforms() = tPortrait to tLandscape
    fun tilt() = t.tilt
    fun reset() { t = WallpaperTransform(); invalidate() }
    fun isLandscape() = landscape
    fun setLandscape(on: Boolean) { landscape = on; layoutFrame(); invalidate() }
    fun rotateRight() { t = t.copy(quarterTurns = (t.quarterTurns + 1) % 4); settle() }
    fun flipH() { t = t.copy(flip = !t.flip); invalidate() }
    fun setTilt(deg: Float) { t = t.copy(tilt = deg); settle() }

    /** Keeps the picture covering the frame after any change. */
    private fun settle() {
        val b = bmp ?: return
        val (dx, dy) = WallpaperFrame.clampOffset(t, fw, fh, b.width, b.height)
        t = t.copy(ox = dx / fw, oy = dy / fh)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = layoutFrame()

    /** The frame has the shape of the screen: tall in portrait, wide in landscape. */
    private fun layoutFrame() {
        val w = width
        val h = height
        if (w == 0 || h == 0) return
        val aspect = if (landscape) screenH.toFloat() / screenW else screenW.toFloat() / screenH
        if (side) {
            // Controls live in their own column, so the frame simply fits the space that is left.
            val m = context.dp(20).toFloat()
            val aw = (w - 2 * m).coerceAtLeast(1f)
            val ah = (h - 2 * m).coerceAtLeast(1f)
            fw = aw; fh = fw / aspect
            if (fh > ah) { fh = ah; fw = fh * aspect }
            fl = (w - fw) / 2f
            ft = (h - fh) / 2f
            return
        }
        // Leave room for the controls at the bottom when the frame is wide.
        val room = if (landscape) h - context.dp(300) else h
        fh = room.toFloat().coerceAtLeast(h * 0.3f)
        fw = fh * aspect
        if (fw > w) { fw = w.toFloat(); fh = fw / aspect }
        fl = (w - fw) / 2f
        ft = if (landscape) (context.dp(96).toFloat()).coerceAtMost((h - fh) / 2f) else (h - fh) / 2f
    }

    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
        scaler.onTouchEvent(ev)
        if (bmp == null) return true
        val n = ev.pointerCount
        val cx = (0 until n).map { ev.getX(it) }.average().toFloat()
        val cy = (0 until n).map { ev.getY(it) }.average().toFloat()
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_MOVE -> if (n == lastCount) {
                t = t.copy(ox = t.ox + (cx - lastX) / fw, oy = t.oy + (cy - lastY) / fh)
                settle()
            }
        }
        lastX = cx; lastY = cy; lastCount = n
        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) lastCount = 0
        return true
    }

    override fun onDraw(c: android.graphics.Canvas) {
        val b = bmp ?: return
        c.save()
        c.translate(fl, ft)
        c.clipRect(0f, 0f, fw, fh)
        c.drawBitmap(b, WallpaperFrame.matrix(t, fw, fh, b.width, b.height), paint)
        c.restore()
        c.drawRect(0f, 0f, width.toFloat(), ft, dim)
        c.drawRect(0f, ft + fh, width.toFloat(), height.toFloat(), dim)
        c.drawRect(0f, ft, fl, ft + fh, dim)
        c.drawRect(fl + fw, ft, width.toFloat(), ft + fh, dim)
        if (fl > 0.5f || ft > 0.5f) c.drawRect(fl, ft, fl + fw, ft + fh, line)
    }
}
