package io.github.potato573.aura.icons

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

/**
 * One installed icon pack (the ADW / Nova / Lawnchair format that almost every pack on the
 * Play Store ships). Parsing is lazy and happens on the icon worker thread.
 */
class IconPack(val packageName: String, val label: String, private val context: Context) {

    private val res: Resources? by lazy {
        try {
            context.packageManager.getResourcesForApplication(packageName)
        } catch (e: Exception) {
            null
        }
    }

    val filter: AppFilter by lazy { loadFilter() }

    /** Every icon name the pack offers, for the manual picker. */
    val allDrawables: List<String> by lazy { loadDrawableList() }

    @SuppressLint("DiscouragedApi")
    private fun id(name: String, type: String): Int = res?.getIdentifier(name, type, packageName) ?: 0

    /** Loads a drawable from the pack by its resource name, or null if it does not exist. */
    @SuppressLint("UseCompatLoadingForDrawables")
    fun drawable(name: String, density: Int): Drawable? {
        val r = res ?: return null
        val id = id(name, "drawable").takeIf { it != 0 } ?: id(name, "mipmap").takeIf { it != 0 } ?: return null
        return try {
            r.getDrawableForDensity(id, density, null)
        } catch (e: Exception) {
            null
        }
    }

    private fun parser(name: String): XmlPullParser? {
        val r = res ?: return null
        val xmlId = id(name, "xml")
        if (xmlId != 0) return try { r.getXml(xmlId) } catch (e: Exception) { null }
        return try {
            Xml.newPullParser().apply { setInput(r.assets.open("$name.xml"), null) }
        } catch (e: Exception) {
            null
        }
    }

    private fun parse(name: String, onElement: (String, (String) -> String?) -> Unit) {
        val p = parser(name) ?: return
        try {
            var type = p.eventType
            var count = 0
            while (type != XmlPullParser.END_DOCUMENT && count < MAX_ELEMENTS) {
                if (type == XmlPullParser.START_TAG) {
                    count++
                    onElement(p.name) { a -> p.getAttributeValue(null, a) }
                }
                type = p.next()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Reading $name of $packageName stopped early", e)
        } finally {
            (p as? android.content.res.XmlResourceParser)?.close()
        }
    }

    private fun loadFilter(): AppFilter {
        val b = AppFilter.Builder()
        parse("appfilter") { name, attr -> b.element(name, attr) }
        return b.build()
    }

    private fun loadDrawableList(): List<String> {
        val names = LinkedHashSet<String>()
        parse("drawable") { name, attr -> if (name == "item") attr("drawable")?.trim()?.takeIf { it.isNotEmpty() }?.let { names += it } }
        if (names.isEmpty()) names += filter.components.values
        return names.filter { id(it, "drawable") != 0 || id(it, "mipmap") != 0 }
    }

    companion object {
        private const val TAG = "AuraIconPack"
        private const val MAX_ELEMENTS = 60_000

        /** Intents icon packs declare so launchers can find them. */
        private val DISCOVERY = listOf(
            Intent("org.adw.launcher.THEMES"),
            Intent("com.novalauncher.THEME"),
            Intent("com.gau.go.launcherex.theme"),
            Intent(Intent.ACTION_MAIN).addCategory("com.anddoes.launcher.THEME"),
            Intent(Intent.ACTION_MAIN).addCategory("com.teslacoilsw.launcher.THEME"),
        )

        /** Installed icon packs, sorted by name. */
        fun installed(context: Context): List<IconPack> {
            val pm = context.packageManager
            val found = LinkedHashMap<String, String>()
            for (intent in DISCOVERY) {
                val list = try {
                    pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
                } catch (e: Exception) {
                    emptyList()
                }
                for (ri in list) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (pkg == context.packageName || pkg in found) continue
                    val label = try {
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    } catch (e: Exception) {
                        pkg
                    }
                    found[pkg] = label
                }
            }
            val collator = java.text.Collator.getInstance()
            return found.map { (pkg, label) -> IconPack(pkg, label, context.applicationContext) }
                .sortedWith { a, b -> collator.compare(a.label, b.label) }
        }
    }
}
