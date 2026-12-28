package com.pianoreflex.trainer

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RhythmTest {
  private fun four() = Rhythm.Phrase(4, listOf(
    Rhythm.Note(0, 1), Rhythm.Note(1, 1), Rhythm.Note(2, 2),
    Rhythm.Note(4, 2), Rhythm.Note(6, 1), Rhythm.Note(7, 1),
    Rhythm.Note(8, 1), Rhythm.Note(9, 1), Rhythm.Note(10, 1), Rhythm.Note(11, 1),
    Rhythm.Note(12, 2), Rhythm.Note(14, 2)))

  /** Every note played [late] ms after its beat and held [share] of its written length. */
  private fun played(p: Rhythm.Phrase, bpm: Int, start: Long, late: Long = 0, share: Double = 0.9): MutableList<Rhythm.Press> =
    p.notes.map { n ->
      Rhythm.Press(Rhythm.beatAt(start, bpm, n.beat) + late, 60, 80).apply {
        off = on + (n.beats * Rhythm.beatMs(bpm) * share).toLong()
      }
    }.toMutableList()

  @Test fun theBeatGridInFourFour() {
    assertEquals(1000.0, Rhythm.beatMs(60), 0.0)
    assertEquals(750.0, Rhythm.beatMs(80), 0.0)
    assertEquals(5000L, Rhythm.beatAt(5000L, 80, 0))
    assertEquals(8000L, Rhythm.beatAt(5000L, 80, 4))
    assertEquals(2000L, Rhythm.beatAt(5000L, 80, -4))
    for (seed in 0L until 200L) {
      val p = Rhythm.phrase(4, Random(seed))
      assertEquals(16, p.beats)
      assertEquals(16, p.notes.sumOf { it.beats })
      var at = 0
      for (n in p.notes) {
        assertEquals("no rests, seed $seed", at, n.beat)
        assertTrue(n.beats == 1 || n.beats == 2)
        assertEquals("a note stays in its bar, seed $seed", n.beat / 4, (n.beat + n.beats - 1) / 4)
        at += n.beats
      }
      assertTrue(p.notes.count { it.beats == 2 } in 2..4)
    }
  }

  @Test fun theBeatGridInThreeFour() {
    assertEquals(3333L, Rhythm.beatAt(0L, 72, 4))
    for (seed in 0L until 200L) {
      val p = Rhythm.phrase(3, Random(seed))
      assertEquals(12, p.beats)
      assertEquals(12, p.notes.sumOf { it.beats })
      for (n in p.notes) assertEquals("a note stays in its bar, seed $seed", n.beat / 3, (n.beat + n.beats - 1) / 3)
      assertTrue(p.notes.count { it.beats == 2 } in 2..4)
    }
  }

  @Test fun tempoStaysInItsRange() {
    assertEquals(60, Rhythm.tempo(40))
    assertEquals(84, Rhythm.tempo(200))
    assertEquals(72, Rhythm.tempo(72))
  }

  @Test fun onTheBeatAndHeldIsAllInTime() {
    val p = four()
    val r = Rhythm.judge(p, 72, 10_000L, played(p, 72, 10_000L), 60_000L)
    assertEquals(12, r.notes)
    assertEquals(12, r.near)
    assertEquals(100, r.nearShare)
    assertEquals(4, r.longNotes)
    assertEquals(100, r.heldShare)
    assertTrue(r.mark)
    assertEquals(0, r.bias)
  }

  @Test fun earlyAndLateAreSignedAndJudgedAtTheBound() {
    val p = four()
    val presses = played(p, 60, 0L)
    presses[0] = Rhythm.Press(-120L, 60, 80).apply { off = 500L }
    presses[1] = Rhythm.Press(1121L, 60, 80).apply { off = 1800L }
    presses[5] = Rhythm.Press(7000L - 300L, 60, 80).apply { off = 7500L }
    val r = Rhythm.judge(p, 60, 0L, presses, 60_000L)
    assertEquals(-120, r.judged[0].offsetMs)
    assertTrue("120 ms early is still in time", r.judged[0].near)
    assertEquals(121, r.judged[1].offsetMs)
    assertFalse("121 ms late is not", r.judged[1].near)
    assertEquals(-300, r.judged[5].offsetMs)
    assertFalse(r.judged[5].near)
    assertEquals(10, r.near)
    assertEquals(83, r.nearShare)
    assertFalse(r.mark)
  }

  @Test fun aTwoBeatNoteLetGoEarlyIsShort() {
    val p = four()
    val presses = played(p, 60, 0L)
    presses[2].off = presses[2].on + 1499L
    presses[3].off = presses[3].on + 1500L
    val r = Rhythm.judge(p, 60, 0L, presses, 60_000L)
    assertFalse(r.judged[2].heldEnough)
    assertEquals(1.499f, r.judged[2].heldBeats, 0.001f)
    assertTrue(r.judged[3].heldEnough)
    assertEquals(3, r.longHeld)
    assertEquals(75, r.heldShare)
    assertEquals("the press itself was in time", 100, r.nearShare)
  }

  @Test fun aKeyStillDownAtTheEndIsHeldUntilThen() {
    val p = four()
    val presses = played(p, 60, 0L)
    presses[11].off = -1L
    val r = Rhythm.judge(p, 60, 0L, presses, 16_000L)
    assertEquals(2f, r.judged[11].heldBeats, 0.001f)
  }

  @Test fun aNoteLeftOutAndAPressWhereNothingIsWrittenCountAgainst() {
    val p = four()
    val presses = played(p, 60, 0L)
    presses.removeAt(6)
    // The second beat of the first two-beat note: nothing starts there.
    presses += Rhythm.Press(3000L, 62, 80).apply { off = 3200L }
    // A second press for the first note, further from the beat than the first.
    presses += Rhythm.Press(200L, 64, 80).apply { off = 300L }
    val r = Rhythm.judge(p, 60, 0L, presses, 60_000L)
    assertEquals(11, r.played)
    assertNull(r.judged[6].press)
    assertEquals(2, r.extras.size)
    assertEquals(0, r.judged[0].offsetMs)
    assertEquals(79, r.nearShare)
    val penalties = r.penaltiesByNote()
    assertEquals("one omission and two extras", 3, penalties.sum())
    assertEquals("the duplicate goes with the first hit", 1, penalties.first())
    assertEquals("the omitted note itself has no history row", 0, penalties[6])
    assertEquals(r.nearShare, Rhythm.share(r.near, r.played + penalties.sum()))
  }

  @Test fun penaltiesStayWithTheirPartOfThePhrase() {
    val p = four()
    val presses = played(p, 76, 0L)
    val sparse = listOf(presses[1], presses[10])
    val r = Rhythm.judge(p, 76, 0L, sparse, 60_000L)
    val penalties = r.penaltiesByNote()
    assertEquals(10, penalties.sum())
    assertTrue("the early omissions stay with the first hit", penalties[1] > 0)
    assertTrue("the late omissions stay with the last hit", penalties[10] > 0)
    assertEquals(0, Rhythm.judge(p, 76, 0L, emptyList(), 60_000L).penaltiesByNote().sum())
  }

  @Test fun aSteadyLagShowsAsTheTypicalOffset() {
    val p = four()
    val r = Rhythm.judge(p, 72, 0L, played(p, 72, 0L, late = 140L), 60_000L)
    assertEquals(0, r.nearShare)
    assertEquals(140, r.bias)
    assertEquals(0, r.spread)
    assertEquals(100, r.nearShareAboutTypical)
    val few = Rhythm.judge(p, 72, 0L, played(p, 72, 0L, late = 140L).take(5), 60_000L)
    assertNull("too few notes to speak of a typical offset", few.bias)
  }

  @Test fun theMarkNeedsTheTempoToo() {
    val p = four()
    assertFalse(Rhythm.judge(p, 60, 0L, played(p, 60, 0L), 60_000L).mark)
    assertTrue(Rhythm.judge(p, 80, 0L, played(p, 80, 0L), 60_000L).mark)
    assertFalse(Rhythm.judge(p, 84, 0L, played(p, 84, 0L), 60_000L).mark)
  }

  @Test fun aPressFarFromEveryNoteAnswersNone() {
    val p = four()
    assertEquals(0, Rhythm.nearest(p, 60, 0L, -400L))
    assertEquals(-1, Rhythm.nearest(p, 60, 0L, -600L))
    assertEquals(-1, Rhythm.nearest(p, 60, 0L, 3000L))
    assertEquals(3, Rhythm.nearest(p, 60, 0L, 4100L))
  }
}
