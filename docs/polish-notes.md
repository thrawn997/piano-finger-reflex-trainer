# Polish notes

What the player said after v2.17.1 on the glasses (XREAL, Roland GO:KEYS 3), what was done about it in
v2.18.0, and what is still open. Nothing in v2.18.0 has been tried on the glasses yet.

## Song overlay looks wonky, hard to tell what is what or whether it is lined up

Done:
- The key to play next is lit as a whole key in the key's own shape, and the pressed key flashes green or
  red the same way. A wrong key is then seen beside the wanted one, which also shows how far off the
  overlay is.
- Straight lanes are the default; the hub's fan of strings is an option.
- Bolder lines on pads, bars, outlines and rays.

Open:
- The overlay is only as good as the two-finger line-up, which the log puts at 1–2 cm. In Für Elise 13 of
  22 wrong keys were "the next key down from the one wanted". The key learner's corrections are not
  applied while a song is open; applying them there is the next thing to try.
- The learner once reported keys at 1.08 of full size (25.5 mm) and then went back to 0.99. Worth a look.
- The device re-scales the app's window (3–4.4×) on coming back into full space before the keys are known.

## Panels stand at 90° to the keyboard; want them tilted away

Done:
- Lean raised from 38° to 45° (console, window, prompt card); song panels 42° → 48°, wheel cards and index
  likewise.
- The log shows the console and the window had both been moved by hand. The system's move is believed to
  leave a panel upright, which would explain the complaint: they are now leant back again after a move.

Open:
- Whether the system move really stands panels upright is a guess from the log. If panels still look
  upright without having been moved, the lean itself needs to be larger or made adjustable in Settings.

## Effects not bombastic enough, clustered around the finger

Done:
- Symbols 1.5× larger, placed 68 mm up a white key (88 mm for black) and lifted, past the fingers.
- Right: shafts of light, two rings, 14 sparks, twinkles. Wrong: harder shake, shock ring, embers.
  Milestone: crown of stars.

Open:
- Songs show only the small hit marks and now the key lights, not the big strike symbols.

## Material console

- It closed the app within a second of the window being switched off, on 12-08 and again on 12-09. No
  Java exception was logged, so it is a native crash or the system closing the app. The session that
  "worked the second time" was the ordinary console: the safeguard had switched Material off.
- v2.18.0: with the Material console the window is left enabled and made transparent instead of disabled.
  The app now logs the device's reason for its last exit at start-up (tag `app`).
- Not made the default until it has survived on the glasses. Material 3 for XR proper (alpha, needs
  compileSdk 37.1 and AGP 9.3.1) is not adopted.

## Practice algorithm (v2.19.0)

From the practice history in Drive: prompts were uniform at random, the weak-spot option could not tell
keys apart at this level, and repeated misses of one prompt were each saved. v2.19.0 adds `PromptPicker`
(per hand, finger and key; recent presses weighted; missed prompts back 3–5 later) and saves a missed
prompt once.

Considered and left for later:
- Saving the key actually played, and the attempt number, in the history file (the diagnostic log has
  the played key already).
- The four gaps between the notes of a run.
- A drill that holds one finger down while another plays. The glasses already check which finger played.

## Lining up the keys (v2.20.0)

Measured on fingertip positions recorded on the glasses: one fingertip seen playing is about 5–7 mm out
along the keys; a dozen put the ends of the keyboard within about 5 mm, thirty within about 2 mm. Two
held fingertips are 1–2 cm out.

Done: a guide lined up by hand or remembered settles onto the keys as played once twelve fingertips
agree (3 mm to 35 mm, key size within 4%), also during songs, where the lanes follow.

Open:
- Lining up by playing a few keys in place of holding two Cs; a wider pair of keys; surface detection; a
  marker or the key pattern seen by the camera, if the device allows it.

## From the outside audit (v2.21.0)

Done: full-size keys assumed until the fingertips are spread enough to say otherwise; the two-C hold
takes the middle of five readings and drops the one furthest out; day names worked out once a day, not
once a press; a right key shows a tick until the finger check agrees, then the flourish; strike symbols
and closing brackets in songs; the day's goal on the console during a round; key names in blue on
see-through glasses; gold stars in the song list.

Waiting on data:
- Depth from the black keys. No black-key press with a seen fingertip had ever been recorded, so the app
  now writes down where the fingertip was for the first forty of a session. Decide from those lines.

Left, each needing a try on the glasses or a decision:
- An anchor in the room for the keys in place of asking four times a second where the space is.
- Loading the models side by side at the start.
- Finger check by how bent each finger is; black-key and chord drills; sound placed at the key.
- The Material console's size and moving it by hand; the XR entries in the manifest.

