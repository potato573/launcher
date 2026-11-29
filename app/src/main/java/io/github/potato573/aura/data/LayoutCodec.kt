package io.github.potato573.aura.data

import io.github.potato573.aura.model.AppItem
import io.github.potato573.aura.model.Cell
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.FolderItem
import io.github.potato573.aura.model.HomeItem
import io.github.potato573.aura.model.HomeLayout
import io.github.potato573.aura.model.ShortcutItem
import io.github.potato573.aura.model.WidgetItem
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * JSON form of the home layout and of full backups. Decoding is tolerant: unknown fields are
 * ignored and malformed entries are skipped, so a partially damaged file still restores
 * everything that is readable. A wrong format or a newer, incompatible version is rejected.
 */
object LayoutCodec {

    const val FORMAT = "aura-backup"
    /** 2 = portrait and landscape layouts under "layouts". 1 (a single "layout") is still read. */
    const val VERSION = 2
    private const val MAX_SPAN = 12

    fun encode(layout: HomeLayout): JSONObject = JSONObject().apply {
        put("pageCount", layout.pageCount)
        put("nextId", layout.nextId)
        put("dock", JSONArray().apply { layout.dock.forEach { put(it.serialize()) } })
        put("items", JSONArray().apply { layout.items.forEach { put(encodeItem(it)) } })
    }

