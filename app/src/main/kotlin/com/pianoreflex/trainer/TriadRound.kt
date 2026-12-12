package com.pianoreflex.trainer

/** Six root-position chords that fit even the shortest C-to-C alignment. */
internal class TriadRound(base: Int, private var asked: Long) {
  companion object {
    const val WINDOW_MS = 150L
    private val names = listOf("C", "D♭", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
    private fun name(midi: Int) = names[midi % 12]
  }

  data class Chord(val root: Int, val minor: Boolean) {
    val keys = listOf(root, root + if (minor) 3 else 4, root + 7)
    val rootName get() = name(root)
    val spelling get() = keys.joinToString("  ") { name(it) }
  }

  enum class Verdict { RIGHT, EXTRA, APART }
  data class Answer(val verdict: Verdict, val reactionMs: Long, val notes: List<Int>)

  private val chords = listOf(0, 2, 5).flatMap { listOf(Chord(base + it, false), Chord(base + it, true)) }.shuffled()
  var done = 0
    private set
  var firstTry = 0
    private set
  val finished get() = done == chords.size
  val chord get() = chords[done]
  private val pressed = mutableMapOf<Int, Long>()
  private val held = mutableSetOf<Int>()
  private var lifted = false
  private var separated = false
  private var extra = false
  private var retry = false

  /** Judge on release so that a fourth note in the same packet cannot slip past a correct first
   * three. The reaction time is still that of the last strike, regardless of how long it was held. */
  fun key(note: Int, down: Boolean, at: Long): Answer? {
    if (finished) return null
    if (down) {
      if (!held.add(note)) return null
      if (lifted) separated = true
      if (note !in chord.keys) extra = true
      pressed[note] = at
      return null
    }
    if (!held.remove(note)) return null
    lifted = true
    if (held.isNotEmpty()) return null
    val last = pressed.values.max()
    val verdict = when {
      extra -> Verdict.EXTRA
      separated || pressed.size != 3 || last - pressed.values.min() > WINDOW_MS -> Verdict.APART
      else -> Verdict.RIGHT
    }
    return Answer(verdict, (last - asked).coerceAtLeast(0), pressed.keys.toList())
  }

  fun ready(now: Long) { asked = now }

  fun advance(answer: Answer, now: Long) {
    if (answer.verdict == Verdict.RIGHT) {
      done++
      if (!retry) firstTry++
      retry = false
    } else retry = true
    asked = now
    pressed.clear()
    held.clear()
    extra = false
    separated = false
    lifted = false
  }
}
