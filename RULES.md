# AURA project rules

Short rules every change follows. Add to this file when a decision should outlive one session.

## Delivery
- Every change ships as an APK named `AURA-<versionName>.apk`; bump `versionCode` and `versionName` in `app/build.gradle*` first.
- Say honestly what was and was not tested on a device.
- Replies and app strings are Indonesian first (`values-in`), English in `values`. Add both.

## Permissions
Hard-to-grant permissions (restricted settings, special access, battery, overlay, notification access) must be easy for a first-time user. The rule:

1. **One row, one tap.** A permission has exactly one settings row. Never add a separate "guide" or "how to" button next to "enable".
2. **The row decides.** If the permission is on (or the system gives no trouble), the row opens the system screen that manages it. If it is off, the row starts a numbered guide: Step 1, Step 2, ... and the **last step is the real "Enable" button**. The person is never left wondering where to go back to.
3. **Show state.** The row summary says on/off and refreshes in `onResume`.
4. **Self-closing.** The guide closes by itself when the permission turns on while the person was away, with a short toast.
5. **Skippable.** Every step but the last has "Skip to the end" (step 1) or "Back"; people who did it before can go straight to Enable.
6. **How to add one.** Declare a `Permission` in `ui/PermissionGuide.kt` (granted check, steps, last step, enable intent), call `PermissionFlow.start(activity, permission)` from the row, and `PermissionFlow.onResume(activity, permission)` from the screen's `onResume`. Add the step strings in both languages. Do not write a new dialog.
7. Features that need a permission must work (hidden, not broken) when it is missing, and explain what it unlocks next to the row.

## Settings
- Light settings (`music_*`, `clock_*`) apply through `applyClockMusic()`; everything else through `applySettings()`. A new setting key goes in `Settings` export and import validation.
- Settings changed while the launcher is not resumed set `settingsDirty`.

## Icons
- Games keep their own icon by default (`keepGameIcons`). Only a per-app choice by the user overrides it.

## Tilt wallpaper
- A picture-based feature, not a permission one: it needs no permission (motion sensors are normal-protection). It stays off until the user turns it on and fills at least one slot.
- Sensor runs only between `onResume` and `onPause` of the launcher; pictures are held in memory only while the feature is on (`TiltWallpaperStore.release()` otherwise).
- The maths lives in `model/TiltMath.kt` (pure, tested in `TiltMathTest`). Settings keys `tilt_*` are in `Settings` export/import.
- Backups carry the settings, not the pictures; after a restore the slots are empty and the view stays hidden.

## Backup
- Format `aura-backup` version 2 keeps `layouts.portrait` and `layouts.landscape` (each in the `LayoutCodec.encode` form). Version 1 (single `layout` = portrait) is still read.
- Landscape is exported only when its file exists (asking for it would create it). A backup without landscape leaves the current landscape home untouched on restore.
- A restore validates and plans everything in `BackupRestore.plan` before it changes settings or layouts; a rejected file changes nothing.

## Design tokens
- Theme-dependent colours live in `ui/Palette.kt`; shared fixed values (ink on wallpaper, danger, default accent, picker gradient, radius/spacing/type scales) live in `ui/DesignTokens.kt`. Use them instead of new literals.
- A literal that already has a token is replaced only when the value is identical. Merging near-identical values (other blues, 12.5/13.5 sp, radii) changes the look and needs a check on a device in light and dark.
- Plan and inventory: `docs/AURA-design-token-plan.md`.

## Ready-made themes
- `AuraApp.applyThemeSettings` changes only the look (light mode, accent). Grid, clock and icon sizes come from `applyCompactSetup`, and the home layout from `applyStarterLayout`; the theme screen offers both as separate switches and its confirmation lists exactly what will change.
- Setup code must write portrait values with `Settings.setPortraitGrid` / `setPortraitIconScale`, never `homeColumns`/`homeRows`/`iconScale` (those follow the current orientation).
- Radii use `Radius` (CONTROL 16, CARD 24, SHEET 28) and view text sizes use `TypeScale`; do not add new sizes next to them. Floating menus use `Palette.menuFill`.
