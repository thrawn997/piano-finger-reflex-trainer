package com.pianoreflex.trainer

import android.content.Context
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * A prompt as it is said, as short as it can be: a player who listens cannot play before the last word of it.
 *
 * @param side 1 for the right hand, -1 for the left and 0 for both.
 * @param finger 0 where none is asked for.
 * @param note empty where the player is to read it from the staff.
 * @param higherFinger the second of two keys to be played together, or 0.
 * @param holdNote a key to be held down meanwhile with [holdFinger], or empty.
 * @param back a run went wrong, and begins again from [note].
 */
internal class SpokenPrompt(
  val side: Int,
  private val finger: Int = 0,
  private val note: String = "",
  private val higherFinger: Int = 0,
  private val holdNote: String = "",
  private val holdFinger: Int = 0,
  private val back: Boolean = false,
) {
  fun words(res: Resources): String {
    val hand = res.getString(if (side > 0) R.string.hand_right_title else if (side < 0) R.string.hand_left_title else R.string.voice_both)
    return when {
      back && note.isNotEmpty() -> res.getString(R.string.voice_back, note)
      higherFinger > 0 -> res.getString(R.string.voice_staff_pairs, hand, finger, higherFinger)
      holdNote.isNotEmpty() -> res.getString(R.string.voice_hold, hand, holdNote, holdFinger, finger, note)
      else -> (if (finger > 0) "$hand $finger" else hand) + (if (note.isEmpty()) "" else ", $note")
    }
  }
}

/**
 * Everything the app says aloud.
 *
 * It is said with words that were recorded beforehand ([RecordedWords]), through the app's own sound: they begin at once,
 * are the same on every device, and a prompt comes from the side of the hand it asks for. What was never recorded is left to
 * the device's own voice, and so is everything where the app's sound does not run.
 */
internal class PromptVoice(private val context: Context, private val mouth: Mouth, private val timing: VoiceTiming) {
  /** What the recorded words are said with. */
  interface Mouth {
    fun canSpeak(): Boolean
    /** Says [line] at once, in place of what is being said, or after it where it [follows]. */
    fun say(line: Synth.Line, follows: Boolean)
    fun hush()
  }

  private val clock = Handler(Looper.getMainLooper())
  /** Who speaks: one of the voices there are recordings of. */
  var speaker = RecordedWords.FEMALE
  private var recorded: RecordedWords? = null
  private var recordedBy = ""
  /** The longest that it took to unpack what was to be said, in ms. */
  private var slowest = 9L
  private var asked: SpokenPrompt? = null
  /** Until when something other than a prompt is being said. A prompt waits for the end of it. */
  private var tellingUntil = -1L
  private var helped = 0
  private var helpedThisOne = false
  /** The prompt is being held back to see whether it is needed, and not only until the playing has come to rest. */
  private var waiting = false

  /** The device's own voice, once something has been left to it. */
  private var device: TextToSpeech? = null
  private var deviceReady = false
  private var leftToDevice: (() -> Unit)? = null

  private val slow = Runnable {
    if (waiting) {
      if (!helpedThisOne) helped++
      helpedThisOne = true
    }
    sayPrompt()
  }

  /** Reads the recordings now, so that the first word is not kept waiting for them. */
  fun prepare() { recordings() }

  /** What the one who speaks has recorded, or null where it cannot be read. It is read once. */
  private fun recordings(): RecordedWords? {
    if (recordedBy == speaker) return recorded
    recordedBy = speaker
    val began = SystemClock.elapsedRealtime()
    recorded = runCatching { RecordedWords.load(context.assets, speaker) }
      .onSuccess { DiagLog.log("voice", "${it.known.size} recordings of the $speaker voice, read in ${SystemClock.elapsedRealtime() - began} ms") }
      .onFailure { DiagLog.log("voice", "no recordings of the $speaker voice: $it") }.getOrNull()
    return recorded
  }

  /** A new prompt: it is said at once or, where the voice [waits], if no key has been played after [SLOW_MS]. */
  fun ask(prompt: SpokenPrompt, waits: Boolean) {
    asked = prompt
    helpedThisOne = false
    if (waits) hush()
    again(prompt, waits)
  }

  /**
   * The same prompt is still to be played, after a wrong key or something said of the last one. It may have become a shorter one.
   *
   * @param rest how long no key is to have been played before it is said, where the voice does not wait anyway.
   */
  @JvmOverloads
  fun again(prompt: SpokenPrompt, waits: Boolean, rest: Long = 0) {
    clock.removeCallbacks(slow)
    asked = prompt
    waiting = waits
    val after = if (waits) SLOW_MS else rest
    if (after > 0) clock.postDelayed(slow, after) else sayPrompt()
  }

