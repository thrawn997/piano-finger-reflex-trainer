# Piano Finger Reflex Trainer

An Android app for building the reflex between a note name and the key under your fingers.
It shows a prompt, times how long you take to play it, and tracks how that time changes.

## What it does

- Four modes, meant to be learned in order. They follow the five levels of Bill Hilton's
  "How To Play Piano for Beginners, Lesson 1":
  - **Letters only** (levels 1 and 2): shows a hand and a letter (A to G); play that key on any
    octave with that hand.
  - **Finger + key** (level 3): shows a hand, a finger number and a key.
  - **Both hands** (level 4): shows a finger number and a key; play that key in both hands at
    once, each with that finger. The time runs until the second hand lands, and the app measures
    how far apart the two hands landed and says which one led.
  - **Runs** (level 5): shows a hand and a starting key. With the thumb on that key, play five
    neighbouring white keys out and back (fingers 1 2 3 4 5 4 3 2 1; the right hand goes up, the
    left goes down). The app checks every note, times the run, and scores how evenly spaced the
    notes were. A wrong note restarts the run.
- A level of the lesson counts as mastered once every key in it is Instant, which is the lesson's
  "play it without stopping to search". Letters only and Finger + key are judged one hand at a
  time. When a mode is mastered the app points you at the next. Nothing is locked.
- **Lesson levels** on the Progress screen shows where you stand on each of the five levels
  (keys mastered out of seven per hand, and for runs, how many hands play them evenly).
- Both hands and Runs need the on-screen keys or a MIDI keyboard to measure hands and evenness.
- Works with a USB-C or Bluetooth MIDI keyboard, or the on-screen keys. A Bluetooth keyboard is
  connected from Settings (Connect Bluetooth): the app asks for the Nearby devices permission,
  lists the MIDI keyboards it finds, and reconnects to the last one on later launches or when the
  keyboard is switched back on. The app talks to the keyboard itself, so it needs neither a helper
  app nor the system's Bluetooth MIDI service (which some devices, such as XR glasses, may lack),
  though a keyboard connected through either is picked up as well. Connection details under the
  buttons say what each attempt did.
