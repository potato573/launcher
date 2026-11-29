package io.github.potato573.aura

import io.github.potato573.aura.data.BackupRestore
import io.github.potato573.aura.data.BackupRestore.Grid
import io.github.potato573.aura.data.LayoutCodec
import io.github.potato573.aura.model.Cell
import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.HomeLayout
import io.github.potato573.aura.model.WidgetItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreTest {
    private fun k(n: Int) = ComponentKey("p$n", "p$n.Main", 0L)

    private fun env(installed: Set<ComponentKey>? = (1..9).map(::k).toSet(), alive: Set<Int> = emptySet()) =
        BackupRestore.Env(installed, alive, Grid(4, 4), Grid(7, 3))

    private fun backup(portrait: HomeLayout, landscape: HomeLayout? = null, settings: Map<String, Any> = emptyMap()) =
        LayoutCodec.Backup(portrait, settings, emptySet(), emptyMap(), landscape)

    @Test fun restoresBothOrientationsIndependently() {
        val p = HomeLayout().addApp(k(1), 4, 4).addApp(k(2), 4, 4)
        val l = HomeLayout().addApp(k(3), 7, 3)
        val plan = BackupRestore.plan(backup(p, l), env())
        assertEquals(setOf(k(1), k(2)), plan.portrait.layout.allKeys())
        assertEquals(setOf(k(3)), plan.landscape!!.layout.allKeys())
    }

    @Test fun v1StyleBackupLeavesLandscapeAlone() {
        val plan = BackupRestore.plan(backup(HomeLayout().addApp(k(1), 4, 4)), env())
        assertNull(plan.landscape)
    }

    @Test fun missingAppsAreDroppedAndCountedPerLayout() {
        val p = HomeLayout().addApp(k(1), 4, 4).addApp(k(50), 4, 4)
        val l = HomeLayout().addApp(k(51), 7, 3).addToDock(k(52), 5)
        val plan = BackupRestore.plan(backup(p, l), env())
        assertEquals(setOf(k(1)), plan.portrait.layout.allKeys())
        assertEquals(1, plan.portrait.missingApps)
        assertEquals(0, plan.landscape!!.layout.allKeys().size)
        assertEquals(2, plan.landscape!!.missingApps)
    }

    @Test fun appListNotLoadedKeepsEverything() {
        val p = HomeLayout().addApp(k(50), 4, 4)
        val plan = BackupRestore.plan(backup(p), env(installed = null))
        assertEquals(setOf(k(50)), plan.portrait.layout.allKeys())
        assertEquals(0, plan.portrait.missingApps)
    }

    @Test fun staleThirdPartyWidgetIsDroppedButOwnAndAliveOnesStay() {
        val l = HomeLayout()
            .addWidget(-100, "aura/clock", 0, 4, 2, 4, 4)
            .addWidget(7, "other.app/.Widget", 0, 2, 2, 4, 4)
            .addWidget(8, "alive.app/.Widget", 0, 2, 2, 4, 4)
        val plan = BackupRestore.plan(backup(l), env(alive = setOf(8)))
        val ids = plan.portrait.layout.widgets().map(WidgetItem::widgetId).toSet()
        assertEquals(setOf(-100, 8), ids)
        assertEquals(1, plan.portrait.lostWidgets)
    }

    @Test fun eachLayoutIsReflowedToItsOwnGrid() {
        val wide = HomeLayout().addAppAt(k(1), Cell(0, 6, 0))
        val plan = BackupRestore.plan(backup(wide, wide), env())
        assertTrue(plan.portrait.layout.items.all { it.cell.x < 4 })
        assertEquals(Cell(0, 6, 0), plan.landscape!!.layout.items.single().cell)
    }

    @Test fun backupSettingsDecideTheGridUsedForReflow() {
        val wide = HomeLayout().addAppAt(k(1), Cell(0, 6, 0))
        val plan = BackupRestore.plan(backup(wide, settings = mapOf("home_columns" to 8)), env())
        assertEquals(Cell(0, 6, 0), plan.portrait.layout.items.single().cell)
        // Out-of-range values are clamped like Settings.import does.
        val g = BackupRestore.grid(mapOf("home_columns" to 99, "home_rows" to 0), "home_columns", "home_rows", Grid(4, 4))
        assertEquals(Grid(8, 3), g)
    }

    @Test fun emptyLandscapeStaysAValidLayout() {
        val plan = BackupRestore.plan(backup(HomeLayout().addApp(k(1), 4, 4), HomeLayout()), env())
        assertEquals(HomeLayout(), plan.landscape!!.layout)
        assertFalse(plan.landscape!!.layout.pageCount < 1)
    }

    @Test fun oversizedFileIsRejectedWithoutReadingItAll() {
        val big = java.io.ByteArrayInputStream(ByteArray(BackupRestore.MAX_BYTES + 1))
        try {
            BackupRestore.readBounded(big)
            org.junit.Assert.fail("accepted an oversized file")
        } catch (e: LayoutCodec.InvalidBackupException) {
            assertEquals("too_large", e.message)
        }
    }

    @Test fun fileAtTheLimitIsAccepted() {
        val bytes = ByteArray(BackupRestore.MAX_BYTES) { 'a'.code.toByte() }
        assertEquals(bytes.size, BackupRestore.readBounded(java.io.ByteArrayInputStream(bytes)).size)
    }

    @Test fun unreadableStreamFailsInsteadOfReturningPartialData() {
        val broken = object : java.io.InputStream() {
            override fun read(): Int = throw java.io.IOException("gone")
            override fun read(b: ByteArray): Int = throw java.io.IOException("gone")
        }
        try {
            BackupRestore.readBounded(broken)
            org.junit.Assert.fail("returned data from a broken stream")
        } catch (e: java.io.IOException) {
        }
    }
}