## Coaching at the keys and head lean (v2.22.0)

From a second outside review. Done: momentum, milestones, run progress and a round recap on the card at
the keys; song verdicts in colour; the day's goal on the Material console; panels at the piano lean
toward the head (`HeadLean`, asks for HEAD_TRACKING once, 4 degree steps, never in a round or a song).

Declined, with reasons: gradients, sheen and a rotating badge (washed out on see-through lenses); shape-
matched hover glows and click tones; moving the prompt and song panels to Compose for XR before the
Material console has survived a session; a pace ring on every prompt; start-mode entries in the manifest.

Later, after a session on the glasses: mastery colours on the keys between rounds; beat lines and a
count-in pulse in the lanes; practise the part of a song that went worst; a 60-second sprint.

## Anchored Material console, optical-XR polish, mastery key glow & 60s sprint (v2.23.0)

Done:
- **Head lean (`HeadLean`, `SpatialStudio`):** front-of-piano check (`standBack`) ignores head poses behind the keys; time-based EMA (`TAU_MS = 2500`, `SETTLED_MS = 2000`) smooths consistently regardless of refresh rate; permission guards keep the window visible while asking (`!headLean.asking`) and switching off resets panels to 45°.
- **Material console & window isolation (`MaterialDock`, `StudioWindow`, `SpatialStudio`):** `statsPanel` hides cleanly alongside the window (`!panelHidden`); `MovableComponent` and stray touches are blocked while the window stays transparent behind `MaterialDock`; the day's goal moved out of `Panel` into `Under`'s hidden `"Songs"` slot during rounds.
- **Coaching card (`KeyboardPromptView`, `MainActivity`):** Runs 9/9 trail lights the final dot on `right()` before advancing (`stepComplete`), `display(KeyboardNotice)` clears stale `cheer`, `momentum` initializes at round start, milestone chime added, and `"Watch X"` recap appears only when a key actually lagged (`> avg + 150 ms` or missed) beside `"Clean round!"`.
- **Additive XR panel polish (`HoverTarget`, `SpatialDock`, `SongCarousel`, `SongRunway`):** replaced `xr_pointer_outline` drawables with `HoverTarget` canvas hover/press highlights, applied `Ui.displayTypeface()`, added crisp card borders (`SongDeck`, `SongResult`), removed washed-out stroke from cue text, added a 650 ms `SongResult` star-pop reveal, and isolated virtual-piano song panels/carousels (`adjustable`) from physical `PanelLean`.
- **Song rhythm & weak-part shortcut (`SongRunway`, `SpatialSongs`, `SongChart`, `tools/make_song_lanes.py`):** barlines and beatlines in parallel lanes, pulsing count-in brackets on the opening key, violet `song_brackets_black` on accidentals, and a direct `"Part N"` practice button on `SongResult` for the weakest phrase.
- **Between-round mastery glow & 60s sprint (`RealPianoGuide`, `MainActivity`, `tools/make_strike_effects.py`):** aligned keys glow in tier colours between rounds (`masteryGlow` Settings toggle) via pooled key slabs (`key_white_hand`, `key_white_quick`, `key_white_ok`, `key_white_reflex`), plus a `60s` sprint option in Round length with card countdown and saved per-mode best count.
- **Staged model loading (`SpatialStudio`):** core strike symbols and key lights load before opening the studio, while secondary strike symbols and tier mastery slabs stream in sequentially behind a cancellation guard.
- **Material console anchoring & default promotion (`MaterialDock`, `SpatialDock`, `SpatialStudio`, `MainActivity`):** anchored Compose XR `SceneCoreEntity` directly in `activitySpace` (preventing arbitrary `subspaceRootNode` room drift/scaling), enabled direct hand movement via `SubspaceModifier.movable` with `MovePolicy.system`, added top grab-handle pills on both consoles and a one-tap `"Dock"` reset when moved away from the keys, snapped consoles back to the keys on re-alignment (`onAligned`), and promoted `MaterialDock` to the default spatial console.
- **Adaptive prompt scheduling (`PromptPicker`):** added an 8-prompt session warm-up grace for slow-only re-queues (`WARMUP_PROMPTS`), expanded retry spacing (`3 -> 8 -> 18` prompts with a 3-retry cap reset on a clean on-pace answer), ignored away-from-keys pauses (`> 10s`) from triggering `hunted` re-queues, softened `SHARPNESS`/`EVEN_SHARE` (`0.55`/`0.20`), and centered the same-hand reach term around mean key distance so staying on the same hand no longer biases against hand switching.

