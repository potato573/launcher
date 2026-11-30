package io.github.potato573.aura

import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.model.ThemePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A ready-made theme is a look; the compact setup is separate and always writes the portrait values. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeSetupTest {
    private val app get() = AuraApp.of(RuntimeEnvironment.getApplication())

    @Test fun applyingTheLookLeavesGridClockAndIconsAlone() {
        val s = app.settings
        s.setPortraitGrid(5, 5)
        s.clockScale = 120
        s.setPortraitIconScale(110)
        val preset = ThemePresets.ALL[1]
        app.applyThemeSettings(preset)
        assertEquals(preset.accent, s.accent)
        assertEquals(Settings.Theme.LIGHT, s.theme)
        assertEquals(5, s.portraitColumns)
        assertEquals(5, s.portraitRows)
        assertEquals(120, s.clockScale)
        assertEquals(110, s.portraitIconScale)
    }

    @Test fun customIconColourDefaultIsUnchanged() {
        assertEquals(0xFF3D6BE0.toInt(), Settings.DEFAULT_ICON_CUSTOM)
        assertEquals(Settings.DEFAULT_ICON_CUSTOM, app.settings.iconCustomColor)
    }

    @Test fun compactSetupSetsPortraitValues() {
        app.applyCompactSetup()
        assertEquals(ThemePresets.COLUMNS, app.settings.portraitColumns)
        assertEquals(ThemePresets.ROWS, app.settings.portraitRows)
        assertEquals(Settings.MIN_CLOCK_SCALE, app.settings.clockScale)
        assertEquals(Settings.MIN_ICON_SCALE, app.settings.portraitIconScale)
    }
}

/** The old setters followed the current orientation, so a sideways phone got its landscape grid overwritten. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "land")
class ThemeSetupLandscapeTest {
    @Test fun compactSetupDoesNotTouchTheLandscapeGrid() {
        val app = AuraApp.of(RuntimeEnvironment.getApplication())
        assertTrue(app.settings.isLandscape)
        val before = app.settings.landscapeColumns to app.settings.landscapeRows
        app.applyCompactSetup()
        assertEquals(before, app.settings.landscapeColumns to app.settings.landscapeRows)
        assertEquals(ThemePresets.COLUMNS, app.settings.portraitColumns)
        assertEquals(ThemePresets.ROWS, app.settings.portraitRows)
    }
}
