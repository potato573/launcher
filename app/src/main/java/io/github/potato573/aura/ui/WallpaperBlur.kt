package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Blur that does not depend on the system compositor: the wallpaper is read once, shrunk and
 * softened, then drawn over the home screen behind panels. Some phones (HyperOS among them)
 * report window blur but never draw it for third-party launchers; this works everywhere the
 * wallpaper can be read. Live wallpapers and locked-down devices give no image, and then the
 * panels fall back to the more opaque glass.
 */
object WallpaperBlur {

    @Volatile
    var bitmap: Bitmap? = null
        private set

    /** From lightly to heavily blurred; the strength setting picks and mixes between them. */
    @Volatile
    var levels: List<Bitmap> = emptyList()
        private set

    /** The wallpaper itself (portrait-shaped, sharp); shown rotated behind the home when the phone is turned. */
    @Volatile
    var sharp: Bitmap? = null
        private set

    @Volatile
    private var loading = false
    private val worker = Executors.newSingleThreadExecutor()

    /** Where the current image came from; shown in the settings so a failure is explained. */
    enum class Source { NONE, SYSTEM, PICKED, COLORS }

    /** True when a picked image exists but the wallpaper changed since, so it no longer matches. */
    @Volatile
    var pickedStale = false
        private set

    @Volatile
    var source = Source.NONE
        private set

    private fun customFile(c: Context) = File(c.filesDir, "blur_source.png")

    fun hasPicked(c: Context) = customFile(c).exists()

    /** Loads (or reloads with [force]) the blurred image; [onReady] runs on the main thread when one exists. */
    fun load(context: Context, force: Boolean = false, onReady: () -> Unit = {}) {
        if (loading) {
            // A change arrived mid-load: run once more when this one ends, so it is not lost.
            if (force) reload = true
            return
        }
        if (bitmap != null && !force) return
        loading = true
        val app = context.applicationContext
        worker.execute {
            var from = Source.NONE
            pickedStale = false
            val raw: Bitmap? = try {
                val picked = customFile(app)
                val fresh = picked.exists() && savedWallpaperId(app) == currentWallpaperId(app)
                pickedStale = picked.exists() && !fresh
                if (fresh) {
                    from = Source.PICKED
                    BitmapFactory.decodeFile(picked.path)
                } else {
                    from = Source.SYSTEM
                    systemWallpaper(app) ?: run {
                        // No file access: the wallpaper's own colours still give a matching frosted tone.
                        from = Source.COLORS
                        colourBackdrop(app)
                    }
                }
            } catch (e: Throwable) {
                null // SecurityException on locked devices, OOM, ...
            }
            val made = raw?.let { softenedLevels(it) }
            sharp = try {
                if (made != null && from != Source.COLORS) sharpPortrait(app, from == Source.PICKED, raw) else null
            } catch (e: Throwable) {
                null
            }
            loading = false
            source = if (made != null) from else Source.NONE
            if (made != null) {
                levels = made
                bitmap = made.last()
            } else if (force) {
                levels = emptyList()
                bitmap = null
            }
            Handler(Looper.getMainLooper()).post {
                onReady()
                if (reload) {
                    reload = false
                    load(app, force = true, onReady = onReady)
                }
            }
        }
    }

    @Volatile
    private var reload = false

    private fun currentWallpaperId(app: Context): Int = try {
        WallpaperManager.getInstance(app).getWallpaperId(WallpaperManager.FLAG_SYSTEM)
    } catch (e: Throwable) {
        -1
    }

    private fun savedWallpaperId(app: Context): Int = app.getSharedPreferences("blur", Context.MODE_PRIVATE).getInt("wallpaper_id", -2)

