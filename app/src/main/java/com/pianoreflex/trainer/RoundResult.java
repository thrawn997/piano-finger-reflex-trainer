package com.pianoreflex.trainer;

/** How the last round went, for the card at the piano, which has room for a few figures. */
final class RoundResult {
  /** Prompts answered, the share of keys that were right in per cent, and the average time in milliseconds. */
  final int done, accuracy, averageMs;
  /** How even its runs were in per cent, or -1 for a round of something else. */
  final int even;
  /** Milliseconds quicker than the round before it of the same kind, negative for slower, 0 with nothing to compare. */
  final int quicker;
  /** The step of the path it brought the player to the end of, counted from 1, or 0. */
  final int reached;
  /** More answered against the clock than ever before. */
  final boolean best;
  /** How many of the prompts were played before a voice that waits had to help, or -1 where it did not wait. */
  final int alone;
  /** What it came to in a few words, for a drill that is about something else than prompts and the time they took, or null. */
  final String figures;

  RoundResult(int done, int accuracy, int averageMs, int even, int quicker, int reached, boolean best, int alone) {
    this(done, accuracy, averageMs, even, quicker, reached, best, alone, null);
  }

  /** A drill that is told in words of its own. */
  RoundResult(int done, int accuracy, int reached, String figures) { this(done, accuracy, 0, -1, 0, reached, false, -1, figures); }

  private RoundResult(int done, int accuracy, int averageMs, int even, int quicker, int reached, boolean best, int alone, String figures) {
    this.done = done; this.accuracy = accuracy; this.averageMs = averageMs; this.even = even;
    this.quicker = quicker; this.reached = reached; this.best = best; this.alone = alone; this.figures = figures;
  }
}
