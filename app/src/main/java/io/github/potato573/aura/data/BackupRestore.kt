package io.github.potato573.aura.data

import io.github.potato573.aura.model.ComponentKey
import io.github.potato573.aura.model.HomeLayout
import io.github.potato573.aura.model.WidgetItem
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Turns a decoded backup into the layouts that will go live, without touching any live state.
 * Everything that can fail or be rejected happens here, so [BackupManager] only applies a
 * finished [Plan]. Pure Kotlin: it is unit-tested on the JVM.
 *
 * Version 1 migration rule: a v1 file has one layout, which is the portrait home. The landscape
 * home is left exactly as it is (and, when it was never opened, it is still derived from the
 * restored portrait home on first use). A restore never erases an existing landscape layout.
 */
object BackupRestore {

    /** A real backup is a few KB; anything bigger than this is refused instead of exhausting memory. */
    const val MAX_BYTES = 2 * 1024 * 1024

    /** Reads at most [maxBytes]; a longer stream is rejected as "too_large" before it is fully read. */
    @Throws(LayoutCodec.InvalidBackupException::class)
    fun readBounded(input: InputStream, maxBytes: Int = MAX_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw LayoutCodec.InvalidBackupException("too_large")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    data class Grid(val cols: Int, val rows: Int)

    /** What this phone looks like right now. [installed] is null while the app list is not loaded. */
    class Env(
        val installed: Set<ComponentKey>?,
        val aliveWidgetIds: Set<Int>,
        val portraitGrid: Grid,
        val landscapeGrid: Grid,
    )

    class Part(val layout: HomeLayout, val missingApps: Int, val lostWidgets: Int)

    class Plan(val portrait: Part, val landscape: Part?)

    fun plan(backup: LayoutCodec.Backup, env: Env): Plan {
        val grids = gridsAfterImport(backup.settings, env)
        return Plan(
            portrait = part(backup.layout, env, grids.first),
            landscape = backup.landscape?.let { part(it, env, grids.second) },
        )
    }

    /** The grid sizes the settings will have once the backup's settings are applied (clamped like Settings.import does). */
    fun gridsAfterImport(values: Map<String, Any>, env: Env): Pair<Grid, Grid> = Pair(
        grid(values, Settings.K_HOME_COLUMNS, Settings.K_HOME_ROWS, env.portraitGrid),
        grid(values, Settings.K_HOME_COLUMNS_LAND, Settings.K_HOME_ROWS_LAND, env.landscapeGrid),
    )

    fun grid(values: Map<String, Any>, colKey: String, rowKey: String, current: Grid) = Grid(
        ((values[colKey] as? Int) ?: current.cols).coerceIn(Settings.MIN_COLUMNS, Settings.MAX_COLUMNS),
        ((values[rowKey] as? Int) ?: current.rows).coerceIn(Settings.MIN_ROWS, Settings.MAX_ROWS),
    )

    private fun part(source: HomeLayout, env: Env, grid: Grid): Part {
        // Apps that are not installed here (a backup from another phone) are dropped so they do
        // not leave invisible, occupied cells behind.
        val restored = if (env.installed != null) source.retainApps(env.installed) else source
        // A widget from another app only survives when its id still belongs to this install.
        // AURA's own widgets (negative ids) always come back.
        val kept = restored.copy(items = restored.items.filterNot {
            it is WidgetItem && it.widgetId >= 0 && it.widgetId !in env.aliveWidgetIds
        })
        val layout = kept.reflow(grid.cols, grid.rows)
        return Part(
            layout = layout,
            missingApps = (source.allKeys().size - restored.allKeys().size).coerceAtLeast(0),
            lostWidgets = (restored.widgets().size - kept.widgets().size).coerceAtLeast(0),
        )
    }
}