    private fun encodeItem(item: HomeItem): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("page", item.cell.page)
        put("x", item.cell.x)
        put("y", item.cell.y)
        when (item) {
            is AppItem -> {
                put("type", "app")
                put("key", item.key.serialize())
            }
            is FolderItem -> {
                put("type", "folder")
                put("title", item.title)
                put("apps", JSONArray().apply { item.apps.forEach { put(it.serialize()) } })
                if (item.size != io.github.potato573.aura.model.FolderSize.REGULAR) put("size", item.size.id)
            }
            is ShortcutItem -> {
                put("type", "shortcut")
                put("pkg", item.packageName)
                put("sid", item.shortcutId)
                put("user", item.userSerial)
                put("title", item.label)
            }
            is WidgetItem -> {
                put("type", "widget")
                put("spanX", item.spanX)
                put("spanY", item.spanY)
                put("widgetId", item.widgetId)
                put("provider", item.provider)
                put("user", item.userSerial)
                if (item.fx != 0) put("fx", item.fx)
                if (item.fy != 0) put("fy", item.fy)
            }
        }
    }

    fun decode(json: JSONObject): HomeLayout {
        val seen = HashSet<ComponentKey>()
        val dock = keys(json.optJSONArray("dock")).filter { seen.add(it) }.take(HomeLayout.MAX_DOCK)
        val items = ArrayList<HomeItem>()
        val usedIds = HashSet<Long>()
        val usedCells = HashSet<Cell>()
        val array = json.optJSONArray("items") ?: JSONArray()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optLong("id", -1L)
            val cell = Cell(o.optInt("page", -1), o.optInt("x", -1), o.optInt("y", -1))
            if (id < 0 || cell.page < 0 || cell.x < 0 || cell.y < 0) continue
            val type = o.optString("type")
            val spanX = if (type == "widget") o.optInt("spanX", 1).coerceIn(1, MAX_SPAN) else 1
            val spanY = if (type == "widget") o.optInt("spanY", 1).coerceIn(1, MAX_SPAN) else 1
            val area = (0 until spanX).flatMap { dx -> (0 until spanY).map { dy -> Cell(cell.page, cell.x + dx, cell.y + dy) } }
            // AURA's own widgets (clock, music, calendar) may share cells with anything: only
            // their drawing is kept clear, and the screen does that. They never block others.
            val floating = type == "widget" && o.optString("provider").startsWith("aura/")
            if (id in usedIds || (!floating && area.any { it in usedCells })) continue
            usedIds += id
            if (!floating) usedCells += area
            when (type) {
                "widget" -> {
                    val widgetId = o.optInt("widgetId", -1)
                    val provider = o.optString("provider")
                    // AURA's own widgets (clock, music, calendar) have negative ids and must survive a reload.
                    if ((widgetId > 0 || (widgetId < 0 && provider.startsWith("aura/"))) && '/' in provider) {
                        items += WidgetItem(id, cell, spanX, spanY, widgetId, provider, o.optLong("user", 0L), o.optInt("fx", 0).coerceIn(-400, 400), o.optInt("fy", 0).coerceIn(-400, 400))
                    }
                }
                "shortcut" -> {
                    val pkg = o.optString("pkg")
                    val sid = o.optString("sid")
                    if (pkg.isNotEmpty() && sid.isNotEmpty()) {
                        items += ShortcutItem(id, cell, pkg, sid, o.optLong("user", 0L), o.optString("title"))
                    }
                }
                "app" -> {
                    val key = ComponentKey.parse(o.optString("key")) ?: continue
                    if (seen.add(key)) items += AppItem(id, cell, key)
                }
                "folder" -> {
                    val apps = keys(o.optJSONArray("apps")).filter { seen.add(it) }
                    when {
                        apps.size >= 2 -> items += FolderItem(id, cell, o.optString("title"), apps, io.github.potato573.aura.model.FolderSize.of(o.optString("size")))
                        apps.size == 1 -> items += AppItem(id, cell, apps.first())
                    }
                }
            }
        }
        val maxPage = items.maxOfOrNull { it.cell.page } ?: 0
        val maxId = items.maxOfOrNull { it.id } ?: 0L
        return HomeLayout(
            items = items,
            dock = dock,
            pageCount = maxOf(1, json.optInt("pageCount", 1), maxPage + 1),
            nextId = maxOf(json.optLong("nextId", 1L), maxId + 1),
        )
    }

    private fun keys(array: JSONArray?): List<ComponentKey> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { ComponentKey.parse(array.optString(it)) }
    }

    /**
     * A complete, portable backup: layouts, settings and hidden apps. [layout] is the portrait
     * home. [landscape] is null when the backup carries none (a version 1 file, or a phone that
     * never opened its landscape home): a restore then leaves the landscape home as it is.
     */
    data class Backup(
        val layout: HomeLayout,
        val settings: Map<String, Any>,
        val hidden: Set<ComponentKey>,
        /** Per-app icon and name choices ("icon:<key>"/"label:<key>" to value). */
        val icons: Map<String, String> = emptyMap(),
        val landscape: HomeLayout? = null,
    )

    fun encodeBackup(backup: Backup, createdAtMillis: Long): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("createdAt", createdAtMillis)
        put("layouts", JSONObject().apply {
            put("portrait", encode(backup.layout))
            backup.landscape?.let { put("landscape", encode(it)) }
        })
        put("settings", JSONObject().apply {
            for ((k, v) in backup.settings) put(k, v)
        })
        put("hidden", JSONArray().apply { backup.hidden.sorted().forEach { put(it.serialize()) } })
        put("icons", JSONObject().apply { for ((k, v) in backup.icons) put(k, v) })
    }.toString(2)

    class InvalidBackupException(message: String) : Exception(message)

    @Throws(InvalidBackupException::class)
    fun decodeBackup(text: String): Backup {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw InvalidBackupException("not_json")
        }
        if (root.optString("format") != FORMAT) throw InvalidBackupException("wrong_format")
        val version = root.optInt("version", -1)
        if (version < 1 || version > VERSION) throw InvalidBackupException("unsupported_version")
        var landscape: HomeLayout? = null
        val layout = if (version == 1) {
            root.optJSONObject("layout")?.let { decode(it) } ?: HomeLayout()
        } else {
            // Version 2: a file without its portrait layout is damaged; never restore it as "empty".
            val layouts = root.optJSONObject("layouts") ?: throw InvalidBackupException("missing_layouts")
            landscape = layouts.optJSONObject("landscape")?.let { decode(it) }
            layouts.optJSONObject("portrait")?.let { decode(it) } ?: throw InvalidBackupException("missing_layouts")
        }
        val settings = LinkedHashMap<String, Any>()
        root.optJSONObject("settings")?.let { s ->
            val it = s.keys()
            while (it.hasNext()) {
                val k = it.next()
                when (val v = s.get(k)) {
                    is Boolean, is Int, is String -> settings[k] = v
                    is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) settings[k] = v.toInt()
                    is Double -> settings[k] = v.toInt()
                }
            }
        }
        val icons = LinkedHashMap<String, String>()
        root.optJSONObject("icons")?.let { o ->
            val it = o.keys()
            while (it.hasNext()) { val k = it.next(); (o.opt(k) as? String)?.let { v -> icons[k] = v } }
        }
        return Backup(layout, settings, keys(root.optJSONArray("hidden")).toSet(), icons, landscape)
    }
}
