package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Long-term practice history: one CSV row per key press, kept in app storage and portable as a file. */
public class StatsStore {
  public static final String HEADER = "time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms,run_ms,evenness_pct,played,attempt,"
      + "target_midi,played_midi,velocity,clef,bpm,beat_offset_ms,expected_beats,held_beats,legato_gap_ms,metre,after_voice_ms,slow_gap,rhythm_penalties";
  /** The practice modes, in the order they appear in the mode switcher. */
  public static final int LETTERS = 0, FINGER = 1, BOTH = 2, RUNS = 3, BLACK = 4, HOLD = 5, STAFF = 6;
  public static final int MODES = 7;
  /** Sub-rounds saved in history under their own mode word while sharing a drill in the mode switcher. */
  public static final int STAFF_PAIR = 7;
  /** The Rhythm drill: one row per note played, any key, judged against the click. It has no place in the mode switcher. */
  public static final int RHYTHM = 8;
  /** Staff notes on the bass staff, for the left hand: a round of Staff notes saved under its own word. */
  public static final int STAFF_BASS = 9;
  /** A written tune for the right hand: one row per note played. It has no place in the mode switcher. */
  public static final int MELODY = 10;
  /** The scale drill: one row per key of a run that was played through. It has no place in the mode switcher. */
  public static final int SCALE = 11;
  /** Rounds of the scale drill saved under their own words: the hands together moving outward or in parallel, and one hand asked to get louder and softer. */
  public static final int SCALE_OUT = 12, SCALE_PAR = 13, SCALE_SHAPED = 14;
  public static final int ALL_MODES = 15;
  private static final String[] MODE_WORD = {"letter", "finger", "both", "run", "black", "hold", "staff", "staff_pair", "rhythm", "staff_bass", "melody", "scale", "scale_out", "scale_par", "scale_shaped"};
  public static final String[] WHITE_NOTES = {"C", "D", "E", "F", "G", "A", "B"};
  /** Sharp and flat prompt spellings for the five black keys, stored in ASCII in history CSVs. */
  public static final String[] BLACK_NOTES = {"C#", "Db", "D#", "Eb", "F#", "Gb", "G#", "Ab", "A#", "Bb"};
  /** Display names with musical sharp and flat signs, matching {@link #BLACK_NOTES}. */
  public static final String[] BLACK_DISPLAY = {"C\u266F", "D\u266D", "D\u266F", "E\u266D", "F\u266F", "G\u266D", "G\u266F", "A\u266D", "A\u266F", "B\u266D"};
  private static final String[] BLACK_SPOKEN = {"C sharp", "D flat", "D sharp", "E flat", "F sharp", "G flat", "G sharp", "A flat", "A sharp", "B flat"};
  private static final int[] WHITE_SEMI = {0, 2, 4, 5, 7, 9, 11};
  private static final int[] BLACK_SEMI = {1, 1, 3, 3, 6, 6, 8, 8, 10, 10};

  /** The word a mode is saved under. */
  static String modeWord(int mode) { return MODE_WORD[mode]; }

  /** Index in {@link #WHITE_NOTES} (0..6), or -1 if not a white key letter. */
  public static int whiteNoteIndex(String note) {
    if (note == null || note.length() != 1) return -1;
    for (int i = 0; i < WHITE_NOTES.length; i++) if (WHITE_NOTES[i].equals(note)) return i;
    return -1;
  }

  /** Index in {@link #BLACK_NOTES} (0..9), or -1 if not a sharp or flat black key spelling. */
  public static int blackNoteIndex(String note) {
    if (note == null || note.length() != 2) return -1;
    for (int i = 0; i < BLACK_NOTES.length; i++) if (BLACK_NOTES[i].equals(note)) return i;
    return -1;
  }

  public static boolean isBlackNote(String note) { return blackNoteIndex(note) >= 0; }

  /** Semitone within an octave (0 for C through 11 for B), or -1 if not a valid note name. */
  public static int noteSemitone(String note) {
    int w = whiteNoteIndex(note);
    if (w >= 0) return WHITE_SEMI[w];
    int b = blackNoteIndex(note);
    return b >= 0 ? BLACK_SEMI[b] : -1;
  }