## Material console stability, front-of-key alignment, song reset & adaptive pacing (v2.24.0)

Done from real XREAL Android XR Puck & Roland GO:KEYS 3 logs:
- **Material console crash fix (`MaterialDock`, `SpatialStudio`):** removed `SceneCoreEntity` out-of-band `Entity.parent` mutation (which triggered native `SIGABRT` under Impress) and replaced it with read-only `SubspaceRoot` pose/scale observation countered purely inside Compose `Subspace` via `SpatialBox` + `SubspaceModifier.semantics`; removed concurrent `extraModelsJob` background GLB loading so all strike and mastery models load sequentially before `makeConsole()`.
- **Front-of-key alignment (`tools/make_strike_effects.py`, `tools/make_song_lanes.py`, `KeyboardGuide`, `SongRunway`):** shifted `Z = 0` flush with the front lip of white keys across `key_*` key lights, `song_key*` slabs, `promptPose`, `STRIKE_BACK*`, `STAND_BACK`, physical `GATE` (`80 mm`, range `40..125 mm`), and `SongPlacement.virtual` (`front = .076f`).
- **Manual calibration protection (`KeyboardLearner`, `RealPianoGuide`):** included sample-count uncertainty and a `2.5 mm` full-size band in `KeyboardLearner.fit()` so 5–8 noisy taps across 2 octaves stay near `23.5 mm`; blocked scale-distorted (`> SURE_SCALE`) lines in `elsewhere()` from overriding manual calibration (`MOVED_MARKS = 8`, `MOVED_KEYS = 1.25f`); preserved manual front-edge depth along `standBack` in `settle()`.
- **Song Adjust reset & migration (`SpatialSongs`, `SongCarousel`, `SpatialStudio`, `songs.xml`):** added `SpatialSongs.resetAdjustment()`, auto-reset on fresh guide alignment and removal, automatic one-time migration clearing pre-v2.24 (`gateCoord < 2`) offsets on startup, and a one-tap **Reset** button on `SongDeck`'s `Page.ADJUST`.

## Unified Material mini dock, auto-enter & 5-card carousel (v2.25.0)

Done from real XREAL Android XR Puck testing & `v2.24.0` Drive logs:
- **Unified Material 3 mini dock (`SpatialDock`, `StudioWindow`, `app/build.gradle`):** removed `androidx.xr.compose` (`MaterialDock`) — whose `Orbiter` disposal + scale transition triggered Impress native `SIGABRT` when saved keys were recalled — and replaced both legacy consoles with one Compose Material 3 mini dock rendered on SceneCore `PanelEntity`s (`panel`, depth-offset capsule `under`, expandable `modeWing`, and `prompt`). Added quick **Length** and **Hands** cyclers, shortened **Align**, and compact **More / Fold** that unfurls `StudioWindow` (`WIDTH = 0.42 m`) right above the mini dock even before alignment.
- **Auto-enter Spatial Studio (`SpatialStudio`, `MainActivity`, `strings.xml`):** XR devices now enter Spatial Studio automatically on launch (`autoEnterStudio` pref defaulting `true`, toggleable in Settings), while manual **Exit** sets `leftByHand` cleanly to stay in Home Space.
- **5-card carousel & NIN surface (`SongCarousel`, `ExpandedSongs`):** widened the curved carousel to 5 cards (`FRONT 1.12`, `SIDE 0.84`, `FAR 0.66` across `RADIUS 0.148 m`, `STEP 40°`) and moved Nine Inch Nails (*13 Ghosts II*, *2 Ghosts I*, *1 Ghosts I*) to the end of `expandedSongs()` so *1 Ghosts I* and *2 Ghosts I* appear immediately on the initial left arc.
- **Mid-song key adjustment fix (`SongRunway.relocate`, `SpatialSongs.keysMoved`):** active mid-song `keysMoved()` calls now relocate `SongRunway` without clearing loaded `lanes`, preventing `NoSuchElementException: Key 3 is missing in the map` during real-piano play.

## Stereo acoustics, sculpted 3D effects & Obsidian Glass UI (v2.26.0)

