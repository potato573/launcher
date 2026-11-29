package io.github.potato573.aura.data

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import io.github.potato573.aura.R

/** Receiver that lets AURA turn the screen off. It holds only the "lock screen" right. */
class ScreenLockAdmin : DeviceAdminReceiver()

/** Turns the screen off through the device-admin "force lock" right (the user grants it once). */
object ScreenLock {

    const val REQUEST_ADMIN = 44

    private fun admin(c: Context) = ComponentName(c, ScreenLockAdmin::class.java)
    private fun dpm(c: Context) = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    fun isActive(c: Context): Boolean = dpm(c).isAdminActive(admin(c))

    /** Locks now. Returns false when the right has not been granted yet. */
    fun lock(c: Context): Boolean {
        if (!isActive(c)) return false
        return try { dpm(c).lockNow(); true } catch (e: SecurityException) { false }
    }

    /** Opens the system screen that grants the right. */
    fun requestAccess(a: Activity) {
        val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(a))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, a.getString(R.string.screen_lock_explain))
        try { a.startActivityForResult(i, REQUEST_ADMIN) } catch (e: Exception) { }
    }
}
