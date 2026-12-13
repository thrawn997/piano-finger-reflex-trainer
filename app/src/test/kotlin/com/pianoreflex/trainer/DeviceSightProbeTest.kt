package com.pianoreflex.trainer

import android.content.Context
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
  private val prefs get() = app.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)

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

  @Test fun theDeviceIsAskedWhatItWillFollowOnceTheStudioHasStayedOpenAndOnlyOnce() {
    shadowOf(app.packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val from = mark()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    shadowOf(Looper.getMainLooper()).idle()
    // Not while the studio is opening.
    assertFalse(since(from).contains("sight:"))
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8100))
    val said = since(from)
    assertTrue(said, said.indexOf("the studio stayed open") in 0 until said.indexOf("sight: cameras"))
    assertTrue(said, said.contains("sight: a QR code: the device answered "))
    assertTrue(said, said.contains("sight: flat surfaces: the device answered "))
    assertEquals(prefs.getInt("sightProbeStarted", -1), prefs.getInt("sightProbeDone", -2))
    controller.pause().stop().destroy()

    // The next time the studio opens the cameras are listed again, but the device is not asked again.
    val again = mark()
    val second = Robolectric.buildActivity(MainActivity::class.java).setup()
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8200))
    assertTrue(since(again).contains("sight: cameras"))
    assertFalse(since(again).contains("sight: asking the device to follow"))
    second.pause().stop().destroy()
  }

  @Test fun anAppThatDidNotComeBackFromAskingDoesNotAskAgain() {
    shadowOf(app.packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val version = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(app.packageName, 0)).toInt()
    // What is left behind when the app dies in the asking.
    prefs.edit().putInt("sightProbeStarted", version).commit()
    val from = mark()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8200))
    val said = since(from)
    assertTrue(said, said.contains("sight: asking the device what it will follow did not finish last time"))
    assertFalse(said.contains("sight: asking the device to follow"))
    assertEquals(version, prefs.getInt("sightProbeDone", -1))
    controller.pause().stop().destroy()
  }
}
