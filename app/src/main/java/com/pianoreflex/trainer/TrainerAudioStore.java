package com.pianoreflex.trainer;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

public class TrainerAudioStore {
  public static class Rep {
    public final long ts;
    public final boolean rightHand, correct;
    /** True for a Hands together rep, where both hands play the key with the same finger. */
    public final boolean both;
    /** 1-5, or 0 for a Letters Only rep where no finger was prompted. */
    public final int finger;
    /** Prompt shown to key pressed; for a Hands together rep, to the second hand landing. */
    public final int ms;
    /** Hands together only: time between the two hands landing, or -1 when it wasn't measured. */
    public final int gapMs;
    public final String note;
    public Rep(long ts, boolean rh, int f, String n, int ms, boolean ok) { this(ts, rh, f, n, ms, ok, false, -1); }
    public Rep(long ts, boolean rh, int f, String n, int ms, boolean ok, boolean both, int gapMs) {
      this.ts = ts; rightHand = rh; finger = f; note = n; this.ms = ms; correct = ok;
      this.both = both && f > 0; this.gapMs = this.both ? gapMs : -1;
    }
    /** StatsStore.LETTERS, FINGER or BOTH. */
    public int mode() { return finger == 0 ? StatsStore.LETTERS : both ? StatsStore.BOTH : StatsStore.FINGER; }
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
