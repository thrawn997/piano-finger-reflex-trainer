# Piano Finger Reflex Trainer

An Android app for building the reflex between a note name and the key under your fingers.
It shows a prompt, times how long you take to play it, and tracks how that time changes.

## What it does

- **Letters only** mode: shows a letter (A to G); play that key on any octave.
- **Finger + key** mode: shows a hand, a finger number and a key.
- Works with a USB-C or Bluetooth MIDI keyboard, or the on-screen keys.
- **Progress** screen: recent reaction times, speed per key and finger, and a day-by-day history.
- **Back up and share**: every press is stored on the phone as CSV. Save a copy to Google Drive or
  Files, share the file with another app, or import a saved file on another phone.

## Design

Material 3 Expressive, using the Material Components library. Colours follow the wallpaper
(Material You) in light and dark, text uses Google Sans on Pixel phones, and the layout draws
edge to edge with a bottom navigation bar.

## Building

Requires JDK 17+, Gradle 8.13+ and the Android SDK (platform 36).

```
gradle :app:assembleDebug        # APK in app/build/outputs/apk/debug/
gradle :app:testDebugUnitTest    # unit tests for the stats file format
gradle :app:lintDebug
```

Pushing to `main` runs `.github/workflows/build-apk.yml`, which builds the APK and attaches it to
a GitHub release. Bump `versionCode` and `versionName` in `app/build.gradle`, and the version in
the workflow, for each release.

## Stats file format

One row per key press:

```
time,epoch_ms,mode,hand,finger,note,reaction_ms,correct
2026-12-05 09:14:02,1796462042000,letter,,0,F,840,1
2026-12-05 09:14:05,1796462045000,finger,R,2,C,1310,0
```

`mode` is `letter` or `finger`; `reaction_ms` is the time from the prompt appearing to the key
press; `correct` is 1 or 0.
