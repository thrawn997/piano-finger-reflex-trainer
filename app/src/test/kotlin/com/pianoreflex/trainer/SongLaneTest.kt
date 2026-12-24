package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

/** Where the notes of a song are on their way over the water, and where they land. */
class SongLaneTest {
  private val pitch = KeyboardSpan.FULL_SIZE_PITCH
  private val reach = .79f
  private fun song(title: String) = SongChart.library.single { it.title == title }

  private fun near(expected: Vector3, actual: Vector3, within: Float = .0002f) =
    assertTrue("expected $expected but was $actual", (expected - actual).length <= within)

  /** A key's place on the road, as if the road lay on the keys: black keys a row further out. */
  private fun place(key: Int) = KeyShape.PIANO.tail(key) * pitch to if (KeyShape.isBlack(key)) SongPlacement.BLACK_BACK else 0f
  private fun lanes(chart: SongChart, way: SongWay) = SongLane.of(chart, way, reach, ::place) { .006f }

  @Test fun beatsStayWithTheNotesStillToComeThroughPausesAndEarlySteps() {
    val chart = song("Ode to Joy")
    for (delay in listOf(-300L, 0L, 300L, 21_000L)) {
      val run = SongRun(chart, 60, 96, 0, waits = true)
      run.press(64, run.due[0])
      val now = run.due[1] + delay
      run.hold(now)
      run.press(64, now)
      val beats = mutableListOf<Pair<Long, Boolean>>()
      run.beatsAhead(now, SongTraffic.travelMs(run)) { ms, bar -> beats.add(ms to bar) }
      assertTrue("F after $delay ms", (run.due[2] - now to false) in beats)
      assertEquals(625L, run.due[2] - now)
    }
  }

  @Test fun beatsMatchTheScoreAcrossMetersPickupsAndPartBoundaries() {
    for (chart in SongChart.library.flatMap { listOf(it) + it.parts }) {
      val run = SongRun(chart, 60, chart.bpm, 0)
      val ahead = SongTraffic.travelMs(run)
      for (at in run.due + run.end) {
        val expected = mutableListOf<Pair<Long, Boolean>>()
        for (e in 0..chart.eighths) {
          val offset = e - chart.pickup
          if (offset % chart.beatUnits != 0) continue
          val remaining = run.firstBeat + run.straightTimeFor(e) - at
          if (remaining in 0..ahead) expected.add(remaining to (offset % chart.barUnits == 0))
        }
        val actual = mutableListOf<Pair<Long, Boolean>>()
        run.beatsAhead(at, ahead) { ms, bar -> actual.add(ms to bar) }
        assertEquals(chart.title, expected, actual)
      }
    }
  }

  @Test fun everyWayEndsOnTheKeyAndNoTwoLanesOfASongEverCross() {
    for (chart in SongChart.library) for (way in SongWay.entries) {
      val lanes = lanes(chart, way)
      assertEquals(chart.lanes, lanes.map { it.semitone })
      for (lane in lanes) {
        val (x, up) = place(lane.semitone)
        assertEquals(chart.title, x, lane.at(up), 1e-6f)
        assertEquals("a late note stays on its key", x, lane.at(-SongTraffic.SLIDE), 1e-6f)
        assertEquals(up, lane.up, 0f)
        assertEquals(KeyShape.isBlack(lane.semitone), lane.black)
        assertEquals(chart.laneHand(lane.semitone) == NoteHand.LEFT, lane.left)
      }
      for (step in 0..40) {
        val across = lanes.map { it.at(reach * step / 40) }
        assertTrue("${chart.title} $way at $step", across.zipWithNext().all { (a, b) -> b > a + .002f })
      }
    }
  }

  @Test fun straightAheadStaysOnTheKeyAllTheWay() {
    for (lane in lanes(song("Greensleeves"), SongWay.AHEAD)) {
      assertTrue(lane.straight)
      for (step in 0..10) {
        assertEquals(lane.x, lane.at(reach * step / 10), 0f)
        assertEquals(0f, lane.lean(reach * step / 10), 0f)
      }
    }
  }

