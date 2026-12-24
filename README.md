# S25 Launcher

A personal home screen for the Galaxy S25 Ultra (Android 15 or newer) with an iOS-inspired look: Liquid Glass dock and
panels, light and dark themes, spring animations, folders, wiggle mode, widgets, app shortcuts and search. No ads, no tracking, no internet permission.

## Versions

- `main`: 0.3, written from scratch. This file describes it.
- [`lawnchair`](https://github.com/muhammad1502/s25-launcher/tree/lawnchair): 0.4.4, built on Lawnchair, with an app library,
  search, a control panel and better animations. Its README lists what One UI does not let a launcher do, and why.

## Install

Build with JDK 21 and the Android SDK (platform 37.2):

    ./gradlew assembleRelease

Copy `app/build/outputs/apk/release/app-release.apk` to the phone and open it. Samsung's Auto Blocker stops this by
default: Settings > Security and privacy > Auto Blocker, turn it off, install, turn it back on. Then choose the launcher
in Settings > Apps > Choose default apps > Home app. Going back to One UI Home is the same setting.

The build is signed with the key in `../s25-launcher-key` (`release.jks`, and `key.properties` with `alias` and `password`).
That folder sits beside the repository, never in it. Without it the build works but the APK is unsigned. Android only
installs an update signed with the same key, so keep a backup.

Optional, over USB debugging: compile the app fully now instead of letting the phone do it over the first days.

    adb shell cmd package compile -m speed -f io.github.muhammad1502.launcher

## Use

- Swipe up, or tap Search: every app, including those taken off Home. Swipe down: the phone's own notifications.
- Hold an app: menu, with the shortcuts the app offers. Keep moving: carry it. Drop it on another app: folder.
- Light and dark follow the phone. In dark mode every app gets a dark icon, made from its own: the plate goes dark and the
  drawing keeps its colors. The phone's own apps get matching icons. Customize > Original Icons turns both off.
- Icon packs: hold an empty spot, then Customize lists the packs on the phone, such as those made with
  [Icon Atelier](https://github.com/muhammad1502/icon-atelier-app). Apps a pack does not draw keep the usual icons.
- Hold an empty spot: edit Home. Customize adds any widget on the phone, or sets the wallpaper of Home, or of Home and
  the lock screen. Drag a widget's corner to resize it.

## Load a layout

Customize > Load Layout replaces Home with a JSON file. Android asks once whether the launcher may show widgets.

    {
      "pages": [
        [
          {"provider": "com.example.weather/com.example.weather.Widget", "w": 4, "h": 2},
          {"id": "com.example.mail/com.example.mail.Main#0"},
          {"id": "folder-work", "name": "Work", "apps": ["com.example.docs/com.example.docs.Main#0"]}
        ]
      ],
      "dock": [{"id": "com.example.phone/com.example.phone.Main#0"}]
    }

An app is its package, a slash, its activity, and `#` with the user number (0 for the main one). Items fill a page of 4
columns and 6 rows in order. The dock holds up to 4 apps or folders. Apps and widgets the phone does not have are left
out, and a file with a mistake changes nothing.

## Motion

Springs use the values Apple publishes for SwiftUI, converted in `Motion.kt`. Apple does not publish the timings of its
own Home Screen, so those cannot be claimed as exact.

## Limits

A normally installed Android app cannot morph an icon into the app it opens, replace the app switcher, the lock screen or
the notification shade, or restyle other apps. All of these need permissions reserved for the system.

The launcher tells widgets whether the phone is light or dark, but their app draws them: one without a dark version stays
light. Icons that are a picture edge to edge, such as most games, also stay as they are in dark mode.

## Credits

- [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant, Apache 2.0: the glass rendering.
- [Material Symbols](https://github.com/google/material-design-icons) by Google, Apache 2.0: the glyphs of the built-in icons.
- [Folio](https://github.com/McCal-Codes/folio), MIT: ideas for the wiggle, drop and blur. No code copied.
