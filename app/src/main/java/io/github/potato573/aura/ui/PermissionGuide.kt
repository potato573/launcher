package io.github.potato573.aura.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import io.github.potato573.aura.R

/**
 * One tap for any permission that is hard to give. The row in settings has a single action;
 * when the permission is already on it opens the system screen that manages it, otherwise it
 * walks the person through numbered steps and ends on the real "enable" step, so nobody has to
 * know a separate guide exists.
 *
 * To add a permission: declare a [Permission] below, point its settings row at
 * [PermissionFlow.start], and call [PermissionFlow.onResume] from the screen's onResume.
 * See RULES.md, "Permissions".
 */
class Permission(
    /** Is it on right now? */
    val granted: (Activity) -> Boolean,
    /** False when the system gives no trouble (older Android), so the steps can be skipped. */
    val needsSteps: () -> Boolean,
    /** Dialog title. */
    val title: Int,
    /** Steps shown before the last one; the last step always runs [enable]. */
    val steps: List<Step>,
    /** Text of the last step. */
    val lastTitle: Int,
    val lastBody: Int,
    val lastButton: Int,
    /** Opens the system screen where the permission is switched on or off. */
    val enable: (Activity) -> Unit,
)

class Step(val title: Int, val body: Int, val button: Int, val run: ((Activity) -> Unit)? = null)

object PermissionFlow {

    private var dialog: AlertDialog? = null

    /** The one entry point: manage it when on, otherwise guide to it. */
    fun start(activity: Activity, p: Permission) {
        if (p.granted(activity) || !p.needsSteps()) {
            p.enable(activity)
            return
        }
        show(activity, p, 0)
    }

    /** Closes the guide on its own once the permission turned on while the person was away. */
    fun onResume(activity: Activity, p: Permission) {
        val d = dialog ?: return
        if (d.isShowing && p.granted(activity)) {
            d.dismiss()
            Toast.makeText(activity, R.string.permission_done, Toast.LENGTH_SHORT).show()
        }
    }

    private fun show(activity: Activity, p: Permission, index: Int) {
        dialog?.dismiss()
        val total = p.steps.size + 1
        val last = index >= p.steps.size
        val title = if (last) p.lastTitle else p.steps[index].title
        val body = if (last) p.lastBody else p.steps[index].body
        val button = if (last) p.lastButton else p.steps[index].button
        val b = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.permission_step_of, index + 1, total) + "  " + activity.getString(title))
            .setMessage(activity.getString(body))
            .setPositiveButton(button) { _, _ ->
                if (last) {
                    p.enable(activity)
                } else {
                    p.steps[index].run?.invoke(activity)
                    show(activity, p, index + 1)
                }
            }
            .setNegativeButton(R.string.permission_close, null)
        if (index > 0) b.setNeutralButton(R.string.permission_back) { _, _ -> show(activity, p, index - 1) }
        else if (p.steps.isNotEmpty()) b.setNeutralButton(R.string.permission_skip) { _, _ -> show(activity, p, p.steps.size) }
        dialog = b.show()
    }

    /** Notification access: restricted for sideloaded apps on Android 13+. */
    val NOTIFICATION_ACCESS = Permission(
        granted = { AppActions.hasNotificationAccess(it) },
        needsSteps = { Build.VERSION.SDK_INT >= 33 },
        title = R.string.access_guide_title,
        steps = listOf(
            Step(R.string.access_step1_title, R.string.access_step1_body, R.string.access_step1_button) { a ->
                a.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.fromParts("package", a.packageName, null)),
                )
            },
            Step(R.string.access_step2_title, R.string.access_step2_body, R.string.permission_next),
        ),
        lastTitle = R.string.access_step3_title,
        lastBody = R.string.access_step3_body,
        lastButton = R.string.access_guide_enable,
        enable = { AppActions.openNotificationAccess(it) },
    )
}
