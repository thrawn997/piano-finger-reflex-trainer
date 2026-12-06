A preview of the spatial studio for Android XR glasses and headsets, built on the first studio preview. It installs as a separate app called **Piano Studio preview 2**, beside Piano Finger Reflex Trainer, so trying it puts your normal app and its stats at no risk. It starts with empty stats of its own.

**To install:** tap `PianoStudioPreview-2.apk` below. It does not replace or conflict with the main app or with the first studio preview.

**None of the 3D part has been run on real glasses.** It has been run end to end against Google's simulated XR device (entering the studio, pinching keys, placing the keyboard under the hands, fingertip taps), and the models have been rendered off-device, but only your glasses can say whether it looks and feels right. If anything is off, open Settings, Diagnostic log, Copy log, and send it: every step the studio takes is recorded there under `studio`.

What is new compared with the first preview

- **Visible on see-through glasses.** The first preview's piano is dark walnut and graphite, and lenses that add light to the room cannot show dark colours: black comes out transparent. On such glasses the piano is now drawn in lighter, softly glowing colours with blue "black" keys. A headset with an opaque display keeps the original dark set.
- **Play with your fingertips.** Choose **Keys to my hands**, hold your hands where you want the keyboard (in the air, or resting on a table for something solid to tap), and after a count of three it is placed under them, flat and turned to face you, with keys about 30 mm apart (a real piano's are 23.5 mm). Lift your fingers clear, then tap down. Black keys sit higher, as on a real piano. This starts hand tracking and asks for its permission if needed. **Keys back to the prompt** undoes it.
- **Pinching still works** wherever the keyboard is, and the key under the pointer now lifts slightly so you can see which one you are about to play.
- **Keys answer back.** A key dips when played and flashes green or red with the result. Notes from your real MIDI keyboard dip the matching virtual key.
- **It says what it is doing.** A line under the studio buttons shows what is happening and, if the studio cannot open, why. The first preview showed one brief generic message.
- **It gives up politely.** If the device does not grant a 3D space within five seconds the app says so instead of waiting silently. If one part fails (the stats panel, the grab handle, the lettering) the rest still opens.
- **Finger check unchanged.** The first preview changed how the hand tracker opens its session; that is back to the form that is known to work on the XREAL glasses.
- **Smaller download.** 25 MB instead of 42 MB, by leaving out the 3D engine builds for processors that phones and glasses do not use.

Things to try, in order

1. Practice, **Enter spatial studio**. Does a piano appear below the prompt? Is it clearly visible?
2. Point at a key and pinch. Does it play and flash?
3. **Keys to my hands**, hold both hands out palms down, wait for the count. Does the keyboard land under your fingers, the right way round and level?
4. Lift your fingers and tap a few keys. Do the right keys play? Do keys play that you did not mean to?
5. **Use my piano**, then play your Roland as usual.

Known limits: fingertip play depends on how closely the glasses' hand tracking lines up with what you see, which is unmeasured; fingers resting on or below the key tops count as holding keys down; the stats in this preview app are separate from the main app's.
