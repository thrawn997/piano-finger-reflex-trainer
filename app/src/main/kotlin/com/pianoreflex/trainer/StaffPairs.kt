package com.pianoreflex.trainer

import android.content.res.Resources
import java.util.Random

/**
 * Two stacked white-key notes on the treble staff, no more than a sixth apart, with a natural
 * right-hand fingering (lower finger on the lower key, higher finger on the higher key).
 */
data class StaffPair(
  @JvmField val lowMidi: Int,
  @JvmField val highMidi: Int,
  @JvmField val lowFinger: Int,
  @JvmField val highFinger: Int,
) {
  val lowLetter: String get() = Staff.letter(lowMidi)
  val highLetter: String get() = Staff.letter(highMidi)
  val label: String get() = "${Staff.name(lowMidi)}+${Staff.name(highMidi)}"
  val fingersLabel: String get() = "$lowFinger+$highFinger"
  val span: Int get() = StaffPairs.span(lowMidi, highMidi)

  /** Expected right-hand finger for [midi], or 0 if [midi] is not one of this pair's two keys. */
  fun fingerFor(midi: Int): Int = when (midi) {
    lowMidi -> lowFinger
    highMidi -> highFinger
    else -> 0
  }

  fun contains(midi: Int): Boolean = midi == lowMidi || midi == highMidi
}

/**
 * Treble-staff white-key pairs (2nd through 6th within [Staff.TREBLE_LOW]..[Staff.TREBLE_HIGH])
 * and their natural right-hand fingerings.
 */
object StaffPairs {
  /** Maximum diatonic step span: 5 steps = a sixth (e.g. C4+A4). */
  const val MAX_SPAN = 5

  /** Maximum strike gap in milliseconds for two notes to count as struck together. */
  const val WINDOW_MS = 120L

  private val ANCHOR_FINGERINGS: Array<Array<IntArray>> = arrayOf(
    emptyArray(), // 0: unison (unused)
    arrayOf(intArrayOf(1, 2)),                           // 1: 2nd
    arrayOf(intArrayOf(1, 3), intArrayOf(2, 4)),         // 2: 3rd
    arrayOf(intArrayOf(1, 4)),                           // 3: 4th
    arrayOf(intArrayOf(1, 5)),                           // 4: 5th
    arrayOf(intArrayOf(1, 5)),                           // 5: 6th
  )

  private val FINGERINGS: Array<Array<IntArray>> = arrayOf(
    emptyArray(), // 0: unison (unused)
    arrayOf(intArrayOf(1, 2), intArrayOf(2, 3), intArrayOf(3, 4), intArrayOf(4, 5)), // 1: 2nd
    arrayOf(intArrayOf(1, 3), intArrayOf(2, 4), intArrayOf(3, 5)),                   // 2: 3rd
    arrayOf(intArrayOf(1, 4), intArrayOf(2, 5)),                                     // 3: 4th
    arrayOf(intArrayOf(1, 5)),                                                       // 4: 5th
    arrayOf(intArrayOf(1, 5)),                                                       // 5: 6th
  )

  private val TREBLE_WHITES = Staff.whites(Staff.TREBLE_LOW, Staff.TREBLE_HIGH)

  /** Every distinct (lowMidi, highMidi) white-key pair in C4..A5 no more than a sixth apart. */
  @JvmStatic
  val notePairs: List<Pair<Int, Int>> = buildList {
    for (i in TREBLE_WHITES.indices) {
      for (span in 1..MAX_SPAN) {
        if (i + span < TREBLE_WHITES.size) add(TREBLE_WHITES[i] to TREBLE_WHITES[i + span])
      }
    }
  }

  /** Stage 1 (5-finger home, C4..G4): 2nds and 3rds only (7 pairs). */
  private val STAGE1_PAIRS: List<Pair<Int, Int>> = notePairs.filter { (lo, hi) ->
    lo >= Staff.TREBLE_LOW && hi <= StaffCoach.TREBLE_STAGE1_HIGH && span(lo, hi) in 1..2
  }

