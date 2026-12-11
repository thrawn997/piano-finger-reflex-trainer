# Changes waiting for the next release

A pull request that changes what a player sees or does adds **one file here**, and leaves `versionCode`, `versionName` and `docs/release-notes.md` alone. Two branches then never edit the same lines.

- Name it after the issue: `17-black-key-drill.md`.
- Write one or two sentences for the player, in plain words, starting with the change itself. No heading, no version number.
- A change with nothing for the player to notice (a refactor, a test, a workflow) adds no file.

Example, `17-black-key-drill.md`:

```
**Black keys drill.** A fifth drill asks for sharps and flats by name, on the phone keyboard and at your own piano.
```

When the owner asks for a release, `python3 tools/cut_release.py X.Y.Z "Headline"` gathers these files into `docs/release-notes.md`, deletes them and raises the version. See [AGENTS.md](../../AGENTS.md).
