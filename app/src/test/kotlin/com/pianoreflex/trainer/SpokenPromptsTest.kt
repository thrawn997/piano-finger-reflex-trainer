package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.widget.Button
import java.time.Duration
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** Spoken-prompt reliability for players who practice by ear without looking at the visual card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpokenPromptsTest {
  @Before fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  private fun prefs() = RuntimeEnvironment.getApplication()
    .getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)

  @Test fun pendingFirstPromptIsSpokenOnceTtsInitializesAndStopsInOnStop() {
    prefs().edit().putBoolean("voiceOn", true).putBoolean("soundOn", false).commit()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())

    // Start a round BEFORE TextToSpeech.onInit fires: the first prompt must not be lost.
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    val tts = getField<TextToSpeech?>(activity, "tts")
    assertNotNull("TTS should be initialized when spoken prompts are requested", tts)
    assertFalse("TTS has not finished initializing yet", getField<Boolean>(activity, "ttsOk"))
    val voice = shadowOf(tts!!)
    assertTrue("nothing spoken before onInit", voice.spokenTextList.isEmpty())

    val practice = getField<PracticeRound>(activity, "practice")
    val expectedFirst = activity.getString(if (practice.curRight) R.string.hand_right_title else R.string.hand_left_title) +
      ", " + StatsStore.noteSpoken(practice.curNote)
    activity.onInit(TextToSpeech.SUCCESS)
    clock.idle()
    assertEquals(expectedFirst, voice.lastSpokenText)

    // Leaving the app stops TTS cleanly.
    controller.pause().stop()
    clock.idle()
    assertTrue("onStop should stop TTS", voice.isStopped)
    controller.destroy()
  }

  @Test fun wrongHandSpeaksWarningAndRepeatsPromptEvenWhenKeySoundsAreOff() {
    prefs().edit().putBoolean("voiceOn", true).putBoolean("soundOn", false).commit()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val hands = getField<HandTracker>(activity, "hands")
    setField(hands, "job", kotlinx.coroutines.Job())
    callInstanceMethod<Unit>(activity, "showHandsButton")

    val tts = getField<TextToSpeech?>(activity, "tts")
    assertNotNull("showHandsButton should initialize TTS when voiceOn is on even if soundOn is off", tts)
    activity.onInit(TextToSpeech.SUCCESS)
    val voice = shadowOf(tts!!)

    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    val practice = getField<PracticeRound>(activity, "practice")
    practice.curRight = false
    practice.curNote = "C"

    callInstanceMethod<Unit>(
      activity,
      "notAsAsked",
      org.robolectric.util.ReflectionHelpers.ClassParameter.from(String::class.java, "wrong hand, asked for again"),
      org.robolectric.util.ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, R.string.voice_wrong_hand),
      org.robolectric.util.ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 60)
    )
    val spoken = voice.spokenTextList
    assertTrue("expected warning followed by repeated prompt, got $spoken", spoken.size >= 2)
    assertEquals(activity.getString(R.string.voice_wrong_hand), spoken[spoken.size - 2])
    assertEquals(activity.getString(R.string.hand_left_title) + ", C", spoken.last())
    assertEquals(TextToSpeech.QUEUE_ADD, voice.queueMode)
    controller.pause().stop().destroy()
  }

  @Test fun wrongKeyRepeatsPromptAndNaturalRoundFinishSpeaksRoundComplete() {
    prefs().edit().putBoolean("voiceOn", true).putBoolean("soundOn", false).putInt("roundLength", Progress.MIN_SAMPLES).commit()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    callInstanceMethod<Unit>(activity, "ensureTts")
    activity.onInit(TextToSpeech.SUCCESS)
    val voice = shadowOf(getField<TextToSpeech>(activity, "tts"))
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val practice = getField<PracticeRound>(activity, "practice")

    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    practice.curRight = true
    practice.curNote = "D"
    val beforeWrong = voice.spokenTextList.size

    // Pressing wrong key E (MIDI 64) re-speaks the asked prompt ("Right, D").
    midi.onNoteOn(64, 90, "Test piano")
    clock.idle()
    assertEquals(beforeWrong + 1, voice.spokenTextList.size)
    assertEquals(activity.getString(R.string.hand_right_title) + ", D", voice.lastSpokenText)

    // Completing all prompts in the round speaks "Round complete".
    repeat(Progress.MIN_SAMPLES) {
      val want = 60 + StatsStore.noteSemitone(practice.curNote)
      midi.onNoteOn(want, 90, "Test piano")
      clock.idleFor(Duration.ofMillis(1000))
    }
    assertFalse(practice.running)
    assertEquals(activity.getString(R.string.voice_round_done), voice.lastSpokenText)

    // Stopping a round manually does NOT speak "Round complete".
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    val beforeStop = voice.spokenTextList.size
    activity.findViewById<Button>(R.id.btnStart).performClick()
    clock.idle()
    assertEquals(beforeStop, voice.spokenTextList.size)
    controller.pause().stop().destroy()
  }
}
