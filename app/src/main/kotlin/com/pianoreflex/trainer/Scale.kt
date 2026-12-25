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
  /** Striking at least this even: strike strength varying by a fifth of its mean or less. */
  const val MARK_STRIKING = 80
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

  /** The ways of playing it: one hand alone, or the two together moving apart from middle C or side by side an octave apart. */
  enum class Pattern(val together: Boolean) {
    RIGHT(false), LEFT(false), OUTWARD(true), PARALLEL(true);

    /** Runs in a row that make the mark. */
    val markRuns: Int get() = if (together) MARK_RUNS_TOGETHER else MARK_RUNS
    val minBpm: Int get() = if (together) MIN_BPM_TOGETHER else MIN_BPM
    val stepBpm: Int get() = if (together) STEP_BPM_TOGETHER else STEP_BPM

    /** The click nearest [bpm] that this way of playing offers; 0 is no click. */
    fun tempo(bpm: Int): Int =
      if (bpm <= 0) 0 else (minBpm + ((bpm - minBpm).coerceAtLeast(0) + stepBpm / 2) / stepBpm * stepBpm).coerceIn(minBpm, MAX_BPM)
    fun slower(bpm: Int): Int = if (bpm <= minBpm) 0 else tempo(bpm - stepBpm)
    fun faster(bpm: Int): Int = if (bpm <= 0) minBpm else tempo(bpm + stepBpm)
  }

  /** The mark with the hands together: the hands this close, timing this even, at this pace or quicker. */
  const val MARK_HANDS_GAP_MS = 60
  const val MARK_EVENNESS_TOGETHER = 80
  const val MARK_PACE = 50
  const val MARK_RUNS_TOGETHER = 2
  const val MIN_BPM_TOGETHER = 50
  const val STEP_BPM_TOGETHER = 5

  /** The left hand's fifteen keys when the hands play together. Moving outward it starts on middle C, which the right thumb shares, and goes down. */
  @JvmStatic fun leftKeys(pattern: Pattern): IntArray =
    if (pattern == Pattern.OUTWARD) IntArray(NOTES) { 60 - WHITE_DOWN[if (it < 8) it else 14 - it] } else keys(false)

  /** The right hand's keys in every pattern it plays in. */
  @JvmStatic fun rightKeys(): IntArray = keys(true)

  /** The left hand's fingers: moving outward they mirror the right hand's. */
  @JvmStatic fun leftFingers(pattern: Pattern): IntArray = fingers(pattern == Pattern.OUTWARD)

  private val WHITE_DOWN = intArrayOf(0, 1, 3, 5, 7, 8, 10, 12)

  /** How loud the run is asked to be: all alike, louder to the top and softer back, or the other way round. */
  enum class Shape { EVEN, SWELL, FADE }

  /** The mark for a shaped run: strength changing by this much over each half, with timing still this even. */
  const val MARK_SPAN = 20
  const val MARK_EVENNESS_SHAPED = 80
  /** A change smaller than this is called level. */
  const val LEVEL = 3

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

    /** From key to key, in ms, as an even run of this length has it. */
    val paceMs: Float get() = durationMs / (NOTES - 1f)

    /** The step whose key came furthest from that after the one before it, and by how many ms: more than 0 is late. */
    val timedOff: Pair<Int, Float> get() = (1 until NOTES).map { it to presses[it].on - presses[it - 1].on - paceMs }.maxBy { abs(it.second) }

    /** The step whose key was struck least like the rest, and how much harder. */
    val struckOff: Pair<Int, Float> get() {
      val mean = presses.map { it.velocity }.average().toFloat()
      return presses.mapIndexed { i, press -> i to press.velocity - mean }.maxBy { abs(it.second) }
    }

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

    /**
     * How much strike strength changed over the eight notes going up, or the eight coming back:
     * positive is getting louder. Null when strength was not given. It is the typical change from
     * one note to a later one (the median over every pair) carried across the half, so a single
     * thumped note, even the top one, is not taken for a rise.
     */
    fun change(up: Boolean): Int? {
      if (strengths.size < NOTES) return null
      val v = (if (up) presses.subList(0, 8) else presses.subList(7, NOTES)).map { it.velocity.toDouble() }
      val slopes = ArrayList<Double>()
      for (a in v.indices) for (b in a + 1 until v.size) slopes += (v[b] - v[a]) / (b - a)
      slopes.sort()
      val median = (slopes[slopes.size / 2] + slopes[(slopes.size - 1) / 2]) / 2
      return (median * (v.size - 1)).roundToInt()
    }

    /** Whether each half changed the way [shape] asks by at least [MARK_SPAN]. */
    fun shaped(shape: Shape): Boolean {
      val up = change(true) ?: return false
      val back = change(false) ?: return false
      return when (shape) {
        Shape.SWELL -> up >= MARK_SPAN && back <= -MARK_SPAN
        Shape.FADE -> up <= -MARK_SPAN && back >= MARK_SPAN
        Shape.EVEN -> true
      }
    }

    /** What keeps a run played to [shape] from its mark, or null. A shaped run is not asked to keep its crossings level. */
    fun lack(shape: Shape): Lack? = when {
      shape == Shape.EVEN -> lack
      !clean -> Lack.FINGER
      !shaped(shape) -> Lack.SHAPE
      timingEvenness < MARK_EVENNESS_SHAPED -> Lack.TIMING
      else -> null
    }

    /** What keeps this run from the mark, in the order it would be worked on, or null when nothing does. */
    val lack: Lack? get() = when {
      !clean -> Lack.FINGER
      timingEvenness < MARK_EVENNESS -> Lack.TIMING
      strikeEvenness in 0 until MARK_STRIKING -> Lack.STRIKING
      crossingStrength?.let { abs(it) > MARK_CROSSING_STRENGTH } == true -> Lack.CROSSING
      medianGap?.let { it > MARK_GAP_MS } == true -> Lack.DETACHED
      else -> null
    }
  }

  /**
   * A finished one-hand run put back together from its saved rows, to be judged as it was when
   * played. [at] is when each key went down, [gapInto] the saved gap from the key before (null
   * where it was not heard), and [fingerRight] whether the row was saved as right.
   */
  @JvmStatic fun fromRows(right: Boolean, at: LongArray, velocity: IntArray, gapInto: Array<Int?>, fingerRight: BooleanArray): Run {
    val keys = keys(right)
    val fingers = fingers(right)
    val presses = List(NOTES) { i ->
      Press(at[i], keys[i], velocity[i]).apply {
        // Any finger but the written one stands for a row saved as wrong.
        if (!fingerRight[i]) finger = fingers[i] % 5 + 1
      }
    }
    for (i in 1 until NOTES) gapInto[i]?.let { presses[i - 1].off = presses[i].on - it }
    return Run(right, presses, at[NOTES - 1])
  }

  enum class Lack { FINGER, TIMING, STRIKING, CROSSING, DETACHED, APART, SLOW, SHAPE }

  /** One step with the hands together. On the middle C the thumbs share, the two presses are the same one. */
  class Both(val left: Press, val right: Press) {
    val shared: Boolean get() = left === right
    /** When the step was complete: the second hand landing, as Hands Together times it. */
    val at: Long get() = maxOf(left.on, right.on)
    /** How long after the left hand the right one landed, in ms: negative when the right hand was first. */
    val gap: Int get() = (right.on - left.on).toInt()
  }

  /** A run with the hands together that was played through. */
  class Together(val pattern: Pattern, val steps: List<Both>) {
    init { require(pattern.together && steps.size == NOTES) { "a run together is $NOTES steps" } }

    val durationMs: Int get() = (steps.last().at - steps.first().at).toInt()
    val timingEvenness: Int get() = Progress.evenness(LongArray(NOTES) { steps[it].at })
    /** Steps a minute over the whole run. */
    val pace: Int get() = if (durationMs <= 0) 0 else ((NOTES - 1) * 60000.0 / durationMs).roundToInt()

    /** The gap between the hands at each step where each had its own key, signed as [Both.gap]; null on a shared key. */
    val gaps: List<Int?> get() = steps.map { if (it.shared) null else it.gap }
    private val known: List<Int> get() = gaps.filterNotNull()
    /** The median distance between the hands, whichever was first. */
    val medianGap: Int get() = known.map { abs(it) }.sorted().let { it[it.size / 2] }
    /** The median signed gap: positive when the left hand tends to land first, negative the right. */
    val lead: Int get() = known.sorted().let { it[it.size / 2] }

    /** The first step where a finger was seen and was not the written one, or -1. */
    val wrongFingerStep: Int get() {
      val l = leftFingers(pattern)
      val r = fingers(true)
      return steps.indices.firstOrNull { i ->
        val s = steps[i]
        if (s.shared) false else (s.left.finger > 0 && s.left.finger != l[i]) || (s.right.finger > 0 && s.right.finger != r[i])
      } ?: -1
    }
    /** Whether the wrong finger at [wrongFingerStep] was the right hand's. */
    val wrongFingerRight: Boolean get() = wrongFingerStep.let { it >= 0 && steps[it].right.finger > 0 && steps[it].right.finger != fingers(true)[it] }
    val fingersSeen: Int get() = steps.sumOf { s -> if (s.shared) 0 else (if (s.left.finger > 0) 1 else 0) + (if (s.right.finger > 0) 1 else 0) }

    val lack: Lack? get() = when {
      wrongFingerStep >= 0 -> Lack.FINGER
      medianGap > MARK_HANDS_GAP_MS -> Lack.APART
      timingEvenness < MARK_EVENNESS_TOGETHER -> Lack.TIMING
      pace < MARK_PACE -> Lack.SLOW
      else -> null
    }
  }
}