  @Test fun theTwoWaysFromTheSidesAreWellApart() {
    for (title in listOf("Ode to Joy", "Ode to Joy (Two Hands)", "Greensleeves")) {
      val fan = lanes(song(title), SongWay.FAN)
      val swoop = lanes(song(title), SongWay.SWOOP)
      // The outermost come in from as far to one side as to the other, and from well outside the keys.
      for (lanes in listOf(fan, swoop)) {
        val middle = (lanes.first().x + lanes.last().x) / 2
        assertEquals(title, middle - lanes.first().at(reach), lanes.last().at(reach) - middle, 1e-5f)
        assertTrue(title, lanes.last().at(reach) - middle > .28f)
      }
      for (i in listOf(0, fan.lastIndex)) {
        // One runs straight at its key the whole way. The other has turned in before the last of it, and comes down its own string.
        val straight = (0..20).map { fan[i].at(fan[i].up + (reach - fan[i].up) * it / 20) }
        val step = straight[1] - straight[0]
        assertTrue(title, straight.zipWithNext().all { (a, b) -> abs(b - a - step) < 1e-4f })
        val home = swoop[i].up + (reach - swoop[i].up) * SongLane.STRAIGHT
        assertEquals(title, swoop[i].x, swoop[i].at(home), 1e-6f)
        assertTrue(title, abs(fan[i].at(home) - fan[i].x) > .04f)
        // A note leans the way it is headed, and lands square on its key when it swoops.
        assertEquals(0f, swoop[i].lean(swoop[i].up + .01f), 1e-6f)
        assertTrue(title, swoop[i].lean(reach * .6f) * (swoop[i].at(reach) - swoop[i].x) > 0f)
      }
    }
  }

  @Test fun aSwoopComesFromTheSideOfTheHandThatPlaysIt() {
    val both = lanes(song("Ode to Joy (Two Hands)"), SongWay.SWOOP)
    val middle = (both.first().x + both.last().x) / 2
    for (lane in both) assertEquals(lane.left, lane.at(reach) < middle)
    // Nothing starts in the middle, where the two hands' notes would be hard to tell apart.
    assertTrue(both.all { abs(it.at(reach) - middle) >= SongLane.SWOOP_NEAR - 1e-5f })
    // For one hand the song parts in the middle, and the key there comes straight.
    val one = lanes(song("Ode to Joy"), SongWay.SWOOP)
    val centre = (one.first().x + one.last().x) / 2
    assertTrue(one.any { it.at(reach) < centre } && one.any { it.at(reach) > centre })
  }

  @Test fun whatIsDrawnOnTheRoadIsSeenOnTopOfTheKey() {
    // A keyboard measured a little higher to the right.
    val plane = RoadPlane(.15f, .080f, .012f, .01f)
    val eye = Vector3(.15f, .41f, .33f)
    near(Vector3(.15f, .0135f, -.080f), plane.point(0f, 0f))
    near(plane.point(.1f, .3f), plane.pose(.1f, .3f).translation)
    // It rises over the water, and to the right with the keys.
    assertTrue(plane.point(0f, .5f).y > plane.point(0f, 0f).y + .05f)
    assertTrue(plane.point(.2f, 0f).y > plane.point(-.2f, 0f).y)
    for (at in listOf(Vector3(.02f, .024f, -.100f), Vector3(.29f, .002f, -.080f), Vector3(.15f, 0f, -.080f))) {
      val (x, y) = plane.seen(at, eye)
      val drawn = plane.point(x, y)
      // In one line with the eye: they look to be in the same place.
      val line = (at - eye).toNormalized()
      assertTrue("$at", (drawn - eye).cross(line).length < 1e-4f)
    }
    // Something already on the road is drawn where it is.
    val (x, y) = plane.seen(plane.point(.07f, .2f), eye)
    assertEquals(.07f, x, 1e-5f)
    assertEquals(.2f, y, 1e-5f)
    // An eye that looks along the road does not throw it about.
    val key = Vector3(0f, .03f, -.1f)
    val (_, flat) = plane.seen(key, key - plane.turn * Vector3.Up * .4f)
    assertTrue("$flat", flat.isFinite() && abs(flat) < .1f)
  }

