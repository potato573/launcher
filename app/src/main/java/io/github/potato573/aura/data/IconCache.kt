package io.github.potato573.aura.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import io.github.potato573.aura.icons.IconCustomizations
import io.github.potato573.aura.icons.IconPack
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.IconShape
import io.github.potato573.aura.model.IconTheme
import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Shader

/**
 * Renders app icons once into bitmaps at the exact on-screen size and keeps them in an LRU
 * cache. Drawing a cached bitmap is far cheaper than drawing an AdaptiveIconDrawable
 * (layered, path-clipped) every frame, which is what keeps scrolling and the drawer
 * animation smooth on entry-level GPUs. Bitmaps are converted to HARDWARE bitmaps, so
 * their pixels live in graphics memory instead of the Java heap.
 *
 * Each icon goes through, in order: the user's own choice for that app, the selected icon
 * pack, themed (monochrome) rendering, and finally the system icon cut to [IconConfig.shape].
 */
class IconCache(context: Context, private val worker: Handler, private val customs: IconCustomizations) {

    /** Everything that changes how icons look. A different value clears the cache. */
    data class IconConfig(
        val shape: IconShape = IconShape.DEFAULT,
        val pack: String? = null,
        val themed: Boolean = false,
        /** Games are drawn exactly as their developer made them. */
        val keepGames: Boolean = true,
        val customColor: Int = Settings.DEFAULT_ICON_CUSTOM,
        /** Colour set id from [IconTheme]; [accentTint] is used for [IconTheme.ACCENT]. */
        val tint: String = IconTheme.ACCENT,
        val accentTint: IconTheme.Tint = IconTheme.fromAccent(Settings.DEFAULT_ICON_CUSTOM, false),
    ) {
        fun tintFor(key: String): IconTheme.Tint = when (tint) {
            IconTheme.ACCENT -> accentTint
            IconTheme.MULTI -> IconTheme.multiFor(key)
            IconTheme.CUSTOM -> IconTheme.custom(customColor)
            else -> IconTheme.preset(tint) ?: accentTint
        }
    }

    private val appContext = context.applicationContext
    private val density = context.resources.displayMetrics.densityDpi
    private val main = Handler(Looper.getMainLooper())

    /** Icon edge length in pixels; changing it clears the cache. Main thread only. */
    var sizePx: Int = 0
        private set

    var config = IconConfig()
        private set

    private val cache = object : LruCache<ComponentKey, Bitmap>(cacheBytes()) {
        override fun sizeOf(key: ComponentKey, value: Bitmap): Int = value.width * value.height * 4
    }
    private val inFlight = HashMap<ComponentKey, MutableList<(Bitmap) -> Unit>>()
    private var generation = 0
    private val packs = HashMap<String, IconPack?>()

    private fun cacheBytes(): Int {
        val max = Runtime.getRuntime().maxMemory()
        return (max / 8).coerceAtMost(32L * 1024 * 1024).toInt()
    }

    fun setSize(px: Int) {
        if (px == sizePx || px <= 0) return
        sizePx = px
        clear()
    }

    /** Returns true if the look changed (callers then rebind their icons). */
    fun setConfig(c: IconConfig): Boolean {
        if (c == config) return false
        config = c
        clear()
        return true
    }

    private fun clear() {
        generation++
        cache.evictAll()
        inFlight.clear()
    }

    fun peek(key: ComponentKey): Bitmap? = cache.get(key)

    /**
     * Returns the cached bitmap immediately, or null and delivers it later on the main thread.
     * Concurrent requests for the same icon share one load.
     */
    fun get(app: AppEntry, onLoaded: (Bitmap) -> Unit): Bitmap? {
        cache.get(app.key)?.let { return it }
        val waiting = inFlight[app.key]
        if (waiting != null) {
            waiting += onLoaded
            return null
        }
        inFlight[app.key] = mutableListOf(onLoaded)
        val size = sizePx
        val gen = generation
        val cfg = config
        worker.post {
            val bmp = render(app, size, cfg)
            main.post {
                if (gen != generation) return@post
                val callbacks = inFlight.remove(app.key) ?: return@post
                if (bmp != null) {
                    cache.put(app.key, bmp)
                    callbacks.forEach { it(bmp) }
                }
            }
        }
        return null
    }

