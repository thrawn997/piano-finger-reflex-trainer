package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.Test

class SongRunTest {
  private fun song(title: String) = SongChart.library.single { it.title == title }

  @Test fun everyMelodyFitsItsLanesAndEndsOnItsBarlineAtBothSpeeds() {
    assertEquals(SongChart.library.size, SongChart.library.map { it.id }.toSet().size)
    assertEquals(30 to 64, song("Ode to Joy").let { it.notes.size to it.eighths })
    assertEquals(42 to 96, song("Ah, vous dirai-je, maman").let { it.notes.size to it.eighths })
    for (song in SongChart.library) {
      if (song.originalBase != null) {
        assertTrue(song.title, song.lanes.all { it + song.originalBase in 0..127 })
      } else if (song.level != null && song.twoHands) {
        assertTrue(song.title, song.lanes.all { it in 0 until song.handSplit + 24 })
      } else if (song.spanTwoOctaves) {
        assertTrue(song.title, song.lanes.all { it in 0..23 })
      } else {
        assertTrue(song.title, song.lanes.all { it in 0..12 })
      }
      assertEquals(song.title, 0, song.eighths % song.barUnits)
      for (pace in SongPace.values()) {
        val bpm = pace.bpm(song)
        val run = SongRun(song, 48, bpm, 12345)
        assertEquals(song.meter.beats, run.countdown(run.started))
        assertEquals(1, run.countdown(run.firstBeat - 1))
        assertEquals(0, run.countdown(run.firstBeat))
        assertEquals(run.firstBeat, run.due.first())
        assertEquals(Math.round(song.eighths * 60000.0 / (bpm * song.beatUnits)), run.end - run.firstBeat)
        // A right key belongs to its own note for at least as long as it is called slightly late, and never as long as an eighth and a bit.
        assertTrue(song.title, run.reach >= SongRun.WINDOW && run.reach <= run.straightTimeFor(song.subdivision) + 1)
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

  @Test fun aCompoundPickupAndRestKeepTheirPlaceInThePhrase() {
    val chart = SongChart("jig", "Jig", "Test", 80, "G1 | C R1 Eb1 F1 G1 | C+5", SongMeter.JIG, pickup = 1)
    val run = SongRun(chart, 48, 80, 100)
    assertEquals(2, run.countdown(100))
    assertEquals(1, run.countdown(850))
    assertEquals(1600L, run.firstBeat)
    // Two dotted quarters per bar. The pickup is one eighth, and the silent third eighth of bar one is skipped.
    assertEquals(listOf(0, 1, 4, 5, 6, 7), chart.notes.map { it.eighth })
    assertEquals(listOf(1600L, 1850L, 2600L, 2850L, 3100L, 3350L), run.due.toList())
    assertEquals(listOf(7, 0, 3, 5, 7, 12), chart.notes.map { it.semitone })
    assertEquals(4600L, run.end)
  }

  @Test fun aChartWithASlipInItSaysWhere() {
    val short = assertThrows(IllegalArgumentException::class.java) { SongChart("slip", "Slip", "Nobody", 100, "C D E | C D E F").notes }
    assertTrue(short.message, short.message!!.contains("Slip") && short.message!!.contains("eighth 6"))
    val key = assertThrows(IllegalArgumentException::class.java) { SongChart("slip", "Slip", "Nobody", 100, "C D E H").notes }
    assertTrue(key.message, key.message!!.contains("H"))
    assertThrows(IllegalArgumentException::class.java) { SongChart("slip", "Slip", "Nobody", 100, "C D E").notes }
  }

  @Test fun aWrongKeyIsWrongAndOneAttackCannotScoreTwice() {
    val run = SongRun(song("Ode to Joy"), 60, 96, 100)
    val start = run.firstBeat
    // Before the song is within reach nothing is judged at all.
    assertNull(run.press(64, start - run.reach - 1))
    assertEquals(SongRun.Mark.WRONG, run.press(76, start))
    assertEquals(SongRun.Mark.WRONG, run.press(63, start))
    assertEquals(SongRun.Mark.EARLY, run.press(64, start - 150))
    // A song that keeps time counts in to its beat, whatever is played before it.
    assertEquals(1, run.countdown(start - 100))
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

  @Test fun theSameKeyTwiceInARowIsTakenInOrderHoweverLateItIsPlayed() {
    // Ode to Joy at practice speed, the end of its fourth bar: a short D and then a long one, an eighth apart.
    val ode = song("Ode to Joy")
    val run = SongRun(ode, 60, 72, 0)
    val short = ode.notes.indexOfFirst { it.eighth == 27 }
    assertEquals(listOf(2, 2), listOf(ode.notes[short].semitone, ode.notes[short + 1].semitone))
    for (i in 0 until short) assertEquals(SongRun.Mark.PERFECT, run.press(60 + ode.notes[i].semitone, run.due[i]))
    // Both a fifth of a second late. The first is nearer the long D's time than its own, and is the short D all the same.
    assertTrue(run.due[short] + 220 > (run.due[short] + run.due[short + 1]) / 2)
    assertEquals(SongRun.Mark.BEHIND, run.press(62, run.due[short] + 220))
    assertTrue(run.hit(short) && !run.hit(short + 1))
    assertEquals(SongRun.Mark.BEHIND, run.press(62, run.due[short + 1] + 220))
    assertTrue(run.hit(short + 1))
    assertFalse(run.expire(run.due[short + 1] + run.reach + 1))
    assertEquals(short + 2 to 0, run.matched to run.extra)

    // Jingle Bells at full speed: three Es an eighth apart, each slightly late and nearer the next E than its own.
    val jingle = song("Jingle Bells")
    val bells = SongRun(jingle, 60, 112, 0)
    val e = jingle.notes.indexOfFirst { it.eighth == 46 }
    assertEquals(listOf(4, 4, 4), (e..e + 2).map { jingle.notes[it].semitone })
    assertEquals(listOf(46, 47, 48), (e..e + 2).map { jingle.notes[it].eighth })
    for (i in 0 until e) assertEquals(SongRun.Mark.PERFECT, bells.press(60 + jingle.notes[i].semitone, bells.due[i]))
    for (i in e..e + 2) {
      if (i < e + 2) assertTrue(bells.due[i] + 140 > (bells.due[i] + bells.due[i + 1]) / 2)
      assertEquals(SongRun.Mark.LATE, bells.press(64, bells.due[i] + 140))
      assertTrue(bells.hit(i) && !bells.hit(i + 1))
    }
    assertFalse(bells.expire(bells.due[e + 2] + bells.reach + 1))
    assertEquals(e + 3 to 0, bells.matched to bells.extra)

    // Hot Cross Buns at full speed. The first of its four quick Cs is left out and the second played on
    // its beat: that is the second on time, not the first an eighth late.
    val buns = song("Hot Cross Buns")
    val quick = SongRun(buns, 60, 100, 0)
    val c = buns.notes.indexOfFirst { it.length == 1 }
    assertEquals(quick.reach, quick.due[c + 1] - quick.due[c])
    assertEquals(SongRun.Mark.PERFECT, quick.press(60, quick.due[c + 1]))
    assertTrue(quick.hit(c + 1) && !quick.hit(c))
    assertTrue(quick.expire(quick.due[c] + quick.reach + 1))
    assertEquals(SongRun.Mark.PERFECT, quick.press(60, quick.due[c + 2]))
    assertEquals(SongRun.Mark.PERFECT, quick.press(60, quick.due[c + 3]))
    // A fifth C is not asked for, and the first is long gone.
    assertEquals(SongRun.Mark.WRONG, quick.press(60, quick.due[c + 3] + 200))
    assertEquals(3 to 1, quick.matched to quick.extra)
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

  @Test fun aStepAfterAPauseCountsEvenIfTheFrameHasNotArrivedYet() {
    val chart = song("Ode to Joy")
    for (frameFirst in listOf(false, true)) {
      val run = SongRun(chart, 60, 96, 0, waits = true)
      val last = run.due.lastIndex
      for (i in 0 until last) run.press(60 + chart.notes[i].semitone, run.due[i])
      val at = run.due.last() + 1000
      val release = run.end + 1000
      run.hold(run.due.last())
      if (frameFirst) run.hold(at)
      assertEquals(SongRun.Mark.WAITED, run.press(60 + chart.notes.last().semitone, at))
      assertEquals(chart.notes.size, run.matched)
      assertEquals(last, run.close)
      assertEquals(release, run.end)
      assertEquals(release, run.ribbonEnd(last))
      assertFalse(run.hold(at))
      assertNull(run.press(60 + chart.notes.last().semitone, at + 10))
      assertEquals(0, run.extra)
    }
  }

  @Test fun correctingAfterALongPauseLeavesRoomForTheNextStep() {
    val chart = song("Ode to Joy")
    val run = SongRun(chart, 60, 96, 0, waits = true)
    val i = run.due.lastIndex - 1
    for (n in 0 until i) run.press(60 + chart.notes[n].semitone, run.due[n])
    val gap = run.due.last() - run.due[i]
    val at = run.due[i] + 30_000
    assertEquals(SongRun.Mark.WRONG, run.press(71, at - 50))
    assertEquals(SongRun.Mark.WAITED, run.press(60 + chart.notes[i].semitone, at))
    assertEquals(at + gap, run.due.last())
    assertEquals(SongRun.Mark.PERFECT, run.press(60 + chart.notes.last().semitone, at + gap))
    assertEquals(1, run.extra)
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
    // The count-in is for getting ready. It is over as soon as the first note has been played.
    assertEquals(1, quick.countdown(at))
    for (note in song.notes) {
      assertTrue(quick.press(60 + note.semitone, at)!!.rightKey)
      assertEquals(0, quick.countdown(at))
      at += quick.timeFor(note.length) / 2
      quick.hold(at - 1)
    }
    assertEquals(song.notes.size to 0, quick.matched to quick.extra)
    assertTrue(quick.end < quick.firstBeat + quick.timeFor(song.eighths) * 3 / 4)
    // None of those notes was waited for: every one of them is in time, and the song is played for all three stars.
    assertEquals(song.notes.size to 3, quick.close to quick.stars)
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

  @Test fun ribbonsKeepScoredDurationsAndFollowAnEarlyStep() {
    for (chart in SongChart.library) for (pace in SongPace.values()) {
      val run = SongRun(chart, 60, pace.bpm(chart), 0, pace.waits)
      for ((i, note) in chart.notes.withIndex()) {
        assertEquals(run.due[i], run.ribbonStart(i))
        val expectedLength = run.timeFor(note.eighth + note.length) - run.timeFor(note.eighth)
        // Independent rounded timestamps can differ by 1 ms at a beat boundary.
        assertTrue("${chart.title} note $i", kotlin.math.abs(expectedLength - (run.ribbonEnd(i) - run.due[i])) <= 1)
      }
    }
    val chart = SongChart.library.first()
    val step = SongRun(chart, 60, 75, 0, true)
    val early = step.firstBeat - step.timeFor(2)
    step.press(64, early)
    assertEquals(early, step.ribbonStart(0))
    assertEquals(step.due[1], step.ribbonEnd(0))
    val timed = SongRun(chart, 60, 100, 0)
    timed.press(64, timed.firstBeat - 90)
    assertEquals(timed.firstBeat - 90, timed.ribbonStart(0))
    assertEquals(timed.due[1], timed.ribbonEnd(0))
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
    for (chart in SongChart.library) {
      if (chart.twoHands) {
        val firstLeft = chart.notes.indexOfFirst { it.hand == NoteHand.LEFT }
        val firstRight = chart.notes.indexOfFirst { it.hand == NoteHand.RIGHT }
        assertTrue(chart.title, chart.finger(firstLeft, false) in 1..5 && chart.finger(firstRight, true) in 1..5)
        for (i in chart.notes.indices) {
          val expected = chart.fiveFinger || i == firstLeft || i == firstRight
          assertEquals("${chart.title} note $i", expected, chart.finger(i, true) != null)
        }
      } else {
        assertTrue(chart.title, chart.finger(0, true) in 1..5 && chart.finger(0, false) in 1..5)
        for (i in 1 until chart.notes.size) assertEquals(chart.title, chart.fiveFinger, chart.finger(i, true) != null)
      }
    }
  }

  @Test fun aSongIsCutIntoPartsOfFourBarsThatEachBeginAtTheirOwnBeginning() {
    // Four bars are one phrase: there is nothing to cut.
    assertTrue(song("Hot Cross Buns").parts.isEmpty())
    val ode = song("Ode to Joy")
    assertNull(ode.whole)
    assertEquals(1..8, ode.bars)
    val (first, second) = ode.parts
    assertEquals(2, ode.parts.size)
    assertSame(ode, first.whole)
    assertEquals(listOf(0, 1), ode.parts.map { it.part })
    assertEquals(listOf(1..4, 5..8), ode.parts.map { it.bars })
    assertEquals(32 to 32, first.eighths to second.eighths)
    assertEquals(15 to 15, first.notes.size to second.notes.size)
    assertEquals(ode.title to ode.bpm, second.title to second.bpm)
    // The second part is the song's second half, counted from where it begins. A part has no parts of its own.
    assertEquals(ode.notes.drop(15).map { SongNote(it.semitone, it.eighth - 32, it.length) }, second.notes)
    assertTrue(first.parts.isEmpty())
    assertEquals(3, song("Ah, vous dirai-je, maman").parts.size)
    // Eleven bars of three with an upbeat, cut four bars on from it, and the three bars left over are the last part.
    val satie = song("Gymnopédie No. 1")
    assertEquals(listOf(1..4, 5..8, 9..11), satie.parts.map { it.bars })
    assertEquals(satie.notes.first(), satie.parts[0].notes.first())
    // The note held over the end of the first part and the rest after it are not the second part's to
    // sit through: it begins at its first note, the same upbeat of two notes that the song begins with.
    // The third begins on its bar line, with no upbeat, since the note before it is held up to there.
    assertEquals(listOf(24, 18, 14), satie.parts.map { it.eighths })
    assertEquals(listOf(4, 4, 0), satie.parts.map { it.pickup })
    assertEquals(listOf(9 to 0, 12 to 2), satie.parts[1].notes.take(2).map { it.semitone to it.eighth })
    // A song that is silent for a whole phrase has no part there to practise: it is played whole.
    val phrase = "C D E F | C D E F | C D E F | C D E F"
    assertEquals(2, SongChart("two-phrases", "Two phrases", "Test", 100, "$phrase | $phrase").parts.size)
    assertTrue(SongChart("a-long-rest", "A long rest", "Test", 100, "$phrase | R8 | R8 | R8 | R8 | $phrase").parts.isEmpty())
    // One bar left over is not a part: it belongs to the phrase before it.
    assertEquals(listOf(1..4, 5..9), song("Canon in D").parts.map { it.bars })
    for (chart in SongChart.library) {
      val parts = chart.parts
      if (parts.isEmpty()) {
        assertTrue(chart.title, chart.eighths < 6 * chart.barUnits)
        continue
      }
      // Every note of the song is in one part and only one, in order.
      assertEquals(chart.title, chart.notes.map { it.semitone }, parts.flatMap { part -> part.notes.map { it.semitone } })
      assertEquals(chart.title, chart.bars.last, parts.last().bars.last)
      val bar = chart.barUnits
      var note = 0
      for (part in parts) {
        // It begins at its first note, with nothing to sit through, and is no longer than its four bars
        // (or the few more that end the song).
        assertEquals(chart.title, 0, part.notes.first().eighth)
        assertTrue(chart.title, part.notes.all { it.eighth + it.length <= part.eighths })
        assertTrue(chart.title, part.eighths <= (part.bars.last - part.bars.first + 1) * bar)
        assertTrue(chart.title, part.pickup in 0 until bar)
        // Every note is where it was against the bar lines, and as far after the one before it.
        val shift = chart.notes[note].eighth
        for (played in part.notes) {
          val written = chart.notes[note++]
          assertEquals(chart.title, written.eighth - shift, played.eighth)
          assertEquals(chart.title, (written.eighth - chart.pickup).mod(bar), (played.eighth - part.pickup).mod(bar))
          assertTrue(chart.title, played.length <= written.length)
        }
        assertTrue(chart.title, part.lanes.all { it in chart.lanes })
        // It is played like any song: counted in, and over at its own end.
        val run = SongRun(part, 60, SongPace.PRACTICE.bpm(part), 0)
        assertEquals(chart.title, run.firstBeat + run.straightTimeFor(part.eighths), run.end)
        assertEquals(chart.title, part.notes.size, run.due.size)
      }
    }
    // The fingers of a melody one hand plays without moving are the same in its parts.
    assertEquals(ode.finger(15, true) to ode.finger(15, false), second.finger(0, true) to second.finger(0, false))
    // Where the hand moves along the way, only the song's first note has a finger: a part that begins
    // further in has none, even one that happens to keep to five keys itself.
    val twinkle = song("Ah, vous dirai-je, maman")
    assertEquals(1, twinkle.parts[0].finger(0, true))
    assertTrue(twinkle.parts[1].lanes.all { it in listOf(0, 2, 4, 5, 7) })
    assertNull(twinkle.parts[1].finger(0, true))
    assertTrue(twinkle.parts.all { part -> (1 until part.notes.size).all { part.finger(it, true) == null } })
  }

  @Test fun practiceGoesAtTheShareOfTheTempoThatIsChosen() {
    val ode = song("Ode to Joy")
    assertEquals(listOf(48, 57, 72, 86), SongPace.PRACTICE_SPEEDS.map { SongPace.PRACTICE.bpm(ode, it) })
    assertEquals(48, SongPace.STEP.bpm(ode, 50))
    assertEquals(96, SongPace.FULL.bpm(ode, 50))
    assertTrue(SongPace.PRACTICE_SPEED in SongPace.PRACTICE_SPEEDS)
  }

  @Test fun anExpiryBetweenTheKeyAndItsCallbackDoesNotCostAStreak() {
    val chart = song("Ode to Joy")
    for (delayed in listOf(emptySet(), setOf(2), setOf(2, 9, 19))) {
      val run = SongRun(chart, 60, 96, 0)
      val milestones = mutableListOf<Int>()
      for ((i, note) in chart.notes.withIndex()) {
        val expired = run.due[i] + run.reach + 1
        if (i in delayed) assertTrue(run.expire(expired))
        assertEquals(SongRun.Mark.PERFECT, run.press(60 + note.semitone, run.due[i]))
        assertFalse(run.expire(expired))
        if (run.streak % 10 == 0) milestones += i + 1
      }
      assertEquals(listOf(10, 20, 30), milestones)
      assertEquals(listOf(30, 30, 30, 3), listOf(run.matched, run.perfect, run.longest, run.stars))
    }
  }

  @Test fun aRecoveredGapJoinsOnlyUnbrokenStretches() {
    val chart = song("Ode to Joy")
    val run = SongRun(chart, 60, 96, 0)
    fun play(i: Int) = run.press(60 + chart.notes[i].semitone, run.due[i])
    play(0)
    play(1) // Two separate Es.
    assertTrue(run.expire(run.due[2] + run.reach + 1))
    play(3)
    assertEquals(1, run.streak)
    play(2)
    assertEquals(4, run.streak)
    assertEquals(SongRun.Mark.WRONG, play(2)) // Same F cannot count twice.
    play(4)
    assertEquals(1, run.streak)
    assertTrue(run.expire(run.due[5] + run.reach + 1))
    play(6)
    assertEquals(1, run.streak)
    assertEquals(4, run.longest)
  }

  @Test fun aRunOfRightKeysEndsAtAWrongKeyOrAMissAndTheStarsAreForPlayingItAllInTime() {
    val buns = song("Hot Cross Buns")
    fun key(i: Int) = 60 + buns.notes[i].semitone
    val run = SongRun(buns, 60, 100, 0)
    assertEquals(0, run.stars)
    for (i in 0 until 5) run.press(key(i), run.due[i])
    assertEquals(5 to 5, run.streak to run.longest)
    // A wrong key ends the run, and the longest there has been stands.
    assertEquals(SongRun.Mark.WRONG, run.press(66, run.due[4] + 10))
    assertEquals(0 to 5, run.streak to run.longest)
    // Slightly late is still in time, though not on time.
    assertEquals(SongRun.Mark.LATE, run.press(key(5), run.due[5] + 100))
    assertEquals(listOf(1, 6, 5), listOf(run.streak, run.close, run.perfect))
    // A note that goes by unplayed ends the run too.
    assertTrue(run.expire(run.due[6] + run.reach + 1))
    assertEquals(0, run.streak)
    for (i in 7..16) run.press(key(i), run.due[i])
    assertEquals(10 to 10, run.streak to run.longest)
    // Sixteen of seventeen, in time: two stars. The third is for all of it.
    assertEquals(16 to 16, run.matched to run.close)
    assertEquals(2, run.stars)

    // Mary Had a Little Lamb: twenty-six notes, none so close to the next on the same key that a late one could be taken for it.
    val mary = song("Mary Had a Little Lamb")
    /** Played through with so many wrong keys first, the last so many notes a fifth of a second late and so many left out. */
    fun played(wrong: Int = 0, late: Int = 0, left: Int = 0, waits: Boolean = false) = SongRun(mary, 60, 104, 0, waits).also {
      repeat(wrong) { _ -> it.press(66, it.firstBeat - 10) }
      for (i in 0 until 26 - left) {
        val off = if (i >= 26 - late) 200 else 0
        // A song that waits has stood still for a note that is late: it is played where it waits.
        if (waits) it.hold(it.due[i] + off)
        it.press(60 + mary.notes[i].semitone, it.due[i] + if (waits) 0 else off)
      }
    }
    assertEquals(3, played().stars)
    // Right keys well off the beat are played, and not in time. Four fifths of the song in time are enough.
    assertEquals(listOf(26, 21, 3), played(late = 5).let { listOf(it.matched, it.close, it.stars) })
    assertEquals(listOf(26, 20, 2), played(late = 6).let { listOf(it.matched, it.close, it.stars) })
    assertEquals(2, played(late = 13).stars)
    assertEquals(1, played(late = 14).stars)
    // A wrong key in every ten notes is forgiven, and no more.
    assertEquals(0 to 3, played(wrong = 2).let { it.matched - 26 to it.stars })
    assertEquals(2, played(wrong = 3).stars)
    // All of it, give or take a note. Most of it played is one star, whatever the timing; less is none.
    assertEquals(3, played(left = 1).stars)
    assertEquals(2, played(left = 2).stars)
    assertEquals(2, played(left = 3).stars)
    assertEquals(1, played(left = 4).stars)
    assertEquals(1, played(left = 10, late = 16).stars)
    assertEquals(0, played(left = 11).stars)
    // A song that waits is always played through: one star for that, and the others for playing it in time.
    assertEquals(listOf(26, 0, 1), played(late = 26, waits = true).let { listOf(it.matched, it.close, it.stars) })
    assertEquals(3, played(waits = true).stars)
  }

  @Test fun whichWayThePlayerLeansIsTheMiddleOfHowFarOffTheRightKeysWere() {
    val buns = song("Hot Cross Buns")
    val run = SongRun(buns, 60, 100, 0)
    for (i in 0 until 5) run.press(60 + buns.notes[i].semitone, run.due[i] + 90)
    // Five right keys are too few to say.
    assertNull(run.bias)
    assertNull(run.spread)
    run.press(60 + buns.notes[5].semitone, run.due[5] + 120)
    assertEquals(90L, run.bias)
    assertEquals(0L, run.spread)
    // Early is negative. One stray note does not move the middle.
    val early = SongRun(buns, 60, 100, 0)
    for (i in 0 until 8) early.press(60 + buns.notes[i].semitone, early.due[i] - if (i == 3) 10 else 80 + i)
    assertTrue(early.bias!! in -85L..-80L)
    assertTrue(early.spread!! <= 4L)
    assertTrue(SongRun.BIAS_MS > SongRun.PERFECT_MS && SongRun.BIAS_MS < SongRun.WINDOW)
  }

  @Test fun twoHandChordsScoreInEitherOrderAndKeepSustainedRibbons() {
    val ode = song("Ode to Joy (Two Hands)")
    assertTrue(ode.twoHands)
    assertTrue(ode.fiveFinger)
    assertEquals(listOf(0, 1), SongRun(ode, 48, 88, 0).upcomingGroup())
    // Bar 1 starts simultaneously on LH C3 (semitone 0, length 4) and RH E4 (semitone 16, length 2),
    // followed by RH E4 at eighth 2 while LH C3 is still held.
    val run = SongRun(ode, 48, 88, 0)
    assertEquals(run.due[0] + run.timeFor(4), run.ribbonEnd(0))
    assertEquals(run.due[1] + run.timeFor(2), run.ribbonEnd(1))
    // Right hand lands 10 ms before left hand on the opening chord: both score PERFECT and build the streak.
    assertEquals(SongRun.Mark.PERFECT, run.press(48 + 16, run.due[1] - 10))
    assertEquals(listOf(0), run.upcomingGroup())
    assertEquals(SongRun.Mark.PERFECT, run.press(48 + 0, run.due[0] + 5))
    assertEquals(2 to 2, run.matched to run.streak)
    assertEquals(listOf(2), run.upcomingGroup())
    // Play the rest of the chart cleanly, alternating hand order on simultaneous chords.
    var i = 2
    while (i < ode.notes.size) {
      val group = run.upcomingGroup()
      val ordered = if (i % 4 == 0) group.reversed() else group
      for (idx in ordered) {
        assertEquals(SongRun.Mark.PERFECT, run.press(48 + ode.notes[idx].semitone, run.due[idx]))
      }
      i += group.size
    }
    assertEquals(ode.notes.size, run.matched)
    assertEquals(ode.notes.size, run.longest)
    assertEquals(0, run.extra)
    assertEquals(3, run.stars)
  }

  @Test fun twoHandStepByStepWaitsForBothHandsInEitherOrder() {
    val ode = song("Ode to Joy (Two Hands)")
    val run = SongRun(ode, 48, 88, 0, waits = true)
    val start = run.due[0]
    val nextGap = run.due[2] - start
    // Wait two seconds at the opening chord (LH C3 + RH E4).
    assertTrue(run.hold(start + 2000))
    assertTrue(run.waiting)
    // Right hand plays first: accepted as WAITED, but the chord is still waiting for the left hand.
    assertEquals(SongRun.Mark.WAITED, run.press(48 + 16, start + 2010))
    assertEquals(listOf(0), run.upcomingGroup())
    assertTrue(run.hold(start + 2030))
    // Pressing right hand again while left hand is still missing is wrong.
    assertEquals(SongRun.Mark.WRONG, run.press(48 + 16, start + 2035))
    // Now left hand plays: finishes the chord and resumes the rhythm.
    assertEquals(SongRun.Mark.WAITED, run.press(48 + 0, start + 2040))
    assertFalse(run.waiting)
    assertEquals(listOf(2), run.upcomingGroup())
    assertEquals(start + 2040 + nextGap, run.due[2])

    // Early chord strike: play the second beat's note, then strike the third-beat chord (LH G3 + RH F4) well ahead.
    assertEquals(SongRun.Mark.PERFECT, run.press(48 + ode.notes[2].semitone, run.due[2]))
    val chordGroup = run.upcomingGroup()
    assertEquals(2, chordGroup.size)
    val earlyAt = run.due[chordGroup[0]] - 800
    val followingGap = run.due[chordGroup.last() + 1] - run.due[chordGroup[0]]
    // Right hand lands early first, pulling its partner and the rest of the score forward; left hand follows 15 ms later.
    assertEquals(SongRun.Mark.WAITED, run.press(48 + ode.notes[chordGroup[1]].semitone, earlyAt))
    assertEquals(SongRun.Mark.PERFECT, run.press(48 + ode.notes[chordGroup[0]].semitone, earlyAt + 15))
    assertFalse(run.waiting)
    assertEquals(earlyAt + followingGap, run.due[chordGroup.last() + 1])
  }

  @Test fun twoHandChartValidationRejectsMismatchedBarsAndOutOfRangeKeys() {
    assertThrows(IllegalArgumentException::class.java) {
      SongChart("bad-len", "Bad Length", "Test", 90, "C4 G4", "E E F G | G F E D").notes
    }
    assertThrows(IllegalArgumentException::class.java) {
      SongChart("bad-range", "Bad Range", "Test", 90, "C4 C+4", "E E F G").notes
    }
    assertThrows(IllegalArgumentException::class.java) {
      SongChart("one-silent", "Silent Left", "Test", 90, "R8", "E E F G").notes
    }
  }

  @Test fun aChordRingsOnAsWithThePedalAndTheLastNotesDieAway() {
    // A broken chord, another one in the middle of the bar, and the bar after it.
    val song = SongChart("broken", "Broken", "Test", 60, "C1 G1 E1 G1 F1 A1 F1 A1 | E8", "R8 | C8")
    val left = song.notes.filter { it.hand == NoteHand.LEFT }
    fun rings(tempo: Int) = left.map { song.rings(it, tempo) }
    assertEquals("until the same key comes again, the chord changes or the bar is over",
      listOf(2000, 1000, 1000, 500, 1000, 1000, 1000, 500, 4000 + SongChart.DIES_AWAY_MS), rings(60))
    assertEquals("at twice the speed", listOf(1000, 500, 500, 250, 500, 500, 500, 250, 2000 + SongChart.DIES_AWAY_MS), rings(120))
    // For a player of one hand the app plays the other as in the whole song.
    val alone = song.forPlayer(NoteHand.RIGHT)
    assertEquals(rings(60), alone.accompaniment.map { alone.rings(it) })
  }

  @Test fun aScaleDoesNotBlur() {
    val scale = SongChart("scale", "Scale", "Test", 60, "C1 D1 E1 F1 G1 A1 B1 C+1 | C8")
    assertEquals(List(8) { 500 }, scale.notes.dropLast(1).map { scale.rings(it) })
    val swung = SongChart("swung", "Swung", "Test", 60, "C1 D1 E2 F4", swing = 1f / 3f)
    assertEquals(listOf(667, 333, 1000, 2000 + SongChart.DIES_AWAY_MS), swung.notes.map { swung.rings(it) })
    // An upbeat belongs to the bar before.
    val upbeat = SongChart("upbeat", "Upbeat", "Test", 60, "G2 | C2 E2 G2 E2 | C6", pickup = 2)
    assertEquals(listOf(1000, 4000, 2000, 2000, 1000, 3000 + SongChart.DIES_AWAY_MS), upbeat.notes.map { upbeat.rings(it) })
  }

  @Test fun noSongBlursAndNoneNeedsMoreNotesThanThereAre() {
    for (song in SongChart.library) {
      val until = song.notes.associateWith { song.timeFor(it.eighth) + song.rings(it) }
      for ((note, end) in until) {
        val written = song.timeFor(note.eighth + note.length)
        assertTrue("${song.id} $note is cut short", end >= written)
        assertTrue("${song.id} $note goes on for more than a bar", end <= written + song.straightTimeFor(song.barUnits) + SongChart.DIES_AWAY_MS)
        val beside = song.notes.filter { it.eighth >= note.eighth + note.length && it.semitone - note.semitone in -2..2 }
        assertTrue("${song.id} $note is still there", beside.none { song.timeFor(it.eighth) < end })
      }
      val most = until.keys.maxOf { now -> until.count { (note, end) -> song.timeFor(now.eighth) in song.timeFor(note.eighth) until end } }
      assertTrue("${song.id}: $most at once", most <= Synth.VOICES / 2)
    }
  }

  @Test fun whatTheAppPlaysLeansOnTheBar() {
    val song = SongChart("lean", "Lean", "Test", 60, "C8 | G8", "E1 F1 G2 A4 | C8")
    val (left, right) = song.notes.partition { it.hand == NoteHand.LEFT }
    // The first of a bar, what falls between two beats, two other beats, and the first of the next bar.
    val (one, off, two, three, next) = right.map { song.force(it) }
    assertTrue(one > two && two > off)
    assertEquals(two, three)
    assertEquals(one, next)
    assertTrue("the left hand stays under the tune", left.all { song.force(it) < off })
    // An upbeat is not the first of its bar.
    val upbeat = SongChart("upbeat", "Upbeat", "Test", 60, "G2 | C4 E4 | G6", pickup = 2)
    assertEquals(listOf(two, one, two, one), upbeat.notes.map { upbeat.force(it) })
  }

  @Test fun withinHandChordsParseScoreInAnyOrderKeepRibbonsAndPlayAllPartnerNotes() {
    val chart = SongChart(
      id = "chord-study",
      title = "Chord Study",
      composer = "Test",
      bpm = 80,
      leftBars = "A2 (C# E G#)4 | E2 (G# B D#)4",
      rightBars = "R2 G#2 B2 | A2 G#2 D#2",
      meter = SongMeter.WALTZ,
      leftOpening = 5,
      rightOpening = 2,
    )
    assertTrue(chart.hasWithinHandChords)
    assertFalse(chart.fiveFinger)
    // At tick 2, left hand holds a three-note chord (C#, E, G#) alongside right hand G#4.
    val beat2 = chart.notes.filter { it.eighth == 2 }
    assertEquals(listOf(1, 4, 8, 20), beat2.map { it.semitone })
    assertEquals(listOf(4, 4, 4, 2), beat2.map { it.length })

    // In Step mode, all notes in the chord can land in any order and none collapse each other's ribbon.
    val step = SongRun(chart, 48, 80, 0, waits = true)
    assertEquals(SongRun.Mark.PERFECT, step.press(48 + 9, step.due[0]))
    val chordGroup = step.upcomingGroup()
    assertEquals(4, chordGroup.size)
    for (idx in chordGroup) {
      val expectedLen = step.timeFor(chart.notes[idx].eighth + chart.notes[idx].length) - step.timeFor(chart.notes[idx].eighth)
      assertEquals(expectedLen, step.ribbonEnd(idx) - step.due[idx])
    }
    val t = step.due[chordGroup.first()]
    // Press top-down out of score order; step stays on the group until the final chord tone lands.
    assertEquals(SongRun.Mark.PERFECT, step.press(48 + 20, t))
    assertEquals(SongRun.Mark.PERFECT, step.press(48 + 8, t + 5))
    assertEquals(SongRun.Mark.PERFECT, step.press(48 + 1, t + 10))
    assertEquals(1, step.upcomingGroup().size)
    assertEquals(SongRun.Mark.PERFECT, step.press(48 + 4, t + 15))
    assertEquals(4, step.chart.notes[step.upcomingGroup().first()].eighth)

    // In Play-Along (right hand played), the studio sounds all three left-hand chord tones simultaneously.
    val rightOnly = chart.forPlayer(NoteHand.RIGHT)
    val playAlong = SongRun(rightOnly, 48, 80, 0, waits = false)
    assertEquals(listOf(48 + 9), playAlong.partnerMidis(playAlong.firstBeat))
    assertEquals(listOf(48 + 1, 48 + 4, 48 + 8), playAlong.partnerMidis(playAlong.firstBeat + playAlong.timeFor(2)))
    assertTrue(playAlong.partnerMidis(playAlong.firstBeat + playAlong.timeFor(2)).isEmpty())

    // Malformed chord tokens are rejected cleanly.
    assertThrows(IllegalArgumentException::class.java) { SongChart("empty-chord", "Empty", "Test", 90, "()4 C4").notes }
    assertThrows(IllegalArgumentException::class.java) { SongChart("single-chord", "Single", "Test", 90, "(C)4 C4").notes }
    assertThrows(IllegalArgumentException::class.java) { SongChart("dup-chord", "Dup", "Test", 90, "(C C)4 C4").notes }
    assertThrows(IllegalArgumentException::class.java) { SongChart("open-chord", "Open", "Test", 90, "(C E4 G4").notes }
  }

  @Test fun sixteenthSubdivisionSwingAndTwoOctaveSingleLineWorkEndToEnd() {
    // Triplet swing (1/3) at 120 BPM (500 ms per beat): downbeats stay at 0 and 500 ms, off-beat eighth lands at 333 ms.
    val swung = SongChart("swung-test", "Swung", "Test", 120, "C1 D1 E1 F1 G4", swing = 1f / 3f)
    val swungRun = SongRun(swung, 60, 120, 0)
    assertEquals(0L, swungRun.due[0] - swungRun.firstBeat)
    assertEquals(333L, swungRun.due[1] - swungRun.firstBeat)
    assertEquals(500L, swungRun.due[2] - swungRun.firstBeat)
    assertEquals(833L, swungRun.due[3] - swungRun.firstBeat)
    assertEquals(1000L, swungRun.due[4] - swungRun.firstBeat)
    assertEquals(2000L, swungRun.end - swungRun.firstBeat)

    // 16th-note two-octave single-line chart (subdivision = 2, twoOctaves = true).
    val wide = song("Rondo alla turca (Two Octaves)")
    assertFalse(wide.twoHands)
    assertTrue(wide.twoOctaves)
    assertTrue(wide.spanTwoOctaves)
    assertEquals(2, wide.subdivision)
    assertEquals(4, wide.beatUnits)
    assertEquals(16, wide.barUnits)
    assertTrue("two-octave melody must reach upper octave", wide.lanes.any { it >= 14 })
    assertTrue("two-octave melody must reach lower octave", wide.lanes.any { it < 12 })
    val wideRun = SongRun(wide, 48, 120, 0)
    // At 120 BPM with subdivision = 2, one 16th note is 125 ms.
    assertEquals(125L, wideRun.due[1] - wideRun.due[0])
    assertEquals(500L, wideRun.straightTimeFor(wide.beatUnits))
    val beats = mutableListOf<Pair<Long, Boolean>>()
    wideRun.beatsAhead(wideRun.firstBeat, SongTraffic.travelMs(wideRun)) { remaining, isBar -> beats += remaining to isBar }
    assertTrue(beats.any { it.second })
  }
}
