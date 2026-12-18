package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-logic tap-to-the-beat timing offset calibration.
 *
 * Sign convention: a positive [offsetMs] means audio output and/or MIDI input lag behind the
 * metronome clock, so a player tapping right on the audible beat arrives [offsetMs] late. Timed
 * drills and songs subtract [offsetMs] from press arrival times before comparing against the beat.
 */
object TimingCalibration {
  const val PREF_KEY = "timingOffsetMs"
  const val MIN_OFFSET_MS = -250
  const val MAX_OFFSET_MS = 250
  const val STEP_MS = 5
  const val BPM = 90
  const val WARMUP_BEATS = 2
  const val MEASURED_BEATS = 8
  const val TOTAL_BEATS = WARMUP_BEATS + MEASURED_BEATS
  const val MIN_SAMPLES = 4
  /** Median absolute deviation above this says taps were too unsteady to save reliably. */
  const val MAX_SPREAD_MS = 85
  /** Taps farther than this from the nearest beat are treated as stray taps and ignored. */
  const val OUTLIER_MS = 300
  /** Short lead before the first calibration click starts. */
  const val LEAD_MS = 450L

  @JvmStatic fun clamp(ms: Int): Int = ms.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

  @JvmStatic fun nudge(currentMs: Int, deltaSteps: Int): Int = clamp(currentMs + deltaSteps * STEP_MS)

  @JvmStatic @JvmOverloads fun beatMs(bpm: Int = BPM): Double = 60_000.0 / bpm

  @JvmStatic @JvmOverloads fun beatAt(firstBeatAt: Long, beatIndex: Int, bpm: Int = BPM): Long =
    firstBeatAt + (beatIndex * beatMs(bpm)).roundToLong()

  /**
   * Finds the beat index in `0 until beatCount` nearest to [tapAt] and its signed offset in ms
   * (`tapAt - beatTime`, positive when late), or null when farther than [OUTLIER_MS] from every beat.
   */
  @JvmStatic @JvmOverloads
  fun nearestBeatOffset(tapAt: Long, firstBeatAt: Long, bpm: Int = BPM, beatCount: Int = TOTAL_BEATS): Pair<Int, Int>? {
    if (beatCount <= 0 || bpm <= 0) return null
    val beat = beatMs(bpm)
    val approx = ((tapAt - firstBeatAt) / beat).roundToInt().coerceIn(0, beatCount - 1)
    var bestIdx = -1
    var bestSigned = 0
    var bestAbs = Int.MAX_VALUE
    for (idx in (approx - 1).coerceAtLeast(0)..(approx + 1).coerceAtMost(beatCount - 1)) {
      val signed = (tapAt - beatAt(firstBeatAt, idx, bpm)).toInt()
      val dist = abs(signed)
      if (dist <= OUTLIER_MS && dist < bestAbs) {
        bestIdx = idx
        bestSigned = signed
        bestAbs = dist
      }
    }
    return if (bestIdx >= 0) bestIdx to bestSigned else null
  }

  data class Result(
    val offsetMs: Int,
    val spreadMs: Int,
    val samples: Int,
    val steady: Boolean
  )

  /** Collects taps across one calibration click pass, ignoring warm-up beats and outliers. */
  class Session @JvmOverloads constructor(
    val firstBeatAt: Long,
    val bpm: Int = BPM,
    val warmupBeats: Int = WARMUP_BEATS,
    val totalBeats: Int = TOTAL_BEATS
  ) {
    private val byBeat = HashMap<Int, Int>()

    val targetCount: Int get() = (totalBeats - warmupBeats).coerceAtLeast(0)
    val measuredCount: Int get() = byBeat.size

    /**
     * Records a tap at [tapAtMs]. Returns the 0-based beat index if counted toward calibration,
     * `-1` if it landed on a warm-up beat, or `null` if it was too far from any beat.
     */
    fun recordTap(tapAtMs: Long): Int? {
      val match = nearestBeatOffset(tapAtMs, firstBeatAt, bpm, totalBeats) ?: return null
      val (beat, offset) = match
      if (beat < warmupBeats) return -1
      val existing = byBeat[beat]
      if (existing == null || abs(offset) < abs(existing)) {
        byBeat[beat] = offset
      }
      return beat
    }

    /** Computes the calibrated median offset and spread, or null if fewer than [MIN_SAMPLES] taps were measured. */
    fun finish(): Result? {
      if (byBeat.size < MIN_SAMPLES) return null
      val sorted = byBeat.values.sorted()
      val median = median(sorted)
      val deviations = sorted.map { abs(it - median) }.sorted()
      val spread = median(deviations)
      return Result(
        offsetMs = clamp(median),
        spreadMs = spread,
        samples = sorted.size,
        steady = spread <= MAX_SPREAD_MS
      )
    }

    private fun median(sorted: List<Int>): Int {
      val n = sorted.size
      return if (n % 2 == 1) sorted[n / 2] else ((sorted[n / 2 - 1] + sorted[n / 2]) / 2.0).roundToInt()
    }
  }
}
