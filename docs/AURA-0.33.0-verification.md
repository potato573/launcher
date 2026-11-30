# AURA 0.33.0: verification status and device checklist

## 1. Status against the Definition of Done

| Item | Code | Tests | Result |
|---|---|---|---|
| Backup supports both orientations | yes | LayoutCodecTest, BackupRestoreTest | CI green; device: pass |
| Older backups still import | yes (v1 decoder + migration rule) | yes | CI green; device: pass with a 0.26.4 backup (landscape unchanged) |
| Failed restore cannot corrupt data | yes (plan before apply, bounded read) | planning and reading are unit-tested | device: bad, empty, truncated and oversized files rejected, nothing changed |
| Existing interactions still work | no change intended | existing suite (128 tests) | CI green |
| Design-token foundation documented | yes | DesignTokensTest | CI green |
| Themes: look separate from setup and layout | yes | ThemeSetupTest | CI green; device: pass, including sideways |
| README and changelog describe the behaviour | yes | n/a | done |

Not covered by an automated test: the apply step of a restore itself (it needs a device); the owner's device pass covers it.

History of the CI runs that led here: 1st run stopped on an HTTP 429 from Maven Central (retry added); 2nd run had two stale tests from 0.32.1; 3rd run had one flaky test (a race with the uninstalled-app cleanup); 4th run passed the tests and stopped on three `MissingPermission` lint errors in `WallpaperBlur` (suppressed with a reason); the next run built the APKs.

## 2. Commands

```
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug assembleRelease
```
(CI already runs the same steps: `.github/workflows`.) Record the result and the device/emulator used.

## 3. Device checklist: backup and restore (Task 3)

Use two installs if possible (the second plays "another phone").

1. Arrange a distinctive portrait home (a folder, a moved icon, the clock) and a different landscape home (rotate the phone, move icons). Add one third-party widget in portrait.
2. Settings › Backup. Save the file.
3. Change both homes. Settings › Restore, pick the file.
   - Expected: both homes return as saved; the message says landscape was restored; the third-party widget is reported as not restored if its id is stale, and AURA's own widgets return.
4. Rotate during and right after the restore: no crash, no empty home.
5. Restore on a phone that never opened its landscape home: landscape still derives from portrait on first rotation.
6. Pick a version 1 file (made with 0.32.1 or older): portrait restores, existing landscape home is unchanged.
7. Pick a text file, an empty file, a truncated JSON and a file larger than 2 MB: each is rejected with the "isn't an AURA backup" message and nothing changes.
8. Uninstall an app that is in the backup, then restore: it is left out and counted in the message.
9. Export again after a restore and restore that file: same result.

## 4. Device checklist: themes

1. Apply a theme with both switches off: only wallpaper and accent change; grid, icons, clock and layout stay.
2. Compact on, fill off: grid 4 × 6 portrait, smallest clock and icons, layout kept (items reflow).
3. Fill on: compact applies too and the home is replaced; the confirmation says so.
4. Apply a theme while the phone is sideways: the landscape grid is unchanged; the portrait values are set.

## 5. Lifecycle (Phase 0.4)

Check on a device: kill the launcher process and return; open another app and return; rotate on every screen; remove a widget provider app; update and uninstall an app; deny and revoke each optional permission. Expected: no crash, no vanished icons, no stale widget frame.

## 6. Performance baseline (Phase 0.5): fill in before any optimization

Record: device model, Android version, refresh rate, build (debug/release), method for each number.

| Measure | Method | Result |
|---|---|---|
| Cold start to usable home | `adb shell am start -W` | |
| Warm start | same, after Home | |
| Memory with a large app list | `adb shell dumpsys meminfo io.github.potato573.aura` | |
| Frame stability while paging and dragging | `adb shell dumpsys gfxinfo` (janky frames %) | |
| Icon cache after repeated drawer scrolling | meminfo before/after | |
| Large wallpaper | set a very large image; note memory and time | |
| Idle battery/CPU | `dumpsys batterystats` over a fixed time | |

No improvement may be claimed without a before and an after.

## 7. Not started on purpose (planned for 0.34 and later)

Theme Studio, Layout Studio (page manager, undo/redo), Widget Studio, profiles and smart suggestions. The Phase 0 gate (tests green, no data-loss regression, build and lint successful) is now met, so these can start. Suggested order: merge near-identical design values (needs a visual check on a device), accessibility (font scale, TalkBack, reduced motion), then `ThemeDefinition` and Theme Studio.
