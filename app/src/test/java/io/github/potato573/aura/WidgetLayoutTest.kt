package io.github.potato573.aura

import io.github.potato573.aura.data.LayoutCodec
import io.github.potato573.aura.model.Cell
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.HomeLayout
import io.github.potato573.aura.model.WidgetItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {

    @Test
    fun ownWidgetLeavesIconsInPlaceAndAppsFitInItsEmptyCells() {
        var l = HomeLayout()
        val keys = (0 until 12).map { ComponentKey("p$it", "p$it.Main") }
        keys.forEach { l = l.addApp(it, 4, 4) }
        l = l.addWidget(-100, "aura/music", 0, 4, 1, 4, 4)
        val id = l.widgets().single().id
        val before = l.items.filter { it.id != id }.map { it.id to it.cell }
        l = l.placeWidgetPushing(id, Cell(0, 0, 0), 4, 1, 4, 4, 0, 0)
        assertEquals(Cell(0, 0, 0), l.item(id)!!.cell)
        assertEquals(before, l.items.filter { it.id != id }.map { it.id to it.cell })
        // Survives a reflow, and an app can be dropped into a cell the widget claims.
        l = l.reflow(4, 4)
        assertEquals(before.toSet(), l.items.filter { it.id != id }.map { it.id to it.cell }.toSet())
        val moved = l.items.first { it.cell == Cell(0, 0, 1) }
        l = l.move(moved.id, Cell(0, 1, 0)).let { if (it.item(moved.id)!!.cell == Cell(0, 1, 0)) it else l }
        val app = l.items.first { it.cell == Cell(0, 0, 0) && it.id != id }
        val drop = io.github.potato573.aura.model.DropLogic.apply(l, io.github.potato573.aura.model.DropLogic.Source.Grid(app.id),
            io.github.potato573.aura.model.DropLogic.Target.OnCell(Cell(0, 0, 3)), 4, 4, "F")
        assertEquals(true, drop != null)
    }

    @Test
    fun ownWidgetsShareCellsWithoutPushingEachOther() {
        var l = HomeLayout()
        l = l.addWidget(-101, "aura/clock", 0, 4, 2, 4, 6)
        val clock = l.widgets().single().id
        (0 until 16).forEach { l = l.addApp(ComponentKey("p$it", "p$it.Main"), 4, 6) }
        l = l.addWidget(-100, "aura/music", 0, 2, 2, 4, 6)
        val music = l.widgets().first { it.provider == "aura/music" }.id
        assertEquals(true, l.isAreaFree(Cell(0, 2, 0), 2, 2, 4, 6, ignoreId = music, floating = true))
        l = l.placeWidgetPushing(music, Cell(0, 2, 0), 2, 2, 4, 6, 0, 0)
        assertEquals(Cell(0, 0, 0), l.item(clock)!!.cell)
        assertEquals(Cell(0, 2, 0), l.item(music)!!.cell)
        l = l.reflow(4, 6)
        assertEquals(Cell(0, 0, 0), l.item(clock)!!.cell)
        assertEquals(Cell(0, 2, 0), l.item(music)!!.cell)
        assertEquals(1, l.pageCount)
    }

    @Test
    fun savedLayoutKeepsIconsUnderOwnWidgetAreaAfterReload() {
        var l = HomeLayout()
        (0 until 8).forEach { l = l.addApp(ComponentKey("p$it", "p$it.Main"), 4, 6) }
        l = l.addWidget(-101, "aura/clock", 0, 4, 2, 4, 6)
        val clock = l.widgets().single().id
        l = l.placeWidgetPushing(clock, Cell(0, 0, 0), 4, 2, 4, 6, 0, 0)
        val back = io.github.potato573.aura.data.LayoutCodec.decode(io.github.potato573.aura.data.LayoutCodec.encode(l))
        assertEquals(l.items.size, back.items.size)
        assertEquals(l.items.map { it.id to it.cell }.toSet(), back.items.map { it.id to it.cell }.toSet())
    }

    @Test
    fun starterLayoutKeepsAppsAndDockWithClockOnTop() {
        var l = HomeLayout()
        val dock = (0 until 4).map { ComponentKey("d$it", "d$it.Main") }
        dock.forEach { l = l.addToDock(it, HomeLayout.MAX_DOCK) }
        val keys = (0 until 16).map { ComponentKey("p$it", "p$it.Main") }
        keys.take(4 * (6 - 2)).forEach { l = l.addApp(it, 4, 6) }
        l = l.insertWidgetRow(-101, "aura/clock", 4, 2, 0, 4, 6)
        assertEquals(4, l.dock.size)
        assertEquals(16, l.items.count { it is io.github.potato573.aura.model.AppItem })
        assertEquals(1, l.pageCount)
        val coded = LayoutCodec.decode(LayoutCodec.encode(l))
        assertEquals(16, coded.items.count { it is io.github.potato573.aura.model.AppItem })
        assertEquals(4, coded.dock.size)
    }

    @Test
    fun widgetRowAtTopPushesIconsDownAndOverflowMovesOn() {
        // 4 x 3 grid, full first page: a 2-row clock at the top leaves room for one row of icons.
        var l = HomeLayout()
        val keys = (0 until 12).map { ComponentKey("p$it", "p$it.Main") }
        keys.forEach { l = l.addApp(it, 4, 3) }
        l = l.insertWidgetRow(-101, "aura/clock", 4, 2, 0, 4, 3)
        val clock = l.widgets().single()
        assertEquals(Cell(0, 0, 0), clock.cell)
        // The first row of icons now sits on row 2; the other eight went to the next page.
        assertEquals(Cell(0, 0, 2), l.items.first { it is io.github.potato573.aura.model.AppItem && it.key == keys[0] }.cell)
        assertEquals(12, l.items.count { it is io.github.potato573.aura.model.AppItem })
        assertEquals(8, l.itemsOn(1).size)
        // No two items share a cell.
        val cells = l.items.flatMap { i -> (0 until i.spanX).flatMap { dx -> (0 until i.spanY).map { dy -> Cell(i.cell.page, i.cell.x + dx, i.cell.y + dy) } } }
        assertEquals(cells.size, cells.toSet().size)
        // A second insert of the same widget changes nothing.
        assertEquals(l, l.insertWidgetRow(-101, "aura/clock", 4, 2, 0, 4, 3))
    }

    private val a = ComponentKey("a", "a.Main")
    private val b = ComponentKey("b", "b.Main")

    @Test
    fun widgetTakesSeveralCellsAndAppsFlowAround() {
        var l = HomeLayout().addWidget(7, "w/w.P", 0, 4, 2, 4, 4)
        val w = l.widgets().single()
        assertEquals(Cell(0, 0, 0), w.cell)
        assertEquals(w, l.itemAt(Cell(0, 3, 1)))
        l = l.addApp(a, 4, 4)
        assertEquals(Cell(0, 0, 2), l.items.last().cell)
        // Dropping an app inside the widget's area is refused.
        assertEquals(l, l.addAppAt(b, Cell(0, 2, 1)))
    }

    @Test
    fun placeWidgetChecksTheArea() {
        var l = HomeLayout().addWidget(7, "w/w.P", 0, 2, 2, 4, 4).addAppAt(a, Cell(0, 3, 0))
        val id = l.widgets().single().id
        assertEquals(l, l.placeWidget(id, Cell(0, 2, 0), 2, 2, 4, 4))
        assertEquals(l, l.placeWidget(id, Cell(0, 0, 0), 5, 2, 4, 4))
        l = l.placeWidget(id, Cell(0, 0, 1), 3, 3, 4, 4)
        assertEquals(3, l.widgets().single().spanX)
        assertTrue(l.isAreaFree(Cell(0, 0, 0), 3, 1, 4, 4))
        assertFalse(l.isAreaFree(Cell(0, 2, 0), 2, 1, 4, 4))
    }

    @Test
    fun widgetsNeverSwapWithIcons() {
        val l = HomeLayout().addWidget(7, "w/w.P", 0, 2, 2, 4, 4).addAppAt(a, Cell(0, 3, 3))
        val app = l.items.last()
        assertEquals(l, l.move(app.id, Cell(0, 1, 1)))
    }

    @Test
    fun smallerGridKeepsWidgetsOnScreen() {
        val l = HomeLayout().addWidget(7, "w/w.P", 0, 5, 2, 5, 5).reflow(4, 4)
        val w = l.widgets().single()
        assertEquals(4, w.spanX)
        assertTrue(w.cell.x + w.spanX <= 4)
    }

    @Test
    fun codecKeepsWidgetsAndSkipsOverlaps() {
        val l = HomeLayout().addWidget(7, "w/w.P", 3, 2, 2, 4, 4).addApp(a, 4, 4)
        val back = LayoutCodec.decode(LayoutCodec.encode(l))
        assertEquals(l.widgets(), back.widgets())
        val json = LayoutCodec.encode(l)
        json.getJSONArray("items").put(org.json.JSONObject().put("id", 99).put("page", 0).put("x", 1).put("y", 1).put("type", "app").put("key", "b/b.Main#0"))
        assertFalse(LayoutCodec.decode(json).contains(b))
    }

    @Test
    fun removingTheProviderAppRemovesItsWidgets() {
        val l = HomeLayout().addWidget(7, "w/w.P", 0, 2, 2, 4, 4).removeWidgetsOf("w", 0)
        assertTrue(l.widgets().isEmpty())
        assertTrue(l.items.none { it is WidgetItem })
    }
}