  /** Stage 2 (one octave, C4..C5): 2nds through 5ths (22 pairs). */
  private val STAGE2_PAIRS: List<Pair<Int, Int>> = notePairs.filter { (lo, hi) ->
    lo >= Staff.TREBLE_LOW && hi <= StaffCoach.TREBLE_STAGE2_HIGH && span(lo, hi) in 1..4
  }

  /** Active pair pool for progressive [stage] (1 = C4–G4 2nds/3rds, 2 = C4–C5 2nds–5ths, 3 = full). */
  @JvmStatic
  fun pairsForStage(stage: Int): List<Pair<Int, Int>> = when {
    stage <= StaffCoach.STAGE_ANCHOR -> STAGE1_PAIRS
    stage == StaffCoach.STAGE_OCTAVE -> STAGE2_PAIRS
    else -> notePairs
  }

  /** Diatonic step distance between two white keys, or -1 if either key is black or not ordered. */
  @JvmStatic
  fun span(lowMidi: Int, highMidi: Int): Int {
    if (highMidi <= lowMidi || !Staff.isWhite(lowMidi) || !Staff.isWhite(highMidi)) return -1
    return Staff.step(Staff.Clef.TREBLE, highMidi) - Staff.step(Staff.Clef.TREBLE, lowMidi)
  }

  /** Picks a random pair for [stage] with a natural right-hand fingering, never repeating [previous]'s exact two keys. */
  @JvmOverloads
  @JvmStatic
  fun pick(previous: StaffPair?, rng: Random, stage: Int = StaffCoach.STAGE_FULL): StaffPair {
    val pool = pairsForStage(stage)
    var chosen = pool[rng.nextInt(pool.size)]
    if (previous != null && pool.size > 1 && chosen.first == previous.lowMidi && chosen.second == previous.highMidi) {
      val idx = (pool.indexOf(chosen) + 1 + rng.nextInt(pool.size - 1)) % pool.size
      chosen = pool[idx]
    }
    val s = span(chosen.first, chosen.second)
    val options = (if (stage < StaffCoach.STAGE_FULL) ANCHOR_FINGERINGS else FINGERINGS)[s]
    val fingers = options[rng.nextInt(options.size)]
    return StaffPair(chosen.first, chosen.second, fingers[0], fingers[1])
  }

  /** Short interval name for a pair (e.g. "2nd", "3rd"), or empty if outside 2nd..6th. */
  @JvmStatic
  fun intervalShort(res: Resources, lowMidi: Int, highMidi: Int): String = when (span(lowMidi, highMidi)) {
    1 -> res.getString(R.string.staff_interval_2nd)
    2 -> res.getString(R.string.staff_interval_3rd)
    3 -> res.getString(R.string.staff_interval_4th)
    4 -> res.getString(R.string.staff_interval_5th)
    5 -> res.getString(R.string.staff_interval_6th)
    else -> ""
  }

  /** Compact interval shape cue for Stage 1 and hints (e.g. "3rd · skip 1"), or empty if outside 2nd..6th. */
  @JvmStatic
  fun intervalCue(res: Resources, lowMidi: Int, highMidi: Int): String = when (span(lowMidi, highMidi)) {
    1 -> res.getString(R.string.staff_interval_cue_2nd)
    2 -> res.getString(R.string.staff_interval_cue_3rd)
    3 -> res.getString(R.string.staff_interval_cue_4th)
    4 -> res.getString(R.string.staff_interval_cue_5th)
    5 -> res.getString(R.string.staff_interval_cue_6th)
    else -> ""
  }

  /** Default preview pair before the first round starts (C4+E4 with fingers 1 and 3). */
  @JvmStatic
  fun preview(): StaffPair = StaffPair(60, 64, 1, 3)

