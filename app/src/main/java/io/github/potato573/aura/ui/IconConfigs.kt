package io.github.potato573.aura.ui

import io.github.potato573.aura.data.IconCache
import io.github.potato573.aura.data.Settings
import io.github.potato573.aura.model.IconTheme

/** The icon look the settings describe; shared by the home screen and the previews. */
fun iconConfigOf(settings: Settings, palette: Palette): IconCache.IconConfig = IconCache.IconConfig(
    shape = settings.iconShape,
    pack = settings.iconPack,
    themed = settings.themedIcons,
    keepGames = settings.keepGameIcons,
    customColor = settings.iconCustomColor,
    tint = settings.iconTint,
    accentTint = IconTheme.fromAccent(palette.accent, palette.isDark),
)
