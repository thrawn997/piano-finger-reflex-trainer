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
  public static final String HEADER = "time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms,run_ms,evenness_pct";
  /** The practice modes, in the order they are meant to be learned. */
  public static final int LETTERS = 0, FINGER = 1, BOTH = 2, RUNS = 3;
  public static final int MODES = 4;
  private static final String[] MODE_WORD = {"letter", "finger", "both", "run"};

  /** The word a mode is saved under. */
  static String modeWord(int mode) { return MODE_WORD[mode]; }

  public static class Day {
    public final String date;
    public int reps, correct;
    public long sumMs;
    Day(String d) { date = d; }
    public int avgMs() { return correct == 0 ? 0 : (int) (sumMs / correct); }
    public int accuracy() { return reps == 0 ? 0 : correct * 100 / reps; }
  }

  private static SimpleDateFormat stamp() { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US); }
  private static SimpleDateFormat dayKey() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US); }

  static String toLine(Rep r, SimpleDateFormat fmt) {
    return fmt.format(new Date(r.ts)) + "," + r.ts + "," + MODE_WORD[r.mode()] + ","
        + (!r.handKnown ? "" : r.both ? "B" : (r.rightHand ? "R" : "L")) + "," + r.finger + "," + r.note + "," + r.ms + ","
        + (r.correct ? 1 : 0) + "," + optional(r.gapMs) + "," + optional(r.runMs) + "," + optional(r.evenness);
  }

  private static String optional(int v) { return v >= 0 ? String.valueOf(v) : ""; }

  /** An optional trailing column: -1 if the row is too short (an older file), the cell is empty, or it isn't a number. */
  private static int column(String[] p, int i, int max) {
    if (p.length <= i || p[i].trim().isEmpty()) return -1;
    try { return Math.max(-1, Math.min(max, Integer.parseInt(p[i].trim()))); }
    catch (NumberFormatException e) { return -1; }
  }

  static Rep parseLine(String line) {
    String[] p = line.trim().split(",", -1);
    if (p.length < 8) return null;
    try {
      long ts = Long.parseLong(p[1].trim());
      int finger = Integer.parseInt(p[4].trim()), ms = Integer.parseInt(p[6].trim());
      String note = p[5].trim().toUpperCase(Locale.US);
      if (ts <= 0 || finger < 0 || finger > 5 || ms < 0 || ms > 3600000) return null;
      if (note.length() != 1 || note.charAt(0) < 'A' || note.charAt(0) > 'G') return null;
      String word = p[2].trim(), hand = p[3].trim();
      int mode = "run".equalsIgnoreCase(word) ? RUNS : "both".equalsIgnoreCase(word) || "B".equalsIgnoreCase(hand) ? BOTH : FINGER;
      return new Rep(ts, mode, !"L".equalsIgnoreCase(hand), finger, note, ms, "1".equals(p[7].trim()),
          column(p, 8, 60000), column(p, 9, 600000), column(p, 10, 100), !hand.isEmpty());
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
    catch (IOException e) { return false; }
    return tmp.renameTo(f);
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

  /** Reps of one mode (LETTERS, FINGER, BOTH or RUNS). */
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

  /** Per-day totals in chronological order (expects reps sorted by time). */
  public static List<Day> days(List<Rep> reps) {
    List<Day> out = new ArrayList<>();
    SimpleDateFormat fmt = dayKey();
    Day cur = null;
    for (Rep r : reps) {
      String d = fmt.format(new Date(r.ts));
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
    String[] title = {"Letters Only mode", "Finger + Key mode", "Hands Together mode", "Runs mode"};
    for (int m = LETTERS; m < MODES; m++) {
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
