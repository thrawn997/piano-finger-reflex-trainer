package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

class SongRunTest {
  @Test fun theTwoMelodiesFitOneOctaveAndEndOnTheirBarlinesAtBothSpeeds() {
    val (ode, mozart) = SongChart.library
    assertEquals(30, ode.notes.size)
    assertEquals(42, mozart.notes.size)
    assertEquals(64, ode.eighths)
    assertEquals(96, mozart.eighths)
    for (song in SongChart.library) for (bpm in listOf(song.bpm, song.bpm * 3 / 4)) {
      val run = SongRun(song, 48, bpm, 12345)
      assertEquals(4, run.countdown(run.started))
      assertEquals(1, run.countdown(run.firstBeat - 1))
      assertEquals(0, run.countdown(run.firstBeat))
      assertEquals(run.firstBeat, run.due.first())
      assertEquals(Math.round(song.eighths * 30000.0 / bpm), run.end - run.firstBeat)
      for ((i, note) in song.notes.withIndex()) {
        assertTrue(note.semitone in 0..12)
        assertEquals(SongRun.Mark.PERFECT, run.press(48 + note.semitone, run.due[i]))
      }
      assertEquals(song.notes.size, run.perfect)
      assertEquals(song.notes.size, run.matched)
      assertEquals(0, run.extra)
    }
  }

  @Test fun pitchAndTimeMustBothMatchAndOneAttackCannotScoreTwice() {
    val run = SongRun(SongChart.library.first(), 60, 96, 100)
    val start = run.firstBeat
    assertNull(run.press(64, start - 151))
    assertEquals(SongRun.Mark.WRONG, run.press(76, start))
    assertEquals(SongRun.Mark.WRONG, run.press(63, start))
    assertEquals(SongRun.Mark.EARLY, run.press(64, start - 150))
    assertEquals(SongRun.Mark.WRONG, run.press(64, start))
    assertEquals(SongRun.Mark.LATE, run.press(64, run.due[1] + 150))
    assertEquals(2, run.matched)
    assertEquals(0, run.perfect)
    assertEquals(3, run.extra)
  }

  @Test fun aDroppedFrameAndADelayedMidiCallbackKeepTheirMusicalTimes() {
    val run = SongRun(SongChart.library.first(), 72, 96, 900)
    assertTrue(run.expire(run.due[3] + 151))
    assertEquals(4, run.nextExpired)
    assertEquals(SongRun.Mark.PERFECT, run.press(76, run.due[1] - 30))
    assertTrue(run.hit(1))
    assertFalse(run.expire(run.due[3] + 152))
    assertEquals(1, run.matched)
  }
}
