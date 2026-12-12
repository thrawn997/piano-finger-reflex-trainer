package com.pianoreflex.trainer

import android.os.Looper
import android.widget.Button
import androidx.xr.scenecore.testing.SceneCoreTestRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The studio's models are loaded one after another in a fixed order: side by side has closed the app on the glasses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StudioModelsTest {
  @get:Rule val sceneTest = SceneCoreTestRule()

  @Test fun modelsAreLoadedInTheOrderTheyAlwaysWere() {
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    activity.findViewById<Button>(R.id.studioSpace).performClick()
    shadowOf(Looper.getMainLooper()).idle()
    // The log is shared between tests: only this opening of the studio counts, from its first model on.
    val log = DiagLog.shared().text().substringBeforeLast("models ready in")
    val names = Regex("loaded (\\S+) in \\d+ ms").findAll(log).map { it.groupValues[1] }.toList()
    val loaded = names.subList(names.indexOfLast { it.startsWith("case") }.coerceAtLeast(0), names.size)
    assertEquals(EXPECTED, loaded)
    controller.pause().stop().destroy()
  }

  private companion object {
    /** As recorded from the studio before loading moved into [StudioModels]. The test device reports an opaque display, so these are the dark models. */
    val EXPECTED = listOf(
      "case", "ivory", "ebony", "letters", "guide",
      "strike_tick", "strike_ok", "strike_miss", "strike_hand_left", "strike_hand_right",
      "strike_finger_left_1", "strike_finger_left_2", "strike_finger_left_3", "strike_finger_left_4", "strike_finger_left_5",
      "strike_finger_right_1", "strike_finger_right_2", "strike_finger_right_3", "strike_finger_right_4", "strike_finger_right_5",
      "strike_star", "key_white_ok", "key_white_bad", "key_black_ok", "key_black_bad",
      "key_white_hand", "key_white_quick", "key_white_reflex", "flash_white_ok", "flash_white_bad",
      "flash_black_ok", "flash_black_bad", "alcove",
    )
  }
}
