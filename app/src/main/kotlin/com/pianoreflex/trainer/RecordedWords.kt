package com.pianoreflex.trainer

import android.content.res.AssetManager

/**
 * What one voice has recorded, and how to say something with it. A text is said with the longest recordings there are. Every
 * prompt is one, except where a key is held down: "Right, hold C with 1" and "then 3, E" are two. What nobody recorded whole is
 * put together from shorter ones, and what has a word in it that was never recorded cannot be said at all. Capitals make no
 * difference, nor does the mark a recording ends with, which only says how long it is quiet after it.
 *
 * tools/make_voice.py makes them: for each voice one packed file, and a list of what is where in it. They are unpacked as they
 * are said.
 */
internal class RecordedWords(private val packed: ByteArray, private val rate: Int, private val places: Map<String, Place>) {
  /** Where in the file a recording begins, and how many samples it has. */
  class Place(val from: Int, val samples: Int)

  /** Something there is a recording of, and how long it is quiet after it, in ms. */
  data class Piece(val words: String, val restMs: Int)

  private val longest = places.keys.maxOfOrNull { it.count { c -> c == ' ' } + 1 } ?: 0

  val known: Set<String> get() = places.keys

  /** What [text] is said with, or null where some of it was never recorded. */
  fun pieces(text: String): List<Piece>? {
    val words = text.trim().lowercase().replace('\u2019', '\'').split(SPACES)
    fun from(at: Int): List<Piece>? {
      if (at == words.size) return emptyList()
      for (end in minOf(words.size, at + longest) downTo at + 1) {
        // The marks within a piece belong to it: "right 1" is not what "Right, 1 and 2" begins with.
        val piece = words.subList(at, end).joinToString(" ").trimEnd { it == ',' || it in STOPS }
        // The longest will not do where nothing goes on from it: "right 1, c" leaves "sharp" over.
        if (piece in places) from(end)?.let { return listOf(Piece(piece, restAfter(words[end - 1]))) + it }
      }
      return null
    }
    return from(0)
  }

  /** [text] ready to be said from [pan], -1 at the player's left to 1 at the right, or null where some of it was never recorded. */
  fun line(text: String, pan: Float, told: Synth.Told? = null): Synth.Line? {
    val said = pieces(text) ?: return null
    val sounds = said.map { piece -> places.getValue(piece.words).let { Packed(packed, it.from).samples(it.samples) } }
    val until = IntArray(said.size)
    sounds.foldIndexed(0) { i, from, sound -> (from + sound.size).also { until[i] = it } }
    val samples = ShortArray(until.last())
    sounds.forEachIndexed { i, sound -> sound.copyInto(samples, until[i] - sound.size) }
    return Synth.Line(text, samples, rate, IntArray(said.size) { until[it] - sounds[it].size }, until,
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

    /** The voices there are. */
    const val FEMALE = "female"
    const val MALE = "male"

    fun load(assets: AssetManager, voice: String): RecordedWords =
      read(assets.open("voice/$voice.txt").bufferedReader().use { it.readLines() }, assets.open("voice/$voice.bin").use { it.readBytes() })

    /** The [list] begins with how many samples there are to a second; then come the words of each recording, where it begins and how many samples it has. */
    fun read(list: List<String>, packed: ByteArray): RecordedWords {
      val places = list.drop(1).filter { it.isNotBlank() }.associate { line ->
        val (words, from, samples) = line.split('\t')
        words to Place(from.toInt(), samples.toInt())
      }
      return RecordedWords(packed, list.first().toInt(), places)
    }
  }
}