  /** Formats a stored note name for display on screen and in XR (e.g. {@code F#} -> {@code F♯}, {@code Bb} -> {@code B♭}). */
  public static String noteDisplay(String note) {
    int b = blackNoteIndex(note);
    return b >= 0 ? BLACK_DISPLAY[b] : note;
  }

  /** Formats a stored note name for speech and accessibility (e.g. {@code Db} -> {@code D flat}). */
  public static String noteSpoken(String note) {
    int b = blackNoteIndex(note);
    return b >= 0 ? BLACK_SPOKEN[b] : note;
  }

  /** Canonical sharp or flat spelling for a black key's semitone (1, 3, 6, 8 or 10 mod 12), or null for a white key. */
  public static String blackNameForSemitone(int semitone, boolean preferFlat) {
    int in = Math.floorMod(semitone, 12);
    for (int i = 0; i < BLACK_SEMI.length; i += 2) {
      if (BLACK_SEMI[i] == in) return BLACK_NOTES[preferFlat ? i + 1 : i];
    }
    return null;
  }

  /** Enharmonic display pair for free-play feedback on a black key (e.g. {@code C♯ / D♭}). */
  public static String blackPairDisplay(int semitone) {
    int in = Math.floorMod(semitone, 12);
    for (int i = 0; i < BLACK_SEMI.length; i += 2) {
      if (BLACK_SEMI[i] == in) return BLACK_DISPLAY[i] + " / " + BLACK_DISPLAY[i + 1];
    }
    return "";
  }

  /** Normalizes a CSV note cell to canonical ASCII ({@code C}..{@code B} or {@code C#}/{@code Db}..{@code Bb}), or null if invalid. */
  static String normalizeNote(String raw) {
    if (raw == null) return null;
    String s = raw.trim();
    if (s.length() == 1) {
      char c = Character.toUpperCase(s.charAt(0));
      return c >= 'A' && c <= 'G' ? String.valueOf(c) : null;
    }
    if (s.length() == 2) {
      char letter = Character.toUpperCase(s.charAt(0));
      char acc = s.charAt(1);
      String candidate;
      if (acc == '#' || acc == '\u266F') candidate = letter + "#";
      else if (acc == 'b' || acc == 'B' || acc == '\u266D') candidate = letter + "b";
      else return null;
      return blackNoteIndex(candidate) >= 0 ? candidate : null;
    }
    return null;
  }

  public static class Day {
    public final String date;
    public int reps, correct;
    public long sumMs;
    Day(String d) { date = d; }
    public int avgMs() { return correct == 0 ? 0 : (int) (sumMs / correct); }
    public int accuracy() { return reps == 0 ? 0 : correct * 100 / reps; }
  }

