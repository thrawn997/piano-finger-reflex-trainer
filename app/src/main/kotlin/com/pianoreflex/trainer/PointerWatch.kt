package com.pianoreflex.trainer

import android.content.Context
import android.os.SystemClock
import android.view.PointerIcon

/**
 * Keeps the device's own pointer off what is only read while playing. Its white dot lands on whatever
 * surface of the app lies along a hand, and over the keys that is a distraction under the fingers.
 */
internal object PointerWatch {
  private var keyAt = 0L
  private val hidden = HashSet<String>()

  /** A key of the real piano has been played. */
  @JvmStatic @JvmOverloads fun key(now: Long = SystemClock.uptimeMillis()) {
    keyAt = now
  }

  /** Whether the keys are being played: one was within the last [PLAYING_MS]. */
  @JvmStatic @JvmOverloads fun playing(now: Long = SystemClock.uptimeMillis()) = keyAt != 0L && now - keyAt in 0..PLAYING_MS

  /**
   * The pointer a surface that is only read while playing should ask for: none while the keys are played,
   * and the device's own (null) otherwise. The log says so the first time each surface asks for none.
   */
  fun iconWhilePlaying(context: Context, what: String, now: Long = SystemClock.uptimeMillis()): PointerIcon? {
    if (!playing(now)) return null
    if (hidden.add(what)) DiagLog.log("studio", "$what asks for no pointer while the keys are played")
    return PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)
  }

  /** For tests: as if nothing had been played yet. */
  fun reset() {
    keyAt = 0L
    hidden.clear()
  }

  /** The keys count as being played for this long after one. */
  const val PLAYING_MS = 4000L
}
