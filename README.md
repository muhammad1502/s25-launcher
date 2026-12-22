# S25 Launcher

A personal home screen for the Galaxy S25 Ultra (Android 15 or newer) with an iOS-inspired look: Liquid Glass dock and
panels, spring animations, folders, wiggle mode, widgets, app shortcuts and search. No ads, no tracking, no internet permission.

## Install

Build with JDK 21 and the Android SDK (platform 37.2):

    ./gradlew assembleRelease

Copy `app/build/outputs/apk/release/app-release.apk` to the phone and open it. Samsung's Auto Blocker stops this by
default: Settings > Security and privacy > Auto Blocker, turn it off, install, turn it back on. Then choose the launcher
in Settings > Apps > Choose default apps > Home app. Going back to One UI Home is the same setting.

Optional, over USB debugging: compile the app fully now instead of letting the phone do it over the first days.

    adb shell cmd package compile -m speed -f io.github.muhammad1502.launcher

## Use

- Swipe up, or tap Search: every app, including those taken off Home. Swipe down: the phone's own notifications.
- Hold an app: menu, with the shortcuts the app offers. Keep moving: carry it. Drop it on another app: folder.
- The phone's own apps get matching icons. Customize > Original Icons turns that off.
- Hold an empty spot: edit Home. Customize adds any widget on the phone, or sets the wallpaper of Home, or of Home and
  the lock screen. Drag a widget's corner to resize it.

## Motion

Springs use the values Apple publishes for SwiftUI, converted in `Motion.kt`. Apple does not publish the timings of its
own Home Screen, so those cannot be claimed as exact.

## Limits

A normally installed Android app cannot morph an icon into the app it opens, replace the app switcher, the lock screen or
the notification shade, or restyle other apps. All of these need permissions reserved for the system.

## Credits

- [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant, Apache 2.0: the glass rendering.
- [Material Symbols](https://github.com/google/material-design-icons) by Google, Apache 2.0: the glyphs of the built-in icons.
- [Folio](https://github.com/McCal-Codes/folio), MIT: ideas for the wiggle, drop and blur. No code copied.
