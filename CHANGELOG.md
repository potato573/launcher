# Changelog

## 0.33.0-dev (in progress; not yet verified by a build or on a device)

### Backup
- Backup format version 2 stores the portrait and landscape homes separately (`layouts.portrait`, `layouts.landscape`). Version 1 files still import; their single layout goes to portrait and the existing landscape home is left untouched.
- Export includes the landscape home only when it exists, so exporting never creates it.
- Restore is planned completely (`BackupRestore.plan`) before settings or layouts change; a rejected, oversized or failing file changes nothing.
- The restore message adds "landscape home restored too" when it applies.

### Fixed
- Apps that exist only in the landscape home are now cleaned up after an uninstall that happened while AURA was not running.
- Applying a ready-made theme while the phone was sideways overwrote the landscape grid and icon size instead of the portrait ones.

### Changed
- Ready-made themes: the look (light mode, accent) is separate from the compact setup (4 × 6 portrait grid, smallest clock and icons) and from filling the home. The theme screen has a switch for each and the confirmation names what will change. Defaults keep the previous behaviour.
- Repeated colour literals (ink on wallpaper, danger red, default accent, picker gradient) replaced by `DesignTokens` with identical values; no visual change intended.

### Tests fixed
- `BadgesTest.iconThemeIdsResolve` and `LauncherSmokeTest.holdingTheClockPicksAnotherStyle` were already out of date in 0.32.1 (the custom icon theme has no preset; the clock picker has 18 styles, not 10). They now follow the code.

- `LauncherSmokeTest.layoutSurvivesProcessRestart` was flaky since 0.32.1: it saved an app from a package that is not installed, and the launcher's one-time cleanup of uninstalled apps removed it whenever the app list loaded after the save. It now uses the app's own (installed) package.

- Lint: three `MissingPermission` errors in `WallpaperBlur` (reading the system wallpaper) were reported by the CI lint, which is newer than the one used for the old report. The reads were already inside `try/catch (Throwable)` with fallbacks, so the two functions are annotated `@SuppressLint("MissingPermission")` with a comment saying why. No behaviour change.

### CI
- When lint fails, the workflow now prints every lint error in the log and uploads `app/stdout` with the reports.
- Gradle steps retry only when a dependency download fails (rate limit, timeout); a compile error or failing test fails at once.

### Added
- Tests: backup v1/v2 codec, restore planning (missing apps, stale widgets, per-orientation reflow), bounded file reading, design tokens, theme setup in portrait and landscape.
- `docs/AURA-design-token-plan.md`, `docs/AURA-0.33.0-verification.md`, backup/token/theme rules in `RULES.md`.

### Known limitations
- Release builds are still signed with the debug key.
- No reduced-motion or font-scale handling yet; accessibility labels are incomplete (31 `contentDescription` for about 50 UI files).
- Wallpaper pictures and tilt pictures are not part of a backup.
- Theme Studio, Layout Studio and Widget Studio are planned follow-ups and are not started.
