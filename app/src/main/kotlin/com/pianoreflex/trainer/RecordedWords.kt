package com.pianoreflex.trainer

import android.content.res.AssetManager
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The words there are recordings of, and how to say something with them. A text is said with the longest pieces there
 * are: "Right 1, B" with "right 1" and "b". What has a word in it that was never recorded cannot be said at all.
 * Capitals make no difference, nor does the mark a piece ends with, which only says how long it is quiet after it.
 *
 * tools/make_voice.py makes them: one long recording, and a list of what is where in it.
 */
internal class RecordedWords(private val samples: ShortArray, private val rate: Int, private val places: Map<String, IntRange>) {
  /** Something there is a recording of, and how long it is quiet after it, in ms. */
  data class Piece(val words: String, val restMs: Int)

  private val longest = places.keys.maxOfOrNull { it.count { c -> c == ' ' } + 1 } ?: 0

  val known: Set<String> get() = places.keys

  /** What [text] is said with, or null where some of it was never recorded. */
  fun pieces(text: String): List<Piece>? {
    val words = text.trim().lowercase().replace('\u2019', '\'').split(SPACES)
    val said = ArrayList<Piece>()
    var at = 0
    while (at < words.size) {
      // The marks within a piece belong to it: "right 1" is not what "Right, 1 and 2" begins with.
      fun upTo(end: Int) = words.subList(at, end).joinToString(" ").trimEnd { it == ',' || it in STOPS }
      val end = (minOf(words.size, at + longest) downTo at + 1).firstOrNull { upTo(it) in places } ?: return null
      said += Piece(upTo(end), restAfter(words[end - 1]))
      at = end
    }
    return said
  }

  /** [text] ready to be said from [pan], -1 at the player's left to 1 at the right, or null where some of it was never recorded. */
  fun line(text: String, pan: Float, told: Synth.Told? = null): Synth.Line? {
    val said = pieces(text) ?: return null
    val at = said.map { places.getValue(it.words) }
    return Synth.Line(text, samples, rate, IntArray(said.size) { at[it].first }, IntArray(said.size) { at[it].last + 1 },
      IntArray(said.size) { if (it == 0) 0 else said[it - 1].restMs }, pan, told)
  }

  companion object {
    /** How long it is quiet between two pieces, at a comma and at a full stop. Every piece ends in a breath of its own. */
    const val WORD_MS = 10
    const val COMMA_MS = 45
    const val STOP_MS = 220
    private val SPACES = Regex("\\s+")
    private const val STOPS = ".:?!\u2026"

    private fun restAfter(word: String) = when (word.last()) {
      ',' -> COMMA_MS
      in STOPS -> STOP_MS
      else -> WORD_MS
    }

    const val LIST = "voice/words.txt"
    const val SOUND = "voice/words.pcm"

    fun load(assets: AssetManager): RecordedWords =
      read(assets.open(LIST).bufferedReader().use { it.readLines() }, assets.open(SOUND).use { it.readBytes() })

    /** The [list] begins with how many samples there are to a second; then come the words of each piece, where it begins and how long it is. */
    fun read(list: List<String>, sound: ByteArray): RecordedWords {
      val places = list.drop(1).filter { it.isNotBlank() }.associate { line ->
        val (words, from, count) = line.split('\t')
        words to (from.toInt() until from.toInt() + count.toInt())
      }
      val shorts = ByteBuffer.wrap(sound).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
      return RecordedWords(ShortArray(shorts.remaining()).also { shorts.get(it) }, list.first().toInt(), places)
    }
  }
}
