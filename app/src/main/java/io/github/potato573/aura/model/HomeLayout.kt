package io.github.potato573.aura.model

/** A position on the home screen: page index plus column/row inside that page. */
data class Cell(val page: Int, val x: Int, val y: Int)

sealed class HomeItem {
    abstract val id: Long
    abstract val cell: Cell
    abstract fun at(cell: Cell): HomeItem
    open val spanX: Int get() = 1
    open val spanY: Int get() = 1

    /** True when this item's area (its cell plus span) includes [c]. */
    fun covers(c: Cell): Boolean =
        c.page == cell.page && c.x >= cell.x && c.x < cell.x + spanX && c.y >= cell.y && c.y < cell.y + spanY
}

/**
 * An Android app widget. [widgetId] is the id from AppWidgetHost; [provider] is the
 * flattened ComponentName of the widget's provider and [userSerial] its profile.
 */
data class WidgetItem(
    override val id: Long,
    override val cell: Cell,
    override val spanX: Int,
    override val spanY: Int,
    val widgetId: Int,
    val provider: String,
    val userSerial: Long = 0L,
    /** Fine offset inside the cells, in hundredths of a cell; only AURA's own items use it. */
    val fx: Int = 0,
    val fy: Int = 0,
) : HomeItem() {
    override fun at(cell: Cell) = copy(cell = cell)
    val providerPackage: String get() = provider.substringBefore('/')
}

/**
 * A pinned shortcut an app put on the home screen (a website from Chrome, a chat from
 * WhatsApp...). It is identified by its app, id and profile; the system holds the target.
 */
data class ShortcutItem(
    override val id: Long,
    override val cell: Cell,
    val packageName: String,
    val shortcutId: String,
    val userSerial: Long,
    val label: String,
) : HomeItem() {
    override fun at(cell: Cell) = copy(cell = cell)
}

data class AppItem(
    override val id: Long,
    override val cell: Cell,
    val key: ComponentKey,
) : HomeItem() {
    override fun at(cell: Cell) = copy(cell = cell)
}

data class FolderItem(
    override val id: Long,
    override val cell: Cell,
    val title: String,
    val apps: List<ComponentKey>,
    val size: FolderSize = FolderSize.REGULAR,
) : HomeItem() {
    override val spanX: Int get() = size.span
    override val spanY: Int get() = size.span
    override fun at(cell: Cell) = copy(cell = cell)
}

/**
 * Immutable model of everything the user arranged: home pages, folders and the dock.
 *
 * Invariant: an app appears at most once across the home grid, every folder and the dock.
 * All operations return a new instance and never throw for unknown ids, so the UI can
 * apply them without defensive checks.
 */
