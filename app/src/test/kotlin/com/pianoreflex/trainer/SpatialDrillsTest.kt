package com.pianoreflex.trainer

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.xr.runtime.math.Vector3
import com.pianoreflex.trainer.TrainerAudioStore.Rep
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import kotlin.math.atan2

/** The steps of the path that are played on a stage at the keys, from the card over the piano and back to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialDrillsTest {
  private lateinit var piano: AtThePiano
  private val activity get() = piano.activity
  private val studio get() = piano.studio
  private val drills get() = getField<SpatialDrills>(studio, "drills")
  private val console get() = getField<SpatialDock>(studio, "dock")
  private val rhythm get() = activity.rhythm
  private val scale get() = activity.scale
  private val play get() = getField<StageDrill>(drills, "drill")
  private val phase get() = getField<Any>(play, "phase").toString()
  private val sheets get() = getField<List<Picture<SheetView>>>(play, "sheets").map { it.view }
  private val lights get() = getField<KeyLightsView>(getField<GameStage>(drills, "stage").keys, "view")
  private val log get() = DiagLog.shared().text().substringAfterLast(MARK)

  /** To a piano, with the first [done] steps of the path done. */
  private fun sitDown(done: Int = 6, more: (SharedPreferences.Editor) -> Unit = {}) {
    piano = AtThePiano {
      it.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE).edit().putInt("pathReached", (1 shl done) - 1).also(more).commit()
      DiagLog.log("test", MARK)
    }
  }

  @After fun leave() = piano.close()

  private fun shown(name: String) = piano.panel(name)?.isEnabled() == true
  private fun windowAway() = getField<Boolean>(studio, "panelHidden")

  /** At keys that have been lined up. */
  private fun ready() {
    piano.open()
    piano.lineUp()
    piano.pass(3500)
  }

  /** And with the drill of the step on the card opened. */
  private fun open() {
    ready()
    assertTrue("the step on the card is begun", console.tap("Step"))
    piano.pass(300)
  }

  /** Time passes a picture at a time. */
  private fun until(at: Long) { while (SystemClock.elapsedRealtime() < at) piano.pass(minOf(16L, at - SystemClock.elapsedRealtime())) }
  private fun hold(ms: Long) = until(SystemClock.elapsedRealtime() + ms)
  private fun until(most: Long, done: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + most
    while (!done()) { assertTrue("never came: $log", SystemClock.elapsedRealtime() < end); piano.pass(16) }
  }

  /** Begins the phrase that is there with a key, and plays it: each note so many ms off its beat, or not at all, and held for a share of its length. */
  private fun playPhrase(off: (Int) -> Int? = { 20 }, held: (Int) -> Double = { .9 }, during: (Int) -> Unit = {}) {
    piano.press(48)
    piano.release(48)
    assertTrue("any key begins it", rhythm.running)
    val beat = Rhythm.beatMs(rhythm.bpm)
    val events = ArrayList<Pair<Long, () -> Unit>>()
    for ((i, note) in rhythm.phrase.notes.withIndex()) {
      val on = Rhythm.beatAt(rhythm.start, rhythm.bpm, note.beat) + (off(i) ?: continue)
      events += on to { piano.press(60 + i, 80); during(i) }
      events += on + (note.beats * beat * held(i)).toLong() to { piano.release(60 + i) }
    }
    for ((at, act) in events.sortedBy { it.first }) {
      until(at)
      act()
    }
    until(6000) { !rhythm.running }
    piano.pass(32)
  }

  @Test fun aPhraseIsPlayedOverTheKeysAndTheNextOneFollows() {
    sitDown()
    open()
    assertTrue(drills.active)
    assertTrue("the phrase stands over the keys", shown("Phrase 1"))
    assertTrue("the app's window is not wanted for it", windowAway())
    assertEquals("the metre the step is short of", 3, rhythm.metre)
    assertEquals(72, rhythm.bpm)
    // The console folds its card away and keeps its strip, to stop with.
    assertTrue(console.shown && console.face.running && !console.face.cardUp)
    assertEquals("3/4: 0 of 24 notes", console.face.need)
    assertFalse("the card at the keys has made way", shown("Piano hand and note"))
    assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)

    // A key that is still going down as it opens does not begin it.
    piano.press(60)
    assertFalse(rhythm.running)
    hold(SheetDrill.GUARD_MS)
    val phrase = rhythm.phrase
    val rows = activity.history.size
    val notes = phrase.notes.size
    val long = phrase.notes.indexOfFirst { it.beats == 2 }
    // One note early, one late, one left out, and the first of two beats let go too soon.
    val singles = phrase.notes.indices.filter { phrase.notes[it].beats == 1 && it > 0 }
    val (early, late, out) = singles
    val seen = HashSet<String>()
    playPhrase({ when (it) { early -> -200; late -> 200; out -> null; else -> 20 } }, { if (it == long) .5 else .9 }) {
      piano.pass(48)
      for (name in listOf("Ray 1", "Ray 2", "Key lights")) if (shown(name)) seen += name
    }
    assertTrue("a light goes from the key to its note: $seen", "Key lights" in seen && ("Ray 1" in seen || "Ray 2" in seen))
    assertEquals("TOLD", phase)

    // It is judged, logged and kept as on the card in the app's own window.
    val near = notes - 3
    val share = Math.round(near * 100f / notes)
    val longs = phrase.notes.count { it.beats == 2 }
    val told = log
    assertTrue(told, "path: going to lesson 3 rhythm" in told)
    assertTrue(told, "rhythm: started, 3/4 at 72 bpm, $notes notes, $longs of two beats" in told)
    assertTrue(told, " 200 ms early, held " in told && " 200 ms late, held " in told)
    assertTrue(told, "rhythm: note ${out + 1} (bar ${phrase.notes[out].beat / 3 + 1} beat ${phrase.notes[out].beat % 3 + 1}, 1 beat) not played" in told)
    assertTrue(told, "held 1.00 beats, let go short" in told)
    assertTrue(told, "rhythm in the round: 3/4 at 72 bpm, $notes notes, ${notes - 1} played, $share% within 120 ms of the beat, ${longs - 1} of $longs two-beat notes held" in told)
    val kept = activity.history.drop(rows)
    assertEquals(notes - 1, kept.size)
    assertTrue(kept.all { it.mode() == StatsStore.RHYTHM && it.bpm == 72 && it.metre == 3 })
    assertEquals(near, kept.count(Rep::correct))
    assertEquals("the key that began it is not one of them", 60, kept.first().playedMidi)
    assertTrue(sheets[0].contentDescription.toString(), sheets[0].contentDescription.startsWith("$share% in time"))

    // What became of it goes up and stays to be looked at, and the next phrase is there.
    until(4000) { phase == "READY" }
    hold(800)
    assertTrue("the one before is still there over the next", shown("Phrase 1") && shown("Phrase 2"))
    assertTrue(piano.panel("Phrase 1")!!.getPose().translation.y > piano.panel("Phrase 2")!!.getPose().translation.y + .1f)
    assertNotSame(phrase, rhythm.phrase)
    assertEquals("3/4: ${notes - 1} of 24 notes", console.face.need)
    assertTrue(console.face.nearer > 0f)

    // Once that begins, it goes.
    playPhrase()
    until(4000) { phase == "READY" }
    hold(800)
    assertTrue(shown("Phrase 1") && shown("Phrase 2"))
    assertTrue("they change places", piano.panel("Phrase 2")!!.getPose().translation.y > piano.panel("Phrase 1")!!.getPose().translation.y + .1f)

    // Stopped, the console says what all of it came to, and a touch goes on with it.
    assertTrue(console.tap("Start"))
    piano.pass(300)
    assertFalse(drills.active)
    assertFalse(shown("Phrase 1") || shown("Phrase 2") || shown("Key lights"))
    assertTrue(console.face.cardUp && console.face.news && console.face.again)
    assertTrue(console.face.line, console.face.line.endsWith("% in time · 2 phrases"))
    assertEquals(7, console.face.on)
    assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    assertTrue(log, Regex("step 7 leaves the stage after \\d+ s; \\d+ pictures, \\d+ of them late") in log)
    piano.pass(PanelTaps.GAP_MS)
    val panel = piano.panel("Phrase 1")
    assertTrue(console.tap("Step"))
    piano.pass(300)
    assertTrue("its pictures are used again, not made again", drills.active && panel === piano.panel("Phrase 1") && shown("Phrase 1"))
  }

  @Test fun stoppedHalfwayNothingIsJudgedAndTheCardComesBack() {
    sitDown()
    open()
    hold(SheetDrill.GUARD_MS)
    val rows = activity.history.size
    piano.press(48)
    hold(4500)
    assertTrue(rhythm.running && shown("Phrase 1"))
    assertTrue(console.tap("Start"))
    piano.pass(300)
    assertFalse(rhythm.running || drills.active || shown("Phrase 1"))
    assertEquals(rows, activity.history.size)
    assertTrue(log, "rhythm: stopped before the end, nothing judged" in log)
    assertTrue("the card is as it was before", console.face.cardUp && !console.face.news)
    // The keys are the trainer's again.
    piano.press(60)
    assertFalse(rhythm.running)
    assertTrue("and the card at the keys is back", getField<RealPianoGuide>(studio, "guide").cardUp)
  }

  @Test fun unpluggedHalfwayItIsPutAway() {
    sitDown()
    open()
    hold(SheetDrill.GUARD_MS)
    piano.press(48)
    hold(3000)
    piano.connect(false)
    piano.pass(300)
    assertFalse(rhythm.running || drills.active || shown("Phrase 1"))
    assertEquals(activity.getString(R.string.say_connect), console.face.notice)
    piano.connect()
    piano.pass(300)
    assertTrue("it can be begun again", console.tap("Step"))
    piano.pass(300)
    assertTrue(drills.active && shown("Phrase 1"))
  }

  @Test fun theLastNotesItNeedsReachTheStepAndTheNextOneIsOffered() {
    sitDown()
    // Enough notes in three beats, and nearly enough in four.
    val now = System.currentTimeMillis()
    fun row(metre: Int, i: Int) = Rep(now - 60_000 + i, StatsStore.RHYTHM, true, 0, "C", 10, true, -1, -1, -1, false, "C", 1, -1, 60, 80, "", 72, 10, 1f, 1f, Rep.NO_TIMING).also { it.metre = metre }
    for (i in 0 until 24) activity.history.add(row(3, i))
    for (i in 24 until 40) activity.history.add(row(4, i))
    callInstanceMethod<Unit>(activity, "refreshPath", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
    open()
    assertEquals("the other metre is the one it is short of", 4, rhythm.metre)
    assertEquals("4/4: 16 of 24 notes", console.face.need)
    hold(SheetDrill.GUARD_MS)
    playPhrase()
    assertTrue(log, "path: step reached, lesson 3 rhythm" in log)
    assertEquals("100% in time Step done!", sheets[0].contentDescription)
    assertTrue("it is there to be seen", drills.active && shown("Phrase 1"))
    until(SheetDrill.DONE_MS + 500) { !drills.active }
    piano.pass(300)
    assertTrue(console.face.cardUp && console.face.won)
    assertEquals(activity.getString(R.string.home_step_done_title), console.face.title)
    assertEquals("and then the next step is on the card", 8, console.face.on)
    assertEquals(activity.getString(R.string.home_next_step), console.face.play.text)
  }

  /** Plays a run from its first key: so many ms after the one before each key goes down, and that one comes up 20 ms later. */
  private fun playRun(into: (Int) -> Long = { 400 }, during: (Int) -> Unit = {}) {
    val keys = Scale.keys(scale.pattern == Scale.Pattern.RIGHT)
    var at = SystemClock.elapsedRealtime()
    for ((i, key) in keys.withIndex()) {
      if (i > 0) at += into(i)
      until(at)
      piano.press(key, 80)
      hold(20)
      if (i > 0) piano.release(keys[i - 1])
      during(i)
    }
    piano.release(keys.last())
  }

  /** Keys one after the other, so many ms apart. */
  private fun keys(vararg notes: Int, apart: Long = 400) {
    for (note in notes) {
      piano.press(note, 80)
      hold(apart - 20)
      piano.release(note)
      hold(20)
    }
  }

  @Test fun aScaleIsPlayedFromTheLitKeyAndOneRunFollowsAnother() {
    sitDown(8) { it.putBoolean("voiceOn", true) }
    val voice = SaidAloud(activity)
    open()
    assertTrue("the run stands over the keys", drills.active && shown("Run 1"))
    assertTrue("the app's window is not wanted for it", windowAway())
    assertEquals(Scale.Pattern.RIGHT, scale.pattern)
    assertEquals("0 of 3 clean runs in a row", console.face.need)
    assertEquals("Right hand: 1 2 3 1 2 3 4 5 4 3 2 1 3 2 1", sheets[0].contentDescription)
    assertEquals("Right, C", voice.last)
    assertEquals("its first key is lit", 60, lights.asked)
    assertTrue("with its finger where the hand does not hide it", lights.past)
    assertTrue("and the one after it", 62 in lights.fitting)

    // Neither a key that is still going down as it opens nor any other key begins it.
    piano.press(60)
    hold(SheetDrill.GUARD_MS)
    piano.press(62)
    assertFalse(scale.running)
    hold(1200)
    val rows = activity.history.size
    val keys = Scale.keys(true)
    val seen = HashSet<String>()
    playRun {
      assertEquals("the next key is lit after ${it + 1}", if (it < 14) keys[it + 1] else -1, lights.asked)
      assertTrue(scale.running)
      for (name in listOf("Ray 1", "Ray 2")) if (shown(name)) seen += name
    }
    assertTrue("a light goes from the key to its place in the run", seen.isNotEmpty())
    until(1500) { !scale.running }
    piano.pass(32)

    // It is judged, logged and kept as on the card in the app's own window.
    assertEquals("TOLD", phase)
    assertEquals("100% even Clean run", sheets[0].contentDescription)
    until(500) { console.face.need == "1 of 3 clean runs in a row" }
    val told = log
    assertTrue(told, "path: going to lesson 4 scale" in told)
    assertTrue(told, "scale: started, C major one octave, right hand, no click" in told)
    assertTrue(told, "scale in the round: right hand, no click, 5600 ms, timing 100% even, striking 100% even, median overlap 20 ms" in told)
    assertTrue(told, "meets the mark, 1 in a row" in told)
    val kept = activity.history.drop(rows)
    assertEquals(keys.toList(), kept.map { it.playedMidi })
    assertTrue(kept.all { it.mode() == StatsStore.SCALE && it.rightHand })

    // Whoever wants to go on at once does: the last run goes up, and the first key has begun the next.
    piano.press(60)
    assertTrue(scale.running)
    hold(700)
    assertTrue(shown("Run 1") && shown("Run 2"))
    assertTrue("the last one stands over the one that is played",
      piano.panel("Run 1")!!.getPose().translation.y > piano.panel("Run 2")!!.getPose().translation.y + .1f)

    // A wrong key ends that one, and says which was to come and where to go. The voice waits for the hand to rest.
    val said = voice.lines.size
    keys(62, 64, 67)
    assertFalse(scale.running)
    assertEquals("READY", phase)
    assertEquals("F came next Back to C", sheets[1].contentDescription)
    assertEquals(60, lights.asked)
    val called = getField<(Int) -> String>(lights, "called")
    assertEquals("a finger on each key to be played, and on the wrong one which it was", listOf("1", "2", "G"), listOf(60, 62, 67).map(called))
    assertTrue(log, "ended at step 4 of 15: F4 with finger 1 was wanted, G4 was played. Not a clean run" in log)
    assertEquals(said, voice.lines.size)
    hold(400)
    assertEquals("Back to C", voice.last)
    assertEquals("an unfinished run is not kept", rows + 15, activity.history.size)
    assertEquals("1 of 3 clean runs in a row", console.face.need)

    // From the first key again, on the same sheet, and with one key that comes late.
    hold(800)
    playRun({ if (it == 3) 800 else 400 })
    until(1500) { !scale.running }
    piano.pass(32)
    assertTrue(sheets[1].contentDescription.toString(), Regex("\\d+% even Slow into F").matches(sheets[1].contentDescription))
    until(500) { console.face.need == "0 of 3 clean runs in a row" }
    until(3000) { phase == "READY" }
    hold(800)
    assertTrue("and by itself the next one takes its place", piano.panel("Run 2")!!.getPose().translation.y > piano.panel("Run 1")!!.getPose().translation.y + .1f)
    assertTrue(sheets[0].contentDescription.startsWith("Right hand"))

    // Stopped, the console says what came of it.
    assertTrue(console.tap("Start"))
    piano.pass(300)
    assertFalse(drills.active || shown("Run 1") || shown("Run 2") || shown("Key lights"))
    assertEquals("Best run 100% even · 2 runs", console.face.line)
  }

  @Test fun theSheetAndTheFingersOnTheKeysAreSeenAtOnce() {
    sitDown(8)
    open()
    val stage = getField<GameStage>(drills, "stage")
    val eye = stage.eye
    // How far below level the player sees something, in degrees.
    fun below(at: Vector3) = (at - eye).let { Math.toDegrees(atan2(-it.y, -it.z).toDouble()) }
    val sheet = stage.at(0f, SheetDrill.UP, SheetDrill.BACK)
    val top = below(sheet + stage.facing(sheet) * Vector3(0f, SheetView.H / 2000f * stage.size, 0f))
    val keys = RoadPlane.at(stage.placement, stage.middle)
    for (midi in Scale.keys(true)) {
      val number = lights.face(midi)!!.past
      val low = below(keys.point(number.x, number.y - .0075f))
      assertTrue("$midi: from $top to $low", low - top < SEEN_DEGREES - 1.5)
    }
  }

  @Test fun aRunThatWentWrongIsBegunAgainOnlyOnPurpose() {
    sitDown(9)
    open()
    assertEquals(Scale.Pattern.LEFT, scale.pattern)
    assertEquals("Left hand: 5 4 3 2 1 3 2 1 2 3 1 2 3 4 5", sheets[0].contentDescription)
    assertEquals("the C below middle C", 48, lights.asked)
    hold(SheetDrill.GUARD_MS)
    fun ended() = Regex("ended at step").findAll(log).count()

    // The hand plays on after a slip and comes past the first key: that is not where it starts.
    keys(48, 50, 52, 57)
    assertEquals(1, ended())
    keys(55, 53, 52, 50, 48, apart = 150)
    assertFalse(scale.running)
    hold(1200)
    piano.press(48)
    assertTrue("now it does", scale.running)

    // Whoever goes back to the first key without being told has begun anew with that, at once or after a rest.
    hold(300)
    for ((i, rest) in listOf(0L, 1200L).withIndex()) {
      keys(50, 52)
      hold(rest)
      piano.press(48)
      hold(40)
      assertEquals(2 + i, ended())
      assertTrue(scale.running && scale.position == 1)
      assertEquals(50, lights.asked)
      hold(300)
    }
    // Whoever leaves out the key before the last comes to the first as well, and has not.
    keys(50, 52, 53, 55, 57, 59, 60, 59, 57, 55, 53, 52, 48, apart = 200)
    assertEquals(4, ended())
    assertFalse(scale.running)
    hold(1200)
    piano.press(48)
    assertTrue(scale.running)
    // And the first key once more, before another has followed, is no wrong key.
    hold(500)
    piano.press(48)
    hold(40)
    assertEquals(4, ended())
    assertTrue(scale.running && scale.position == 1)

    // Unplugged, it is put away with nothing judged.
    piano.connect(false)
    piano.pass(300)
    assertFalse(scale.running || drills.active || shown("Run 1"))
    assertTrue(log, "scale: stopped before the end, nothing measured" in log)
    assertTrue(activity.history.none { it.mode() == StatsStore.SCALE })
  }

  @Test fun threeCleanRunsInARowReachTheStepAndTheOtherHandIsNext() {
    sitDown(8)
    open()
    hold(SheetDrill.GUARD_MS)
    for (run in 1..3) {
      playRun()
      if (run < 3) {
        // The next one is begun before the last key of this one has been looked at.
        hold(ScaleDrill.RELEASE_WAIT_MS)
        piano.press(60)
        piano.release(60)
        hold(400)
        assertTrue(scale.running && scale.position == 1)
        assertEquals(run, getField<Int>(sheets[run % 2], "stars"))
      }
    }
    until(1500) { !scale.running }
    piano.pass(32)
    assertTrue(log, "meets the mark, 3 in a row" in log)
    assertTrue(log, "path: step reached, lesson 4 scale" in log)
    assertEquals("100% even Step done!", sheets[0].contentDescription)
    assertEquals(3, getField<Int>(sheets[0], "stars"))
    piano.press(60)
    assertFalse("that is to be seen before anything else is begun", scale.running)
    until(SheetDrill.DONE_MS + 500) { !drills.active }
    piano.pass(300)
    assertTrue(console.face.cardUp && console.face.won)
    assertEquals("and then the left hand's step is on the card", 10, console.face.on)
  }

  @Test fun withoutKeysLinedUpItSaysSoAndOpensOnceTheyAre() {
    sitDown()
    piano.open()
    piano.pass(3500)
    assertTrue(console.tap("Step"))
    piano.pass(300)
    assertFalse(drills.active)
    assertTrue("not in the app's window either", windowAway())
    assertEquals(activity.getString(R.string.say_song_align), console.face.notice)
    piano.lineUp()
    piano.pass(600)
    assertTrue("it opens by itself", drills.active && shown("Phrase 1"))
  }

  @Test fun withoutTheConsoleItIsOnTheCardInTheAppsWindow() {
    sitDown { it.putBoolean("spatialConsole", false) }
    ready()
    piano.click(R.id.btnPath)
    piano.pass(300)
    assertFalse(drills.active)
    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.rhythmContent).visibility)
    assertTrue(log, "step 7 is not played at the keys: the console is not there" in log)
    assertEquals(3, rhythm.metre)
  }

  @Test fun onceTheStepIsDoneTheMetresTakeTurnsAtThePlayersTempo() {
    sitDown(7) { it.putInt("rhythmMetre", 4).putInt("rhythmBpm", 63) }
    ready()
    console.open(Page.LESSONS)
    piano.pass(PanelTaps.GAP_MS)
    console.openLesson(3)
    piano.pass(PanelTaps.GAP_MS)
    assertTrue(console.pickStep(7))
    piano.pass(PanelTaps.GAP_MS)
    assertTrue(console.tap("Step"))
    piano.pass(300)
    assertEquals(4 to 63, rhythm.metre to rhythm.bpm)
    hold(SheetDrill.GUARD_MS)
    val first = rhythm.phrase
    playPhrase()
    until(4000) { phase == "READY" }
    assertEquals(3 to 63, rhythm.metre to rhythm.bpm)
    assertNotEquals(first, rhythm.phrase)
  }

  private companion object {
    const val MARK = "a test of the drills at the keys begins"
    /** From the upper edge of what the glasses show to the lower one. */
    const val SEEN_DEGREES = 37.4
  }
}
