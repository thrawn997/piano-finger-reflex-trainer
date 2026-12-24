package com.pianoreflex.trainer

import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** Listens to what the app says with its recorded words, in place of the speaker. */
internal class SaidAloud(activity: MainActivity) : PromptVoice.Mouth {
  val lines = ArrayList<Synth.Line>()
  /** Whether each of them waited for the end of the one before, or cut it off. */
  val waited = ArrayList<Boolean>()
  /** How often it was told to be quiet. */
  var hushed = 0
  /** Whether the app's sound runs. */
  var open = true

  val words get() = lines.map { it.text }
  val last get() = lines.lastOrNull()?.text

  init { setField(getField<PromptVoice>(activity, "voice"), "mouth", this) }

  override fun canSpeak() = open
  override fun say(line: Synth.Line, follows: Boolean) {
    lines += line
    waited += follows
  }
  override fun hush() { hushed++ }

  /** The newest line is heard from beginning to end, [from] on the clock the round is timed by. */
  fun heard(from: Long, until: Long) = lines.last().told!!.run { began(from); ended(until, true) }
}
