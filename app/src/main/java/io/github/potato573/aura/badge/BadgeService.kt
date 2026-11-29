package io.github.potato573.aura.badge

import android.app.Notification
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Reads which apps have notifications so their icons can show a badge. Ongoing ones (music,
 * downloads, foreground services) and group summaries are skipped, so a badge means
 * "something new". Nothing is stored; counts are rebuilt from what is currently posted.
 */
class BadgeService : NotificationListenerService() {

    override fun onListenerConnected() = rebuild()

    override fun onListenerDisconnected() = Badges.publish(emptyMap(), isConnected = false)

    override fun onNotificationPosted(sbn: StatusBarNotification?) = rebuild()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = rebuild()

    private fun rebuild() {
        val active = try {
            activeNotifications.orEmpty()
        } catch (e: Exception) {
            // The system disconnected us between the callback and this call.
            return
        }
        val um = getSystemService(UserManager::class.java)
        val numbers = HashMap<Pair<String, Long>, MutableList<Int>>()
        for (sbn in active) {
            val n = sbn.notification ?: continue
            if (sbn.isOngoing) continue
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) continue
            if (n.category == Notification.CATEGORY_TRANSPORT || n.category == Notification.CATEGORY_PROGRESS) continue
            val serial = um?.getSerialNumberForUser(sbn.user) ?: 0L
            numbers.getOrPut(sbn.packageName to serial) { ArrayList() } += n.number
        }
        Badges.publish(numbers.mapValues { Badges.countFor(it.value) }, isConnected = true)
    }
}
