package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View.MeasureSpec
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SpatialPointerComponent
import androidx.xr.scenecore.SpatialPointerIcon
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers.getField

/**
 * The road of a song as it is drawn over measured keys, with nothing round it. Keys are counted from the C the
 * song starts on, and nothing moves on it but the notes and what is left of the keys played.
 */
internal class DrawnRoad(context: Context, val chart: SongChart, way: SongWay = SongWay.AHEAD, waits: Boolean = false, private val perMetre: Float = 1500f) {
  private val pitch = KeyboardSpan.FULL_SIZE_PITCH
  private val middle = chart.lanes.map { KeyShape.PIANO.tail(it) }.let { (it.min() + it.max()) / 2 }
  private val width = if (way == SongWay.AHEAD) maxOf(.32f, (chart.lanes.maxOf { KeyShape.PIANO.tail(it) } - middle + 3) * 2 * pitch) else .72f
  val run = SongRun(chart, 48, chart.bpm, 10_000L, waits)
  val view = RoadView(context).apply {
    reach = REACH
    before = BEFORE
    rolled = 1f
    corners = { key ->
      // The front of a white key, and the top of a black one.
      val x = (KeyShape.PIANO.front(key) - middle) * pitch
      val half = if (KeyShape.isBlack(key)) .0047f else .0098f
      val (from, to) = if (KeyShape.isBlack(key)) -.039f to .007f else -.088f to -.044f
      floatArrayOf(x - half, from, x + half, from, x + half, to, x - half, to)
    }
  }
  val lanes = SongLane.of(chart, way, REACH, { (KeyShape.PIANO.tail(it) - middle) * pitch to if (KeyShape.isBlack(it)) SongPlacement.BLACK_BACK else 0f }) {
    if (KeyShape.isBlack(it)) .0056f else KeyShape.PIANO.tailWidth(it) * pitch / 2 - .0005f
  }

  init { view.lay(lanes, (lanes.last().x - lanes.first().x) / 2 + .024f) }

  fun lane(key: Int) = lanes.single { it.semitone == key }
  /** The middle of the front of a white key. */
  fun front(key: Int) = (KeyShape.PIANO.front(key) - middle) * pitch to -.070f

  /** It at the moment [at] of the run, [later] than that by the clock: what is left of a key played dies away while the song stands still. */
  fun draw(at: Long, later: Long = 0): Bitmap {
    view.tell(run, at + later, animate = false, at = at)
    val w = (width * perMetre).roundToInt()
    val h = ((REACH + BEFORE) * perMetre).roundToInt()
    view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    view.layout(0, 0, w, h)
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
  }

