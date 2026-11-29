package io.github.potato573.aura.ui

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.UserManager
import android.widget.Toast
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R

/**
 * Receives "add to home screen" requests from other apps (a website from the browser, a chat
 * from a messenger). The system sends them to the default launcher; AURA accepts the shortcut
 * and puts it on the first free spot of the home screen.
 */
class PinShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val added = try {
            handle()
        } catch (e: Exception) {
            false
        }
        Toast.makeText(
            applicationContext,
            if (added) R.string.shortcut_added else R.string.shortcut_failed,
            Toast.LENGTH_SHORT,
        ).show()
        finish()
    }

    private fun handle(): Boolean {
        val apps = getSystemService(LauncherApps::class.java) ?: return false
        val request = apps.getPinItemRequest(intent) ?: return false
        if (!request.isValid || request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) return false
        val info = request.shortcutInfo ?: return false
        if (!request.accept()) return false
        val app = AuraApp.of(this)
        val serial = getSystemService(UserManager::class.java)?.getSerialNumberForUser(info.userHandle) ?: 0L
        val label = (info.shortLabel ?: info.longLabel ?: "").toString()
        app.layoutStore.update {
            it.addShortcut(info.`package`, info.id, serial, label, app.settings.homeColumns, app.settings.homeRows)
        }
        return true
    }
}
