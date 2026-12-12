# What to look at on the glasses

From every pull request merged since v2.29.0 that needs the glasses. Written by `python3 tools/device_checklist.py v2.29.0 --write`: run it again rather than editing this.

18 pull request(s). Nothing here has been tried on the device unless a person says so in the pull request.

## Questions for the person

- [ ] **Important.** With the virtual piano, does the keyboard appear below the prompt as before, and does "keys to my hands" still bring it under your hands? ([#80](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/80))

## For an agent to find in the diagnostic log

- [ ] After the studio opens, the "loaded …" lines run `case_glow`, `ivory_glow`, `ebony_glow`, `letters_glow`, `guide`, then the strike symbols, key lights and the four `flash_` models, one at a time. ([#80](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/80))
- [ ] "keyboard built with 24 keys" follows, and there is no unclean exit after it. ([#80](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/80))
- [ ] "keys placed under …" appears when the keys are brought to the hands, and "keys back by the prompt" when they are put back. ([#80](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/80))

## Steps written before the one-question rule

17 pull request(s), 46 step(s). These were not narrowed to one question each.

### [#47](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/47) Honor the last Step by step press after a long pause

Merged 2026-12-11.

- [ ] Pause on the last note of a part, then play it once. Check the key responds immediately and the result appears once.
- [ ] Repeat one note earlier. Check that the final note has room to arrive.

### [#49](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/49) Preserve a timed streak when a MIDI callback follows the miss frame

Merged 2026-12-11.

- [ ] Play a phrase with repeated notes on a MIDI keyboard. Check that a quick run earns one celebration per ten and no lingering miss after a credited note.
- [ ] Skip one note and check that the next streak starts fresh.

### [#50](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/50) Ground 3-point black-key calibration constants in keyboard specs and recorded noise

Merged 2026-12-11.

- [ ] Sit at your piano and align with two Cs (tap the card on Step 3 to skip the black key). Note where the key lights sit at the front edge of the white keys and on a black key.
- [ ] Run **Align** again and complete Step 3 by holding the front tip of a black key between the two Cs (e.g. F#). Check that a level keyboard stays flat and note whether the key lights sit better at the white-key front edge and on black keys.
- [ ] Repeat Step 3 once after deliberately holding the two Cs noticeably too far back or too far forward on the white keys, and verify the third point pulls the overlay back toward the keys.
- [ ] Share the diagnostic log afterwards so we can read the new raw lack ... mm back ... mm up figures from your keyboard.

### [#55](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/55) Capture unclean exits with prior log tail and measure studio start-up time

Merged 2026-12-11.

- [ ] Open the app into the spatial studio and complete a normal session, then share or save a diagnostic report.
- [ ] Check that the `Spatial studio:` summary line near the top includes `start-up <N> ms`, and that the log contains `studio start-up: <N> ms from full-space request to first model shown (full space ..., models ..., scene ...)`.
- [ ] After any unexpected close/abort (if one ever happens), launch the app once, share a diagnostic report, and check that the `---- last session ended without a clean exit ----` block with the exit reason and the last 20 log lines appears at the top — and does not repeat on a later launch.

### [#57](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/57) Cancel pending prompts and chimes when a round stops

Merged 2026-12-11.

- [ ] Score a note in practice, then stop and restart quickly. Leave the first prompt unanswered for two seconds and check that it stays put.
- [ ] Repeat at the end of a short round and check that the new round stays open.

### [#59](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/59) Keep the beat grid aligned through pauses and early steps

Merged 2026-12-11.

- [ ] With parallel lanes on, pause on the second E, then play it. Check the next line and F arrive together.
- [ ] Wait longer than the original song length and resume. The grid should still be there, with no catch-up sweep.

### [#61](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/61) Measure mixer timing and add a quieter, adjustable song metronome

Merged 2026-12-11.

- [ ] With the keyboard's own sound on, play a slow phrase and a quick run. Check for delayed or uneven responses, crackles and chimes that overpower the piano.
- [ ] Try all three metronome settings, then reopen the app and check that the choice sticks.

### [#62](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/62) Keep Step by step when retrying the suggested phrase

Merged 2026-12-11.

- [ ] Take your time on several notes in one part of a longer song, then choose that part from the result.
- [ ] Pause at its first note for five seconds. Check that the note waits and the retry stays within view at the keys. Repeat after a timed run to check the pace is clear.

### [#64](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/64) Keep XR prompts and song titles clear over a bright piano

Merged 2026-12-12.

- [ ] Sit at a piano in a lit room. Check each panel against both light and dark surfaces and record any text or controls that disappear.
- [ ] Look down at a comfortable two-octave span. Check that you can read the next instruction and see the landing keys together without looking up.

### [#65](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/65) Loop a part at the keys or build up to full tempo

Merged 2026-12-12.

- [ ] Loop one part three times. Check that the count-in is clear between passes and that Stop works during the count-in.
- [ ] Enable the ramp and hear the tempo rise after a clean pass. Leave a note out on the next pass and check that the speed holds.

### [#66](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/66) Improve finger-check guess when three neighbouring fingers move together

Merged 2026-12-12.

- [ ] Start a **Finger + key** round on a real piano with the finger check on.
- [ ] Play several ring-finger (`4`) prompts where neighbouring fingers naturally dip with it.
- [ ] Confirm no right-finger press is called wrong, and check the diagnostic log for any unsure presses to verify the guessed finger matches the finger played.

### [#68](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/68) Show a quick correction on both keys without leaving a trail

Merged 2026-12-12.

- [ ] On the virtual keyboard, correct an adjacent key quickly against a bright background. Check that the shapes alone tell the story without looking at a panel.
- [ ] Try the same on a real keyboard and check that the existing burst stays legible. Stop and restart mid-effect.

### [#69](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/69) Add Black keys drill for sharps and flats

Merged 2026-12-12.

- [ ] Open the spatial dock's drill chip, select **Black keys**, and verify all five drill chips fit cleanly and remain easy to tap.
- [ ] Start a round at your real piano and check that the card above the keys names a sharp or flat cleanly (C♯–B♭) with the right or left hand.
- [ ] Tap the prompt card for a hint and confirm the amber pointers sit over the matching black keys.
- [ ] Play a wrong white key, a wrong black key, and then the right black key: confirm each key light and strike symbol lands on the key you pressed.
- [ ] Finish a round, open **More → Progress → Black keys**, and confirm the ten sharp/flat rings update without affecting the other four drills.

### [#70](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/70) Celebrate every ten right notes with two gold stars at the virtual key

Merged 2026-12-12.

- [ ] Mute sound and play Ode to Joy with the straight lanes on the virtual piano. Watch for stars at 10 and 20. Check that the next note stays clear at full speed.
- [ ] Break the streak and try again in Step by step with animations disabled. Check the still stars against a bright and a dark surface.
- [ ] Check Listen, the hub and a measured piano for any extra stars.

### [#72](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/72) Add two-hand song arrangements with hand-coloured lanes

Merged 2026-12-12.

- [ ] Open **Songs**, turn the wheel or search **"two hands"**, and check that the two-hand cards show the amber/cyan dual contour and 2H badge.
- [ ] Play **Ode to Joy (Two Hands)** in Step by step and Practice: confirm left-hand lanes glow warm amber, right-hand lanes glow cool cyan, both hands light together on chords, and you can tell which hand each note is for at a glance.
- [ ] Play **Greensleeves (Two Hands)** and verify black keys are distinct by hand (warm rose for left-hand B♭, violet for right-hand C♯/B♭).
- [ ] Switch back to a single-line song (e.g. **Ode to Joy**) and confirm it plays and looks exactly as before.

### [#75](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/75) Report room-memory recall and correction distance in diagnostics

Merged 2026-12-12.

- [ ] Align the note guide at your piano with **Remember my keyboard** on, then close the app.
- [ ] Reopen the app at the same piano (ideally on another day), let the remembered guide appear, play or re-align if it is slightly off, and share or save a diagnostic report.
- [ ] Confirm the `Room memory (...):` line near the top shows each recent session's recall outcome and millimetre correction, and the `keys` log lines show how far the remembered keys were out when corrected.

### [#77](https://github.com/thrawn997/piano-finger-reflex-trainer/pull/77) Meet 56dp target sizing and separate controls on the spatial mini dock

Merged 2026-12-12.

- [ ] Open the spatial studio at your real piano (both aligned and before alignment) and tap every control on the mini dock ten times — Drill pill, Dock (after moving the dock by hand), Start/Stop, Songs, Align/Remove guide, More/Fold, Length, Hands, Exit, and all five drill chips — and count any misses.
- [ ] Confirm More (cyan) and Fold (gold), the Length and Hands cyclers, and Exit are visually distinct and do not trigger a neighbour or double-toggle on a single tap.
- [ ] Confirm the lower pill bar still clears the floating Play card above your keys.
