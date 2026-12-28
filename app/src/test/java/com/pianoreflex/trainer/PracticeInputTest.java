package com.pianoreflex.trainer;

import com.pianoreflex.trainer.PracticeRound.OutcomeKind;
import com.pianoreflex.trainer.PracticeRound.Settings;
import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class PracticeInputTest {
  private final RoundTally tally = new RoundTally();
  private final PracticeRound practice = new PracticeRound(tally, new Random(1));
  private final List<Rep> history = new ArrayList<>();
  private final Settings hold = new Settings(StatsStore.HOLD, 0, 20, 50, true, true);

  private OutcomeKind touch(String note, long at) {
    int index = PracticeRound.idxOf(note);
    return practice.onInput(hold, history, note, index, true, index, -1, at, at, at).kind;
  }

  @Test public void touchHoldNeedsAnAnchorAndOnlyItsOwnReleaseCounts() {
    practice.start();
    practice.nextPrompt(hold, history, 1000);
    assertEquals(OutcomeKind.HOLD_NEED_ANCHOR, touch(practice.curNote, 1200));
    assertTrue(history.isEmpty());
    assertEquals(OutcomeKind.HOLD_ENGAGED, touch(practice.holdNote, 1400));
    int anchor = 60 + StatsStore.noteSemitone(practice.holdNote);
    assertEquals(anchor, practice.holdMidi);
    assertFalse(practice.holdingMidiAnchor());
    assertNull(practice.onNoteOff(hold, history, anchor, 1500, 1500, 1500));
    assertNull(practice.onNoteOff(hold, history, anchor + 12, 1550, 1550, 1550, true));
    assertTrue(practice.holdDown);
    assertEquals(OutcomeKind.SCORED, touch(practice.curNote, 1700));
    assertEquals(1, tally.done);
    practice.nextPrompt(hold, history, 2300);
    assertEquals(OutcomeKind.SCORED, practice.onNoteOff(hold, history, anchor, 2400, 2400, 2400, true).kind);
    assertFalse(practice.holdDown);
    assertEquals(1, tally.misses);
    assertEquals(OutcomeKind.HOLD_NEED_ANCHOR, touch(practice.curNote, 2600));
    assertEquals(OutcomeKind.HOLD_ENGAGED, touch(practice.holdNote, 2900));
    assertEquals(OutcomeKind.SCORED, touch(practice.curNote, 3100));
    assertEquals(2, tally.done);
  }

  @Test public void bassKeepsScheduledRetryAfterCorrection() {
    Settings bass = new Settings(StatsStore.STAFF, 0, 20, 50, true, true, false, false, true, false);
    practice.start();
    practice.nextPrompt(bass, history, 1000);
    String wrong = practice.curNote.equals("C") ? "D" : "C";
    int pitch = 48 + StatsStore.noteSemitone(wrong);
    practice.onInput(bass, history, wrong, -1, false, 1000 + pitch, pitch, 1500, 1500, 1500);
    practice.onInput(bass, history, practice.curNote, -1, false, 1000 + practice.curMidi,
        practice.curMidi, 1900, 1900, 1900);
    assertEquals(1, practice.picker.waiting());
    practice.nextPrompt(bass, history, 2400);
    assertEquals(StatsStore.STAFF_BASS, practice.pickerMode);
    assertEquals(1, practice.picker.waiting());
  }
}
