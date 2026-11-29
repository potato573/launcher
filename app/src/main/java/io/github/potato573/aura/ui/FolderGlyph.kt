package io.github.potato573.aura.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import io.github.potato573.aura.model.FolderLook

/**
 * Draws a closed folder (background + up to four mini icons) inside [box]. Shared by the home
 * icons and the look picker, so what the picker shows is exactly what lands on the home.
 */
object FolderGlyph {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val face = RectF()
    private val grid = RectF()
    private val cellR = RectF()
    private val src = android.graphics.Rect()

    /**
     * A folder that is a 2x2 tile on the home: [xxl] shows nine apps in a 3x3 grid, otherwise
     * three big apps and a small cluster of the next ones in the fourth place.
     */
    fun drawBig(canvas: Canvas, xxl: Boolean, box: RectF, tileColor: Int, placeholder: Int, bitmaps: List<Bitmap?>) {
        val side = minOf(box.width(), box.height())
        fill.color = tileColor
        canvas.drawRoundRect(box, side * 0.2f, side * 0.2f, fill)
        val pad = side * 0.09f
        val gap = side * 0.04f
        fun put(bmp: Bitmap?, l: Float, t: Float, s: Float) {
            cellR.set(l, t, l + s, t + s)
            if (bmp != null) {
                src.set(0, 0, bmp.width, bmp.height)
                canvas.drawBitmap(bmp, src, cellR, bmpPaint)
            } else {
                fill.color = placeholder
                canvas.drawCircle(cellR.centerX(), cellR.centerY(), s * 0.42f, fill)
            }
        }
        val l0 = box.left + (box.width() - side) / 2f + pad
        val t0 = box.top + (box.height() - side) / 2f + pad
        if (xxl) {
            val cell = (side - 2 * pad - 2 * gap) / 3f
            for (i in 0 until bitmaps.size.coerceAtMost(9)) put(bitmaps[i], l0 + (i % 3) * (cell + gap), t0 + (i / 3) * (cell + gap), cell)
        } else {
            val cell = (side - 2 * pad - gap) / 2f
            val slots = listOf(0 to 0, 1 to 0, 0 to 1)
            for (i in 0 until bitmaps.size.coerceAtMost(3)) put(bitmaps[i], l0 + slots[i].first * (cell + gap), t0 + slots[i].second * (cell + gap), cell)
            val mini = (cell - gap) / 2f
            val ml = l0 + cell + gap
            val mt = t0 + cell + gap
            for (j in 0 until (bitmaps.size - 3).coerceIn(0, 4)) put(bitmaps[3 + j], ml + (j % 2) * (mini + gap), mt + (j / 2) * (mini + gap), mini)
        }
    }

    fun draw(canvas: Canvas, look: FolderLook, box: RectF, corner: Float, tileColor: Int, placeholder: Int, bitmaps: List<Bitmap?>, count: Int = bitmaps.size) {
        val size = box.width()
        fill.color = tileColor
        var pad = 0.14f
        var gap = 0.07f
        face.set(box)
        when (look) {
            FolderLook.TILE -> canvas.drawRoundRect(face, size * corner, size * corner, fill)
            FolderLook.CIRCLE -> {
                canvas.drawCircle(box.centerX(), box.centerY(), size / 2f, fill)
                pad = 0.21f
            }
            FolderLook.OUTLINE -> {
                fill.color = (tileColor and 0x00FFFFFF) or 0x14000000
                canvas.drawRoundRect(face, size * corner, size * corner, fill)
                stroke.strokeWidth = size * 0.035f
                stroke.color = 0xB3FFFFFF.toInt()
                face.inset(stroke.strokeWidth / 2f, stroke.strokeWidth / 2f)
                canvas.drawRoundRect(face, size * corner, size * corner, stroke)
            }
            FolderLook.BARE -> {
                pad = 0.02f
                gap = 0.08f
            }
            FolderLook.STACK -> {
                val main = size * 0.86f
                val dx = (size - main) / 2f
                for (i in 2 downTo 1) {
                    val s = main - i * size * 0.07f
                    val left = box.left + (size - s) / 2f
                    val top = box.bottom - main - i * size * 0.07f * 0.9f + (main - main)
                    face.set(left, top.coerceAtLeast(box.top), left + s, top.coerceAtLeast(box.top) + s)
                    fill.color = (tileColor and 0x00FFFFFF) or (if (i == 1) 0x30000000 else 0x1C000000)
                    canvas.drawRoundRect(face, s * corner, s * corner, fill)
                }
                fill.color = tileColor
                face.set(box.left + dx, box.bottom - main, box.right - dx, box.bottom)
                canvas.drawRoundRect(face, main * corner, main * corner, fill)
            }
        }
        // The mini icons live inside the main face (the stack's front tile, otherwise the box).
        val area = if (look == FolderLook.STACK) face else box
        val p = area.width() * pad
        val g = area.width() * gap
        val cell = (area.width() - 2 * p - g) / 2f
        grid.set(area.left + p, area.top + p, area.right - p, area.bottom - p)
        for (i in 0 until count.coerceAtMost(4)) {
            val cx = grid.left + (i % 2) * (cell + g)
            val cy = grid.top + (i / 2) * (cell + g)
            cellR.set(cx, cy, cx + cell, cy + cell)
            val bmp = bitmaps.getOrNull(i)
            if (bmp != null) {
                src.set(0, 0, bmp.width, bmp.height)
                canvas.drawBitmap(bmp, src, cellR, bmpPaint)
            } else {
                fill.color = placeholder
                canvas.drawCircle(cellR.centerX(), cellR.centerY(), cell * 0.42f, fill)
            }
        }
    }
}
