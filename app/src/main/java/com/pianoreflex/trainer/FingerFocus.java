package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.List;

/** A short Finger + key session based on first tries, grouped by the hand and finger requested. */
final class FingerFocus {
  static final int WARM_UP = 4, FOCUS_END = 12, LENGTH = 20;
  static final int WINDOW = 20, MIN_TRIES = 5;

  static final class Target {
    final boolean right;
    final int finger;
    private int tries, hits, totalMs;

    Target(boolean right, int finger) {
      this.right = right;
      this.finger = finger;
    }

    int tries() { return tries; }
    int percent() { return tries == 0 ? -1 : 100 * hits / tries; }
    int meanMs() { return hits == 0 ? 0 : totalMs / hits; }
    boolean ready() { return tries >= MIN_TRIES; }
    boolean allowed(int hands) { return hands == 0 || hands == (right ? 1 : 2); }

    // Prefer a reliable signal over a lone miss. Break ties on clean response time.
    boolean needsMoreThan(Target other) {
      if (other == null) return true;
      if (ready() != other.ready()) return ready();
      if (!ready()) return tries < other.tries;
      if (percent() != other.percent()) return percent() < other.percent();
      return meanMs() > other.meanMs();
    }
  }

  private final Target[] cells = new Target[10];
  final Target suggested;

  FingerFocus(List<Rep> history, int hands) {
    for (int i = 0; i < cells.length; i++) cells[i] = new Target(i < 5, i % 5 + 1);
    int full = 0;
    for (int i = history.size() - 1; i >= 0 && full < cells.length; i--) {
      Rep r = history.get(i);
      // Corrections follow a saved miss and would count the same prompt twice.
      if (r.mode != StatsStore.FINGER || r.finger < 1 || r.finger > 5 || r.attempt > 1) continue;
      Target t = cell(r.rightHand, r.finger);
      if (t.tries >= WINDOW) continue;
      if (++t.tries == WINDOW) full++;
      if (r.correct) {
        t.hits++;
        t.totalMs += Math.min(PromptPicker.LONGEST_MS, Math.max(0, r.pathMs()));
      }
    }
    Target choice = null;
    for (Target t : cells) if (t.allowed(hands) && t.needsMoreThan(choice)) choice = t;
    suggested = choice;
  }

  Target cell(boolean right, int finger) { return cells[(right ? 0 : 5) + finger - 1]; }
  static boolean focused(int done) { return done >= WARM_UP && done < FOCUS_END; }
}