- **Spatial studio (Android XR glasses and headsets)**. In Practice, choose **Enter spatial
  studio**. With a MIDI keyboard connected the studio opens on your own piano, and a keyboard
  that connects while you are in the studio takes over from the virtual one (not in the middle of
  a round or a song). **Use virtual piano** brings the virtual one back; asked for with a
  keyboard connected, it stays until you choose **Use my piano**, whatever the connection does
  meanwhile. With the virtual piano the prompt stays on the app's panel, with a movable stats
  panel beside it.
  - **A console in the room, not an app window.** With your own piano, the app's window is put
    away and a compact Material 3 console takes its place: what the trainer is telling you, the four drills,
    **Start**, **Songs**, the note guide and the way out. The card with the note to play also
    says how the round is going: a gauge up its right-hand edge fills with quick right answers and
    turns gold when full, a gold line along the bottom names a new best, a key gone up a level or
    the day's goal, a run shows its nine notes as dots, and between rounds it gives the average,
    how that compares with the last round, how many were right and the key to watch (plus a sprint countdown bar in **60s sprint** rounds). During a round, where Songs cannot be
    opened, its place shows today's right presses against the day's goal, gold once it is reached. The note to play is on a card above it
    until the note guide is lined up at your keys; from then on the card is at the keys (along with between-round mastery tier glows under **Settings > Key mastery glow**) and the
    console stands anchored in activity space directly behind and above the piano, where a music stand would be. Grab it by hand to
    move it anywhere (it remembers your placement across menus); tap **Dock** at its top right—or align the keys again—to snap it back over the piano. **Menu** brings the app's window back for statistics and settings, and puts
    it away again; it also comes back by itself on any page but Practice and with the virtual
    piano. **Settings > Console in the spatial studio** keeps the window instead, and **Settings > Material console** switches back to the hand-drawn console.
  - **On your own piano.** This is where the studio opens with a MIDI keyboard connected; without
    one, choose **Use my piano**. With the finger
    check on, the note guide lines itself up: play a few notes, in a round or before one, and the
    app finds your keys from the playing. Each white key played on its own, with one finger (not a
    thumb) plainly seen going down, marks where that key is; five such marks on three or more
    keys, at least five keys apart, give the line of the keyboard, and the guide appears on it.
    On the recorded rounds it is tested against, that took 7 to 9 presses of a round, and the Cs it
    found were within half a key of the Cs lined up by hand in the same session. It is drawn on one
    octave until the keys seen allow two, settles as more notes are played, and is put away and
    found again if the keys turn up somewhere else (the glasses lost their place, the keyboard was
    moved, its octave switch was pressed): after three marks in a row that lie the same way from
    where the keys were. Keys that move only a little, a key along or a few centimetres, are
    followed once the latest marks agree with each other, within five to eight of them. Marks that
    disagree with the rest, such as a finger of the other hand seen falling, are left out; it takes
    six of those in a row for the keys to be given up. A guide lined up by hand, or remembered from
    last time, is put right by the playing too: once twelve fingertips agree, its own two Cs move
    onto the keys as they are played, without a word, when that is between 3 mm and a key and a
    half and leaves the keys the size they were measured. That goes on while a song is open, and
    the lanes of the song move with the keys. A guide that
    lines itself up from nothing takes the keys to be full size, 23.5 mm, unless the fingertips are
    spread widely enough to say otherwise. **Find my keys from my playing**, beside the
    finger check in Settings, switches all of this off, leaving the guide only where you align it
    by hand.
    You can still line it up by hand: choose **Align note guide** between rounds and a small card
    appears beside your right index finger and walks you through it, so you never have to look up:
    hold the lowest C of a comfortable area with that finger near the front of the key, then a C
    two octaves up (or one) at the same depth. A chime and an amber tip confirm each C. Two Cs
    held by hand stand until fresh playing puts one of them more than a key away.
    Or do it from the keys in one go, with no button: between rounds, hold two Cs at once, the
    lower with your left index finger and the higher with your right, one or two octaves apart,
    and keep them still for a little over half a second. The card counts the hold down and the
    guide is on those two Cs, whether there was a guide before or not, and whether you had
    removed it or not. This is the way to put it right when the amber tips are off: after
    nudging the keyboard, or when the glasses have lost their place. It is only taken when the
    two Cs sound within 0.3 s of each other with no other note, and both index fingertips are
    seen keeping still, an octave or two of keys apart; anything else is just playing. It needs
    the finger check on, like the guide itself.
    The keys are measured in the space the glasses follow your hands in, and the guide is drawn
    in the app's own space, which the device moves when you walk off and come back, leave the
    app and return, or when it finds its place in the room again. (Up to v2.7.3 the guide was
    drawn once and left where that put it, so it could sit askew of the keys after you had been
    away, though the keys had not moved as far as the glasses were concerned.) Now the guide is
    drawn on the keys again whenever the two spaces have moved 3 mm or more against each other
    at the keys: when the device says its space has moved, on every return to view, and on a
    check of its own once a second. The log says each time by how much.
    Either way, from then on everything is at the keys:
    - A card above the middle of those keys shows the hand, the finger number with a small picture
      of the hand, and the note, with a bar for the round and your last time. Right hand is blue,
      left is pink.
    - Nothing marks the answer. Tap the card to reveal a key hint for the current step.
    - Each press is answered at the key you played. The key itself lights up, green for a right
      note and red, blinking twice, for a wrong one, and a symbol blooms above it: a green check
      with a burst of sparks for a right note, a glint for each step of a run or the first hand of
      two, a coral cross that shakes for a wrong one, and a gold star for a personal best, a level
      gained or the daily goal. With the finger check on, a right key shows the glint at once and
      the check and sparks only when the finger has been seen to be the right one, so that nothing
      green has to be taken back. Keys outside the two Cs are marked too, as far again past each C
      as the Cs are apart. [See the strike effects.](docs/xr-strike-feedback.gif)
    - With the finger check on, the right note played with the wrong hand is told apart from a
      wrong note, and has to be played again. About a third of a second after the note the key
      turns amber, the hand that was asked for waves above it, the card shakes and says "Wrong
      hand, play it again" along its bottom edge, and the app says "wrong hand" aloud and reads
      the prompt again (two falling notes on a device with no voice; nothing with key sounds off).
      The press counts as wrong, as a wrong key does, and like a wrong key it leaves the prompt up
      until the note is played with the hand asked for. The round summary counts the right keys
      played with the other hand.
    - In Finger + key rounds the right note played with a finger other than the one asked for is
      treated the same way: the key turns amber, the hand stands above it with the finger that was
      asked for lit and tapping, the card says "Wrong finger, play it again", the app says "wrong
      finger", the press counts as wrong and the prompt stays. This is only done when the finger
      is plain: it fell ahead of the others and no other finger of that hand was nearer the key.
      Otherwise the finger check line says it "may have been" another finger, the keys are left
      alone and the answer stands as right.
    - The glasses see which hand and finger played about a third of a second after the note, so a
      right key in a round that asks for one hand waits that long to be scored. A right answer
      still moves on 0.46 s after the key, as it does without the glasses. Whenever the hand or
      finger could not be told (hands out of view, two fingers down together, keys not found yet)
      the answer stands as right, and so does a key the check has said nothing about after 0.8 s.
      The check can be wrong, so after three right keys turned down on one prompt the next is
      taken as played and only told. **Settings > Play it again after the wrong hand or finger**
      switches all of this off: the wrong hand or finger is then told ("Last note: wrong hand")
      and the answer counts as right, which is how it was up to v2.7.2. Runs and Both hands
      rounds are not held to it.
    - Between rounds the card shows the round's average and starts the next round when tapped.
    - The alignment is kept while you are on another tab, on the virtual piano or away from the
      app. **Remove note guide** clears it, and a guide you removed stays away, the next time you
      open the app too, until you hold two Cs at once or choose **Align note guide**. From there,
      line it up by hand, or choose **Cancel alignment** to have it line itself up from your
      playing again.
    - **Material 3 console by default.** Rebuilt with Compose for XR—using filter chips for drills,
      a filled button for Start, and an orbiter underneath for Songs, the note guide, the other piano,
      Menu and Exit—the console is anchored in activity space behind and above your aligned keys. It shows
      a top grab bar, can be dragged anywhere by hand, and offers a one-tap **Dock** reset at the top
      right; if it cannot be made or the app closes while starting, the hand-drawn console takes over
      (also selectable anytime via **Settings > Material console**). **Settings > Tilt panels to face me**
      controls head-lean panel tilting.
    - **Where your keyboard is, is remembered from one day to the next.** The first time you are
      at your own piano the glasses ask for permission to recognise the room. With it, a few
      seconds after the guide is lined up the app asks the device to keep a place at the middle
      of your keys, and writes down where the two Cs are from that place. The next time you open
      the studio, once the glasses know the room again, the guide is drawn where the keys were,
      with "Keyboard found" on the card and nothing to line up. It is a head start: glasses find
      a place again to a centimetre or two and a key is 23 mm wide, so the hand and finger check
      waits for the keys to be found from your playing, or for two Cs held together, and with
      **Find my keys from my playing** on the guide settles onto the keys as you play, as it
      does on any day. A place is only used if the device reports it where it was asked for and
      is following it; a keyboard moved more than 1.5 m gets a place of its own, and a new place
      is not asked for in the middle of a round or a song. **Remove note guide** gives up what
      was kept. **Settings > Remember where my keyboard is** switches it off. The app switches
      it off itself if you refuse the permission (switching it on again asks again) or if the
      app closed while the device was being asked or was looking for the place, and says so in
      the status line. The diagnostic log says what the device answered under `keys`. Without
      the permission, or on glasses that do not keep places, the keys are lined up afresh each
      time, as before.
  - **Songs.** Fifty solo melodies, including full-length classical works (*Moonlight Sonata*,
    *Pathétique*, Chopin *Preludes*, Satie’s *Gymnopédies*, *Maple Leaf Rag*, Bach, Brahms,
    Schumann, Tchaikovsky), three Creative Commons piano pieces from Nine Inch Nails’s *Ghosts I–IV*,
    and four original miniatures, go round a
    turning hub above the back of the keys, with one console under them. The arrows at its ends
    turn the wheel and play the opening bars. In **All songs**, search by title or composer, jump
    to a letter, or return to a recent piece.
    Choose **Step by step** to wait for each press,
    **Practice** for a slower tempo, or **Full tempo**; the timed ones lay the song out and count in
    from the first key you play. **Listen** plays the song by itself, and **Whole song** goes round
    its four-bar parts to practise one at a time. Each pace earns up to three stars, shown on its
    button and on the song's card, and when a song is over **Again**, **Next song**, **Songs**,
    and a direct **Part N** shortcut for the weakest phrase sit on a card over the keys. Behind **Options** are the finger numbers, the practice speed, and
    **Parallel lanes**, where each note travels straight toward its key along barlines and beatlines, or **Hub path**. The key to
    play next is lit as a whole key, with pulsing count-in brackets on the opening note, and the key you press flashes green or red. Play the leading tip on its bar: gold on the
    hit line for a white key, violet and 2 cm further up for a black one (which also closes in violet brackets and is violet all the
    way down). Marks are drawn on the part of each key that shows between the black keys, to the
    measurements of a full-sized keyboard.
    The length of the ribbon shows how long the note lasts. A compact cue centered beyond the active keys gives the
    next pitch and optional fingering. The miniature keyboard is available under **Options → Key map**.
    What the cue says of the note just played is green in time, amber early or late and coral wrong or missed.
    A check or cross marks the key you played, and on your own piano the same symbols as in the drills bloom
    above it: sparks for a note in time, a glint for one early or late, the shaking cross for a wrong or missed
    one, and the gold star each time a streak is cheered. The brackets at the keys close in on each note as its
    beat arrives, in straight lanes as well as slanted ones.
    Each piece fits within one C-to-C octave on your aligned MIDI keyboard or the virtual piano.
    **Adjust**, under Options, moves the hit line and the whole runway by hand until the violet
    outlines sit on your black keys. Holding two Cs aligns the keys again.
    [Playing instructions and rendered preview](docs/songs.md).
  - **On a virtual piano.** A two-octave piano appears in the room. Play it by pointing at a key and
    pinching, or choose **Keys to my hands**: hold your hands where you want the keyboard, in the
    air or resting on a table, and after a count of three it is placed under them, flat, at about
    1.3 times real key size. Then tap the keys with your fingertips. Placement needs one visible
    wrist and one visible non-thumb fingertip on that hand. A played key dips and its edges light up. A mint check or coral cross sits behind the letter.
    Notes from a real MIDI keyboard dip the matching key too.
  - Glasses you see the room through cannot show dark colours, so everything is drawn in light,
    softly glowing colours on black. Every step is written to the diagnostic log under `studio`.
    **Back to Home Space** returns to the window layout. On phones the studio buttons are hidden.
