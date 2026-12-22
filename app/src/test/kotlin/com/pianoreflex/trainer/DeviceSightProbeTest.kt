package com.pianoreflex.trainer

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Looper
import androidx.xr.scenecore.testing.SceneCoreTestRule
import java.time.Duration
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowCameraCharacteristics

/** What the glasses give the app to see the room with is written down once, and never at the cost of the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceSightProbeTest {
  @get:Rule val sceneTest = SceneCoreTestRule()

  private val app get() = RuntimeEnvironment.getApplication()

  /** The lines written since [mark], which the test writes first: the log is shared and drops its oldest lines. */
  private fun since(mark: String) = DiagLog.shared().text().substringAfterLast(mark)
  private fun mark() = ("sight test begins " + System.nanoTime()).also { DiagLog.log("test", it) }

  @Test fun aDeviceWithNoCameraSaysSoAndOneFacingTheRoomIsDescribed() {
    assertEquals("sight: cameras none listed; permission to use a camera no", DeviceSightProbe.cameras(app))

    val facts = ShadowCameraCharacteristics.newCameraCharacteristics()
    shadowOf(facts).set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK)
    shadowOf(app.getSystemService(CameraManager::class.java)).addCamera("0", facts)
    assertEquals("sight: cameras 0 facing the room, no frame size given, lens measurements not given, place on the device not given; " +
      "permission to use a camera no", DeviceSightProbe.cameras(app))
  }

  @Test fun theFeaturesThatBearOnSeeingTheRoomAreNamedAndTheRestLeftOut() {
    // A device that lists nothing is written down as that.
    assertEquals("sight: device features none that bear on it", DeviceSightProbe.features(app))
    for (name in listOf("android.hardware.camera", "android.software.xr.api.spatial", "android.hardware.bluetooth_le")) {
      shadowOf(app.packageManager).addSystemAvailableFeature(android.content.pm.FeatureInfo().apply { this.name = name })
    }
    val said = DeviceSightProbe.features(app)
    assertTrue(said, said.startsWith("sight: device features "))
    assertTrue(said, said.contains("android.hardware.camera") && said.contains("android.software.xr.api.spatial"))
    assertFalse(said, said.contains("bluetooth"))
  }

  @Test fun bothLinesAreWrittenOnceTheStudioHasStayedOpenAndNotBefore() {
    shadowOf(app.packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val from = mark()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    shadowOf(Looper.getMainLooper()).idle()
    assertFalse(since(from).contains("sight:"))
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8100))
    val said = since(from)
    assertTrue(said, said.indexOf("the studio stayed open") in 0 until said.indexOf("sight: cameras"))
    assertTrue(said, said.contains("sight: device features "))
    controller.pause().stop().destroy()
  }

  /** A long session drops what was written as the studio opened; the head of the log still says it. */
  @Test fun theHeadOfTheLogStillHasTheseFactsAfterALongSessionHasDroppedTheirLines() {
    shadowOf(app.packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    shadowOf(Looper.getMainLooper()).idle()
    val early = activity.diagnosticHeader()
    assertTrue(early, early.contains("not yet known to stay open"))
    assertFalse(early, early.contains("sight:"))

    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8100))
    repeat(DiagLog.MAX_LINES + 100) { DiagLog.log("test", "a line of a long session $it") }
    assertFalse(DiagLog.shared().text().contains("sight: cameras"))
    assertFalse(DiagLog.shared().text().contains("the studio stayed open"))
    val head = activity.diagnosticHeader()
    assertTrue(head, head.contains(", stayed open"))
    assertFalse(head, head.contains("not yet known to stay open"))
    assertTrue(head, head.contains("\nsight: cameras "))
    assertTrue(head, head.contains("\nsight: device features "))
    assertTrue(head, head.endsWith("---- oldest first, newest last ----\n"))
    controller.pause().stop().destroy()
  }
}
