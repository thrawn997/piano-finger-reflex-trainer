package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * A star on its way down to the water.
 *
 * @param midi the key it is caught with. One written on a staff is caught with that very key, any other with any key of its name.
 * @param clef the staff it is written on, or null for a letter.
 * @param from where it sets out and [to] where it would land, from -1 at the left of the water to 1 at the right.
 *   Neither says anything about its key: it is the note that is to be read.
 * @param fall how long it takes, in ms.
 * @param taught the first of its kind in this game: its key is lit all the way down.
 */
internal class FallingStar(val id: Int, val midi: Int, val clef: Staff.Clef?, val from: Float, val to: Float, val born: Long, val fall: Long,
  val taught: Boolean) {
  /** How far down it is: 0 as it sets out, 1 in the water. */
  fun down(now: Long) = ((now - born).toFloat() / fall).coerceIn(0f, 1f)

  fun answers(key: Int) = if (clef != null) key == midi else (key - midi).mod(12) == 0

  val sharp get() = KeyShape.isBlack(midi.mod(12))

  /** The letter on it, with its sharp. */
  val name get() = name(midi)

  companion object {
    private val NAMES = arrayOf("C", "C\u266F", "D", "D\u266F", "E", "F", "F\u266F", "G", "G\u266F", "A", "A\u266F", "B")

    fun name(midi: Int) = NAMES[midi.mod(12)]
  }
}

/** What has happened since the game was last looked at. */
internal sealed interface StarEvent {
  /** A wave is about to begin. Its stars are the notes of [song], in the order they are played in. */
  class Wave(val number: Int, val song: SongChart) : StarEvent
  class Born(val star: FallingStar) : StarEvent
  /** A star went out in the water, and one of the lanterns with it. */
  class Lost(val star: FallingStar) : StarEvent
  /** The last star of a wave is gone. [clean]: none was lost and no other key was played. [lit]: a lantern burns again for it. */
  class Cleared(val number: Int, val song: SongChart, val clean: Boolean, val lit: Boolean) : StarEvent
  data object Over : StarEvent
}

/** What a key did. */
internal sealed interface StarAnswer {
  /** It caught [star], [down] of the way to the water, for [points]. */
  class Caught(val star: FallingStar, val down: Float, val points: Int) : StarAnswer
  /** It was the key of a star that has only just gone: too late, and nothing more is made of it. */
  data object Late : StarAnswer
  /** There is no star with that note. */
  data object Stray : StarAnswer
  /** There is nothing to catch. */
  data object Idle : StarAnswer
}

/** How far the player is with one way of writing notes. Of one that is being learnt, the first of each note has its key lit. */
internal enum class Reading { NOT_YET, LEARNING, KNOWN }

/** What can be asked of the player: what the path has got to. Letters are met by everyone. */
internal class StarNotes(val letters: Reading, val treble: Reading, val bass: Reading) {
  companion object {
    /** By the [step] of the path the player is on, counted from 1, or 0 when all of them are done. */
    fun at(step: Int): StarNotes {
      fun of(mode: Int, last: Int = mode): Reading = when {
        step == 0 || step > LessonPath.MODE.indexOf(last) + 1 -> Reading.KNOWN
        step > LessonPath.MODE.indexOf(mode) -> Reading.LEARNING
        else -> Reading.NOT_YET
      }
      return StarNotes(of(StatsStore.LETTERS), of(StatsStore.STAFF, StatsStore.STAFF_PAIR), of(StatsStore.STAFF_BASS))
    }
  }
}

/**
 * The game of falling stars, apart from how it looks. Stars fall towards the water with a note on each, and
 * playing it catches them. A star that nobody catches puts out a lantern, and with the third the game is over.
 *
 * They come in waves, each a little faster than the last. The notes of a wave are the opening of a song, so that
 * someone who catches its stars in turn plays it. Nobody waits for a slow wave: with the sky empty, the next star comes at once.
 *
 * All that sets how hard it is stands at the end of this file. Nothing here is kept in the player's history.
 *
 * @param songs what the waves are taken from.
 * @param keys the keys there are.
 */
internal class StarGame(private val songs: List<SongChart>, private val notes: StarNotes, private val keys: IntRange, private val random: Random) {
  /** The stars in the air, the lowest first. */
  val stars = ArrayList<FallingStar>()
  var wave = 0
    private set
  var score = 0
    private set
  var caught = 0
    private set
  /** Caught one after another, with no other key played and none lost. */
  var row = 0
    private set
  var longest = 0
    private set
  var lanterns = LANTERNS
    private set
  var over = false
    private set
  val times get() = times(row)

  private class Due(val midi: Int, val clef: Staff.Clef?, val after: Long, val taught: Boolean)

