package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.search.AppSearch
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect
import java.text.Collator

/**
 * Bottom sheet listing every widget of the installed apps, grouped by app, with the
 * widget's own preview image and the cells it will take.
 */
@SuppressLint("ViewConstructor")
class WidgetPickerView(
    context: Context,
    private val palette: Palette,
    bottomInset: Int,
    private val worker: Handler,
    /** Cells the widget will take at its default size. */
    private val spans: (AppWidgetProviderInfo) -> Pair<Int, Int>,
    private val onPick: (AppWidgetProviderInfo) -> Unit,
    private val onDismissed: () -> Unit,
    /** AURA's own widgets, listed first. */
    private val own: List<Own> = emptyList(),
) : FrameLayout(context) {

    /** One of AURA's widgets: a live sample, whether it is already on the home, and how to add it. */
    class Own(val name: String, val preview: View, val size: String, val onHome: Boolean, val onAdd: () -> Unit)

    private var ownView: View? = null

    private class Entry(val info: AppWidgetProviderInfo, val name: String)

    private class Group(val label: String, val icon: android.graphics.drawable.Drawable?, val entries: List<Entry>) {
        val search = AppSearch.Index(label)
        val names = entries.map { AppSearch.Index(it.name) }
    }

    private val main = Handler(Looper.getMainLooper())
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val groupViews = ArrayList<Pair<Group, View>>()
    private val empty = TextView(context).apply {
        setText(R.string.widget_none)
        setTextColor(palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        setPadding(dp(24), dp(48), dp(24), dp(48))
    }
    private var closed = false
    private var searchQuery = ""

    /** Number of cards built; used by tests. */
    var cardCount = 0
        private set

    init {
        isClickable = true
        setBackgroundColor(0x66000000)
        val searchBox = EditText(context).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            hint = context.getString(R.string.widget_search)
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            background = roundRect(palette.field, dp(24f))
            setPadding(dp(18), 0, dp(18), 0)
            importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = filter(s?.toString().orEmpty())
            })
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = roundRect(palette.surfaceRaised, dp(28f))
            setPadding(dp(16), dp(18), dp(16), bottomInset + dp(8))
            addView(TextView(context).apply {
                setText(R.string.widgets)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                typeface = Fonts.sans(600)
                setTextColor(palette.textPrimary)
                setPadding(dp(4), 0, dp(4), dp(12))
            })
            addView(searchBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })
        }
        addView(sheet, LayoutParams(LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.78f).toInt(), Gravity.BOTTOM))
        if (own.isNotEmpty()) ownView = ownGroup().also { list.addView(it) }
        build()
    }

    /**
     * Reading every provider's name and icon is slow on a phone with many apps, so it runs
     * on the worker thread; the sheet opens at once and the groups appear a few at a time.
     */
    private fun build() {
        val appContext = context.applicationContext
        worker.post {
            val groups = try {
                loadGroups(appContext)
            } catch (e: Exception) {
                emptyList()
            }
            main.post {
                if (closed) return@post
                if (groups.isEmpty()) list.addView(empty) else addGroups(groups, 0)
            }
        }
    }

    private fun loadGroups(appContext: Context): List<Group> {
        val manager = AppWidgetManager.getInstance(appContext)
        val pm = appContext.packageManager
        val profiles = appContext.getSystemService(LauncherApps::class.java)?.profiles.orEmpty()
        val all = profiles.flatMap { user ->
            try {
                manager.getInstalledProvidersForProfile(user)
            } catch (e: SecurityException) {
                emptyList()
            }
        }
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        return all.groupBy { it.provider.packageName to it.profile }.map { (key, widgets) ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(key.first, 0)).toString()
            } catch (e: Exception) {
                key.first
            }
            val icon = try {
                pm.getUserBadgedIcon(pm.getApplicationIcon(key.first), key.second)
            } catch (e: Exception) {
                null
            }
            // Each name is read once, then sorted by the stored text.
            val entries = widgets.map { Entry(it, safeLabel(it, pm)) }.sortedWith { a, b -> collator.compare(a.name, b.name) }
            Group(label, icon, entries)
        }.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private fun addGroups(groups: List<Group>, from: Int) {
        if (closed) return
        val end = minOf(from + CHUNK, groups.size)
        for (i in from until end) {
            val view = groupView(groups[i])
            groupViews += groups[i] to view
            list.addView(view)
        }
        if (end < groups.size) main.post { addGroups(groups, end) }
        else if (searchQuery.isNotBlank()) filter(searchQuery)
    }

    private fun groupView(group: Group): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(4))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(8))
            addView(ImageView(context).apply { setImageDrawable(group.icon) }, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(TextView(context).apply {
                text = group.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Fonts.sans(600)
                setTextColor(palette.textPrimary)
                setPadding(dp(10), 0, 0, 0)
            })
        }
        box.addView(header)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (entry in group.entries) row.addView(card(entry), LinearLayout.LayoutParams(dp(152), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(10)
        })
        box.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })
        return box
    }

    private fun ownGroup(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(4))
        }
        box.addView(TextView(context).apply {
            text = context.getString(R.string.app_name)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Fonts.sans(600)
            setTextColor(palette.textPrimary)
            setPadding(dp(4), 0, dp(4), dp(8))
        })
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (o in own) {
            val stage = FrameLayout(context).apply {
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    DesignTokens.pickerGradient(),
                ).apply { cornerRadius = dp(16f) }
                setPadding(dp(8), dp(8), dp(8), dp(8))
                o.preview.isClickable = false
                o.preview.isLongClickable = false
                o.preview.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                addView(o.preview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = roundRect(palette.field, dp(20f))
                setPadding(dp(6), dp(6), dp(6), dp(10))
                isClickable = !o.onHome
                isFocusable = !o.onHome
                alpha = if (o.onHome) 0.55f else 1f
                val note = if (o.onHome) context.getString(R.string.widget_on_home) else o.size
                contentDescription = o.name + ", " + note
                addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104)))
                addView(TextView(context).apply {
                    text = o.name
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, TypeScale.BODY)
                    typeface = Fonts.sans(550)
                    setTextColor(palette.textPrimary)
                    setPadding(dp(6), dp(4), dp(6), 0)
                })
                addView(TextView(context).apply {
                    text = note
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, TypeScale.LABEL)
                    setTextColor(palette.textSecondary)
                    setPadding(dp(6), dp(2), dp(6), 0)
                })
                if (!o.onHome) setOnClickListener {
                    dismiss()
                    o.onAdd()
                }
            }
            row.addView(card, LinearLayout.LayoutParams(dp(152), LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) })
        }
        box.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })
        return box
    }

    private fun card(entry: Entry): View {
        val info = entry.info
        val preview = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val (sx, sy) = spans(info)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(palette.field, dp(20f))
            setPadding(dp(6), dp(6), dp(6), dp(10))
            isClickable = true
            isFocusable = true
            val name = entry.name
            contentDescription = name + ", " + context.getString(R.string.widget_size, sx, sy)
            addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104)))
            addView(TextView(context).apply {
                text = name
                maxLines = 2
                setTextSize(TypedValue.COMPLEX_UNIT_SP, TypeScale.BODY)
                typeface = Fonts.sans(550)
                setTextColor(palette.textPrimary)
                setPadding(dp(6), dp(4), dp(6), 0)
            })
            addView(TextView(context).apply {
                text = context.getString(R.string.widget_size, sx, sy)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, TypeScale.LABEL)
                setTextColor(palette.textSecondary)
                setPadding(dp(6), dp(2), dp(6), 0)
            })
            setOnClickListener {
                onPick(info)
                dismiss()
            }
        }
        cardCount++
        val density = resources.displayMetrics.densityDpi
        // Previews can be large images: decode them off the main thread, one after another.
        worker.post {
            val drawable = try {
                info.loadPreviewImage(context, density) ?: info.loadIcon(context, density)
            } catch (e: Exception) {
                null
            }
            main.post { if (!closed) preview.setImageDrawable(drawable) }
        }
        return card
    }

    private fun filter(query: String) {
        searchQuery = query
        for ((group, view) in groupViews) {
            val hit = query.isBlank() || AppSearch.score(group.search, query) > 0 ||
                group.names.any { AppSearch.score(it, query) > 0 }
            view.visibility = if (hit) View.VISIBLE else View.GONE
        }
        ownView?.visibility = if (query.isBlank() || own.any { AppSearch.score(AppSearch.Index(it.name), query) > 0 }) View.VISIBLE else View.GONE
    }

    fun show(root: ViewGroup) {
        root.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        alpha = 0f
        animate().alpha(1f).setDuration(160).start()
    }

    fun dismiss() {
        val parent = parent as? ViewGroup ?: return
        closed = true
        animate().cancel()
        parent.removeView(this)
        onDismissed()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) dismiss()
        return true
    }
}

/** Widget label that never throws; some providers have broken resources. */
private fun safeLabel(info: AppWidgetProviderInfo, pm: android.content.pm.PackageManager): String =
    try { info.loadLabel(pm).orEmpty() } catch (e: Exception) { info.provider.shortClassName }

private const val CHUNK = 3
