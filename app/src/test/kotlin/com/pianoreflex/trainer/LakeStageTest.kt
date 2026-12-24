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

  @Test fun theWaterShinesWhereAKeyWasPlayedAndTheSkyWithAGoodStreak() {
    val context = RuntimeEnvironment.getApplication()
    val water = Water()
    val lake = LakeView(context, FloatSize2d(LakeStage.WIDTH, WaterLevel.DEPTH), water).apply { seconds = 9f; reveal = 1f }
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

    val sky = SkyView(context, FloatSize2d(LakeStage.SKY_WIDTH, LakeStage.SKY_HEIGHT), water, Climb()).apply { seconds = 9f; reveal = 1f }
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
    val sky = SkyView(RuntimeEnvironment.getApplication(), FloatSize2d(LakeStage.SKY_WIDTH, LakeStage.SKY_HEIGHT), Water(), climb).apply { seconds = 9f; reveal = 1f }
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
