package io.github.potato573.aura.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.potato573.aura.AuraApp
import io.github.potato573.aura.R
import io.github.potato573.aura.data.AppEntry
import io.github.potato573.aura.icons.IconCustomizations.IconRef
import io.github.potato573.aura.icons.IconPack
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.util.Fonts
import io.github.potato573.aura.util.dp
import io.github.potato573.aura.util.roundRect

/**
 * Change one app's icon (from any installed icon pack) and name. Changes apply as soon as
 * an icon is tapped or the name is confirmed; "Reset" returns to the original.
 */
class IconEditActivity : Activity() {

    private val app by lazy { AuraApp.of(this) }
    private lateinit var palette: Palette
    private lateinit var key: ComponentKey
    private lateinit var entry: AppEntry
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Handler(HandlerThread("aura-icon-edit").apply { start() }.looper) }

    private lateinit var preview: ImageView
    private lateinit var name: EditText
    private lateinit var suggestRow: LinearLayout
    private lateinit var browseTitle: TextView
    private lateinit var chips: LinearLayout
    private lateinit var search: EditText
    private lateinit var adapter: BaseAdapter
    private lateinit var list: ListView

    private var packs: List<IconPack> = emptyList()
    private var browsePack: IconPack? = null
    private var browseAll: List<String> = emptyList()
    private var shown: List<String> = emptyList()
    private var columns = 5
    private val cellSize by lazy { dp(48) }
    private val cellCache = object : LruCache<String, Bitmap>(240) {}
    private var originalLabel = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val parsed = ComponentKey.parse(intent.getStringExtra(EXTRA_KEY))
        val found = parsed?.let { app.apps.get(it) }
        if (parsed == null || found == null) {
            finish()
            return
        }
        key = parsed
        entry = found
        originalLabel = entry.info.label?.toString()?.trim().orEmpty().ifEmpty { key.packageName }
        palette = Palette.from(this, app.settings)
        val ui = SettingsUi(this, palette)
        columns = ((resources.displayMetrics.widthPixels - dp(40)) / dp(68)).coerceIn(4, 7)

        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header.addView(ui.title(getString(R.string.edit_icon_title)))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(28), dp(4), dp(24), dp(8))
        }
        preview = ImageView(this)
        top.addView(preview, LinearLayout.LayoutParams(dp(64), dp(64)))
        name = EditText(this).apply {
            setText(app.customizations.label(key) ?: originalLabel)
            hint = getString(R.string.edit_icon_name_hint, originalLabel)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Fonts.sans(500)
            backgroundTintList = ColorStateList.valueOf(palette.accent)
            filters = arrayOf(android.text.InputFilter.LengthFilter(io.github.potato573.aura.icons.IconCustomizations.MAX_LABEL))
            contentDescription = getString(R.string.edit_icon_name)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    saveName()
                    clearFocus()
                    hideKeyboard(this)
                }
                false
            }
        }
        top.addView(name, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
        header.addView(top)

        header.addView(TextView(this).apply {
            text = getString(R.string.edit_icon_reset)
            setTextColor(palette.accentOnSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Fonts.sans(600)
            setPadding(dp(28), dp(8), dp(28), dp(12))
            isClickable = true
            setOnClickListener {
                app.customizations.reset(key)
                name.setText(originalLabel)
                applied()
            }
        })

        header.addView(ui.section(getString(R.string.edit_icon_from_packs)))
        suggestRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }
        header.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(suggestRow)
        })

        // A dashed box with a plus: use a photo from the gallery as this app's icon.
        val galleryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
            isClickable = true
            setOnClickListener { pickPhoto() }
        }
        val plusBox = TextView(this).apply {
            text = "+"
            gravity = Gravity.CENTER
            setTextColor(palette.accentOnSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat()
                setStroke(dp(2), palette.accentOnSurface, dp(6).toFloat(), dp(5).toFloat())
            }
        }
        galleryRow.addView(plusBox, LinearLayout.LayoutParams(cellSize + dp(12), cellSize + dp(12)))
        galleryRow.addView(TextView(this).apply {
            text = getString(R.string.edit_icon_gallery)
            setTextColor(palette.accentOnSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Fonts.sans(600)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = roundRect(Color.TRANSPARENT, dp(20f), palette.accentOnSurface, dp(1))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(14) })
        header.addView(galleryRow)

        browseTitle = ui.section("")
        header.addView(browseTitle)
        chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(20), 0, dp(20), dp(8))
        }
        header.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })
        search = EditText(this).apply {
            hint = getString(R.string.edit_icon_search)
            setSingleLine()
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = roundRect(palette.surfaceRaised, dp(20f), palette.glassStroke, dp(1))
            setPadding(dp(18), dp(10), dp(18), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = refilter()
            })
        }
        header.addView(search, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(20), dp(4), dp(20), dp(8))
        })

        list = ListView(this).apply {
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            cacheColorHint = Color.TRANSPARENT
            clipToPadding = false
            addHeaderView(header, null, false)
        }
        adapter = object : BaseAdapter() {
            override fun getCount() = (shown.size + columns - 1) / columns
            override fun getItem(position: Int) = position
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row = (convertView as? IconRow) ?: IconRow(this@IconEditActivity)
                row.bind(position)
                return row
            }
        }
        list.adapter = adapter
        setContentView(list)
        ui.applyWindow(list, Glass.maxRadius(this, app.settings))
        refreshPreview()
        showBrowse(false)

        worker.post {
            val found2 = IconPack.installed(this)
            found2.forEach { it.filter } // parse off the main thread
            main.post {
                if (isDestroyed) return@post
                packs = found2
                buildSuggestions()
                buildChips()
                found2.firstOrNull()?.let { selectPack(it) }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::name.isInitialized) saveName()
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.looper.quitSafely()
    }

    private fun saveName() {
        val v = name.text.toString().trim()
        val wanted = if (v.isEmpty() || v == originalLabel) null else v
        if (wanted != app.customizations.label(key)) {
            app.customizations.setLabel(key, wanted)
            applied()
        }
    }

    private fun pickPhoto() {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),
                REQUEST_PHOTO,
            )
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, R.string.edit_icon_photo_failed, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQUEST_PHOTO || resultCode != RESULT_OK || uri == null) return
        worker.post {
            val name = try {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (minOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
                val src = contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return@post
                // Centre-cropped to a square, with soft corners like an app icon.
                val side = minOf(src.width, src.height)
                val out = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(out)
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                c.drawRoundRect(0f, 0f, 256f, 256f, 58f, 58f, paint)
                paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
                val from = android.graphics.Rect((src.width - side) / 2, (src.height - side) / 2, (src.width + side) / 2, (src.height + side) / 2)
                c.drawBitmap(src, from, android.graphics.Rect(0, 0, 256, 256), paint)
                val dir = app.customizations.photoDir().apply { mkdirs() }
                val file = "p" + System.currentTimeMillis() + ".png"
                java.io.FileOutputStream(java.io.File(dir, file)).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                file
            } catch (e: Throwable) {
                null
            }
            main.post {
                if (isDestroyed) return@post
                if (name != null) setIcon(IconRef(io.github.potato573.aura.icons.IconCustomizations.PHOTO, name))
                else android.widget.Toast.makeText(this, R.string.edit_icon_photo_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setIcon(ref: IconRef?) {
        app.customizations.setIcon(key, ref)
        applied()
    }

    private fun applied() {
        app.customizationChanged(key)
        main.postDelayed({ refreshPreview() }, 60)
    }

    private fun refreshPreview() {
        val ref = app.customizations.icon(key)
        if (ref != null) {
            app.icons.packIcon(ref.pack, ref.drawable, dp(64)) { b -> if (b != null) preview.setImageBitmap(b) }
        } else {
            app.icons.preview(listOf(entry), app.icons.config, dp(64)) { b -> b.firstOrNull()?.let { preview.setImageBitmap(it) } }
        }
    }

    private fun showBrowse(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        browseTitle.visibility = v
        chips.visibility = v
        search.visibility = v
    }

    private fun cell(size: Int, onClick: () -> Unit): ImageView = ImageView(this).apply {
        val pad = dp(6)
        setPadding(pad, pad, pad, pad)
        background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, roundRect(Color.WHITE, dp(14f)))
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(size + pad * 2, size + pad * 2).apply { marginEnd = dp(6) }
    }

    private fun normalized(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun buildSuggestions() {
        suggestRow.removeAllViews()
        val size = cellSize
        // Original icon first.
        val def = cell(size) { setIcon(null) }
        def.contentDescription = getString(R.string.edit_icon_default)
        suggestRow.addView(def)
        app.icons.preview(listOf(entry), app.icons.config.copy(pack = null), size) { b -> b.firstOrNull()?.let { def.setImageBitmap(it) } }
        if (packs.isEmpty()) {
            suggestRow.addView(TextView(this).apply {
                text = getString(R.string.edit_icon_no_packs)
                setTextColor(palette.textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(dp(260), size + dp(12)))
            return
        }
        worker.post {
            val wanted = normalized(entry.label).take(12)
            val refs = ArrayList<IconRef>()
            for (p in packs) {
                p.filter.drawableFor(key.packageName, key.className)?.let { refs += IconRef(p.packageName, it) }
                if (wanted.length >= 3) {
                    p.allDrawables.asSequence().filter { normalized(it).contains(wanted) }.take(3)
                        .forEach { refs += IconRef(p.packageName, it) }
                }
            }
            val unique = refs.distinct().take(MAX_SUGGESTIONS)
            main.post {
                if (isDestroyed) return@post
                for (ref in unique) {
                    val iv = cell(size) { setIcon(ref) }
                    iv.contentDescription = ref.drawable
                    suggestRow.addView(iv)
                    app.icons.packIcon(ref.pack, ref.drawable, size) { b -> if (b != null) iv.setImageBitmap(b) }
                }
            }
        }
    }

    private fun buildChips() {
        chips.removeAllViews()
        for (p in packs) {
            chips.addView(TextView(this).apply {
                text = p.label
                tag = p.packageName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Fonts.sans(500)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                isClickable = true
                setOnClickListener { selectPack(p) }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
    }

    private fun selectPack(p: IconPack) {
        browsePack = p
        showBrowse(true)
        browseTitle.text = getString(R.string.edit_icon_browse, p.label)
        for (i in 0 until chips.childCount) {
            val c = chips.getChildAt(i) as TextView
            val on = c.tag == p.packageName
            c.background = roundRect(if (on) palette.accent else palette.surfaceRaised, dp(Radius.CONTROL_F), if (on) 0 else palette.glassStroke, if (on) 0 else dp(1))
            c.setTextColor(if (on) Color.WHITE else palette.textPrimary)
        }
        worker.post {
            val all = p.allDrawables
            main.post {
                if (browsePack !== p || isDestroyed) return@post
                browseAll = all
                refilter()
            }
        }
    }

    private fun refilter() {
        val q = normalized(search.text.toString())
        shown = if (q.isEmpty()) browseAll else browseAll.filter { normalized(it).contains(q) }
        adapter.notifyDataSetChanged()
    }

    private fun hideKeyboard(v: View) {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
            ?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private inner class IconRow(context: Context) : LinearLayout(context) {
        private val cells = List(columns) { cell(cellSize) {} }
        private var token = 0

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(2), dp(14), dp(2))
            layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, AbsListView.LayoutParams.WRAP_CONTENT)
            cells.forEach { addView(it) }
        }

        fun bind(row: Int) {
            val t = ++token
            val pack = browsePack ?: return
            for (i in 0 until columns) {
                val idx = row * columns + i
                val iv = cells[i]
                if (idx >= shown.size) {
                    iv.visibility = View.INVISIBLE
                    iv.setOnClickListener(null)
                    continue
                }
                val name = shown[idx]
                iv.visibility = View.VISIBLE
                iv.contentDescription = name
                iv.setOnClickListener { setIcon(IconRef(pack.packageName, name)) }
                val ck = pack.packageName + "|" + name
                val cached = cellCache.get(ck)
                if (cached != null) {
                    iv.setImageBitmap(cached)
                } else {
                    iv.setImageDrawable(null)
                    app.icons.packIcon(pack.packageName, name, cellSize) { b ->
                        if (b != null) {
                            cellCache.put(ck, b)
                            if (t == token) iv.setImageBitmap(b)
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_KEY = "key"
        private const val MAX_SUGGESTIONS = 12

        private const val REQUEST_PHOTO = 61
        fun intent(context: Context, key: ComponentKey): Intent =
            Intent(context, IconEditActivity::class.java).putExtra(EXTRA_KEY, key.serialize())
    }
}
