# Atrium

A black and white Android launcher with no icons. The home screen is the date, the time and a few favorite apps written out as text. Everything else is one swipe away in search.

It's plain Kotlin on top of the Android framework views. No Compose, no XML layouts, no AndroidX. The animations run on a small spring I wrote on top of `Choreographer`, so a fling keeps the speed your finger had when you let go.

There are no screenshots yet. It needs a phone or emulator to capture.

## Using it

Swipe down anywhere on the home screen to open search. The keyboard comes up and the search bar rides on top of it as it slides in. Results stack upward from the search bar, with the best match at the bottom right where your thumb is.

Results are split into three columns: Apps, Contacts and Search. Swipe left or right to move between them. Whichever column has the best match slides to the middle on its own (on a tie, Contacts beats Apps, and Apps beats Search). Pressing the search key on the keyboard opens the top result of the column in the middle.

The Search column lists your query for each search provider that's installed and turned on: Web (Google), YouTube, Spotify, Maps and Play Store.

Other gestures:

- Long-press an app (in results or on the home screen) for App info and to add it to or remove it from favorites.
- Long-press empty space on the home screen to open settings.
- Back closes whatever is open: the popup, settings, then search.

The favorites start as YouTube, PhonePe, Spotify and WhatsApp if you have them, because that's what I use. Change them with the long-press menu.

Settings has a toggle to hide the status bar, a shortcut to the system "default home app" screen, on/off and ordering for the search providers, a blur toggle, animation speed (0.75x, 1x, 1.5x) and the contacts permission request.

## How search matches

The code is in `Fzf.kt`, but it isn't an fzf port anymore. A query that appears anywhere in the name wins, with extra points for matching at the start of the name or the start of a word. If nothing matches exactly, it allows one typo (one letter added, missing or wrong) against the start of any word in the name, so "spotfy" still finds Spotify and "whatsap" finds WhatsApp. Typo matching needs at least two typed letters, otherwise every app would match the first keystroke.

Contacts are searched by name, and by number if your query has digits in it. Contacts only show up after you grant the permission from settings.

## Controlling it over adb

There's a broadcast receiver for poking at the launcher from a computer. It needs the `DUMP` permission, which adb shell has and normal apps don't, so only adb can use it.

```bash
adb shell am broadcast -a com.atrium.launcher.CLI --es cmd "help"
adb shell am broadcast -a com.atrium.launcher.CLI --es cmd "search spotify"
adb shell am broadcast -a com.atrium.launcher.CLI --es cmd "set_setting anim_speed 1.5"
```

The output comes back in the broadcast result data. Commands: `status`, `search <query>`, `open_app <name|package>`, `list_favorites`, `add_favorite <name|package>`, `remove_favorite <name|package>`, `open_settings`, `close_settings`, `open_search [query]`, `close_search`, `get_setting <key>`, `set_setting <key> <value>`. The setting keys are `hide_status_bar`, `blur_enabled` and `anim_speed` (`get_setting` also knows `fallback_order`).

## Building

You need JDK 17+ and the Android SDK with platform 36. The Gradle wrapper is in the repo. The app needs Android 11 (API 30) or newer, and the blur only works on Android 12+.

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then press the home button and pick Atrium, or use the "Default Launcher Settings" entry in its settings.

## Where things are

All the code is in `app/src/main/java/com/atrium/launcher/`:

- `HomeRoot.kt` has the home screen, search columns, gestures and keyboard tracking.
- `Search.kt` has the app, contact and fallback providers and the column ranking.
- `Fzf.kt` is the matcher described above.
- `AppIndex.kt` lists installed apps through `LauncherApps` and stores favorites.
- `Spring.kt` is the spring animation.
- `SettingsModel.kt`, `SettingsColumnView.kt` and `LauncherSettings.kt` are the settings tree, its view and the saved preferences.
- `AtriumCliReceiver.kt` is the adb receiver.

## License

MIT, see [LICENSE](LICENSE).
