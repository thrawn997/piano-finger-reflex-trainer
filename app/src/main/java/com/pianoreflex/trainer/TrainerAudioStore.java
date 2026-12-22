package com.pianoreflex.trainer;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

public class TrainerAudioStore {
  public static class Rep {
    /** Sentinel for signed millisecond timing columns ({@link #beatOffsetMs}, {@link #legatoGapMs}) when not measured. */
    public static final int NO_TIMING = Integer.MIN_VALUE;

    public final long ts;
    /** StatsStore.LETTERS, FINGER, BOTH, RUNS, BLACK, HOLD or STAFF. */
    public final int mode;
    public final boolean rightHand, correct;
    /** False for a Letters only rep saved before that mode named a hand. */
    public final boolean handKnown;
    /** True for a Both hands rep, where both hands play the key with the same finger. */
    public final boolean both;
    /** 1-5, or 0 for a Letters Only or Black Keys rep where no finger was prompted. A run starts on finger 1. */
    public final int finger;
    /** Prompt shown to key pressed: to the second hand landing in Both hands, to the first note of a run in Runs. */
    public final int ms;
    /** Both hands only: time between the two hands landing, or -1 when it wasn't measured. */
    public final int gapMs;
    /** Runs only: first note to last note, and how evenly spaced the notes were (0-100); -1 when not measured. */
    public final int runMs, evenness;
    public final String note;
    /** The key that was pressed, named as {@link #note} is, or empty where that was not saved. It is the note itself for a right key, also one played with the wrong hand or finger. */
    public final String played;
    /** Which try at the prompt this was, 1 for the first, or 0 where that was not saved. A prompt's wrong row is try 1; its right row counts every wrong key before it. */
    public final int attempt;
    /** Exact MIDI key asked for (0..127), or -1 for drills that ask only for a letter in any octave. */
    public final int targetMidi;
    /** Exact MIDI key pressed (0..127), or -1 when not known. */
    public final int playedMidi;
    /** How hard the key was struck (1..127), or 0 when not from a MIDI keyboard. */
    public final int velocity;
    /** Staff clef ("treble", "bass" or "grand"), or empty for drills without a staff. */
    public final String clef;
    /** Metronome tempo in beats per minute (1..400), or 0 when unused. */
    public final int bpm;
    /** Signed offset from the beat in ms (early is negative), or {@link #NO_TIMING} when unused. */
    public final int beatOffsetMs;
    /** Written duration in beats (positive), or {@link Float#NaN} when unused. */
    public final float expectedBeats;
    /** Held duration in beats (non-negative), or {@link Float#NaN} when unused. */
    public final float heldBeats;
    /** From the previous key's release to this key's press in ms (negative is an overlap), or {@link #NO_TIMING} when unused. */
    public final int legatoGapMs;
    /** Beats in a bar for a row of the Rhythm drill, or 0 where it was not recorded. Set once, right after the row is made. */
    public int metre;
    /**
     * From the voice finishing the prompt to the key going down, in ms: 0 where the key came before the
     * voice had finished, and -1 where the voice was not heard reading the prompt. Set once, right after
     * the row is made, and only for a right answer.
     */
    public int afterVoiceMs = -1;
    /**
     * For a finished run, where its longest gap was: 0 is between the first and second notes, 4 is after the
     * turn on the little finger. -1 where there was no run or it was not kept. Set once, right after the row is made.
     */
    public int slowGap = -1;

    /** The time the path judges speed by: from the end of the voice where that was measured, else from the prompt. */
    public int pathMs() { return afterVoiceMs >= 0 ? afterVoiceMs : ms; }

