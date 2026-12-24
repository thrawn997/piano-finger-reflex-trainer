package com.pianoreflex.trainer

import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PointerWatchTest {
  @Before fun fresh() {
    PointerWatch.reset()
    DiagLog.use(DiagLog(java.io.File.createTempFile("pointer", ".txt"), 200))
  }

  @After fun done() = DiagLog.use(null)

  @Test fun theCardAsksForNoPointerOnlyWhileTheKeysArePlayed() {
    val context = org.robolectric.RuntimeEnvironment.getApplication()
    assertNull("no key yet: the device's own pointer", PointerWatch.iconWhilePlaying(context, "the card at the keys", 500L))
    PointerWatch.key(1_000L)
    assertNotNull(PointerWatch.iconWhilePlaying(context, "the card at the keys", 1_000L + PointerWatch.PLAYING_MS))
    assertNotNull(PointerWatch.iconWhilePlaying(context, "the card at the keys", 2_000L))
    assertEquals("the log is told once", 1,
      DiagLog.shared().text().lines().count { it.contains("the card at the keys asks for no pointer while the keys are played") })
    assertNull("the keys have gone quiet: the pointer is back for a tap",
      PointerWatch.iconWhilePlaying(context, "the card at the keys", 1_001L + PointerWatch.PLAYING_MS))
  }
}
