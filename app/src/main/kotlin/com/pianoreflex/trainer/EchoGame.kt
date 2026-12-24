package com.pianoreflex.trainer

import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.random.Random

/** What has happened since the game was last looked at. */
internal sealed interface EchoEvent {
  /** Another melody is about to be heard: [notes] of them in all, each as the key it is played with. */
  class Melody(val number: Int, val notes: List<EchoNote>) : EchoEvent
  /** Its note [index] sounds. [shown]: with the key that plays it, and otherwise it is to be told by ear. */
  class Sound(val index: Int, val note: EchoNote, val shown: Boolean) : EchoEvent
  /** Now the player: the first [notes] of the melody. */
  class Turn(val notes: Int) : EchoEvent
  /** All of the melody was played back. It has been heard once more from end to end, and the name of its [song] could be read. */
  class Sung(val song: SongChart) : EchoEvent
}

/** All of a melody has been played back, and it is the opening of [song]. [lit]: a lantern burns again for not one mistake. */
internal class EchoFound(val song: SongChart, val lit: Boolean)

/** What a key did. */
internal sealed interface EchoAnswer {
  /** It was note [index]. [last]: with it all that had been heard has been played. */
  class Right(val index: Int, val last: Boolean) : EchoAnswer
  /** Note [index] was wanted, and one of the lanterns is out for it. */
  class Wrong(val index: Int) : EchoAnswer
  /** It is not the player's turn. */
  data object Idle : EchoAnswer
}

/** A note of a melody: its key, and where in the melody it begins, in ms. */
internal class EchoNote(val midi: Int, val at: Long, val length: Long) {
  val sharp get() = KeyShape.isBlack(midi.mod(12))
}

/**
 * The game of echoes, apart from how it looks. The opening of a song is heard, a few notes of it at first and a few more every time
 * they have been played back. When all of it has been, the song gives its name away. A wrong key puts out a lantern, and what was heard
 * is heard again with the keys shown; with the third lantern the game is over.
 *
 * At first every key is shown as it sounds. Later only the first of them is, and the rest is to be told by ear.
 *
 * All that sets how hard it is stands at the end of this file. Nothing here is kept in the player's history.
 *
 * @param known the songs that have been found before. Others come first.
 * @param silent nothing can be heard: every key is shown.
 */
internal class EchoGame(songs: List<SongChart>, private val known: Set<String>, private val silent: Boolean, private val random: Random) {
  private enum class Phase { REST, HEARING, TURN, FOUND, OVER }

  private val songs = tunes(songs)
  private val used = HashSet<String>()
  private var phase = Phase.REST
  /** When the phase it is in began, or for [Phase.REST] when it ends. */
  private var since = 0L
  /** What was heard was not played back, and is heard again. */
  private var again = false
  private var clean = true
  private var sung = false
  private var lastKey = -1
  private var lastAt = 0L

  /** Which melody it is, counted from 1. */
  var melody = 0
    private set
  var song: SongChart? = null
    private set
  var notes = emptyList<EchoNote>()
    private set
  /** How much of the melody is heard, and to be played back, and how much of that has sounded and been played. */
  var asked = 0
    private set
  var sounded = 0
    private set
  var played = 0
    private set
  var lanterns = LANTERNS
    private set
  /** The songs found in this game, in turn. */
  val constellations = ArrayList<SongChart>()
  /** The most notes that were played back at one time. */
  var longest = 0
    private set
  val over get() = phase == Phase.OVER
  /** Whether it is the player's turn. */
  val turn get() = phase == Phase.TURN
  /** Whether all of the melody has been played back, and it is heard once more for that. */
  val found get() = phase == Phase.FOUND

  fun start(now: Long) {
    since = now + FIRST_MS
  }

  /** Brings the game to [now] and says what has happened on the way. */
  fun frame(now: Long): List<EchoEvent> {
    val told = ArrayList<EchoEvent>()
    when (phase) {
      Phase.REST -> if (now >= since) {
        if (asked == 0) {
          told += begin()
          since = now + NAMED_MS
        } else {
          phase = Phase.HEARING
          since = now
          sounded = 0
        }
      }
      Phase.HEARING -> {
        sound(asked, now, told)
        if (sounded == asked && now >= since + notes[asked - 1].at + TURN_MS) {
          phase = Phase.TURN
          since = now
          played = 0
          told += EchoEvent.Turn(asked)
        }
      }
      // It is heard once more from end to end, now that it has a name.
      Phase.FOUND -> {
        sound(notes.size, now, told)
        val ended = since + notes.last().at
        if (!sung && now >= ended + SUNG_MS) {
          sung = true
          told += EchoEvent.Sung(constellations.last())
        }
        if (now >= ended + FOUND_MS) {
          phase = Phase.REST
          asked = 0
          since = now
        }
      }
      Phase.TURN, Phase.OVER -> Unit
    }
    return told
  }

  private fun sound(until: Int, now: Long, told: MutableList<EchoEvent>) {
    while (sounded < until && now >= since + notes[sounded].at) {
      told += EchoEvent.Sound(sounded, notes[sounded], phase == Phase.FOUND || shown(sounded))
      sounded++
    }
  }

