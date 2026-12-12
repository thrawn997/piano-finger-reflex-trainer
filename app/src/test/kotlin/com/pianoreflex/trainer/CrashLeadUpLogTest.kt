package com.pianoreflex.trainer

import android.os.Looper
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.testing.SceneCoreTestRule
import com.google.android.material.navigation.NavigationBarView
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

/** A log from a launch that ended in a crash has to say what the studio was told just before. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrashLeadUpLogTest {
  @get:Rule val sceneTest = SceneCoreTestRule()

  @Test fun theLogSaysWhenThePracticePageLeavesAnOpenStudioAndThatTheKeysWereRecalledOutOfView() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    shadowOf(Looper.getMainLooper()).idle()
    val activity = controller.get()
    val studio = getField<SpatialStudio>(activity, "studio")
    val guide = getField<RealPianoGuide>(studio, "guide")
    fun log() = DiagLog.shared().text()
    assertFalse(log().contains("the Practice page went out of view"))

    val pages = activity.findViewById<NavigationBarView>(R.id.nav)
    pages.selectedItemId = R.id.nav_progress
    shadowOf(Looper.getMainLooper()).idle()
    assertTrue(log().contains("the Practice page went out of view with the studio open"))

    assertTrue(guide.remembered(GuidePoint(48, Vector3(-.2f, .8f, -.5f)), GuidePoint(72, Vector3(.2f, .8f, -.5f))))
    assertTrue(log().lines().any { it.contains("real key guide drawn where the keys were last time") && it.contains(", while out of view") })

    pages.selectedItemId = R.id.nav_practice
    shadowOf(Looper.getMainLooper()).idle()
    assertTrue(log().contains("the Practice page is in view again"))
    controller.pause().stop().destroy()
  }
}