    public Rep(long ts, boolean rh, int f, String n, int ms, boolean ok) {
      this(ts, StatsStore.FINGER, rh, f, n, ms, ok, -1, -1, -1, f != 0);
    }
    public Rep(long ts, boolean rh, int f, String n, int ms, boolean ok, boolean both, int gapMs) {
      this(ts, both ? StatsStore.BOTH : StatsStore.FINGER, rh, f, n, ms, ok, gapMs, -1, -1, f != 0);
    }
    public Rep(long ts, int mode, boolean rh, int f, String n, int ms, boolean ok, int gapMs, int runMs, int evenness, boolean handKnown) {
      this(ts, mode, rh, f, n, ms, ok, gapMs, runMs, evenness, handKnown, "", 0);
    }
    public Rep(long ts, int mode, boolean rh, int f, String n, int ms, boolean ok, int gapMs, int runMs, int evenness, boolean handKnown, String played, int attempt) {
      this(ts, mode, rh, f, n, ms, ok, gapMs, runMs, evenness, handKnown, played, attempt,
          -1, -1, 0, "", 0, NO_TIMING, Float.NaN, Float.NaN, NO_TIMING);
    }
    public Rep(long ts, int mode, boolean rh, int f, String n, int ms, boolean ok,
        int gapMs, int runMs, int evenness, boolean handKnown, String played, int attempt,
        int targetMidi, int playedMidi, int velocity, String clef,
        int bpm, int beatOffsetMs, float expectedBeats, float heldBeats, int legatoGapMs) {
      this.played = played == null ? "" : played;
      this.attempt = Math.max(0, attempt);
      // No finger means Letters only, except in Black keys mode which also names no finger.
      // Staff notes may or may not print a finger, and is its own drill either way.
      this.mode = mode == StatsStore.BLACK ? StatsStore.BLACK
          : mode == StatsStore.STAFF ? StatsStore.STAFF
          : mode == StatsStore.STAFF_PAIR ? StatsStore.STAFF_PAIR
          : mode == StatsStore.RHYTHM ? StatsStore.RHYTHM
          : mode == StatsStore.STAFF_BASS ? StatsStore.STAFF_BASS
          : mode == StatsStore.MELODY ? StatsStore.MELODY
          : mode >= StatsStore.SCALE && mode <= StatsStore.SCALE_SHAPED ? mode
          : f == 0 ? StatsStore.LETTERS
          : mode == StatsStore.LETTERS ? StatsStore.FINGER
          : mode;
      this.ts = ts; rightHand = rh; finger = this.mode == StatsStore.BLACK ? 0 : f; note = n; this.ms = ms; correct = ok;
      both = this.mode == StatsStore.BOTH;
      this.handKnown = handKnown || this.finger != 0;
      this.gapMs = (both || this.mode == StatsStore.STAFF_PAIR || this.mode == StatsStore.SCALE_OUT || this.mode == StatsStore.SCALE_PAR) ? gapMs : -1;
      boolean run = this.mode == StatsStore.RUNS;
      this.runMs = run ? runMs : -1;
      this.evenness = run ? evenness : -1;
      this.targetMidi = targetMidi >= 0 && targetMidi <= 127 ? targetMidi : -1;
      this.playedMidi = playedMidi >= 0 && playedMidi <= 127 ? playedMidi : -1;
      this.velocity = velocity >= 1 && velocity <= 127 ? velocity : 0;
      this.clef = StatsStore.normalizeClef(clef);
      this.bpm = bpm >= 1 && bpm <= 400 ? bpm : 0;
      this.beatOffsetMs = beatOffsetMs >= -60000 && beatOffsetMs <= 60000 ? beatOffsetMs : NO_TIMING;
      this.expectedBeats = !Float.isNaN(expectedBeats) && !Float.isInfinite(expectedBeats) && expectedBeats > 0f && expectedBeats <= 64f
          ? expectedBeats : Float.NaN;
      this.heldBeats = !Float.isNaN(heldBeats) && !Float.isInfinite(heldBeats) && heldBeats >= 0f && heldBeats <= 64f
          ? (heldBeats == 0f ? 0f : heldBeats) : Float.NaN;
      this.legatoGapMs = legatoGapMs >= -60000 && legatoGapMs <= 60000 ? legatoGapMs : NO_TIMING;
    }
    public int mode() { return mode; }
  }

  /** Reads the pre-1.1 history (last 150 reps, no timestamps) so it can be moved into the history file. */
  public static List<Rep> loadLegacy(SharedPreferences prefs) {
    List<Rep> list = new ArrayList<>();
    String raw = prefs.getString("reps", "");
    if (raw == null || raw.isEmpty()) return list;
    String[] items = raw.split(";");
    long base = System.currentTimeMillis() - items.length * 1000L;
    for (int i = 0; i < items.length; i++) {
      String[] p = items[i].split(",");
      if (p.length == 5) {
        try { list.add(new Rep(base + i * 1000L, "R".equals(p[0]), Integer.parseInt(p[1]), p[2], Integer.parseInt(p[3]), "1".equals(p[4]))); }
        catch (Exception ignored) {}
      }
    }
    return list;
  }

  public static int avgNote(List<Rep> history, String n) {
    long s = 0; int c = 0;
    for (Rep r : history) if (r.correct && r.note.equals(n)) { s += r.ms; c++; }
    return c == 0 ? 0 : (int) (s / c);
  }

  public static int avgFinger(List<Rep> history, int f) {
    long s = 0; int c = 0;
    for (Rep r : history) if (r.correct && r.finger == f) { s += r.ms; c++; }
    return c == 0 ? 0 : (int) (s / c);
  }
}
