package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.scenecore.SpatialPointerComponent
import androidx.xr.scenecore.SpatialPointerIcon
import androidx.xr.scenecore.Space
import org.junit.After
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LakeStageTest {
  private var piano: AtThePiano? = null
  private fun atThePiano(before: (Context) -> Unit = {}) = AtThePiano(before).also { piano = it }
  private fun prefs(context: Context) = context.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
  private val AtThePiano.water get() = getField<LakeStage?>(studio, "stage")?.water
  private fun AtThePiano.shown(name: String) = panel(name)?.isEnabled() == true

  @After fun leave() { piano?.close() }

  /** What the shader of [view] draws. A bitmap runs no shaders until its canvas is told that it may. */
  private fun drawn(view: PaintedView, wide: Int = 230, high: Int = 144): Bitmap {
    view.layout(0, 0, wide, high)
    val shader = RuntimeShader(RuntimeEnvironment.getApplication().assets.open("stage/${view.picture}.agsl").bufferedReader().readText())
    view.facts().forEach { (name, values) -> shader.setFloatUniform(name, values) }
    val picture = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(picture)
    callInstanceMethod<Unit>(canvas, "setHwFeaturesInSwModeEnabled", from(Boolean::class.javaPrimitiveType, true))
    canvas.drawPaint(Paint().also { it.shader = shader })
    return picture
  }

  private fun light(picture: Bitmap, xs: IntRange, ys: IntRange): Double {
    var sum = 0.0
    // A pixel is read as its colour and, apart from that, how much of it there is.
    for (x in xs) for (y in ys) picture.getPixel(x, y).let { sum += (Color.red(it) + Color.green(it) + Color.blue(it)) / 765.0 * Color.alpha(it) / 255 }
    return sum / xs.count() / ys.count()
  }

  private fun lake(water: Water = Water(), fireworks: Fireworks = Fireworks()) =
    LakeView(RuntimeEnvironment.getApplication(), FloatSize2d(LakeStage.WIDTH, WaterLevel.DEPTH), water, fireworks).apply { seconds = 9f; reveal = 1f }

  private fun sky(water: Water = Water(), climb: Climb = Climb(), fireworks: Fireworks = Fireworks()) =
    SkyView(RuntimeEnvironment.getApplication(), FloatSize2d(LakeStage.SKY_WIDTH, LakeStage.SKY_HEIGHT), water, climb, fireworks).apply { seconds = 9f; reveal = 1f }

  @Test fun aFireworkIsSeenInTheSkyAndDownTheWaterUnderIt() {
    val fireworks = Fireworks()
    val sky = sky(fireworks = fireworks)
    val lake = lake(fireworks = fireworks)
    val dark = drawn(sky, 460, 150) to drawn(lake)
    fireworks.show(1, 1_000L)
    fireworks.settle(1_000L + Fireworks.opensAt(0) + 250)
    val lit = drawn(sky, 460, 150) to drawn(lake)
    // The first opens left of the middle. Everything is a third of the way in, across from it nothing is new.
    fun column(picture: Bitmap, wide: Float, x: Float, half: Float) =
      ((x - half) / wide * picture.width + picture.width / 2).toInt()..((x + half) / wide * picture.width + picture.width / 2).toInt()
    val x = fireworks.bursts[0]
    val y = ((1 - fireworks.bursts[1] / LakeStage.SKY_HEIGHT) * 150).toInt()
    fun more(at: Float) = column(lit.first, LakeStage.SKY_WIDTH, at, .08f).let { light(lit.first, it, y - 15..y + 15) - light(dark.first, it, y - 15..y + 15) }
    assertTrue("${more(x)} where it opens, ${more(-x)} across from it", more(x) > .15 && more(x) > more(-x) * 10)
    fun down(at: Float) = column(lit.second, LakeStage.WIDTH, at, .06f).let { light(lit.second, it, 20..130) - light(dark.second, it, 20..130) }
    assertTrue("${down(x * .8f)} down the water, ${down(-x * .8f)} across from it", down(x * .8f) > .04 && down(x * .8f) > down(-x * .8f) * 4)
  }

  @Test fun eachWeatherIsThereAndNoneOfItOnAClearNight() {
    // Finely enough for a flake, over the middle of the sky and of the water.
    fun over(view: PaintedView) = drawn(view, 1020, if (view.picture == "sky") 330 else 640).let { light(it, 300..720, 60..it.height - 60) }
    for ((id, onTheWater) in listOf("jingle-bells" to false, "sakura-sakura" to true, "rain-on-glass" to true, "lantern-waltz" to true)) {
      val night = Night.of(id)
      val clear = Night(night.night.toLong(), night.ridge.toLong(), night.dusk.toLong(), night.light.toLong())
      fun added(view: PaintedView): Double {
        view.scene = clear
        val without = over(view)
        view.scene = night
        return over(view) - without
      }
      assertTrue("$id in the sky: ${added(sky())}", added(sky()) > .002)
      val water = added(lake())
      if (onTheWater) assertTrue("$id on the water: $water", water > .0008) else assertEquals("$id leaves the water be", 0.0, water, 1e-6)
    }
  }

  @Test fun theWaterShinesWhereAKeyWasPlayedAndTheSkyWithAGoodStreak() {
    val water = Water()
    val lake = lake(water)
    water.settle(1_000L, .016f, WaterLevel.DEPTH)
    val still = drawn(lake)
    // A quarter of the way in from the left, half a second ago.
    water.play(48, -LakeStage.WIDTH / 4, Glow.PLAIN, 1f, 1_000L)
    water.settle(1_500L, .016f, WaterLevel.DEPTH)
    val picture = drawn(lake)
    fun added(xs: IntRange) = light(picture, xs, 60..135) - light(still, xs, 60..135)
    val there = added(53..62)
    val elsewhere = added(168..177)
    assertTrue("$there more light where it was played, $elsewhere across from it", there > .03 && there > elsewhere * 10)
    assertEquals("nothing is drawn at its edge", 0.0, light(picture, 0..1, 0..143), .004)

    val sky = sky(water)
    val calm = light(drawn(sky), 40..190, 20..70)
    water.goal = 1f
    repeat(300) { water.settle(9_000L, .016f, WaterLevel.DEPTH) }
    val lively = light(drawn(sky), 40..190, 20..70)
    assertTrue("calm $calm, lively $lively", lively > calm * 1.5)
    sky.reveal = 0f
    assertEquals("before it comes up there is no light in it", 0.0, light(drawn(sky), 0..229, 0..143), .004)
  }

  @Test fun theSkyHasAStarForEachStepAndThoseDoneShineMost() {
    val climb = Climb().apply { goal = 1f; tell(4, .5f); repeat(900) { settle(.016f) } }
    val sky = sky(climb = climb)
    // As finely as on the glasses: the ring of a star that is ahead is a millimetre thick.
    val wide = 1530
    val high = 495
    val with = drawn(sky, wide, high)
    climb.goal = 0f
    repeat(200) { climb.settle(.016f) }
    val without = drawn(sky, wide, high)
    // What the path adds at each of its stars.
    val added = (0 until LessonPath.STEPS).map { step ->
      val x = ((Climb.STARS[2 * step] / LakeStage.SKY_WIDTH + .5f) * wide).toInt()
      val y = ((1 - Climb.STARS[2 * step + 1] / LakeStage.SKY_HEIGHT) * high).toInt()
      light(with, x - 8..x + 8, y - 8..y + 8) - light(without, x - 8..x + 8, y - 8..y + 8)
    }
    assertTrue("every star is there: $added", added.all { it > .01 })
    assertTrue("those done outshine those ahead: $added", added.take(4).min() > added.drop(5).max() * 1.5)
  }

  @Test fun theSkyMarksTheStepsThatAreLookedAtAndLightsOneReachedAheadOfItsTurn() {
    fun path(early: List<Int> = emptyList(), looked: IntRange? = null) =
      drawn(sky(climb = Climb().apply { goal = 1f; tell(3, .5f, early); look(looked); repeat(900) { settle(.016f) } }), 1530, 495)
    fun around(picture: Bitmap, step: Int): Double {
      val x = ((Climb.STARS[2 * step] / LakeStage.SKY_WIDTH + .5f) * 1530).toInt()
      val y = ((1 - Climb.STARS[2 * step + 1] / LakeStage.SKY_HEIGHT) * 495).toInt()
      return light(picture, x - 24..x + 24, y - 24..y + 24)
    }
    val plain = path()
    val looked = path(looked = 4..5)
    val more = (0 until LessonPath.STEPS).map { around(looked, it) - around(plain, it) }
    assertTrue("a ring round two of them: $more", more.withIndex().all { (i, it) -> if (i in 4..5) it > .02 else it < .004 })
    val early = path(early = listOf(7))
    val lit = (0 until LessonPath.STEPS).map { around(early, it) - around(plain, it) }
    assertTrue("one star more: $lit", lit.withIndex().all { (i, it) -> if (i == 7) it > .05 else it < .005 })
  }

  @Test fun itStandsBehindTheKeysOnceTheyAreKnown() = with(atThePiano()) {
    open()
    pass(3_000)
    assertFalse("nowhere to stand yet", shown("Night lake"))
    lineUp()
    pass(1_000)
    assertTrue(shown("Night lake") && shown("Night sky"))
    val lake = panel("Night lake")!!
    val at = lake.getPose(Space.ACTIVITY).translation
    assertEquals("over the middle of the keys", 7 * AtThePiano.PITCH, at.x, .001f)
    assertTrue("beyond them", at.z < AtThePiano.KEYS_BACK - WaterLevel.BEHIND_KEYS)
    assertEquals("as wide in the room as it was drawn for", LakeStage.WIDTH, lake.size.width * lake.getScale(Space.ACTIVITY), .002f)
    val pointer = lake.getComponentsOfType(SpatialPointerComponent::class.java).single()
    assertEquals("the device's pointer stays off it", SpatialPointerIcon.NONE, pointer.spatialPointerIcon)
    assertTrue(DiagLog.shared().text().contains("the Night lake panel is up"))

    // Any key lights it, and what the app makes of the key gives it its colour.
    press(61)
    pass(40)
    assertTrue(water!!.busy(android.os.SystemClock.uptimeMillis()))
    click(R.id.studioInstrument)
    pass(300)
    assertFalse("the studio's own keyboard is somewhere else", shown("Night lake"))
  }

  @Test fun theSkyNamesTheStepToBeOnBetweenRoundsAndNotOverASong() = with(atThePiano()) {
    open()
    lineUp()
    pass(8_000)
    val climb = getField<LakeStage>(studio, "stage").climb
    assertTrue(shown("Your step"))
    assertEquals("STEP 1 OF 10. Letters only", getField<StepNameView>(getField<LakeStage>(studio, "stage"), "nameView").contentDescription)
    assertEquals(1f, climb.shown, 0f)

    // In a round it draws back and leaves the name out; what is played then has the sky's light.
    click(R.id.btnStart)
    pass(2_000)
    assertFalse(shown("Your step"))
    assertTrue(climb.shown in .1f.. .5f)
    click(R.id.btnStart)
    pass(3_000)
    assertTrue(shown("Your step"))

    // A step done moves it on.
    prefs(activity).edit().putInt("pathReached", 0b11).commit()
    callInstanceMethod<Unit>(activity, "refreshPath", from(Boolean::class.javaPrimitiveType, true))
    assertFalse("not named before the star is lit", climb.settled)
    pass(8_000)
    assertEquals(2f, climb.at, 0f)
    assertTrue(shown("Your step"))

    click(R.id.studioSongs)
    assertTrue(songs.showing)
    pass(2_000)
    assertEquals(0f, climb.shown, 0f)
    assertFalse(shown("Your step"))
  }

  @Test fun inASongAKeyHasTheColourOfItsVerdictAndTenInARowSweepTheWaterInGold() = with(atThePiano()) {
    open()
    lineUp()
    pass(4_000)
    fun hues() = (0 until Water.HITS).filter { water!!.hits[it * 4 + 2] > 0f }.map { slot -> (0..2).fold(0) { rgb, part -> rgb shl 8 or Math.round(water!!.hues[slot * 3 + part] * 255) } }
    pass(Water.GONE_MS)
    assertEquals("still water", emptyList<Int>(), hues())
    press(60)
    songs.onMark!!(60, Look.CORAL, false)
    pass(40)
    assertEquals(listOf(Look.CORAL and 0xFFFFFF), hues())
    pass(Water.GONE_MS)
    press(62)
    songs.onMark!!(62, Look.AQUA, true)
    pass(Water.SWEEP * Water.SWEEP_STEP_MS + 50)
    assertEquals(Water.SWEEP, hues().count { it == Glow.GOLD })
    assertTrue(Look.AQUA and 0xFFFFFF in hues())
  }

  private val AtThePiano.stage get() = getField<LakeStage>(studio, "stage")
  private val AtThePiano.scenes get() = listOf("skyView", "lakeView").map { getField<PaintedView>(stage, it).scene }
  private val AtThePiano.festive get() = getField<Fireworks>(stage, "fireworks").busy(android.os.SystemClock.uptimeMillis())

  @Test fun theSkyTurnsToTheNightOfTheSongOnTheWheelAndBackAgain() = with(atThePiano()) {
    open()
    lineUp()
    pass(4_000)
    assertEquals(listOf(Night.LAKE, Night.LAKE), scenes)
    click(R.id.studioSongs)
    pass(800)
    val index = getField<List<SongChart>>(songs, "library").indexOfFirst { it.title == "Jingle Bells" }
    callInstanceMethod<Unit>(songs, "pick", from(Int::class.javaPrimitiveType, index))
    pass(600)
    val snow = Night.of("jingle-bells")
    assertTrue("it begins to snow", scenes.all { it.air[Weather.SNOW.ordinal] in .01f.. .99f })
    pass(2_000)
    assertEquals(listOf(snow, snow), scenes)
    assertTrue(DiagLog.shared().text().contains("the weather over the lake: snow"))
    click(R.id.studioSongs)
    assertFalse(songs.active)
    pass(2_500)
    assertEquals(listOf(Night.LAKE, Night.LAKE), scenes)
  }

  @Test fun aSongPlayedWellBrightensTheAuroraAndEndsWithAFireworkForEachStar() = with(atThePiano()) {
    open()
    lineUp()
    pass(4_000)
    val song = SongChart.library.single { it.title == "Hot Cross Buns" }
    songs.start(song, SongPace.FULL)
    pass(200)
    press(60)
    val run = getField<SongRun>(songs, "run")
    fun now() = android.os.SystemClock.elapsedRealtime()
    fun play(notes: IntRange) = notes.forEach { i -> pass(run.due[i] - now()); press(run.baseMidi + song.notes[i].semitone) }
    assertEquals("a quiet beginning", Water.CALM, water!!.goal, 0f)
    play(0..7)
    val lively = water!!.goal
    assertTrue("$lively", lively > Water.CALM + .2f)
    // A key left out, and the next played well.
    play(9..9)
    assertTrue("${water!!.goal} after $lively", water!!.goal < lively - .1f)
    play(10..song.notes.lastIndex)
    assertFalse(festive)
    pass(run.end - now() + 100)
    val stars = run.stars
    assertTrue("$stars", stars in 1..3)
    assertTrue(festive)
    pass(Fireworks.opensAt(0))
    val fireworks = getField<Fireworks>(stage, "fireworks")
    assertEquals(if (stars == 3) 6 else stars, getField<LongArray>(fireworks, "opens").count { it > 0 })
    pass(6_000)
    assertFalse(festive)
    // How it ran is in the log, once: that is all there is to go by when it was not watched.
    val told = DiagLog.shared().text().lines().filter { "the fireworks are over" in it }
    assertEquals("$told", 1, told.size)
    assertTrue(told.single(), told.single().substringAfter("over: ").substringBefore(" pictures").toInt() > 50)
  }

  @Test fun aStepReachedIsCelebratedAndThoseDoneBeforeAreNot() = with(atThePiano { prefs(it).edit().putInt("pathReached", 0b1).commit() }) {
    open()
    lineUp()
    repeat(80) { pass(100); assertFalse(getField<LakeStage?>(studio, "stage") != null && festive) }
    prefs(activity).edit().putInt("pathReached", 0b11).commit()
    callInstanceMethod<Unit>(activity, "refreshPath", from(Boolean::class.javaPrimitiveType, true))
    assertFalse("not before its star is lit", festive)
    pass(3_000)
    assertTrue(festive)
    pass(6_000)
    assertFalse(festive)
  }

  @Test fun theSkyFollowsWhatIsLookedAtOnTheConsole() = with(atThePiano { prefs(it).edit().putInt("pathReached", 0b10000111).commit() }) {
    open()
    lineUp()
    pass(8_000)
    val climb = getField<LakeStage>(studio, "stage").climb
    fun marked(which: Int) = (0 until LessonPath.STEPS).filter { climb.marks[2 * it + which] == 1f }
    assertEquals("lit ahead of its turn", listOf(7), marked(0))
    assertEquals(emptyList<Int>(), marked(1))
    val console = getField<SpatialDock>(studio, "dock")
    console.open(Page.LESSONS)
    pass(700)
    assertEquals("one's own lesson is where one is anyway", emptyList<Int>(), marked(1))
    console.openLesson(2)
    pass(700)
    assertEquals(listOf(4, 5), marked(1))
    console.pickStep(5)
    pass(700)
    assertEquals(listOf(4), marked(1))
    assertTrue("the plate stays at the player's own", getField<StepNameView>(getField<LakeStage>(studio, "stage"), "nameView").contentDescription.contains("4 OF 10"))
    console.backToPath()
    pass(700)
    assertEquals(emptyList<Int>(), marked(1))
  }

  @Test fun theSwitchTakesItDownAndPutsItBack() = with(atThePiano()) {
    open()
    lineUp()
    pass(3_000)
    assertTrue(shown("Night lake"))
    activity.studioHost().lake(false)
    studio.lakeChanged()
    assertNull(water)
    assertFalse(shown("Night lake"))
    pass(500)
    activity.studioHost().lake(true)
    studio.lakeChanged()
    pass(500)
    assertTrue(shown("Night lake"))
  }

  @Test fun itStaysOffWhenTheAppClosedAsItCameUp() = with(atThePiano { prefs(it).edit().putBoolean("lakeRising", true).commit() }) {
    open()
    lineUp()
    pass(3_000)
    assertNull(water)
    assertFalse(activity.studioHost().lake())
    assertTrue(DiagLog.shared().text().contains("the app closed while the lake was coming up"))
    // Asked for again, it is tried again, and once it has stood for a while it is trusted.
    activity.studioHost().lake(true)
    studio.lakeChanged()
    pass(500)
    assertTrue(shown("Night lake"))
    assertTrue(prefs(activity).getBoolean("lakeRising", false))
    pass(6_000)
    assertNotNull(water)
    assertFalse(prefs(activity).getBoolean("lakeRising", true))
  }
}
