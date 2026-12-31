# Da Fig

<p align="center"><img src="docs/images/logo.png" alt="Da Fig icon" width="140"></p>

Android app for the **D2** smartwatch only (Moyoung V2, firmware `MOY-B4E2-2.0.2`, JieLi),
a local alternative to Da Fit. Phase 1: no cloud, data stays on the phone. Phase 2: Nextcloud.

Style: monochrome LCD from **Terminal Signal** (IBM Plex Mono + Silkscreen, 1px frames,
12×12 pixel icons, `LcdMidnight` theme).

## Screenshots

| Heart rate | Sleep | Settings |
|---|---|---|
| ![Heart rate](docs/images/screenshot-heart.jpg) | ![Sleep](docs/images/screenshot-sleep.jpg) | ![Settings](docs/images/screenshot-settings.jpg) |

| Watchface | Style |
|---|---|
| ![Watchface](docs/images/screenshot-watchface.jpg) | ![Style](docs/images/screenshot-style.jpg) |

## Status: slices 1-6 (BLE, heart rate, sleep, settings, notifications, watchface)

- BLE scan filtered on name `D2` and service data `0x16` UUID `FEEA` (firmwareType, platform, chipId, function)
- GATT connection, MTU 512, notifications `FEE3`/`FEE1`/`2A37`
- reads `2A29` manufacturer (`MOYOUNG-V2`), `2A28` software revision, `2A24`/`2A27`/`2A25`, `2A19` battery
- commands `5A 00` / `5A 01` / `5A 08` (protocol name, watch firmware, app version)
- device screen with block battery and frame log
- **SETTINGS → NOTIFICATIONS** screen: listener access, forwarding switch, latest forwarded notifications
  (cmd `0x41`: extended types 8 WhatsApp, 17 Gmail, 20 Outlook, 53 Teams, 14 Telegram, 12 Messenger, 11 other apps;
  `0x1C 01` to enable "other apps"; text extraction from MessagingStyle/BigText/Gmail; 5-type test button)
- **SETTINGS** screen: screen (timeout and wrist-raise window), find watch (`0x61` phone→watch, ring/vibrate),
  find phone (`0x62` bidirectional, ring+vibrate), alarms (`B9`) and contacts (`F2`) stored in Room and synced
  with the watch
- **SLEEP** screen: night queries `33 03`/`33 04`, stage parser (light/deep/REM/awake), night timeline,
  last 7 nights history, stored in Room (`sleep_segment`)
- **HEART** screen: live measurement (cmd `6D 00`, `2A37` notifications), automatic measurement interval
  (Da Fit timing heart rate: cmd `0x1F` with 0/1/2/4/6 = off/5/10/20/30 min, state read with `0x2F` and
  shown in the "battito automatico" panel), today's 5-minute series (`35 00..03`), timestamped history
  (`AB 00`), stored in Room (`heart_rate`) and LCD chart of the day
- **app icon**: fig with clock (coloured adaptive icon + Android 13 monochrome layer; monochrome
  `ic_stat_dafig` for notification/status bar and glyph in screen headers)
- **volume and vibration**: at startup sends watch volume max/current (0x67 0D/0C = 15/15) so notifications
  are audible. "Find watch" sends 0x61 (ring) + 8 vibration pulses 0x53 0C every 500 ms (verified on D2).
  0xB8 (vibration intensity) is not supported by D2. Notification type mapping filtered to those supported
  by D2 (0..15,17,31,128), fallback type 11 "other apps" for Outlook/Teams/unknown apps (generic icon).
- **screen**: 30 s timeout (cmd 0x7D; values 5..30 s, D2 does not support "always on") and wrist-raise /
  quick view full day 00:00-23:59 (cmd 0x18 + 0x72). SCREEN panel in SETTINGS: 5/15/30 s choice,
  wrist on/off, custom from-to range (HH:MM), state read; applied automatically on connect.
  The step-goal panel has been removed.
- **UI feedback**: buttons (LcdSoftKey) invert immediately while pressed; status messages are toasts
  overlaid on top (LcdToast) and no longer move the layout.
- **background service** (`service/WatchService.kt`, foreground service `connectedDevice`): keeps the BLE
  connection and notification forwarding alive with the app closed/in background, automatic reconnect every ~7 s,
  persistent notification "Da Fig · Watch connesso", started from `MainActivity`, the listener and `BootReceiver`
  (BOOT_COMPLETED / MY_PACKAGE_REPLACED); needs POST_NOTIFICATIONS.
- **FACES** screen: watch custom watchface (slot 0). Layout read (`0x39`), layout send (`0x38`, md5 PNG in nibbles),
  background upload 240x240 + thumbnail 140x140 in RGB565 big-endian (154400 bytes) with protocol `n0.b`:
  `0x6E` length, `BA 01` packet length (10240), chunk requests `0x6E [idx BE2]`, writes to `FEE6` in 512-byte
  slices, CRC-16 `FEEA` check and stock background restore (md5 zero); watchface activation with cmd `0x19 [01]`
  after upload completion (verified on D2).
