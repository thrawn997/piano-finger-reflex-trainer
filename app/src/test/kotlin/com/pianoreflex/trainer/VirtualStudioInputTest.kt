package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.InputEvent
import androidx.xr.scenecore.InteractableComponent
import androidx.xr.scenecore.scene
import androidx.xr.scenecore.testing.InteractableComponentTester
import androidx.xr.scenecore.testing.SceneCoreTestRule
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.getField

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VirtualStudioInputTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  @get:Rule val sceneTest = SceneCoreTestRule()

  class TestActivity : MainActivity() {
    val played = mutableListOf<Int>()
    var logRequests = 0
    override fun updateLogCopy() { logRequests++; super.updateLogCopy() }
    override fun handsRunning() = true
    override fun playStudioKey(semitone: Int, whiteIndex: Int) {
      played.add(semitone)
      super.playStudioKey(semitone, whiteIndex)
    }
  }

  @Test fun keyLightsFollowRepeatedOverlappingAndBlackKeyPresses() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(TestActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    activity.findViewById<Button>(R.id.studioSpace).performClick()
    clock.idle()
    val studio = getField<SpatialStudio>(activity, "studio")
    val board = getField<GltfModelEntity>(studio, "piano")
    fun lights(note: String) = board.children.single { it.contentDescription == note }.children.filter { it.isEnabled() }
    studio.flash(0, true)
    val first = lights("C4").single()
    studio.flash(1, true)
    assertTrue(first.isEnabled())
    assertEquals(1, lights("D4").size)
    studio.flash(0, false)
    assertFalse(first.isEnabled())
    assertEquals(1, lights("C4").size)
    studio.flash(2, true)
    assertSame(first, lights("E4").single())
    studio.flashSemitone(1, false)
    assertEquals(1, lights("C sharp4").size)
    clock.idleFor(Duration.ofMillis(400))
    for (note in listOf("C4", "D4", "E4", "C sharp4")) assertTrue(lights(note).isEmpty())
    controller.pause().stop().destroy()
  }

  @Test fun partialHandCanPlaceAndPlayAKeyAfterHidingItMidPinch() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(TestActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    click(R.id.studioSpace)
    val studio = getField<SpatialStudio>(activity, "studio")
    val session = runBlocking { (Session.create(activity as Context) as SessionCreateSuccess).session }
    val board = getField<GltfModelEntity>(studio, "piano")
    val key = board.children.single { it.contentDescription == "C4" }
    val tester = sceneTest.createTester<InteractableComponentTester>(key.getComponentsOfType(InteractableComponent::class.java).single())
    fun point(action: InputEvent.Action) {
      tester.triggerOnInputEvent(InputEvent(InputEvent.Source.HANDS, InputEvent.Pointer.RIGHT, SystemClock.uptimeMillis(),
        Vector3.Zero, Vector3.Forward, action))
      clock.idle()
    }
    val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
    fun joint(index: Int, position: Vector3) {
      joints[index * 3] = position.x
      joints[index * 3 + 1] = position.y
      joints[index * 3 + 2] = position.z
    }
    fun indexAt(position: Vector3) {
      joint(HandTracker.TIPS[1], position)
      studio.onHand(true, true, joints)
    }
    click(R.id.btnStart)
    joint(HandTracker.WRIST, Vector3(.1f, .8f, -.3f))
    indexAt(Vector3(.1f, .8f, -.45f))
    click(R.id.studioReach)
    clock.idleFor(Duration.ofMillis(3200))
    assertEquals(session.scene.activitySpace, board.parent)

    point(InputEvent.Action.DOWN)
    assertEquals(listOf(0), activity.played)
    assertTrue(key.getPose().translation.y < 0f)
    val beforeHide = activity.logRequests
    click(R.id.studioInstrument) // The runtime never delivered UP.
    assertEquals(beforeHide + 1, activity.logRequests)
    point(InputEvent.Action.DOWN)
    assertEquals(listOf(0), activity.played)
    click(R.id.studioInstrument)
    assertEquals(0f, key.getPose().translation.y, .0001f)
    clock.idleFor(Duration.ofMillis(250))
    val from = session.scene.perceptionSpace
    fun fingerHeight(y: Float) = indexAt(board.transformPositionTo(Vector3(StudioKeys.whiteX(0), y, .06f), from))
    fingerHeight(StudioKeys.WHITE_TOP + .035f)
    fingerHeight(StudioKeys.WHITE_TOP - .012f)
    assertEquals(listOf(0, 0), activity.played)
    point(InputEvent.Action.DOWN) // A pointer event for this same fingertip must not double-play it.
    assertEquals(listOf(0, 0), activity.played)
    click(R.id.btnStart)
    val record = DiagLog.shared().text()
    assertTrue(record.contains("24/24 keys accept pointer input, 2 pointer downs, 1 played"))
    assertTrue(record.contains("placed at hands=true"))
    assertTrue(record.contains("1 fingertip presses"))
    controller.pause().stop().destroy()
  }

  @Test fun enteringStudioLogsStartUpTimeAndSurfacesItInSummary() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(TestActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    activity.findViewById<Button>(R.id.studioSpace).performClick()
    clock.idle()
    val studio = getField<SpatialStudio>(activity, "studio")
    val record = DiagLog.shared().text()
    assertTrue("expected studio start-up log line in:\n$record",
      record.contains("studio start-up: ") && record.contains("from full-space request to first model shown"))
    assertTrue("expected breakdown in:\n$record",
      record.contains("full space ") && record.contains("models ") && record.contains("scene "))
    assertTrue("expected start-up time in summary: ${studio.summary()}",
      studio.summary().contains("start-up "))
    controller.pause().stop().destroy()
  }
}
