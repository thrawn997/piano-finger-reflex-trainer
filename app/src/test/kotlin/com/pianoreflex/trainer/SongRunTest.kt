package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

class SongRunTest {
  private fun song(title: String) = SongChart.library.single { it.title == title }

  @Test fun everyMelodyFitsItsLanesAndEndsOnItsBarlineAtBothSpeeds() {
    assertEquals(SongChart.library.size, SongChart.library.map { it.title }.toSet().size)
    assertEquals(30 to 64, song("Ode to Joy").let { it.notes.size to it.eighths })
    assertEquals(42 to 96, song("Ah, vous dirai-je, maman").let { it.notes.size to it.eighths })
    for (song in SongChart.library) {
      // The runway has six lanes, and the lanes run from C up to A at the furthest.
      assertTrue(song.title, song.lanes.size <= 6 && song.lanes.all { it in 0..9 })
      assertEquals(song.title, 0, song.eighths % 8)
      for (pace in SongPace.values()) {
        val bpm = pace.bpm(song)
        val run = SongRun(song, 48, bpm, 12345)
        assertEquals(4, run.countdown(run.started))
        assertEquals(1, run.countdown(run.firstBeat - 1))
        assertEquals(0, run.countdown(run.firstBeat))
        assertEquals(run.firstBeat, run.due.first())
        assertEquals(Math.round(song.eighths * 30000.0 / bpm), run.end - run.firstBeat)
        // A right key belongs to its own note for at least as long as it is called slightly late, and never as long as an eighth and a bit.
        assertTrue(song.title, run.reach >= SongRun.WINDOW && run.reach <= run.timeFor(1) + 1)
        for ((i, note) in song.notes.withIndex()) assertEquals(SongRun.Mark.PERFECT, run.press(48 + note.semitone, run.due[i]))
        assertEquals(song.notes.size, run.perfect)
        assertEquals(song.notes.size, run.matched)
        assertEquals(0, run.extra)
      }
    }
    assertEquals(72, SongPace.PRACTICE.bpm(song("Ode to Joy")))
    assertEquals(72, SongPace.STEP.bpm(song("Ode to Joy")))
    assertEquals(96, SongPace.FULL.bpm(song("Ode to Joy")))
  }

  @Test fun aChartWithASlipInItSaysWhere() {
    val short = assertThrows(IllegalArgumentException::class.java) { SongChart("Slip", "Nobody", 100, "C D E | C D E F") }
    assertTrue(short.message, short.message!!.contains("Slip") && short.message!!.contains("eighth 6"))
    val key = assertThrows(IllegalArgumentException::class.java) { SongChart("Slip", "Nobody", 100, "C D E H") }
    assertTrue(key.message, key.message!!.contains("H"))
    assertThrows(IllegalArgumentException::class.java) { SongChart("Slip", "Nobody", 100, "C D E") }
  }

  @Test fun aWrongKeyIsWrongAndOneAttackCannotScoreTwice() {
    val run = SongRun(song("Ode to Joy"), 60, 96, 100)
    val start = run.firstBeat
    // Before the song is within reach nothing is judged at all.
    assertNull(run.press(64, start - run.reach - 1))
    assertEquals(SongRun.Mark.WRONG, run.press(76, start))
    assertEquals(SongRun.Mark.WRONG, run.press(63, start))
    assertEquals(SongRun.Mark.EARLY, run.press(64, start - 150))
    // The same key again straight away is not the next E, which is most of a beat off.
    assertEquals(SongRun.Mark.WRONG, run.press(64, start))
    assertEquals(SongRun.Mark.LATE, run.press(64, run.due[1] + 150))
    assertEquals(2, run.matched)
    assertEquals(0, run.perfect)
    assertEquals(3, run.extra)
  }

  @Test fun theRightKeyOffTheBeatIsStillTheRightKeyAndIsNotThenMissedAsWell() {
    val run = SongRun(song("Ode to Joy"), 60, 96, 100)
    // E E F G. The first E a fifth of a second late: late, but played, and no wrong key.
    assertEquals(SongRun.Mark.BEHIND, run.press(64, run.due[0] + 200))
    assertTrue(SongRun.Mark.BEHIND.rightKey)
    assertEquals(1, run.matched)
    assertEquals(0, run.extra)
    assertFalse(run.expire(run.due[0] + run.reach + 1))
    assertEquals(1, run.nextExpired)
    // The second E well ahead of its time.
    assertEquals(SongRun.Mark.AHEAD, run.press(64, run.due[1] - 250))
    assertEquals(0, run.perfect)
    // F is left alone. It stays playable for as long as a late F would still be taken, and only then is it missed.
    assertFalse(run.expire(run.due[2] + run.reach))
    assertEquals(2, run.nextExpired)
    assertTrue(run.expire(run.due[2] + run.reach + 1))
    assertEquals(3, run.nextExpired)
    // Too far from any G to be one played late: that is a wrong key.
    assertEquals(SongRun.Mark.WRONG, run.press(67, run.due[3] - run.reach - 40))
    assertEquals(SongRun.Mark.PERFECT, run.press(67, run.due[3] + 65))
    assertEquals(3 to 1, run.matched to run.perfect)
    assertEquals(1, run.extra)
    assertFalse(SongRun.Mark.WRONG.rightKey || SongRun.Mark.MISSED.rightKey)
  }

