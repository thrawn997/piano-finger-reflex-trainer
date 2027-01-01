package com.pianoreflex.trainer

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.Button
import android.widget.TextView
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
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

private val VOICES = listOf(RecordedWords.FEMALE, RecordedWords.MALE)

/** What the app says aloud, when, and from which side. */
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

  /** The app with its voice on, and someone listening to it. */
  private inner class Listening(late: Boolean = false, length: Int = 20) {
    init { prefs().edit().putBoolean("voiceOn", true).putBoolean("voiceLate", late).putBoolean("soundOn", false).putInt("roundLength", length).commit() }
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()!!
    val activity = controller.get()!!
    val clock = shadowOf(Looper.getMainLooper())!!
    val voice = SaidAloud(activity)
    val practice = getField<PracticeRound>(activity, "practice")!!
    private val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")

    fun tapStart() { activity.findViewById<Button>(R.id.btnStart).performClick(); clock.idle() }
    fun key(midiNote: Int) { midi.onNoteOn(midiNote, 90, "Test piano"); clock.idle() }
    fun pass(ms: Long) = clock.idleFor(Duration.ofMillis(ms))
    fun askedFor() = 60 + StatsStore.noteSemitone(practice.curNote)
    /** The prompt that is up is this one from here on, and is read out again. */
    fun ask(right: Boolean, note: String, finger: Int = 1) {
      practice.curRight = right
      practice.curNote = note
      practice.curFinger = finger
      callInstanceMethod<Unit>(activity, "speakAgain")
    }
    fun last() = getField<List<TrainerAudioStore.Rep>>(activity, "history").last()
    fun done() { controller.pause().stop().destroy() }
  }

  /** Everything the drills ask for in a long while, as it is said. */
  private fun Listening.everyPrompt(): Set<String> {
    val asked = sortedSetOf<String>()
    fun draw(times: Int, vararg on: String) {
      for (flag in listOf("lettersOnly", "bothHands", "runs", "blackKeys", "holdPlay", "staffNotes", "staffFingers", "staffPairs", "staffBass", "mixedReview")) {
        setField(activity, flag, flag in on)
      }
      repeat(times) {
        practice.nextPrompt(callInstanceMethod(activity, "practiceSettings"), emptyList(), 0)
        asked += callInstanceMethod<SpokenPrompt>(activity, "spokenPrompt").words(activity.resources)
      }
    }
    draw(1500)
    draw(300, "lettersOnly")
    draw(1500, "bothHands")
    draw(300, "runs")
    draw(1000, "blackKeys")
    draw(4000, "holdPlay")
    draw(100, "staffNotes")
    draw(200, "staffNotes", "staffFingers")
    draw(200, "staffNotes", "staffBass", "staffFingers")
    draw(500, "staffNotes", "staffPairs")
    draw(500, "staffNotes", "staffPairs", "staffFingers")
    draw(300, "mixedReview")
    // A run that went wrong is begun again from the white key it began with.
    for (note in PracticeRound.WHITE) asked += SpokenPrompt(1, 0, note, back = true).words(activity.resources)
    return asked
  }

  @Test fun everyPromptWasRecordedAsOnePhraseInEitherVoice() = with(Listening()) {
    val asked = everyPrompt()
    assertTrue("${asked.size} prompts, as ${asked.filterIndexed { i, _ -> i % 40 == 0 }}", asked.size in 300..500)
    for (voice in VOICES) {
      val words = RecordedWords.load(activity.assets, voice)
      // Only a key to hold and the one to play with it come in two halves, which meet at the comma between them.
      assertEquals(voice, emptyList<String>(), asked.filter { words.pieces(it)?.size != if ("hold" in it) 2 else 1 })
    }
    done()
  }

  @Test fun everythingElseThereIsToSayWasRecordedInEitherVoice() {
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    val res = activity.resources
    val texts = LinkedHashSet<String>()
    for (id in listOf(R.string.voice_wrong_hand, R.string.voice_wrong_finger, R.string.voice_round_done, R.string.path_voice_all,
      R.string.guide_card_first, R.string.guide_card_second, R.string.guide_card_third, R.string.guide_card_not_c, R.string.guide_card_not_higher,
      R.string.guide_card_not_black, R.string.guide_card_too_wide, R.string.guide_card_spacing, R.string.guide_card_black_spacing,
      R.string.guide_card_ready, R.string.guide_card_remembered, R.string.guide_card_retry)) texts += res.getString(id)
    val steps = (0 until LessonPath.STEPS).map { res.getString(R.string.path_voice_next, activity.stepLabel(it)) }
    texts += steps
    for (voice in VOICES) {
      val words = RecordedWords.load(activity.assets, voice)
      assertEquals(voice, emptyList<String>(), texts.filter { words.pieces(it)?.size != 1 })
      // The end of a round and what comes of it are two sentences.
      assertEquals(voice, listOf(2), steps.map { words.pieces(res.getString(R.string.voice_round_and_path, res.getString(R.string.voice_round_done), it))?.size }.distinct())
      // What no drill asks for so far can be put together, should one do so some day.
      val notes = (StatsStore.WHITE_NOTES + StatsStore.BLACK_NOTES).map(StatsStore::noteSpoken)
      val others = listOf(-1, 0, 1).flatMap { side -> (0..5).flatMap { finger -> notes.map { SpokenPrompt(side, finger, it).words(res) } } }
      assertEquals(voice, emptyList<String>(), others.filter { words.pieces(it) == null })
    }
  }

  @Test fun aPromptIsShortAndComesFromTheSideOfItsHand() = with(Listening()) {
    tapStart()
    // Letters: the hand and the note.
    ask(true, "B")
    assertEquals("Right, B", voice.last)
    assertEquals(PromptVoice.SIDE, voice.lines.last().pan)
    ask(false, "D")
    assertEquals("Left, D", voice.last)
    assertEquals(-PromptVoice.SIDE, voice.lines.last().pan)

    fun drill(flag: String) {
      for (f in listOf("lettersOnly", "bothHands", "runs", "blackKeys", "holdPlay", "staffNotes")) setField(activity, f, f == flag)
    }
    drill("")
    ask(true, "E", 3)
    assertEquals("Right 3, E", voice.last)
    // A run is asked for by where it begins, and nothing else.
    drill("runs")
    ask(false, "C", 5)
    assertEquals("Left, C", voice.last)
    // Both hands are asked for from the middle.
    drill("bothHands")
    ask(true, "G", 2)
    assertEquals("Both 2, G", voice.last)
    assertEquals(0f, voice.lines.last().pan)
    drill("blackKeys")
    ask(true, "F#")
    assertEquals("Right, F sharp", voice.last)
    // Once the key to hold is down, only the other is asked for.
    drill("holdPlay")
    practice.holdNote = "C"
    practice.holdFinger = 1
    practice.holdDown = false
    ask(true, "E", 3)
    assertEquals("Right, hold C with 1, then 3, E", voice.last)
    practice.holdDown = true
    ask(true, "G", 5)
    assertEquals("Right 5, G", voice.last)
    // On the staff the hand is told, and the finger where one is printed, but not the note.
    drill("staffNotes")
    ask(false, "A", 2)
    assertEquals("Left", voice.last)
    setField(activity, "staffFingers", true)
    ask(false, "A", 2)
    assertEquals("Left 2", voice.last)
    done()
  }

  @Test fun wrongHandIsSaidFirstAndThePromptFollows() = with(Listening()) {
    tapStart()
    ask(false, "C")
    callInstanceMethod<Unit>(activity, "notAsAsked", from(String::class.java, "wrong hand, asked for again"),
      from(Int::class.javaPrimitiveType, R.string.voice_wrong_hand), from(Int::class.javaPrimitiveType, 60))
    assertEquals(listOf("Wrong hand", "Left, C"), voice.words.takeLast(2))
    // The words about the last key cut off whatever is being said; the prompt waits for the end of them.
    assertEquals(listOf(false, true), voice.waited.takeLast(2))
    assertEquals(0f, voice.lines[voice.lines.size - 2].pan)
    // Once they are over, the next prompt has nothing to wait for.
    pass(1000)
    ask(true, "G")
    assertFalse(voice.waited.last())
    done()
  }

  @Test fun theRightKeyEndsThePromptButNotWhatIsSaidOfTheKeyBefore() = with(Listening()) {
    tapStart()
    ask(true, "D")
    val hushed = voice.hushed
    // The wrong key ends nothing: it is told again what to play.
    key(64)
    assertEquals(hushed, voice.hushed)
    key(62)
    assertTrue(last().correct)
    assertEquals(hushed + 1, voice.hushed)
    // Someone who is being told of the wrong hand hears it to the end, whatever they play meanwhile.
    pass(1000)
    callInstanceMethod<Unit>(activity, "notAsAsked", from(String::class.java, "wrong hand"),
      from(Int::class.javaPrimitiveType, R.string.voice_wrong_hand), from(Int::class.javaPrimitiveType, 60))
    key(askedFor())
    assertEquals(hushed + 1, voice.hushed)
    done()
  }

  @Test fun aRunIsHeardWithoutAVoiceOverIt() = with(Listening()) {
    tapStart()
    setField(activity, "lettersOnly", false)
    setField(activity, "runs", true)
    ask(true, "C")
    assertEquals("Right, C", voice.last)
    val hushed = voice.hushed
    key(60)
    assertEquals(hushed + 1, voice.hushed)
    assertTrue(practice.running && !practice.awaiting)
    done()
  }

  @Test fun theTurnOfARunIsAskedForByTheFingerItBeginsWith() = with(Listening()) {
    val history = getField<MutableList<TrainerAudioStore.Rep>>(activity, "history")
    val now = System.currentTimeMillis()
    for (i in 0 until 28) history += TrainerAudioStore.Rep(now - 400_000 + i * 5000, StatsStore.RUNS, i % 2 == 0, 1, StatsStore.WHITE_NOTES[i / 2 % 7],
      900, true, -1, 1200, 60, true).apply { slowGap = 4 }
    setField(activity, "lettersOnly", false)
    setField(activity, "runs", true)
    tapStart()
    val card = { activity.studioHost().keyboardPrompt()!! }
    assertEquals("a run is so long, as they are uneven: 1.6 s for eight steps", 200, card().pace)
    assertEquals(RunJudge.Way.WHOLE, card().run)
    assertEquals("Right, ${practice.curNote}".takeIf { practice.curRight } ?: "Left, ${practice.curNote}", voice.last)
    repeat(2) { callInstanceMethod<Unit>(activity, "nextCard") }
    assertEquals(RunJudge.Way.TURN, card().run)
    assertEquals(3, card().finger)
    assertEquals(if (practice.curRight) "Right hand \u00B7 turn" else "Left hand \u00B7 turn", card().hand)
    assertEquals((if (practice.curRight) "Right 3, " else "Left 3, ") + practice.curNote, voice.last)
    done()
  }

  @Test fun afterASlipInARunItIsSaidWhereToGoBackToOnceTheHandHasComeToRest() = with(Listening()) {
    tapStart()
    setField(activity, "lettersOnly", false)
    setField(activity, "runs", true)
    ask(true, "C")
    val said = voice.lines.size
    val round = getField<RoundTally>(activity, "round")
    // A run from D: one slip, and nobody talks into the rest of it.
    for (note in listOf(62, 64, 65, 67, 69, 67, 65, 64, 62)) {
      key(note)
      pass(250)
    }
    assertEquals(1, round.misses)
    assertEquals(said, voice.lines.size)
    pass(500)
    assertEquals(said + 1, voice.lines.size)
    assertEquals("Back to C", voice.last)
    assertEquals("from the side of its hand", PromptVoice.SIDE, voice.lines.last().pan)
    pass(10_000)
    assertEquals("and it is said once", said + 1, voice.lines.size)

    // One that goes wrong on its way and is begun again at once needs no voice.
    for (note in listOf(60, 62, 64, 67, 60)) {
      key(note)
      pass(400)
    }
    assertEquals(2, round.misses)
    pass(3000)
    assertEquals(said + 1, voice.lines.size)
    for (note in listOf(62, 64, 65, 67, 65, 64, 62, 60)) {
      key(note)
      pass(200)
    }
    assertTrue(last().correct && last().runMs > 0)
    assertEquals(2, round.misses)
    assertEquals("a wrong key and the run", 2, getField<List<TrainerAudioStore.Rep>>(activity, "history").size)
    done()
  }

  @Test fun aWrongKeyRepeatsThePromptAndOnlyAFinishedRoundIsAnnounced() = with(Listening(length = Progress.MIN_SAMPLES)) {
    tapStart()
    ask(true, "D")
    val before = voice.lines.size
    key(64)
    assertEquals(before + 1, voice.lines.size)
    assertEquals("Right, D", voice.last)
    repeat(Progress.MIN_SAMPLES) {
      key(askedFor())
      pass(1000)
    }
    assertFalse(practice.running)
    assertEquals("Round complete", voice.last)

    // A round that is stopped is not announced, and what was being read out is not finished.
    tapStart()
    val said = voice.lines.size
    val hushed = voice.hushed
    tapStart()
    assertFalse(practice.running)
    assertEquals(said, voice.lines.size)
    assertTrue(voice.hushed > hushed)
    done()
  }

  @Test fun theTimeAfterTheVoiceIsMeasuredToTheEndOfItsLastWord() = with(Listening()) {
    tapStart()
    val began = SystemClock.elapsedRealtime()
    voice.heard(began + 30, began + 700)
    pass(1100)
    key(askedFor())
    assertTrue(last().correct)
    assertEquals(1100.0, last().ms.toDouble(), 20.0)
    assertEquals(400.0, last().afterVoiceMs.toDouble(), 20.0)
    // Played before it had finished: no time at all after it.
    pass(1000)
    voice.heard(SystemClock.elapsedRealtime(), SystemClock.elapsedRealtime() + 5000)
    pass(300)
    key(askedFor())
    assertEquals(0, last().afterVoiceMs)
    done()
  }

  @Test fun aVoiceThatWaitsSpeaksOnlyWhenThePlayerIsSlow() = with(Listening(late = true, length = Progress.MIN_SAMPLES)) {
    tapStart()
    assertEquals("the card comes first", emptyList<String>(), voice.words)
    // A quick answer needs no voice.
    pass(900)
    key(askedFor())
    assertTrue(last().correct)
    pass(1000)
    assertEquals(emptyList<String>(), voice.words)
    // A slow one gets it once, and the whole time counts.
    pass(PromptVoice.SLOW_MS)
    assertEquals(1, voice.lines.size)
    assertTrue(voice.last!!.endsWith(", " + StatsStore.noteSpoken(practice.curNote)))
    pass(3000)
    assertEquals(1, voice.lines.size)
    voice.heard(SystemClock.elapsedRealtime() - 3000, SystemClock.elapsedRealtime() - 2300)
    key(askedFor())
    assertTrue(last().correct)
    assertEquals(-1, last().afterVoiceMs)
    // After a wrong key the player is given the same time again.
    pass(1000)
    val asked = askedFor()
    key(if (asked == 60) 62 else 60)
    assertEquals(1, voice.lines.size)
    pass(PromptVoice.SLOW_MS - 100)
    assertEquals(1, voice.lines.size)
    pass(200)
    assertEquals(2, voice.lines.size)
    // The rest of the round is played from the card, and how many were is told at the end of it.
    repeat(Progress.MIN_SAMPLES - 2) {
      key(askedFor())
      pass(1000)
    }
    assertFalse(practice.running)
    assertEquals(Progress.MIN_SAMPLES - 2, getField<RoundResult>(activity, "roundResult").alone)
    val log = DiagLog.shared().text()
    assertTrue(log, "voice: waited in the round, and had to help with 2 prompts, ${Progress.MIN_SAMPLES} played" in log)
    // Nothing is said after the end of the round but that it is over.
    pass(5000)
    assertEquals("Round complete", voice.last)
    assertEquals(3, voice.lines.size)
    done()
  }

  @Test fun whenTheVoiceSpeaksIsChosenInSettings() {
    // Someone who had the prompts spoken before there was a choice has them spoken at once, as they were.
    prefs().edit().putBoolean("voiceOn", true).commit()
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val voice = SaidAloud(activity)
    assertEquals(MainActivity.VOICE_NOW, activity.voiceWhen())
    val choices = activity.voiceChoices
    fun choose(which: Int) { choices.check(choices.getChildAt(which).id); shadowOf(Looper.getMainLooper()).idle() }
    val seen = ArrayList<List<Boolean>>()
    for (which in listOf(MainActivity.VOICE_LATE, MainActivity.VOICE_OFF, MainActivity.VOICE_NOW)) {
      choose(which)
      assertEquals(which, activity.voiceWhen())
      seen += listOf(prefs().getBoolean("voiceOn", false), prefs().getBoolean("voiceLate", false))
    }
    assertEquals(listOf(listOf(true, true), listOf(false, false), listOf(true, false)), seen)
    // What it sounds like is heard as it is chosen, and only then.
    assertEquals(2, voice.lines.size)
    assertEquals(3, choices.childCount)
    controller.pause().stop().destroy()
  }

  @Test fun whoSpeaksIsChosenInSettingsAndHeardAtOnce() {
    prefs().edit().putBoolean("voiceOn", true).commit()
    fun MainActivity.recording(by: String, text: String) = RecordedWords.load(assets, by).line(text, 0f)!!.samples
    fun MainActivity.choose(name: String) {
      val found = ArrayList<View>()
      findViewById<View>(R.id.groupFeedback).findViewsWithText(found, name, View.FIND_VIEWS_WITH_TEXT)
      found.single { it is Button && it.text == name }.performClick()
      shadowOf(Looper.getMainLooper()).idle()
    }
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()
    val heard = SaidAloud(activity)
    activity.voice.tell("Wrong hand")
    assertArrayEquals("nobody has chosen", activity.recording(RecordedWords.FEMALE, "Wrong hand"), heard.lines.last().samples)
    activity.choose("Male")
    assertEquals(2, heard.lines.size)
    assertArrayEquals(activity.recording(RecordedWords.MALE, heard.last!!), heard.lines.last().samples)
    controller.pause().stop().destroy()

    // The next time it is still the one that was chosen, until the other is.
    val next = Robolectric.buildActivity(MainActivity::class.java).setup()
    val later = SaidAloud(next.get())
    next.get().voice.tell("Wrong hand")
    assertArrayEquals(next.get().recording(RecordedWords.MALE, "Wrong hand"), later.lines.last().samples)
    next.get().choose("Female")
    assertArrayEquals(next.get().recording(RecordedWords.FEMALE, later.last!!), later.lines.last().samples)
    next.pause().stop().destroy()
  }

  @Test fun theAppIsQuietOnceItIsLeft() = with(Listening(late = true)) {
    tapStart()
    val hushed = voice.hushed
    controller.pause().stop()
    clock.idle()
    assertTrue(voice.hushed > hushed)
    pass(5000)
    assertEquals(emptyList<String>(), voice.words)
    controller.destroy()
    Unit
  }

  @Test fun theDevicesOwnVoiceSaysWhatTheAppCannot() = with(Listening()) {
    tapStart()
    val speech = getField<PromptVoice>(activity, "voice")!!
    assertNull("nothing has been left to it", getField<TextToSpeech?>(speech, "device"))
    // Something that was never recorded.
    speech.tell("Bravo")
    val device = shadowOf(getField<TextToSpeech?>(speech, "device")!!)
    assertEquals(emptyList<String>(), device.spokenTextList)
    // The device takes a moment to find its voice. Then the last thing is still worth saying, and no more than that.
    voice.open = false
    ask(true, "B")
    device.onInitListener.onInit(TextToSpeech.SUCCESS)
    clock.idle()
    assertEquals(listOf("Right, B"), device.spokenTextList)
    ask(false, "D")
    assertEquals("Left, D", device.lastSpokenText)
    // With the app's own sound back, its own words are.
    voice.open = true
    ask(true, "A")
    assertEquals("Right, A", voice.last)
    assertEquals("Left, D", device.lastSpokenText)
    done()
  }

  @Test fun thePathSaysThatItsTimesRunFromTheEndOfAVoiceThatSpeaksAtOnce() {
    fun line(late: Boolean): String = with(Listening(late = late)) {
      // Every letter right, but slower than the mark: what is short is the speed.
      val history = getField<MutableList<TrainerAudioStore.Rep>>(activity, "history")
      val from = System.currentTimeMillis() - 600_000
      for (i in 0 until 80) {
        history += TrainerAudioStore.Rep(from + i * 3000, StatsStore.LETTERS, i % 2 == 0, 0, StatsStore.WHITE_NOTES[i % 7], 2500, true, -1, -1, -1, true, "", 1)
      }
      callInstanceMethod<Unit>(activity, "refreshPath", from(Boolean::class.javaPrimitiveType, false))
      activity.findViewById<TextView>(R.id.tvPath).text.toString().also { done() }
    }
    val clause = RuntimeEnvironment.getApplication().getString(R.string.path_clock_voice, "").trim()
    assertTrue(line(false), clause in line(false))
    assertFalse(line(true), clause in line(true))
  }
}
