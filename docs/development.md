# Working on Piano Finger Reflex Trainer

AI agents working from the issue queue: read [AGENTS.md](../AGENTS.md) first.

The app is a single Android project. You can build the phone interface and the spatial studio together. The test suite includes a simulated XR device, so you can work on studio behaviour from a development machine.

## Build and test

From the repository root, use JDK 17, Gradle 8.14.3 and Android SDK Platform 36. These are the versions used by the GitHub build. The project uses the installed `gradle` command.

```sh
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. A local build normally uses your machine’s debug signing key. GitHub builds the non-debuggable release variant with `:app:assembleRelease` and checks the signing certificate before publication. Local release builds are unsigned by default. For an in-place update of an installation from GitHub Releases, use the signed release APK. [Latest release](https://github.com/thrawn997/piano-finger-reflex-trainer/releases/latest)

### Alignment replay harness

To judge key-alignment changes without wearing the glasses, run the recorded-session replay harness:

```sh
gradle :app:testDebugUnitTest --tests "com.pianoreflex.trainer.AlignmentReplayHarnessTest" --info
```

It replays every 3D fingertip recording under `app/src/test/resources` through `HandTracker`, `KeyboardLearner`, and `RealPianoGuide`, prints a millimetre error table at 5, 12, and 30 (or final) presses, and fails if any metric regresses past its stored baseline threshold.

To add a new recording (only when the repository owner asks to add one):

1. Reduce the session's `hands.csv` to the fingertip columns (`press,asked_hand,[asked_finger,]midi_note,right_key,dt_ms,side,thumb_x..little_z` within `-100..350 ms` of each press, with no personal metadata) and save it under `app/src/test/resources/`.
2. Add a `Recording(...)` entry to `RECORDINGS` in [AlignmentReplayHarnessTest.kt](../app/src/test/kotlin/com/pianoreflex/trainer/AlignmentReplayHarnessTest.kt) with the optional hand-held `byHand` span and the baseline thresholds printed on its first run.

### See a change from the player's seat

The studio can be looked at without the glasses. [GlassesFilmTest](../app/src/test/kotlin/com/pianoreflex/trainer/GlassesFilmTest.kt) plays the real app at a simulated piano, through the opening, a round, the wheel of songs, a song and the games, and writes down every model and panel in the room. [glasses_view](../tools/glasses_view) then draws that from where a seated player's eyes are, as light added to a dimmed room, with the field of view of the glasses.

```sh
GLASSES_FILM=/tmp/film gradle :app:testDebugUnitTest --rerun --tests "*GlassesFilmTest*"
(mkdir -p /tmp/libs && cd /tmp/libs && npm install three playwright)
NODE_LIBS=/tmp/libs node tools/glasses_view/shoot.mjs /tmp/film/round /tmp/round 20,40,-1
NODE_LIBS=/tmp/libs node tools/glasses_view/shoot.mjs /tmp/film/song /tmp/song all --video 30
```

`GLASSES_SCENES` picks from `opening,round,run,wheel,song,game,echo,jam`; `GLASSES_SONG`, `GLASSES_PACE` (`STEP`, `PRACTICE` or `FULL`) and `GLASSES_MS` say which song is played, how and for how long. The view takes settings after the frames, such as `"look=.16,.93,-1&fov=60"`: a point to look at in metres, and a wider view with the edge of the glasses drawn in. The video needs `ffmpeg`.

It shows shapes, places, sizes and timing truly. It does not show how bright the lenses are, how the room behind them looks, or whether the glasses can keep up, so a picture from it is never a reason to call something tested on the glasses. Keep films and pictures out of the repository.

## Find your way around

- The Android activity, MIDI input, practice logic and CSV storage are in the [Java sources](../app/src/main/java/com/pianoreflex/trainer).
- The spatial studio, hand tracking, song arrangements and playback are in the [Kotlin sources](../app/src/main/kotlin/com/pianoreflex/trainer).
- The lake and the sky behind the keys are shaders (AGSL) in [assets/stage](../app/src/main/assets/stage), drawn by ordinary see-through panels that [LakeStage](../app/src/main/kotlin/com/pianoreflex/trainer/LakeStage.kt) puts in the room. The view from the player's seat paints with the same shaders.
- A test that needs the whole app at a real piano can start from [AtThePiano](../app/src/test/kotlin/com/pianoreflex/trainer/AtThePiano.kt).
- The phone layout adapts to the window. Wide windows use a navigation rail. On supported foldables in tabletop posture, the controls sit above the hinge and the keyboard sits below. See the [layouts](../app/src/main/res/layout) and the [unit tests](../app/src/test).
- For context on how overlays, timing and hand tracking have evolved on glasses, the [XR development notes](polish-notes.md) record observations by version. The [v2.23 tracking notes](https://github.com/thrawn997/piano-finger-reflex-trainer/blob/v2.23.0/README.md#what-it-does) include the alignment thresholds and recorded-session measurements.

## Add a song arrangement

For a graded study, add a `Study` to one of the collections in [Study.kt](../app/src/main/kotlin/com/pianoreflex/trainer/Study.kt). Use two staves with equal total length, each written relative to its own C through B+. Cite a specific historical score and edition in `source` and in the song credits. Keep the study ID stable. The generated IDs end in `-beginner`, `-intermediate` and `-advanced`. Test the full arrangement, its parts and each hand using `SongKeyboardTest`. For wide MIDI imports the stored `originalBase` identifies the C below or at the lowest note, and each additional `+` raises a note by one octave.

The compact catalog stores single-note melodies (fitting `C–C+`, or `C–B+` with `twoOctaves = true`) and two-hand arrangements (`leftBars` + `rightBars`). Both support parenthesized within-hand chords such as `(C E G)4`, optional `subdivision = 2` for sixteenth-note grids, and optional `swing` (e.g. `1f / 3f`). If you have a MIDI file, the converter can show its tracks and produce an entry for the library. Run `python3 tools/midi_to_chart.py --help` for options and review the pitches and phrasing before adding it. Give each arrangement a stable ID so existing practice records continue to match it. Include its source, credits and licence with the other pieces. [MIDI converter](../tools/midi_to_chart.py) · [Expanded arrangements](../app/src/main/kotlin/com/pianoreflex/trainer/ExpandedSongs.kt) · [Song credits](../app/src/main/assets/song-credits.txt)

## Regenerate the XR models

Run these commands from the repository root when changing the generated artwork.

```sh
python3 tools/make_strike_effects.py
blender -b -P tools/make_studio_models.py
python3 tools/make_studio_glow.py
```

The first script generates the strike feedback. The Blender script rebuilds the virtual piano and pointer, and the last one makes the lighter copies of them that glasses show. Each glTF mesh primitive needs an index list for the renderer on Android XR. The models use emissive colours so their shapes remain visible on see-through glasses. Run the unit tests after regenerating assets, including `StrikeModelsTest`.

## Record the words again

What the app says is recorded beforehand and played by its own sound engine. Nothing is asked of a server while someone plays. [make_voice.py](../tools/make_voice.py) makes the recordings in [assets/voice](../app/src/main/assets/voice) with two voices from [ElevenLabs](https://elevenlabs.io), each phrase in one piece:

```sh
pip install numpy scipy onnxruntime elevenlabs
ELEVENLABS_API_KEY=... python3 tools/make_voice.py female TAKES_DIR EARS_DIR
ELEVENLABS_API_KEY=... python3 tools/make_voice.py male TAKES_DIR EARS_DIR
```

Keep the key out of this repository. Every take is kept in `TAKES_DIR` and is never asked for twice, so changing how takes are chosen or finished costs nothing and needs no key. The script says what `EARS_DIR` needs, and ends with a line for each phrase that marks the ones with no good take. To have something new said, add it to the lists in the script and run it for both voices. The tests in [SpokenPromptsTest](../app/src/test/kotlin/com/pianoreflex/trainer/SpokenPromptsTest.kt) draw the prompts of every drill and find each of them recorded, and [SpeechTest](../app/src/test/kotlin/com/pianoreflex/trainer/SpeechTest.kt) checks how loud, how long and how smooth the recordings are. What was never recorded is left to the text-to-speech of the device.

## Make the instruments again

The app plays a recorded piano, with recordings of their own for softly struck keys, a recorded celesta, and in *Jam* the instruments of a band. [make_sounds.py](../tools/make_sounds.py) makes what is in [assets/sound](../app/src/main/assets/sound) from the original recordings, with every key in tune with the others and as loud as they are:

```sh
pip install numpy scipy soundfile
python3 tools/make_sounds.py piano PIANO_DIR
python3 tools/make_sounds.py piano-soft SOFT_DIR
python3 tools/make_sounds.py celesta SOUNDFONT.sf2
python3 tools/make_sounds.py band SOUNDFONT.sf2
```

The script says which recordings it needs and how the files are laid out. `RecordedSoundTest` plays every key through the app's own sound engine and checks its tuning, its loudness, how soon it is heard and how clear the strike of the hammer is. `BandSoundTest` does the same for all that the band can be asked to play. Until the piano or the celesta has been read, and where it cannot be, its notes are made of sines; the band is only heard once it has been read. [Credits and licences](../app/src/main/assets/licenses)

## Release an update

Every pull request is tested, linted and built by its own workflow, without the release key.

What has merged but not yet been worn is listed by `python3 tools/device_checklist.py vX.Y.Z`, where the version is the last one tried on the glasses. From every `needs-glasses` pull request merged since then it gathers the one question each may put to the person (`Ask:`), most important first, then what an agent should find in the diagnostic log (`Log:`), then the steps of pull requests written before that rule, each with a link. Add `--write-questions` to export up to five questions to `app/src/main/assets/device-questions.json`. [Checklist script](../tools/device_checklist.py) [Pull request check](../.github/workflows/check-pr.yml)

The workflow for `main` runs the tests, lint and APK build, and publishes a release when the version in [app/build.gradle](../app/build.gradle) has none yet.

Changes are described as they are made, one small file each under [docs/changes/](changes/README.md), and a branch leaves the version and the release notes alone. To release in a single CI run, trigger the [Cut and publish release](../.github/workflows/release.yml) workflow on `main` (for example `gh workflow run release.yml --ref main -f version=X.Y.Z -f headline="Headline"`): it runs [the release script](../tools/cut_release.py), runs the full test, lint and signed-APK checks once, commits the version bump to `main` (aborting before publishing if `main` moved), and publishes the GitHub Release. If you want to edit [the release notes](release-notes.md) in a pull request first, run `python3 tools/cut_release.py X.Y.Z "Headline"` on a branch from `main`, open a pull request and merge it; the `main` workflow then publishes. The first line of the notes names the version, for example `<!-- v2.23.0 -->`, and the build refuses to publish notes written for another.

GitHub Actions restores the release signing key from its configured secret, verifies the APK’s application ID and signature, and publishes one release per version. A documentation change can use the current app version. [Build and release workflow](../.github/workflows/build-apk.yml)

## Stats file format

The practice export is a CSV of scored answers. Here are six example rows across the drills.

```csv
time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms,run_ms,evenness_pct,played,attempt,target_midi,played_midi,velocity,clef,bpm,beat_offset_ms,expected_beats,held_beats,legato_gap_ms,metre,after_voice_ms,slow_gap,rhythm_penalties
2026-12-05 09:14:02,1796462042000,letter,R,0,F,840,1,,,,F,1,,65,84,,,,,,,,,,
2026-12-05 09:14:05,1796462045000,finger,R,2,C,1310,0,,,,D,1,,62,79,,,,,,,,,,
2026-12-06 09:20:11,1796548811000,both,B,3,G,1420,1,45,,,G,1,,67,91,,,,,,,,,,
2026-12-06 09:25:40,1796549140000,run,L,1,A,980,1,,2310,91,A,2,,57,72,,,,,,,,,,
2026-12-06 09:30:12,1796549412000,black,R,0,F#,1040,1,,,,F#,1,,66,88,,,,,,,,,,
2026-12-14 09:40:00,1797241200000,staff,R,0,E,1150,0,,,,E,1,76,64,82,treble,,,,,,,,,
```

- `mode` is `letter`, `finger`, `both`, `run`, `black`, `hold`, `staff`, `staff_pair`, `rhythm`, `staff_bass`, `melody`, `scale`, `scale_out`, `scale_par` or `scale_shaped`. `hand` is `R`, `L` or `B`. Some older Letters only rows leave the hand empty. `note` is `A` to `G` for white-key drills, or a sharp or flat (`C#`, `Db`, `D#`, `Eb`, `F#`, `Gb`, `G#`, `Ab`, `A#`, `Bb`) for `black`.
- `reaction_ms` measures time from the prompt to the answer. Both hands measures to the second press. Runs measures to the first note of the run.
- `correct` is 1 or 0. A missed prompt gets one wrong row, followed by a correct row when answered. The correct row’s reaction time still starts at the original prompt. Before v2.19.0 each wrong press produced a separate row.
- `hands_gap_ms` measures the time between presses in Both hands. In Runs, `run_ms` is the time from the first note to the last, and `evenness_pct` measures how evenly the nine notes were spaced.
- `played` is the key that was pressed, so a wrong row shows which key was hit in place of `note`. On a correct row it equals `note`, and that includes a right key marked wrong for the hand or finger. `attempt` counts the presses for that prompt: 1 is the first try, and a correct row with 2 or more was reached after that many minus one wrong keys. Both are empty on rows saved before they were added.
- `target_midi` and `played_midi` record the exact MIDI keys (0 to 127) when a drill targets a specific octave or a key arrives from a MIDI keyboard (or in Staff notes from the two-octave keyboard). `velocity` records how hard the key was struck (1 to 127) on a MIDI keyboard.
- `clef` is `treble`, `bass` or `grand` for staff drills. `bpm`, `beat_offset_ms` (early is negative), `expected_beats`, `held_beats` and `legato_gap_ms` (from the last key’s release to this key’s press; negative is an overlap) are empty for drills that do not use them.
- `metre` records the number of beats per bar. `after_voice_ms` measures the time after the spoken prompt, and `slow_gap` identifies the slowest transition in a run, starting at zero.
- `rhythm_penalties` counts skipped notes and extra presses assigned to a nearby played note in the same phrase. They add to the denominator for lesson accuracy. Older rows have no penalties.
- Optional trailing columns are empty when they do not apply. The importer accepts older files without any of the columns after `correct`. [CSV storage and import code](../app/src/main/java/com/pianoreflex/trainer/StatsStore.java)
