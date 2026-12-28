package com.pianoreflex.trainer

import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Verifies progressive Staff ranges, Bill Hilton memory hooks, directional coaching, and hint tracking. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StaffCoachTest {
  private val res = RuntimeEnvironment.getApplication().resources

  @Test fun progressiveStagesRampMonotonicallyFromAnchorToOctaveToFullStaff() {
    val history = mutableListOf<Rep>()
    var at = 1_700_000_000_000L
    fun addStaff(bass: Boolean, midi: Int, ok: Boolean) {
      at += 3000
      val mode = if (bass) StatsStore.STAFF_BASS else StatsStore.STAFF
      history += Rep(at, mode, !bass, 0, Staff.letter(midi), 1500, ok, -1, -1, -1, true, Staff.letter(midi), 1,
        midi, midi, 90, if (bass) "bass" else "treble", 0, Rep.NO_TIMING, Float.NaN, Float.NaN, Rep.NO_TIMING)
    }

    assertEquals(StaffCoach.STAGE_ANCHOR, StaffCoach.stageFor(history, bass = false, allNotesOverride = false))
    assertEquals(StaffCoach.STAGE_FULL, StaffCoach.stageFor(history, bass = false, allNotesOverride = true))

    // 12 right + 3 wrong (80%) stays in Stage 1 (needs 13/15 = 87%).
    val stage1White = intArrayOf(60, 62, 64, 65, 67)
    repeat(12) { addStaff(false, stage1White[it % stage1White.size], true) }
    repeat(3) {
      addStaff(false, 64, false)
      addStaff(false, 64, true)
    }
    assertEquals(StaffCoach.STAGE_ANCHOR, StaffCoach.stageFor(history, bass = false, allNotesOverride = false))

    // Next 13 right pushes rolling 15-prompt window to 13/15 -> unlocks Stage 2!
    repeat(13) { addStaff(false, 62, true) }
    assertEquals(StaffCoach.STAGE_OCTAVE, StaffCoach.stageFor(history, bass = false, allNotesOverride = false))

    // Stumbling on newly added A4/B4/C5 never regresses back to Stage 1.
    repeat(5) {
      addStaff(false, 69, false)
      addStaff(false, 69, true)
    }
    assertEquals(StaffCoach.STAGE_OCTAVE, StaffCoach.stageFor(history, bass = false, allNotesOverride = false))

    // 13 right in a row in Stage 2 -> unlocks Stage 3 (full C4–A5)!
    repeat(13) { addStaff(false, 71, true) }
    assertEquals(StaffCoach.STAGE_FULL, StaffCoach.stageFor(history, bass = false, allNotesOverride = false))

    // Bass staff tracks its own independent 3-stage progression.
    assertEquals(StaffCoach.STAGE_ANCHOR, StaffCoach.stageFor(history, bass = true, allNotesOverride = false))
    repeat(15) { addStaff(true, 53, true) }
    assertEquals(StaffCoach.STAGE_OCTAVE, StaffCoach.stageFor(history, bass = true, allNotesOverride = false))
    repeat(15) { addStaff(true, 48, true) }
    assertEquals(StaffCoach.STAGE_FULL, StaffCoach.stageFor(history, bass = true, allNotesOverride = false))
  }

  @Test fun practiceRoundRespectsActiveStaffStageAndHintMarksPromptAssistedOnce() {
    val round = PracticeRound(RoundTally(), Random(7))
    val history = mutableListOf<Rep>()
    val trebleStage1 = PracticeRound.Settings(StatsStore.STAFF, 0, 20, 50, true, false, false, false, false, false, false, StaffCoach.STAGE_ANCHOR)
    round.start()
    var prev = -1
    repeat(30) {
      round.nextPrompt(trebleStage1, history, it * 1000L, 1_700_000_000_000L + it * 1000L)
      assertTrue("Stage 1 treble stays in C4..G4 (got ${round.curMidi})", round.curMidi in Staff.TREBLE_LOW..StaffCoach.TREBLE_STAGE1_HIGH)
      assertTrue("never asks the exact same MIDI twice in a row", round.curMidi != prev)
      prev = round.curMidi
    }

    // Requesting a hint records one assisted miss so it never inflates first-try accuracy; a second tap doesn't duplicate it.
    val firstHint = round.markHintUsed(trebleStage1, history, 1_700_000_050_000L)
    assertNotNull(firstHint)
    assertFalse(firstHint!!.correct)
    assertTrue(round.promptMissed)
    assertEquals(1, round.promptTries)
    assertNull(round.markHintUsed(trebleStage1, history, 1_700_000_051_000L))

    // Stage 1 bass stays strictly inside F3..C4.
    val bassStage1 = PracticeRound.Settings(StatsStore.STAFF, 0, 20, 50, true, false, false, false, true, false, false, StaffCoach.STAGE_ANCHOR)
    prev = -1
    repeat(25) {
      round.nextPrompt(bassStage1, history, it * 1000L, 1_700_000_100_000L + it * 1000L)
      assertTrue("Stage 1 bass stays in F3..C4 (got ${round.curMidi})", round.curMidi in StaffCoach.BASS_STAGE1_LOW..Staff.BASS_HIGH)
      assertTrue(round.curMidi != prev)
      prev = round.curMidi
    }
  }

  @Test fun memoryHooksDirectionalMissCuesAndPostAnswerBadgesArePlainEnglish() {
    assertTrue(StaffCoach.hook(res, 60, bass = false).contains("Middle C"))
    assertTrue(StaffCoach.hook(res, 64, bass = false).contains("E-G-B-D-F"))
    assertTrue(StaffCoach.hook(res, 65, bass = false).contains("F-A-C-E"))
    assertTrue(StaffCoach.hook(res, 67, bass = false).contains("clef swirl"))
    assertTrue(StaffCoach.hook(res, 81, bass = false).contains("ledger line above"))

    assertTrue(StaffCoach.hook(res, 60, bass = true).contains("Middle C (line above)"))
    assertTrue(StaffCoach.hook(res, 53, bass = true).contains("between dots"))
    assertTrue(StaffCoach.hook(res, 48, bass = true).contains("A-C-E-G"))
    assertTrue(StaffCoach.hook(res, 43, bass = true).contains("G-B-D-F-A"))
    assertTrue(StaffCoach.hook(res, 36, bass = true).contains("low C"))

    assertEquals("Play C4 + E4 together", StaffCoach.pairHook(res, 60, 64))
    assertEquals("Right letter (C) · try higher ↑", StaffCoach.missCue(res, 48, 60, octaveMiss = true))
    assertEquals("Right letter (C) · try lower ↓", StaffCoach.missCue(res, 72, 60, octaveMiss = true))
    assertEquals("That was D · note is higher ↑", StaffCoach.missCue(res, 62, 67, octaveMiss = false))
    assertEquals("That was G · note is lower ↓", StaffCoach.missCue(res, 67, 64, octaveMiss = false))
    assertEquals("G4 · 1.42 s", StaffCoach.answeredBadge(67, 1420))
  }
}