- **time & timezone sync**: on every connection sends cmd `0x31` (4-byte BE epoch, local wall time read as GMT+8,
  + `0x08`) and cmd `0xBB` (`07 00` + timezone offset LE4), like Da Fit (`syncTime`/`sendCurrentTimezone`).
- **BLE power saving**: background reconnect with exponential backoff 7→60 s, `autoConnect=true` (passive
  connection handled by the system), 10 s connection timeout; automatic data sync (HR series, HR history,
  sleep) runs in the BLE client on every connection, throttled to 120 s like Da Fit `syncTodayHeartRate`,
  so it also works with the app UI closed; the sync is marked done only after the series completes.
- **per-app notifications**: forwards only enabled apps (opt-in default: WhatsApp, Telegram, Messenger, Gmail,
  Messaging) with per-app toggles in SETTINGS→NOTIFICATIONS; Da Fit throttle 600 ms per package (5 s WhatsApp)
  and non-message category filter for the SMS type.
- **watchface format ("new" api 0x23)**: the Da Fit cloud watchface format was reverse-engineered
  (`docs/WATCHFACE-NEW-FORMAT.md`: every element type, RLE blobs, store upload fid `0x74`, commit `B4 11`);
  a "Digital Arc green" watchface was built and loaded on the D2 (green background, Silkscreen time with `:`,
  two-line date, battery ring, seconds/minutes/hours arcs on the perimeter). Tools in `tools/moyoung-newformat/`.

## Style (theme) — follows Terminal Signal by default

Da Fig supports several switchable styles (palette: background, ink, accent, dim):

- **default**: `follow` — reads the current Terminal Signal theme from the ContentProvider
  `content://com.minimo.launcher.theme/current` (columns: theme, label, dark, background,
  foreground, accent, dim, font, source) and updates on changes via ContentObserver.
  If the provider is unavailable (old Terminal Signal / not installed) it falls back to `LCD Midnight`.
- **presets**: LCD Classic, LCD Midnight, LCD Amber, LCD Terminal, LCD Ice, LCD Paper,
  Midnight, Dracula, Solarized Dark, Gruvbox (light/dark variants like Terminal Signal).
- **custom**: 4 editable `#RRGGBB` colours in the **STYLE** screen (from SETTINGS → change style).
- The explicit choice is stored in SharedPreferences (`style_choice`): `follow`, `preset:<id>` or
  `custom:<bg>,<ink>,<accent>,<dim>`. Clearing it / `follow` returns to following the launcher.

## Build

```
export JAVA_HOME=$HOME/opt/jdk-21.0.13.1+2
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Structure

| file | content |
|---|---|
| `ble/MoyoungProtocol.kt` | UUIDs, frame `FE EA <sizeHi> <sizeLo> <cmd> <payload>`, reassembly parser, advertisement |
| `ble/WatchBleClient.kt` | scanner, GATT connection, operation queue, characteristic reads, log |
| `DeviceViewModel.kt` | UI state, last address in SharedPreferences |
| `ui/DeviceScreen.kt` | device screen in LCD style |
| `ui/theme/LcdStyle.kt` | LCD components ported from Terminal Signal (MIT), dynamic palette |
| `style/AppStyle.kt`, `style/LauncherThemeClient.kt` | style catalogue, custom colours, Terminal Signal ContentProvider |
| `ui/StyleScreen.kt` | STYLE screen (follow launcher, preset, custom) |
| `service/WatchService.kt`, `service/BootReceiver.kt` | BLE foreground service + reconnect, boot start |
| `data/HeartRate.kt`, `data/HeartRepository.kt` | Room entity `heart_rate`, DAO, repository |
| `data/Sleep.kt` | Room entity `sleep_segment`, parser `P.a`, sleep repository |
| `data/Settings.kt` | Room entities `alarm` and `contact` |
| `notify/` | `DaFigNotificationListener` + `NotificationForwarder` (package→type map, per-app filter, throttle) |
| `ble/MoyoungSettings.kt` | payloads/parsers: alarms, contacts, screen/quick view, volume, time & timezone |
| `ui/SettingsScreen.kt` | SETTINGS screen |
| `ui/HeartScreen.kt`, `ui/SleepScreen.kt`, `ui/ScreenTabs.kt` | heart/sleep screens and WATCH/HEART/SLEEP tabs |
| `ble/MoyoungWatchface.kt` | watchface layout/upload, RGB565 BE, md5, CRC-16 |
| `ui/WatchfaceScreen.kt` | FACES screen (photo picker, preview, progress) |
| `docs/PROTOCOL.md` | protocol map for phase 1 features |
| `docs/WATCHFACE-NEW-FORMAT.md` | "new" watchface format api 0x23 (elements, blobs, upload, D2 lessons) |
| `tools/moyoung-newformat/` | RLE blob codec (`moyface.py`), watchface builder (`face_n.py`), colour variants (`make_face*.py`) |
| `debug/DebugCmdReceiver.kt` | debug broadcast (`net.enne2.dafig.DEBUG`) to drive commands via adb (debug build) |