data class HomeLayout(
    val items: List<HomeItem> = emptyList(),
    val dock: List<ComponentKey> = emptyList(),
    val pageCount: Int = 1,
    val nextId: Long = 1L,
) {

    /**
     * What an app dropped on [cell] would meet. AURA's own widgets are left out: they only claim
     * their cells loosely, and the screen decides whether their drawing is in the way.
     */
    fun itemAt(cell: Cell): HomeItem? = items.firstOrNull { !it.floats() && it.covers(cell) }

    fun item(id: Long): HomeItem? = items.firstOrNull { it.id == id }

    fun itemsOn(page: Int): List<HomeItem> = items.filter { it.cell.page == page }

    /** True when [key] is already placed anywhere (grid, a folder or the dock). */
    fun contains(key: ComponentKey): Boolean =
        key in dock || items.any { it is AppItem && it.key == key || it is FolderItem && key in it.apps }

    /** All apps referenced by this layout. */
    fun allKeys(): Set<ComponentKey> = buildSet {
        addAll(dock)
        for (item in items) when (item) {
            is AppItem -> add(item.key)
            is FolderItem -> addAll(item.apps)
            is WidgetItem, is ShortcutItem -> Unit
        }
    }

    /**
     * First empty cell scanning pages from [startPage], row-major. When every page is full a
     * cell on a new trailing page is returned (the page is created by the caller's add).
     */
    fun firstFreeCell(cols: Int, rows: Int, startPage: Int = 0): Cell {
        val occupied = occupiedCells()
        val first = startPage.coerceIn(0, pageCount - 1)
        val order = (first until pageCount) + (0 until first)
        for (page in order) {
            for (y in 0 until rows) for (x in 0 until cols) {
                val c = Cell(page, x, y)
                if (c !in occupied) return c
            }
        }
        return Cell(pageCount, 0, 0)
    }

    fun addApp(key: ComponentKey, cols: Int, rows: Int, startPage: Int = 0): HomeLayout {
        if (contains(key)) return this
        return place(AppItem(nextId, firstFreeCell(cols, rows, startPage), key))
    }

    fun addAppAt(key: ComponentKey, cell: Cell): HomeLayout {
        if (contains(key) || itemAt(cell) != null) return this
        return place(AppItem(nextId, cell, key))
    }

    private fun place(item: HomeItem): HomeLayout = copy(
        items = items + item,
        pageCount = maxOf(pageCount, item.cell.page + 1),
        nextId = maxOf(nextId, item.id + 1),
    )

    /**
     * Gathers [keys] into one new folder named [title] on the first free cell. The apps leave
     * wherever they were (grid, other folders, dock) so each still appears only once.
     */
    fun addFolder(title: String, keys: List<ComponentKey>, cols: Int, rows: Int, startPage: Int = 0): HomeLayout {
        val apps = keys.distinct()
        if (apps.size < 2) return this
        val cleared = removeApps(apps.toSet())
        return cleared.place(FolderItem(cleared.nextId, cleared.firstFreeCell(cols, rows, startPage), title, apps))
    }

    fun remove(id: Long): HomeLayout = copy(items = items.filterNot { it.id == id })

    /** Removes an app from every place it may appear (used when a package is uninstalled). */
    fun removeApp(key: ComponentKey): HomeLayout = removeApps(setOf(key))

    fun removeApps(keys: Set<ComponentKey>): HomeLayout {
        if (keys.isEmpty()) return this
        val newItems = items.mapNotNull { item ->
            when (item) {
                is AppItem -> item.takeUnless { it.key in keys }
                is FolderItem -> normalizeFolder(item.copy(apps = item.apps.filterNot { it in keys }))
                is WidgetItem, is ShortcutItem -> item
            }
        }
        return copy(items = newItems, dock = dock.filterNot { it in keys })
    }

    /** Keeps only apps contained in [installed]. */
    fun retainApps(installed: Set<ComponentKey>): HomeLayout = removeApps(allKeys() - installed)

    /**
     * Moves an item to [target]. If another item occupies the target the two swap places,
     * which keeps drag-and-drop predictable: nothing is ever pushed off the grid.
     */
    fun move(id: Long, target: Cell): HomeLayout {
        val moving = item(id) ?: return this
        if (moving.cell == target) return this
        val occupant = itemAt(target)
        // Widgets cover several cells: they never swap, they only go to a free area.
        if (moving is WidgetItem || occupant is WidgetItem) return this
        val newItems = items.map {
            when (it.id) {
                id -> it.at(target)
                occupant?.id -> it.at(moving.cell)
                else -> it
            }
        }
        return copy(items = newItems, pageCount = maxOf(pageCount, target.page + 1))
    }

    /**
     * Changes how big folder [id] is. A bigger one needs a free 2x2 area: it tries where it
     * stands (and the cells above and to the left), then the first free area on its page or
     * the next pages. Going back to regular size always fits.
     */
    fun setFolderSize(id: Long, size: FolderSize, cols: Int, rows: Int): HomeLayout {
        val folder = item(id) as? FolderItem ?: return this
        if (folder.size == size) return this
        val updated = folder.copy(size = size)
        if (updated.spanX == 1) return copy(items = items.map { if (it.id == id) updated else it })
        if (cols < updated.spanX || rows < updated.spanY) return this
        val c = folder.cell
        val tries = listOf(c, c.copy(x = c.x - 1), c.copy(y = c.y - 1), c.copy(x = c.x - 1, y = c.y - 1))
        val spot = tries.firstOrNull { isAreaFree(it, updated.spanX, updated.spanY, cols, rows, ignoreId = id) }
            ?: withoutItem(id).firstFreeArea(updated.spanX, updated.spanY, cols, rows, c.page)
        return copy(items = items.map { if (it.id == id) updated.copy(cell = spot) else it }, pageCount = maxOf(pageCount, spot.page + 1))
    }

    private fun withoutItem(id: Long) = copy(items = items.filterNot { it.id == id })

    /** Moves a folder that covers several cells: only onto a free area (clamped into the grid). */
    fun moveBig(id: Long, target: Cell, cols: Int, rows: Int): HomeLayout? {
        val folder = item(id) ?: return null
        val cell = target.copy(x = target.x.coerceIn(0, (cols - folder.spanX).coerceAtLeast(0)), y = target.y.coerceIn(0, (rows - folder.spanY).coerceAtLeast(0)))
        if (!isAreaFree(cell, folder.spanX, folder.spanY, cols, rows, ignoreId = id)) return null
        return copy(items = items.map { if (it.id == id) it.at(cell) else it }, pageCount = maxOf(pageCount, cell.page + 1))
    }

    /** Drops item [dragId] onto app/folder [targetId], creating or extending a folder. */
    fun combine(dragId: Long, targetId: Long, defaultTitle: String): HomeLayout {
        if (dragId == targetId) return this
        val drag = item(dragId) as? AppItem ?: return this
        if (item(targetId) == null) return this
        return remove(dragId).combineKey(drag.key, targetId, defaultTitle)
    }

    /**
     * Puts [key] (an app not placed anywhere yet) into the item [targetId]: onto an app it
     * creates a folder in that cell, onto a folder it appends.
     */
    fun combineKey(key: ComponentKey, targetId: Long, defaultTitle: String): HomeLayout {
        if (contains(key)) return this
        return when (val target = item(targetId)) {
            is AppItem -> {
                val folder = FolderItem(nextId, target.cell, defaultTitle, listOf(target.key, key))
                copy(items = items.filterNot { it.id == targetId } + folder, nextId = nextId + 1)
            }
            is FolderItem -> copy(
                items = items.map { if (it.id == targetId) target.copy(apps = target.apps + key) else it },
            )
            is WidgetItem, is ShortcutItem, null -> this
        }
    }

    /** Inserts [key] (not placed anywhere yet) into the dock at [index]. */
    fun insertIntoDock(key: ComponentKey, index: Int, maxDock: Int): HomeLayout {
        if (contains(key) || dock.size >= maxDock) return this
        return copy(dock = dock.toMutableList().apply { add(index.coerceIn(0, size), key) })
    }

    /** Moves a dock app onto the grid. */
    fun dockToCell(key: ComponentKey, target: Cell): HomeLayout {
        if (key !in dock || itemAt(target) != null) return this
        return copy(dock = dock - key).place(AppItem(nextId, target, key))
    }

    /** Moves a grid app into the dock at [index]. */
    fun cellToDock(id: Long, index: Int, maxDock: Int): HomeLayout {
        val app = item(id) as? AppItem ?: return this
        if (dock.size >= maxDock) return this
        val newDock = dock.toMutableList().apply { add(index.coerceIn(0, size), app.key) }
        return copy(items = items.filterNot { it.id == id }, dock = newDock)
    }

    fun addToDock(key: ComponentKey, maxDock: Int): HomeLayout {
        if (contains(key) || dock.size >= maxDock) return this
        return copy(dock = dock + key)
    }

    fun removeFromDock(key: ComponentKey): HomeLayout = copy(dock = dock - key)

    fun moveInDock(from: Int, to: Int): HomeLayout {
        if (from !in dock.indices || to !in dock.indices || from == to) return this
        val list = dock.toMutableList()
        list.add(to, list.removeAt(from))
        return copy(dock = list)
    }

    fun renameFolder(id: Long, title: String): HomeLayout = copy(
        items = items.map { if (it.id == id && it is FolderItem) it.copy(title = title) else it },
    )

    fun reorderFolder(id: Long, from: Int, to: Int): HomeLayout = copy(
        items = items.map {
            if (it.id == id && it is FolderItem && from in it.apps.indices && to in it.apps.indices) {
                it.copy(apps = it.apps.toMutableList().apply { add(to, removeAt(from)) })
            } else {
                it
            }
        },
    )

    /**
     * Takes [key] out of folder [folderId] and places it on the grid. A folder left with a
     * single app turns back into that app; an empty folder disappears.
     */
    fun removeFromFolder(folderId: Long, key: ComponentKey, cols: Int, rows: Int, toGrid: Boolean = true): HomeLayout {
        val folder = item(folderId) as? FolderItem ?: return this
        if (key !in folder.apps) return this
        val withoutFolder = copy(items = items.filterNot { it.id == folderId })
        val remaining = normalizeFolder(folder.copy(apps = folder.apps - key))
        val base = if (remaining != null) {
            withoutFolder.copy(items = withoutFolder.items + remaining)
        } else {
            withoutFolder
        }
        return if (toGrid) base.addApp(key, cols, rows, folder.cell.page) else base
    }

    private fun normalizeFolder(folder: FolderItem): HomeItem? = when (folder.apps.size) {
        0 -> null
        1 -> AppItem(folder.id, folder.cell, folder.apps.first())
        else -> folder
    }

    /**
     * Makes the layout valid for a [cols] x [rows] grid: items outside the grid move to the
     * first free cell (adding pages if needed), overlapping items are separated and empty
     * trailing pages are dropped.
     */
    fun reflow(cols: Int, rows: Int): HomeLayout {
        val sorted = items.sortedWith(compareBy({ it.cell.page }, { it.cell.y }, { it.cell.x }))
        var result = copy(items = emptyList(), pageCount = maxOf(1, pageCount))
        val displaced = ArrayList<HomeItem>()
        for (item in sorted.map { it.fitted(cols, rows) }) {
            // Own widgets overlap anything (the screen keeps their drawings apart); the rest
            // may share cells only with own widgets.
            val keep = item.cell.page >= 0 && if (item.floats()) {
                item.cell.x >= 0 && item.cell.y >= 0 && item.cell.x + item.spanX <= cols && item.cell.y + item.spanY <= rows
            } else result.isAreaFree(item.cell, item.spanX, item.spanY, cols, rows, floating = true)
            if (keep) {
                result = result.copy(items = result.items + item)
            } else {
                displaced += item
            }
        }
        for (item in displaced) {
            val cell = result.firstFreeArea(item.spanX, item.spanY, cols, rows, item.cell.page.coerceAtLeast(0))
            result = result.copy(
                items = result.items + item.at(cell),
                pageCount = maxOf(result.pageCount, cell.page + 1),
            )
        }
        return result.trimPages()
    }

    /** Removes empty pages (keeping at least one) and shifts later pages down. */
    fun trimPages(): HomeLayout {
        val used = items.map { it.cell.page }.toSortedSet()
        if (used.isEmpty()) return copy(pageCount = 1)
        val mapping = used.withIndex().associate { (newIndex, old) -> old to newIndex }
        return copy(
            items = items.map { it.at(it.cell.copy(page = mapping.getValue(it.cell.page))) },
            pageCount = used.size,
        )
    }

    fun addPage(): HomeLayout = copy(pageCount = pageCount + 1)

    private fun occupiedCells(ignoreId: Long? = null, skipFloating: Boolean = false): HashSet<Cell> {
        val out = HashSet<Cell>()
        for (item in items) {
            if (item.id == ignoreId) continue
            if (skipFloating && item.floats()) continue
            for (dx in 0 until item.spanX) for (dy in 0 until item.spanY) {
                out += Cell(item.cell.page, item.cell.x + dx, item.cell.y + dy)
            }
        }
        return out
    }

    /** True when a [spanX] x [spanY] area at [cell] lies inside the grid and is empty. */
    /**
     * [floating]: the area is for one of AURA's own widgets. Those may share cells with each
     * other (their drawings are kept apart on screen), but never with icons or other widgets.
     */
    fun isAreaFree(cell: Cell, spanX: Int, spanY: Int, cols: Int, rows: Int, ignoreId: Long? = null, floating: Boolean = false): Boolean {
        if (cell.page < 0 || cell.x < 0 || cell.y < 0 || cell.x + spanX > cols || cell.y + spanY > rows) return false
        val occupied = occupiedCells(ignoreId, skipFloating = floating)
        for (dx in 0 until spanX) for (dy in 0 until spanY) {
            if (Cell(cell.page, cell.x + dx, cell.y + dy) in occupied) return false
        }
        return true
    }

    /** First page/position where the area fits, from [startPage]; a new page when none does. */
    fun firstFreeArea(spanX: Int, spanY: Int, cols: Int, rows: Int, startPage: Int = 0): Cell {
        val first = startPage.coerceIn(0, pageCount - 1)
        for (page in (first until pageCount) + (0 until first)) {
            for (y in 0..rows - spanY) for (x in 0..cols - spanX) {
                val c = Cell(page, x, y)
                if (isAreaFree(c, spanX, spanY, cols, rows)) return c
            }
        }
        return Cell(pageCount, 0, 0)
    }

    fun addWidget(widgetId: Int, provider: String, userSerial: Long, spanX: Int, spanY: Int, cols: Int, rows: Int, startPage: Int = 0): HomeLayout {
        val sx = spanX.coerceIn(1, cols)
        val sy = spanY.coerceIn(1, rows)
        if (items.any { it is WidgetItem && it.widgetId == widgetId }) return this
        return place(WidgetItem(nextId, firstFreeArea(sx, sy, cols, rows, startPage), sx, sy, widgetId, provider, userSerial))
    }

    /**
     * Puts one of AURA's own widgets across the top of [page] at row [y], moving what is there
     * down by its height. Whatever no longer fits goes to the first free place.
     */
    fun insertWidgetRow(widgetId: Int, provider: String, spanX: Int, spanY: Int, y: Int, cols: Int, rows: Int, page: Int = 0): HomeLayout {
        if (items.any { it is WidgetItem && it.provider == provider }) return this
        val sx = spanX.coerceIn(1, cols)
        val sy = spanY.coerceIn(1, rows)
        val top = y.coerceIn(0, rows - sy)
        val stay = ArrayList<HomeItem>()
        val overflow = ArrayList<HomeItem>()
        for (it in items) {
            when {
                it.cell.page != page || it.cell.y + it.spanY <= top -> stay += it
                it.cell.y < top -> overflow += it
                it.cell.y + sy + it.spanY <= rows -> stay += it.at(it.cell.copy(y = it.cell.y + sy))
                else -> overflow += it
            }
        }
        var l = copy(items = stay).place(WidgetItem(nextId, Cell(page, 0, top), sx, sy, widgetId, provider))
        for (o in overflow) {
            val c = if (o.spanX == 1 && o.spanY == 1) l.firstFreeCell(cols, rows, page) else l.firstFreeArea(o.spanX, o.spanY, cols, rows, page)
            l = l.copy(items = l.items + o.at(c), pageCount = maxOf(l.pageCount, c.page + 1))
        }
        return l
    }

    /** Moves and/or resizes widget [id]; refused (unchanged) when the area is not free. */
    fun placeWidget(id: Long, cell: Cell, spanX: Int, spanY: Int, cols: Int, rows: Int, fx: Int? = null, fy: Int? = null): HomeLayout {
        val widget = item(id) as? WidgetItem ?: return this
        if (!isAreaFree(cell, spanX, spanY, cols, rows, ignoreId = id)) return this
        return copy(
            items = items.map { if (it.id == id) widget.copy(cell = cell, spanX = spanX, spanY = spanY, fx = (fx ?: widget.fx).coerceIn(-400, 400), fy = (fy ?: widget.fy).coerceIn(-400, 400)) else it },
            pageCount = maxOf(pageCount, cell.page + 1),
        )
    }

    /**
     * Like [placeWidget], but for AURA's own widgets: whatever sits in the new area is moved to
     * the nearest free place instead of the move being refused.
     */
    fun placeWidgetPushing(id: Long, cell: Cell, spanX: Int, spanY: Int, cols: Int, rows: Int, fx: Int, fy: Int): HomeLayout {
        val widget = item(id) as? WidgetItem ?: return this
        if (cell.page < 0 || cell.x < 0 || cell.y < 0 || cell.x + spanX > cols || cell.y + spanY > rows) return this
        fun hits(i: HomeItem) = i.cell.page == cell.page &&
            i.cell.x < cell.x + spanX && i.cell.x + i.spanX > cell.x && i.cell.y < cell.y + spanY && i.cell.y + i.spanY > cell.y
        // Own widgets share cells with anything: the editor already keeps their drawing off
        // icons and other drawings. Only an app widget moving here pushes things aside.
        val displaced = if (widget.floats()) emptyList() else items.filter { it.id != id && hits(it) }
        val moved = widget.copy(cell = cell, spanX = spanX, spanY = spanY, fx = fx.coerceIn(-400, 400), fy = fy.coerceIn(-400, 400))
        var l = copy(
            items = items.filter { it.id != id && it !in displaced }.plus(moved),
            pageCount = maxOf(pageCount, cell.page + 1),
        )
        for (d in displaced) {
            val c = if (d.spanX == 1 && d.spanY == 1) l.firstFreeCell(cols, rows, cell.page) else l.firstFreeArea(d.spanX, d.spanY, cols, rows, cell.page)
            l = l.copy(items = l.items + d.at(c), pageCount = maxOf(l.pageCount, c.page + 1))
        }
        return l
    }

    fun addShortcut(pkg: String, shortcutId: String, userSerial: Long, label: String, cols: Int, rows: Int, startPage: Int = 0): HomeLayout {
        if (items.any { it is ShortcutItem && it.packageName == pkg && it.shortcutId == shortcutId && it.userSerial == userSerial }) return this
        return place(ShortcutItem(nextId, firstFreeCell(cols, rows, startPage), pkg, shortcutId, userSerial, label))
    }

    /** Drops pinned shortcuts of an app that is gone. */
    fun removeShortcutsOf(packageName: String, userSerial: Long): HomeLayout =
        copy(items = items.filterNot { it is ShortcutItem && it.packageName == packageName && it.userSerial == userSerial })

    fun widgets(): List<WidgetItem> = items.filterIsInstance<WidgetItem>()

    /** Drops widgets whose provider app ([packageName] in profile [userSerial]) is gone. */
    fun removeWidgetsOf(packageName: String, userSerial: Long): HomeLayout =
        copy(items = items.filterNot { it is WidgetItem && it.providerPackage == packageName && it.userSerial == userSerial })

    internal fun HomeItem.floats() = this is WidgetItem && provider.startsWith("aura/")

    private fun HomeItem.fitted(cols: Int, rows: Int): HomeItem =
        if (this is WidgetItem) copy(spanX = spanX.coerceIn(1, cols), spanY = spanY.coerceIn(1, rows)) else this

    companion object {
        const val MAX_DOCK = 5
    }
}