  /** Readable description of played MIDI keys for feedback and logging, e.g. "C4+E4". */
  @JvmStatic
  fun describeKeys(notes: IntArray): String =
    notes.joinToString("+") { midi -> if (Staff.isWhite(midi)) Staff.name(midi) else StatsStore.blackPairDisplay(midi) }
}

/**
 * Judges two stacked notes struck together, following [TriadRound]'s judge-on-release rule so an
 * extra third key cannot slip past two right ones, while reaction time is still measured to the
 * last strike rather than release.
 */
class StaffPairJudge {
  enum class Verdict { RIGHT, ONE_KEY, APART, WRONG_OCTAVE, WRONG_KEY }

  data class Answer(
    @JvmField val verdict: Verdict,
    @JvmField val reactionMs: Long,
    /** Milliseconds between the first and last strike when two or more keys were struck, else -1. */
    @JvmField val gapMs: Int,
    @JvmField val notes: IntArray,
    @JvmField val lastMidi: Int,
    @JvmField val lastVelocity: Int,
  ) {
    val ok: Boolean get() = verdict == Verdict.RIGHT
  }

  private var target: StaffPair? = null
  private var askedAt: Long = 0L
  private val pressedAt = LinkedHashMap<Int, Long>()
  private val velocities = LinkedHashMap<Int, Int>()
  private val held = LinkedHashSet<Int>()
  private var lifted = false
  private var separated = false
  private var extra = false

  fun reset(pair: StaffPair?, askedAtMs: Long) {
    target = pair
    askedAt = askedAtMs
    clearAttempt()
  }

  private fun clearAttempt() {
    pressedAt.clear()
    velocities.clear()
    held.clear()
    lifted = false
    separated = false
    extra = false
  }

  fun hasHeld(): Boolean = held.isNotEmpty()

  /**
   * Records a key press ([down] = true) or release ([down] = false). Returns an [Answer] once all
   * pressed keys have lifted, or null while keys are still down (or if no pair is active).
   */
  fun key(midi: Int, velocity: Int, down: Boolean, at: Long): Answer? {
    val pair = target ?: return null
    if (down) {
      if (!held.add(midi)) return null
      if (lifted) separated = true
      if (!pair.contains(midi)) extra = true
      pressedAt[midi] = at
      if (velocity in 1..127) velocities[midi] = velocity
      return null
    }
    if (!held.remove(midi)) return null
    lifted = true
    if (held.isNotEmpty()) return null
    return finish(pair)
  }

  private fun finish(pair: StaffPair): Answer {
    val notes = pressedAt.keys.toIntArray()
    val first = pressedAt.values.min()
    val last = pressedAt.values.max()
    val lastMidi = pressedAt.entries.maxBy { it.value }.key
    val lastVel = velocities[lastMidi] ?: 0
    val gap = if (pressedAt.size >= 2) (last - first).coerceAtMost(60_000L).toInt() else -1
    val verdict = when {
      extra -> if (isOctaveMiss(pair, notes)) Verdict.WRONG_OCTAVE else Verdict.WRONG_KEY
      pressedAt.size == 1 -> Verdict.ONE_KEY
      separated || pressedAt.size != 2 || last - first > StaffPairs.WINDOW_MS -> Verdict.APART
      else -> Verdict.RIGHT
    }
    val reaction = (last - askedAt).coerceAtLeast(80L)
    clearAttempt()
    return Answer(verdict, reaction, gap, notes, lastMidi, lastVel)
  }

  private fun isOctaveMiss(pair: StaffPair, notes: IntArray): Boolean {
    if (notes.isEmpty() || notes.size > 2) return false
    val lowSemi = Math.floorMod(pair.lowMidi, 12)
    val highSemi = Math.floorMod(pair.highMidi, 12)
    var wrongOctave = false
    for (m in notes) {
      val semi = Math.floorMod(m, 12)
      if (semi != lowSemi && semi != highSemi) return false
      if (!pair.contains(m)) wrongOctave = true
    }
    return wrongOctave
  }
}