Done across audio, 3D geometry, kinetic animations, spatial panels, and 2D views:
- **Stereo synthesizer & expressive soundscape (`Synth`, `SynthEngine`, `MainActivity`, `SpatialSongs`, `SpatialDock`):** expanded to 12-voice stereo output (`CHANNEL_OUT_STEREO`) with felt-hammer strike transients, natural keyboard stereo panning, and a zero-allocation 4-comb / 2-allpass stereo `HallReverb` that decays to exact silence. Added distinct `WOODBLOCK` (accented count-in metronome), `CHIME` (celesta arpeggios differentiated for momentum, personal best, level-up, daily goal, and 1/2/3-star song fanfares), `UI_TICK` (delicate spatial dock & carousel clicks), and `HAND_NUDGE` (warm double-knock for wrong hand/finger).
- **Sculpted 3D runway & strike fireworks (`tools/make_song_lanes.py`, `tools/make_strike_effects.py`, `SongRunway`, `SpatialStudio`):** upgraded `song_hub` (8-faceted crystal prism inside gold outer halo and 26°-tilted cyan gyro ring), sculpted jewel chevrons (`song_note*`), 3-band laser sustain light-pipes (`song_ribbon*`), beveled landing pads (`song_pad*`), champagne-gold barlines (`song_barline`), electric-cyan/mint strike bursts (`strike_ok`, `strike_tick`), and 6-gem spiralling milestone fireworks (`strike_star`). Added live landing-pad impact swells (`padPulsed`), hit-mark spring lift/shake pops, faster streak hub rotation (`STREAK_TURN`), and a 4-key golden firework wave across the physical keys on 3-star song completions.
- **Obsidian Glass & Luminous Edge spatial UI (`SpatialDock`, `SongCarousel`, `SongRunway`, `KeyboardPromptView`, `SongBrowser`):** gave spatial panels obsidian vertical glass gradients, top specular rims, gradient borders, a live daily-goal fill bar in the dock, glowing 18-note melodic contour sparklines + tempo badges on song carousel cards, glowing timing-verdict rails & song-progress micro-bars on `SongReadout`, celebratory golden 3-star radial aura on `SongResult`, and glowing halos on prompt badges, momentum pips, active Runs trail steps, and fingertip highlights.
- **Phone & unfolded window polish (`PianoView`, `BurstView`, `PromptBadgeView`, `MomentumView`, `RingView`):** added cached ivory/ebony key gradients, black-key specular faces, and 380 ms smooth key-flash fade to `PianoView`; multi-shape star/ribbon confetti + expanding shimmer ring to `BurstView`; sculptural radial sheen + outer rim to `PromptBadgeView`; and smooth animated glow transitions to `MomentumView` and `RingView`.

## Live auto-synced stats CSV in Drive or Files (v2.27.0)

Done:
- **Zero-OAuth Drive/Files stats auto-sync (`MainActivity`, `page_progress.xml`, `strings.xml`, `StatsAutoSyncTest`):** added **Keep live copy in Drive or Files** (`CreateDocument("text/csv")` -> `piano-reflex-stats.csv` + `takePersistableUriPermission(FLAG_GRANT_WRITE_URI_PERMISSION)`) on a dedicated serialized `statsCopies` executor. Automatically updates the linked pure-CSV file after every round, on import or delete, and on `onStop()` whenever presses changed or a previous sync failed, skipping redundant writes when unchanged and exposing **Sync now** + live sync status (`Last synced: <time> · N presses` or offline retry notice).

## 3-point black-key depth & plane tilt calibration (v2.28.0)

Done:
- **3-point plane math (`KeyboardGuide`, `SongRunway`, `KeyboardMemory`, `SpatialStudio`):** added `KeyboardSpan.measure(low, high, black)` anchored against the front tip of any black key between the two Cs (`BLACK_FRONT_DEPTH = 48 mm`, `BLACK_STEP_UP = 12 mm`). Cancels front/back white-key finger offset (`±35 mm` clamp), refines lateral centering (`alongErr / 3`, `±8 mm` clamp), and captures keyboard surface tilt with a 5 mm vertical noise deadzone and `±6°` clamp. `lightPose()`, `strikePose()`, `SongPlacement.physical()`, `RealPianoGuide.settle()`, and `KeyboardMemory` (optional 9th float in `SPAN`) all carry the calibrated plane tilt seamlessly.
- **Guided Step 3 with one-tap skip (`RealPianoGuide`, `KeyboardPromptView`, `strings.xml`):** manual **Align** now shows Step 3 (`Badge.THREE`, `"Now a black key"`) with both C markers visible and a tappable card (`offerSkip`) to finish immediately with two Cs (starting a round on Step 3 also commits the two Cs cleanly; two-Cs-together quick alignment remains instant 2-point).

## Parallel calibration, unobstructed mini dock & hinged menu unfurl (v2.29.0)

