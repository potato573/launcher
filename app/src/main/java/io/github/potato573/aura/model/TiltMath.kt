package io.github.potato573.aura.model

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.exp

/**
 * Pure maths behind the tilt wallpaper (no Android types, so it is unit tested on the JVM).
 *
 * The phone's angle is a number in degrees: 0 = the position it is held in now, negative = turned
 * one way, positive = the other. The wallpaper has 1..[MAX_LAYERS] pictures of the same scene
 * (for example spring / autumn / winter); the angle picks which two of them blend.
 */
object TiltMath {

    const val MAX_LAYERS = 4
    const val MIN_RANGE = 10
    const val MAX_RANGE = 60
    const val DEFAULT_RANGE = 30

    /**
     * How much of each layer shows for [angle]. Layers sit evenly from -[range] to +[range];
     * between two neighbours the weights cross-fade linearly. The result always sums to 1,
     * so a layer is never see-through and the picture behind never shows.
     */
    fun weights(angle: Float, count: Int, range: Float): FloatArray {
        if (count <= 0) return FloatArray(0)
        if (count == 1) return floatArrayOf(1f)
        val r = range.coerceAtLeast(1f)
        // 0 .. count-1, where layer i is "centred" on position i.
        val pos = ((angle.coerceIn(-r, r) + r) / (2f * r)) * (count - 1)
        val low = pos.toInt().coerceIn(0, count - 2)
        val frac = (pos - low).coerceIn(0f, 1f)
        val w = FloatArray(count)
        w[low] = 1f - frac
        w[low + 1] = frac
        return w
    }

    /** Where [angle] sits among [count] pictures as one number: 0 = the first, count-1 = the last (blends in between). */
    fun position(angle: Float, count: Int, range: Float): Float {
        if (count <= 1) return 0f
        val r = range.coerceAtLeast(1f)
        return ((angle.coerceIn(-r, r) + r) / (2f * r)) * (count - 1)
    }

    /**
     * Progress of one vertical slat, 0..1, while the picture changes by [frac] (0..1) overall.
     * Slats start one after another from the left ([spread] is how far apart they start).
     */
    fun slatProgress(frac: Float, index: Int, slats: Int, spread: Float = 0.6f): Float {
        val k = if (slats <= 1) 0f else index / (slats - 1).toFloat()
        return (frac * (1f + spread) - k * spread).coerceIn(0f, 1f)
    }

    /**
     * Next angle after a gyroscope reading. [rate] is rotation speed in rad/s around the
     * phone's long axis, [dt] seconds since the last reading. The angle slowly returns to 0
     * (time constant [leak]) so drift never builds up and the picture re-centres when the phone
     * is held still in a new position.
     */
    fun integrate(angle: Float, rate: Float, dt: Float, leak: Float = LEAK_SECONDS): Float {
        if (dt <= 0f || dt > 0.5f) return angle // first reading or a gap: do not jump
        val deg = Math.toDegrees(rate.toDouble()).toFloat() * dt
        val decayed = angle * exp(-dt / leak)
        return (decayed + deg).coerceIn(-ANGLE_LIMIT, ANGLE_LIMIT)
    }

    /** Fallback without a gyroscope: sideways lean from gravity ([ax] in m/s²), in degrees. */
    fun leanFromGravity(ax: Float, gravity: Float = 9.81f): Float {
        val s = (ax / gravity).coerceIn(-1f, 1f)
        return Math.toDegrees(asin(s.toDouble())).toFloat()
    }

    /** Eases [current] towards [target]; frame-rate independent. [tau] is the settle time in seconds. */
    fun ease(current: Float, target: Float, dt: Float, tau: Float = EASE_SECONDS): Float {
        if (abs(target - current) < 0.001f) return target
        val k = 1f - exp(-dt.coerceIn(0f, 0.25f) / tau)
        return current + (target - current) * k
    }

    const val LEAK_SECONDS = 6f
    const val EASE_SECONDS = 0.09f
    const val ANGLE_LIMIT = 90f
}
