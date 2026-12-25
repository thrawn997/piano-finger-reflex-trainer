package com.pianoreflex.trainer

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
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
  private val play get() = getField<HashMap<Int, StageDrill>>(drills, "drills").getValue(StatsStore.RHYTHM) as RhythmPlay
  private val phase get() = getField<Any>(play, "phase").toString()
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
    hold(RhythmPlay.GUARD_MS)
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
    val sheet = getField<List<Picture<PhraseView>>>(play, "sheets")
    assertTrue(sheet[0].view.contentDescription.toString(), sheet[0].view.contentDescription.startsWith("$share% in time"))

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
    hold(RhythmPlay.GUARD_MS)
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
    hold(RhythmPlay.GUARD_MS)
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
    hold(RhythmPlay.GUARD_MS)
    playPhrase()
    assertTrue(log, "path: step reached, lesson 3 rhythm" in log)
    val sheet = getField<List<Picture<PhraseView>>>(play, "sheets")
    assertEquals("100% in time Step done!", sheet[0].view.contentDescription)
    assertTrue("it is there to be seen", drills.active && shown("Phrase 1"))
    until(RhythmPlay.DONE_MS + 500) { !drills.active }
    piano.pass(300)
    assertTrue(console.face.cardUp && console.face.won)
    assertEquals(activity.getString(R.string.home_step_done_title), console.face.title)
    assertEquals("and then the next step is on the card", 8, console.face.on)
    assertEquals(activity.getString(R.string.home_next_step), console.face.play.text)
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
    hold(RhythmPlay.GUARD_MS)
    val first = rhythm.phrase
    playPhrase()
    until(4000) { phase == "READY" }
    assertEquals(3 to 63, rhythm.metre to rhythm.bpm)
    assertNotEquals(first, rhythm.phrase)
  }

  private companion object { const val MARK = "a test of the drills at the keys begins" }
}
