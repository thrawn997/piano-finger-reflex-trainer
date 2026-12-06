package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import kotlin.math.hypot

/** One C captured on the physical keyboard, in perception-space metres. */
internal data class GuidePoint(val midi: Int, val tip: Vector3)

/** The measured line along the fronts of the white keys. No estimates beyond the two played Cs. */
internal class KeyboardSpan private constructor(private val low: GuidePoint, private val high: GuidePoint) {
  val first = low.midi / 12 * 7
  val last = high.midi / 12 * 7

  fun markerAt(white: Int): Vector3 {
    require(white in first..last)
    val fraction = (white - first).toFloat() / (last - first)
    return low.tip + (high.tip - low.tip) * fraction + Vector3(0f, .018f, 0f)
  }

  companion object {
    fun measure(low: GuidePoint, high: GuidePoint): KeyboardSpan? {
      if (low.midi !in 0..127 || high.midi !in 0..127 || high.midi <= low.midi ||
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
