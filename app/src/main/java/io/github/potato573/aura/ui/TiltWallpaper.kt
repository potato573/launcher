package io.github.potato573.aura.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.View
import android.view.WindowManager
import io.github.potato573.aura.model.TiltMath
import io.github.potato573.aura.util.dp
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/**
 * The pictures of the tilt wallpaper: up to [TiltMath.MAX_LAYERS] versions of one scene (spring,
 * autumn, winter ...). Each is cropped once to the portrait shape of this screen and kept as a
 * small JPEG in the app's own files, so loading at start is quick and the original can be moved
 * or deleted. Slot 0 is shown when the phone is turned to the left, the last slot to the right.
 */
object TiltWallpaperStore {

    /** Loaded pictures in slot order; empty slots are skipped. Read on the main thread. */
    @Volatile
    var layers: List<Bitmap> = emptyList()
        private set

    /** True when the top of the first picture is light, so the status bar should use dark icons. */
    @Volatile
    var darkTop = false
        private set

    /** Counts every change of [layers]; screens compare it to know when to redraw. */
    @Volatile
    var revision = 0
        private set

    /** True while the pictures are being read. */
    @Volatile
    var loading = false
        private set

    /** True once a read has finished (even an empty one), so a failed read is not repeated forever. */
    @Volatile
    var loadedOnce = false
        private set

    /** Lets go of the pictures' memory (feature off, or the saved pictures changed). */
    fun release() {
        layers = emptyList()
        darkTop = false
        loadedOnce = false
        revision++
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun dir(c: Context) = File(c.filesDir, "tilt")
    private fun file(c: Context, slot: Int) = File(dir(c), "layer_$slot.jpg")

    fun hasSlot(c: Context, slot: Int) = file(c, slot).exists()

    fun filledSlots(c: Context) = (0 until TiltMath.MAX_LAYERS).count { hasSlot(c, it) }

    /** (Re)reads the saved pictures; [onReady] runs on the main thread. */
    fun load(context: Context, onReady: () -> Unit = {}) {
        if (loading) return
        loading = true
        val app = context.applicationContext
        worker.execute {
            val made = ArrayList<Bitmap>()
            for (i in 0 until TiltMath.MAX_LAYERS) {
                val f = file(app, i)
                if (!f.exists()) continue
                try {
                    BitmapFactory.decodeFile(f.path)?.let { made += it }
                } catch (e: Throwable) {
                    // A damaged file or no memory: that slot is simply left out.
                }
            }
            val dark = made.firstOrNull()?.let { topIsLight(it) } ?: false
            main.post {
                layers = made
                darkTop = dark
                loading = false
                loadedOnce = true
                revision++
                onReady()
            }
        }
    }

    /** Crops [uri] to this screen's portrait shape and saves it into [slot]. [onDone] gets true on success. */
    fun setSlot(context: Context, slot: Int, uri: Uri, onDone: (Boolean) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val ok = try {
                val bmp = decodeCropped(app, uri)
                if (bmp == null) {
                    false
                } else {
                    dir(app).mkdirs()
                    FileOutputStream(file(app, slot)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    bmp.recycle()
                    true
                }
            } catch (e: Throwable) {
                false // unreadable picture, no space, out of memory
            }
            main.post { onDone(ok) }
        }
    }

    fun clearSlot(context: Context, slot: Int, onDone: () -> Unit = {}) {
        val app = context.applicationContext
        worker.execute {
            file(app, slot).delete()
            main.post { onDone() }
        }
    }

    private fun decodeCropped(app: Context, uri: Uri): Bitmap? {
        val dm = app.resources.displayMetrics
        val shortSide = minOf(dm.widthPixels, dm.heightPixels)
        val longSide = maxOf(dm.widthPixels, dm.heightPixels)
        // Never keep more pixels than needed: three of these live in memory at once.
        val keep = minOf(1f, MAX_LONG_SIDE.toFloat() / longSide)
        val tw = (shortSide * keep).toInt().coerceAtLeast(2)
        val th = (longSide * keep).toInt().coerceAtLeast(2)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= tw && bounds.outHeight / (sample * 2) >= th) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null

        // Centre-crop to the target shape.
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val scale = max(tw.toFloat() / raw.width, th.toFloat() / raw.height)
        val m = Matrix().apply {
            postScale(scale, scale)
            postTranslate((tw - raw.width * scale) / 2f, (th - raw.height * scale) / 2f)
        }
        Canvas(out).drawBitmap(raw, m, Paint(Paint.FILTER_BITMAP_FLAG))
        if (raw !== out) raw.recycle()
        return out
    }