  private static SimpleDateFormat stamp() { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US); }

  /** Normalizes a CSV clef cell to "treble", "bass" or "grand", or empty string if absent/invalid. */
  static String normalizeClef(String raw) {
    if (raw == null) return "";
    String s = raw.trim().toLowerCase(Locale.US);
    return "treble".equals(s) || "bass".equals(s) || "grand".equals(s) ? s : "";
  }

  static String toLine(Rep r, SimpleDateFormat fmt) {
    return fmt.format(new Date(r.ts)) + "," + r.ts + "," + MODE_WORD[r.mode()] + ","
        + (!r.handKnown ? "" : r.both ? "B" : (r.rightHand ? "R" : "L")) + "," + r.finger + "," + r.note + "," + r.ms + ","
        + (r.correct ? 1 : 0) + "," + optional(r.gapMs) + "," + optional(r.runMs) + "," + optional(r.evenness)
        + "," + r.played + "," + positive(r.attempt)
        + "," + optional(r.targetMidi) + "," + optional(r.playedMidi) + "," + positive(r.velocity) + "," + r.clef
        + "," + positive(r.bpm) + "," + signed(r.beatOffsetMs) + "," + formatBeats(r.expectedBeats)
        + "," + formatBeats(r.heldBeats) + "," + signed(r.legatoGapMs) + "," + positive(r.metre)
        + "," + optional(r.afterVoiceMs)
        + "," + optional(r.slowGap) + "," + positive(r.rhythmPenalties);
  }

  private static String optional(int v) { return v >= 0 ? String.valueOf(v) : ""; }
  private static String positive(int v) { return v > 0 ? String.valueOf(v) : ""; }
  private static String signed(int v) { return v != Rep.NO_TIMING ? String.valueOf(v) : ""; }

  static String formatBeats(float v) {
    if (Float.isNaN(v) || Float.isInfinite(v)) return "";
    if (v == 0f) return "0";
    String s = String.format(Locale.US, "%.2f", v);
    int end = s.length();
    while (end > 0 && s.charAt(end - 1) == '0') end--;
    if (end > 0 && s.charAt(end - 1) == '.') end--;
    return s.substring(0, end);
  }

  /** An optional trailing column: -1 if the row is too short (an older file), the cell is empty, or it isn't a number. */
  private static int column(String[] p, int i, int max) {
    if (p.length <= i || p[i].trim().isEmpty()) return -1;
    try { return Math.max(-1, Math.min(max, Integer.parseInt(p[i].trim()))); }
    catch (NumberFormatException e) { return -1; }
  }

  /** An optional trailing integer within [min, max]; returns {@code missing} if absent, empty, unparseable or out of range. */
  private static int ranged(String[] p, int i, int min, int max, int missing) {
    if (p.length <= i) return missing;
    String s = p[i].trim();
    if (s.isEmpty()) return missing;
    try {
      int v = Integer.parseInt(s);
      return v >= min && v <= max ? v : missing;
    } catch (NumberFormatException e) {
      return missing;
    }
  }

  /** An optional trailing beat count (positive, or non-negative when {@code allowZero}); NaN if absent or invalid. */
  private static float beats(String[] p, int i, boolean allowZero) {
    if (p.length <= i) return Float.NaN;
    String s = p[i].trim();
    if (s.isEmpty()) return Float.NaN;
    try {
      float v = Float.parseFloat(s);
      if (Float.isNaN(v) || Float.isInfinite(v) || v > 64f) return Float.NaN;
      if (allowZero ? v < 0f : v <= 0f) return Float.NaN;
      return v == 0f ? 0f : v;
    } catch (NumberFormatException e) {
      return Float.NaN;
    }
  }

  static Rep parseLine(String line) {
    String[] p = line.trim().split(",", -1);
    if (p.length < 8) return null;
    try {
      long ts = Long.parseLong(p[1].trim());
      int finger = Integer.parseInt(p[4].trim()), ms = Integer.parseInt(p[6].trim());
      String note = normalizeNote(p[5]);
      if (ts <= 0 || finger < 0 || finger > 5 || ms < 0 || ms > 3600000 || note == null) return null;
      String word = p[2].trim(), hand = p[3].trim();
      boolean blackNote = isBlackNote(note);
      int mode = "black".equalsIgnoreCase(word) ? BLACK
          : "hold".equalsIgnoreCase(word) ? HOLD
          : "staff_pair".equalsIgnoreCase(word) ? STAFF_PAIR
          : "staff_bass".equalsIgnoreCase(word) ? STAFF_BASS
          : "melody".equalsIgnoreCase(word) ? MELODY
          : "scale".equalsIgnoreCase(word) ? SCALE
          : "scale_out".equalsIgnoreCase(word) ? SCALE_OUT
          : "scale_par".equalsIgnoreCase(word) ? SCALE_PAR
          : "scale_shaped".equalsIgnoreCase(word) ? SCALE_SHAPED
          : "staff".equalsIgnoreCase(word) ? STAFF
          : "rhythm".equalsIgnoreCase(word) ? RHYTHM
          : "run".equalsIgnoreCase(word) ? RUNS
          : "both".equalsIgnoreCase(word) || "B".equalsIgnoreCase(hand) ? BOTH
          : FINGER;
      // Rhythm takes any key, so a black one is a fair row there.
      if (mode != RHYTHM && (mode == BLACK) != blackNote) return null;
      if (mode == BLACK) finger = 0;
      Rep rep = new Rep(ts, mode, !"L".equalsIgnoreCase(hand), finger, note, ms, "1".equals(p[7].trim()),
          column(p, 8, 60000), column(p, 9, 600000), column(p, 10, 100), !hand.isEmpty(),
          p.length > 11 ? normalizeNote(p[11]) : null, column(p, 12, 9999),
          ranged(p, 13, 0, 127, -1), ranged(p, 14, 0, 127, -1), ranged(p, 15, 1, 127, 0),
          p.length > 16 ? normalizeClef(p[16]) : "",
          ranged(p, 17, 1, 400, 0), ranged(p, 18, -60000, 60000, Rep.NO_TIMING),
          beats(p, 19, false), beats(p, 20, true),
          ranged(p, 21, -60000, 60000, Rep.NO_TIMING));
      rep.metre = ranged(p, 22, 2, 12, 0);
      rep.afterVoiceMs = ranged(p, 23, 0, 600000, -1);
      rep.slowGap = ranged(p, 24, 0, 7, -1);
      if (mode == RHYTHM) rep.rhythmPenalties = ranged(p, 25, 0, 9999, 0);
      return rep;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  public static List<Rep> read(InputStream in) throws IOException {
    List<Rep> list = new ArrayList<>();
    BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    String line;
    while ((line = br.readLine()) != null) {
      Rep r = parseLine(line);
      if (r != null) list.add(r);
    }
    return list;
  }

  public static void write(OutputStream out, List<Rep> reps) throws IOException {
    BufferedWriter w = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
    SimpleDateFormat fmt = stamp();
    w.write(HEADER); w.write('\n');
    for (Rep r : reps) { w.write(toLine(r, fmt)); w.write('\n'); }
    w.flush();
  }

  /** True if the file was written with an older column layout and should be rewritten before rows are appended. */
  public static boolean needsUpgrade(File f) {
    if (!f.exists() || f.length() == 0) return false;
    try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
      return !HEADER.equals(br.readLine());
    } catch (IOException e) {
      return false;
    }
  }

  public static List<Rep> load(File f) {
    if (!f.exists()) return new ArrayList<>();
    try (InputStream in = new FileInputStream(f)) { return read(in); }
    catch (IOException e) { return new ArrayList<>(); }
  }

  /** Rewrites the whole file via a temp file so a crash mid-write can't lose the history. */
  public static boolean saveAll(File f, List<Rep> reps) {
    File tmp = new File(f.getPath() + ".tmp");
    try (OutputStream out = new FileOutputStream(tmp)) { write(out, reps); }
    catch (IOException e) { tmp.delete(); return false; }
    try {
      Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      return true;
    } catch (IOException atomicFailed) {
      try {
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return true;
      } catch (IOException moveFailed) {
        if (tmp.renameTo(f)) return true;
        tmp.delete();
        return false;
      }
    }
  }

  public static boolean append(File f, Rep r) {
    boolean fresh = !f.exists() || f.length() == 0;
    try (OutputStream out = new FileOutputStream(f, true)) {
      String s = (fresh ? HEADER + "\n" : "") + toLine(r, stamp()) + "\n";
      out.write(s.getBytes(StandardCharsets.UTF_8));
      return true;
    } catch (IOException e) {
      return false;
    }
  }

  private static String key(Rep r) { return r.ts + "|" + r.finger + "|" + r.note + "|" + r.ms + "|" + r.correct + "|" + r.mode; }

  /** Adds reps not already present (so re-importing a backup is harmless); returns how many were new. */
  public static int merge(List<Rep> into, List<Rep> incoming) {
    Set<String> seen = new HashSet<>();
    for (Rep r : into) seen.add(key(r));
    int added = 0;
    for (Rep r : incoming) if (seen.add(key(r))) { into.add(r); added++; }
    if (added > 0) Collections.sort(into, (a, b) -> Long.compare(a.ts, b.ts));
    return added;
  }

  /** Reps of one mode (LETTERS, FINGER, BOTH, RUNS, BLACK or HOLD). */
  public static List<Rep> forMode(List<Rep> all, int mode) {
    List<Rep> out = new ArrayList<>();
    for (Rep r : all) if (r.mode() == mode) out.add(r);
    return out;
  }

  /** Finger + key reps played by one hand. */
  public static List<Rep> forHand(List<Rep> all, boolean rightHand) {
    List<Rep> out = new ArrayList<>();
    for (Rep r : all) if (r.mode() == FINGER && r.rightHand == rightHand) out.add(r);
    return out;
  }

  /** Letters only reps played by one hand. Older rows that never said which hand count for both. */
  public static List<Rep> lettersForHand(List<Rep> all, boolean rightHand) {
    List<Rep> out = new ArrayList<>();
    for (Rep r : all) if (r.mode() == LETTERS && (!r.handKnown || r.rightHand == rightHand)) out.add(r);
    return out;
  }

  /** Black keys reps played by one hand. Rows that never said which hand count for both. */
  public static List<Rep> blackForHand(List<Rep> all, boolean rightHand) {
    List<Rep> out = new ArrayList<>();
    for (Rep r : all) if (r.mode() == BLACK && (!r.handKnown || r.rightHand == rightHand)) out.add(r);
    return out;
  }

  /** Per-day totals in chronological order (expects reps sorted by time). */
  public static List<Day> days(List<Rep> reps) {
    List<Day> out = new ArrayList<>();
    Day cur = null;
    for (Rep r : reps) {
      String d = Progress.dayKey(r.ts);
      if (cur == null || !cur.date.equals(d)) { cur = new Day(d); out.add(cur); }
      cur.reps++;
      if (r.correct) { cur.correct++; cur.sumMs += r.ms; }
    }
    return out;
  }

  /** Plain-text report for pasting into a chat or notes app: daily summaries plus the latest raw rows. */
  public static String shareText(List<Rep> all, int maxRows) {
    StringBuilder sb = new StringBuilder("Piano Finger Reflex Trainer stats\n");
    sb.append("Reaction time = prompt shown to correct key pressed. Lower is better.\n");
    sb.append("In Hands Together mode both hands play the key with the same finger: the time runs until the second hand lands, ");
    sb.append("and hands_gap_ms is how far apart the two hands landed.\n");
    sb.append("In Runs mode one hand plays five neighbouring white keys out and back from the prompted key (fingers 1 2 3 4 5 4 3 2 1): ");
    sb.append("reaction time is to the first note, run_ms is first note to last, and evenness_pct is how evenly spaced the nine notes were (100 = perfectly even).\n");
    String[] title = {"Letters Only mode", "Finger + Key mode", "Hands Together mode", "Runs mode", "Black Keys mode", "Hold & play mode", "Staff notes mode", "Staff pairs mode", "Rhythm mode", "Bass staff notes mode", "Tune mode", "Scale mode", "Scale outward mode", "Scale parallel mode", "Scale louder and softer mode"};
    for (int m = LETTERS; m < ALL_MODES; m++) {
      List<Rep> reps = forMode(all, m);
      if (reps.isEmpty()) continue;
      sb.append('\n').append(title[m]).append(" - by day\n");
      sb.append("date,presses,accuracy_pct,avg_reaction_ms\n");
      for (Day d : days(reps)) {
        sb.append(d.date).append(',').append(d.reps).append(',').append(d.accuracy()).append(',').append(d.avgMs()).append('\n');
      }
    }
    int from = Math.max(0, all.size() - maxRows);
    sb.append('\n').append(from > 0 ? "Latest " + maxRows + " of " + all.size() + " presses" : "All " + all.size() + " presses").append('\n');
    sb.append(HEADER).append('\n');
    SimpleDateFormat fmt = stamp();
    for (int i = from; i < all.size(); i++) sb.append(toLine(all.get(i), fmt)).append('\n');
    return sb.toString();
  }
}