  private val coming = ArrayDeque<Due>()
  /** The notes that have come already, each as it was written. */
  private val met = HashSet<Pair<Staff.Clef?, Int>>()
  private val used = HashSet<String>()
  /** The notes that were lost, for what to say when it is over. */
  private val lost = HashMap<String, Int>()
  private var song: SongChart? = null
  private var clean = true
  private var fall = 0L
  private var ids = 0
  private var bornAt = 0L
  private var emptySince = 0L
  /** When the next wave begins, or 0 while one is on. */
  private var wavesAt = 0L
  private var lastX = 0f
  private var gone: FallingStar? = null
  private var goneAt = 0L

  fun start(now: Long) {
    wavesAt = now + FIRST_MS
  }

  /** Brings the game to [now] and says what has happened on the way. */
  fun frame(now: Long): List<StarEvent> {
    if (over) return emptyList()
    val told = ArrayList<StarEvent>()
    if (wavesAt != 0L) {
      // The wave is named first, and its stars follow when that has been read.
      if (song == null && now >= wavesAt - NAMED_MS) told += begin()
      if (now < wavesAt) return told
      wavesAt = 0L
      bornAt = now - (coming.firstOrNull()?.after ?: 0L)
      emptySince = now - SOON_MS
    }
    while (stars.isNotEmpty() && stars.first().down(now) >= 1f) {
      val star = stars.removeAt(0)
      lanterns--
      row = 0
      clean = false
      gone = star
      goneAt = now
      lost.merge(star.name, 1, Int::plus)
      told += StarEvent.Lost(star)
      if (lanterns == 0) {
        over = true
        stars.clear()
        told += StarEvent.Over
        return told
      }
      if (stars.isEmpty()) emptySince = now
    }
    val next = coming.firstOrNull()
    if (next != null && stars.size < MOST && (now - bornAt >= next.after || stars.isEmpty() && now - emptySince >= SOON_MS)) {
      coming.removeFirst()
      bornAt = now
      told += StarEvent.Born(born(next, now))
    }
    val done = song
    if (done != null && coming.isEmpty() && stars.isEmpty()) {
      val lit = clean && lanterns < LANTERNS
      if (lit) lanterns++
      told += StarEvent.Cleared(wave, done, clean, lit)
      song = null
      wavesAt = now + BREAK_MS
    }
    return told
  }

  /** A key was played. The lowest star with its note is caught. */
  fun press(key: Int, now: Long): StarAnswer {
    if (over) return StarAnswer.Idle
    val star = stars.firstOrNull { it.answers(key) }
    if (star == null) {
      if (gone?.answers(key) == true && now - goneAt < LATE_MS) return StarAnswer.Late
      if (stars.isEmpty()) return StarAnswer.Idle
      row = 0
      clean = false
      return StarAnswer.Stray
    }
    stars -= star
    if (stars.isEmpty()) emptySince = now
    row++
    longest = maxOf(longest, row)
    caught++
    val down = star.down(now)
    // Twice as much right at the top as just over the water, in tens.
    val points = ((1f + (1f - down)) * 10f).roundToInt() * 10 * times(row)
    score += points
    return StarAnswer.Caught(star, down, points)
  }

  /** The star whose key is to be lit: one of a kind not met before, or the lowest when it is nearly in the water. */
  fun helped(now: Long): FallingStar? = stars.firstOrNull { it.taught || it.down(now) > LOW }

  /** The note that was lost most often, or null when no one of them stands out. */
  val hardest get() = lost.entries.maxByOrNull { it.value }?.takeIf { it.value > 1 }?.key

  private fun begin(): StarEvent {
    wave++
    clean = true
    fall = fallOf(wave)
    val clef = clefOf(wave)
    // Only letters have sharps here. Where they may come, a song that has some is chosen half the time.
    val sharps = clef == null && wave >= BLACK_FROM
    val wanted = sharps && random.nextBoolean()
    val fit = tunes(sizeOf(wave), sharps, clef)
    val fresh = fit.filter { it.id !in used }.ifEmpty { fit }
    val chosen = fresh.filter { !wanted || sharp(phrase(it, sizeOf(wave))) }.ifEmpty { fresh }.random(random)
    used += chosen.id
    song = chosen
    val tune = phrase(chosen, sizeOf(wave))
    val base = places(tune, clef).random(random)
    val usual = tune.map { it.length }.average().toFloat()
    val gap = gapOf(wave)
    for ((i, note) in tune.withIndex()) {
      val midi = base + note.semitone
      // They come in the song's own time, or something near it.
      val length = if (i == 0) 1f else (tune[i - 1].length / usual).coerceIn(SHORTEST, LONGEST)
      val learning = when (clef) {
        null -> notes.letters == Reading.LEARNING || KeyShape.isBlack(note.semitone.mod(OCTAVE))
        Staff.Clef.BASS -> notes.bass == Reading.LEARNING
        else -> notes.treble == Reading.LEARNING
      }
      coming += Due(midi, clef, (gap * length).roundToLong(), met.add(clef to (if (clef != null) midi else midi.mod(OCTAVE))) && learning)
    }
    return StarEvent.Wave(wave, chosen)
  }

