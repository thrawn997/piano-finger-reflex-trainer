package com.pianoreflex.trainer

import android.content.Context
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The recorded instruments as the app reads them, out of its own package. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SoundsTest {
  private val assets get() = (RuntimeEnvironment.getApplication() as Context).assets

  /** The app writes to the log that is there, and one of ten lines would soon have lost what the next test looks for. */
  @After fun done() = DiagLog.use(null)

  @Test
  fun theInstrumentsComeWithTheAppAndTheLogSaysHowLongTheyTook() {
    DiagLog.use(DiagLog(null, 10))
    for (name in listOf("piano", "piano-soft", "celesta", "bass", "tines", "harp", "strings", "kit")) {
      assertNotNull(name, Sounds.open(assets, name)?.take(if (name == "kit") 38 else 60))
      assertTrue(DiagLog.shared().text().contains("the recorded $name is read, in "))
    }
  }

  @Test
  fun oneThatIsNotThereIsLeftToTheSines() {
    DiagLog.use(DiagLog(null, 10))
    assertNull(Sounds.open(assets, "organ"))
    assertTrue(DiagLog.shared().text().contains("the recorded organ cannot be read"))
  }
}
