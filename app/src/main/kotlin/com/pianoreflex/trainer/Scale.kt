package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One octave of C major up and back with the standard fingering, and what a playing of it shows:
 * how even the timing and the striking were, how smoothly one key followed another, and what
 * happened at the two places where the thumb passes under or the third finger passes over.
 */
object Scale {
  const val NOTES = 15
  private val WHITE_STEPS = intArrayOf(0, 2, 4, 5, 7, 9, 11, 12)
  private val RIGHT_FINGERS = intArrayOf(1, 2, 3, 1, 2, 3, 4, 5, 4, 3, 2, 1, 3, 2, 1)
  private val LEFT_FINGERS = intArrayOf(5, 4, 3, 2, 1, 3, 2, 1, 2, 3, 1, 2, 3, 4, 5)

  /** The mark: timing this even, the crossing notes this near the run's mean strength, and keys this close together. */
  const val MARK_EVENNESS = 85
  const val MARK_CROSSING_STRENGTH = 15
  const val MARK_GAP_MS = 40
  const val MARK_RUNS = 3
  const val MIN_BPM = 60
  const val MAX_BPM = 80
  const val STEP_BPM = 4

  /** The fifteen keys in order: the right hand from middle C, the left from the C below it. */
  @JvmStatic fun keys(right: Boolean): IntArray {
    val low = if (right) 60 else 48
    return IntArray(NOTES) { low + WHITE_STEPS[if (it < 8) it else 14 - it] }
  }

  @JvmStatic fun fingers(right: Boolean): IntArray = (if (right) RIGHT_FINGERS else LEFT_FINGERS).clone()

  /**
   * The steps played just after the hand has moved: the thumb passed under, or the third finger
   * passed over. They are where the finger number does not follow on from the one before.
   */
  @JvmStatic fun crossings(right: Boolean): IntArray {
    val f = fingers(right)
    return (1 until NOTES).filter { abs(f[it] - f[it - 1]) != 1 }.toIntArray()
  }

  class Press(val on: Long, val midi: Int, val velocity: Int) {
    /** When the key came up, or -1 while it is still down. */
    var off: Long = -1L
    /** The finger the glasses saw, or 0 when they did not see it surely. */
    var finger: Int = 0
  }

  /** A run that was played through, key for key. */
  class Run(val right: Boolean, val presses: List<Press>, val end: Long) {
    init { require(presses.size == NOTES) { "a run is $NOTES notes" } }

    val durationMs: Int get() = (presses.last().on - presses.first().on).toInt()

    /** How evenly spaced the notes were, as Runs measures it: 100 is perfectly steady. */
    val timingEvenness: Int get() = Progress.evenness(LongArray(NOTES) { presses[it].on })

    private val strengths: List<Int> get() = presses.map { it.velocity }.filter { it > 0 }

    /** How evenly the keys were struck, or -1 when strength was not given. */
    val strikeEvenness: Int get() {
      val v = strengths
      if (v.size < NOTES) return -1
      val mean = v.average()
      val dev = sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size)
      return (100 - 100 * dev / mean).roundToInt().coerceIn(0, 100)
    }

    /** From each key's release to the next key's press, in ms: negative where the two overlapped. A key not yet released counts as held to the end. */
    val gaps: List<Int> get() = (0 until NOTES - 1).map { i ->
      val up = if (presses[i].off >= presses[i].on) presses[i].off else end
      (presses[i + 1].on - up).toInt()
    }

    /** The median of [gaps], or null when no key releases were heard at all (an on-screen keyboard, say). */
    val medianGap: Int? get() = if (presses.none { it.off >= 0 }) null else gaps.sorted()[gaps.size / 2]

    /** How much longer the hand took to reach the crossing notes than the other notes, in percent: 20 is a fifth slower. */
    val crossingTime: Int get() {
      val cross = crossings(right).toSet()
      val into = (1 until NOTES).map { it to (presses[it].on - presses[it - 1].on).toDouble() }
      val at = into.filter { it.first in cross }.map { it.second }.average()
      val rest = into.filter { it.first !in cross }.map { it.second }.average()
      return if (rest <= 0) 0 else ((at / rest - 1) * 100).roundToInt()
    }

    /** How much harder the crossing notes were struck than the run's mean, in percent, or null when strength was not given. */
    val crossingStrength: Int? get() {
      if (strengths.size < NOTES) return null
      val mean = strengths.average()
      val at = crossings(right).map { presses[it].velocity }.average()
      return ((at / mean - 1) * 100).roundToInt()
    }

    /** The first step whose finger was seen and was not the written one, or -1. */
    val wrongFingerStep: Int get() {
      val f = fingers(right)
      return presses.indices.firstOrNull { presses[it].finger > 0 && presses[it].finger != f[it] } ?: -1
    }

    val fingersSeen: Int get() = presses.count { it.finger > 0 }
    val clean: Boolean get() = wrongFingerStep < 0

    /** What keeps this run from the mark, in the order it would be worked on, or null when nothing does. */
    val lack: Lack? get() = when {
      !clean -> Lack.FINGER
      timingEvenness < MARK_EVENNESS -> Lack.TIMING
      crossingStrength?.let { abs(it) > MARK_CROSSING_STRENGTH } == true -> Lack.CROSSING
      medianGap?.let { it > MARK_GAP_MS } == true -> Lack.DETACHED
      else -> null
    }
  }

  enum class Lack { FINGER, TIMING, CROSSING, DETACHED }
}
