package io.github.potato573.aura.icons

import android.content.Context
import android.content.SharedPreferences
import io.github.potato573.aura.model.ComponentKey

/**
 * Per-app choices: a different icon (taken from an installed icon pack) and a different
 * name. Kept in their own small file; only keys and names are stored, never images.
 */
class IconCustomizations(context: Context) {

    private val appContext = context.applicationContext

    private val sp: SharedPreferences = context.getSharedPreferences("aura_icons", Context.MODE_PRIVATE)

    data class IconRef(val pack: String, val drawable: String) {
        fun serialize() = "$pack|$drawable"

        companion object {
            fun parse(v: String?): IconRef? {
                val i = v?.indexOf('|') ?: return null
                if (i <= 0 || i == v.length - 1) return null
                return IconRef(v.substring(0, i), v.substring(i + 1))
            }
        }
    }

    fun icon(key: ComponentKey): IconRef? = IconRef.parse(sp.getString(ICON + key.serialize(), null))

    fun label(key: ComponentKey): String? = sp.getString(LABEL + key.serialize(), null)?.takeIf { it.isNotBlank() }

    /** The folder where photos chosen from the gallery are kept as icons. */
    fun photoDir() = java.io.File(appContext.filesDir, "custom_icons")

    private fun dropPhoto(ref: IconRef?, keep: IconRef? = null) {
        if (ref == null || ref.pack != PHOTO || ref == keep) return
        runCatching { java.io.File(photoDir(), ref.drawable).delete() }
    }

    fun setIcon(key: ComponentKey, ref: IconRef?) {
        dropPhoto(icon(key), keep = ref)
        val e = sp.edit()
        if (ref == null) e.remove(ICON + key.serialize()) else e.putString(ICON + key.serialize(), ref.serialize())
        e.apply()
    }

    fun setLabel(key: ComponentKey, label: String?) {
        val e = sp.edit()
        val v = label?.trim()?.take(MAX_LABEL)
        if (v.isNullOrEmpty()) e.remove(LABEL + key.serialize()) else e.putString(LABEL + key.serialize(), v)
        e.apply()
    }

    fun reset(key: ComponentKey) {
        dropPhoto(icon(key))
        sp.edit().remove(ICON + key.serialize()).remove(LABEL + key.serialize()).apply()
    }

    /** Every saved choice, for backups: "icon:<key>" / "label:<key>" to value. */
    fun exportAll(): Map<String, String> =
        sp.all.mapNotNull { (k, v) -> if ((k.startsWith(ICON) || k.startsWith(LABEL)) && v is String) k to v else null }.toMap()

    fun importAll(values: Map<String, String>) {
        val e = sp.edit().clear()
        for ((k, v) in values) {
            if (k.length > 600 || v.length > 600) continue
            if (k.startsWith(ICON) && IconRef.parse(v) != null) e.putString(k, v)
            if (k.startsWith(LABEL)) e.putString(k, v.take(MAX_LABEL))
        }
        e.apply()
    }

    fun hasAny(key: ComponentKey) = icon(key) != null || label(key) != null

    companion object {
        private const val ICON = "icon:"
        private const val LABEL = "label:"
        const val MAX_LABEL = 40

        /** Marks an icon that is a photo from the gallery rather than a drawable of an icon pack. */
        const val PHOTO = "photo"
    }
}
