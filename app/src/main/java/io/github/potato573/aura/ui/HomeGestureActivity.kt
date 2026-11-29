package io.github.potato573.aura.ui

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.data.ScreenLock
import io.github.potato573.aura.model.HomeAction
import io.github.potato573.aura.model.HomeGesture

/** Chooses what each gesture on empty home space does. */
class HomeGestureActivity : Activity() {

    private val settings by lazy { AuraApp.of(this).settings }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.from(this, settings)
        val ui = SettingsUi(this, palette)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ui.narrow(list)
        val scroll = ScrollView(this).apply {
            id = R.id.settings_scroll
            isFillViewport = true
            clipToPadding = false
            addView(list)
        }
        setContentView(scroll)
        ui.applyWindow(scroll, Glass.maxRadius(this, settings))
        list.addView(ui.title(getString(R.string.home_gestures), getString(R.string.home_gestures_summary)))
        val group = ui.group(list)
        val names = resources.getStringArray(R.array.home_gesture_names)
        val labels = resources.getStringArray(R.array.home_actions)
        for (gesture in HomeGesture.entries) {
            lateinit var summary: TextView
            val title = names[gesture.ordinal]
            val (row, text) = ui.action(title, labels[settings.homeAction(gesture).ordinal]) {
                val choices = HomeAction.entries.filter { Build.VERSION.SDK_INT >= it.minSdk }
                ui.pick(title, choices.map { labels[it.ordinal] }, choices.indexOf(settings.homeAction(gesture))) { which ->
                    val action = choices[which]
                    settings.setHomeAction(gesture, action)
                    summary.text = labels[action.ordinal]
                    // Turning the screen off needs a one-time right from the system.
                    if (action == HomeAction.LOCK_SCREEN && !ScreenLock.isActive(this)) ScreenLock.requestAccess(this)
                }
            }
            summary = text
            group.addView(row)
        }
        list.addView(ui.footnote(getString(R.string.home_gestures_help)))
    }
}
