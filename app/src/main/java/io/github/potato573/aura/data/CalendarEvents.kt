package io.github.potato573.aura.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.util.Calendar

/**
 * Reads the phone's calendar events (only after the person allowed calendar access).
 * Call from a worker thread; every failure yields an empty result.
 */
object CalendarEvents {

    data class Event(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean)

    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Events overlapping [from, to), earliest first. */
    fun between(context: Context, from: Long, to: Long, limit: Int = 200): List<Event> {
        if (!allowed(context)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val out = ArrayList<Event>()
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                ),
                "${CalendarContract.Instances.VISIBLE} = 1",
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out += Event(c.getLong(0), c.getString(1).orEmpty().ifBlank { "(…)" }, c.getLong(2), c.getLong(3), c.getInt(4) == 1)
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }
        return out
    }

    /** Days of the current month (1..31) that have at least one event. */
    fun daysThisMonth(context: Context): Set<Int> {
        val start = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val end = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        val month = start.get(Calendar.MONTH)
        val days = HashSet<Int>()
        for (e in between(context, start.timeInMillis, end.timeInMillis, 500)) {
            // All-day events are stored in UTC midnight; read them in UTC so they land on their own day.
            val c = if (e.allDay) Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")) else Calendar.getInstance()
            c.timeInMillis = e.begin
            if (c.get(Calendar.MONTH) == month) days += c.get(Calendar.DAY_OF_MONTH)
        }
        return days
    }

    /** Upcoming events from now for [days] days. */
    fun upcoming(context: Context, days: Int = 14, limit: Int = 6): List<Event> {
        val now = System.currentTimeMillis()
        return between(context, now - 60 * 60 * 1000L, now + days * 24L * 60 * 60 * 1000, 60)
            .filter { it.end > now }
            .take(limit)
    }
}