  @Test fun aDroppedFrameAndADelayedMidiCallbackKeepTheirMusicalTimes() {
    val run = SongRun(song("Ode to Joy"), 72, 96, 900)
    assertTrue(run.expire(run.due[3] + run.reach + 1))
    assertEquals(4, run.nextExpired)
    assertEquals(SongRun.Mark.PERFECT, run.press(76, run.due[1] - 30))
    assertTrue(run.hit(1))
    assertFalse(run.expire(run.due[3] + run.reach + 2))
    assertEquals(1, run.matched)
  }

  @Test fun aSongThatWaitsStandsStillAtEachNoteUntilItsKeyIsPlayed() {
    val song = song("Ode to Joy")
    val run = SongRun(song, 60, 72, 0, waits = true)
    val first = run.due[0]
    val second = run.due[1]
    val end = run.end
    assertFalse(run.hold(first - 1))
    assertFalse(run.waiting)
    // Three seconds go by with the first E at its key. Frame after frame it stays there, and all the rest behind it.
    var now = first
    while (now < first + 3000) {
      now += 16
      assertTrue(run.hold(now))
      assertFalse(run.expire(now))
    }
    assertTrue(run.waiting)
    assertEquals(now, run.due[0])
    assertEquals(second + (now - first), run.due[1])
    assertEquals(end + (now - first), run.end)
    assertEquals(0, run.nextExpired)
    // A wrong key is wrong, and the note goes on waiting. So is the key of the note after next: one at a time.
    assertEquals(SongRun.Mark.WRONG, run.press(62, now))
    assertEquals(SongRun.Mark.WRONG, run.press(65, now))
    assertTrue(run.hold(now + 16))
    // The right key, however late: the song moves on from there with its rhythm intact.
    assertEquals(SongRun.Mark.WAITED, run.press(64, now + 10))
    assertTrue(SongRun.Mark.WAITED.rightKey)
    assertFalse(run.waiting)
    assertFalse(run.hold(now + 32))
    assertEquals(second - first, run.due[1] - run.due[0])
    assertEquals(1 to 0, run.matched to run.perfect)
    assertEquals(2, run.extra)

    // The next E is played as it arrives: on time, and nothing stood still for it.
    val before = run.due[2]
    assertEquals(SongRun.Mark.PERFECT, run.press(64, run.due[1] + 20))
    assertFalse(run.hold(run.due[1] + 30))
    assertEquals(before, run.due[2])
    // F a second and a half before it arrives. In its turn the right key is right whenever it comes, and
    // the notes behind close up: G is now one beat after this F, not a beat and the time saved.
    val beat = run.due[3] - run.due[2]
    val early = run.due[2] - 1500
    val endBefore = run.end
    assertEquals(SongRun.Mark.WAITED, run.press(65, early))
    assertEquals(early + beat, run.due[3])
    assertEquals(endBefore - 1500, run.end)
    assertEquals(2, run.extra)
    // Out of turn it is a wrong key: F again where G is next, and the A that the melody never asks for.
    assertEquals(SongRun.Mark.WRONG, run.press(65, early + 10))
    assertEquals(SongRun.Mark.WRONG, run.press(69, early + 20))
    // A player who knows the tune and plays at twice the speed is followed all the way, with no key called wrong.
    val quick = SongRun(song, 60, 72, 0, waits = true)
    var at = quick.firstBeat - 200
    for (note in song.notes) {
      assertTrue(quick.press(60 + note.semitone, at)!!.rightKey)
      at += quick.timeFor(note.length) / 2
      quick.hold(at - 1)
    }
    assertEquals(song.notes.size to 0, quick.matched to quick.extra)
    assertTrue(quick.end < quick.firstBeat + quick.timeFor(song.eighths) * 3 / 4)
    // A note that waited only a moment is slightly late, not a note the song had to stop for.
    val g = run.due[3]
    assertTrue(run.hold(g + 100))
    assertEquals(SongRun.Mark.LATE, run.press(67, g + 100))

    // Played through to the end, nothing is ever missed.
    for (i in 4 until song.notes.size) {
      assertFalse(run.expire(run.due[i] + 10_000))
      assertTrue(run.hold(run.due[i] + 400))
      assertEquals(SongRun.Mark.WAITED, run.press(60 + song.notes[i].semitone, run.due[i]))
    }
    assertEquals(song.notes.size, run.matched)
    assertFalse(run.hold(run.end + 1))
    assertFalse(run.waiting)
  }

  @Test fun fingersAreGivenWhereOneHandPlaysTheWholeMelodyWithoutMoving() {
    val ode = song("Ode to Joy")
    assertTrue(ode.fiveFinger)
    // E E F G with the right hand, thumb on C: 3 3 4 5. With the left, little finger on C: 3 3 2 1.
    assertEquals(listOf(3, 3, 4, 5), (0..3).map { ode.finger(it, true) })
    assertEquals(listOf(3, 3, 2, 1), (0..3).map { ode.finger(it, false) })
    val c = ode.notes.indexOfFirst { it.semitone == 0 }
    assertEquals(1 to 5, ode.finger(c, true) to ode.finger(c, false))
    // Up to A the hand has to move along the way: only the finger to start on is given.
    val twinkle = song("Ah, vous dirai-je, maman")
    assertFalse(twinkle.fiveFinger)
    assertEquals(1 to 5, twinkle.finger(0, true) to twinkle.finger(0, false))
    assertTrue((1 until twinkle.notes.size).all { twinkle.finger(it, true) == null })
    assertEquals(SongChart.library.size - 1, SongChart.library.count { it.fiveFinger })
  }
}
