package com.pianoreflex.trainer

import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

/** The way a note takes from the hub to its key, and where the hit line lies on the keys. */
class SongLaneTest {
  private val pitch = KeyboardSpan.FULL_SIZE_PITCH
  private val forward = Vector3(0f, 0f, 1f)

  private fun near(expected: Vector3, actual: Vector3, within: Float = .0002f) =
    assertTrue("expected $expected but was $actual", (expected - actual).length <= within)

  @Test fun beatLinesStayWithUpcomingNotesThroughPausesAndEarlySteps() {
    val chart = SongChart.library.single { it.title == "Ode to Joy" }
    for (delay in listOf(-300L, 0L, 300L, 21_000L)) {
      val run = SongRun(chart, 60, 96, 0, waits = true)
      run.press(64, run.due[0])
      val now = run.due[1] + delay
      run.hold(now)
      run.press(64, now)
      val lines = mutableListOf<Pair<Long, Boolean>>()
      run.visibleBeats(now) { ms, bar -> lines.add(ms to bar) }
      assertTrue("F after $delay ms", (run.due[2] - now to false) in lines)
      assertEquals(625L, run.due[2] - now)
    }
  }

  @Test fun visibleLinesMatchTheScoreAcrossMetersPickupsAndPartBoundaries() {
    for (chart in SongChart.library.flatMap { listOf(it) + it.parts }) {
      val run = SongRun(chart, 60, chart.bpm, 0)
      for (at in run.due + run.end) {
        val expected = mutableListOf<Pair<Long, Boolean>>()
        for (e in 0..chart.eighths) {
          val offset = e - chart.pickup
          if (offset % chart.beatUnits != 0) continue
          val remaining = run.firstBeat + run.straightTimeFor(e) - at
          if (remaining in 0..run.approachMs) expected.add(remaining to (offset % chart.barUnits == 0))
        }
        val actual = mutableListOf<Pair<Long, Boolean>>()
        run.visibleBeats(at) { ms, bar -> actual.add(ms to bar) }
        assertEquals(chart.title, expected, actual)
      }
    }
  }

  @Test fun everyNoteLeavesTheHubAndComesDownOnTheHitLineOfItsOwnKey() {
    val gate = SongPlacement.GATE
    val hub = SongLane.hub(0f, gate)
    // The hub floats over the middle of the keys a melody uses, C to A, behind the hit line and above it.
    near(Vector3(2.25f * pitch, .100f, -(gate + .165f)), hub)
    for (white in 0..5) {
      val lane = SongLane(white.toFloat(), 0f, gate, .012f)
      // Level with the tops of the black keys, which is what the far end of a key is seen among.
      near(Vector3(white * pitch, .012f, -gate), lane.landing)
      near(hub, lane.at(1f).translation)
      near(lane.landing, lane.at(0f).translation)
      // The string as it is drawn, a chord's length away along -Z, reaches the hub once turned and scaled for this key.
      near(hub, lane.landing + lane.turn * Vector3(0f, 0f, -SongLane.CHORD * lane.scale))
      near((lane.landing - hub) * (1f / lane.length), lane.turn * forward)
      // Half way it is over the middle of the chord by the height of the arch, as the string is.
      val middle = lane.at(.5f).translation
      val under = (hub + lane.landing) * .5f
      assertEquals(SongLane.ARCH * lane.scale, (middle - under).length, .0002f)
      assertTrue(middle.y > under.y)
      // Nose first all the way: up out of the hub, and down towards the key.
      for (p in listOf(.95f, .75f, .5f, .3f, .2f)) {
        val ahead = lane.at(p - .005f).translation - lane.at(p + .005f).translation
        near(ahead * (1f / ahead.length), lane.at(p).rotation * forward, .01f)
      }
      assertTrue((lane.at(.97f).rotation * forward).y > (lane.turn * forward).y)
      assertTrue((lane.at(.2f).rotation * forward).y < (lane.turn * forward).y)
      // Over the last of the way it comes round to its key, and lands square on it whichever side of the hub the key is.
      val settling = lane.at(SongLane.SETTLE / 2).rotation * forward
      assertTrue(abs(settling.x) < abs((lane.turn * forward).x) + .0001f)
      assertEquals(Quaternion.Identity, lane.at(0f).rotation)
      near(forward, lane.at(.0001f).rotation * forward, .001f)
    }
    // The keys to the left of the hub are come at from the right, and the other way about.
    assertTrue((SongLane(0f, 0f, gate, .012f).turn * forward).x < 0f)
    assertTrue((SongLane(5f, 0f, gate, .012f).turn * forward).x > 0f)
  }

  @Test fun aLateNoteSlidesDownItsKeyTowardsThePlayerAndStaysSquareToIt() {
    val lane = SongLane(4f, 0f, SongPlacement.GATE, .012f)
    // An eighth late at most, of five eighths of approach: as far as the rails of the pad go, and no further.
    val late = lane.at(-.2f)
    near(lane.landing + Vector3(0f, 0f, .033f), late.translation)
    assertEquals(Quaternion.Identity, late.rotation)
    assertEquals(lane.landing.x, lane.at(-.1f).translation.x, 0f)
    assertEquals(lane.landing.y, lane.at(-.1f).translation.y, 0f)
  }

