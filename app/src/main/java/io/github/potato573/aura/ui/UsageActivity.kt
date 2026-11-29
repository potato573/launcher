package io.github.potato573.aura.ui

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.Process
import android.provider.Settings as AndroidSettings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import java.util.Calendar

/**
 * Screen time per app (today and the last 7 days) from Android's usage statistics. Needs the
 * "usage access" switch, which only the person can turn on in system settings; until then the
 * page explains that and offers the button.
 */
class UsageActivity : Activity() {

    private val app by lazy { AuraApp.of(this) }
    private lateinit var palette: Palette
    private lateinit var ui: SettingsUi
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = Palette.from(this, app.settings)
        ui = SettingsUi(this, palette)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ui.narrow(list)
        val scroll = ScrollView(this).apply {
            id = R.id.settings_scroll
            isFillViewport = true
            clipToPadding = false
            addView(list)
        }
        setContentView(scroll)
        ui.applyWindow(scroll, Glass.maxRadius(this, app.settings))
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun hasAccess(): Boolean {
        val ops = getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun build() {
        list.removeAllViews()
        list.addView(ui.title(getString(R.string.usage_title), getString(R.string.usage_summary)))
        if (!hasAccess()) {
            val g = ui.group(list)
            g.addView(ui.action(getString(R.string.usage_grant), getString(R.string.usage_grant_summary)) {
                try {
                    startActivity(Intent(AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (e: Exception) {
                    startActivity(Intent(AndroidSettings.ACTION_SETTINGS))
                }
            }.first)
            return
        }
        val now = System.currentTimeMillis()
        val midnight = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        section(getString(R.string.usage_today), times(midnight, now))
        section(getString(R.string.usage_week), times(now - 7L * 24 * 60 * 60 * 1000, now))
    }

    /** Foreground time per package between [from] and [to]. */
    private fun times(from: Long, to: Long): Map<String, Long> {
        val usm = getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        return try {
            usm.queryAndAggregateUsageStats(from, to)
                .mapValues { it.value.totalTimeInForeground }
                .filter { it.value >= 60_000 && it.key != packageName }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun section(title: String, times: Map<String, Long>) {
        val byPkg = app.apps.apps.groupBy { it.key.packageName }
        val rows = times.entries.mapNotNull { (pkg, t) -> byPkg[pkg]?.firstOrNull()?.let { it to t } }
            .sortedByDescending { it.second }.take(10)
        val total = times.entries.filter { byPkg.containsKey(it.key) }.sumOf { it.value }
        list.addView(ui.section("$title · ${duration(total)}"))
        val g = ui.group(list)
        if (rows.isEmpty()) {
            g.addView(ui.footnote(getString(R.string.usage_none)))
            return
        }
        val max = rows.first().second.toFloat()
        for ((entry, t) in rows) g.addView(row(entry, t, t / max))
    }

    private fun duration(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) getString(R.string.usage_hm, m / 60, m % 60) else getString(R.string.usage_m, m)
    }

    private fun row(entry: AppEntry, t: Long, share: Float): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(10), dp(20), dp(10))
        val icon = ImageView(context)
        icon.setImageBitmap(app.icons.get(entry) { icon.setImageBitmap(it) })
        addView(icon, LinearLayout.LayoutParams(dp(36), dp(36)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(context).apply {
                    text = entry.label
                    setTextColor(palette.textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Fonts.sans(500)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(context).apply {
                    text = duration(t)
                    setTextColor(palette.textSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Fonts.sans(500)
                })
            })
            addView(Bar(context, share), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(6) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
    }

    private inner class Bar(context: android.content.Context, val share: Float) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val r = height / 2f
            p.color = palette.accentSoft
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
            p.color = palette.accentOnSurface
            c.drawRoundRect(0f, 0f, maxOf(height.toFloat(), width * share), height.toFloat(), r, r, p)
        }
    }
}
