package com.pianoreflex.trainer;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

public class TrainerAudioStore {
  public static class Rep {
    public final long ts;
    public final boolean rightHand, correct;
    /** 1-5, or 0 for a Letters Only rep where no finger was prompted. */
    public final int finger;
    public final int ms;
    public final String note;
    public Rep(long ts, boolean rh, int f, String n, int ms, boolean ok) {
      this.ts = ts; rightHand = rh; finger = f; note = n; this.ms = ms; correct = ok;
    }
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
