<!-- v2.17.0 -->
**A trial console made of Material 3 components, placed by Compose for XR.** Switch on **Settings → Try the Material console** and the console in the spatial studio is rebuilt from Google's own components: the four drills are filter chips, Start is a filled button, and Songs, the note guide, the other piano, Menu and Exit sit in an orbiter under the panel, with the note to play in an orbiter above it. Buttons show pointer, pressed and disabled states the way Material components do. It has the same buttons doing the same things, in the same places in the room, as the usual console.

![The trial console between rounds and during a round](https://github.com/thrawn997/piano-finger-reflex-trainer/blob/v2.17.0/docs/material-console.png?raw=true)

*Drawn by the app's own code; not a photograph through the glasses.*

It is off unless you switch it on, and the usual console is untouched. Things to know before you try it:

- It has not been run on glasses. If it cannot be made, the usual console is used and the diagnostic log says why under `studio`.
- If the app closes while it is coming up, the switch goes off by itself at the next start and the status line says so.
- It cannot be taken hold of and moved, which the usual console can.
- Compose for XR hides the app's own window when it first puts something in the room. The trainer puts the window back whenever it is wanted (the virtual piano, Menu), but this is the part most likely to behave differently on a real device.

The trial needed no change of build tools: Compose for XR 1.0.0-rc01 builds with what the trainer already uses. Only the separate Material 3 for XR library, still an alpha, needs the newer SDK, and it is not used.

Install the APK below over your existing trainer. Your statistics, stars and settings carry over. [Playing guide and views drawn by the app](https://github.com/thrawn997/piano-finger-reflex-trainer/blob/v2.17.0/docs/songs.md)
