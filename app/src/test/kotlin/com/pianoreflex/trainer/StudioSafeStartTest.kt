package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.xr.scenecore.GltfModelEntity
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
import org.robolectric.util.ReflectionHelpers.getField

/** A studio that closes the app as it opens must not be opened again by itself, or the app could never be used. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StudioSafeStartTest {
  @get:Rule val sceneTest = SceneCoreTestRule()

  private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
  private fun unsettled() = prefs.getBoolean("studioUnsettled", false)
  private fun board(activity: MainActivity) = getField<GltfModelEntity?>(getField<SpatialStudio>(activity, "studio"), "piano")

  private fun launch(): Pair<org.robolectric.android.controller.ActivityController<MainActivity>, MainActivity> {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    shadowOf(Looper.getMainLooper()).idle()
    return controller to controller.get()
  }

  @Test fun theStudioOpensOnLaunchAndIsKnownSafeOnceItHasStayedOpen() {
    val (controller, activity) = launch()
    assertNotNull(board(activity))
    // Until it has stayed open a while, a launch that ended here would be taken for one the studio ended.
    assertTrue(unsettled())
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8100))
    assertFalse(unsettled())
    controller.pause().stop().destroy()
  }

  @Test fun afterTheStudioClosedTheAppItIsNotOpenedOnLaunchButTheButtonStillOpensIt() {
    // What a launch leaves behind when the app dies as the studio opens.
    prefs.edit().putBoolean("studioUnsettled", true).commit()
    val (controller, activity) = launch()
    assertNull(board(activity))
    assertEquals(activity.getString(R.string.studio_not_reopened), activity.findViewById<TextView>(R.id.studioStatus).text.toString())
    assertTrue(DiagLog.shared().text().contains("the studio did not stay open last time: not opened on launch"))
    assertTrue(unsettled())

    activity.findViewById<Button>(R.id.studioSpace).performClick()
    shadowOf(Looper.getMainLooper()).idle()
    assertNotNull(board(activity))
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8100))
    assertFalse(unsettled())
    controller.pause().stop().destroy()
  }

  @Test fun leavingTheStudioWithTheAppRunningClearsTheNoteAtOnce() {
    val (controller, activity) = launch()
    assertTrue(unsettled())
    activity.findViewById<Button>(R.id.studioSpace).performClick()
    shadowOf(Looper.getMainLooper()).idle()
    assertFalse(unsettled())
    controller.pause().stop().destroy()
  }
}