  @Test fun theHubAndTheLandingPlacesFollowKeysThatSlopeAndAHitLineThatHasBeenMoved() {
    // A board that climbs two millimetres a key, with the hit line brought in to three centimetres.
    val lane = SongLane(5f, .002f, .030f, .012f)
    near(Vector3(5 * pitch, .022f, -.030f), lane.landing)
    near(Vector3(2.25f * pitch, .0045f + .100f, -.195f), SongLane.hub(.002f, .030f))
    near(SongLane.hub(.002f, .030f), lane.at(1f).translation)
  }

  @Test fun wheelStandsOverTheMiddleOfTheKeysWhereverTheSongStarts() {
    // Keys lined up from white 21 to 35: the middle is white 28, from whichever C a song is laid out.
    assertEquals(7f, SongPlacement.wheelWhite(21, 35, 21), 0f)
    assertEquals(0f, SongPlacement.wheelWhite(21, 35, 28), 0f)
    assertEquals(21 + SongPlacement.wheelWhite(21, 35, 21), 28 + SongPlacement.wheelWhite(21, 35, 28), 0f)
  }

  @Test fun notesFromTheSidesStartFarBackOnTheirOwnSideAndASwoopTurnsInLate() {
    val gate = SongPlacement.GATE
    val lifts = (0..7).map { Vector3(it * pitch, .012f, -gate) }
    val middle = (lifts.first().x + lifts.last().x) / 2f
    val hub = SongLane.hub(0f, gate)
    for (swoop in listOf(false, true)) {
      val sources = lifts.map { SongLane.fanSource(it, middle, 0f, gate, swoop) }
      // No one point: left keys from the left, right keys from the right, further out than the keys, in the order of the keys.
      assertTrue(sources.zipWithNext().all { (a, b) -> b.x > a.x + pitch })
      assertTrue(sources.first().x < lifts.first().x - .03f && sources.last().x > lifts.last().x + .03f)
      assertEquals("as far to one side as to the other", middle - sources.first().x, sources.last().x - middle, 1e-5f)
      // As high as the hub and far behind it.
      assertTrue(sources.all { it.y == hub.y && it.z < hub.z - .4f })
      // A key at the middle of the song's keys starts at the middle.
      assertEquals(middle, SongLane.fanSource(Vector3(middle, .002f, -gate), middle, 0f, gate, swoop).x, 1e-6f)
      // Two octaves of keys: never nearer the middle than the key, in order, and within what the glasses show.
      val wide = (0..14).map { SongLane.fanSource(Vector3(it * pitch, .002f, -gate), 7f * pitch, 0f, gate, swoop).x - 7f * pitch }
      assertTrue(wide.zipWithNext().all { (a, b) -> b >= a })
      for (i in wide.indices) assertTrue(abs(wide[i]) >= abs(i - 7) * pitch - 1e-5f && abs(wide[i]) <= SongLane.SWOOP_HALF)

      for (i in lifts.indices) {
        val lane = SongLane(lifts[i], 0f, gate, source = sources[i], swoop = swoop)
        near(sources[i], lane.at(1f).translation)
        near(lifts[i], lane.at(0f).translation)
        assertEquals("square on its key as it lands", Quaternion.Identity, lane.at(0f).rotation)
        // It never crosses to the other side of its key on the way, and always comes nearer.
        val side = Math.signum(sources[i].x - lifts[i].x)
        val way = (0..40).map { lane.at(1f - it / 40f).translation }
        assertTrue("key $i", way.all { (it.x - lifts[i].x) * side >= -1e-4f })
        assertTrue("key $i", way.zipWithNext().all { (a, b) -> b.z > a.z })
        // Seen from a seat, about 40 cm over the keys, it is over the top of the panel behind them for as long as it is beyond it.
        val panel = -(gate + SongLane.HUB_BACK + SongRunway.CUE_BACK)
        for (eyeBack in listOf(.20f, .35f, .50f)) for (at in way) if (at.z < panel) {
          val part = (eyeBack - panel) / (eyeBack - at.z)
          val top = .012f + SongRunway.CUE_UP + SongRunway.READOUT_WIDTH * SongReadout.H / SongReadout.W / 2f
          assertTrue("key $i at ${at.z}", .41f + (at.y - .41f) * part > top)
        }
      }
    }
  }

  @Test fun theTwoWaysFromTheSidesAreWellApart() {
    val gate = SongPlacement.GATE
    val middle = 3.5f * pitch
    fun lane(key: Int, swoop: Boolean): SongLane {
      val landing = Vector3(key * pitch, .012f, -gate)
      return SongLane(landing, 0f, gate, source = SongLane.fanSource(landing, middle, 0f, gate, swoop), swoop = swoop)
    }
    for (key in listOf(0, 1, 6, 7)) {
      val swoop = lane(key, true)
      val straight = lane(key, false)
      val apart = (0..20).maxOf { abs(swoop.at(it / 20f).translation.x - straight.at(it / 20f).translation.x) }
      assertTrue("key $key: $apart", apart > .07f)
      // Halfway there in time the swoop is still out wide, and by the last tenth it is all but over its key.
      val out = abs(swoop.at(1f).translation.x - key * pitch)
      assertTrue(abs(swoop.at(.5f).translation.x - key * pitch) > out * .45f)
      assertTrue(abs(swoop.at(.1f).translation.x - key * pitch) < out * .05f)
    }
  }
}