- **Finger check (experimental, Android XR glasses and headsets)**: start it in Settings and the
  app follows both hands with the device's hand tracking. After each correct key on a MIDI keyboard
  it says which finger pressed it and whether that was the finger (and hand) the prompt asked for,
  or that it could not tell. The finger that plays is the fingertip that drops most against the
  other four on its hand, in the 0.35 s around the note; on the recorded round it is tested
  against, that named the asked finger in 18 of 19 presses and was never wrong when it claimed to
  be sure. The hand is a separate question. Once the keys of a real piano are known, found from
  the playing or lined up by hand, the
  hand that played is the one with a fingertip over the key: within a key and a half of it along
  the keyboard, with the other hand at least two keys further off. A hand on its way somewhere
  else can drop further than the finger that plays, so the place decides the hand and the fall
  only picks the finger of that hand. On a second recorded round, with some notes played with the
  other hand on purpose, that named the hand at all 24 presses, where the fall alone was sure of
  16 and named the wrong hand once. So the hand is reported even when the finger is unclear, and
  in Letters rounds too. The place helps with the finger as well: neighbouring fingertips sit
  about a key apart, so of two fingers that went down together the one over the key played it,
  and a finger that fell more than a key and a quarter from the key is not believed. On the first
  recorded round, with the keys found on the way, that settled one of the two ring-finger presses
  the fall had left in doubt and left the other a guess, said to be one; on the second it settled
  five and stopped a thumb four keys from the note being named with confidence.
  Where the keys were found from the playing, the height and the depth they are played at are
  known as well, and every fingertip is measured from the played key in all three. A finger held
  in front of the keys swings down as its neighbour plays, and further than the neighbour, the
  key stopping the one and nothing the other. So a finger that fell beside the row of keys takes
  no part, one fingertip alone at the key is the one that played it, and what fell beside the
  keys is neither a fingertip to find them by nor a reason to doubt them. A finger that fell
  ahead of every other on the row itself is never passed over like that, however far along it
  was, because keys that have moved look the same; and a wrong finger is only said aloud when the
  finger at the key was seen going down. On a third recording (three Finger + key rounds, 60
  right notes, not kept in this repository) that took the presses read as the finger asked for
  from 31 to 40 and those it could not tell from 8 to 2: ring-finger notes that had been put down
  to a little finger hanging in front of the keys, and the notes after them. The 14 wrong fingers
  it calls there are the same before and after. The log lists how far each fingertip was from the
  key at every press.
  A guide lined up by hand is measured on two fingertips holding their Cs down, so it knows the
  height and the depth the keys are played at too, and the same check applies from the first note
  of a round; once the playing since has found the same keys, their height and depth are taken
  from that instead, being measured on many fingertips. (Up to v2.7.1 a guide lined up by hand
  only gave the way along the keys.) A fourth recording, one round of 20 notes on v2.6.1, showed
  why it matters: v2.6.1 confirmed 12 notes, could not tell 4 and named another finger 4 times,
  one of them a ring-finger note put down to the little finger. Played back with two Cs placed
  where the keys were, the check confirms 15, names another finger 4 times (each with that finger
  on the key and the asked one more than a key away), says of one that it may have been another
  finger, and leaves none untold; before this change it confirmed 14 and still half-blamed the
  little finger. On the third recording the same change takes the notes read as asked from 35 to
  40 of 60 with a guide lined up by hand, the 16 it calls another finger unchanged.
  Keys found from the playing are only gone by near where they were found, within four white keys
  of the keys played so far, and only while the fingertips seen lately agree with them. After a
  fingertip seen going down somewhere else than its key, or two in a row that are off it, the
  check says it could not tell until one agrees again, and a wrong hand or finger is not called:
  that was the case after one mark in seven on the recordings. So keys that are no longer where
  they were found do not turn every note into a wrong hand.
  It does not change stats, and Runs are not checked yet. Every press is also saved, with
  each hand joint from 0.3 s before to 0.5 s after and what the prompt asked for, so the check can
  be measured and improved from a shared recording (the newest 6 MB are kept). On phones it
  reports that hand tracking is not available.