  /** A key has been played: the player has made up their mind, and needs no help with this prompt unless it is asked for [again]. */
  fun answered() = clock.removeCallbacks(slow)

  /** The right key has been played: what is left of the prompt need not be heard, and would only be in the way of the notes. */
  fun played() {
    answered()
    hush()
  }

  /** Says something that is not a prompt, in place of whatever is being said or, where it [follows], after it. */
  fun tell(text: String, follows: Boolean = false) {
    val now = SystemClock.uptimeMillis()
    val after = follows && now < tellingUntil
    tellingUntil = (if (after) tellingUntil else now + LAG_MS) + say(text, 0f, after, null)
  }

  /** Nothing more is said of the prompt, nor of anything else. */
  fun quiet() {
    asked = null
    clock.removeCallbacks(slow)
    leftToDevice = null
    tellingUntil = -1L
    mouth.hush()
    device?.stop()
  }

  /** The round is over. Returns with how many of its prompts a voice that waits had to help. */
  fun roundOver(): Int {
    clock.removeCallbacks(slow)
    asked = null
    return helped.also { helped = 0 }
  }

  fun close() {
    quiet()
    device?.shutdown()
    device = null
  }

  private fun sayPrompt() {
    val prompt = asked ?: return
    say(prompt.words(context.resources), prompt.side * SIDE, SystemClock.uptimeMillis() < tellingUntil, heard)
  }

  /** Cuts a prompt off, but not something else that is being said. */
  private fun hush() {
    if (SystemClock.uptimeMillis() >= tellingUntil) mouth.hush()
  }

  /** Returns how long it takes to say, in ms, as well as that is known. */
  private fun say(text: String, pan: Float, follows: Boolean, told: Synth.Told?): Long {
    val words = if (mouth.canSpeak()) recordings() else null
    val began = SystemClock.elapsedRealtime()
    val line = words?.line(text, pan, told)
    val took = SystemClock.elapsedRealtime() - began
    if (took > slowest) {
      slowest = took
      DiagLog.log("voice", "unpacking \"$text\" took $took ms")
    }
    if (line == null) {
      leaveToDevice(text, follows, told)
      return DEVICE_MS
    }
    mouth.say(line, follows)
    return line.ms().toLong()
  }

  /** When a prompt begins and finishes being read out, on the clock the round is timed by. */
  private val heard = object : Synth.Told {
    override fun began(at: Long) = timing.began(at)
    override fun ended(at: Long, whole: Boolean) = if (whole) timing.finished(at) else timing.lost()
  }

  private fun leaveToDevice(text: String, follows: Boolean, told: Synth.Told?) {
    val say = {
      device?.speak(text, if (follows) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, if (told != null) PROMPT else "")
      Unit
    }
    if (deviceReady) return say()
    // Only the last thing is worth saying once the device has found its voice.
    leftToDevice = say
    if (device == null) {
      DiagLog.log("voice", if (mouth.canSpeak()) "\"$text\" was never recorded, left to the device's voice" else "the app's sound does not run, left to the device's voice")
      device = TextToSpeech(context.applicationContext, ::deviceAnswered)
    }
  }

  private fun deviceAnswered(status: Int) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      clock.post { deviceAnswered(status) }
      return
    }
    val voice = device ?: return
    deviceReady = status == TextToSpeech.SUCCESS
    DiagLog.log("voice", if (deviceReady) "the device's voice is ready" else "the device has no voice to offer, code $status")
    if (!deviceReady) return
    voice.language = Locale.US
    voice.setSpeechRate(1.1f)
    voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(id: String) { if (id == PROMPT) heard.began(SystemClock.elapsedRealtime()) }
      override fun onDone(id: String) { if (id == PROMPT) heard.ended(SystemClock.elapsedRealtime(), true) }
      override fun onStop(id: String, interrupted: Boolean) { if (id == PROMPT) heard.ended(SystemClock.elapsedRealtime(), false) }
      @Deprecated("Deprecated in Java") override fun onError(id: String) = onStop(id, true)
    })
    leftToDevice?.invoke()
    leftToDevice = null
  }

  companion object {
    /** How long a player has to read the card for themselves before a voice that waits helps out. */
    const val SLOW_MS = 2000L
    /** After a slip in a run: how long the hand is still before it is told where to go. The keys of a run are closer together. */
    const val REST_MS = 700L
    /** How far to the side a hand's prompts come from. */
    const val SIDE = .6f
    /** At most this much later than it was asked for something is heard. A prompt that waits for nothing any more is said at once. */
    private const val LAG_MS = 80L
    /** About how long the device takes over something short. */
    private const val DEVICE_MS = 1200L
    private const val PROMPT = "prompt"
  }
}
