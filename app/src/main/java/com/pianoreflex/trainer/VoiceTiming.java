package com.pianoreflex.trainer;

import java.util.Locale;

/**
 * How much of a reaction time was the prompt being read out. The clock of a prompt starts when the
 * prompt is chosen, and the voice then says the hand, the finger and the note, the note last: a
 * player who listens cannot know the key until well into that. This measures when the voice began
 * and finished, and so how long after it the key went down.
 *
 * It is measured only while the voice is on. The levels, the bests and the saved reaction time go by
 * the whole time, as they always have. The path's speed marks go by the time after the voice, which is
 * saved beside the whole time: a player who listens is not held back by how long the prompt takes to say.
 *
 * All times are on one clock, the one the round is timed by. The speech engine reports from a thread
 * of its own, so every method is synchronized.
 */
final class VoiceTiming {
  private long promptAt = -1L, beganAt = -1L, finishedAt = -1L;
  private int after, sumSayMs, sumAfterMs, before;

  /** A new prompt has been chosen. What was heard of the one before no longer counts. */
  synchronized void prompted(long at) {
    promptAt = at;
    beganAt = finishedAt = -1L;
  }

  /** The voice began reading the prompt. Read out again after a wrong key, it is this reading that counts. */
  synchronized void began(long at) {
    beganAt = at;
    finishedAt = -1L;
  }

  synchronized void finished(long at) {
    if (beganAt >= 0L) finishedAt = at;
  }

  /** The voice was cut off or failed: what it said of this prompt cannot be measured. */
  synchronized void lost() {
    beganAt = finishedAt = -1L;
  }

  /**
   * A key answering the prompt went down at [pressedAt]. Returns the line for the log, or null where
   * the voice was not heard reading this prompt at all.
   */
  synchronized String pressed(long pressedAt, boolean right) {
    if (promptAt < 0L || beganAt < 0L) return null;
    String began = "voice: began " + (beganAt - promptAt) + " ms after the prompt";
    if (finishedAt < 0L || pressedAt < finishedAt) {
      if (right) before++;
      return began + (finishedAt < 0L ? ", key pressed before it had finished"
          : ", said in " + (finishedAt - beganAt) + " ms, key pressed " + (finishedAt - pressedAt) + " ms before it had finished");
    }
    int say = (int) (finishedAt - beganAt), late = (int) (pressedAt - finishedAt);
    if (right) {
      after++;
      sumSayMs += say;
      sumAfterMs += late;
    }
    return began + ", said in " + say + " ms, key pressed " + late + " ms after it finished";
  }

  /**
   * How long after the voice finished reading the prompt a key went down at [pressedAt]: 0 where it
   * came before the voice had finished, and -1 where the voice was not heard reading this prompt.
   */
  synchronized int after(long pressedAt) {
    if (promptAt < 0L || beganAt < 0L) return -1;
    return finishedAt < 0L || pressedAt < finishedAt ? 0 : (int) Math.min(pressedAt - finishedAt, 600000L);
  }

  /** The round as one line for the log, or null if the voice was not heard in it. Starts the count again. */
  synchronized String endedLine() {
    String line = after + before == 0 ? null : String.format(Locale.US, "voice in the round: %d right keys after it had finished%s%s", after,
        after == 0 ? "" : String.format(Locale.US, ", on average %d ms to say and %d ms from its end to the key", sumSayMs / after, sumAfterMs / after),
        before == 0 ? "" : ", " + before + " before it had finished");
    after = before = sumSayMs = sumAfterMs = 0;
    promptAt = beganAt = finishedAt = -1L;
    return line;
  }
}
