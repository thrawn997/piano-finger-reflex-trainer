package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.testing.FakeGltfAnimationFeature
import androidx.xr.scenecore.testing.FakeGltfEntity
import java.nio.file.Paths
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PianoStrikeEffectsTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  private val at = Pose(Vector3(.2f, .8f, -.5f), Quaternion.fromEulerAngles(-38f, 0f, 0f))
  private val onKey = Pose(Vector3(.2f, .775f, -.5f), Quaternion.fromEulerAngles(0f, 20f, 0f))

  private class Scene {
    val controller = run {
      shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
      Robolectric.buildActivity(MainActivity::class.java).setup()
    }
    val activity: MainActivity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    val models = Strike.values().associateWith { runBlocking { GltfModel.create(session, Paths.get("studio/${it.asset}.glb")) } }
    val lights by lazy { KeyLight.values().associateWith { runBlocking { GltfModel.create(session, Paths.get("studio/${it.asset}.glb")) } } }
    fun shown() = session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().filter { it.isEnabled() }
    fun pass(ms: Long) = clock.idleFor(Duration.ofMillis(ms))
  }

  @Test fun aDeviceThatPlaysTheModelsAnimationIsLeftToItAndTheEffectIsPutAwayInsideItsEmptyTail() {
    val scene = Scene()
    val clips = mutableListOf<FakeGltfAnimationFeature>()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models) { model ->
      GltfModelEntity.create(scene.session, model).also { entity ->
        val clip = FakeGltfAnimationFeature("strike", 0, .78f)
        clips.add(clip)
        ReflectionHelpers.callInstanceMethod<FakeGltfEntity>(entity, "getRtGltfEntity\$scenecore").addAnimation(clip)
      }
    }
    effects.show(60, at, Strike.RIGHT)
    assertEquals(1, clips.size)
    assertFalse(clips[0].isLooping)
    assertEquals(0f, clips[0].seekStartTimeSeconds, 0f)
    val glyph = scene.shown().single()
    val placed = glyph.getPose()
    scene.pass(400)
    // Nothing is moved by hand: the animation inside the model does all of it.
    assertEquals(placed, glyph.getPose())
    assertEquals(PianoStrikeEffects.SCALE, glyph.getScale(), 0f)
    scene.pass(310)
    assertTrue(glyph.isEnabled())
    scene.pass(20)
    assertFalse(glyph.isEnabled())
    scene.controller.pause().stop().destroy()
  }

  @Test fun reducedMotionKeepsTheWrongKeyAndItsCrossSteadyThroughTheBlink() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models, scene.lights)
    withReducedMotion {
      effects.show(60, at, Strike.WRONG)
      effects.light(60, onKey, 1f, KeyLight.WHITE_BAD)
      val marks = scene.shown().associateWith { it.getPose() }
      val sizes = scene.shown().associateWith { it.getScale() }
      assertEquals(2, marks.size)
      // The cross is shown larger than it is drawn; the light is the size of the key.
      assertEquals(setOf(1f, PianoStrikeEffects.SCALE), sizes.values.toSet())
      scene.pass(PianoStrikeEffects.BLINK_MS + 15)
      assertEquals(marks.keys, scene.shown().toSet())
      for ((entity, pose) in marks) {
        assertEquals(pose, entity.getPose())
        assertEquals(sizes.getValue(entity), entity.getScale(), 0f)
      }
      scene.pass(1000)
      assertTrue(scene.shown().isEmpty())
    }
    scene.controller.pause().stop().destroy()
  }

  @Test fun withoutAnAnimationTheSymbolLandsLiftsAndShrinksAwayByHand() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models)
    effects.show(60, at, Strike.RIGHT)
    val glyph = scene.shown().single()
    val start = glyph.getPose().translation
    scene.pass(100)
    assertTrue(glyph.getScale() > 1.05f * PianoStrikeEffects.SCALE)
    scene.pass(300)
    assertEquals(PianoStrikeEffects.SCALE, glyph.getScale(), .001f)
    val lifted = glyph.getPose().translation
    assertTrue(lifted.y > start.y + .004f)
    assertEquals(start.x, lifted.x, .00001f)
    scene.pass(Strike.RIGHT.millis - PianoStrikeEffects.TAIL_MS - 400 - 30)
    assertTrue("enabled ${glyph.isEnabled()} scale ${glyph.getScale()}", glyph.isEnabled() && glyph.getScale() < .7f * PianoStrikeEffects.SCALE)
    scene.pass(60)
    assertFalse(glyph.isEnabled())
    scene.controller.pause().stop().destroy()
  }

  @Test fun aWrongNoteShakesFromSideToSideAndDoesNotRise() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models)
    effects.show(61, at, Strike.WRONG)
    val glyph = scene.shown().single()
    val start = glyph.getPose().translation
    var left = 0f
    var right = 0f
    repeat(20) {
      scene.pass(16)
      val now = glyph.getPose().translation
      left = minOf(left, now.x - start.x)
      right = maxOf(right, now.x - start.x)
      assertEquals(start.y, now.y, .00001f)
    }
    assertTrue(left < -.002f && right > .002f)
    scene.pass(Strike.WRONG.millis - 320)
    assertFalse(glyph.isEnabled())
    scene.controller.pause().stop().destroy()
  }

  @Test fun aFreshSymbolReplacesAnOlderOneOnTheSameKeyButAMilestoneJoinsIt() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models)
    effects.show(60, at, Strike.WRONG)
    val cross = scene.shown().single()
    effects.show(60, at, Strike.RIGHT)
    assertFalse(cross.isEnabled())
    val check = scene.shown().single()
    effects.show(60, at, Strike.MILESTONE)
    assertEquals(2, scene.shown().size)
    assertTrue(check.isEnabled())
    // A wrong note elsewhere leaves both alone.
    effects.show(62, at, Strike.WRONG)
    assertEquals(3, scene.shown().size)
    effects.hideAll()
    assertTrue(scene.shown().isEmpty())
    // The same models are used again after being put away.
    effects.show(64, at, Strike.RIGHT)
    assertSame(check, scene.shown().single())
    scene.controller.pause().stop().destroy()
  }

  @Test fun aFastRunReusesTheOldestSparkleRatherThanMakingMoreAndMore() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models)
    for (note in 60..68) {
      effects.show(note, at, Strike.STEP)
      scene.pass(40)
    }
    assertEquals(Strike.STEP.atOnce, scene.session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().size)
    assertEquals(Strike.STEP.atOnce, scene.shown().size)
    scene.controller.pause().stop().destroy()
  }

  @Test fun theHandMadeMovementStartsLegibleOvershootsSettlesAndEndsAtNothing() {
    assertTrue(PianoStrikeEffects.landing(0, 720) >= .9f)
    assertTrue(PianoStrikeEffects.landing(90, 720) > 1.1f)
    assertEquals(1f, PianoStrikeEffects.landing(300, 720), 0f)
    assertTrue(PianoStrikeEffects.landing(719, 720) < .05f)
    assertEquals(0f, PianoStrikeEffects.shake(0), 0f)
    assertEquals(0f, PianoStrikeEffects.shake(600), 0f)
    assertTrue((50L..560L step 4).maxOf { kotlin.math.abs(PianoStrikeEffects.shake(it)) } in .004f..(.0057f))
  }

  @Test fun noneIsBuiltAheadOfTimeWhileTheStudioIsStillOpeningAndEachOneBuiltIsNamedInTheLog() {
    val scene = Scene()
    var made = 0
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models, scene.lights, PianoStrikeEffects.QUIET_MS) { model ->
      made++
      GltfModelEntity.create(scene.session, model)
    }
    // The log is shared with the tests before this one: only what is written from here on counts.
    // By a mark of its own, since the log drops its oldest lines once it is full.
    val mark = "strike effects test begins " + System.nanoTime()
    DiagLog.log("test", mark)
    fun log() = DiagLog.shared().text().substringAfterLast(mark)
    // Asked for as the studio opens, which is when building them closed the app on the glasses.
    effects.prepare()
    scene.pass(PianoStrikeEffects.QUIET_MS - 200)
    assertEquals(0, made)
    assertTrue(log().contains("strike effects: not made for another"))
    assertFalse(log().contains("strike effects: making them ahead of time"))
    // The wait is over before the studio is taken to have opened safely, so a crash here still counts against it.
    assertTrue(PianoStrikeEffects.QUIET_MS + 2000 < 8000) // SpatialStudio.SETTLE_MS
    scene.pass(2200)
    assertEquals(Strike.values().sumOf { it.atOnce } + KeyLight.values().sumOf { minOf(it.atOnce, PianoStrikeEffects.LIGHTS_AT_ONCE) }, made)
    assertTrue(log().contains("strike effects: making key light " + KeyLight.values().first().asset))
    assertTrue(log().contains("strike effects: making symbol " + Strike.values().first().asset))
    assertTrue(log().contains("strike effects ready ahead of time"))

    // Asked for again later, there is nothing to wait for.
    assertFalse(log().lines().count { it.contains("strike effects: not made for another") } > 1)
    scene.controller.pause().stop().destroy()
  }

  @Test fun theEffectsAreBuiltAheadOfTimeSoTheFirstNoteOfARoundDoesNotWaitForThem() {
    val scene = Scene()
    var made = 0
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models) { model ->
      made++
      GltfModelEntity.create(scene.session, model)
    }
    effects.prepare()
    // Not in the frame that asked for them.
    assertEquals(0, made)
    scene.pass(300)
    // Said before the first is made, so a log that ends in the making shows it.
    assertTrue(DiagLog.shared().text().contains("strike effects: making them ahead of time, 0 symbols and 0 key lights so far"))
    // One of each kind comes first, so any answer is ready early.
    assertTrue(made in 1..Strike.values().size)
    effects.prepare() // Asking again while they are being made changes nothing.
    scene.pass(1000)
    assertEquals(Strike.values().sumOf { it.atOnce }, made)
    assertTrue(scene.shown().isEmpty())

    // Playing now makes nothing new, even with every effect of a kind up at once.
    // Each kind on keys of its own: a new answer on a key replaces the one already there.
    for (kind in Strike.values()) repeat(kind.atOnce + 1) { effects.show(40 + kind.ordinal * 10 + it, at, kind) }
    assertEquals(Strike.values().sumOf { it.atOnce }, made)
    assertEquals(Strike.values().sumOf { it.atOnce }, scene.shown().size)
    effects.prepare()
    scene.pass(1500)
    assertEquals(Strike.values().sumOf { it.atOnce }, made)
    assertTrue(scene.shown().isEmpty())
    scene.controller.pause().stop().destroy()
  }

  @Test fun aNoteBeforeTheEffectsAreReadyStillGetsItsOwn() {
    val scene = Scene()
    var made = 0
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models) { model ->
      made++
      GltfModelEntity.create(scene.session, model)
    }
    effects.prepare()
    effects.show(60, at, Strike.RIGHT)
    assertEquals(1, made)
    assertEquals(1, scene.shown().size)
    scene.pass(2000)
    // The one made in a hurry counts towards the full set.
    assertEquals(Strike.values().sumOf { it.atOnce }, made)
    scene.controller.pause().stop().destroy()
  }

  @Test fun aRecycledNativeEffectIsVisibleOnTheNewKeyInTheSameCall() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models) { model ->
      GltfModelEntity.create(scene.session, model).also { entity ->
        ReflectionHelpers.callInstanceMethod<FakeGltfEntity>(entity, "getRtGltfEntity\$scenecore").addAnimation(FakeGltfAnimationFeature("strike", 0, .90f))
      }
    }
    // Wrong notes on three keys in quick succession: only two crosses exist, so the third takes over the first.
    effects.show(60, at, Strike.WRONG)
    scene.pass(100)
    effects.show(62, at, Strike.WRONG)
    scene.pass(100)
    assertEquals(2, scene.shown().size)
    val next = at.copy(translation = at.translation + Vector3.Right)
    effects.show(64, next, Strike.WRONG)
    assertEquals(2, scene.shown().size)
    assertTrue(scene.shown().any { it.getPose() == scene.session.scene.perceptionSpace.transformPoseTo(next, scene.session.scene.activitySpace) })
    scene.pass(400)
    assertEquals(1, scene.shown().count { it.getPose() != at })
    scene.controller.pause().stop().destroy()
  }

  @Test fun aRightNoteLightsItsKeyInTheCallThatScoredItAndTheLightGoesOutByItself() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, emptyMap(), scene.lights)
    effects.light(60, onKey, .72f, KeyLight.WHITE_OK)
    // No frame has passed: nothing in a light moves, so there is nothing to wait for.
    val light = scene.shown().single()
    assertEquals(onKey, light.getPose())
    assertEquals(.72f, light.getScale(), 0f)
    scene.pass(PianoStrikeEffects.RIGHT_LIGHT_MS - 10)
    assertTrue(light.isEnabled())
    scene.pass(20)
    assertFalse(light.isEnabled())
    // A step of a run goes out sooner and leaves the keys clear for the next one.
    effects.light(62, onKey, 1f, KeyLight.WHITE_OK, brief = true)
    assertSame(light, scene.shown().single())
    assertEquals(1f, light.getScale(), 0f)
    scene.pass(PianoStrikeEffects.STEP_LIGHT_MS + 10)
    assertTrue(scene.shown().isEmpty())
    scene.controller.pause().stop().destroy()
  }

  @Test fun aWrongNoteBlinksItsKeyRedTwice() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, emptyMap(), scene.lights)
    effects.light(61, onKey, 1f, KeyLight.BLACK_BAD)
    val light = scene.shown().single()
    scene.pass(PianoStrikeEffects.BLINK_MS - 10)
    assertTrue(light.isEnabled())
    scene.pass(20)
    assertFalse(light.isEnabled())
    scene.pass(PianoStrikeEffects.BLINK_GAP_MS)
    assertTrue(light.isEnabled())
    scene.pass(PianoStrikeEffects.WRONG_LIGHT_MS - PianoStrikeEffects.BLINK_MS - PianoStrikeEffects.BLINK_GAP_MS - 30)
    assertTrue(light.isEnabled())
    scene.pass(40)
    assertFalse(light.isEnabled())
    scene.controller.pause().stop().destroy()
  }

  @Test fun theWrongHandTakesOverTheKeyInAmberWithTheHandThatWasAskedForAndOutlastsTheGreenItReplaces() {
    val scene = Scene()
    val effects = PianoStrikeEffects(scene.activity, scene.session, scene.models, scene.lights)
    effects.light(60, onKey, 1f, KeyLight.WHITE_OK)
    effects.show(60, at, Strike.RIGHT)
    // The glasses see which hand it was a third of a second after the note.
    scene.pass(335)
    val answered = scene.shown()
    assertEquals(2, answered.size)
    effects.light(60, onKey, 1f, KeyLight.WHITE_HAND)
    effects.show(60, at, Strike.HAND_LEFT)
    // The green and its check make way: the key says one thing at a time.
    assertTrue(answered.none { it.isEnabled() })
    val told = scene.shown()
    assertEquals(2, told.size)
    val amber = told.single { it.getPose().translation.y < .78f }
    val hand = told.single { it !== amber }
    assertEquals(onKey.translation, amber.getPose().translation)
    assertTrue(PianoStrikeEffects.HAND_LIGHT_MS > PianoStrikeEffects.RIGHT_LIGHT_MS + 300)
    scene.pass(PianoStrikeEffects.HAND_LIGHT_MS - 20)
    // Steady, not the double blink of a wrong note.
    assertTrue(amber.isEnabled())
    assertTrue(hand.isEnabled())
    scene.pass(40)
    assertFalse(amber.isEnabled())
    scene.pass(Strike.HAND_LEFT.millis - PianoStrikeEffects.HAND_LIGHT_MS)
    assertTrue(scene.shown().isEmpty())
    // One answer at a time is judged for its hand, so one amber light is all that is ever made.
    assertEquals(1, KeyLight.WHITE_HAND.atOnce)
    assertEquals(1, Strike.HAND_LEFT.atOnce)
    assertEquals(1, Strike.HAND_RIGHT.atOnce)
    scene.controller.pause().stop().destroy()
  }

  @Test fun aKeyShowsOneVerdictAtATimeAndAFastPassageReusesItsLights() {
    val scene = Scene()
    var made = 0
    val effects = PianoStrikeEffects(scene.activity, scene.session, emptyMap(), scene.lights) { model ->
      made++
      GltfModelEntity.create(scene.session, model)
    }
    // Wrong, then right on the same key before the red has gone: the red goes, the green stays.
    effects.light(60, onKey, 1f, KeyLight.WHITE_BAD)
    val red = scene.shown().single()
    scene.pass(40)
    effects.light(60, onKey, 1f, KeyLight.WHITE_OK)
    assertFalse(red.isEnabled())
    assertEquals(1, scene.shown().size)
    // The red light's blink was called off with it: it does not come back on.
    scene.pass(PianoStrikeEffects.BLINK_MS + PianoStrikeEffects.BLINK_GAP_MS)
    assertFalse(red.isEnabled())
    // More keys at once than there are lights of a kind: the oldest is moved to the newest key.
    for (key in 62..70 step 2) effects.light(key, onKey, 1f, KeyLight.WHITE_OK)
    assertEquals(PianoStrikeEffects.LIGHTS_AT_ONCE, scene.shown().size)
    assertEquals(PianoStrikeEffects.LIGHTS_AT_ONCE + 1, made)
    effects.hideAll()
    assertTrue(scene.shown().isEmpty())
    scene.controller.pause().stop().destroy()
  }

  @Test fun lightsAreBuiltAheadOfTimeWithTheSymbolsAndAModelTheDeviceLeftOutIsSimplyNotShown() {
    val scene = Scene()
    var made = 0
    // This device took everything but the red light for white keys and the cross.
    val lights = scene.lights - KeyLight.WHITE_BAD
    val models = scene.models - Strike.WRONG
    val effects = PianoStrikeEffects(scene.activity, scene.session, models, lights) { model ->
      made++
      GltfModelEntity.create(scene.session, model)
    }
    effects.prepare()
    scene.pass(3000)
    val ready = lights.keys.sumOf { it.atOnce } + models.keys.sumOf { it.atOnce }
    assertEquals(ready, made)
    assertTrue(scene.shown().isEmpty())
    effects.light(60, onKey, 1f, KeyLight.WHITE_BAD)
    effects.show(60, at, Strike.WRONG)
    assertTrue(scene.shown().isEmpty())
    // What it did take still shows.
    effects.light(61, onKey, 1f, KeyLight.BLACK_BAD)
    effects.light(62, onKey, 1f, KeyLight.WHITE_OK)
    assertEquals(2, scene.shown().size)
    assertEquals(ready, made)
    effects.clear()
    assertTrue(scene.session.scene.activitySpace.children.filterIsInstance<GltfModelEntity>().isEmpty())
    scene.controller.pause().stop().destroy()
  }

  @Test fun everyFingerOfEitherHandHasItsOwnSymbol() {
    val all = (1..5).map { Strike.finger(false, it)!! } + (1..5).map { Strike.finger(true, it)!! }
    assertEquals(10, all.toSet().size)
    assertEquals(Strike.FINGER_LEFT_1, Strike.finger(false, 1))
    assertEquals(Strike.FINGER_LEFT_5, Strike.finger(false, 5))
    assertEquals(Strike.FINGER_RIGHT_3, Strike.finger(true, 3))
    for (finger in 1..5) {
      assertEquals("strike_finger_left_$finger", Strike.finger(false, finger)!!.asset)
      assertEquals("strike_finger_right_$finger", Strike.finger(true, finger)!!.asset)
    }
    // A Letters round asks for no finger.
    assertNull(Strike.finger(true, 0))
    assertNull(Strike.finger(false, 6))
  }
}

