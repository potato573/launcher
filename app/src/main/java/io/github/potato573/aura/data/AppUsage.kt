package io.github.potato573.aura.data

import android.content.Context
import io.github.potato573.aura.model.ComponentKey
import kotlin.math.exp

/**
 * Counts how often each app is opened from AURA, on this phone only, to suggest the ones
 * used most lately. Older launches count less (a week halves them), so habits can change.
 */
class AppUsage(context: Context) {

    private val sp = context.getSharedPreferences("usage", Context.MODE_PRIVATE)

    private fun id(k: ComponentKey) = k.packageName + "/" + k.className + "#" + k.userSerial

    fun recordLaunch(key: ComponentKey, now: Long = System.currentTimeMillis()) {
        val (score, last) = read(id(key))
        sp.edit().putString(id(key), "${decayed(score, last, now) + 1.0}|$now").apply()
    }

    fun forget(key: ComponentKey) = sp.edit().remove(id(key)).apply()

    /** The [max] apps with the highest score among [apps]; empty until something was opened. */
    fun <T> top(apps: List<T>, keyOf: (T) -> ComponentKey, max: Int, now: Long = System.currentTimeMillis()): List<T> =
        apps.mapNotNull { a ->
            val (s, last) = read(id(keyOf(a)))
            val v = decayed(s, last, now)
            if (v > 0.05) a to v else null
        }.sortedByDescending { it.second }.take(max).map { it.first }

    private fun read(id: String): Pair<Double, Long> {
        val raw = sp.getString(id, null) ?: return 0.0 to 0L
        val parts = raw.split('|')
        return (parts.getOrNull(0)?.toDoubleOrNull() ?: 0.0) to (parts.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    companion object {
        private const val HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000

        fun decayed(score: Double, last: Long, now: Long): Double {
            if (score <= 0.0 || last <= 0L) return 0.0
            val age = (now - last).coerceAtLeast(0L).toDouble()
            return score * exp(-age * Math.log(2.0) / HALF_LIFE_MS)
        }
    }
}