  /** A key was played. Any with the note's name will do. */
  fun press(key: Int, now: Long): EchoAnswer {
    if (phase != Phase.TURN) return EchoAnswer.Idle
    val index = played
    if ((key - notes[index].midi).mod(OCTAVE) != 0) {
      // A key that was let go of slowly may tell of itself twice.
      if (key == lastKey && now - lastAt < TWICE_MS) return EchoAnswer.Idle
      lanterns--
      clean = false
      again = true
      phase = if (lanterns == 0) Phase.OVER else Phase.REST
      since = now + AGAIN_MS
      return EchoAnswer.Wrong(index)
    }
    lastKey = key
    lastAt = now
    since = now
    played++
    if (played < asked) return EchoAnswer.Right(index, false)
    longest = maxOf(longest, asked)
    again = false
    if (asked < notes.size) {
      asked = (asked + moreOf(melody)).let { if (it >= notes.size - 1) notes.size else it }
      phase = Phase.REST
      since = now + MORE_MS
    }
    return EchoAnswer.Right(index, true)
  }

  /** Whether all of the melody has just been played back: what there is to say of it. Said once. */
  fun finished(now: Long): EchoFound? {
    val song = song ?: return null
    if (phase != Phase.TURN || played < notes.size) return null
    val lit = clean && lanterns < LANTERNS
    if (lit) lanterns++
    constellations += song
    phase = Phase.FOUND
    since = now + ONCE_MORE_MS
    sounded = 0
    sung = false
    return EchoFound(song, lit)
  }

  /** The note whose key is to be shown now: the player has been looking for it for a while. */
  fun helped(now: Long): Int? = played.takeIf { phase == Phase.TURN && played < asked && now - since > HELP_MS }

  /** Whether the key of a note is shown as it sounds. */
  private fun shown(index: Int): Boolean {
    if (silent || again || index == 0 || melody <= ALL_SHOWN) return true
    // The first time there is one, for a melody or two more, and a black key always.
    val new = (0 until index).none { (notes[it].midi - notes[index].midi).mod(OCTAVE) == 0 }
    return new && (melody <= NEW_SHOWN || notes[index].sharp)
  }

  private fun begin(): EchoEvent {
    melody++
    clean = true
    again = false
    val fit = songs.filter { song ->
      opening(song, melody).let { it.isNotEmpty() && (melody >= BLACK_FROM || it.none { note -> KeyShape.isBlack(note.semitone.mod(OCTAVE)) }) }
    }
    val fresh = fit.filter { it.id !in used }.ifEmpty { fit }
    val chosen = fresh.filter { it.id !in known }.ifEmpty { fresh }.random(random)
    used += chosen.id
    song = chosen
    val tune = opening(chosen, melody)
    val from = tune.first().eighth
    // In the song's own rhythm, as fast as this melody of the game is.
    val unit = gapOf(melody) * (tune.size - 1) / (tune.last().eighth - from).coerceAtLeast(1)
    notes = tune.map { EchoNote(MIDDLE_C + it.semitone, ((it.eighth - from) * unit).roundToLong(), (it.length * unit).roundToLong()) }
    asked = firstOf(melody).coerceAtMost(notes.size)
    sounded = 0
    played = 0
    return EchoEvent.Melody(melody, notes)
  }

  companion object {
    private const val MIDDLE_C = 60
    private const val OCTAVE = 12
    const val LANTERNS = 3
    const val FIRST_MS = 700L
    /** Before the first note of a melody. */
    const val NAMED_MS = 900L
    /** After the last note that is heard, before it can be answered. */
    const val TURN_MS = 160L
    /** After an answer, before more is heard, and after a wrong one, before the same is. */
    const val MORE_MS = 1000L
    const val AGAIN_MS = 1500L
    /** Before a finished melody is heard as a whole. After its last note its name can be read for so long, and then there is a pause. */
    const val ONCE_MORE_MS = 900L
    const val SUNG_MS = 1500L
    const val FOUND_MS = 3600L
    /** A player who has not found the next note by now is shown its key. */
    const val HELP_MS = 5000L
    private const val TWICE_MS = 200L

    /** Every key is shown in so many melodies, and each new one in so many. */
    private const val ALL_SHOWN = 2
    private const val NEW_SHOWN = 4
    /** Black keys come from this melody on. */
    const val BLACK_FROM = 3
    /** A melody has so many notes, and so many different ones, at the least. */
    const val LEAST = 5
    private const val KINDS = 3

    /** No more notes than this in the melody. */
    fun sizeOf(melody: Int) = (6 + melody).coerceAtMost(14)

    /** So many of them are heard at first, and so many more every time. */
    fun firstOf(melody: Int) = (2 + melody).coerceAtMost(5)
    fun moreOf(melody: Int) = if (melody <= 2) 1 else if (melody <= 5) 2 else 3

    /** From one note of a melody to the next, on the whole, in ms. */
    fun gapOf(melody: Int): Double = (540 * .94.pow(melody - 1)).coerceAtLeast(330.0)

    /** What is heard of a song when it is the given melody of a game: nothing, if so much of it does not make one. */
    fun opening(song: SongChart, melody: Int): List<SongNote> {
      val tune = if (song.twoHands) emptyList() else StarGame.phrase(song, sizeOf(melody))
      return if (tune.size >= LEAST && tune.distinctBy { it.semitone.mod(OCTAVE) }.size >= KINDS) tune else emptyList()
    }

    /** The songs there are constellations of. */
    fun tunes(songs: List<SongChart>) = songs.filter { opening(it, Int.MAX_VALUE / 2).isNotEmpty() }
  }
}
