package io.github.potato573.aura.badge

import android.os.Handler
import android.os.Looper

/**
 * Unread counts per app, filled by [BadgeService]. Only package names and numbers are kept,
 * in memory, never the content of a notification. Main thread only.
 */
object Badges {

    /** (package, user serial) -> count. A count of 0 never appears. */
    private var counts: Map<Pair<String, Long>, Int> = emptyMap()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** True while the system is connected to our listener (access granted and running). */
    var connected = false
        private set

    fun count(pkg: String, serial: Long): Int = counts[pkg to serial] ?: 0

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    internal fun publish(next: Map<Pair<String, Long>, Int>, isConnected: Boolean) {
        main.post {
            if (next == counts && isConnected == connected) return@post
            counts = next
            connected = isConnected
            listeners.toList().forEach { it() }
        }
    }

    /** Pure counting rule, shared with the tests. */
    fun countFor(numbers: List<Int>): Int = numbers.sumOf { if (it > 0) it else 1 }.coerceAtMost(999)
}
