package io.github.potato573.aura.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.model.FolderItem
import io.github.potato573.aura.model.WidgetItem

/**
 * Saves and restores layouts (portrait and landscape) + settings + hidden apps as a JSON file
 * the user picks through the Storage Access Framework (no storage permission needed). File I/O
 * runs on the worker thread; results come back on the main thread.
 */
class BackupManager(context: Context) {

    private val app = AuraApp.of(context)
    private val resolver = context.applicationContext.contentResolver
    private val main = Handler(Looper.getMainLooper())

    fun export(uri: Uri, done: (Boolean) -> Unit) {
        // The landscape home is only exported when it exists: asking for it would create it as a
        // side effect and freeze a copy of the portrait home.
        val landscape = if (app.hasLandscapeLayout) app.landscapeStore.layout else null
        val text = LayoutCodec.encodeBackup(
            LayoutCodec.Backup(
                app.portraitStore.layout, app.settings.export(), app.settings.hiddenApps,
                app.customizations.exportAll(), landscape,
            ),
            System.currentTimeMillis(),
        )
        app.io.post {
            val ok = try {
                resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
            } catch (e: Exception) {
                Log.e(TAG, "Backup failed", e)
                false
            }
            main.post { done(ok) }
        }
    }

    /** What a restore brought back and what it had to leave out, for the message shown after it. */
    data class Report(
        val apps: Int,
        val folders: Int,
        val widgets: Int,
        val missingApps: Int,
        val lostWidgets: Int,
        /** True when the backup carried a landscape home and it was restored too. */
        val landscapeRestored: Boolean = false,
    )

    fun import(uri: Uri, done: (Boolean, Report?) -> Unit) {
        app.io.post {
            val backup = try {
                val bytes = resolver.openInputStream(uri)?.use { BackupRestore.readBounded(it) }
                    ?: throw LayoutCodec.InvalidBackupException("unreadable")
                LayoutCodec.decodeBackup(String(bytes, Charsets.UTF_8))
            } catch (e: Exception) {
                Log.w(TAG, "Restore rejected", e)
                null
            }
            main.post {
                // Everything is validated and worked out first; live state is only touched when
                // the whole plan exists, so a rejected or failing file changes nothing.
                val plan = if (backup == null) null else try {
                    BackupRestore.plan(backup, environment())
                } catch (e: Exception) {
                    Log.w(TAG, "Restore plan failed", e)
                    null
                }
                if (backup == null || plan == null) {
                    done(false, null)
                    return@post
                }
                app.settings.import(backup.settings, backup.hidden)
                if (backup.icons.isNotEmpty()) app.customizations.importAll(backup.icons)
                app.portraitStore.update { plan.portrait.layout }
                // A backup without a landscape home (version 1) leaves the current one untouched.
                plan.landscape?.let { part -> app.landscapeStore.update { part.layout } }
                val layout = plan.portrait.layout
                done(true, Report(
                    apps = layout.allKeys().size,
                    folders = layout.items.count { it is FolderItem },
                    widgets = layout.items.count { it is WidgetItem },
                    missingApps = plan.portrait.missingApps,
                    lostWidgets = plan.portrait.lostWidgets + (plan.landscape?.lostWidgets ?: 0),
                    landscapeRestored = plan.landscape != null,
                ))
            }
        }
    }

    private fun environment(): BackupRestore.Env {
        val alive = try {
            app.widgetHost.appWidgetIds.toHashSet()
        } catch (e: RuntimeException) {
            HashSet()
        }
        return BackupRestore.Env(
            installed = if (app.apps.isLoaded) app.apps.apps.mapTo(HashSet()) { it.key } else null,
            aliveWidgetIds = alive,
            portraitGrid = BackupRestore.Grid(app.settings.portraitColumns, app.settings.portraitRows),
            landscapeGrid = BackupRestore.Grid(app.settings.landscapeColumns, app.settings.landscapeRows),
        )
    }

    companion object {
        private const val TAG = "AuraBackup"
    }
}
