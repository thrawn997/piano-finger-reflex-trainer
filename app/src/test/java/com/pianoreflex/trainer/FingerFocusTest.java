package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class FingerFocusTest {
  private final List<Rep> history = new ArrayList<>();

  private void add(boolean right, int finger, boolean correct, int attempt) {
    history.add(new Rep(history.size(), StatsStore.FINGER, right, finger, "C", 950, correct,
        -1, -1, -1, true, correct ? "C" : "D", attempt));
  }

  @Test public void comparesFirstTriesOnlyAndRespectsHands() {
    for (int i = 0; i < 5; i++) {
      add(true, 2, true, 1);
      add(false, 4, i > 1, 1);
      if (i <= 1) add(false, 4, true, 2);
    }
    FingerFocus plan = new FingerFocus(history, 0);
    assertSame(plan.cell(false, 4), plan.suggested);
    assertEquals(60, plan.suggested.percent());
    assertEquals(5, plan.suggested.tries());
    assertTrue(new FingerFocus(history, 1).suggested.right);
    assertFalse(new FingerFocus(new ArrayList<>(), 2).suggested.right);
    for (int i = 0; i < 20; i++) add(false, 4, true, 1);
    assertEquals(100, new FingerFocus(history, 0).cell(false, 4).percent());
  }

  @Test public void onlyTheMiddleEightPromptsAreRestricted() {
    for (boolean adaptive : new boolean[]{false, true}) {
      RoundTally tally = new RoundTally();
      PracticeRound round = new PracticeRound(tally, new Random(8));
      PracticeRound.Settings cfg = new PracticeRound.Settings(StatsStore.FINGER, 0, FingerFocus.LENGTH, 50, adaptive, true);
      FingerFocus.Target target = new FingerFocus.Target(false, 4);
      round.start();
      boolean variedStart = false, variedEnd = false;
      for (int i = 0; i < 20; i++) {
        long at = 2000L * (i + 1);
        round.nextPrompt(cfg, history, at, at, target);
        boolean different = round.curRight || round.curFinger != 4;
        if (i < 4) variedStart |= different;
        else if (i < 12) assertFalse(different);
        else variedEnd |= different;
        int key = PracticeRound.idxOf(round.curNote);
        assertEquals(i == 19, round.onInput(cfg, history, round.curNote, key, true, key, -1,
            at + 750, at + 750, at + 750).scored.roundOver);
      }
      assertTrue(variedStart && variedEnd);
      assertEquals(20, tally.done);
    }
  }
}