- **Diagnostic log**: Settings, Troubleshooting keeps a record of what the app, the keyboard and the
  hand tracking did (every Bluetooth step with the codes the device answered, the first data
  packets, each key press and how it was judged, crashes). **Copy events** puts recent events on the clipboard,
  **Share full log** sends a text file with those events, all saved practice results and available
  hand-joint recordings. **Keep a copy in Drive or Files** writes the same report to a file of
  your choosing after each round, when you switch to your own piano, and when you leave the app. The file picker lists Google Drive
  when its provider is available. Settings shows the last successful write or a failure. Virtual
  rounds include pointer presses received, keys played, tracked hand updates, placement and fingertip
  presses, including rounds with zero notes. Aligned real-piano rounds report the count, mean and maximum time from the MIDI event timestamp to submission of the XR strike effect. The event section holds the newest 1,500 lines, followed
  by labeled `history.csv` and `hands.csv` sections. Finger check records joint positions around MIDI
  presses while active. Each report includes the hand samples still on the device. The log contains no
  Bluetooth addresses. If a paired keyboard connects and then never answers, forget it in the
  device's Bluetooth settings and pair it again: that is an out-of-date pairing.
- **Timing**: a key press is time-stamped the moment it reaches the device (on the Bluetooth or
  MIDI thread, or from the touch screen's own event time), not when the app gets round to handling
  it, and it is handed to the app ahead of any redraw that is waiting for the next frame. For a
  Bluetooth keyboard, notes that arrive in the same radio packet are spaced by the keyboard's own
  millisecond clock, so the gap between two hands and the evenness of a run are not rounded to the
  radio's 11 to 15 ms slots. Results are saved on a background thread, and the diagnostic log
  notes how long each press waited before it was handled.
- **On-screen keyboard** with a built-in piano-like synth: one low-latency audio stream stays open,
  so notes start at once and ring out to silence. It is multi-touch, so chords work, and the black
  keys play too (prompts only ever use the white keys).
- **Rounds**: practice runs in rounds (20 keys by default, or a **60s sprint** with a countdown bar on the card and saved per-mode best counts) that end with a summary comparing you
  with your last round and your 7-day average.
- **Practice that goes where it is needed**: the app follows every combination of hand, finger and
  key on its own: how long it has taken you lately and how often you miss it at the first try. What
  is slow or missed is asked for more often, what is quick and sure less often but never not at
  all, and a prompt you missed or had to hunt for comes back three to five prompts later. Slow is
  measured against your own recent pace, so it keeps its edge as you get quicker. **Settings →
  Practise what needs it** turns this off, and everything is then asked for equally often. The
  diagnostic log says why each prompt was chosen.
- **Feedback against yourself**: each press is compared with your usual time for that key, with a
  small celebration for a personal best or a level up.
- **Key mastery**: every key has a level (Learning, Getting quick, Instant, Reflex) and a ring
  that fills or drains with your latest presses. In Letters only and Runs, Instant means a typical
  time of 1.2 s or less (Getting quick 2.0 s, Reflex 0.8 s). Finger + key and Both hands also name
  a finger, so they are given half as long again (Instant 1.8 s, Getting quick 3.0 s, Reflex 1.2 s),
  and the timer colours and chart guide lines move with them.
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
  go on the upright half, and the flat half below the hinge is all keyboard. Where the phone
  has a hinge angle sensor this starts at a gentle bend (160 degrees or less, 180 being flat),
  earlier than the system's own "half opened" state.

## Building

Requires JDK 17+, Gradle 8.13+ and the Android SDK (platform 36).

```
gradle :app:assembleDebug        # APK in app/build/outputs/apk/debug/
gradle :app:testDebugUnitTest    # unit tests, including the studio on a simulated XR device
gradle :app:lintDebug
```

The studio's 3D models are generated, not drawn by hand. `python3 tools/make_strike_effects.py`
writes the animated effects shown above a played key (the wrong-hand and wrong-finger ones among them), a still
copy of each symbol, and the lights that lie on the key (plain Python, no other tools needed);
`blender -b -P tools/make_studio_models.py` rebuilds the virtual piano and the amber pointer.
Every shape in a model must come with an index list (`indices` in glTF). The renderer on Android
XR glasses refuses a model without one ("Invalid index range" in the diagnostic log) and the
effect silently never appears; `StrikeModelsTest` checks the models for this.
Run `python3 tools/make_song_lanes.py` to regenerate the song models. They glow in their own
colours the way the strike symbols do, which is the form known to show on see-through glasses;
`StrikeModelsTest` checks that too.

Pushing to `main` runs the tests, Android lint, and the APK build. To publish an update, bump
`versionCode` and `versionName` in `app/build.gradle` and rewrite `docs/release-notes.md`, whose
first line names the version it is for (`<!-- v2.23.0 -->`).
The workflow reads the version from the signed trainer APK and publishes one GitHub release for that version.
It refuses to publish notes written for a different version.

Releases are signed with one fixed key, kept in the repository secret `ANDROID_DEBUG_KEYSTORE_B64`
(a base64-encoded debug keystore), so each version installs over the last. The workflow passes
the key file to Gradle as `TRAINER_KEYSTORE` and fails if the finished APK does not carry that
key's signature. A build made anywhere else is signed with that machine's own debug key and will
not install over a release.

## Stats file format

One row per key press:

```
time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms,run_ms,evenness_pct
2026-12-05 09:14:02,1796462042000,letter,R,0,F,840,1,,,
2026-12-05 09:14:05,1796462045000,finger,R,2,C,1310,0,,,
2026-12-06 09:20:11,1796548811000,both,B,3,G,1420,1,45,,
2026-12-06 09:25:40,1796549140000,run,L,1,A,980,1,,2310,91
```

- `mode` is `letter`, `finger`, `both` or `run`. `hand` is `R`, `L` or `B`; it is empty for
  Letters only rows saved before that mode named a hand.
- `reaction_ms` is the time from the prompt appearing to the key press: in `both`, to the second
  hand landing; in `run`, to the first note. `correct` is 1 or 0.
- A prompt that is missed is saved as one wrong row, however many more wrong keys are played for
  it, followed by the right row when it is answered; that row's `reaction_ms` runs from the prompt
  appearing. Files from before v2.19.0 have a wrong row for every wrong key.
- `hands_gap_ms` is how far apart the two hands landed in a `both` row.
- `run_ms` is first note to last note of a run, and `evenness_pct` is how evenly spaced its nine
  notes were (100 minus the spread of the gaps between notes as a percentage of their average).
- The last three columns are empty where they don't apply. Files saved by earlier versions,
  without them, still import.
