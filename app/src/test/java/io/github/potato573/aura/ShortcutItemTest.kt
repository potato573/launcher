package io.github.potato573.aura

import io.github.potato573.aura.data.LayoutCodec
import io.github.potato573.aura.model.Cell
import io.github.potato573.aura.model.DropLogic
import io.github.potato573.aura.model.HomeLayout
import io.github.potato573.aura.model.ShortcutItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutItemTest {

    private fun layout() = HomeLayout().addShortcut("com.example", "site1", 0L, "Site", 4, 5)

    @Test
    fun survivesSaveAndLoad() {
        val back = LayoutCodec.decode(LayoutCodec.encode(layout()))
        val s = back.items.single() as ShortcutItem
        assertEquals("com.example", s.packageName)
        assertEquals("site1", s.shortcutId)
        assertEquals("Site", s.label)
    }

    @Test
    fun samePinnedShortcutIsNotAddedTwice() {
        assertEquals(1, layout().addShortcut("com.example", "site1", 0L, "Site", 4, 5).items.size)
    }

    @Test
    fun goesWhenItsAppIsRemoved() {
        assertTrue(layout().removeShortcutsOf("com.example", 0L).items.isEmpty())
        assertEquals(1, layout().removeShortcutsOf("other", 0L).items.size)
    }

    @Test
    fun movesOnlyToEmptyCells() {
        val l = layout().addShortcut("com.example", "site2", 0L, "Two", 4, 5)
        val first = l.items.first()
        val second = l.items.last()
        assertNull(DropLogic.apply(l, DropLogic.Source.Grid(first.id), DropLogic.Target.OnCell(second.cell), 4, 5, "F"))
        val moved = DropLogic.apply(l, DropLogic.Source.Grid(first.id), DropLogic.Target.OnCell(Cell(0, 3, 4)), 4, 5, "F")
        assertNotNull(moved)
        assertEquals(Cell(0, 3, 4), moved!!.item(first.id)!!.cell)
    }
}