  @Test fun theWheelStandsOverTheMiddleOfTheKeysWhereverTheSongStarts() {
    // Keys lined up from white 21 to 35: the middle is white 28, from whichever C a song is laid out.
    assertEquals(7f, SongPlacement.wheelWhite(21, 35, 21), 0f)
    assertEquals(0f, SongPlacement.wheelWhite(21, 35, 28), 0f)
    assertEquals(21 + SongPlacement.wheelWhite(21, 35, 21), 28 + SongPlacement.wheelWhite(21, 35, 28), 0f)
  }

  private fun SongTraffic.all() = (0 until count).map { get(it) }

  @Test fun notesComeInTimeFromTheFarShoreToTheirKeys() {
    val chart = song("Ode to Joy")
    val run = SongRun(chart, 60, 96, 0)
    val traffic = SongTraffic()
    val travel = SongTraffic.travelMs(run)
    assertEquals("six beats at 96 to the minute", 3750L, travel)
    traffic.read(run, run.firstBeat, reach)
    val notes = traffic.all()
    assertEquals((0 until notes.size).toList(), notes.map { it.index })
    for (note in notes) {
      assertEquals((run.due[note.index] - run.firstBeat) / travel.toFloat() * reach, note.to, 1e-5f)
      assertTrue(note.to in 0f..reach)
      assertTrue("it is held for a while", note.end > note.to)
    }
    assertEquals(SongTraffic.State.NEXT, notes.first().state)
    assertTrue(notes.drop(1).all { it.state == SongTraffic.State.COMING })
    // The one after the last of these is still beyond the far shore.
    assertTrue(run.due[notes.last().index + 1] - run.firstBeat > travel)
  }

  @Test fun aNoteIsHeldForAsLongAsItIsWrittenAndAMissedOneSlidesAwayAndIsGone() {
    val chart = SongChart("held", "Held", "Test", 60, "C4 D4 | E8")
    val run = SongRun(chart, 60, 60, 0)
    val traffic = SongTraffic()
    fun first(at: Long): SongTraffic.Note? { run.expire(at); traffic.read(run, at, reach); return traffic.all().firstOrNull { it.index == 0 } }
    // Late, and still to be caught.
    val late = first(run.due[0] + 60)!!
    assertEquals(SongTraffic.State.NEXT, late.state)
    assertTrue("${late.to}", late.to < 0f && late.to >= -SongTraffic.SLIDE)
    run.press(60, run.due[0] + 80)
    val held = first(run.due[0] + 400)!!
    assertEquals(SongTraffic.State.HELD, held.state)
    assertEquals("on its key while it sounds", 0f, held.to, 0f)
    assertTrue(held.end > 0f)
    assertNull("its end has come", first(run.ribbonEnd(0) + 1))

    val missed = SongRun(chart, 60, 60, 0)
    fun left(at: Long): SongTraffic.Note? { missed.expire(at); traffic.read(missed, at, reach); return traffic.all().firstOrNull { it.index == 0 } }
    val gone = missed.due[0] + missed.reach
    val fading = left(gone + SongTraffic.FADE_MS.toLong() / 2)!!
    assertEquals(SongTraffic.State.MISSED, fading.state)
    assertEquals(.5f, fading.strength, .02f)
    assertNull(left(gone + SongTraffic.FADE_MS.toLong() + 1))
  }

  @Test fun theRoadNeverHasMoreOnItThanThereIsRoomFor() {
    val traffic = SongTraffic()
    for (chart in SongChart.library) {
      val run = SongRun(chart, 60, SongPace.FULL.bpm(chart), 0)
      for (at in run.due.filterIndexed { i, _ -> i % 5 == 0 }) {
        run.expire(at)
        traffic.read(run, at, reach)
        assertTrue(chart.title, traffic.count < SongTraffic.MOST)
      }
    }
  }
}
