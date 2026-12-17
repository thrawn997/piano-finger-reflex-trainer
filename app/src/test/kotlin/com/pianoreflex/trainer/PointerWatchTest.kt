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
  private fun said() = DiagLog.shared().text().lines().filter { it.contains("the device's pointer is on") }

  @Before fun fresh() {
    PointerWatch.reset()
    DiagLog.use(DiagLog(java.io.File.createTempFile("pointer", ".txt"), 200))
  }

  @After fun done() = DiagLog.use(null)

  @Test fun aPointerOnASurfaceWhileKeysArePlayedIsNamedInTheLog() {
    val before = said().size
    // A pointer with no key played, and a key with the pointer long gone, say nothing.
    PointerWatch.over("the card at the keys", 1_000L)
    PointerWatch.key(1_000L + PointerWatch.NEAR_MS + 1)
    assertEquals(before, said().size)
    // The pointer comes to a surface just after a key: it is named.
    PointerWatch.over("a key of the virtual keyboard, which is put away", 3_000L)
    assertEquals(before + 1, said().size)
    assertTrue(said().last().contains("a key of the virtual keyboard, which is put away while the keys are played"))
    // More keys under the same pointer are counted, but the log is told no more than once in a while.
    PointerWatch.key(3_200L)
    PointerWatch.key(3_400L)
    assertEquals(before + 1, said().size)
    PointerWatch.over("the app's own window", 3_000L + PointerWatch.GAP_MS)
    PointerWatch.key(3_000L + PointerWatch.GAP_MS + 10)
    assertEquals(before + 2, said().size)
    assertTrue(said().last().contains("so far a key of the virtual keyboard, which is put away 3, the app's own window 1"))
  }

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