  /** The light that a patch of [picture] adds to the room, on the average: [half] metres to each side and [long] up and down of a place on the road. */
  fun light(picture: Bitmap, x: Float, y: Float, half: Float = .004f, long: Float = .004f): Int {
    var r = 0f
    var g = 0f
    var b = 0f
    var count = 0
    for (px in column(picture, x - half)..column(picture, x + half)) for (py in line(picture, y + long)..line(picture, y - long)) {
      if (px !in 0 until picture.width || py !in 0 until picture.height) continue
      val pixel = picture.getPixel(px, py)
      val much = Color.alpha(pixel) / 255f
      r += Color.red(pixel) * much
      g += Color.green(pixel) * much
      b += Color.blue(pixel) * much
      count++
    }
    return Color.rgb((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
  }

  fun column(picture: Bitmap, x: Float) = (picture.width / 2f + x * perMetre).roundToInt()
  fun line(picture: Bitmap, y: Float) = (picture.height - (y + BEFORE) * perMetre).roundToInt()

  companion object {
    const val REACH = .79f
    const val BEFORE = .094f
  }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SongRoadTest {
  private val context get() = RuntimeEnvironment.getApplication()
  private fun song(title: String) = SongChart.library.single { it.title == title }

  private fun hsv(color: Int) = FloatArray(3).also { Color.colorToHSV(color, it) }
  private fun bright(color: Int) = hsv(color)[2]
  private fun assertHue(what: String, expected: Int, actual: Int, least: Float = .35f) {
    val off = abs(hsv(expected)[0] - hsv(actual)[0]).let { minOf(it, 360 - it) }
    assertTrue("$what: ${Integer.toHexString(actual)} for ${Integer.toHexString(expected)}", off < 10f && bright(actual) >= least)
  }

  @Test fun moonlightChangesTheKeyColourWhenTheTripletsChangeHands() {
    val chart = song("Moonlight Sonata, 1st mvt (Two Hands)")
    val road = DrawnRoad(context, chart)
    val run = road.run
    val lane = road.lane(15)
    val hands = mutableSetOf<NoteHand>()
    for ((i, note) in chart.notes.withIndex()) {
      val time = run.due[i]
      road.view.tell(run, time, animate = false)
      val expected = RoadView.hue(note.hand == NoteHand.LEFT, lane.black)
      if (note.semitone == lane.semitone) assertEquals(expected, road.view.keyHue(lane))
      run.press(run.baseMidi + note.semitone, time)
      if (note.semitone == lane.semitone) {
        assertEquals(expected, road.view.keyHue(lane, struck = true))
        hands += note.hand
        if (hands.size == 2) break
      }
      run.expire(time)
    }
    assertEquals(setOf(NoteHand.LEFT, NoteHand.RIGHT), hands)
  }

  @Test fun eachNoteIsABrightStoneInItsHandsColourOnTheWayToItsKey() {
    for (way in SongWay.entries) {
      val road = DrawnRoad(context, song("Greensleeves (Two Hands)"), way)
      val now = road.run.due[0] - road.run.timeFor(3)
      val picture = road.draw(now)
      val travel = SongTraffic.travelMs(road.run)
      val seen = road.run.due.indices.filter { road.run.due[it] - now in 0..travel * 3 / 4 }
      assertTrue("$way: $seen", seen.size > 3)
      for (i in seen) {
        val lane = road.lane(road.chart.notes[i].semitone)
        val y = lane.up + (road.run.due[i] - now) / travel.toFloat() * DrawnRoad.REACH
        // Below its letter, which is dark.
        val under = RoadView.STONE * road.view.longer(y) * .76f
        assertHue("$way, note $i", RoadView.hue(lane), road.light(picture, lane.at(y - under), y - under, .003f, .0007f), .45f)
      }
    }
  }

  @Test fun theFarEndIsLostInTheMistAndRolledUpOnlyThePlacesOnTheKeysAreLeft() {
    val road = DrawnRoad(context, song("Für Elise"))
    val now = road.run.due[0] - 200
    val picture = road.draw(now)
    val edge = road.view.edgeAt(1f, .4f)
    assertHue("the edge", Look.EDGE, road.light(picture, edge, .4f, .0006f, .004f))
    assertEquals("the shore", 0f, bright(road.light(picture, 0f, DrawnRoad.REACH - .002f, .15f, .001f)), .02f)

    road.view.rolled = 0f
    road.view.tell(null, now, false)
    val places = road.draw(now)
    for (step in 1..14) assertEquals("nothing $step", 0f, bright(road.light(places, 0f, .05f * step, .15f, .02f)), .002f)
    for (lane in road.lanes) assertHue("the place on ${lane.semitone}", RoadView.hue(lane), road.light(places, lane.x + lane.half - .0003f, lane.up, .0003f, .005f), .3f)
  }

  @Test fun theKeyToPlayNextIsLitWholeAndAnotherOnePlayedIsRedBesideIt() {
    val road = DrawnRoad(context, song("Ode to Joy"))
    val (e, y) = road.front(4)
    val (d, _) = road.front(2)
    val now = road.run.due[0] - 900
    var picture = road.draw(now)
    assertHue("E", RoadView.hue(left = false, black = false), road.light(picture, e, y), .2f)
    assertEquals("D is not wanted", 0f, bright(road.light(picture, d, y)), .002f)
    val coming = bright(road.light(picture, e, y))

    road.view.played(2, road.lane(2).x, 0f, Look.CORAL, now, good = false, fine = false, force = .6f)
    picture = road.draw(now, 60)
    assertHue("the wrong key", Look.CORAL, road.light(picture, d, y), .5f)
    assertHue("still wanted", RoadView.hue(left = false, black = false), road.light(picture, e, y), .2f)
    picture = road.draw(now, RoadView.WRONG_MS)
    assertEquals("over", 0f, bright(road.light(picture, d, y)), .002f)

    // It is brighter as the note comes, and the light moves on once it has been played.
    picture = road.draw(road.run.due[0] - 40)
    assertTrue(bright(road.light(picture, e, y)) > coming * 1.3f)
    // The next note is on the same key, and the one after that on F.
    road.run.press(52, road.run.due[0])
    road.run.press(52, road.run.due[1])
    picture = road.draw(road.run.due[1] + 100)
    assertEquals("E has been played", 0f, bright(road.light(picture, e, y)), .002f)
    road.front(5).let { (f, at) -> assertHue("F", RoadView.hue(left = false, black = false), road.light(picture, f, at), .2f) }
  }

  @Test fun aKeyPlayedIsAnsweredWhereItIsAndThenItIsAsIfNothingHadBeen() {
    val road = DrawnRoad(context, song("Ode to Joy"))
    val now = road.run.due[0] - 700
    val still = road.draw(now)
    val lane = road.lane(7)
    fun added(picture: Bitmap, x: Float) = bright(road.light(picture, x, .030f, .010f, .012f)) - bright(road.light(still, x, .030f, .010f, .012f))
    val hard = run {
      road.view.played(7, lane.x, lane.up, RoadView.hue(lane), now, good = true, fine = true, force = 1f)
      assertTrue(road.view.lively(now))
      road.draw(now, 60)
    }
    assertTrue("light up its string: ${added(hard, lane.x)}", added(hard, lane.x) > .15f)
    assertEquals("and none at the other end", 0f, added(hard, road.lane(0).x), .01f)
    road.view.quiet()
    road.view.played(7, lane.x, lane.up, RoadView.hue(lane), now, good = true, fine = true, force = .2f)
    val soft = road.draw(now, 60)
    assertTrue("a key played softly makes less of it", added(soft, lane.x) < added(hard, lane.x) * .6f)
    assertFalse(road.view.lively(now + RoadView.HIT_MS))
    assertTrue(still.sameAs(road.draw(now, RoadView.HIT_MS)))
  }

  /** How much of the light between two places out on the road is [hue]. */
  private fun words(road: DrawnRoad, picture: Bitmap, from: Float, to: Float, right: (Int) -> Boolean): Int {
    var count = 0
    for (y in road.line(picture, to)..road.line(picture, from)) for (x in road.column(picture, -.09f)..road.column(picture, .09f)) if (right(picture.getPixel(x, y))) count++
    return count
  }

  @Test fun whatThereIsToSayStandsAcrossTheRoadAndTheRunIsCheeredInGold() {
    // Nothing else is on this stretch of it.
    val road = DrawnRoad(context, SongChart("test", "Test", "Nobody", 96, "R8 | C G C G"))
    val now = 10_000L
    fun white(c: Int) = Color.alpha(c) > 200 && hsv(c)[1] < .15f && hsv(c)[2] > .9f
    fun gold(c: Int) = Color.alpha(c) > 200 && abs(hsv(c)[0] - hsv(Look.GOLD)[0]) < 8f && hsv(c)[1] > .3f && hsv(c)[2] > .8f
    road.view.waitingFor = "Play any key to start"
    val waiting = road.draw(now)
    assertTrue(words(road, waiting, .21f, .27f, ::white) > 1500)
    // Four beats, and it is the number that is left.
    road.view.waitingFor = null
    val four = road.draw(now)
    assertTrue("${words(road, four, .18f, .33f, ::white)}", words(road, four, .18f, .33f, ::white) > 3000)
    assertFalse(four.sameAs(waiting))
    val still = road.draw(road.run.firstBeat + 10)
    assertEquals(0, words(road, still, .18f, .33f, ::white))

    road.view.cheer("10 in a row!", road.run.firstBeat + 10)
    assertTrue(words(road, road.draw(road.run.firstBeat + 10, 400), .17f, .27f, ::gold) > 1500)
    assertTrue(still.sameAs(road.draw(road.run.firstBeat + 10, RoadView.BANNER_MS)))
    road.view.heat = 1f
    val hot = road.draw(road.run.firstBeat + 10, RoadView.BANNER_MS)
    for (side in listOf(-1f, 1f)) assertHue("edge", Look.GOLD, road.light(hot, road.view.edgeAt(side, .4f), .4f, .0006f, .004f))
  }

  @Test fun notesOnOneKeyDoNotRunIntoEachOther() {
    val road = DrawnRoad(context, song("Ode to Joy"))
    // The third bar starts with two notes on C.
    assertEquals(listOf(0, 0), road.chart.notes.subList(8, 10).map { it.semitone })
    val now = road.run.due[8] - 500
    road.run.expire(now)
    val picture = road.draw(now)
    val lane = road.lane(0)
    val beat = DrawnRoad.REACH / SongTraffic.BEATS
    val first = 500f / SongTraffic.travelMs(road.run) * DrawnRoad.REACH
    // From one stone to the next: the first note's tail, and then a gap before the second.
    val along = (0..60).map { bright(road.light(picture, lane.x, first + .014f + (beat - .028f) * it / 60, .002f, .0004f)) }
    assertTrue("$along", along.first() > .3f && along.min() < along.first() * .6f)
    val gap = along.indexOf(along.min())
    assertTrue("the gap is just before the next note, at $gap: $along", gap > 40)
  }

  @Test fun itLiesOverTheLakeKeepsThePointerOffAndIsLaidAgainWhenTheHeadMoves() {
    AtThePiano().use { piano ->
      piano.open()
      piano.lineUp()
      piano.pass(1_000)
      piano.click(R.id.studioSongs)
      piano.pass(600)
      val road = getField<SongRoad>(getField<SongRunway>(piano.songs, "runway"), "road")
      val where = getField<SongPlacement>(piano.songs, "where")
      val panel = piano.panel("Song road")!!
      assertTrue(panel.isEnabled())
      assertEquals(SpatialPointerIcon.NONE, panel.getComponentsOfType(SpatialPointerComponent::class.java).single().spatialPointerIcon)
      assertEquals("as long in the room as it was drawn for", road.view.reach + road.view.before, panel.size.height * panel.getScale(Space.ACTIVITY), .003f)
      // Its near end is at the front of the keys, and its far one at the far shore of the lake.
      val lake = piano.panel("Night lake")!!
      fun end(of: androidx.xr.scenecore.PanelEntity, long: Float, side: Int) =
        of.getPose(Space.ACTIVITY).let { it.translation + it.rotation * Vector3(0f, side * long / 2, 0f) }
      val long = road.view.reach + road.view.before
      assertEquals(end(lake, WaterLevel.DEPTH, 1).z, end(panel, long, 1).z, .003f)
      assertEquals(end(lake, WaterLevel.DEPTH, 1).y + SongRoad.CLEAR, end(panel, long, 1).y, .002f)
      assertTrue(end(panel, long, -1).z > AtThePiano.KEYS_BACK)
      assertTrue(DiagLog.shared().text().contains("the Song road panel is up: "))

      // With the head somewhere else the lanes are laid where the keys are seen from there. A nod is no reason to.
      fun beside(key: Int): Float {
        val lane = road.view.lane(key)!!
        val look = (getField<RoadPlane>(road, "plane").point(lane.x, lane.up) - road.eye).toNormalized()
        return ((where.top(where.base + key) - road.eye) cross look).length
      }
      val lean = getField<HeadLean>(piano.studio, "headLean")
      val usual = road.eye
      val lanes = getField<List<SongLane>>(road.view, "lanes")
      for (lane in lanes) assertEquals(0f, beside(lane.semitone), .0002f)
      lean.head(where.origin.transformPoint(usual + Vector3(.01f, .01f, 0f)))
      piano.pass(300)
      assertEquals(usual, road.eye)
      val moved = usual + Vector3(-.15f, .08f, .05f)
      lean.head(where.origin.transformPoint(moved))
      piano.pass(300)
      assertTrue("${road.eye}", (road.eye - moved).length < .001f)
      for (lane in lanes) {
        assertEquals(0f, beside(lane.semitone), .0002f)
        assertTrue(road.view.lane(lane.semitone)!!.x != lane.x)
      }
      // What cannot be the head of someone at the keys is not gone by.
      lean.head(where.origin.transformPoint(Vector3(0f, 4f, 0f)))
      piano.pass(300)
      assertEquals(usual, road.eye)
    }
  }
}