    private fun topIsLight(b: Bitmap): Boolean {
        val rows = (b.height * 0.12f).toInt().coerceAtLeast(1)
        var sum = 0f
        var n = 0
        var y = 0
        while (y < rows) {
            var x = 0
            while (x < b.width) {
                val c = b.getPixel(x, y)
                sum += (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f
                n++
                x += 8
            }
            y += 4
        }
        return n > 0 && sum / n > 0.62f
    }

    private const val MAX_LONG_SIDE = 1920
}

/**
 * Draws the tilt wallpaper behind the home screen. The phone's turn (gyroscope, or the
 * accelerometer when there is none) picks which two pictures cross-fade, and an optional slight
 * shift of the whole picture gives depth. The sensor only runs while the launcher is visible and
 * the feature is on; with it off the view is gone and costs nothing.
 */
class TiltWallpaperView(context: Context) : View(context), SensorEventListener {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint()
    private val dst = RectF()
    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var layers: List<Bitmap> = emptyList()

    /** Degrees of turn for the full change from the first to the last picture. */
    var range = TiltMath.DEFAULT_RANGE.toFloat()

    /** Slight sideways shift with the turn. */
    var parallax = true
        set(value) {
            field = value
            invalidate()
        }

    /** Change pictures as vertical slats that flip one after another, instead of a cross-fade. */
    var slats = true
        set(value) {
            field = value
            invalidate()
        }

    /** Swaps left and right, in case this phone's sensor turns the other way. */
    var inverted = false

    /** 0..1 darkening, used while the drawer or a folder is open. */
    var dim = 0f
        set(value) {
            val v = value.coerceIn(0f, 1f)
            if (field != v) {
                field = v
                invalidate()
            }
        }

    /** Whether the feature is on and there is something to show. */
    val active: Boolean get() = layers.isNotEmpty()

    private var listening = false
    private var angle = 0f
    private var shown = 0f
    private var lastNs = 0L

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Applies the on/off switch and the loaded pictures. */
    fun configure(on: Boolean, pictures: List<Bitmap>) {
        layers = if (on) pictures else emptyList()
        visibility = if (active) VISIBLE else GONE
        if (!active) stop()
        invalidate()
    }

    /** Starts reading the sensor; call from onResume. Safe to call again. */
    fun start() {
        if (!active || listening) return
        val sm = sensors ?: return
        // One picture needs no sensor.
        if (layers.size < 2) return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        usesGyro = sensor.type == Sensor.TYPE_GYROSCOPE
        lastNs = 0L
        listening = try {
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        } catch (e: Throwable) {
            false
        }
    }

    /** Stops reading the sensor; call from onPause. */
    fun stop() {
        if (!listening) return
        sensors?.unregisterListener(this)
        listening = false
    }

    private var usesGyro = true

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        val dt = if (lastNs == 0L) 0f else (event.timestamp - lastNs) / 1_000_000_000f
        lastNs = event.timestamp
        val rot = displayRotation()
        val sign = if (inverted) -1f else 1f
        if (usesGyro) {
            // Rate around the screen's vertical axis, whichever way the phone is held.
            val rate = when (rot) {
                Surface.ROTATION_90 -> event.values[0]
                Surface.ROTATION_180 -> -event.values[1]
                Surface.ROTATION_270 -> -event.values[0]
                else -> event.values[1]
            }
            angle = TiltMath.integrate(angle, rate * sign, dt)
        } else {
            val right = when (rot) {
                Surface.ROTATION_90 -> -event.values[1]
                Surface.ROTATION_180 -> -event.values[0]
                Surface.ROTATION_270 -> event.values[1]
                else -> event.values[0]
            }
            angle = -TiltMath.leanFromGravity(right) * sign
        }
        val next = TiltMath.ease(shown, angle, if (dt > 0f) dt else 0.02f)
        if (abs(next - shown) > 0.01f) {
            shown = next
            postInvalidateOnAnimation()
        }
    }

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int = try {
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
    } catch (e: Throwable) {
        Surface.ROTATION_0
    }