  private fun born(due: Due, now: Long): FallingStar {
    // Well to one side of the last, so that two on their way down are never one behind the other.
    var x: Float
    do x = random.nextFloat() * 2f - 1f while (abs(x - lastX) < APART)
    lastX = x
    val star = FallingStar(++ids, due.midi, due.clef, x, x * INWARDS, now, fall, due.taught)
    stars += star
    return star
  }

  /** The songs whose opening makes a wave of no more than [most] stars, with something in it to read. */
  private fun tunes(most: Int, sharps: Boolean, clef: Staff.Clef?) = songs.filter { song ->
    val tune = if (song.twoHands) emptyList() else phrase(song, most)
    tune.size >= LEAST && tune.distinctBy { it.semitone.mod(OCTAVE) }.size >= KINDS &&
      tune.zipWithNext().count { (a, b) -> a.semitone == b.semitone } <= SAME * (tune.size - 1) &&
      (sharps || !sharp(tune)) && places(tune, clef).isNotEmpty()
  }

  /** The Cs a tune may start from: where it is written on the staff, all of it is to be on it and among the keys. */
  private fun places(tune: List<SongNote>, clef: Staff.Clef?): List<Int> {
    if (clef == null) return listOf(MIDDLE_C)
    val staff = if (clef == Staff.Clef.BASS) Staff.BASS_LOW..Staff.BASS_HIGH else Staff.TREBLE_LOW..Staff.TREBLE_HIGH
    return listOf(MIDDLE_C - OCTAVE, MIDDLE_C, MIDDLE_C + OCTAVE).filter { base -> tune.all { base + it.semitone in staff && base + it.semitone in keys } }
  }

  private fun sharp(tune: List<SongNote>) = tune.any { KeyShape.isBlack(it.semitone.mod(OCTAVE)) }

  /** Once the staff has been reached, two waves of three are written on one: on the bass every other time, once that has been reached too. */
  private fun clefOf(wave: Int): Staff.Clef? = when {
    notes.treble == Reading.NOT_YET || wave % 3 == 1 -> null
    notes.bass != Reading.NOT_YET && MIDDLE_C - OCTAVE in keys && wave % 2 == 1 -> Staff.Clef.BASS
    else -> Staff.Clef.TREBLE
  }

  companion object {
    private const val MIDDLE_C = 60
    private const val OCTAVE = 12
    const val LANTERNS = 3
    /** As many stars in the air as there are panels for them. */
    const val MOST = 6
    /** From this far down the key of a star is lit, whatever star it is. */
    const val LOW = .74f
    /** Black keys come from this wave on. */
    const val BLACK_FROM = 5
    /** A key played this long after its star has gone is not taken for another. */
    const val LATE_MS = 450L
    const val FIRST_MS = 1900L
    const val NAMED_MS = 1500L
    /** Between the last star of a wave and the first of the next. */
    const val BREAK_MS = 4300L
    /** With nothing in the air, the next star waits no longer than this. */
    const val SOON_MS = 380L
    private const val LEAST = 6
    /** So many different notes at least. */
    private const val KINDS = 3
    /** And no more than this part of them the same as the one before. */
    private const val SAME = .4f
    private const val SHORTEST = .7f
    private const val LONGEST = 1.5f
    private const val APART = .45f
    /** A star comes in towards the keys as it falls. */
    private const val INWARDS = .50f

    /** In a row, for so many times the points. */
    private val ROWS = intArrayOf(6, 15, 30)

    fun times(row: Int) = 1 + ROWS.count { row >= it }

    /** How far a row has come from one multiplier to the next, from 0 to 1; 1 at the last of them. */
    fun towardsNext(row: Int): Float {
      val at = times(row) - 1
      if (at == ROWS.size) return 1f
      val from = if (at == 0) 0 else ROWS[at - 1]
      return (row - from).toFloat() / (ROWS[at] - from)
    }

    /** How long a star of this wave falls, in ms. */
    fun fallOf(wave: Int) = (9500 * .90.pow(wave - 1)).coerceAtLeast(3300.0).roundToLong()

    /** From one star of this wave to the next, in ms, for a note of the usual length. */
    fun gapOf(wave: Int) = (2900 * .88.pow(wave - 1)).coerceAtLeast(850.0).roundToLong()

    /** No more stars than this in the wave. */
    fun sizeOf(wave: Int) = (6 + 2 * wave).coerceAtMost(16)

    /** The opening of a song, as many whole bars of it as [most] notes allow. */
    fun phrase(song: SongChart, most: Int): List<SongNote> {
      val opening = song.parts.firstOrNull() ?: song
      val notes = opening.notes
      if (notes.size <= most) return notes
      // Bars are counted from the first bar line, after an upbeat if there is one.
      fun bar(note: SongNote) = (note.eighth - opening.pickup).floorDiv(opening.barUnits)
      val cut = bar(notes[most])
      return notes.takeWhile { bar(it) < cut }.ifEmpty { notes.take(most) }
    }
  }
}
