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
  public static final String HEADER = "time,epoch_ms,mode,hand,finger,note,reaction_ms,correct,hands_gap_ms";
  /** The three practice modes, in the order they are meant to be learned. */
  public static final int LETTERS = 0, FINGER = 1, BOTH = 2;
  private static final String[] MODE_WORD = {"letter", "finger", "both"};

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
        + (r.finger == 0 ? "" : r.both ? "B" : (r.rightHand ? "R" : "L")) + "," + r.finger + "," + r.note + "," + r.ms + ","
        + (r.correct ? 1 : 0) + "," + (r.gapMs >= 0 ? String.valueOf(r.gapMs) : "");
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
      boolean both = "both".equalsIgnoreCase(p[2].trim()) || "B".equalsIgnoreCase(p[3].trim());
      int gap = -1;
      // Files saved before Hands together existed have no ninth column.
      if (both && p.length > 8 && !p[8].trim().isEmpty()) gap = Math.max(-1, Math.min(60000, Integer.parseInt(p[8].trim())));
      return new Rep(ts, !"L".equalsIgnoreCase(p[3].trim()), finger, note, ms, "1".equals(p[7].trim()), both, gap);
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

  private static String key(Rep r) { return r.ts + "|" + r.finger + "|" + r.note + "|" + r.ms + "|" + r.correct + (r.both ? "|B" : ""); }

  /** Adds reps not already present (so re-importing a backup is harmless); returns how many were new. */
  public static int merge(List<Rep> into, List<Rep> incoming) {
    Set<String> seen = new HashSet<>();
    for (Rep r : into) seen.add(key(r));
    int added = 0;
    for (Rep r : incoming) if (seen.add(key(r))) { into.add(r); added++; }
    if (added > 0) Collections.sort(into, (a, b) -> Long.compare(a.ts, b.ts));
    return added;
  }

  /** Reps of one mode (LETTERS, FINGER or BOTH). */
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
    String[] title = {"Letters Only mode", "Finger + Key mode", "Hands Together mode"};
    for (int m = LETTERS; m <= BOTH; m++) {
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
