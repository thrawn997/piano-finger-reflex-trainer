package com.pianoreflex.trainer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.Random
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/** Two stacked treble notes struck together: pairing bounds, 120 ms gap rule, finger check, phone and XR UI, and history. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StaffPairsTest {
  @Before
  fun setUp() {
    roomQuestionAnswered()
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
  }

  @Test
  fun pairingStaysWithinTrebleRangeAndAtMostASixthWithNaturalFingerings() {
    val all = StaffPairs.notePairs
    assertTrue("C4+E4 is included", (60 to 64) in all)
    assertTrue("D4+A4 is included", (62 to 69) in all)
    assertTrue("G4+C5 is included", (67 to 72) in all)
    assertFalse("a seventh (C4+B4) is excluded", (60 to 71) in all)
    assertFalse("an octave (C4+C5) is excluded", (60 to 72) in all)

    // Stage 1: C4..G4, 2nds & 3rds only (7 pairs); Stage 2: C4..C5, 2nds..5ths (22 pairs); Stage 3: full (55 pairs).
    val s1 = StaffPairs.pairsForStage(StaffCoach.STAGE_ANCHOR)
    val s2 = StaffPairs.pairsForStage(StaffCoach.STAGE_OCTAVE)
    val s3 = StaffPairs.pairsForStage(StaffCoach.STAGE_FULL)
    assertEquals(7, s1.size)
    assertTrue(s1.all { (lo, hi) -> lo >= Staff.TREBLE_LOW && hi <= StaffCoach.TREBLE_STAGE1_HIGH && StaffPairs.span(lo, hi) in 1..2 })
    assertEquals(22, s2.size)
    assertTrue(s2.all { (lo, hi) -> lo >= Staff.TREBLE_LOW && hi <= StaffCoach.TREBLE_STAGE2_HIGH && StaffPairs.span(lo, hi) in 1..4 })
    assertEquals(all.size, s3.size)
    assertEquals(50, s3.size)

    val rng = Random(42)
    var prev: StaffPair? = null
    repeat(100) {
      val p1 = StaffPairs.pick(prev, rng, StaffCoach.STAGE_ANCHOR)
      assertTrue("stage 1 pair in C4..G4: $p1", p1.lowMidi >= Staff.TREBLE_LOW && p1.highMidi <= StaffCoach.TREBLE_STAGE1_HIGH && p1.span in 1..2)
      if (p1.span == 1) assertEquals("stage 1 2nd uses 1+2", "1+2", p1.fingersLabel)
      if (p1.span == 2) assertTrue("stage 1 3rd uses anchor fingering: $p1", p1.fingersLabel == "1+3" || p1.fingersLabel == "2+4")
      prev = p1
    }
    prev = null
    repeat(100) {
      val p2 = StaffPairs.pick(prev, rng, StaffCoach.STAGE_OCTAVE)
      assertTrue("stage 2 pair in C4..C5: $p2", p2.lowMidi >= Staff.TREBLE_LOW && p2.highMidi <= StaffCoach.TREBLE_STAGE2_HIGH && p2.span in 1..4)
      if (p2.span == 3) assertEquals("stage 2 4th uses 1+4", "1+4", p2.fingersLabel)
      if (p2.span == 4) assertEquals("stage 2 5th uses 1+5", "1+5", p2.fingersLabel)
      prev = p2
    }

    prev = null
    repeat(200) {
      val p = StaffPairs.pick(prev, rng)
      assertTrue("low white in C4..A5: $p", p.lowMidi in Staff.TREBLE_LOW..Staff.TREBLE_HIGH && Staff.isWhite(p.lowMidi))
      assertTrue("high white in C4..A5: $p", p.highMidi in Staff.TREBLE_LOW..Staff.TREBLE_HIGH && Staff.isWhite(p.highMidi))
      val span = StaffPairs.span(p.lowMidi, p.highMidi)
      assertTrue("interval must be a 2nd..6th (span 1..5), got $span for $p", span in 1..StaffPairs.MAX_SPAN)
      assertTrue("fingers ordered 1..5: $p", p.lowFinger in 1..4 && p.highFinger in 2..5 && p.lowFinger < p.highFinger)
      if (span >= 4) {
        assertEquals("fifths and sixths use 1+5", 1, p.lowFinger)
        assertEquals("fifths and sixths use 1+5", 5, p.highFinger)
      }
      if (prev != null) {
        assertFalse("same two keys must not repeat immediately: $p", p.lowMidi == prev!!.lowMidi && p.highMidi == prev!!.highMidi)
      }
      prev = p
    }
  }

  @Test
  fun judgeEnforcesThe120MsGapWindowAndDistinguishesLoneKeyApartWrongKeyAndOctave() {
    val pair = StaffPair(60, 64, 1, 3) // C4+E4
    val judge = StaffPairJudge()

    // 1) Exact 120 ms boundary -> RIGHT; reaction is measured to last strike, not release.
    judge.reset(pair, 1000L)
    assertNull(judge.key(60, 80, true, 2000L))
    assertNull(judge.key(64, 90, true, 2120L))
    assertNull(judge.key(60, 0, false, 2600L))
    val exact = judge.key(64, 0, false, 2650L)!!
    assertEquals(StaffPairJudge.Verdict.RIGHT, exact.verdict)
    assertEquals(120, exact.gapMs)
    assertEquals(1120L, exact.reactionMs)

    // 2) Reverse strike order (high then low within 45 ms) -> RIGHT.
    judge.reset(pair, 3000L)
    assertNull(judge.key(64, 85, true, 3500L))
    assertNull(judge.key(60, 82, true, 3545L))
    assertNull(judge.key(64, 0, false, 3600L))
    val rev = judge.key(60, 0, false, 3610L)!!
    assertEquals(StaffPairJudge.Verdict.RIGHT, rev.verdict)
    assertEquals(45, rev.gapMs)

    // 3) 121 ms apart -> APART with measured gap.
    judge.reset(pair, 4000L)
    judge.key(60, 80, true, 4500L)
    judge.key(64, 80, true, 4621L)
    judge.key(60, 0, false, 4700L)
    val apart = judge.key(64, 0, false, 4710L)!!
    assertEquals(StaffPairJudge.Verdict.APART, apart.verdict)
    assertEquals(121, apart.gapMs)

    // 4) One right key alone -> ONE_KEY.
    judge.reset(pair, 5000L)
    judge.key(60, 80, true, 5400L)
    val lone = judge.key(60, 0, false, 5500L)!!
    assertEquals(StaffPairJudge.Verdict.ONE_KEY, lone.verdict)
    assertEquals(-1, lone.gapMs)

    // 5) Retry on the same prompt after ONE_KEY still counts reaction from original 5000 ms.
    judge.key(60, 80, true, 6100L)
    judge.key(64, 80, true, 6130L)
    judge.key(60, 0, false, 6200L)
    val retry = judge.key(64, 0, false, 6220L)!!
    assertEquals(StaffPairJudge.Verdict.RIGHT, retry.verdict)
    assertEquals(30, retry.gapMs)
    assertEquals(1130L, retry.reactionMs)

    // 6) Extra third key alongside the two right keys -> WRONG_KEY.
    judge.reset(pair, 7000L)
    judge.key(60, 80, true, 7300L)
    judge.key(62, 70, true, 7310L)
    judge.key(64, 80, true, 7320L)
    judge.key(60, 0, false, 7400L)
    judge.key(62, 0, false, 7410L)
    val mashed = judge.key(64, 0, false, 7420L)!!
    assertEquals(StaffPairJudge.Verdict.WRONG_KEY, mashed.verdict)

    // 7) Right letters in another octave (C5+E5 for C4+E4) -> WRONG_OCTAVE.
    judge.reset(pair, 8000L)
    judge.key(72, 80, true, 8400L)
    judge.key(76, 80, true, 8420L)
    judge.key(72, 0, false, 8500L)
    val oct = judge.key(76, 0, false, 8520L)!!
    assertEquals(StaffPairJudge.Verdict.WRONG_OCTAVE, oct.verdict)
    assertEquals(20, oct.gapMs)

    // 8) Separated re-strike while one key stays down -> APART.
    judge.reset(pair, 9000L)
    judge.key(60, 80, true, 9200L)
    judge.key(64, 80, true, 9220L)
    judge.key(64, 0, false, 9260L)
    judge.key(64, 80, true, 9290L)
    judge.key(60, 0, false, 9320L)
    val sep = judge.key(64, 0, false, 9330L)!!
    assertEquals(StaffPairJudge.Verdict.APART, sep.verdict)
  }

  @Test
  fun fingerCheckHoldsPairUntilBothFingersAgreeAndTurnsDownWrongFinger() {
    val practice = PracticeRound(RoundTally(), Random(7))
    val cfg = PracticeRound.Settings(StatsStore.STAFF, 0, 20, 50, false, true, true, true)
    val history = mutableListOf<Rep>()
    val wall = 1_797_000_000_000L

    practice.start()
    practice.nextPrompt(cfg, history, 1_000L)
    val pair = StaffPair(60, 64, 1, 3)
    practice.curPair = pair
    practice.curMidi = pair.lowMidi
    practice.curNote = pair.lowLetter
    practice.curFinger = pair.lowFinger
    practice.pairJudge.reset(pair, 1_000L)

    // Press both keys within 35 ms and release before finger verdicts arrive -> HELD.
    val p1 = practice.prepareFingerCheck(cfg, 60)
    assertTrue(p1.checked && p1.wait && p1.askedFinger == 1)
    assertEquals(PracticeRound.OutcomeKind.PAIR_STEP, practice.onInput(cfg, history, "C", -1, false, 1035, 60, 80, 1_500L, 1_500L, wall).kind)
    val p2 = practice.prepareFingerCheck(cfg, 64)
    assertTrue(p2.checked && p2.wait && p2.askedFinger == 3 && p2.number == p1.number)
    assertEquals(PracticeRound.OutcomeKind.PAIR_STEP, practice.onInput(cfg, history, "E", -1, false, 1037, 64, 84, 1_535L, 1_535L, wall + 35).kind)
    assertNull(practice.onNoteOff(cfg, history, 60, 1_650L, 1_650L, wall + 150))
    val released = practice.onNoteOff(cfg, history, 64, 1_660L, 1_660L, wall + 160)!!
    assertEquals(PracticeRound.OutcomeKind.HELD, released.kind)
    assertTrue(practice.hasHeld())

    // First verdict matches finger 1 -> still waiting for finger 3.
    val v1 = practice.onFingerVerdict(cfg, history, FingerJudge.Verdict(true, 1, 10f, 1f), true, true, 1, p1.number, 1_840L, wall + 340)
    assertNull(v1.scored)
    assertTrue(practice.hasHeld())

    // Second verdict sees plainly wrong finger 2 instead of 3 -> turned down and prompt stays open!
    val v2 = practice.onFingerVerdict(cfg, history, FingerJudge.Verdict(true, 2, 10f, 1f), true, true, 3, p2.number, 1_875L, wall + 375)
    assertNotNull(v2.scored)
    assertTrue(v2.again)
    assertEquals(PracticeRound.WRONG_FINGER, v2.fault)
    assertFalse(v2.scored!!.ok)
    assertFalse(practice.awaiting)

    // Retry with both fingers right -> scores RIGHT once both verdicts arrive!
    val r1 = practice.prepareFingerCheck(cfg, 60)
    practice.onInput(cfg, history, "C", -1, false, 1035, 60, 85, 2_300L, 2_300L, wall + 800)
    val r2 = practice.prepareFingerCheck(cfg, 64)
    practice.onInput(cfg, history, "E", -1, false, 1037, 64, 88, 2_340L, 2_340L, wall + 840)
    // Verdicts arrive BEFORE release (player held chord down): scored immediately on release.
    assertNull(practice.onFingerVerdict(cfg, history, FingerJudge.Verdict(true, 1, 10f, 1f), true, true, 1, r1.number, 2_640L, wall + 1140).scored)
    assertNull(practice.onFingerVerdict(cfg, history, FingerJudge.Verdict(true, 3, 10f, 1f), true, true, 3, r2.number, 2_680L, wall + 1180).scored)
    assertNull(practice.onNoteOff(cfg, history, 60, 2_720L, 2_720L, wall + 1220))
    val done = practice.onNoteOff(cfg, history, 64, 2_730L, 2_730L, wall + 1230)!!
    assertEquals(PracticeRound.OutcomeKind.SCORED, done.kind)
    assertTrue(done.scored!!.ok)
    assertEquals(40, done.scored!!.recorded!!.gapMs)
  }

  @Test
  fun staffDrawsSecondsAndThirdsCleanlyAndHistoryRoundTripsStaffPairWithGap() {
    val bmp = Bitmap.createBitmap(220, 220, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    // Both a 2nd (C4+D4, adjacent step offset) and a 6th (C4+A4) render cleanly without error.
    Staff.draw(canvas, Staff.Clef.TREBLE, intArrayOf(60, 62), 110f, 110f, 18f, 180f, Color.WHITE, Color.WHITE)
    Staff.draw(canvas, Staff.Clef.TREBLE, intArrayOf(60, 69), 110f, 110f, 18f, 180f, Color.WHITE, Color.WHITE)

    val row = Rep(1_797_000_000_000L, StatsStore.STAFF_PAIR, true, 1, "C", 1850, true, 42, -1, -1, true, "E", 1,
      60, 64, 88, "treble", 0, Rep.NO_TIMING, Float.NaN, Float.NaN, Rep.NO_TIMING)
    val out = ByteArrayOutputStream()
    StatsStore.write(out, listOf(row))
    val csv = out.toString("UTF-8")
    assertTrue(csv, csv.contains(",staff_pair,R,1,C,1850,1,42,,,E,1,60,64,88,treble,"))

    val back = StatsStore.read(ByteArrayInputStream(csv.toByteArray()))
    assertEquals(1, back.size)
    assertEquals(StatsStore.STAFF_PAIR, back[0].mode())
    assertEquals(42, back[0].gapMs)
    assertEquals(60, back[0].targetMidi)
    assertEquals(64, back[0].playedMidi)
    assertEquals(88, back[0].velocity)
    assertEquals("treble", back[0].clef)
    assertEquals("pair rows stay separate from single-note staff rows", 0, StatsStore.forMode(back, StatsStore.STAFF).size)
  }

  @Test
  fun pairsRoundRunsOnPhoneAndAtTheKeysLogsGapAndNamesEachMiss() {
    val clock = shadowOf(Looper.getMainLooper())
    val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    clock.idle()
    setField(activity, "roundLength", 4)

    activity.findViewById<View>(R.id.modeStaff).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.staffRoundGroup).visibility)

    activity.findViewById<View>(R.id.staffPairs).performClick()
    clock.idle()
    assertEquals("pairs default to any comfortable fingers", View.GONE, activity.findViewById<View>(R.id.fingerCol).visibility)

    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()

    val practice = getField<PracticeRound>(activity, "practice")
    assertTrue(practice.running)
    val pair = practice.curPair
    assertNotNull(pair)
    assertTrue("new player starts in Stage 1 (C4..G4, 2nd or 3rd): $pair",
      pair.lowMidi >= Staff.TREBLE_LOW && pair.highMidi <= StaffCoach.TREBLE_STAGE1_HIGH && pair.span in 1..2)
    val cfg = callInstanceMethod<PracticeRound.Settings>(activity, "practiceSettings")
    assertEquals(0, practice.prepareFingerCheck(cfg, pair.lowMidi).askedFinger)

    // Stage 1 defaults to finger-free with interval cue on both the phone pill and the XR card.
    val intervalCue = StaffPairs.intervalCue(activity.resources, pair.lowMidi, pair.highMidi)
    assertTrue(activity.findViewById<TextView>(R.id.tvHoldCue).text.toString().contains(intervalCue))
    val cardPrompt = activity.studioHost().keyboardPrompt()!!
    assertEquals(pair.lowMidi, cardPrompt.staff)
    assertEquals(pair.highMidi, cardPrompt.staffSecond)
    assertEquals(0, cardPrompt.finger)
    assertEquals(0, cardPrompt.secondFinger)
    assertEquals(intervalCue, cardPrompt.detail)
    assertTrue(cardPrompt.staffAnchorLabels)
    assertEquals("", cardPrompt.note)
    assertEquals(GuideCue.Clear, activity.studioHost().guideCue())

    // XR card draws two stacked notes + interval cue onto a bitmap cleanly.
    val cardView = KeyboardPromptView(activity)
    cardView.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(216, View.MeasureSpec.EXACTLY))
    cardView.layout(0, 0, 600, 216)
    cardView.display(cardPrompt)
    cardView.draw(Canvas(Bitmap.createBitmap(600, 216, Bitmap.Config.ARGB_8888)))

    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")

    // 0) Bottom note right + top note wrong -> directional per-note coaching.
    val wrongTop = if (pair.highMidi + 2 <= 81 && Staff.isWhite(pair.highMidi + 2)) pair.highMidi + 2 else pair.highMidi + 1
    ShadowSystemClock.advanceBy(Duration.ofMillis(700))
    midi.onNoteOn(pair.lowMidi, 80, "Test Piano", SystemClock.elapsedRealtime())
    midi.onNoteOn(wrongTop, 80, "Test Piano", SystemClock.elapsedRealtime())
    ShadowSystemClock.advanceBy(Duration.ofMillis(90))
    midi.onNoteOff(pair.lowMidi, "Test Piano", SystemClock.elapsedRealtime())
    midi.onNoteOff(wrongTop, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val missFeedback = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue(missFeedback, missFeedback.contains("${Staff.name(pair.lowMidi)} \u2713") && missFeedback.contains("top note"))

    // 1) One right key alone -> miss naming one key.
    ShadowSystemClock.advanceBy(Duration.ofMillis(700))
    midi.onNoteOn(pair.lowMidi, 80, "Test Piano", SystemClock.elapsedRealtime())
    ShadowSystemClock.advanceBy(Duration.ofMillis(90))
    midi.onNoteOff(pair.lowMidi, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val loneFeedback = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue(loneFeedback, loneFeedback.contains("Only one of the two keys"))
    assertTrue(DiagLog.shared().text().contains("one key alone"))

    // 2) Both right keys, 185 ms apart -> miss naming the gap.
    ShadowSystemClock.advanceBy(Duration.ofMillis(400))
    midi.onNoteOn(pair.lowMidi, 82, "Test Piano", SystemClock.elapsedRealtime())
    ShadowSystemClock.advanceBy(Duration.ofMillis(185))
    midi.onNoteOn(pair.highMidi, 85, "Test Piano", SystemClock.elapsedRealtime())
    ShadowSystemClock.advanceBy(Duration.ofMillis(80))
    midi.onNoteOff(pair.lowMidi, "Test Piano", SystemClock.elapsedRealtime())
    midi.onNoteOff(pair.highMidi, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()
    val apartFeedback = activity.findViewById<TextView>(R.id.tvFeedback).text.toString()
    assertTrue(apartFeedback, apartFeedback.contains("185 ms apart"))
    assertTrue(DiagLog.shared().text().contains("too far apart") && DiagLog.shared().text().contains("gap 185 ms"))

    // 3) Both right keys within 42 ms -> RIGHT, logs gap 42 ms, saves STAFF_PAIR rep.
    ShadowSystemClock.advanceBy(Duration.ofMillis(400))
    midi.onNoteOn(pair.lowMidi, 84, "Test Piano", SystemClock.elapsedRealtime())
    ShadowSystemClock.advanceBy(Duration.ofMillis(42))
    midi.onNoteOn(pair.highMidi, 88, "Test Piano", SystemClock.elapsedRealtime())
    ShadowSystemClock.advanceBy(Duration.ofMillis(90))
    midi.onNoteOff(pair.lowMidi, "Test Piano", SystemClock.elapsedRealtime())
    midi.onNoteOff(pair.highMidi, "Test Piano", SystemClock.elapsedRealtime())
    clock.idle()

    val saved = activity.history().last()
    assertTrue(saved.correct)
    assertEquals(StatsStore.STAFF_PAIR, saved.mode())
    assertEquals(42, saved.gapMs)
    assertEquals(pair.lowMidi, saved.targetMidi)
    assertEquals(pair.highMidi, saved.playedMidi)
    assertEquals(88, saved.velocity)
    assertEquals("treble", saved.clef)
    assertTrue(DiagLog.shared().text().contains("right") && DiagLog.shared().text().contains("gap 42 ms"))

    // Advance to next prompt and verify phone on-screen multi-touch pair works too.
    clock.idleFor(Duration.ofMillis(500))
    val nextPair = practice.curPair
    val pianoListener = getField<PianoView.Listener>(activity.findViewById<PianoView>(R.id.piano), "listener")
    val piano = activity.findViewById<PianoView>(R.id.piano)
    fun whiteIndex(midiNote: Int): Int =
      (midiNote / 12 - 5) * 7 + StatsStore.whiteNoteIndex(Staff.letter(midiNote))
    val lowIdx = whiteIndex(nextPair.lowMidi)
    val highIdx = whiteIndex(nextPair.highMidi)
    ShadowSystemClock.advanceBy(Duration.ofMillis(600))
    setField(piano, "lastTouched", lowIdx)
    setField(piano, "touchedAt", SystemClock.elapsedRealtime())
    pianoListener.onWhiteKey(nextPair.lowLetter)
    ShadowSystemClock.advanceBy(Duration.ofMillis(60))
    setField(piano, "lastTouched", highIdx)
    setField(piano, "touchedAt", SystemClock.elapsedRealtime())
    pianoListener.onWhiteKey(nextPair.highLetter)
    ShadowSystemClock.advanceBy(Duration.ofMillis(70))
    setField(piano, "touchedAt", SystemClock.elapsedRealtime())
    pianoListener.onWhiteKeyUp(lowIdx)
    pianoListener.onWhiteKeyUp(highIdx)
    clock.idle()

    val screenSaved = activity.history().last()
    assertTrue(screenSaved.correct)
    assertEquals(StatsStore.STAFF_PAIR, screenSaved.mode())
    assertEquals(60, screenSaved.gapMs)

    // Stop round and confirm end-of-round summary line names pairs, median gap and miss counts.
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    val ended = DiagLog.shared().text().substringAfterLast("staff pairs in the round: ")
    assertTrue(ended, ended.contains("2 pairs") && ended.contains("median gap") && ended.contains("1 one-key misses, 1 apart misses"))

    // Turning on Finger numbers on staff notes shows stacked fingers on both phone and XR card.
    setField(activity, "staffFingers", true)
    callInstanceMethod<Unit>(activity, "applyMode")
    activity.findViewById<View>(R.id.btnStart).performClick()
    clock.idle()
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.fingerCol).visibility)
    val fp = practice.curPair
    assertEquals("${fp.highFinger}\n${fp.lowFinger}", activity.findViewById<TextView>(R.id.tvFinNum).text.toString())
    val fingeredCard = activity.studioHost().keyboardPrompt()!!
    assertEquals(fp.lowFinger, fingeredCard.finger)
    assertEquals(fp.highFinger, fingeredCard.secondFinger)
  }
}
