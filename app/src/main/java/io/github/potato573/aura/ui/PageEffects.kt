package io.github.potato573.aura.ui

import android.view.View
import io.github.potato573.aura.data.Settings.PageEffect
import kotlin.math.abs

/**
 * Page transition transforms, shared by the home screen and the settings preview.
 *
 * [apply] assumes pages are laid side by side and moved by scrolling: a page [off] pages to
 * the right of the current position is already off by `off * width`. Pages fully off screen
 * are reset so nothing stays transformed. Slide leaves pages untouched. Zoom shrinks and
 * fades, Tilt turns pages like a door, Cube swings them around the shared edge, Fan rotates
 * them from below like a hand of cards. Flip, Depth and Fade stack the pages in place
 * instead of sliding: Flip turns the page over, Depth raises the next page from behind,
 * Fade cross-fades.
 */
object PageEffects {

    fun isStacked(e: PageEffect) = e == PageEffect.FLIP || e == PageEffect.DEPTH || e == PageEffect.FADE

    fun apply(c: View, off: Float, w: Float, h: Float, e: PageEffect) {
        val a = abs(off)
        val stacked = isStacked(e)
        reset(c)
        if (e == PageEffect.SLIDE || (stacked && a >= 1f) || (!stacked && a > 1.2f)) return
        val t = a.coerceIn(0f, 1f)
        c.cameraDistance = w * 8f
        when (e) {
            PageEffect.ZOOM -> {
                val s = 1f - 0.16f * t
                c.pivotX = w / 2f
                c.pivotY = h / 2f
                c.scaleX = s
                c.scaleY = s
                c.alpha = 1f - 0.75f * t
            }
            PageEffect.TILT -> {
                c.pivotX = if (off > 0) 0f else w
                c.pivotY = h / 2f
                c.rotationY = -off * 28f
                c.alpha = 1f - 0.5f * t
            }
            PageEffect.CUBE -> {
                c.pivotX = if (off > 0) 0f else w
                c.pivotY = h / 2f
                c.rotationY = -off * 90f
                c.alpha = 1f - 0.35f * t
            }
            PageEffect.FAN -> {
                c.pivotX = w / 2f
                c.pivotY = h * 1.15f
                c.rotation = off * 14f
                c.alpha = 1f - 0.45f * t
            }
            PageEffect.FLIP -> {
                c.translationX = -off * w
                c.pivotX = w / 2f
                c.pivotY = h / 2f
                c.rotationY = off * 180f
                if (a >= 0.5f) c.visibility = View.INVISIBLE
            }
            PageEffect.DEPTH -> if (off > 0f) {
                val s = 0.75f + 0.25f * (1f - t)
                c.translationX = -off * w
                c.pivotX = w / 2f
                c.pivotY = h / 2f
                c.scaleX = s
                c.scaleY = s
                c.alpha = 1f - t
                if (c.alpha < 0.02f) c.visibility = View.INVISIBLE
            } else {
                c.translationZ = 1f
            }
            PageEffect.FADE -> {
                c.translationX = -off * w
                c.alpha = 1f - t
                if (c.alpha < 0.02f) c.visibility = View.INVISIBLE
            }
            PageEffect.SLIDE -> Unit
        }
    }

    fun reset(c: View) {
        if (c.scaleX != 1f) c.scaleX = 1f
        if (c.scaleY != 1f) c.scaleY = 1f
        if (c.alpha != 1f) c.alpha = 1f
        if (c.rotationY != 0f) c.rotationY = 0f
        if (c.rotation != 0f) c.rotation = 0f
        if (c.translationX != 0f) c.translationX = 0f
        if (c.translationZ != 0f) c.translationZ = 0f
        if (c.visibility != View.VISIBLE) c.visibility = View.VISIBLE
    }
}
