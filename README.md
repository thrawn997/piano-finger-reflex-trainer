# Piano Finger Reflex Trainer

An Android app for building the reflex between a note name and the key under your fingers.
It shows a prompt, times how long you take to play it, and tracks how that time changes.

## What it does

- **Letters only** mode: shows a letter (A to G); play that key on any octave.
- **Finger + key** mode: shows a hand, a finger number and a key.
- **Both hands** mode: shows a finger number and a key; play that key in both hands at once, each
  with that finger. The time runs until the second hand lands, and the app also measures how far
  apart the two hands landed and says which one led. Needs the on-screen keys (they are
  multi-touch) or a MIDI keyboard to measure the gap.
- The modes are meant to be learned in that order. Once every key is at least Getting quick in one
  mode (in Finger + key, with each hand on its own), the app points you at the next.
- Works with a USB-C or Bluetooth MIDI keyboard, or the on-screen keys.
- **On-screen keyboard** with a built-in piano-like synth: one low-latency audio stream stays open,
  so notes start at once and ring out to silence. It is multi-touch, so chords work, and the black
  keys play too (prompts only ever use the white keys).
- **Rounds**: practice runs in rounds (20 keys by default) that end with a summary comparing you
  with your last round and your 7-day average.
- **Feedback against yourself**: each press is compared with your usual time for that key, with a
  small celebration for a personal best or a level up.
- **Key mastery**: every key has a level (Learning, Getting quick, Instant, Reflex) and a ring
  that fills or drains with your latest presses.
- **Daily goal, day streak and momentum**: a press target for the day, a streak that forgives one
  missed day, and a meter that builds on quick correct presses and only dips on a miss.
- **Progress** screen: recent reaction times, key mastery, speed per finger, and a day-by-day history.
- **Back up and share**: every press is stored on the phone as CSV. Save a copy to Google Drive or
  Files, share the file with another app, or import a saved file on another phone.

## Design

Material 3 Expressive, using the Material Components library. Colours follow the wallpaper
(Material You) in light and dark, text uses Google Sans on Pixel phones, and the layout draws
edge to edge with a bottom navigation bar.

The layout follows the window, not the device, so folding, unfolding, rotating and split-screen
all re-fit it without restarting:

- **600dp wide or more** (an unfolded foldable, a tablet, a phone on its side): navigation moves
  to a side rail.
- **Wide and tall** (unfolded): Practice shows the prompt and the stats side by side above a
  full-width keyboard, with the gap between the panes on the centre line where the crease is.
- **Short phone windows** (a foldable's cover screen, small phones): the prompt tightens in two
  steps so Start, Stop and the keys stay on screen without scrolling.
- **Half folded, standing like a laptop** (tabletop): the prompt, mode switch, stats and buttons
  go on the upright half, and the flat half below the hinge is all keyboard.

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
time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms
2026-12-05 09:14:02,1796462042000,letter,,0,F,840,1,
2026-12-05 09:14:05,1796462045000,finger,R,2,C,1310,0,
2026-12-06 09:20:11,1796548811000,both,B,3,G,1420,1,45
```

`mode` is `letter`, `finger` or `both`; `reaction_ms` is the time from the prompt appearing to the
key press (in `both`, to the second hand landing); `correct` is 1 or 0; `hands_gap_ms` is how far
apart the two hands landed in a `both` row, and is empty otherwise. Files saved by earlier
versions, without the last column, still import.
