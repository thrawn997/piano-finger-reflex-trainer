package com.pianoreflex.trainer

import com.pianoreflex.trainer.TrainerAudioStore.Rep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Verifies plain-English strengths and weaknesses generated from saved practice history. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoachingSummaryTest {
  private val res = RuntimeEnvironment.getApplication().resources
  private val notes = StatsStore.WHITE_NOTES
  private val dayMs = 86_400_000L

  @Test fun emptyOrTinyHistoryProducesEmptyReport() {
    val now = 1_700_000_000_000L
    assertTrue(CoachingSummary.build(res, emptyList(), 0).empty)
    val tiny = List(4) { i -> Rep(now - i * 1000L, StatsStore.LETTERS, true, 0, "C", 1200, true, -1, -1, -1, true) }
    assertTrue(CoachingSummary.build(res, tiny, 0).empty)
  }

  @Test fun unevenHurriedRunsExplainEvennessNameFingerPauseAndProveSlowingDownHelps() {
    val now = 1_700_000_000_000L
    val history = mutableListOf<Rep>()
    var at = now - 3_600_000L
    // Right hand: 14 runs at 61% even (~1.75 s)
    for (i in 0 until 14) {
      at += 6000
      val r = Rep(at, StatsStore.RUNS, true, 1, notes[i % 7], 1500, true, -1, 1750, 61, true, "", 1)
      r.slowGap = 3
      history += r
    }
    // Left hand: 8 calmer runs (~1.9 s, 70% even) followed by 14 rushed runs (~1.35 s, 50% even, pausing on 5->4).
    for (i in 0 until 8) {
      at += 6000
      val r = Rep(at, StatsStore.RUNS, false, 1, notes[i % 7], 1500, true, -1, 1900, 70, true, "", 1)
      r.slowGap = 4
      history += r
    }
    for (i in 0 until 14) {
      at += 6000
      val r = Rep(at, StatsStore.RUNS, false, 1, notes[i % 7], 1400, true, -1, 1350, 50, true, "", 1)
      r.slowGap = 4
      history += r
    }

    val report = CoachingSummary.build(res, history, 0b111, StatsStore.RUNS)
    assertFalse(report.empty)
    assertTrue("lists passed steps in strengths: ${report.strengths}", report.strengths.any { it.contains("3 of 10") })
    assertTrue("praises strong recent accuracy: ${report.strengths}", report.strengths.any { it.contains("100%") && it.contains("Runs") })

    val runsWeakness = report.weaknesses.first { it.contains("Runs:") }
    assertTrue("explains what even means: $runsWeakness", runsWeakness.contains("equal time between every note"))
    assertTrue("compares both hands: $runsWeakness", runsWeakness.contains("Left hand is 50%") && runsWeakness.contains("right hand 61%"))
    assertTrue("names recurring finger 5->4 pause: $runsWeakness", runsWeakness.contains("fingers 5 and 4") && runsWeakness.contains("14 of 14"))
    assertTrue("proves calmer runs score higher: $runsWeakness", runsWeakness.contains("Slowing down helps") && runsWeakness.contains("70%") && runsWeakness.contains("50%"))
  }

  @Test fun fingerHistorySurfacesHandImbalanceWeakKeysFingersAndWeeklyProgress() {
    val now = 1_700_000_000_000L
    val history = mutableListOf<Rep>()
    // Earlier week slower (2.6 s), current week faster (2.0 s right, 2.6 s left; E & G slow, C & D fast).
    for (i in 0 until 20) {
      history += Rep(now - 14 * dayMs + i * 3000L, StatsStore.FINGER, i % 2 == 0, 1 + i % 5, notes[i % 7], 2700, true, -1, -1, -1, true)
    }
    for (i in 0 until 70) {
      val right = i % 2 == 0
      val note = notes[i % 7]
      val finger = 1 + i % 5
      val base = if (right) 1800 else 2300
      val extra = when (note) {
        "E" -> 500
        "G" -> 400
        "C", "D" -> -300
        else -> 0
      } + if (!right && (finger == 2 || finger == 4)) 350 else 0
      history += Rep(now - 600_000L + i * 3000L, StatsStore.FINGER, right, finger, note, base + extra, true, -1, -1, -1, true)
    }
    // Also add Both hands with 140 ms landing gap.
    for (i in 0 until 15) {
      history += Rep(now - 900_000L + i * 3000L, StatsStore.BOTH, true, 1 + i % 5, notes[i % 7], 2000, true, 140, -1, -1, true)
    }

    val report = CoachingSummary.build(res, history, 0b11, StatsStore.BOTH)
    assertTrue("notes weekly speed gain: ${report.strengths}", report.strengths.any { it.contains("Getting faster") })
    assertTrue("names quickest keys: ${report.strengths}", report.strengths.any { it.contains("Quickest keys") && (it.contains("C") || it.contains("D")) })
    assertTrue("flags left-hand lag: ${report.weaknesses}", report.weaknesses.any { it.contains("Hand balance") && it.contains("left hand lags") })
    assertTrue("names slow keys/fingers: ${report.weaknesses}", report.weaknesses.any { it.contains("Slowest") && it.contains("E") })
    assertTrue("flags both-hands gap: ${report.weaknesses}", report.weaknesses.any { it.contains("140 ms apart") })
  }

  @Test fun steadyRunsOnBothHandsAppearAsAStrength() {
    val now = 1_700_000_000_000L
    val history = mutableListOf<Rep>()
    for (i in 0 until 14) {
      history += Rep(now - 300_000L + i * 6000L, StatsStore.RUNS, true, 1, notes[i % 7], 1200, true, -1, 1900, 86, true, "", 1)
      history += Rep(now - 297_000L + i * 6000L, StatsStore.RUNS, false, 1, notes[i % 7], 1200, true, -1, 1950, 83, true, "", 1)
    }
    val withNext = CoachingSummary.build(res, history, 0b1111, StatsStore.STAFF)
    assertTrue("steady runs praised: ${withNext.strengths}", withNext.strengths.any { it.contains("Steady Runs") && it.contains("86%") && it.contains("83%") })
    assertFalse("no runs weakness when steady: ${withNext.weaknesses}", withNext.weaknesses.any { it.contains("Runs:") })
    assertTrue("points to next unfinished step: ${withNext.weaknesses}", withNext.weaknesses.any { it.contains("Staff notes") })

    val allDone = CoachingSummary.build(res, history, (1 shl LessonPath.STEPS) - 1)
    assertEquals(emptyList<String>(), allDone.weaknesses)
  }
}
