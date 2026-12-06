package com.pianoreflex.trainer

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.atan2

/** One C captured on the physical keyboard, in perception-space metres. */
internal data class GuidePoint(val midi: Int, val tip: Vector3)

/** The measured line along the fronts of the white keys. No estimates beyond the two played Cs. */
internal class KeyboardSpan private constructor(private val low: GuidePoint, private val high: GuidePoint) {
  val first = low.midi / 12 * 7
  val last = high.midi / 12 * 7

  private val across = high.tip - low.tip
  private val width = hypot(across.x, across.z)
  // Away from the seated pianist, perpendicular to the line between the two Cs.
  private val back = Vector3(across.z / width, 0f, -across.x / width)
  private val tilt = Quaternion.fromEulerAngles(-38f, Math.toDegrees(atan2(-across.z, across.x).toDouble()).toFloat(), 0f)

  private fun keyAt(white: Float) = low.tip + across * ((white - first) / (last - first))

  fun markerAt(white: Int): Vector3 {
    require(white in first..last)
    return keyAt(white.toFloat()) + Vector3.Up * .018f
  }

  val promptPose = Pose(keyAt((first + last) / 2f) + back * .095f + Vector3.Up * .070f, tilt)

  fun strikePose(midi: Int): Pose? {
    if (midi !in low.midi..high.midi) return null
    val white = StudioKeys.whiteIndex(midi)
    val at = if (white >= 0) keyAt(white.toFloat())
      else keyAt(StudioKeys.whiteIndex(midi - 1) + .5f) + back * .060f + Vector3.Up * .012f
    return Pose(at + Vector3.Up * .029f, tilt)
  }

  fun needsOtherOctave(white: Int, direction: Int): Boolean {
    val other = white - 7 * direction
    return white in first..last && white + 4 * direction !in first..last &&
      other in first..last && other + 4 * direction in first..last
  }

  companion object {
    fun measure(low: GuidePoint, high: GuidePoint): KeyboardSpan? {
      if (low.midi !in 0..127 || high.midi !in 0..127 || high.midi - low.midi !in 1..24 ||
          low.midi % 12 != 0 || high.midi % 12 != 0) return null
      val delta = high.tip - low.tip
      val steps = (high.midi - low.midi) / 12 * 7
      val length = hypot(delta.x, delta.z)
      // Covers mini and full-sized keys. Reject a stale fingertip, a tracking jump or hands at different heights.
      if (length / steps !in .014f.. .031f || !delta.y.isFinite() || abs(delta.y) > .012f + length * .12f) return null
      return KeyboardSpan(low, high)
    }
  }
}

/** The same white-key numbering as MIDI input to the round, starting at MIDI 0 = white key 0. */
internal sealed class GuideCue {
  object Endpoints : GuideCue()
  object Clear : GuideCue()
  data class Single(val white: Int) : GuideCue()
  data class Note(val degree: Int, val roomForRun: Int, val alreadyPlayed: Int) : GuideCue()

  fun keys(span: KeyboardSpan): List<Int> = when (this) {
    Endpoints -> listOf(span.first, span.last)
    Clear -> emptyList()
    is Single -> listOf(white).filter { it in span.first..span.last }
    is Note -> (span.first..span.last).filter {
      it % 7 == degree && it != alreadyPlayed && it + roomForRun in span.first..span.last
    }
  }
}

/** Reject motion and missing or stale tracking during a MIDI calibration press. */
internal class IndexHold(private val pressedAt: Long) {
  private val samples = mutableListOf<Vector3>()
  private var valid = true

  fun sample(tip: Vector3?, observedAt: Long) {
    if (tip == null || observedAt < pressedAt - 80 || !tip.x.isFinite() || !tip.y.isFinite() || !tip.z.isFinite()) {
      valid = false
    } else {
      if (samples.any { (tip - it).length > .008f }) valid = false
      samples.add(tip)
    }
  }

  fun center(): Vector3? =
    if (valid && samples.size >= 4) samples.reduce { a, b -> a + b } / samples.size.toFloat() else null
}
