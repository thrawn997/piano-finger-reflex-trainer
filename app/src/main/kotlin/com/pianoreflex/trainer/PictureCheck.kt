package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import java.util.Locale

/**
 * Measures, by the player's own eye, how far the picture sits from the keys. The guide is drawn from
 * fingertips as the device follows them, and two errors lie between that and what is seen: where the
 * device has a fingertip against the real finger, and where the lenses show a point against where it
 * is. Neither is in any log. Both are measured together by drawing a line down the middle of a white
 * key, having the key pressed with the fingertip on the line as it is seen, and reading where the
 * device has that fingertip: the gap between the line and the fingertip is the whole of it.
 *
 * The check itself only measures. The guide then draws everything at the keys moved by the average it
 * found, if the presses agreed well enough, and checks the hands against the keys as before.
 */
internal class PictureCheck(val keys: List<Int>) {
  /** One key pressed on its line: how far the fingertip was from the line along the keys, to the right being positive, and how far behind where the keys were lined up. */
  data class Press(val white: Int, val alongMm: Float, val backMm: Float)

  /** The presses taken together: the middle of them, and how far apart the furthest two were. */
  data class Result(val presses: Int, val alongMm: Float, val alongSpreadMm: Float, val backMm: Float, val backSpreadMm: Float) {
    fun line() = String.format(Locale.US,
      "picture check: %d keys, fingertip on average %+.1f mm along the keys from the line (spread %.1f mm), %+.1f mm back (spread %.1f mm)",
      presses, alongMm, alongSpreadMm, backMm, backSpreadMm)
  }

  private val taken = mutableListOf<Press>()
  val presses: List<Press> get() = taken

  /** Presses of the lit key where no fingertip could be read, for the log. */
  var unread = 0
    private set

  /** The white key whose line is up now; null once every key has been pressed. */
  val current: Int? get() = keys.getOrNull(taken.size)

  /** The fingertip [tip] as the lit key went down, measured against the keys as lined up in [span]. */
  fun pressed(span: KeyboardSpan, tip: Vector3): Press? {
    val white = current ?: return null
    val pitchMm = span.keyScale * KeyboardSpan.FULL_SIZE_PITCH * 1000f
    val press = Press(white, span.keysFrom(StudioKeys.semitoneOfWhite(white), tip.x, tip.z) * pitchMm, span.aside(white, tip)[1] * pitchMm)
    taken.add(press)
    return press
  }

  fun unread() { unread++ }

  fun result(): Result? {
    if (taken.isEmpty() || current != null) return null
    val along = taken.map { it.alongMm }
    val back = taken.map { it.backMm }
    return Result(taken.size, along.average().toFloat(), along.max() - along.min(), back.average().toFloat(), back.max() - back.min())
  }

  companion object {
    /** How long the card says what was found before the round's own card comes back. */
    const val TOLD_MS = 6000L
    /** Presses further apart than this along the keys, in millimetres, are not steady enough to draw by. */
    const val STEADY_MM = 6f
    /** The most everything is ever drawn moved, in millimetres: half a white key. More than that is not the picture, it is the lining up. */
    const val MOST_MM = 12f
    /** With no key pressed for this long the check is given up. */
    const val IDLE_MS = 60_000L

    /**
     * Three white keys to press: one near each end of the lined-up keys and one in the middle. The
     * two Cs themselves are left out, being where the fingertips were when the keys were lined up.
     */
    fun keysFor(span: KeyboardSpan): List<Int> = listOf(span.first + 2, (span.first + span.last) / 2, span.last - 2).distinct()

    fun line(press: Press, right: Boolean, finger: Int) = String.format(Locale.US,
      "picture check: key %d, fingertip %+.1f mm along the keys from the line, %+.1f mm back, %s finger %d",
      StudioKeys.semitoneOfWhite(press.white), press.alongMm, press.backMm, if (right) "right" else "left", finger)
  }
}