    /** A soft vertical gradient of the wallpaper's three main colours (public API, no permission). */
    private fun colourBackdrop(app: Context): Bitmap? {
        if (android.os.Build.VERSION.SDK_INT < 27) return null
        val c = WallpaperManager.getInstance(app).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return null
        val top = c.primaryColor.toArgb()
        val mid = (c.secondaryColor ?: c.primaryColor).toArgb()
        val bottom = (c.tertiaryColor ?: c.secondaryColor ?: c.primaryColor).toArgb()
        val bmp = Bitmap.createBitmap(8, 24, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, 0f, 24f, intArrayOf(top, mid, bottom), null, android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, 8f, 24f, paint)
        return bmp
    }

    /** The wallpaper at a useful size, centre-cropped to the portrait shape of this screen. */
    // Reading the system wallpaper may be refused by the OS; every such call is inside a try/catch that falls back.
    @SuppressLint("MissingPermission")
    private fun sharpPortrait(app: Context, picked: Boolean, fallback: Bitmap?): Bitmap? {
        val dm = app.resources.displayMetrics
        val aspect = minOf(dm.widthPixels, dm.heightPixels).toFloat() / maxOf(dm.widthPixels, dm.heightPixels)
        var src: Bitmap? = null
        if (picked) src = BitmapFactory.decodeFile(customFile(app).path)
        else try {
            WallpaperManager.getInstance(app).drawable?.let { d ->
                val iw = d.intrinsicWidth.coerceAtLeast(1)
                val ih = d.intrinsicHeight.coerceAtLeast(1)
                val k = minOf(1f, 1800f / maxOf(iw, ih))
                val w = (iw * k).toInt().coerceAtLeast(1)
                val h = (ih * k).toInt().coerceAtLeast(1)
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, w, h)
                d.draw(Canvas(out))
                src = out
            }
        } catch (e: Throwable) {
        }
        val b = src ?: fallback ?: return null
        val cw = minOf(b.width, (b.height * aspect).toInt()).coerceAtLeast(1)
        val ch = minOf(b.height, (b.width / aspect).toInt()).coerceAtLeast(1)
        return Bitmap.createBitmap(b, (b.width - cw) / 2, (b.height - ch) / 2, cw, ch)
    }

    /**
     * Draws a portrait [bmp] fixed to the phone's body: when the display is turned a quarter
     * ([rotation] is a Surface.ROTATION_*), the picture is turned back so it stays put on the phone.
     */
    fun drawBodyFixed(canvas: Canvas, bmp: Bitmap, vw: Float, vh: Float, rotation: Int, paint: Paint?) {
        val deg = when (rotation) {
            android.view.Surface.ROTATION_90 -> -90f
            android.view.Surface.ROTATION_270 -> 90f
            android.view.Surface.ROTATION_180 -> 180f
            else -> 0f
        }
        val turned = deg == 90f || deg == -90f
        val bw = if (turned) bmp.height else bmp.width
        val bh = if (turned) bmp.width else bmp.height
        val s = maxOf(vw / bw, vh / bh)
        canvas.save()
        canvas.translate(vw / 2f, vh / 2f)
        canvas.rotate(deg)
        canvas.scale(s, s)
        canvas.drawBitmap(bmp, -bmp.width / 2f, -bmp.height / 2f, paint)
        canvas.restore()
    }

    // Same as above: a refused read throws, is caught, and the next source is tried.
    @SuppressLint("MissingPermission")
    private fun systemWallpaper(app: Context): Bitmap? {
        val wm = WallpaperManager.getInstance(app)
        try {
            wm.drawable?.let { d -> return toSmall(d) }
        } catch (e: Throwable) {
            // Try the file route next.
        }
        return try {
            wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { pfd ->
                val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, opts)
            }
        } catch (e: Throwable) {
            null
        }
    }

    /** The user's own image (picked in the system picker, so no storage permission is needed). */
    fun setPicked(context: Context, uri: Uri, onReady: () -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val ok = try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1200) sample *= 2
                val bmp = app.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
                bmp?.let { b -> FileOutputStream(customFile(app)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                // Remember which wallpaper this image stands for; a new wallpaper makes it stale.
                app.getSharedPreferences("blur", Context.MODE_PRIVATE).edit().putInt("wallpaper_id", currentWallpaperId(app)).apply()
                bmp != null
            } catch (e: Throwable) {
                false
            }
            Handler(Looper.getMainLooper()).post {
                if (ok) load(app, force = true, onReady = onReady) else onReady()
            }
        }
    }

    /**
     * Sets [uri] as the home wallpaper and keeps the same picture as the blur source, so the
     * two can never disagree. Needs no storage permission: the picker hands over this one image.
     */
    fun applyAsWallpaper(context: Context, uri: Uri, which: Int = WallpaperManager.FLAG_SYSTEM, transform: ((Bitmap) -> Bitmap)? = null, onDone: (Boolean) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val ok = try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2560) sample *= 2
                val decoded = app.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
                // Rotate, flip, tilt and crop chosen in the preview are applied here, off the main thread.
                val bmp = if (decoded != null && transform != null) transform(decoded) else decoded
                if (bmp == null) false else {
                    WallpaperManager.getInstance(app).setBitmap(bmp, null, true, which)
                    if (which and WallpaperManager.FLAG_SYSTEM == 0) return@execute postDone(app, true, false, onDone)
                    val small = Bitmap.createScaledBitmap(bmp, 600, (600f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
                    FileOutputStream(customFile(app)).use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    // The id is read after the change, so this image counts as current.
                    app.getSharedPreferences("blur", Context.MODE_PRIVATE).edit().putInt("wallpaper_id", currentWallpaperId(app)).apply()
                    true
                }
            } catch (e: Throwable) {
                false
            }
            postDone(app, ok, true, onDone)
        }
    }

    private fun postDone(app: Context, ok: Boolean, reloadBlur: Boolean, onDone: (Boolean) -> Unit) {
        Handler(Looper.getMainLooper()).post {
            if (ok && reloadBlur) load(app, force = true) { onDone(true) } else onDone(ok)
        }
    }

    fun clearPicked(context: Context, onReady: () -> Unit) {
        customFile(context).delete()
        bitmap = null
        load(context, force = true, onReady = onReady)
    }

    private fun toSmall(d: android.graphics.drawable.Drawable): Bitmap {
        val iw = d.intrinsicWidth.coerceAtLeast(1)
        val ih = d.intrinsicHeight.coerceAtLeast(1)
        val w = 256
        val h = (w * ih.toFloat() / iw).toInt().coerceIn(64, 1200)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(out))
        return out
    }

    private fun softenedLevels(src: Bitmap): List<Bitmap> {
        // (width, number of passes, radius): wider and gentler first, tiny and strong last.
        val specs = listOf(Triple(320, 1, 1), Triple(160, 1, 2), Triple(90, 2, 2), Triple(48, 2, 3))
        return specs.map { (w, passes, r) ->
            val h = (w * src.height.toFloat() / src.width).toInt().coerceIn(1, 900)
            var b = Bitmap.createScaledBitmap(src, w, h, true)
            repeat(passes) { b = boxBlur(b, r) }
            b
        }
    }

    /** Separable box blur on a tiny bitmap: cheap and smooth enough once scaled up. */
    private fun boxBlur(src: Bitmap, r: Int): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        fun pass(inp: IntArray, out: IntArray, len: Int, lines: Int, stride: Int, step: Int) {
            for (l in 0 until lines) {
                val base = l * stride
                for (i in 0 until len) {
                    var a = 0; var rr = 0; var g = 0; var b = 0; var n = 0
                    for (k in -r..r) {
                        val j = (i + k).coerceIn(0, len - 1)
                        val c = inp[base + j * step]
                        a += c ushr 24; rr += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++
                    }
                    out[base + i * step] = ((a / n) shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
                }
            }
        }
        pass(px, tmp, w, h, w, 1)
        val out = IntArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) {
                var a = 0; var rr = 0; var g = 0; var b = 0; var n = 0
                for (k in -r..r) {
                    val c = tmp[(y + k).coerceIn(0, h - 1) * w + x]
                    a += c ushr 24; rr += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++
                }
                out[y * w + x] = ((a / n) shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}

/** Draws [WallpaperBlur.bitmap] centre-cropped over the whole screen; [alpha] is the blur level. */
class WallpaperBlurView(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = Rect()

    /** Horizontal wallpaper offset 0..1, the same one the home screen hands to the system. */
    var xOffset = 0.5f
        set(value) {
            if (field != value) {
                field = value
                if (alpha > 0f) invalidate()
            }
        }

    /** The user's blur strength, 0..1: how heavily the wallpaper is blurred when fully shown. */
    var strength = 1f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val dst = Rect()

    // A spreading front: the blur shows only inside this circle, with a soft edge (radius < 0 = everywhere).
    private var revealX = 0f
    private var revealY = 0f
    private var revealR = -1f
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }

    /** Confines the blur to a circle that grows with the wave; pass a negative [r] to show it everywhere again. */
    fun reveal(cx: Float, cy: Float, r: Float) {
        revealX = cx
        revealY = cy
        revealR = r
        if (alpha > 0f) invalidate()
    }

    init {
        alpha = 0f
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Level 0..1; the view only exists visually while above zero. */
    fun level(v: Float) {
        alpha = v.coerceIn(0f, 1f)
        val want = if (v > 0.001f && WallpaperBlur.bitmap != null) VISIBLE else INVISIBLE
        if (visibility != want) visibility = want
    }

    override fun onDraw(canvas: Canvas) {
        if (revealR >= 0f) {
            val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            drawBlur(canvas)
            val r = revealR.coerceAtLeast(1f)
            val band = (resources.displayMetrics.density * 72f).coerceAtMost(r)
            maskPaint.shader = android.graphics.RadialGradient(
                revealX, revealY, r,
                intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
                floatArrayOf(0f, ((r - band) / r).coerceIn(0f, 0.98f), 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), maskPaint)
            canvas.restoreToCount(layer)
        } else drawBlur(canvas)
    }

    private fun drawBlur(canvas: Canvas) {
        val levels = WallpaperBlur.levels
        if (levels.isEmpty()) return
        val pos = strength.coerceIn(0f, 1f) * (levels.size - 1)
        val low = pos.toInt().coerceAtMost(levels.size - 1)
        val frac = pos - low
        paint.alpha = 255
        drawCropped(canvas, levels[low])
        if (frac > 0.01f && low + 1 < levels.size) {
            paint.alpha = (frac * 255).toInt()
            drawCropped(canvas, levels[low + 1])
        }
    }

    /**
     * Draws the picture the way the system shows the wallpaper: scaled to cover the screen,
     * centred vertically and slid sideways by [xOffset], so the blur lines up with the sharp one.
     */
    private fun drawCropped(canvas: Canvas, bmp: Bitmap) {
        if (width > height) {
            // Turned phone: the wallpaper stays fixed to the phone's body, like the sharp one behind.
            @Suppress("DEPRECATION")
            val rot = (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.rotation
            WallpaperBlur.drawBodyFixed(canvas, bmp, width.toFloat(), height.toFloat(), rot, paint)
            return
        }
        val vw = width.toFloat()
        val vh = height.toFloat()
        val scale = maxOf(vw / bmp.width, vh / bmp.height)
        val cw = (vw / scale).toInt().coerceAtMost(bmp.width)
        val ch = (vh / scale).toInt().coerceAtMost(bmp.height)
        val l = ((bmp.width - cw) * xOffset.coerceIn(0f, 1f)).toInt()
        val t = (bmp.height - ch) / 2
        src.set(l, t, l + cw, t + ch)
        dst.set(0, 0, width, height)
        canvas.drawBitmap(bmp, src, dst, paint)
    }
}
