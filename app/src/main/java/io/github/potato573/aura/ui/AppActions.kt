package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.util.Log
import android.view.View
import android.widget.Toast
import io.github.potato573.aura.R
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.search.WebSearch

/** Everything that leaves the launcher: starting apps, shortcuts and system screens. */
class AppActions(private val activity: Activity) {

    private val launcherApps = activity.getSystemService(LauncherApps::class.java)!!

    /**
     * Starts [app] with a plain, short fade-in: no zoom out of the icon and no shrinking home
     * screen. Some ROMs replace this with their own system animation.
     * Returns false on failure.
     */
    @Suppress("UNUSED_PARAMETER")
    fun launch(app: AppEntry, from: View?): Boolean {
        val opts = ActivityOptions.makeCustomAnimation(activity, R.anim.launch_in, R.anim.launch_hold)
        return try {
            // No source bounds either: some systems build a zoom from them.
            launcherApps.startMainActivity(app.component, app.user, null, opts.toBundle())
            true
        } catch (e: Exception) {
            // ActivityNotFoundException or SecurityException: the app was removed/disabled
            // between listing and tapping, or the activity is not exported.
            Log.w(TAG, "Cannot launch ${app.key}", e)
            Toast.makeText(activity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun openAppInfo(app: AppEntry) = guard {
        launcherApps.startAppDetailsActivity(app.component, app.user, null, null)
    }

    fun canUninstall(app: AppEntry): Boolean {
        val flags = app.info.applicationInfo.flags
        return flags and ApplicationInfo.FLAG_SYSTEM == 0 || flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
    }

    fun uninstall(app: AppEntry) = guard {
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", app.component.packageName, null))
            .putExtra(Intent.EXTRA_USER, app.user)
            .putExtra(Intent.EXTRA_RETURN_RESULT, true)
        // The result tells the launcher whether the person confirmed or cancelled.
        activity.startActivityForResult(intent, REQUEST_UNINSTALL)
    }

    /** Dynamic and manifest shortcuts; only available while AURA is the default launcher. */
    fun shortcuts(app: AppEntry): List<ShortcutInfo> {
        return try {
            if (!launcherApps.hasShortcutHostPermission()) return emptyList()
            val q = LauncherApps.ShortcutQuery()
                .setPackage(app.component.packageName)
                .setActivity(app.component)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
            launcherApps.getShortcuts(q, app.user).orEmpty()
                .filter { it.isEnabled }
                .sortedWith(compareBy({ if (it.isDeclaredInManifest) 0 else 1 }, { it.rank }))
                .take(4)
        } catch (e: Exception) {
            // SecurityException if the launcher role was revoked in the meantime.
            emptyList()
        }
    }

    /** The live system record of a pinned shortcut, or null when it is gone or the role is lost. */
    fun pinnedShortcut(pkg: String, id: String, user: android.os.UserHandle): ShortcutInfo? = try {
        if (!launcherApps.hasShortcutHostPermission()) null else {
            val q = LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setShortcutIds(listOf(id))
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
                )
            launcherApps.getShortcuts(q, user)?.firstOrNull()
        }
    } catch (e: Exception) {
        null
    }

    /** Tells the system a pinned shortcut is no longer on the home screen. */
    fun unpin(pkg: String, id: String, user: android.os.UserHandle) {
        try {
            if (!launcherApps.hasShortcutHostPermission()) return
            val q = LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            val keep = launcherApps.getShortcuts(q, user).orEmpty().map { it.id }.filter { it != id }
            launcherApps.pinShortcuts(pkg, keep, user)
        } catch (e: Exception) {
            // Nothing to undo if the system refuses.
        }
    }

    fun shortcutIcon(info: ShortcutInfo): Drawable? = try {
        launcherApps.getShortcutIconDrawable(info, activity.resources.displayMetrics.densityDpi)
    } catch (e: Exception) {
        null
    }

    fun startShortcut(info: ShortcutInfo, from: View?) = guard {
        val r = Rect()
        from?.getGlobalVisibleRect(r)
        launcherApps.startShortcut(info, r, null)
    }

    /** Opens the results page in whatever app handles web links. Returns false if none does. */
    fun searchWeb(target: WebSearch, query: String): Boolean = try {
        activity.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(target.url(query))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(activity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        false
    }

    /**
     * Pulls down the notification shade (or quick settings) through the status bar service.
     * Not a public API: it works on most phones, and returns false where it does not.
     */
    @SuppressLint("WrongConstant", "PrivateApi")
    fun expandStatusBar(settingsPanel: Boolean): Boolean = try {
        val service = activity.getSystemService("statusbar") ?: throw IllegalStateException()
        val name = if (settingsPanel) "expandSettingsPanel" else "expandNotificationsPanel"
        service.javaClass.getMethod(name).invoke(service)
        true
    } catch (e: Throwable) {
        Log.w(TAG, "Cannot expand the status bar", e)
        false
    }

    fun openAlarms() = guard { activity.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }

    fun openCalendar() = guard {
        val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
            .appendPath(System.currentTimeMillis().toString()).build()
        activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    fun openWallpaperPicker() = guard {
        activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), activity.getString(R.string.wallpaper)))
    }

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(activity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        } catch (e: IllegalStateException) {
            Toast.makeText(activity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        /** Whether AURA may read which apps have notifications (for badges). */
        fun hasNotificationAccess(context: android.content.Context): Boolean {
            val cn = android.content.ComponentName(context, io.github.potato573.aura.badge.BadgeService::class.java)
            return if (android.os.Build.VERSION.SDK_INT >= 27) {
                try {
                    context.getSystemService(android.app.NotificationManager::class.java)?.isNotificationListenerAccessGranted(cn) == true
                } catch (e: Exception) {
                    false
                }
            } else {
                val flat = android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
                flat.split(':').any { android.content.ComponentName.unflattenFromString(it) == cn }
            }
        }

        /** Opens the system screen where the user grants notification access. */
        fun openNotificationAccess(context: android.content.Context) {
            val cn = android.content.ComponentName(context, io.github.potato573.aura.badge.BadgeService::class.java)
            val intents = buildList {
                if (android.os.Build.VERSION.SDK_INT >= 30) add(
                    android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString()),
                )
                add(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            for (i in intents) {
                try {
                    context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                } catch (e: Exception) {
                    // Try the general list next.
                }
            }
        }

        private const val TAG = "AuraActions"
        const val REQUEST_HOME_ROLE = 41
        const val REQUEST_UNINSTALL = 42

        fun isDefaultLauncher(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) return rm.isRoleHeld(RoleManager.ROLE_HOME)
            }
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val info = context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            return info?.activityInfo?.packageName == context.packageName
        }

        /** Asks the system to make AURA the home app (role dialog on Android 10+). */
        fun requestDefaultLauncher(activity: Activity) {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = activity.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    try {
                        @Suppress("DEPRECATION")
                        activity.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_HOME_ROLE)
                        return
                    } catch (e: ActivityNotFoundException) {
                        // Fall through to the settings screen.
                    }
                }
            }
            for (intent in listOf(Intent(android.provider.Settings.ACTION_HOME_SETTINGS), Intent(android.provider.Settings.ACTION_SETTINGS))) {
                try {
                    activity.startActivity(intent)
                    return
                } catch (e: ActivityNotFoundException) {
                    continue
                }
            }
        }
    }
}
