Download **PianoStudioPreview-6.apk** under **Assets**. It installs over Studio Preview 5. If you already chose a diagnostic file, its next automatic update includes the recordings.

### One file for troubleshooting

The diagnostic text file opens with the latest 1,500 app, XR and MIDI events. Two labeled CSV sections follow.

- **history.csv** contains all saved scored presses, including the requested note and finger, timing and result.
- **hands.csv** contains the retained XR hand-joint samples around MIDI presses, with timestamps and the prompt for each press. Enable **Finger check** to collect new samples. If the device has no recording, the section contains only its column names.

Choose **Settings → Troubleshooting → Diagnostic log → Keep a copy in Drive or Files** once. The app updates that file after each round, when you switch off the virtual keyboard and when you leave the app. It waits for the final press’s hand samples before writing. The file is a snapshot of the data the app currently retains. The hand recorder starts a fresh recording when its local file passes 6 MB.

**Share full log** sends the same combined report on demand. **Copy events** copies recent diagnostic text for a quick message.
