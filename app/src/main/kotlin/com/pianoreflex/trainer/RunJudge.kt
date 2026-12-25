package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.sign

/**
 * Follows the keys of a run: white keys one after another, out from the first and back again.
 *
 * A slip counts once. After it the run goes back to its first key, and until that is played nothing else is counted:
 * not the rest of a run that went wrong early, nor a hand that is looking for the place to begin.
 */
internal class RunJudge {
  /** What there is to play: how far each key is from the first, and the finger that plays it. */
  enum class Way(@JvmField val offset: IntArray, @JvmField val finger: IntArray) {
    /** Five fingers, out from the thumb and back again: nine keys. */
    WHOLE(intArrayOf(0, 1, 2, 3, 4, 3, 2, 1, 0), intArrayOf(1, 2, 3, 4, 5, 4, 3, 2, 1)),
    /** The turn on the little finger alone, from the middle finger and back to it. */
    TURN(intArrayOf(0, 1, 2, 1, 0), intArrayOf(3, 4, 5, 4, 3));

    /** How many keys it has. */
    val keys get() = offset.size
    /** How far it goes before it comes back. A run from a wrong key can have as many keys of the right one on its way, and no more. */
    val reach get() = keys / 2
  }

  enum class Verdict {
    /** The next key of the run. */
    STEP,
    /** The last one: the run has been played. */
    DONE,
    /** Another key than the next. */
    SLIP,
    /** A slip came before it, and the run has yet to be begun again: it is not counted. */
    ADRIFT,
  }

  /** What is asked for. */
  var way = Way.WHOLE
    private set
  private var played = 0
  private var direction = 1
  /** When each key of the run was played. */
  private var times = LongArray(way.keys)
  /** A slip has been counted, and another wrong key would still belong to it. */
  private var slipped = false
  /** The hand came past the first key, or ended there, in playing on after a slip. It may not know that it is where it should be. */
  private var playedOn = false

  private var last = NONE
  private var lastAt = 0L
  /** Which way the hand was going: 1 is up and -1 is down. */
  private var heading = 0

  /** The key the run was begun on last, or [NONE]. */
  var first = NONE
    private set
  /** The key of the last slip, or [NONE]. */
  var stray = NONE
    private set
  /** When the first key was found. Playing it once more does not make that any later. */
  var foundAt = 0L
    private set

  /** Of the run that was played: how long it took, how even it was, and which step took longest. */
  var millis = -1
    private set
  var evenness = -1
    private set
  var slowest = 0
    private set
  /** How long each step of it took. */
  val gaps get() = List(times.size - 1) { times[it + 1] - times[it] }

  /** After a slip: the first key is the next to be played. */
  val back get() = slipped && (played == 0 || played == 1 && playedOn)
  /** How many keys of the run have been played, as far as the player is told. */
  val step get() = if (back) 0 else played
  /** How far from the first key the next one is, in white keys. Up is positive. */
  val next get() = direction * way.offset[played]

  /** A new run is asked for: the whole one, or only its turn. */
  @JvmOverloads
  fun reset(way: Way = Way.WHOLE) {
    this.way = way
    times = LongArray(way.keys)
    played = 0
    slipped = false
    playedOn = false
    last = NONE
    heading = 0
    first = NONE
    stray = NONE
  }

  /**
   * A [key] was played. White keys are numbered one after the other.
   *
   * @param begins whether it is a key the run may begin on.
   * @param right whether the right hand is asked for, which goes up from the first key and back, or the left, which goes down.
   */
  fun key(key: Int, at: Long, begins: Boolean, right: Boolean): Verdict {
    direction = if (right) 1 else -1
    val soon = last != NONE && at - lastAt <= PLAYED_ON_MS
    val move = if (last == NONE) 0 else key - last
    val beside = soon && abs(move) in 1..2
    val sweeping = beside && move.sign == heading
    if (move != 0) heading = move.sign
    last = key
    lastAt = at

    if (played > 0 && key == first + next) {
      times[played++] = at
      // Taken up after a pause, or so far along that it can be no other run: from here on it is a new try.
      if (!soon || played > way.reach) slipped = false
      if (played < way.keys) return Verdict.STEP
      finish()
      return Verdict.DONE
    }

    // The first key once more, before anything has followed it, only begins the run anew.
    val slip = !slipped && !(begins && played <= 1)
    if (slip) stray = key
    if (!begins) {
      played = 0
      slipped = true
      return if (slip) Verdict.SLIP else Verdict.ADRIFT
    }
    val repeated = played == 1
    if (!repeated || slipped) foundAt = at
    val open = (slipped || slip) && !repeated
    slipped = open && beside
    playedOn = open && sweeping
    first = key
    times[0] = at
    played = 1
    return if (slip) Verdict.SLIP else if (back) Verdict.ADRIFT else Verdict.STEP
  }

  private fun finish() {
    val end = times.last()
    millis = (end - times[0]).coerceAtMost(LONGEST_MS).toInt()
    evenness = Progress.evenness(times)
    slowest = Progress.longestGap(times)
    val rest = (end - times[1]) / (times.size - 2)
    if (playedOn && times[1] - times[0] > 2 * rest) {
      // Taken up again from the key the sweep that slipped ended on. Where the hand stopped to think there,
      // that is no part of the run: it is judged on the other steps, and timed as if this one were like them.
      val after = times.copyOfRange(1, times.size)
      millis = (end - times[1] + rest).coerceAtMost(LONGEST_MS).toInt()
      evenness = Progress.evenness(after)
      slowest = Progress.longestGap(after) + 1
    }
    played = 0
    slipped = false
  }

  companion object {
    /** No key. */
    const val NONE = Int.MIN_VALUE
    /** A key this soon after the one beside it is the same sweep of the hand going on. */
    private const val PLAYED_ON_MS = 1000L
    private const val LONGEST_MS = 600_000L
  }
}