    /**
     * Renders icons with a config that is not (yet) the active one, for previews. Results
     * are not cached and arrive on the main thread in the order of [apps].
     */
    fun preview(apps: List<AppEntry>, cfg: IconConfig, size: Int, onDone: (List<Bitmap?>) -> Unit) {
        worker.post {
            val out = apps.map { render(it, size, cfg, useCustom = false) }
            main.post { onDone(out) }
        }
    }

    /** Renders one drawable of a pack (for the icon picker), off the main thread. */
    fun packIcon(pack: String, drawable: String, size: Int, onDone: (Bitmap?) -> Unit) {
        worker.post {
            val d = refDrawable(IconCustomizations.IconRef(pack, drawable))
            val bmp = d?.let { toBitmap(size) { c -> drawPlain(it, c, size) } }
            main.post { onDone(bmp) }
        }
    }

    /** The drawable behind a saved choice: a gallery photo, or a drawable of an icon pack. Worker thread. */
    private fun refDrawable(ref: IconCustomizations.IconRef): Drawable? {
        if (ref.pack == IconCustomizations.PHOTO) {
            val f = java.io.File(customs.photoDir(), ref.drawable)
            val b = if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path) else null
            return b?.let { BitmapDrawable(appContext.resources, it) }
        }
        return packFor(ref.pack)?.drawable(ref.drawable, density)
    }

    /** Warms the cache in the background, most important apps first. */
    fun preload(apps: List<AppEntry>) {
        for (app in apps) if (cache.get(app.key) == null && app.key !in inFlight) get(app) {}
    }

    fun invalidate(keys: Collection<ComponentKey>) {
        keys.forEach { cache.remove(it) }
    }

    fun loadDrawable(app: AppEntry): Drawable? = try {
        app.info.getBadgedIcon(density)
    } catch (e: Exception) {
        null
    }

    /** Icon pack by package, parsed once. Worker thread. */
    fun packFor(pkg: String): IconPack? = synchronized(packs) {
        packs.getOrPut(pkg) {
            try {
                appContext.packageManager.getApplicationInfo(pkg, 0)
                IconPack(pkg, pkg, appContext)
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Drops parsed packs (one was installed, updated or removed). */
    fun forgetPacks() = synchronized(packs) { packs.clear() }

    // ---- Rendering (worker thread) ---------------------------------------------------

    private fun render(app: AppEntry, size: Int, cfg: IconConfig, useCustom: Boolean = true): Bitmap? {
        if (size <= 0) return null
        return try {
            var packIcon: Drawable? = null
            if (useCustom) customs.icon(app.key)?.let { ref -> packIcon = refDrawable(ref) }
            val pack = cfg.pack?.let { packFor(it) }
            if (packIcon == null && pack != null) {
                pack.filter.drawableFor(app.component.packageName, app.component.className)
                    ?.let { packIcon = pack.drawable(it, density) }
            }
            val game = cfg.keepGames && isGame(app)
            if (game && packIcon == null) {
                // Games keep their own artwork. Only an icon the person picked by hand overrides this.
                val own = app.info.getIcon(density) ?: return null
                val plain = toBitmap(size) { drawPlain(own, it, size) }
                val withBadge = if (app.isWorkProfile) badge(plain, app, size) else plain
                return withBadge.copy(Bitmap.Config.HARDWARE, false)?.also { withBadge.recycle() } ?: withBadge
            }
            val bmp = toBitmap(size) { c ->
                val fromPack = packIcon
                if (fromPack != null) {
                    drawPlain(fromPack, c, size)
                } else {
                    val sys = app.info.getIcon(density) ?: return null
                    when {
                        pack != null && pack.filter.hasFallback -> drawPackFallback(pack, app, sys, c, size, cfg.shape)
                        cfg.themed && Build.VERSION.SDK_INT >= 33 && sys is AdaptiveIconDrawable && sys.monochrome != null ->
                            drawThemed(sys, c, size, cfg.shape, cfg.tintFor(app.component.packageName))
                        cfg.themed -> drawThemedFallback(sys, c, size, cfg.shape, cfg.tintFor(app.component.packageName))
                        else -> drawShaped(sys, c, size, cfg.shape)
                    }
                }
            }
            val badged = if (app.isWorkProfile) badge(bmp, app, size) else bmp
            badged.copy(Bitmap.Config.HARDWARE, false)?.also { badged.recycle() } ?: badged
        } catch (e: Exception) {
            Log.w("AuraIcons", "Icon for ${app.key} failed", e)
            null
        }
    }

    private fun isGame(app: AppEntry): Boolean {
        val ai = app.info.applicationInfo
        @Suppress("DEPRECATION")
        return (Build.VERSION.SDK_INT >= 26 && ai.category == android.content.pm.ApplicationInfo.CATEGORY_GAME) ||
            (ai.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0
    }

    private inline fun toBitmap(size: Int, draw: (Canvas) -> Unit): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp))
        return bmp
    }

    private fun shapePath(size: Int, shape: IconShape): Path {
        val r = shape.radius(size.toFloat())
        return Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), r, r, Path.Direction.CW) }
    }

    private fun drawPlain(d: Drawable, c: Canvas, size: Int) {
        d.setBounds(0, 0, size, size)
        d.draw(c)
    }

    /** Adaptive layers are 1.5x the visible icon; this puts the visible part in [0, size]. */
    private fun drawLayer(d: Drawable?, c: Canvas, size: Int) {
        d ?: return
        val extra = size / 4
        d.setBounds(-extra, -extra, size + extra, size + extra)
        d.draw(c)
    }

    private fun drawShaped(d: Drawable, c: Canvas, size: Int, shape: IconShape) {
        if (shape == IconShape.SYSTEM) {
            drawPlain(d, c, size)
            return
        }
        val path = shapePath(size, shape)
        if (d is AdaptiveIconDrawable) {
            c.save()
            c.clipPath(path)
            drawLayer(d.background, c, size)
            drawLayer(d.foreground, c, size)
            c.restore()
            return
        }
        // Legacy icon. Full-bleed artwork (a square or circle that reaches the edges) is cut
        // to the shape; a small icon with empty margins sits on a light plate instead, so it
        // still matches the others.
        val raw = toBitmap(size) { drawPlain(d, it, size) }
        val padded = hasEmptyMargins(raw)
        c.save()
        c.clipPath(path)
        if (padded) {
            c.drawColor(PLATE)
            val inset = (size * 0.14f).toInt()
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            c.drawBitmap(raw, null, android.graphics.Rect(inset, inset, size - inset, size - inset), p)
        } else {
            c.drawBitmap(raw, 0f, 0f, null)
        }
        c.restore()
        raw.recycle()
    }

    /** True when the middle of every edge is see-through, i.e. the art does not fill the tile. */
    private fun hasEmptyMargins(b: Bitmap): Boolean {
        val s = b.width
        val m = (s * 0.03f).toInt().coerceAtLeast(1)
        val mid = s / 2
        val points = listOf(mid to m, mid to s - 1 - m, m to mid, s - 1 - m to mid)
        return points.count { (x, y) -> Color.alpha(b.getPixel(x, y)) < 40 } >= 3
    }

    private fun drawThemed(d: AdaptiveIconDrawable, c: Canvas, size: Int, shape: IconShape, tint: IconTheme.Tint) {
        if (Build.VERSION.SDK_INT < 33) return
        val mono = d.monochrome?.mutate() ?: return
        val glyph = toBitmap(size) { drawLayer(mono, it, size) }
        val px = IntArray(size * size).also { glyph.getPixels(it, 0, size, 0, 0, size, size) }
        glyph.recycle()
        drawTile(c, size, shape, tint, IntArray(px.size) { Color.alpha(px[it]) })
    }

    /**
     * The themed tile: a soft top-to-bottom gradient, a faint light sheen on the upper half,
     * and the glyph with a small shadow so it sits on the tile instead of being printed on it.
     */
    private fun drawTile(c: Canvas, size: Int, shape: IconShape, tint: IconTheme.Tint, mask: IntArray?, art: Bitmap? = null) {
        val s = if (shape == IconShape.SYSTEM) IconShape.DEFAULT else shape
        val path = shapePath(size, s)
        c.save()
        c.clipPath(path)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, size.toFloat(), tint.top, tint.bottom, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, size * 0.55f, 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, size.toFloat(), size * 0.55f, sheen)
        if (mask != null) {
            val rgb = tint.glyph and 0x00FFFFFF
            val glyph = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            glyph.setPixels(IntArray(mask.size) { (mask[it].coerceIn(0, 255) shl 24) or rgb }, 0, size, 0, 0, size, size)
            val off = IntArray(2)
            val shadow = glyph.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(size * 0.03f + 1f, BlurMaskFilter.Blur.NORMAL) }, off)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x30000000 }
            c.drawBitmap(shadow, off[0].toFloat(), off[1] + size * 0.02f, sp)
            shadow.recycle()
            c.drawBitmap(glyph, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            glyph.recycle()
        } else if (art != null) {
            // Last resort: the original artwork, smaller, framed by the themed tile.
            val inset = (size * 0.2f).toInt()
            c.drawBitmap(art, null, android.graphics.Rect(inset, inset, size - inset, size - inset), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        c.restore()
    }

    /**
     * Apps without a monochrome layer (most Xiaomi system apps, TikTok, ...) get the same
     * look anyway: the glyph is separated from the original artwork and redrawn in the theme
     * color on a plain tile. Works from the adaptive foreground when it is a glyph on empty
     * space, from the icon's own transparency when it has margins, and otherwise from how
     * much each pixel differs from the icon's background color.
     */
    private fun drawThemedFallback(d: Drawable, c: Canvas, size: Int, shape: IconShape, tint: IconTheme.Tint) {
        val n = size * size
        var mask: IntArray? = null
        if (d is AdaptiveIconDrawable) {
            val fg = toBitmap(size) { drawLayer(d.foreground, it, size) }
            val fp = IntArray(n).also { fg.getPixels(it, 0, size, 0, 0, size, size) }
            fg.recycle()
            if (coverage(fp) < 0.6f) mask = IntArray(n) { Color.alpha(fp[it]) }.takeIf { usable(it) }
        }
        val whole = toBitmap(size) { cv ->
            if (d is AdaptiveIconDrawable) {
                drawLayer(d.background, cv, size)
                drawLayer(d.foreground, cv, size)
            } else {
                drawPlain(d, cv, size)
            }
        }
        if (mask == null) {
            val px = IntArray(n).also { whole.getPixels(it, 0, size, 0, 0, size, size) }
            if (coverage(px) < 0.8f) mask = IntArray(n) { Color.alpha(px[it]) }.takeIf { usable(it) }
            if (mask == null) mask = colourMask(px, size).takeIf { usable(it) }
            if (mask == null) mask = lumaMask(px).takeIf { usable(it) }
        }
        drawTile(c, size, shape, tint, mask, art = if (mask == null) whole else null)
        whole.recycle()
    }

    /** A glyph mask is usable when it is neither almost empty nor almost the whole tile. */
    private fun usable(mask: IntArray): Boolean {
        val f = mask.count { it > 100 }.toFloat() / mask.size
        return f in 0.025f..0.62f
    }

    /** Pixels that differ from the background colour (sampled near the corners). */
    private fun colourMask(px: IntArray, size: Int): IntArray {
        val ref = cornerColor(px, size)
        return IntArray(px.size) { i ->
            val p = px[i]
            val diff = maxOf(
                Math.abs(Color.red(p) - Color.red(ref)),
                Math.abs(Color.green(p) - Color.green(ref)),
                Math.abs(Color.blue(p) - Color.blue(ref)),
            )
            ((diff - 24) * 255 / 96).coerceIn(0, 255) * Color.alpha(p) / 255
        }
    }

    /** Pixels clearly lighter or darker than the icon on average, whichever is the minority. */
    private fun lumaMask(px: IntArray): IntArray {
        fun luma(p: Int) = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
        val opaque = px.filter { Color.alpha(it) > 200 }
        if (opaque.isEmpty()) return IntArray(px.size)
        val mean = opaque.sumOf { luma(it) } / opaque.size
        val lighter = opaque.count { luma(it) > mean + 30 }
        val darker = opaque.count { luma(it) < mean - 30 }
        val wantLight = lighter in 1..darker || darker == 0
        return IntArray(px.size) { i ->
            val p = px[i]
            val d = if (wantLight) luma(p) - mean else mean - luma(p)
            ((d - 20) * 255 / 60).coerceIn(0, 255) * Color.alpha(p) / 255
        }
    }

    private fun coverage(px: IntArray): Float = px.count { Color.alpha(it) > 40 }.toFloat() / px.size

    /** Average of the opaque pixels near the four corners: the icon's background color. */
    private fun cornerColor(px: IntArray, size: Int): Int {
        val m = (size * 0.1f).toInt().coerceIn(1, size / 2 - 1)
        var r = 0; var g = 0; var b = 0; var k = 0
        for (pt in listOf(m to m, size - 1 - m to m, m to size - 1 - m, size - 1 - m to size - 1 - m)) {
            val p = px[pt.second * size + pt.first]
            if (Color.alpha(p) > 200) {
                r += Color.red(p); g += Color.green(p); b += Color.blue(p); k++
            }
        }
        return if (k == 0) Color.BLACK else Color.rgb(r / k, g / k, b / k)
    }

    /** Pack has no icon for this app: system icon, scaled, masked and framed by the pack. */
    private fun drawPackFallback(pack: IconPack, app: AppEntry, sys: Drawable, c: Canvas, size: Int, shape: IconShape) {
        val f = pack.filter
        f.backFor(app.key.serialize())?.let { pack.drawable(it, density) }?.let { drawPlain(it, c, size) }
        val inner = toBitmap(size) { ic ->
            val s = (size * f.scale).toInt().coerceIn(1, size)
            val off = (size - s) / 2
            ic.save()
            ic.translate(off.toFloat(), off.toFloat())
            drawShaped(sys, ic, s, if (shape == IconShape.SYSTEM) IconShape.SYSTEM else shape)
            ic.restore()
            val mask = f.mask?.let { pack.drawable(it, density) }
            if (mask != null) {
                val mb = toBitmap(size) { drawPlain(mask, it, size) }
                ic.drawBitmap(mb, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
                mb.recycle()
            }
        }
        c.drawBitmap(inner, 0f, 0f, null)
        inner.recycle()
        f.front?.let { pack.drawable(it, density) }?.let { drawPlain(it, c, size) }
    }

    private fun badge(bmp: Bitmap, app: AppEntry, size: Int): Bitmap = try {
        val badged = appContext.packageManager.getUserBadgedIcon(BitmapDrawable(appContext.resources, bmp), app.user)
        if (badged is BitmapDrawable && badged.bitmap === bmp) {
            bmp
        } else {
            toBitmap(size) { drawPlain(badged, it, size) }.also { bmp.recycle() }
        }
    } catch (e: Exception) {
        bmp
    }

    private companion object {
        const val PLATE = 0xFFF4F5F7.toInt()
    }
}
