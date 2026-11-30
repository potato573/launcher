package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.potato573.aura.R
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.data.IconCache
import io.github.potato573.aura.search.AppSearch
import io.github.potato573.aura.search.WebSearch
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/**
 * All-apps sheet: an alphabetical grid with the search field at the bottom, in thumb reach
 * and just above the keyboard. While typing, the query can also be sent to the web. Filtering runs on every
 * keystroke against pre-normalised labels (see [AppSearch.Index]); with a few hundred apps
 * this takes well under a millisecond, so results are truly instant.
 */
@SuppressLint("ViewConstructor")
class DrawerView(context: Context, private val icons: IconCache) : FrameLayout(context) {

    var onLaunch: ((AppEntry, View) -> Unit)? = null
    var onLongPress: ((AppEntry, IconView) -> Unit)? = null

    var onWebSearch: ((WebSearch, String) -> Unit)? = null
    /** A system settings page found by name ("wifi", "baterai"); the value is its intent action. */
    var onOpenSetting: ((String) -> Unit)? = null

    private var suggested: List<AppEntry> = emptyList()

    /** Most used apps, shown above the list while browsing (not while searching). */
    private val suggestTitle = TextView(context).apply {
        setText(R.string.drawer_suggest)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Fonts.sans(600)
        setPadding(dp(20), dp(4), dp(20), dp(2))
    }
    /** A line under the most used apps, so the list below reads as a separate part. */
    private val suggestDivider = View(context)
    private val suggestRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val suggestBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = GONE
        addView(suggestTitle)
        addView(suggestRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(suggestDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(2)).apply {
            setMargins(dp(20), dp(8), dp(20), dp(2))
        })
    }

    /** Answer to a sum typed in the search box; a tap copies it. */
    private val calcRow = TextView(context).apply {
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.START
        gravity = Gravity.CENTER_VERTICAL
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = Fonts.sans(600)
        setPadding(dp(18), 0, dp(18), 0)
        isClickable = true
        isFocusable = true
        visibility = GONE
    }
    private var calcValue = ""
    private val settingRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    // ---- Contacts in search (only when switched on and allowed) ----
    var contactsEnabled = false
    private val contactRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val contactWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var contactQuery = 0

    private data class Contact(val name: String, val uri: android.net.Uri)

    private fun searchContacts(q: String) {
        val token = ++contactQuery
        contactRows.removeAllViews()
        if (!contactsEnabled || q.isBlank() ||
            context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val resolver = context.contentResolver
        contactWorker.execute {
            val found = ArrayList<Contact>()
            try {
                val uri = android.net.Uri.withAppendedPath(android.provider.ContactsContract.Contacts.CONTENT_FILTER_URI, android.net.Uri.encode(q.trim()))
                resolver.query(
                    uri,
                    arrayOf(android.provider.ContactsContract.Contacts._ID, android.provider.ContactsContract.Contacts.LOOKUP_KEY, android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                    null, null, null,
                )?.use { c ->
                    while (c.moveToNext() && found.size < 4) {
                        val lookup = android.provider.ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1))
                        found += Contact(c.getString(2).orEmpty(), lookup)
                    }
                }
            } catch (e: Exception) {
                // No contacts app or access withdrawn: just no rows.
            }
            post { if (token == contactQuery) showContacts(found) }
        }
    }

    private fun showContacts(list: List<Contact>) {
        contactRows.removeAllViews()
        val p = palette
        for (c in list) {
            contactRows.addView(TextView(context).apply {
                text = c.name
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Fonts.sans(550)
                setPadding(dp(18), 0, dp(18), 0)
                val icon = context.getDrawable(R.drawable.ic_person)?.mutate()
                if (p != null) {
                    background = roundRect(p.field, dp(24f))
                    setTextColor(p.textPrimary)
                    icon?.setTint(p.accentOnSurface)
                }
                compoundDrawablePadding = dp(12)
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
                setOnClickListener {
                    try {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, c.uri).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) { }
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(8) })
        }
        if (list.isNotEmpty()) empty.visibility = GONE
    }

    private var allApps: List<AppEntry> = emptyList()

    // ---- Categories ----
    /** Hold on a category chip: turn its apps into a folder on home. */
    var onCategoryFolder: ((String, List<AppEntry>) -> Unit)? = null
    private var category = io.github.potato573.aura.data.AppCategory.ALL
    private var categoryOf: Map<io.github.potato573.aura.model.ComponentKey, io.github.potato573.aura.data.AppCategory> = emptyMap()
    private val catChips = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(16), 0, dp(16), 0)
    }
    private val catRow = android.widget.HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        visibility = GONE
        addView(catChips)
    }

    private fun rebuildCategories() {
        catChips.removeAllViews()
        val p = palette ?: return
        val present = categoryOf.values.toSet()
        val cats = io.github.potato573.aura.data.AppCategory.values().filter {
            it == io.github.potato573.aura.data.AppCategory.ALL || it in present
        }
        // Only worth showing when the apps really fall into more than one group.
        val useful = cats.count { it != io.github.potato573.aura.data.AppCategory.ALL && it != io.github.potato573.aura.data.AppCategory.OTHER } >= 1
        if (!useful) { category = io.github.potato573.aura.data.AppCategory.ALL; updateCatVisibility(); return }
        if (category !in cats) category = io.github.potato573.aura.data.AppCategory.ALL
        for (c in cats) {
            val on = c == category
            catChips.addView(TextView(context).apply {
                text = context.getString(c.label)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, TypeScale.BODY)
                typeface = Fonts.sans(if (on) 650 else 500)
                gravity = Gravity.CENTER
                setPadding(dp(16), 0, dp(16), 0)
                setTextColor(if (on) 0xFFFFFFFF.toInt() else p.textPrimary)
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(p.pressed),
                    roundRect(if (on) p.accentOnSurface else p.accentSoft, dp(Radius.CONTROL_F)), null,
                )
                setOnClickListener {
                    if (category != c) {
                        category = c
                        rebuildCategories()
                        refilter()
                        grid.setSelection(0)
                    }
                }
                if (c != io.github.potato573.aura.data.AppCategory.ALL) setOnLongClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    onCategoryFolder?.invoke(context.getString(c.label), allApps.filter { categoryOf[it.key] == c })
                    true
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginEnd = dp(8) })
        }
        updateCatVisibility()
    }

    private fun updateCatVisibility() {
        catRow.visibility = if (catChips.childCount > 0 && !isSearching()) VISIBLE else GONE
    }
    private var searchableApps: List<AppEntry> = emptyList()
    private var shown: List<AppEntry> = emptyList()
    private var palette: Palette? = null
    private var iconSize = dp(54)
    private var showLabels = true

    private val sheetPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheetRect = android.graphics.RectF()

    /** Top corner radius of the sheet; shrinks to 0 as the drawer reaches full screen. */
    var cornerRadius = 0f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    /** 0..1, how opaque the sheet background is; driven by the open progress. */
    var sheetAlpha = 1f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    val search = EditText(context).apply {
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Fonts.sans(420)
        hint = context.getString(R.string.search_hint)
        compoundDrawablePadding = dp(12)
        setPadding(dp(18), 0, dp(48), 0)
        gravity = Gravity.CENTER_VERTICAL
        background = null
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

    private val clear = ImageView(context).apply {
        setImageResource(R.drawable.ic_close)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(android.R.string.cancel)
        visibility = GONE
        setOnClickListener { search.setText("") }
    }

    private val searchBox = FrameLayout(context).apply {
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(clear, LayoutParams(dp(48), LayoutParams.MATCH_PARENT, Gravity.END))
    }

    private val alphaIndex = AlphaIndexView(context).apply { visibility = GONE }

    private val letterBubble = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
        typeface = Fonts.sans(650)
        setTextColor(0xFFFFFFFF.toInt())
        background = io.github.potato573.aura.util.roundRect(0xB3000000.toInt(), dp(Radius.CARD_F))
        visibility = GONE
    }

    /** True when the list is A–Z, so the letter strip can be shown. */
    var indexed = false
        set(value) {
            field = value
            updateIndexVisibility()
        }

    private fun updateIndexVisibility() {
        alphaIndex.visibility = if (indexed && !isSearching() && shown.size > 24) VISIBLE else GONE
    }

    /** While the letter strip is touched: apps under that letter stay clear and swell a little, the rest dim. */
    private var focusLetter: Char? = null

    /** Raw screen Y of the finger on the letter strip, NaN when it is not touching. */
    private var waveY = Float.NaN

    /** How far an app is pushed aside by the wave: most at the finger's height, fading away from it. */
    private fun waveShift(v: View): Float {
        if (waveY.isNaN() || !v.isLaidOut) return 0f
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val d = kotlin.math.abs(loc[1] + v.height / 2f - waveY) / dp(190f)
        if (d >= 1f) return 0f
        val k = 1f - d
        return -dp(18f) * k * k * (3f - 2f * k)
    }

    private val blurMax get() = dp(2.5f)
    private var blurAnim: android.animation.ValueAnimator? = null

    private fun setBlur(v: View, amount: Float) {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val r = blurMax * amount
        v.setRenderEffect(
            if (r < 0.15f) null
            else android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP),
        )
    }

    /** Sets what the app at [v] should look like for the current letter; [animate] eases it there. */
    private fun applyFocus(v: View, animate: Boolean) {
        val app = (v as? IconView)?.item as? AppEntry ?: return
        val f = focusLetter
        val on = f != null && AlphaIndexView.letterOf(app.label) == f
        val alpha = if (f == null || on) 1f else 0.38f
        val scale = if (on) 1.1f else 1f
        val blur = if (f != null && !on) 1f else 0f
        val cur = (v.getTag(R.id.drawer_blur) as? FloatArray)?.get(2) ?: 0f
        if (animate) {
            v.setTag(R.id.drawer_blur, floatArrayOf(cur, blur, cur))
            v.animate().alpha(alpha).scaleX(scale).scaleY(scale).setDuration(380)
                .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
        } else {
            v.animate().cancel()
            v.alpha = alpha; v.scaleX = scale; v.scaleY = scale; v.translationX = 0f
            v.setTag(R.id.drawer_blur, floatArrayOf(blur, blur, blur))
            setBlur(v, blur)
        }
    }

    /** Eases the blur of every visible app towards its target together with the alpha/scale animation. */
    private fun runBlur() {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        blurAnim?.cancel()
        blurAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 380
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { a ->
                val fr = a.animatedValue as Float
                for (i in 0 until grid.childCount) {
                    val c = grid.getChildAt(i)
                    val t = c.getTag(R.id.drawer_blur) as? FloatArray ?: continue
                    t[2] = t[0] + (t[1] - t[0]) * fr
                    setBlur(c, t[2])
                }
            }
            start()
        }
    }

    /** Finger moved on the strip (or lifted: NaN): the apps beside its height lean away, then settle back. */
    private fun waveTo(rawY: Float) {
        val lifted = rawY.isNaN()
        waveY = rawY
        for (i in 0 until grid.childCount) {
            val v = grid.getChildAt(i)
            if (lifted) {
                v.animate().translationX(0f).setDuration(240).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            } else {
                v.translationX = waveShift(v)
            }
        }
    }

    private fun setFocus(letter: Char?) {
        focusLetter = letter
        for (i in 0 until grid.childCount) applyFocus(grid.getChildAt(i), true)
        runBlur()
    }

    /** Scrolls to [letter] (or the next letter that has apps) and returns the letter it landed on. */
    private fun jumpTo(letter: Char): Char? {
        val order = AlphaIndexView.LETTERS
        var target = order.indexOf(letter)
        // A letter nobody starts with goes to the next one that has apps.
        while (target < order.length) {
            val idx = shown.indexOfFirst { AlphaIndexView.letterOf(it.label) == order[target] }
            if (idx >= 0) {
                grid.setSelection(idx)
                return order[target]
            }
            target++
        }
        grid.setSelection(shown.size - 1)
        return null
    }

    val grid = GridView(context).apply {
        numColumns = 4
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        selector = ColorDrawable(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
        verticalSpacing = dp(4)
        isFocusable = false
        cacheColorHint = Color.TRANSPARENT
    }

    private val empty = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Fonts.sans(400)
        visibility = GONE
        setPadding(dp(32), dp(48), dp(32), dp(16))
    }

    private fun actionButton(target: WebSearch) = TextView(context).apply {
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Fonts.sans(550)
        setPadding(dp(16), 0, dp(16), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener { sendTo(target) }
    }

    val google = actionButton(WebSearch.GOOGLE)
    private val playStore = actionButton(WebSearch.PLAY_STORE).apply { setText(R.string.search_play_store) }
    private val youtube = actionButton(WebSearch.YOUTUBE).apply { setText(R.string.search_youtube) }

    /** Shown only while there is a query. */
    val webActions = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = GONE
        addView(calcRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply { bottomMargin = dp(8) })
        addView(settingRows, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(contactRows, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(google, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        addView(
            LinearLayout(context).apply {
                addView(playStore, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(youtube, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) },
        )
    }

    private fun sendTo(target: WebSearch) {
        val q = search.text.toString().trim()
        if (q.isNotEmpty()) onWebSearch?.invoke(target, q)
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = (convertView as? IconView) ?: IconView(context).apply {
                layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, AbsListView.LayoutParams.WRAP_CONTENT)
                setOnClickListener { (item as? AppEntry)?.let { app -> onLaunch?.invoke(app, this) } }
                setOnLongClickListener {
                    (item as? AppEntry)?.let { app -> onLongPress?.invoke(app, this) }
                    true
                }
            }
            val app = shown[position]
            val p = palette
            if (p != null) v.setColors(p.textPrimary, onWallpaper = false)
            v.iconSize = iconSize
            v.showLabel = showLabels
            v.item = app
            v.bindApp(app, icons)
            v.highlightColor = p?.accentOnSurface ?: 0
            v.highlighted = position == 0 && isSearching()
            applyFocus(v, false)
            return v
        }
    }

    init {
        setWillNotDraw(false)
        // The letter strip's wave bulges out of its own narrow column.
        clipChildren = false
        content.addView(catRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })
        content.addView(suggestBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6)
        })
        content.addView(empty, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        content.addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(webActions, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(8), dp(16), 0)
        })
        content.addView(searchBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).apply {
            setMargins(dp(16), dp(10), dp(16), dp(12))
        })
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(letterBubble, LayoutParams(dp(76), dp(76), Gravity.CENTER))
        addView(alphaIndex, LayoutParams(dp(24), LayoutParams.MATCH_PARENT, Gravity.END).apply {
            topMargin = dp(120)
            bottomMargin = dp(110)
        })
        alphaIndex.onFinger = { waveTo(it) }
        alphaIndex.onLetter = { letter ->
            if (letter == null) {
                letterBubble.visibility = GONE
                setFocus(null)
            } else {
                focusLetter = jumpTo(letter)
                grid.post { for (i in 0 until grid.childCount) { val c = grid.getChildAt(i); applyFocus(c, true); c.translationX = waveShift(c) }; runBlur() }
            }
        }
        grid.adapter = adapter
        calcRow.setOnClickListener {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("AURA", calcValue))
            android.widget.Toast.makeText(context, context.getString(R.string.calc_copied, calcValue), android.widget.Toast.LENGTH_SHORT).show()
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refilter()
        })
        search.setOnEditorActionListener { v, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                val first = shown.firstOrNull()
                if (isSearching()) {
                    // A matching app opens; otherwise the words go to Google.
                    if (first != null) onLaunch?.invoke(first, grid.getChildAt(0) ?: v) else sendTo(WebSearch.GOOGLE)
                }
                true
            } else {
                false
            }
        }
        grid.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {
                // Scrolling means browsing: get the keyboard out of the way.
                if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) hideKeyboard()
            }
            override fun onScroll(view: AbsListView?, first: Int, visible: Int, total: Int) = Unit
        })
    }

    /** Sets the most used apps; the row shows when there are any and nothing is typed. */
    fun setSuggestions(apps: List<AppEntry>) {
        suggested = apps
        rebuildSuggestions()
    }

    private fun rebuildSuggestions() {
        suggestRow.removeAllViews()
        val p = palette
        val cols = grid.numColumns.coerceAtLeast(1)
        for (app in suggested.take(cols)) {
            val v = IconView(context)
            if (p != null) v.setColors(p.textPrimary, onWallpaper = false)
            v.iconSize = iconSize
            v.showLabel = showLabels
            v.item = app
            v.bindApp(app, icons)
            v.setOnClickListener { onLaunch?.invoke(app, v) }
            v.setOnLongClickListener { onLongPress?.invoke(app, v); true }
            suggestRow.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        // Empty slots keep the icons in the same columns as the list below.
        repeat(cols - suggestRow.childCount) {
            suggestRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        }
        updateSuggestVisibility()
    }

    private fun updateSuggestVisibility() {
        suggestBox.visibility = if (suggested.isNotEmpty() && !isSearching() && category == io.github.potato573.aura.data.AppCategory.ALL) VISIBLE else GONE
    }

    private fun refreshExtras(q: String) {
        searchContacts(q)
        val sum = io.github.potato573.aura.search.Calculator.evaluate(q)
        if (sum != null) {
            calcValue = io.github.potato573.aura.search.Calculator.format(sum)
            calcRow.text = "= $calcValue"
            calcRow.visibility = VISIBLE
        } else {
            calcRow.visibility = GONE
        }
        settingRows.removeAllViews()
        val p = palette
        for (page in io.github.potato573.aura.search.SystemSettings.match(q)) {
            val name = context.resources.getIdentifier("sys_${page.id}", "string", context.packageName)
            settingRows.addView(TextView(context).apply {
                text = context.getString(R.string.sys_open, if (name != 0) context.getString(name) else page.id)
                setSingleLine(true)
                gravity = Gravity.CENTER_VERTICAL
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Fonts.sans(550)
                setPadding(dp(18), 0, dp(18), 0)
                isClickable = true
                isFocusable = true
                val icon = context.getDrawable(R.drawable.ic_settings)?.mutate()
                if (p != null) {
                    background = roundRect(p.field, dp(24f))
                    setTextColor(p.textPrimary)
                    icon?.setTint(p.textSecondary)
                }
                compoundDrawablePadding = dp(12)
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
                setOnClickListener { onOpenSetting?.invoke(page.action) }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(8) })
        }
    }

    fun applyPalette(p: Palette) {
        palette = p
        suggestTitle.setTextColor(p.textSecondary)
        rebuildCategories()
        suggestDivider.background = roundRect((p.textSecondary and 0x00FFFFFF) or 0x55000000, dp(1f))
        calcRow.background = roundRect(p.accentSoft, dp(Radius.SHEET_F))
        calcRow.setTextColor(p.textPrimary)
        alphaIndex.color = p.textSecondary
        search.setTextColor(p.textPrimary)
        search.setHintTextColor(p.textSecondary)
        searchBox.background = roundRect(p.field, dp(28f))
        google.background = roundRect(p.accentSoft, dp(24f))
        google.setTextColor(p.textPrimary)
        for (button in listOf(playStore, youtube)) {
            button.background = roundRect(p.field, dp(24f))
            button.setTextColor(p.textPrimary)
        }
        val icon = context.getDrawable(R.drawable.ic_search)?.mutate()
        icon?.setTint(p.textSecondary)
        search.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
        clear.setColorFilter(p.textSecondary)
        empty.setTextColor(p.textSecondary)
        if (Build.VERSION.SDK_INT >= 29) {
            search.textCursorDrawable?.mutate()?.setTint(p.accentOnSurface)
            grid.setEdgeEffectColor(p.accent)
        }
        search.highlightColor = p.accentSoft
        adapter.notifyDataSetChanged()
        rebuildSuggestions()
        invalidate()
    }

    fun setLabels(show: Boolean) {
        if (showLabels != show) {
            showLabels = show
            adapter.notifyDataSetChanged()
            rebuildSuggestions()
        }
    }

    fun setColumns(columns: Int) {
        grid.numColumns = columns
        rebuildSuggestions()
    }

    fun setIconSize(px: Int) {
        if (iconSize != px) {
            iconSize = px
            adapter.notifyDataSetChanged()
            rebuildSuggestions()
        }
    }

    /**
     * [visible] apps make up the browsable grid; [all] (which also includes hidden apps) is
     * what search looks through, so a hidden app is still one query away.
     */
    fun setApps(visible: List<AppEntry>, all: List<AppEntry>) {
        allApps = visible
        searchableApps = all
        categoryOf = visible.associate { it.key to io.github.potato573.aura.data.AppCategory.of(it) }
        rebuildCategories()
        refilter()
    }

    fun isSearching() = search.text.isNotBlank()

    private fun refilter() {
        val q = search.text.toString()
        shown = when {
            q.isNotBlank() -> AppSearch.filter(searchableApps, q) { it.search }
            category == io.github.potato573.aura.data.AppCategory.ALL -> allApps
            else -> allApps.filter { categoryOf[it.key] == category }
        }
        updateCatVisibility()
        adapter.notifyDataSetChanged()
        updateIndexVisibility()
        updateSuggestVisibility()
        refreshExtras(q)
        clear.visibility = if (q.isEmpty()) GONE else VISIBLE
        val searching = q.isNotBlank()
        webActions.visibility = if (searching) VISIBLE else GONE
        if (searching) google.text = context.getString(R.string.search_google, q.trim())
        val none = searching && shown.isEmpty() && calcRow.visibility != VISIBLE && settingRows.childCount == 0
        empty.visibility = if (none) VISIBLE else GONE
        if (none) empty.text = context.getString(R.string.no_results, q.trim())
        if (searching) grid.setSelection(0)
    }

    /** Resets the drawer to its browsing state (top of list, no query). */
    fun reset() {
        if (search.text.isNotEmpty()) search.setText("")
        search.clearFocus()
        grid.setSelection(0)
    }

    fun focusSearch(showKeyboard: Boolean) {
        search.requestFocus()
        if (showKeyboard) {
            search.post {
                context.getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
    }

    fun isAtTop(): Boolean = !grid.canScrollVertically(-1)

    fun setInsets(top: Int, bottom: Int) {
        content.setPadding(0, top, 0, bottom)
        grid.setPadding(dp(8), dp(12), dp(8), dp(8))
    }

    override fun onDraw(canvas: Canvas) {
        if (sheetAlpha <= 0f) return
        val base = palette?.sheet ?: return
        val a = (Color.alpha(base) * sheetAlpha).toInt()
        sheetPaint.color = (base and 0x00FFFFFF) or (a shl 24)
        if (cornerRadius <= 0.5f) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), sheetPaint)
        } else {
            // Extend below the bottom edge so only the top corners are rounded.
            sheetRect.set(0f, 0f, width.toFloat(), height + cornerRadius)
            canvas.drawRoundRect(sheetRect, cornerRadius, cornerRadius, sheetPaint)
        }
    }
}
