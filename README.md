# AURA

A minimal, fast Android home screen. Kotlin on the plain Android framework: no AndroidX,
no Compose, no third-party libraries. minSdk 26 (Android 8.0), targetSdk 35.

## What works today
- **Default launcher** through the HOME intent; on Android 10+ AURA asks for the Home role
  with the system dialog (Settings › Default home app, or the card on the home screen).
- **Home screen**: clock and date (tap to open alarms / calendar), paged favourites grid,
  page dots, translucent dock (up to 5 apps), search pill.
- **App drawer**: swipe up anywhere on home, the sheet follows your finger and a spring
  carries the release velocity. Instant search (accents and case ignored, word prefixes,
  initials like `ytm`, typo-tolerant subsequences); Enter opens the top result,
  or searches the web when nothing matches.
- **Long press** an app: its shortcuts (when AURA is the default launcher), Add to Home /
  Remove, App info, Hide, Uninstall. Long press empty space: Wallpaper, Settings.
- **Hidden apps**: removed from the drawer; optionally also left out of search.
- **App lock**: chosen apps ask for the phone's screen lock (PIN, pattern, fingerprint) before
  they open from AURA. Opening them another way (recents, notifications) is not locked.
- **Drawer categories**: chips (Games, Social, Media, Photos, Productivity, News & maps, Other)
  from the category each app declares; hold a chip to turn it into a folder on home.
  The letter strip ripples, dims non-matching apps and swells the matching ones.
- **Search**: apps, sums, system settings pages, the web and (optional) contacts.
- **Settings**: theme (auto/light/dark), accent colour, icon size, home grid columns and rows,
  drawer columns, labels, clock, search bar, dock, keyboard-on-open.
- **Backup / restore** of both home layouts (portrait and landscape, including AURA's own
  widgets), settings, hidden and locked apps and per-app icon/name choices to a JSON file
  (system file picker, no storage permission). A file is fully checked before anything changes,
  so a damaged or oversized file leaves your launcher as it was. Older (version 1) backups still
  restore: they carry one layout, which goes to portrait, and your landscape home is left alone.
  After a restore AURA says what came back and what could not: apps not installed on this phone,
  and widgets from other apps (their ids belong to the old install). Wallpaper pictures are not
  part of a backup.
- **App usage**: screen time per app for today and the last 7 days (needs usage access).
- Work profile apps (badged), live updates on install/uninstall, wallpaper parallax across
  pages, text colour that adapts to light wallpapers. English and Indonesian.

### AURA's own widgets (grid items, move and resize like any widget)
- **Clock faces**: long press the clock to pick one of ten and set its size.
- **Music player** for whatever is playing.
- **Calendar**: month view; with calendar access, dots on days with events and a tap lists the
  coming events.
- **Weather**: current temperature, sky, place and today's high/low from Open-Meteo (free, no
  key). Only the rough (coarse) location is sent, rounded to about 1 km; refreshed at most every
  30 minutes, last reading kept for offline.

Edge-swipe gesture navigation was removed; the home-screen gestures (swipes, pinch and the others)
remain under Settings › Home gestures.

### Not included on purpose
- Voice search, a file search (would need access to all files) and an own notification centre
  (the system shade already does it).
- The uninstall confirmation is the system's own dialog; Android does not let a launcher
  replace or skip it.

## Design notes
- Motion uses an analytic spring (`anim/Spring.kt`): the same curve at 60, 90 and 120 Hz,
  driven by `Choreographer`, stopping as soon as it rests. On Android 15 the launcher asks for
  the high refresh rate only while something moves.
- Icons are rendered once to hardware bitmaps at their on-screen size and kept in an LRU cache.
- Layout is an immutable model (`model/HomeLayout.kt`) written atomically off the UI thread.

## Ready-made themes
Settings › Ready-made themes sets the wallpaper and accent colour. Two separate switches decide
whether it also applies the compact setup (4 × 6 portrait grid, smallest clock and icons) and
whether it replaces the home with key apps; the confirmation lists exactly what will change.

## More
- `RULES.md`: project rules (backup format, design tokens, themes, permissions).
- `docs/AURA-design-token-plan.md`: colour/type/spacing inventory and migration plan.
- `docs/AURA-0.33.0-verification.md`: what is verified, and the device checklist.
- `CHANGELOG.md`.

## Build
- `./gradlew testDebugUnitTest` – JVM unit tests and Robolectric smoke tests.
- `./gradlew assembleDebug` – APK in `app/build/outputs/apk/debug/`.
- GitHub Actions builds every pull request: download **AURA-apks** from the run page.

## Use as your launcher
Install the APK, press Home and choose **AURA** › **Always**, or open AURA and tap
**Set as default**.
