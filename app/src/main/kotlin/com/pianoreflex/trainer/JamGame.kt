package com.pianoreflex.trainer

import kotlin.random.Random

/** What a key that was played is in a jam: which note of the celesta's tune, or -1, and whether that is all played back now. */
internal class JamNote(val answers: Int, val whole: Boolean)

/** A chord on its way, and from when on it is heard. */
internal class JamArrival(val mood: JamMood, val number: Int, val chord: JamChord, val at: Long)

/**
 * A jam: a band plays bar after bar, and whoever is at the piano plays what they like. The more that is, the fuller the band gets, and after
 * two bars with nothing the celesta plays a short tune, for them to play after it. No key is wrong. All times are in ms, and are those at
 * which things are heard.
 *
 * @param reach the keys that can be shown to the player.
 */
internal class JamGame(mood: JamMood, private val reach: IntRange, private val chance: Random) {
  /** That of the bar that is heard, and the one to go on with from the next bar on, or null where that is the same. */
  var mood = mood
    private set
  var wanted: JamMood? = null
    private set
  /** The bar that is heard, or null before the first, and since when. */
  var bar: JamBar? = null
    private set
  var barAt = 0L
    private set
  val full get() = bar?.full ?: 0
  val number get() = bar?.number ?: 0

  /** Whether what comes after this bar has been settled. */
  private var settled = false
  /** The keys that have been played since the last bar was settled, and how many have been settled in a row without one. */
  private var fresh = 0
  private var quiet = 0

  /** The tune that is there to be played back, how many of its notes have been, and until when. */
  var asked: JamCall? = null
    private set
  var answered = 0
    private set
  private var askedUntil = 0L
  /** The last one, whether it was played back, and how often it has been heard. */
  private var tune: JamCall? = null
  private var heard = 0
  private var cheer = false

  /** All the keys that were played, the tunes that were played back, and how many notes the longest of them had. */
  var notes = 0
    private set
  var answers = 0
    private set
  var longest = 0
    private set
  /** The fullest the band has been. */
  var fullest = 0
    private set

  private var beganAt = 0L
  private var stoppedAt = 0L
  private var lastAt = 0L
  val stopping get() = stoppedAt != 0L

  /** The bar it begins with. */
  fun first() = JamMusic.bar(mood, 0, 0)

  /** [bar] is heard from [at] on. What is to follow it, unless something happens in it. */
  fun heard(bar: JamBar, at: Long): JamBar? {
    if (beganAt == 0L) beganAt = at
    this.bar = bar
    barAt = at
    if (bar.last) {
      lastAt = at
      asked = null
      return null
    }
    mood = bar.mood
    if (wanted == mood) wanted = null
    settled = false
    fullest = maxOf(fullest, bar.full)
    if (bar.call != null) {
      asked = bar.call
      answered = 0
      askedUntil = at + (ANSWERED_IN * bar.ms).toLong()
    }
    return follow(bar, bar.full, null, false)
  }

  /** The next bar once there is nothing more to come in this one that it depends on, or null while there may be, and after it has been given. */
  fun settle(now: Long): JamBar? {
    val bar = bar ?: return null
    if (asked != null && now >= askedUntil) asked = null
    if (settled || stopping || now < barAt + bar.ms - SETTLED_MS) return null
    settled = true
    val busy = fresh * 4f / bar.beats
    val goal = when { fresh == 0 -> 0; busy < 3f -> 1; busy < 6f -> 2; else -> JamMusic.FULLEST }
    quiet = if (fresh > 0) 0 else quiet + 1
    fresh = 0
    var call: JamCall? = null
    if (quiet == QUIET_BARS) {
      // The bar it is heard in is not one in which the player has nothing to play.
      quiet = -1
      call = call(bar)
    }
    val cheered = cheer
    cheer = false
    return follow(bar, bar.full + (goal - bar.full).coerceIn(-1, 1), call, cheered)
  }

  private fun follow(bar: JamBar, full: Int, call: JamCall?, cheer: Boolean): JamBar {
    val other = wanted ?: return JamMusic.bar(bar.mood, bar.number + 1, full, call, cheer)
    return JamMusic.bar(other, 0, full, call, cheer)
  }

  /** A tune that was not played back is heard once more. Each that was makes the next a note longer. */
  private fun call(bar: JamBar): JamCall {
    val then = wanted ?: bar.mood
    tune?.let { if (heard < HEARD && it.keys.all(then::fits)) return it.also { heard++ } }
    heard = 1
    return JamMusic.call(then, if (wanted == null) bar.number + 1 else 0, JamMusic.SHORTEST + answers, reach, chance).also { tune = it }
  }

  fun press(midi: Int): JamNote {
    if (stopping) return OWN
    notes++
    fresh++
    val call = asked ?: return OWN
    if (midi.mod(12) != call.keys[answered].mod(12)) {
      // It is begun again with its first note.
      answered = if (midi.mod(12) == call.keys[0].mod(12)) 1 else 0
      return JamNote(answered - 1, false)
    }
    answered++
    if (answered < call.keys.size) return JamNote(answered - 1, false)
    asked = null
    tune = null
    cheer = true
    answers++
    longest = maxOf(longest, call.keys.size)
    return JamNote(call.keys.size - 1, true)
  }

  /** Another mood is wanted, from the next bar on. Returns that bar, unless it is over. */
  fun change(to: JamMood): JamBar? {
    val bar = bar ?: return null
    if (stopping) return null
    wanted = to.takeIf { it != mood }
    // The tune was one for the keys of the mood that is left.
    if (wanted != null) asked = null
    return follow(bar, bar.full, null, false)
  }

  /** It is to come to an end: the last bar, for the next beat. */
  fun stop(now: Long): JamBar {
    stoppedAt = now
    wanted = null
    asked = null
    return JamMusic.end(mood, number + 1)
  }

  /** Whether the last chord has been heard, or should have been by now. */
  fun over(now: Long) = stopping && if (lastAt != 0L) now >= lastAt + LAST_MS else now >= stoppedAt + LOST_MS

  /** How long it went on for, once it has been stopped. */
  val ms get() = if (beganAt == 0L) 0L else stoppedAt - beganAt

  /** The chord that is heard, and those after it that will be before [until], as far as is known. */
  fun coming(until: Long): List<JamArrival> {
    val bar = bar ?: return emptyList()
    if (bar.last) return listOf(JamArrival(bar.mood, bar.number, bar.chord, barAt))
    val inChord = bar.mood.chordAt(bar.number).second
    val all = arrayListOf(JamArrival(bar.mood, bar.number - inChord, bar.chord, barAt - (inChord * bar.ms).toLong()))
    if (stopping) return all
    var at = barAt + bar.ms
    val mood = wanted ?: bar.mood
    var number = if (wanted == null) bar.number + 1 else 0
    while (at < until) {
      val (chord, place) = mood.chordAt(number)
      if (place == 0) all += JamArrival(mood, number, chord, at.toLong())
      number++
      at += mood.beats * 60_000f / mood.bpm
    }
    return all
  }

  companion object {
    /** What the player plays of their own. */
    private val OWN = JamNote(-1, false)
    /** So long before a bar is over it is settled what follows it. */
    const val SETTLED_MS = 280f
    const val QUIET_BARS = 2
    /** A tune can be played back until so many bars after the one it is heard in began. */
    private const val ANSWERED_IN = 3
    /** So often a tune is heard that is not played back. */
    private const val HEARD = 2
    /** The last chord is heard for as long as this before there is anything to say about it. */
    const val LAST_MS = 2600L
    private const val LOST_MS = 2500L
  }
}