Done from real XREAL Android XR Puck & Roland GO:KEYS 3 testing & `v2.28.0` Drive logs:
- **Parallel calibration & yaw auto-straightening (`RealPianoGuide`, `KeyboardGuide`, `strings.xml`):** manual Align Steps 1–3 now sample both hands' index fingers (`pickHold()` disambiguates left low C / right high C / black key), eliminating the cross-body reach bias that caused a systematic 1.2°–2.2° clockwise yaw skew. Updated `RealPianoGuide.settle()` to preserve only the midpoint calibrated front-edge depth along `standBack` instead of projecting out depth independently at both endpoints, so 12+ played notes automatically straighten any remaining yaw error dead-parallel to the keys while locking 3-point depth. Made `KeyboardSpan.plane()` explicit `level(across) * fromAxisAngle(Right, pitchDeg)`.
- **Unobstructed mini dock & idle Play card awareness (`KeyboardGuide`, `RealPianoGuide`, `SpatialStudio`):** raised `KeyboardSpan.STAND_UP` (`115 mm -> 205 mm`) and `STAND_BACK` (`220 mm -> 245 mm`) so the Material mini dock and its lower `under` pill bar clear the seated sightline over `promptPose` by >4.5 cm; added `suppressIdleCard` (`{ menuOpen }`) so the floating Play card hides whenever **More** is open and returns on **Fold**.
- **Hinged menu unfurl from mini dock (`StudioWindow`, `SpatialStudio`, `SpatialDock`, `MainActivity`):** fixed the `v2.28.0` bug where `StudioWindow.stand(true)` ran while `mainPanelEntity` was disabled and then tripped `moved == true` on SceneCore re-enable, leaving the giant full-size window in the background. `SpatialStudio.home()` now enables `mainPanelEntity` before `StudioWindow.stand(true)` (and hides before releasing on Fold), `StudioWindow` trusts only real `EntityMoveListener` drags (`held || byHand`), checks live pose/scale against compositor resets, and animates a smooth 220 ms hinged unfurl (`WIDTH = 0.38 m`, `GAP = 0.012 m`, `+10°` outward cockpit tilt) straight out of the top rim of `SpatialDock`. Keeping the dock active while `menuOpen` is true lets **Progress** and **Settings** stay hinged above the dock until **Fold** returns cleanly to Practice.

## Where the picture sits against the keys (after v2.34.1)