    override fun onDraw(canvas: Canvas) {
        val list = layers
        if (list.isEmpty() || width == 0 || height == 0) return
        val w = TiltMath.weights(shown, list.size, range)
        val margin = if (parallax && list.size > 1) dp(12f) else 0f
        val shift = if (margin > 0f) (-shown / range).coerceIn(-1f, 1f) * margin else 0f

        if (slats && list.size > 1) {
            drawSlats(canvas, list, margin, shift)
            if (dim > 0.001f) {
                dimPaint.color = Color.argb((dim * 0.45f * 255f).toInt(), 0, 0, 0)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
            }
            return
        }
        // The lower of the two neighbours goes down fully opaque, the upper fades over it.
        var base = -1
        for (i in w.indices) {
            if (w[i] <= 0.0005f) continue
            if (base < 0) {
                drawLayer(canvas, list[i], 255, margin, shift)
                base = i
            } else {
                drawLayer(canvas, list[i], (w[i] * 255f + 0.5f).toInt().coerceIn(0, 255), margin, shift)
            }
        }
        if (dim > 0.001f) {
            dimPaint.color = Color.argb((dim * 0.45f * 255f).toInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        }
    }

    /**
     * Between two pictures the screen is cut into vertical slats. Each slat turns like a blind:
     * it narrows to a sliver showing the old picture, then widens again showing the new one, and
     * the slats start one after another from the left. A slat in shadow while it turns reads as glass.
     */
    private fun drawSlats(canvas: Canvas, list: List<Bitmap>, margin: Float, shift: Float) {
        val pos = TiltMath.position(shown, list.size, range)
        val low = pos.toInt().coerceIn(0, list.size - 2)
        val frac = (pos - low).coerceIn(0f, 1f)
        if (frac <= 0.001f) { drawLayer(canvas, list[low], 255, margin, shift); return }
        if (frac >= 0.999f) { drawLayer(canvas, list[low + 1], 255, margin, shift); return }
        val n = SLATS
        val sw = width / n.toFloat()
        for (k in 0 until n) {
            val x0 = k * sw
            val x1 = if (k == n - 1) width.toFloat() else (k + 1) * sw
            val g = TiltMath.slatProgress(frac, k, n)
            if (g <= 0f || g >= 1f) {
                canvas.save()
                canvas.clipRect(x0, 0f, x1, height.toFloat())
                drawLayer(canvas, list[if (g >= 1f) low + 1 else low], 255, margin, shift)
                canvas.restore()
                continue
            }
            val facingNew = g >= 0.5f
            val squeeze = abs(Math.cos(Math.PI * g)).toFloat()
            canvas.save()
            canvas.clipRect(x0, 0f, x1, height.toFloat())
            // Behind the turning slat: the picture it is turning towards (or away from).
            drawLayer(canvas, list[if (facingNew) low else low + 1], 255, margin, shift)
            val cx = (x0 + x1) / 2f
            canvas.save()
            canvas.translate(cx, 0f)
            canvas.scale(squeeze.coerceAtLeast(0.02f), 1f)
            canvas.translate(-cx, 0f)
            drawLayer(canvas, list[if (facingNew) low + 1 else low], 255, margin, shift)
            // The slat darkens as it turns edge-on.
            dimPaint.color = Color.argb(((1f - squeeze) * 0.5f * 255f).toInt(), 0, 0, 0)
            canvas.drawRect(x0, 0f, x1, height.toFloat(), dimPaint)
            canvas.restore()
            canvas.restore()
        }
    }

    private fun drawLayer(canvas: Canvas, b: Bitmap, alpha: Int, margin: Float, shift: Float) {
        // Cover the view (plus the room the shift needs), keeping the picture's shape.
        val vw = width + 2f * margin
        val vh = height.toFloat()
        val scale = max(vw / b.width, vh / b.height)
        val dw = b.width * scale
        val dh = b.height * scale
        val left = (width - dw) / 2f + shift
        val top = (height - dh) / 2f
        dst.set(left, top, left + dw, top + dh)
        paint.alpha = alpha
        canvas.drawBitmap(b, null, dst, paint)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val SLATS = 10
    }
}