From the `v2.34.0` logs: the guide stays where two Cs were held (#133), yet lights and symbols still look a little left of the key pressed. The guide is drawn from fingertips as the device follows them, so what is left is how far the device has a fingertip from the real finger plus how far the lenses show a point from where it is. No log holds either.

- **Declined by the owner: sliders or nudge targets for the offset.** It is to be measured, not dialled in.
- **Check the picture (`PictureCheck`, `RealPianoGuide`, `HandTracker.fingertip`):** a thin line down the middle of three white keys in turn (`key_line.glb`, loaded only when the check is first begun), each pressed with an index fingertip on the line as seen. The fingertip that went down is taken by its fall alone, never by where the keys are thought to be, and its distance from the line is logged press by press and in sum. 
- **First log (v2.35.0):** nine presses over three checks, every one with the fingertip right of the line, +0.3 to +5.4 mm, +2.3 mm on average; 156 sure presses in the rounds after had the fingertip +3.1 mm right of the middle of its key. Ten presses were turned away: pressed slowly the whole hand goes down and the fall names no finger, so the index fingertip resting on the key is now taken where the fall names none.
- **Drawn by it (`RealPianoGuide.drawn`, `KeyboardSpan.shifted`):** a finished check whose presses are within 6 mm of each other moves everything drawn at the keys by its average (12 mm at most), a second check adds what is left, and lining up anew drops it. The finger check and the keys found from the playing still go by the keys as lined up. Not kept across sessions.
- **Asking the device's cameras** to find the keyboard or a printed marker depends on what the glasses give an app: `DeviceSightProbe` writes that down once the studio has stayed open.
- **Second log (v2.36.0):** four alignments of the same keyboard by two Cs came out at 0.97 to 1.00 of full size, and the check after the 0.97 one read +3.1, +6.3, +8.1 mm going up the keys: an offset plus keys drawn too narrow, which one average cannot put right. Keys lined up by hand within 3.5% of full size are now taken as full size about their middle (`KeyboardSpan.fullSized`); mini keys are a tenth and more smaller and are left alone. A falling finger more than a key from the lit key is no longer read as the press: one was read 30 cm away.

## A world behind the keys, and one card over them (after v2.47.0)

The player asked for one step back and "polish to 11". None of this has been tried on the glasses yet.

- **The lake (`LakeStage`, `assets/stage/*.agsl`):** two ordinary see-through panels with a shader for a picture. See-through *models* were not tried, because none has ever been shown on the glasses; panels always have. Everything bright in it is a solid edge, as the notes on washed-out gradients above ask. It is built after the rest of the studio, and stays off after a start in which the app closed while it was coming up.
- **One card (`SpatialDock`, `HomeCard`, `StudioLook`):** the row of eight drills, the capsule bar and the wings are gone. On opening, the card says where the player is on the path and has one thing to press; the drills have a page of their own. The card folds away in a round, and the strip under it holds Stop and the count only.
- **Lessons, not drills (`HomeCard`, `SpatialDock`, `Climb`):** the page of eight drills looked like eight things to do, and after choosing one the only sign of it was a small button that said “Step 4”. The player asked for three things: to know which step to be on, to be able to try a later one and see that they had, and an easy way back. So the page shows the path, a lesson at a time: all ten steps at once were tried on paper, and each was too small to say more than its name. There is one colour for “your step” and one for “somewhere else”, and the second goes round the whole card, the strip in a round and the star in the sky, because a word alone is not read while playing. Before a round of something else Play is still the bright button, since it was asked for; after it, going back is. A drill chosen in the app's own window goes on the card too, and the card at the keys names it and begins it: there is only ever one thing to begin, wherever it is touched. Nothing is locked: a player who knows some of it already should not have to prove it first.
- **Few words (`SpatialStudio.short`):** what was written for the app's window is said in a line on the card, and what goes without saying is left out. A test keeps every sentence the note guide can say within 66 letters there.
- **The path in the sky (`Climb`, `sky.agsl`):** a star for each step. It is drawn up to where the player is on opening and draws back in a round, and songs keep the sky to themselves.
- **The card at the keys (`KeyboardPromptView`):** in the console's type and colours, with the letter, the finger and the staff as large as they go. The dots that circled the letter and the second and third gauge are gone: they were light that said nothing. The space in the typeface is wider than its makers drew it, since at this size words ran together.
- **The road over the lake (`SongRoad`, `SongLanes`, `SongRunway`):** a song's notes come down one picture, drawn on a panel that lies on the water from the keys to the far shore. Some two hundred entities, 51 model files and the code that moved them are gone. A note is seen six beats before it is due, which was asked for: before, it set out a hand's width behind the keys. A shader was begun for it and given up: a plain canvas keeps the letters sharp, costs next to nothing where nothing is drawn, and can be looked at by the tests.
- **On top of the keys, not on the water:** the road is level with the white keys and more than a centimetre under the tops of the black ones, so what belongs on a key is drawn where the player's eye sees it on that key. Where the eye is comes from the head, if the device says, or from where someone usually sits; the lanes are laid again only when it has moved 4 cm, which is a millimetre on the black keys.
- **Three ways for the notes to come:** straight ahead, a fan and a swoop. "Straight from the sides" and "swoop" looked the same to the player, since the old lanes were too short for a curve to show. The hub is gone, and the small key map with it: the notes carry their letters now.
- **What a key played gets:** its own light on the key and up its string, a word only when it was early or late, a red key with a cross on it when wrong. The big strike symbols are no longer shown over a song. At every tenth in a row gold runs across the water, in place of a star that hung over the lanes.
- **Fireworks and nights (`Fireworks`, `Night`):** drawn by the two shaders that were there, so no panel or model was added. The gold effects over the keys at the end of a song are gone: nobody looks there then. A head bent over the keys does not see the sky, so the fireworks shine down the water as well, which is seen, and makes one look up. The sky is drawn as often as the display allows only while something goes on in it.
- **The song wheel (`SongCarousel`, `SongCard`, `SongConsole`):** the cards used to stand on a drum 15 cm deep that turned them away from the player: seen from the seat, only the one in front could be read, and the pills of the kinds stood in front of the rest. They now lie on an arc whose every card faces the eyes, side by side, and the wings lie in the slope of the console. A test works out from the seat what each panel covers, so that moving one shows at once if it hides another. The glass, the rims and the glows of v2.26 are gone from all of it: they made everything equally bright.
- **Falling stars (`StarGame`, `StarField`, `SpatialGames`):** the first thing in the studio that is only for fun. Where a star falls says nothing about its key, or one would play by eye and not read; a dotted line gives the key away for a note not met before and just above the water. The points stood over the far shore at first, where every other star fell across them. They are behind the keys now, and only the words between waves are in the sky. Seven stars, two rays and the rest are panels made once and moved; none is taken down while the studio is up. The best score has a file of settings of its own and nothing goes into the history.
- **Echo (`EchoGame`, `EchoSky`, `EchoPlay`), and a frame for games (`Game`, `GameStage`, `SpatialGames`):** the ear is trained by nothing else in the app. The melodies are the openings of the library's own songs, cut at a bar line, so that what is learnt by ear is a piece of music and not a row of notes. The staff stands low over the water, where the card of the game was, to be in the glasses' view together with the keys. The stars tell how high a note is written all the time, but its letter and its key only while they are being taught; with the stars hidden too it would be a test of memory more than of the ear. The first constellations stand low in the middle of the sky, just above the peaks, because with a fixed place for each song the first one flew out of the glasses' view. A new game now needs its rules, its pictures and a class that is a `Game`; opening, beginning, stopping, telling and the light between the keys and the picture are the same for all.
- **Jam (`JamGame`, `JamMusic`, `Band`, `JamSky`):** everything else in the app asks for the right key, and nothing in it let the player play something of their own. The band plays notes, bar by bar, and is no recording: so it can fill up as the player gets going, leave them room, and end on its first chord whenever they stop. It keeps the time in the sound itself, and what is seen goes by that. Each mood has a scale out of which nothing clashes with any of its chords, so no key is marked wrong, and one that is not lit gets the same light as any other when it is played. The lantern whose chord is heard gives way to the left as the next one comes in: at first the next went behind it, and its name was hidden for the last second before the change. The tune the celesta plays after two quiet bars is there for whoever does not know what to play. How loud the band is at its fullest, next to the player, is measured by a test: by ear it had been set against the piano of v3.1, and was nearly as loud as the one after it.
- **Whole keys, not dots (`KeyLights`):** at first a ray in Echo ended in a dot of light a centimetre wide, in the narrow part of the key between two black ones. On the glasses it was hard to tell which key that was. A key is lit in its own shape now, front and tail, with its letter, and burns for as long as its note does. It goes out a little before the next note, so that the same key twice is seen twice. Both games use the one picture, which lies on the keys like the road of a song.
- **One slip, one miss (`RunJudge`, `WantedKey`):** a run from a wrong key, or one that went wrong half-way, used to count every key of it that did not fit, and the player could not tell whether to go on or go back. A slip counts once now, and nothing after it does until the first key is played again. That key is lit whole, as in the games: a pointer on it was tried first and was too small to be noticed beside the red key. A first key that is only passed in playing on does not start a run, since the hand is not there to begin. The voice waits until the hand has rested for .7 s, because it used to begin its prompt anew with every key.
- **Time for the turn (`RunJudge.Way`, `LessonPath.runsLately`):** for runs that hang at the little finger the advice was “Quicker off finger 5”, which asks for speed where the hand needs time. It names a slower pace now, and a light goes along the fingers on the card at that pace, once and before the run is begun: a click would be heard over the player's own keys, and a light that went on would be chased. In a whole run the step that needs the work is one of eight, so while it is the slow one every third prompt is the turn alone. Those are not saved. Five keys are sooner even than nine, and would have moved the mark on the path.
- **The voice (`PromptVoice`, `RecordedWords`, `Synth.Speech`, `tools/make_voice.py`):** the player heard B and D as the same letter from the device's own text-to-speech, and heard most of a prompt after the key was down. English has five keys that differ in nothing but how they begin (B, C, D, E and G), and that beginning is short, quiet and high: just what small open speakers and a room take away. The words are now recorded from an open voice. Each letter is one of some hundred takes, the one that a phoneme recogniser told surest from the others through a small speaker, in quiet and in noise; making its consonant louder and brighter helped (in "F" that is its end), slowing it down did not. In heavy noise the recogniser still takes some flats for sharps. Of two voices the player picked this one by ear; how it sounds from the glasses an ear has yet to confirm.
- **A smoother voice:** the player still found the recorded voice a little rough. It was creak: the voice drops into it where a word ends and where one word runs into the next, some takes more than others, and on small speakers that is a rattle. Of a hundred ways to say a piece the smoothest are said a little faster, with the words joined, and as if the sentence went on: "letters only" went from the roughest piece to a smooth one just by that. Where the creak sits at the very end it is cut off with a fade. That easily takes the last sound with it ("left" became "le", "staff notes" lost its "s"), so every piece was given to the phoneme recogniser again. What was too loud used to be turned down within 8 ms, which was rough in itself. It takes 40 ms now, except in the names of the keys, whose consonants need the quick way. The samples between the recorded ones were guessed from their four neighbours, which mirrored every "s" as a hiss above 12 kHz; now they are worked out properly. In all there is a seventh of the creak left, and the names are told from each other as surely as before.
- **Whole phrases, two voices:** the player still called the voice robotic. Its pieces were the reason as much as the voice: “right 3” and “C” had each been said alone, with the fall of a finished sentence. The drills ask for about 300 things in all, so each of them is one recording now, from a voice made for speaking (ElevenLabs, Bella and Eric, both picked by the player by ear). Only “hold C with 1, then 3, E” is still two, or there would be thousands. Said at an ordinary pace a prompt took up to twice as long as before. Asked to speak fast, without the comma, and with the rests inside it shortened, it takes about as long as it did. A phrase said in one go runs its words together, and “right E” can become “right D”: a take in which the “t” is not a clear one is not used. The end of an “F” is so quiet that cutting where it gets quiet took it off. A deep voice creaks more by nature, so the man's has a looser limit.
- **"Back to C":** after a slip in a run the voice used to say the whole prompt again, which could be the next one just as well. Now it says where to go back to.
- **The voice as a help, not as a penalty:** the player reacted to the voice more easily than to the card, and wondered whether it should cost something. A penalty would punish looking at the keys, which is right. Instead the voice can wait: the card comes first, and the end of a round says how many prompts were managed without it.
- **The piano (`Sounds`, `SongChart.rings`, `tools/make_sounds.py`):** recordings took the place of sines in v3.1, and the player found the sound less full than before and a little like a synthesizer. Two things did that. A song's notes ended where they are written to end, while the sines had all rung on, so that a broken chord fell apart into short single notes. The notes ring with a pedal now, one for each hand: it comes up at the bar line and with the beat that brings another chord, and a note that would blur with the next gives way to it. And the two microphones had been joined partial by partial in windows of 43 ms, which smears the strike of the hammer. The one with the clearer strike is used now, with each partial brought to the strength that both have together by a filter that sounds nothing ahead of the strike. Soft notes have recordings of their own: what the left hand plays under a tune used to be hard strikes with the treble taken off. The low part of the hardest strikes is turned down a little, because otherwise a whole chord would be turned down for it.
- **The next step after a song (`SongOffers`, `SongResult`):** the card used to offer "Part 3 / 81 BPM" after a weak try, and nobody took it: it did not say why that part, and from there the way led on to the next part and not back into the song. And whoever had three stars in practice went straight to full tempo, a third faster, because the speeds between were a setting on the wheel. The card says "Hard part", "Faster" and "Slower" now, with the tempo, and "Whole song" goes back to where the hard part came from. The setting is left alone, since it would be wrong for the next song. The buttons are as wide as their words need: four of the same width left "Whole song" so little room that it was half as large as "Again".
- **What the bright button means:** one thing on each panel is bright, and it is what is best to do next. On the console that is the pace after the last one played for two stars.
- **Rhythm over the keys (`SpatialDrills`, `RhythmPlay`, `PhraseView`):** with the scales it was the one step that opened the app's own window in front of the lake, with notes the size for a phone. The first plan let the phrase come over the water as well, like a song. That was left out: the lesson is to read from the way a note is written how long it is, and what arrives on time can be played without reading. So the phrase stands still where the card was, and only the light that goes with the click moves. It is judged, saved and logged by the same drill as in the window, so a phrase counts the same in both. The one that was played stays up over the next, smaller and dimmer, until that begins: what to do better is read while looking through what comes. What the games and the drills need of the stage is in `StageShow`.
- **The scales over the keys (`ScalePlay`, `HillView`; what they share with Rhythm is in `SheetDrill` and `SheetView`):** the card in the window answers a run with four figures, and from "the crossings 80% slower" nobody sees which key it was. On the hill an uneven run looks uneven: a late key stands to the right of its ring. One thing is named and is red, the first one the mark asks for that is not there yet, and the rest is left for later. The first key is the start button, so that a hand need not leave the keys between runs. That key is also the last one of a run, and the hand comes past it when it plays on after a slip, so the rule from Runs decides which is meant: a key next to the last one, played soon after it and in the same direction, only comes past. The numbers of the fingers are in the lights and on the keys, the letters small below, because the notes of this scale are known by now and the fingers are the lesson. On the keys they stand at the back, between the black ones, where a hand leaves them free: at the front, where there is more room and a game has its letters, the finger that is to play the key lies on its number.
- **Unknown until it is worn:** whether the see-through road and lake are drawn in the right order, and whether the glasses keep up. A line in the log at the end of each song says how many pictures came late.
- **Left as it was:** `Orbiter` and the other panels of Compose for XR (they closed the app in v2.24), and gradients on anything that has to be read. The one gradient, on Play, runs between two bright colours.
