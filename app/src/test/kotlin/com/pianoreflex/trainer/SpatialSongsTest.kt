package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.scene
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import java.time.Duration
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

internal fun withReducedMotion(test: () -> Unit) {
  val animator = android.animation.ValueAnimator::class.java
  val setScale = animator.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
  val previous = android.animation.ValueAnimator.getDurationScale()
  setScale.invoke(null, 0f)
  try { test() } finally { setScale.invoke(null, previous) }
}

// The virtual piano offers the charts whose pitches fit its two complete octaves.
private val compactSongs by lazy { SongChart.library.filter { chart -> chart.lanes.all { it in 0..23 } } }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialSongsTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  /** What a key played was answered with on the road. */
  private class Answer(hit: Any) {
    val semitone = getField<Int>(hit, "semitone")
    val x = getField<Float>(hit, "x")
    val y = getField<Float>(hit, "y")
    val hue = getField<Int>(hit, "hue")
    val good = getField<Boolean>(hit, "good")
    val fine = getField<Boolean>(hit, "fine")
    val force = getField<Float>(hit, "force")
    val word = getField<String?>(hit, "word")
    val at = getField<Long>(hit, "at")
  }

  private class Studio {
    val controller = kotlin.run {
      ShadowChoreographer.setPaused(true)
      ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
      shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
      Robolectric.buildActivity(MainActivity::class.java).setup()
    }
    val activity: MainActivity = controller.get()
    val clock = shadowOf(Looper.getMainLooper())
    val studio = getField<SpatialStudio>(activity, "studio")
    val midi = getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener")
    val songs get() = getField<SpatialSongs>(studio, "songs")
    val run get() = getField<SongRun>(songs, "run")
    val view get() = getField<SongRunway>(songs, "runway")
    /** What is read while a song is played, beside its road, and the card that says how it went once it is over. */
    val panel get() = getField<PanelEntity>(view, "sign")
    val card get() = getField<PanelEntity>(view, "card")
    val cue get() = getField<View>(view, "board")
    val result get() = getField<SongResult>(view, "result")
    /** Whichever of the two is up. */
    val readout get() = if (card.isEnabled()) result else cue
    /** A button of the card, whether it is there or not. */
    fun offer(which: SongOffer) = result.target(which)
    val again get() = offer(SongOffer.AGAIN)
    val next get() = offer(SongOffer.NEXT)
    /** What the buttons of the card say, from left to right, with a star at the best. */
    val offers get() = result.buttons.map { button ->
      assertEquals(button.words.replace("\n", ", "), offer(button.offer).contentDescription.toString())
      button.words.replace("\n", " ") + if (button.offer == result.best) "*" else ""
    }.also { assertEquals(result.buttons.map { it.offer }, SongOffer.entries.filter { offer(it).visibility == View.VISIBLE }) }
    val armed get() = getField<Boolean>(songs, "armed")
    val done get() = offer(SongOffer.SONGS)
    val stop get() = getField<View>(cue, "stop")
    val stage get() = view.stage
    val wheel get() = getField<SongCarousel>(songs, "wheel")
    val deck get() = wheel.deck
    val kindCards get() = getField<List<SongKindCard>>(wheel, "kindCards")
    val kindPanels get() = getField<List<PanelEntity>>(wheel, "kindPanels")
    /** The kinds on the ring's cards that are up, and the card of one of them. */
    fun shownKinds() = kindCards.indices.filter { kindPanels[it].isEnabled() }.map { kindCards[it].category }
    fun kindCard(category: SongCategory) = kindCards.indices.single { kindPanels[it].isEnabled() && kindCards[it].category == category }.let { kindCards[it] }
    fun kindPanel(category: SongCategory) = kindPanels[kindCards.indexOf(kindCard(category))]
    val visuals get() = wheel.visualsWing
    val playWing get() = wheel.playWing
    val leftWingPanel get() = getField<PanelEntity>(wheel, "leftWingPanel")
    val rightWingPanel get() = getField<PanelEntity>(wheel, "rightWingPanel")
    val cards get() = getField<List<SongCard>>(wheel, "cards")
    fun panel(song: Int) = panels[cards.indices.single { panels[it].isEnabled() && cards[it].chart === compactSongs[song] }]
    fun visibleSongs() = cards.indices.filter { panels[it].isEnabled() }.map { compactSongs.indexOf(cards[it].chart) }.sorted()

    val panels get() = getField<List<PanelEntity>>(wheel, "panels")
    val sign get() = getField<PanelEntity>(wheel, "sign")
    /** The road the notes come down, and what is on it in the last picture made of it. Keys are counted from the C the song starts on. */
    val road get() = getField<SongRoad>(view, "road")
    val picture get() = road.view
    val roadPanel get() = getField<PanelEntity>(road, "panel")
    val plane get() = getField<RoadPlane>(road, "plane")
    val lanes get() = getField<List<SongLane>>(picture, "lanes")
    val keys get() = lanes.map { it.semitone }
    fun lane(key: Int) = lanes.single { it.semitone == key }
    val notes get() = getField<SongTraffic>(picture, "traffic").let { on -> (0 until on.count).map { on[it] } }
    fun note(index: Int) = notes.singleOrNull { it.index == index }
    /** Which note is how far from its key. */
    val places get() = notes.map { it.index to it.to }
    /** The keys to play next. */
    val lit get() = getField<List<Int>>(picture, "next")
    /** The beats to go before the first note, as they are written across the road, and what is said there in praise. */
    val count get() = getField<Int>(picture, "count")
    val praise get() = if (SystemClock.elapsedRealtime() - getField<Long>(picture, "bannerAt") < RoadView.BANNER_MS) getField<String>(picture, "banner") else ""
    /** All that is still to be seen of what the keys played were answered with, the last of them last. */
    val answers get() = getField<List<Any>>(picture, "hits").map(::Answer).filter { SystemClock.elapsedRealtime() - it.at < RoadView.HIT_MS }
    /** How far beside a key something on the road is seen, by the eyes the road is laid for. */
    fun beside(key: Int, x: Float = lane(key).x, y: Float = lane(key).up): Float {
      val look = (plane.point(x, y) - road.eye).toNormalized()
      return ((where.top(where.base + key) - road.eye) cross look).length
    }
    /** How far along the keys the notes of a key land, for keys of full size. */
    fun along(semitone: Int) = where.across(where.base + semitone) * KeyboardSpan.FULL_SIZE_PITCH
    val where get() = getField<SongPlacement>(songs, "where")
    val guide get() = getField<RealPianoGuide>(studio, "guide")
    /** A piano is connected, and its keys were measured where these two Cs were held. */
    fun piano(low: GuidePoint = GuidePoint(48, Vector3(.10f, .80f, -.50f)), high: GuidePoint = GuidePoint(60, Vector3(.10f, .81f, -.6645f))): KeyboardSpan {
      click(R.id.studioInstrument)
      midi.onDevicesChanged(listOf("MIDI piano"))
      return KeyboardSpan.measure(low, high)!!.also { setField(guide, "span", it) }
    }
    val button get() = activity.findViewById<Button>(R.id.studioSongs)
    val hand get() = callInstanceMethod<SongHand>(songs, "hand")
    /** What the console says of the song at the front: of each way to play it its name, its tempo and best and its stars, and where the hit line is. */
    val face get() = getField<SongFace>(deck, "face")
    val paceLines get() = face.paces
    val paceStars get() = face.stars
    val adjustLine get() = face.adjust
    val status get() = activity.findViewById<android.widget.TextView>(R.id.studioStatus).text.toString()
    fun text(id: Int) = activity.getString(id)
    fun song(title: String) = SongChart.library.single { it.title == title }
    /** Lets the wheel come to rest. */
    fun settle() = repeat(10) { advanceTo(SystemClock.elapsedRealtime() + 90) }
    /** Opens Songs if need be, turns the wheel to a melody with the arrow on the sign, and chooses whose fingers to show. */
    fun choose(title: String, hand: SongHand) {
      if (!songs.active) click(R.id.studioSongs)
      val index = getField<List<SongChart>>(songs, "library").indexOfFirst { it.title == title }
      check(index >= 0) { title }
      var turns = 0
      while (wheel.chosen != index) { deck.next.performClick(); check(++turns <= compactSongs.size) }
      settle()
      turns = 0
      while (this.hand != hand) { visuals.fingers.performClick(); check(++turns < 4) }
    }
    /**
     * One of the three green buttons on the sign. A song against the clock then waits for the player to be
     * ready, and counts in from a key: that key is played here too, unless the test is of the waiting.
     */
    fun play(pace: SongPace, ready: Boolean = true) {
      deck.paces[pace.ordinal].performClick()
      clock.idle()
      if (ready) ready()
    }
    /** Any key played, where a song is waiting for one to count in from. */
    fun ready() {
      if (armed) songs.press(where.base, SystemClock.elapsedRealtime())
    }
    fun start(title: String, hand: SongHand, pace: SongPace) { choose(title, hand); play(pace) }
    /** Plays every note left in the song as it falls due, on the virtual piano. */
    fun playThrough(skip: Set<Int> = emptySet()) {
      val game = run
      for ((i, note) in game.chart.notes.withIndex()) {
        if (game.hit(i) || i in skip) continue
        advanceTo(game.due[i])
        activity.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
      }
      advanceTo(game.end + 40)
    }
    fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
    /**
     * A tap on the panel at the keys that is meant: the panel has been there long enough to be read, and
     * no key has just been played.
     */
    fun tap(view: View): Boolean {
      advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.LAID_OUT_GUARD_MS)
      val taken = view.performClick()
      // Back at the wheel, the next tap is one of its own, and not the second half of this one landing on the console that came up.
      if (getField<SongCarousel?>(songs, "wheel")?.open == true) own()
      return taken
    }
    /** Long enough after a tap on one panel for a tap on another to be a tap of its own. */
    fun own() = advanceTo(SystemClock.elapsedRealtime() + PanelTaps.GAP_MS)
    /** A tap on the sign that turns its page, and the moment after it in which the new page takes no tap. */
    fun turnPage(view: View) {
      view.performClick()
      advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    }
    fun advanceTo(at: Long) {
      ShadowSystemClock.advanceBy(Duration.ofMillis((at - SystemClock.elapsedRealtime()).coerceAtLeast(0)))
      clock.idle()
    }
    fun pick(index: Int) {
      val dialog = ShadowDialog.getLatestDialog() as AlertDialog
      val browser = dialog.findViewById<SongBrowser>(R.id.songBrowser)
      if (browser != null) select(browser, index) else {
        val list = dialog.listView
        list.performItemClick(null, index, list.adapter.getItemId(index))
      }
      clock.idle()
    }
    fun select(browser: SongBrowser, index: Int) {
      val grid = browser.grid
      val row = (0 until grid.count).first { grid.getItemAtPosition(it) === compactSongs[index] }
      grid.performItemClick(null, row, grid.adapter.getItemId(row))
    }
    fun pickFromList(index: Int) {
      own()
      turnPage(deck.all)
      own()
      check(wheel.listing)
      select(wheel.index, index)
      clock.idle()
      own()
    }
    init { click(R.id.studioSpace) }
  }

  private val pitch = KeyboardSpan.FULL_SIZE_PITCH
  /** How far beside a key the place for it on the road is seen, whether the song uses it or not. */
  private fun seenBeside(s: Studio, key: Int) =
    s.plane.seen(s.where.top(s.where.base + key), s.road.eye).let { (x, y) -> s.beside(key, x, y) }
  private fun near(expected: Vector3, actual: Vector3, within: Float = .0005f) =
    assertTrue("expected $expected but was $actual", (expected - actual).length <= within)

  /** Keep the real audio requests in the queue so the tests can inspect them before mixing. */
  private fun Studio.captureAudio(): java.util.Queue<*> {
    getField<SynthEngine>(activity, "audio").stop()
    val audio = SynthEngine()
    setField(activity, "audio", audio)
    return getField(audio, "queue")
  }

  private data class PianoStrike(val midi: Int, val velocity: Int, val ms: Int)

  private fun java.util.Queue<*>.pianoStrikes() = filter { getField<Synth.Kind?>(it, "kind") == Synth.Kind.PIANO }
    .map { PianoStrike(getField(it, "midi"), getField(it, "velocity"), getField(it, "ms")) }

  private fun SongRun.strike(note: SongNote, lateMs: Int = 0) =
    PianoStrike(baseMidi + note.semitone, chart.force(note), chart.rings(note, bpm) - lateMs)

  @Test fun metronomeChoicePersistsAndSilencesTheCountInWhenOff() {
    val s = Studio()
    val choices = s.activity.findViewById<android.view.ViewGroup>(R.id.groupFeedback)
      .findViewById<android.view.ViewGroup>(R.id.rowChoices)
    val requests = s.captureAudio()
    assertFalse(s.activity.studioHost().keepBeat())
    s.activity.studioHost().countTick(true)
    assertEquals(1, requests.size)
    choices.getChildAt(0).performClick()
    s.activity.studioHost().countTick(false)
    assertEquals(1, requests.size)
    choices.getChildAt(2).performClick()
    assertTrue(s.activity.studioHost().keepBeat())
    s.controller.pause().stop().destroy()
    val again = Studio()
    assertTrue(again.activity.studioHost().keepBeat())
    again.controller.pause().stop().destroy()
  }

  @Test fun metronomeFollowsTheScoreAndSkipsStaleBeats() {
    for (chart in SongChart.library) {
      val run = SongRun(chart, 60, chart.bpm, 0)
      val beats = (chart.pickup.mod(chart.beatUnits) until chart.eighths step chart.beatUnits).associateWith {
        run.firstBeat + run.straightTimeFor(it)
      }
      for (e in 0 until chart.eighths) {
        val at = run.firstBeat + run.straightTimeFor(e)
        // On a fine grid, a non-beat tick can still be within 90 ms of a beat. At +100
        // the next beat may already have arrived. Compare with every scheduled beat.
        for (now in listOf(at, at + 90, at + 100)) {
          val expected = beats.entries.lastOrNull { now < run.end && now - it.value in 0..90 }?.key ?: -1
          assertEquals("${chart.id} at $now", expected, run.metronomeBeat(now))
        }
      }
      assertEquals(-1, run.metronomeBeat(run.end))
    }
    val step = SongRun(compactSongs.first(), 60, 96, 0, waits = true)
    step.hold(step.firstBeat + 10000)
    assertEquals(-1, step.metronomeBeat(step.due[0]))
    step.press(64, step.due[0])
    assertEquals(2, step.metronomeBeat(step.due[1]))
  }

  @Test fun blackKeysHaveARowAndAColourOfTheirOwnAndTheRoadIsThereWhileASongIs() {
    val s = Studio()
    s.choose("Für Elise", SongHand.RIGHT)
    // At the wheel only the places on the keys are to be seen.
    assertTrue(s.roadPanel.isEnabled())
    assertEquals(0f, s.picture.rolled, 0f)
    s.play(SongPace.STEP)
    s.advanceTo(s.run.started + 800)
    assertEquals(1f, s.picture.rolled, 0f)
    val (black, white) = s.lanes.partition { it.black }
    assertTrue(black.isNotEmpty() && black.all { KeyShape.isBlack(it.semitone) } && white.none { KeyShape.isBlack(it.semitone) })
    assertTrue(black.minOf { it.up } > white.maxOf { it.up } + .010f)
    assertEquals(1, black.map { RoadView.hue(it) }.toSet().size)
    assertEquals(1, white.map { RoadView.hue(it) }.toSet().size)
    assertNotEquals(RoadView.hue(black[0]), RoadView.hue(white[0]))

    val firstBlack = s.run.chart.notes.indexOfFirst { KeyShape.isBlack(it.semitone) }
    assertTrue(firstBlack > 0)
    for (i in 0 until firstBlack) {
      s.advanceTo(s.run.due[i])
      s.activity.playStudioKey(s.run.chart.notes[i].semitone, -1)
    }
    s.advanceTo(s.run.due[firstBlack] - s.run.timeFor(1).coerceAtLeast(1) / 2)
    assertEquals(listOf(s.run.chart.notes[firstBlack].semitone), s.lit)
    assertEquals(SongTraffic.State.NEXT, s.note(firstBlack)!!.state)

    s.tap(s.stop)
    s.advanceTo(SystemClock.elapsedRealtime() + 400)
    assertEquals(0f, s.picture.rolled, 0f)
    assertTrue(s.notes.isEmpty() && s.lit.isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun aPartLoopsWithTheCountInUntilStopped() {
    val s = Studio()
    s.choose("Ode to Joy", SongHand.LEFT)
    s.deck.part.performClick()
    assertEquals("Play once", s.playWing.repeatMode.contentDescription)
    s.playWing.repeatMode.performClick()
    assertEquals("Loop", s.playWing.repeatMode.contentDescription)
    s.play(SongPace.FULL)
    val part = s.run.chart
    assertNotNull(part.whole)
    repeat(3) { index ->
      s.playThrough()
      assertSame(part, s.run.chart)
      assertFalse(s.armed)
      assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.contains("Pass ${index + 2}"))
      assertEquals(0, s.songs.stars(part.whole!!, SongPace.FULL))
    }
    assertTrue(s.stop.performClick())
    assertTrue(s.wheel.open)
    assertEquals("Play once", s.playWing.repeatMode.contentDescription)
    s.controller.pause().stop().destroy()
  }

  @Test fun stepLoopWaitsForThePlayerEvenOnTheSecondPass() {
    val s = Studio()
    s.choose("Hot Cross Buns", SongHand.NONE)
    s.playWing.repeatMode.performClick()
    s.play(SongPace.STEP)
    s.playThrough()
    assertTrue(s.run.waits)
    s.advanceTo(s.run.firstBeat + 5000)
    assertTrue(s.run.waiting)
    assertEquals(0, s.run.matched)
    assertEquals(0, s.songs.stars(s.run.chart, SongPace.STEP))
    s.controller.pause().stop().destroy()
  }

  @Test fun onlyACleanPassRaisesTheTempoAndOnlyAFullPassSetsABest() {
    val s = Studio()
    s.choose("Hot Cross Buns", SongHand.NONE)
    repeat(2) { s.playWing.repeatMode.performClick() }
    assertEquals("Tempo ramp" to "From 75 BPM", s.paceLines[1])
    s.play(SongPace.PRACTICE)
    val chart = s.run.chart
    s.playThrough(setOf(2))
    assertEquals(75, s.run.bpm)
    s.playThrough()
    assertEquals(90, s.run.bpm)
    s.playThrough()
    assertEquals(100, s.run.bpm)
    assertEquals(0, s.songs.stars(chart, SongPace.PRACTICE))
    assertEquals(0, s.songs.stars(chart, SongPace.FULL))
    s.playThrough()
    assertEquals(100, s.run.bpm)
    assertEquals(3, s.songs.stars(chart, SongPace.FULL))
    assertTrue(s.stop.performClick())
    assertTrue(s.wheel.open)
    assertEquals("Practice" to "75 BPM", s.paceLines[1])
    s.controller.pause().stop().destroy()
  }

  @Test fun unfinishedSecondPartOffersWeakPartPracticeOnSongResult() {
    val s = Studio()
    s.start("Ode to Joy", SongHand.RIGHT, SongPace.PRACTICE)
    val run = s.run
    val skipPartTwo = (run.chart.notes.indices.drop(24)).toSet()
    s.playThrough(skipPartTwo)
    assertEquals(listOf("Again", "Hard part 72 BPM*", "Slower 57 BPM", "Songs"), s.offers)
    assertTrue(s.tap(s.offer(SongOffer.PART)))
    assertEquals(1, s.run.chart.part)
    assertFalse(s.run.waits)
    assertTrue(s.armed)
    s.controller.pause().stop().destroy()
  }

  @Test fun aHardPartStillWaitsAndLeadsBackToTheWholeSong() {
    val s = Studio()
    s.activity.getSharedPreferences("songs", 0).edit().putInt("practiceSpeed", 50).commit()
    s.start("Ode to Joy", SongHand.LEFT, SongPace.STEP)
    val run = s.run
    for ((i, note) in run.chart.notes.withIndex()) {
      s.advanceTo(run.due[i] + if (i < 10) 500 else 0)
      s.songs.press(run.baseMidi + note.semitone, SystemClock.elapsedRealtime())
    }
    s.advanceTo(run.end + 40)
    assertEquals(listOf("Again", "Hard part Waits*", "Next song", "Songs"), s.offers)
    val stars = s.songs.stars(run.chart, SongPace.STEP)
    assertTrue(s.tap(s.offer(SongOffer.PART)))
    for ((chart, action) in listOf(run.chart.parts[0] to s.again, run.chart.parts[0] to s.next, run.chart to null)) {
      assertSame(chart, s.run.chart)
      assertTrue(s.run.waits)
      assertFalse(s.armed)
      assertEquals(48, s.run.bpm)
      assertEquals(SongHand.LEFT, s.hand)
      s.advanceTo(s.run.firstBeat + 5000)
      assertTrue(s.run.waiting)
      s.playThrough()
      if (action != null) {
        assertEquals(listOf("Again", "Whole song*", "Songs"), s.offers)
        assertEquals("a part is given no stars", stars, s.songs.stars(run.chart, SongPace.STEP))
        assertTrue(s.tap(action))
      }
    }
    // Once it goes well, the next thing is to play it without the notes waiting.
    assertEquals(listOf("Again", "Practice 48 BPM*", "Next song", "Songs"), s.offers)
    s.controller.pause().stop().destroy()
  }

  @Test fun fullTempoSuggestsThePlayersPracticeSpeed() {
    val s = Studio()
    s.activity.getSharedPreferences("songs", 0).edit().putInt("practiceSpeed", 60).commit()
    s.start("Ode to Joy", SongHand.RIGHT, SongPace.FULL)
    s.playThrough((24..29).toSet())
    assertEquals(listOf("Again", "Hard part 57 BPM*", "Slower 86 BPM", "Songs"), s.offers)
    assertTrue(s.tap(s.offer(SongOffer.PART)))
    assertTrue(s.armed)
    assertFalse(s.run.waits)
    assertEquals(57, s.run.bpm)
    s.controller.pause().stop().destroy()
  }

  @Test fun theCardLeadsASongUpToFullTempoAndBackThroughItsHardPart() {
    val s = Studio()
    val ode = s.song("Ode to Joy")
    val kept = s.activity.getSharedPreferences("songs", 0)
    s.start(ode.title, SongHand.NONE, SongPace.PRACTICE)
    s.playThrough()
    assertEquals(listOf("Again", "Faster 86 BPM*", "Next song", "Songs"), s.offers)
    assertTrue(s.tap(s.offer(SongOffer.TEMPO)))
    s.ready()
    assertEquals(86, s.run.bpm)
    assertSame(ode, s.run.chart)
    s.playThrough(skip = setOf(3, 4))
    assertEquals("2 stars. Ode to Joy. 28/30 played · 28 in time · 25 in a row", s.readout.contentDescription.toString())
    // Once more is once more at this tempo, and that is the one its stars are kept for.
    assertEquals(listOf("Again", "Hard part 72 BPM*", "Next song", "Songs"), s.offers)
    assertTrue(s.tap(s.again))
    s.ready()
    assertEquals(86, s.run.bpm)
    s.playThrough()
    assertEquals("3 stars. Best yet. 30/30 played · 30 in time · 30 in a row", s.readout.contentDescription.toString())
    assertEquals(3, kept.getInt("stars/ode-to-joy/PRACTICE@90", -1))
    assertEquals("30/30/t", kept.getString("best/ode-to-joy/PRACTICE@90", null))
    assertEquals(3, kept.getInt("stars/ode-to-joy/PRACTICE", -1))
    assertEquals(listOf("Again", "Faster 96 BPM*", "Next song", "Songs"), s.offers)
    assertTrue(s.tap(s.offer(SongOffer.TEMPO)))
    s.ready()
    assertEquals(96, s.run.bpm)
    s.playThrough(skip = setOf(20, 21, 22, 23))
    assertEquals(2, s.songs.stars(ode, SongPace.FULL))
    // At full tempo it falls short in its second part. That is learnt slower, then faster, and goes back into the song.
    assertEquals(listOf("Again", "Hard part 72 BPM*", "Slower 86 BPM", "Songs"), s.offers)
    assertTrue(s.tap(s.offer(SongOffer.PART)))
    for ((bpm, offers) in listOf(72 to listOf("Again", "Faster 86 BPM*", "Whole song 96 BPM", "Songs"),
      86 to listOf("Again", "Faster 96 BPM*", "Whole song 96 BPM", "Songs"), 96 to listOf("Again", "Whole song 96 BPM*", "Songs"))) {
      s.ready()
      assertEquals(bpm, s.run.bpm)
      assertSame(ode.parts[1], s.run.chart)
      s.playThrough()
      assertEquals("Part 2 of 2. 15/15 played · 15 in time · 15 in a row", s.readout.contentDescription.toString())
      assertEquals(offers, s.offers)
      if (bpm < 96) assertTrue(s.tap(s.offer(SongOffer.TEMPO)))
    }
    assertTrue(s.tap(s.next))
    s.ready()
    assertSame(ode, s.run.chart)
    assertEquals(96, s.run.bpm)
    s.playThrough()
    assertEquals(3, s.songs.stars(ode, SongPace.FULL))
    assertEquals(listOf("Again", "Next song*", "Songs"), s.offers)
    // What was tapped is in the log, and what practice is set to on the wheel is as it was.
    assertTrue("Hard part tapped" in DiagLog.shared().text() && "offered: Again, Hard part 72 BPM, Slower 86 BPM" in DiagLog.shared().text())
    assertFalse(kept.contains("practiceSpeed"))
    assertTrue(s.tap(s.done))
    s.clock.idle()
    assertEquals(listOf("Step by step" to "waits for each note", "Practice" to "72 BPM · best 30/30", "Full tempo" to "96 BPM · best 30/30"), s.paceLines)
    s.controller.pause().stop().destroy()
  }

  @Test fun theWheelHasTheWholeSongAtTheFrontAfterAHardPartAndTheNextSongIsAtTheSpeedThatIsSet() {
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.PRACTICE)
    s.playThrough()
    s.tap(s.offer(SongOffer.TEMPO))
    s.ready()
    s.playThrough(skip = (15..29).toSet())
    assertEquals(listOf("Again", "Hard part 72 BPM*", "Slower 72 BPM", "Songs"), s.offers)
    s.tap(s.offer(SongOffer.PART))
    s.ready()
    // A song that makes way for the keys to be lined up goes on as it was: the same part, as fast, and on the way back to the same song.
    val was = s.songs.playing()!!
    assertEquals(1, was.chart.part)
    s.songs.stop()
    s.songs.start(was)
    s.clock.idle()
    s.ready()
    assertSame(was.chart, s.run.chart)
    assertEquals(72, s.run.bpm)
    s.playThrough()
    assertEquals(listOf("Again", "Faster 86 BPM*", "Whole song 86 BPM", "Songs"), s.offers)
    s.tap(s.done)
    s.clock.idle()
    assertEquals("Whole song", s.deck.part.contentDescription.toString())
    s.play(SongPace.PRACTICE)
    s.playThrough()
    s.tap(s.offer(SongOffer.TEMPO))
    s.ready()
    assertEquals(86, s.run.bpm)
    s.playThrough()
    s.tap(s.next)
    s.ready()
    assertSame(compactSongs[compactSongs.indexOf(s.song("Ode to Joy")) + 1], s.run.chart)
    assertEquals(SongPace.PRACTICE.bpm(s.run.chart), s.run.bpm)
    s.controller.pause().stop().destroy()
  }

  @Test fun keyboardPresetsRebuildTheWheelAndResetWithoutChangingTheVirtualPiano() {
    val s = Studio()
    s.piano()
    fun chooseRange(index: Int) {
      s.click(R.id.setSongRange)
      s.pick(index)
    }
    fun offered(): List<SongChart> {
      s.click(R.id.studioSongs)
      return getField<List<SongChart>>(s.songs, "library").also { s.songs.stop() }
    }
    chooseRange(0)
    assertEquals(48..72, s.activity.keyboardRange.keys)
    assertEquals(SongChart.library.filter { it.extent.last <= 24 }, offered())
    chooseRange(SongKeyboard.presets.indexOf(36..84))
    assertEquals(SongChart.library, offered())
    s.click(R.id.studioInstrument)
    assertEquals(compactSongs, offered())
    chooseRange(SongKeyboard.presets.size + 1)
    assertNull(s.activity.keyboardRange.keys)
    s.controller.pause().stop().destroy()
  }

  @Test fun detectingAndChangingInstrumentsKeepsSeparateRangesAndWideSongsLandOnTheSamePhysicalKeys() {
    val s = Studio()
    val span = s.piano()
    val dev = "MIDI piano"
    fun play(note: Int) {
      s.midi.onNoteOn(note, 90, dev, SystemClock.elapsedRealtime())
      s.midi.onNoteOff(note, dev, SystemClock.elapsedRealtime())
    }
    s.click(R.id.detectSongRange)
    val dialog = ShadowDialog.getLatestDialog() as AlertDialog
    val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    play(60)
    play(60)
    assertFalse(ok.isEnabled)
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
    play(21)
    play(108)
    assertTrue(ok.isEnabled)
    assertNull(s.activity.keyboardRange.keys)
    assertTrue(ok.performClick())
    assertEquals(21..108, s.activity.keyboardRange.keys)
    s.clock.idle()
    assertEquals(21..108, s.activity.keyboardRange.keys)
    s.midi.onDevicesChanged(listOf("Compact"))
    assertNull(s.activity.keyboardRange.keys)
    s.midi.onDevicesChanged(listOf(dev))
    assertEquals(21..108, s.activity.keyboardRange.keys)
    val wide = SongChart.library.maxBy { it.extent.last }
    assertTrue(wide.extent.last >= 36)
    s.songs.start(wide, SongPace.STEP)
    s.clock.idle()
    assertEquals(wide, s.run.chart)
    assertEquals(21..108, s.where.midiRange)
    assertEquals(wide.lanes, s.keys)
    assertTrue(wide.notes.all { s.run.baseMidi + it.semitone in 21..108 })
    val wheelIndex = StudioKeys.whiteIndex(s.where.base) + s.where.wheelWhite
    assertEquals((span.first + span.last) / 2f, wheelIndex, .001f)
    for ((i, note) in wide.notes.withIndex()) {
      s.advanceTo(s.run.due[i])
      play(s.run.baseMidi + note.semitone)
    }
    assertEquals(wide.notes.size, s.run.matched)
    s.controller.pause().stop().destroy()
  }

  @Test fun theCompactBookFitsTheWheelAndAccidentalsLandOnTheirOwnKeys() {
    val s = Studio()
    s.click(R.id.studioSongs)
    for (chart in compactSongs) {
      s.settle()
      val i = s.wheel.chosen
      assertSame(chart, compactSongs[i])
      assertEquals((-2..2).map { (i + it + compactSongs.size) % compactSongs.size }.sorted(),
        s.visibleSongs())
      assertTrue(s.deck.contentDescription.toString().startsWith(chart.title))
      s.deck.next.performClick()
    }
    s.start("Für Elise", SongHand.RIGHT, SongPace.STEP)
    val elise = s.run
    // Every key of it has a lane, and each lane is seen to end on the middle of what shows of its key: the white
    // keys on the line, and the black ones in a row behind it.
    assertEquals(elise.chart.lanes, s.keys)
    for (key in s.keys) assertEquals(0f, s.beside(key), .0002f)
    val flat = s.where.top(s.where.base + 10) / s.where.scale
    assertEquals(5.5f * pitch, flat.x, .0001f)
    assertEquals(-(s.where.gate + SongPlacement.BLACK_BACK), flat.z, .0001f)
    for (key in s.keys.filterNot { KeyShape.isBlack(it) }) assertEquals(-s.where.gate, s.where.top(s.where.base + key).z / s.where.scale, .0001f)
    // The studio's own keys are drawn, and need no outlines to show where they are.
    assertNull(s.picture.outlined)
    // Play through the alternating C/B and the G to the first B-flat.
    for (i in 0 until elise.chart.notes.indexOfFirst { it.semitone == 10 }) {
      s.advanceTo(elise.due[i])
      val note = elise.chart.notes[i].semitone
      s.activity.playStudioKey(note, StudioKeys.whiteIndex(note))
    }
    val next = elise.chart.notes.indexOfFirst { it.semitone == 10 }
    s.advanceTo(elise.due[next] + 500)
    assertEquals(listOf(10), s.lit)
    s.activity.playStudioKey(10, -1)
    val answer = s.answers.last()
    assertTrue(answer.good && answer.semitone == 10)
    assertEquals(s.lane(10).x to s.lane(10).up, answer.x to answer.y)
    assertEquals(next + 1, elise.matched)
    s.controller.pause().stop().destroy()
  }

  @Test fun songsOpenOnAWheelThatTurnsAndOnlyTheGreenButtonsStartASong() {
    val s = Studio()
    s.click(R.id.studioSongs)
    // Open, with nothing playing: the wheel, the sign over it, and the first song at the front.
    assertTrue(s.songs.active)
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertFalse(s.activity.studioHost().roundRunning())
    assertEquals(s.text(R.string.song_browse), s.status)
    assertEquals(s.text(R.string.song_close), s.button.text.toString())
    assertTrue(s.wheel.open && s.sign.isEnabled())
    assertFalse(s.panel.isEnabled())
    assertEquals("Hot Cross Buns. Traditional · 1 of ${compactSongs.size}", s.deck.contentDescription.toString())
    assertEquals(listOf("Step by step" to "waits for each note", "Practice" to "75 BPM", "Full tempo" to "100 BPM"), s.paceLines)
    assertEquals("Step by step: play Hot Cross Buns", s.deck.paces[0].contentDescription.toString())
    assertEquals(5, s.cards.size)
    val last = compactSongs.lastIndex
    for (slot in s.cards.indices.filter { s.panels[it].isEnabled() }) {
      val chart = s.cards[slot].chart
      assertEquals("${chart.title}, ${chart.composer}", s.cards[slot].contentDescription)
    }
    // Five cards are seen: the chosen one at the front of the ring, nearest the player, and two each side of it, smaller.
    assertEquals(listOf(0, 1, 2, last - 1, last), s.visibleSongs())
    assertEquals("1-ghosts-i", compactSongs[last].id)
    assertEquals("2-ghosts-i", compactSongs[last - 1].id)
    assertEquals(listOf(0), s.cards.indices.filter { s.cards[it].chosen })
    val hub = s.where.wheel
    assertSame(s.stage, s.panels[0].parent)
    near(hub + SongCarousel.FRONT_AT, s.panels[0].getPose().translation)
    assertEquals(1f, s.panels[0].getScale(), .001f)
    // They come out from behind the one at the front, and are at their places in a moment.
    val folded = s.panels[1].getPose().translation.x
    s.settle()
    val right = s.panels[1].getPose().translation
    assertTrue(folded > hub.x + .02f && folded < right.x - .05f)
    val left = s.panel(last).getPose().translation
    assertTrue(right.x > hub.x + .08f && left.x < hub.x - .08f)
    assertEquals(right.z, left.z, .0001f)
    assertTrue(right.z < s.panels[0].getPose().translation.z && right.z > hub.z)
    assertEquals(SongCarousel.SIDE, s.panels[1].getScale(), .001f)
    // The console is right under the card at the front, between it and the keys: keys, console and cards are
    // seen one above the other, close together.
    val sign = s.sign.getPose().translation
    val front = s.panel(0).getPose().translation
    assertEquals(hub.x, sign.x, .0001f)
    assertEquals(front.z, sign.z, .001f)
    assertTrue(sign.y < front.y - .05f && sign.y > 0f)
    assertEquals(SongRunway.facing(false), s.sign.getPose().rotation)
    // The keys of the song at the front are marked already: C, D and E, each where its key is seen. The road
    // out from them waits for the song: here it would lie under the cards.
    assertEquals(listOf(0, 2, 4), s.keys)
    assertTrue(s.roadPanel.isEnabled())
    assertEquals(0f, s.picture.rolled, 0f)
    assertTrue(s.notes.isEmpty())
    // At the hit line an E is the strip of it that shows beside its black key, to the right of the middle of its front.
    assertEquals(2.1413f * pitch, s.along(4), .0001f)
    for (key in s.keys) assertEquals(0f, s.beside(key), .0002f)

    // Tapping the card at the side chooses it: it comes round to the front, and nothing starts.
    assertTrue(s.cards[1].performClick())
    assertEquals(1, s.wheel.chosen)
    assertTrue(s.wheel.turning)
    assertEquals(listOf(1), s.cards.indices.filter { s.cards[it].chosen })
    assertEquals("Mary Had a Little Lamb. Traditional · 2 of ${compactSongs.size}", s.deck.contentDescription.toString())
    assertEquals("Practice" to "78 BPM", s.paceLines[1])
    s.advanceTo(SystemClock.elapsedRealtime() + 60)
    val moving = s.panels[1].getPose().translation
    assertTrue(moving.x < right.x && moving.x > hub.x + .005f)
    s.settle()
    assertFalse(s.wheel.turning)
    near(hub + SongCarousel.FRONT_AT, s.panels[1].getPose().translation)
    assertEquals(listOf(0, 1, 2, 3, last), s.visibleSongs())
    assertNull(getField<SongRun?>(s.songs, "run"))
    // Mary goes up to G: four keys now.
    assertEquals(listOf(0, 2, 4, 7), s.keys)
    // Once the wheel has come to rest the opening of the tune is heard, and its notes light up on the card as they sound.
    val heard = getField<Int>(s.songs, "tuneNote")
    assertTrue(heard > 0)
    assertTrue(s.cards[1].lit(heard - 1) > 0f)
    assertEquals(0f, s.cards[1].lit(heard), 0f)
    assertEquals(0f, s.cards[0].lit(0), 0f)
    // Tapping the card that is already at the front is not a way to start it either.
    assertTrue(s.cards[1].performClick())
    s.settle()
    assertNull(getField<SongRun?>(s.songs, "run"))

    // The arrows at the ends of the sign go one song on and one back, round and round.
    s.deck.next.performClick()
    assertEquals(2, s.wheel.chosen)
    repeat(3) { s.deck.previous.performClick() }
    assertEquals(last, s.wheel.chosen)
    s.settle()
    val finalChart = compactSongs.last()
    assertEquals("${finalChart.title}. ${finalChart.composer} · ${last + 1} of ${last + 1}", s.deck.contentDescription.toString())
    assertEquals(listOf(0, 1, last - 2, last - 1, last), s.visibleSongs())
    near(hub + SongCarousel.FRONT_AT, s.panel(last).getPose().translation)
    assertEquals(compactSongs.last().lanes, s.keys)
    // The arrows at the ends of the console go round and round: after the last song comes the first.
    s.deck.next.performClick()
    assertEquals(0, s.wheel.chosen)
    s.settle()
    assertNull(getField<SongRun?>(s.songs, "run"))
    val from = SystemClock.uptimeMillis()
    // A card is a thing to drag: pulled sideways it takes the wheel round one song, however far it is pulled, since it
    // moves with the wheel. Let go without having been pulled, it has been tapped.
    val card = s.cards[0]
    card.layout(0, 0, 600, 264)
    fun pull(action: Int, x: Float) = card.dispatchTouchEvent(android.view.MotionEvent.obtain(from, from, action, x, 100f, 0))
    pull(android.view.MotionEvent.ACTION_DOWN, 300f)
    pull(android.view.MotionEvent.ACTION_MOVE, 90f)
    assertEquals(1, s.wheel.chosen)
    pull(android.view.MotionEvent.ACTION_MOVE, 600f)
    pull(android.view.MotionEvent.ACTION_UP, 600f)
    assertEquals(1, s.wheel.chosen)
    pull(android.view.MotionEvent.ACTION_DOWN, 300f)
    pull(android.view.MotionEvent.ACTION_MOVE, 520f)
    pull(android.view.MotionEvent.ACTION_UP, 520f)
    assertEquals(0, s.wheel.chosen)
    s.deck.next.performClick()
    s.own()
    pull(android.view.MotionEvent.ACTION_DOWN, 300f)
    pull(android.view.MotionEvent.ACTION_MOVE, 330f)
    pull(android.view.MotionEvent.ACTION_UP, 330f)
    assertEquals(0, s.wheel.chosen)
    s.settle()
    assertNull(getField<SongRun?>(s.songs, "run"))

    // A key played at the wheel is not a round's, and not a wrong note of anything.
    s.activity.playStudioKey(4, 2)
    assertFalse(s.activity.studioHost().roundRunning())
    assertTrue(s.answers.isEmpty())

    // A green button starts the song that is at the front, at that pace. The wheel folds away and the sign takes its place.
    s.play(SongPace.FULL)
    val game = s.run
    assertEquals("Hot Cross Buns" to 100, game.chart.title to game.bpm)
    assertFalse(s.wheel.open || s.sign.isEnabled() || s.panels.any { it.isEnabled() })
    assertTrue(s.panel.isEnabled())
    assertTrue(Regex("the wheel: [1-9]\\d* pictures while it turned, \\d+ of them late").containsMatchIn(DiagLog.shared().text()))
    // The road rolls out over the water from its three keys.
    assertEquals(listOf(0, 2, 4), s.keys)
    s.advanceTo(game.started + 300)
    assertTrue(s.picture.rolled > 0f && s.picture.rolled < 1f)
    s.advanceTo(game.started + 800)
    assertEquals(1f, s.picture.rolled, 0f)
    assertEquals(s.text(R.string.song_stop), s.button.text.toString())
    assertEquals(s.text(R.string.song_instructions), s.status)
    // The sign is out of sight, and a tap that is still on its way to it starts nothing more.
    s.deck.paces[0].performClick()
    s.deck.next.performClick()
    assertSame(game, s.run)
    // Stop, on the sign, goes back to the wheel with that song still at the front.
    s.advanceTo(game.firstBeat + 200)
    assertTrue(s.tap(s.stop))
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertTrue(s.songs.active && s.wheel.open)
    assertEquals(0, s.wheel.chosen)
    assertTrue(s.notes.isEmpty())
    assertEquals(listOf(0, 2, 4), s.keys)
    assertFalse(s.panel.isEnabled())
    assertEquals(s.text(R.string.song_close), s.button.text.toString())
    // So does the Songs button on the panel while a song is playing. From the wheel, it closes Songs.
    s.play(SongPace.STEP)
    assertTrue(s.run.waits)
    s.click(R.id.studioSongs)
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertTrue(s.songs.active && s.wheel.open)
    s.click(R.id.studioSongs)
    assertFalse(s.songs.active)
    assertNull(s.stage.parent)
    assertEquals(s.text(R.string.song_open), s.button.text.toString())
    // Opened again, the wheel is where it was left. Close, on the sign, puts it away too.
    s.click(R.id.studioSongs)
    assertTrue(s.songs.active && s.wheel.open)
    assertEquals(0, s.wheel.chosen)
    assertTrue(s.deck.close.performClick())
    assertFalse(s.songs.active)
    s.controller.pause().stop().destroy()
  }

  @Test fun aKindPickedOnTheWheelNarrowsItToSongsOfThatKindAndIsRemembered() {
    val s = Studio()
    s.click(R.id.studioSongs)
    val catalog = SongCatalog(compactSongs)
    val twoHands = compactSongs.indices.filter { catalog.inCategory(it, SongCategory.TWO_HANDS) }
    assertTrue(twoHands.size in 5 until compactSongs.size)
    assertEquals(SongCategory.ALL, s.wheel.kind)

    // The kinds stand on the wheel as a ring of their own: the kind in use at the front, two more to each side, each with its count.
    assertTrue(s.leftWingPanel.isEnabled())
    assertTrue(s.rightWingPanel.isEnabled())
    val kinds = SongDeck.KIND_ORDER
    assertEquals(SongCategory.values().toSet(), kinds.toSet())
    assertEquals((-2..2).map { kinds[Math.floorMod(it, kinds.size)] }.toSet(), s.shownKinds().toSet())
    assertEquals(5, s.shownKinds().size)
    assertTrue(s.kindCard(SongCategory.ALL).chosen)
    assertEquals(s.panel(s.wheel.chosen).getPose().translation.x, s.kindPanel(SongCategory.ALL).getPose().translation.x, .0005f)
    assertEquals(View.VISIBLE, s.deck.previous.visibility)
    assertEquals("Two Hands, ${twoHands.size}".lowercase(), s.kindCard(SongCategory.TWO_HANDS).contentDescription.toString().lowercase())

    // No song is a favourite yet: that kind is there to be seen and takes no tap.
    assertEquals(0, s.kindCard(SongCategory.FAVORITES).count)
    s.turnPage(s.kindCard(SongCategory.FAVORITES))
    assertEquals(SongCategory.ALL, s.wheel.kind)

    // A kind with songs in it narrows the wheel immediately without leaving the main play console, and comes round to the front of the ring.
    s.turnPage(s.kindCard(SongCategory.TWO_HANDS))
    assertEquals(SongCategory.TWO_HANDS, s.wheel.kind)
    assertEquals(View.VISIBLE, s.deck.previous.visibility)
    s.settle()
    assertTrue(s.kindCard(SongCategory.TWO_HANDS).chosen)
    assertFalse(s.kindCard(SongCategory.ALL).chosen)
    assertEquals(s.panel(s.wheel.chosen).getPose().translation.x, s.kindPanel(SongCategory.TWO_HANDS).getPose().translation.x, .0005f)
    assertTrue(DiagLog.shared().text().contains("the wheel turns through ${s.activity.getString(R.string.song_two_hands)}: ${twoHands.size} songs"))
    val round = mutableListOf<Int>()
    repeat(twoHands.size) {
      round += s.wheel.chosen
      s.settle()
      assertTrue(s.visibleSongs().all { it in twoHands })
      s.deck.next.performClick()
    }
    // All the way round is every song of the kind, each once, and then the first again.
    assertEquals(twoHands.toSet(), round.toSet())
    assertEquals(twoHands.size, round.size)
    assertEquals(round.first(), s.wheel.chosen)

    // Every song at once is still a tap away (hiding both rings and the wings while open), and a song of another kind widens the wheel again.
    s.turnPage(s.deck.all)
    assertTrue(s.wheel.listing)
    assertTrue(s.shownKinds().isEmpty())
    assertFalse(s.leftWingPanel.isEnabled())
    assertFalse(s.rightWingPanel.isEnabled())
    s.wheel.unlist()
    assertEquals(5, s.shownKinds().size)
    assertTrue(s.leftWingPanel.isEnabled())
    assertTrue(s.rightWingPanel.isEnabled())
    val other = compactSongs.indices.first { it !in twoHands }
    s.wheel.choose(other)
    assertEquals(SongCategory.ALL, s.wheel.kind)
    assertEquals(other, s.wheel.chosen)
    s.settle()
    assertTrue(s.kindCard(SongCategory.ALL).chosen)

    // A pull sideways on the ring goes to the next kind that has songs in it: past the favourites, of which there are none.
    val pulled = s.kindCard(SongCategory.ALL)
    val at = SystemClock.uptimeMillis()
    pulled.dispatchTouchEvent(android.view.MotionEvent.obtain(at, at, android.view.MotionEvent.ACTION_DOWN, pulled.width * .8f, 10f, 0))
    pulled.dispatchTouchEvent(android.view.MotionEvent.obtain(at, at + 30, android.view.MotionEvent.ACTION_MOVE, pulled.width * .2f, 10f, 0))
    pulled.dispatchTouchEvent(android.view.MotionEvent.obtain(at, at + 60, android.view.MotionEvent.ACTION_UP, pulled.width * .2f, 10f, 0))
    assertEquals(SongCategory.TWO_HANDS, s.wheel.kind)
    s.wheel.choose(other)
    s.settle()

    // The kind is kept from one day to the next.
    s.turnPage(s.kindCard(SongCategory.TWO_HANDS))
    s.controller.pause().stop().destroy()
    val again = Studio()
    again.click(R.id.studioSongs)
    assertEquals(SongCategory.TWO_HANDS, again.wheel.kind)
    assertTrue(again.wheel.chosen in twoHands)
    again.controller.pause().stop().destroy()
  }

  @Test fun theRingOfKindsIsStackedOnTheSongCardsAndWingsFlankTheDeck() {
    val s = Studio()
    s.click(R.id.studioSongs)
    s.settle()
    assertTrue(s.shownKinds().size == 5 && s.leftWingPanel.isEnabled() && s.rightWingPanel.isEnabled())
    val frontCard = s.panel(s.wheel.chosen).getPose().translation
    val deckPos = s.sign.getPose().translation
    val kindPos = s.kindPanel(SongCategory.ALL).getPose().translation
    val leftPos = s.leftWingPanel.getPose().translation
    val rightPos = s.rightWingPanel.getPose().translation
    // A kind stands over every song card, a little behind it, and goes back with it along the arc.
    assertEquals(0f, kindPos.x - frontCard.x, .0005f)
    val songPlaces = s.panels.filter { it.isEnabled() }.map { it.getPose().translation }.sortedBy { it.x }
    val kindPlaces = s.kindPanels.filter { it.isEnabled() }.map { it.getPose().translation }.sortedBy { it.x }
    assertEquals(5, kindPlaces.size)
    for ((song, over) in songPlaces.zip(kindPlaces)) {
      assertEquals(song.x, over.x, .002f)
      assertTrue(over.y > song.y + .015f && over.z < song.z)
    }
    for (places in listOf(songPlaces, kindPlaces)) assertTrue(places[0].z < places[1].z && places[1].z < places[2].z && places[2].z > places[3].z && places[3].z > places[4].z)
    assertTrue(DiagLog.shared().text().contains("a ring of 5 kind cards stacked on them"))
    // The wings carry the slope of the console on to the sides, and turn in towards the player.
    assertEquals(leftPos.y, rightPos.y, .0001f)
    assertTrue(leftPos.x < deckPos.x - SongCarousel.DECK_WIDTH * .5f)
    assertTrue(rightPos.x > deckPos.x + SongCarousel.DECK_WIDTH * .5f)
    assertEquals(deckPos.x - leftPos.x, rightPos.x - deckPos.x, .0005f)
    assertTrue(leftPos.z > deckPos.z && rightPos.z > deckPos.z)
    // Starting a song folds all three tiers away cleanly; stopping brings them all back.
    s.play(SongPace.STEP)
    assertFalse(s.shownKinds().isNotEmpty() || s.leftWingPanel.isEnabled() || s.rightWingPanel.isEnabled())
    s.tap(s.stop)
    assertTrue(s.shownKinds().size == 5 && s.leftWingPanel.isEnabled() && s.rightWingPanel.isEnabled())
    s.controller.pause().stop().destroy()
  }

  /** Where the corners of a panel are seen from [eye], in a picture taken straight towards [middle], in thousandths of its distance. */
  private fun seen(panel: PanelEntity, eye: Vector3, middle: Vector3): List<Pair<Float, Float>> {
    val ahead = (middle - eye).toNormalized()
    val across = (ahead cross Vector3.Up).toNormalized()
    val up = across cross ahead
    val pose = panel.getPose()
    val half = panel.size.let { it.width * panel.getScale() / 2f to it.height * panel.getScale() / 2f }
    return listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).map { (x, y) ->
      val to = pose.translation + pose.rotation * Vector3(x * half.first, y * half.second, 0f) - eye
      1000f * (to dot across) / (to dot ahead) to 1000f * (to dot up) / (to dot ahead)
    }
  }

  /** How far apart two four-sided shapes are that bulge nowhere inwards: less than nothing where they overlap. */
  private fun apart(a: List<Pair<Float, Float>>, b: List<Pair<Float, Float>>): Float = (listOf(a, b).flatMap { shape ->
    shape.indices.map { i ->
      val (x, y) = shape[i]
      val (u, v) = shape[(i + 1) % 4]
      val long = kotlin.math.hypot(u - x, v - y)
      val out = (v - y) / long to -(u - x) / long
      val other = if (shape === a) b else a
      other.minOf { (p, q) -> (p - x) * out.first + (q - y) * out.second }
    }
  }).max()

  @Test fun fromAboveTheKeysAllFiveSongsCanBeReadAndNothingOnTheWheelCoversAnythingElse() {
    val s = Studio()
    s.piano()
    s.click(R.id.studioSongs)
    s.settle()
    val eye = Vector3(s.where.wheel.x, SongPlacement.EYE_UP, SongPlacement.EYE_BACK)
    val front = s.panel(s.wheel.chosen)
    val middle = front.getPose().translation
    val cards = s.panels.filter { it.isEnabled() }
    assertEquals(5, cards.size)
    for (card in cards + s.kindPanels) {
      // Turned to the eyes: a card seen at a slant is one that cannot be read.
      val faces = card.getPose().rotation * Vector3(0f, 0f, 1f)
      val turned = Math.toDegrees(Math.acos((faces dot (eye - card.getPose().translation).toNormalized()).toDouble().coerceAtMost(1.0)))
      assertTrue("a card is turned $turned degrees away", turned < 8)
    }
    fun width(panel: PanelEntity) = seen(panel, eye, middle).let { it[1].first - it[0].first }
    for (card in cards) assertTrue(width(card) > .55f * width(front))
    val all = (cards.map { "song" to it } + s.kindPanels.map { "kind" to it } + listOf("console" to s.sign, "wing" to s.leftWingPanel, "wing" to s.rightWingPanel))
    for ((i, one) in all.withIndex()) for (other in all.drop(i + 1)) {
      val gap = apart(seen(one.second, eye, middle), seen(other.second, eye, middle))
      assertTrue("a ${one.first} and a ${other.first} are $gap apart", gap > 4f)
    }
    // All of it is within the view of the glasses with the head held still, about thirty degrees to each side.
    for ((name, panel) in all) for ((x, _) in seen(panel, eye, middle)) assertTrue("a $name is seen at $x", Math.abs(x) < 590f)
    s.controller.pause().stop().destroy()
  }

  @Test fun aWheelOfAFewSongsShowsEachOfThemOnce() {
    // One song stands alone at the front; two, three and four have no song at both sides at once.
    assertEquals(listOf(0), (-2..2).filter { SongCarousel.shownOnce(it, 1) })
    assertEquals(listOf(0, 1), (-2..2).filter { SongCarousel.shownOnce(it, 2) })
    assertEquals(listOf(-1, 0, 1), (-2..2).filter { SongCarousel.shownOnce(it, 3) })
    assertEquals(listOf(-1, 0, 1, 2), (-2..2).filter { SongCarousel.shownOnce(it, 4) })
    assertEquals(listOf(-2, -1, 0, 1, 2), (-2..2).filter { SongCarousel.shownOnce(it, 5) })
    assertEquals(listOf(-2, -1, 0, 1, 2), (-2..2).filter { SongCarousel.shownOnce(it, 60) })
  }

  @Test fun theSignsPlacesToTapDoNotOverlapAndTheHandForFingerNumbersGoesRound() {
    val s = Studio()
    s.click(R.id.studioSongs)
    val places = getField<Map<View, android.graphics.RectF>>(s.deck, "places")
    val visible = places.filterKeys { it.visibility == View.VISIBLE }
    // An arrow at each end, the three ways to play the song between them, and under those All songs, Favorite,
    // Listen and Close. Hot Cross Buns is four bars, too short to practise in parts: there is no button for that.
    assertEquals(9, visible.size)
    assertEquals(setOf(s.deck.previous, s.deck.next, s.deck.all, s.deck.favorite, s.deck.listen, s.deck.close) + s.deck.paces, visible.keys)
    // The arrows are the outermost things on the console, one under each card at the side of the wheel.
    assertTrue(visible.all { (view, at) -> view === s.deck.previous || at.left > places.getValue(s.deck.previous).right - 1f || at.top > places.getValue(s.deck.previous).bottom })
    assertTrue(places.getValue(s.deck.next).right > SongDeck.W - 10f && places.getValue(s.deck.previous).left < 10f)
    assertEquals(listOf(View.VISIBLE, View.VISIBLE, View.GONE),
      listOf(s.deck.listen, s.deck.close, s.deck.part).map { it.visibility })
    fun apart(shown: Map<View, android.graphics.RectF>, maxW: Float = SongDeck.W, maxH: Float = SongDeck.H) {
      for ((view, at) in shown) {
        assertTrue(at.left >= 0f && at.top >= 0f && at.right <= maxW && at.bottom <= maxH)
        // Big enough to point at from above the keys: three centimetres wide at least and two high.
        assertTrue(view.contentDescription.toString(), at.width() >= 60f && at.height() >= 40f)
        for ((other, there) in shown) if (other !== view) assertFalse(android.graphics.RectF.intersects(at, there))
      }
    }
    apart(visible)
    // A song of eight bars or more has its parts, and a place to tap for them.
    s.deck.next.performClick()
    assertEquals(View.VISIBLE, s.deck.part.visibility)
    apart(places.filterKeys { it.visibility == View.VISIBLE })
    s.deck.previous.performClick()
    // Visual and playback options are immediately visible on the flanking wings without turning a page.
    assertFalse(s.where.adjustable)
    val leftPlaces = getField<Map<View, android.graphics.RectF>>(s.visuals, "places").filterKeys { it.visibility == View.VISIBLE }
    assertEquals(setOf(s.visuals.path, s.visuals.fingers), leftPlaces.keys)
    apart(leftPlaces, SongVisualsWing.W, SongVisualsWing.H)
    val rightPlaces = getField<Map<View, android.graphics.RectF>>(s.playWing, "places").filterKeys { it.visibility == View.VISIBLE }
    assertEquals(setOf(s.playWing.speed, s.playWing.repeatMode), rightPlaces.keys)
    apart(rightPlaces, SongPlayWing.W, SongPlayWing.H)
    // No finger numbers, then the right hand's, then the left's, and round again. It is remembered.
    assertEquals(SongHand.NONE, s.hand)
    assertEquals("Fingers: off", s.visuals.fingers.contentDescription.toString())
    s.visuals.fingers.performClick()
    assertEquals(SongHand.RIGHT, s.hand)
    assertEquals("Fingers: right hand", s.visuals.fingers.contentDescription.toString())
    s.visuals.fingers.performClick()
    assertEquals(SongHand.LEFT, s.hand)
    assertEquals("Fingers: left hand", s.visuals.fingers.contentDescription.toString())
    // Practice goes at three quarters of the song's tempo unless another share of it is chosen: the same for step by step.
    assertEquals("Practice speed: 75%", s.playWing.speed.contentDescription.toString())
    s.playWing.speed.performClick()
    assertEquals("Practice speed: 90%", s.playWing.speed.contentDescription.toString())
    assertEquals(listOf("Step by step" to "waits for each note", "Practice" to "90 BPM", "Full tempo" to "100 BPM"), s.paceLines)
    s.playWing.speed.performClick()
    assertEquals("Practice" to "50 BPM", s.paceLines[1])
    assertEquals(50, s.activity.getSharedPreferences("songs", 0).getInt("practiceSpeed", 0))
    repeat(2) { s.playWing.speed.performClick() }
    assertEquals("Practice" to "75 BPM", s.paceLines[1])
    assertEquals(listOf(View.VISIBLE, View.VISIBLE), listOf(s.deck.paces[0].visibility, s.visuals.fingers.visibility))
    s.play(SongPace.STEP)
    // E D C: the left hand has its little finger on C, so it starts on its third.
    assertEquals(3, s.picture.fingers.first())
    s.tap(s.stop)
    s.visuals.fingers.performClick()
    assertEquals(SongHand.NONE, s.hand)
    s.play(SongPace.STEP)
    assertTrue(s.picture.fingers.isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun theOldListOfSongsIsStillThereUnderALongPress() {
    val s = Studio()
    assertTrue(s.button.performLongClick())
    s.clock.idle()
    s.pick(compactSongs.indexOfFirst { it.title == "Ode to Joy" })
    val paces = ShadowDialog.getLatestDialog() as AlertDialog
    assertEquals(listOf(s.text(R.string.song_step), s.activity.getString(R.string.song_practice_tempo, 72), s.activity.getString(R.string.song_full_tempo, 96)),
      (0 until paces.listView.adapter.count).map { paces.listView.adapter.getItem(it).toString() })
    paces.findViewById<android.widget.RadioGroup>(R.id.songFingerHint)!!.findViewWithTag<View>(SongHand.RIGHT).performClick()
    s.pick(2)
    assertEquals("Ode to Joy" to 96, s.run.chart.title to s.run.bpm)
    assertEquals(SongHand.RIGHT, s.hand)
    assertFalse(s.wheel.open)
    // Stopped, it is at the front of the wheel like any other.
    s.tap(s.stop)
    assertEquals("Ode to Joy. Beethoven · 4 of ${compactSongs.size}", s.deck.contentDescription.toString())
    // With Songs open the long press does nothing of its own.
    assertFalse(s.button.performLongClick())
    s.controller.pause().stop().destroy()
  }

  @Test fun thePlainListDialogCyclesTheThreeNotePaths() {
    val s = Studio()
    assertTrue(s.button.performLongClick())
    s.clock.idle()
    s.pick(0)
    val paces = ShadowDialog.getLatestDialog() as AlertDialog
    val pathButton = paces.findViewById<android.widget.Button>(R.id.songNotePath)!!
    for (path in listOf("Straight", "Fan", "Swoop", "Straight", "Fan")) {
      assertEquals("Note path: $path", pathButton.text.toString())
      pathButton.performClick()
    }
    s.pick(2)
    assertTrue(DiagLog.shared().text().contains("the notes swooping in from the sides"))
    s.tap(s.stop)
    assertEquals("Swoop", s.visuals.path.contentDescription)
    s.controller.pause().stop().destroy()
  }

  @Test fun onADeviceThatCannotMakeTheWheelThePlainListStandsInForIt() {
    val s = Studio()
    setField(s.songs, "noWheel", true)
    // Songs, tapped, is the list.
    s.click(R.id.studioSongs)
    assertFalse(s.songs.active)
    s.pick(0)
    s.pick(0)
    assertTrue(s.songs.active)
    assertEquals("Hot Cross Buns", s.run.chart.title)
    assertTrue(s.run.waits)
    assertNull(getField<SongCarousel?>(s.songs, "wheel"))
    assertEquals(listOf(0, 2, 4), s.keys)
    // Stop has no wheel to go back to: the song is put away, as it was before there was a wheel.
    assertTrue(s.tap(s.stop))
    assertFalse(s.songs.active)
    assertNull(s.stage.parent)
    assertEquals(s.text(R.string.song_open), s.button.text.toString())
    // And so has Songs, when one is over.
    s.click(R.id.studioSongs)
    s.pick(0)
    s.pick(2)
    s.ready()
    s.playThrough()
    assertEquals("3 stars. Hot Cross Buns. 17/17 played · 17 in time · 17 in a row", s.readout.contentDescription.toString())
    assertTrue(s.tap(s.done))
    assertFalse(s.songs.active)
    s.controller.pause().stop().destroy()
  }

  @Test fun notesComeDownTheRoadAndAreScoredWhereTheyLandAtTheFarEndOfTheKeys() {
    val s = Studio()
    s.start("Ode to Joy", SongHand.RIGHT, SongPace.PRACTICE)
    val game = s.run
    assertEquals(72, game.bpm)
    assertFalse(game.waits)
    assertFalse(s.activity.studioHost().roundRunning())
    assertEquals("Ode to Joy. 0 of 30 played", s.readout.contentDescription.toString())
    assertEquals(4, s.count)
    assertSame(getField<GltfModelEntity>(s.studio, "piano"), s.stage.parent)
    // On the virtual piano the row of the black keys' notes is two centimetres short of the far end of its
    // keys, and the hit line before it, well in among the black keys.
    val where = s.where
    val gate = where.gate
    assertEquals(StudioKeys.PITCH / pitch, where.scale, .0001f)
    assertEquals(-StudioKeys.WHITE_HALF_LENGTH + .020f, s.stage.getPose().translation.z - (gate + SongPlacement.BLACK_BACK) * where.scale, .0001f)
    assertTrue(s.stage.getPose().translation.z - gate * where.scale < StudioKeys.BLACK_FRONT - .030f)
    assertEquals((StudioKeys.BLACK_TOP - StudioKeys.WHITE_TOP) / where.scale, where.blackUp, .0001f)
    // The fingers to play it with are on its notes: E E F G with the right hand.
    assertEquals(listOf(3, 3, 4, 5), s.picture.fingers.take(4))
    // A note is six beats on its way from the far shore. The count is of four, so the first is already two thirds
    // of the way out, and there is no note yet that is further off than the shore.
    val reach = s.picture.reach
    assertEquals(5000L, SongTraffic.travelMs(game))
    assertEquals(SongTraffic.State.NEXT, s.note(0)!!.state)
    assertEquals(reach * 4 / 6, s.note(0)!!.to, .002f)
    assertTrue(s.notes.all { it.to <= reach })
    assertEquals(listOf(4), s.lit)
    s.advanceTo(game.firstBeat - 400)
    assertEquals(reach * 400 / 5000, s.note(0)!!.to, .002f)
    assertEquals(SongTraffic.State.COMING, s.note(1)!!.state)
    s.advanceTo(game.firstBeat - 35)
    assertTrue(s.note(0)!!.to < .010f)

    s.activity.playStudioKey(1, -1) // The actual C-sharp, even though the melody uses only white keys.
    val slip = s.answers.single()
    assertEquals(1 to false, slip.semitone to slip.good)
    assertEquals(Look.CORAL, slip.hue)
    // The cross is seen on the black key that was played, in the black keys' own row behind the hit line.
    assertEquals(0f, s.beside(1, slip.x, slip.y), .0002f)
    assertTrue(slip.y > s.lane(0).up + .010f)
    assertEquals("Ode to Joy. 0 of 30 played", s.readout.contentDescription.toString())
    s.activity.playStudioKey(4, 2)
    // The correction and the slip both arrived before the next frame, and both are seen.
    assertEquals(listOf(1 to false, 4 to true), s.answers.map { it.semitone to it.good })
    val right = s.answers.last()
    assertTrue(right.fine)
    assertNull(right.word)
    assertEquals(s.lane(4).x to s.lane(4).up, right.x to right.y)
    assertEquals(SongTraffic.State.HELD, s.note(0)!!.state)
    assertEquals(1, game.matched)
    assertEquals("Ode to Joy. 1 of 30 played", s.readout.contentDescription.toString())

    // The next note is E again. It comes a fifth of a second late: it has landed, and is sliding down its key towards
    // the player. It is the right key: no cross, and it is not missed as well.
    assertEquals(listOf(4), s.lit)
    s.advanceTo(game.due[1] + 200)
    val late = s.note(1)!!
    assertEquals(SongTraffic.State.NEXT, late.state)
    assertTrue(late.to < -.010f && late.to >= -SongTraffic.SLIDE)
    s.activity.playStudioKey(4, 2)
    assertEquals(SongTraffic.State.HELD, s.note(1)!!.state)
    val behind = s.answers.last()
    assertTrue(behind.good)
    assertFalse(behind.fine)
    assertEquals("Late", behind.word)
    assertEquals("Ode to Joy. 2 of 30 played", s.readout.contentDescription.toString())
    // Then F, on the next key along.
    assertEquals(listOf(5), s.lit)
    // It is not played at all: it slides on down its key for as long as it could still be caught, and then it is missed.
    s.advanceTo(game.due[2] + game.reach - 20)
    assertEquals(SongTraffic.State.NEXT, s.note(2)!!.state)
    s.advanceTo(game.due[2] + game.reach + 40)
    assertEquals(SongTraffic.State.MISSED, s.note(2)!!.state)
    assertTrue(s.note(2)!!.strength < 1f)
    assertEquals(listOf(7), s.lit)
    s.advanceTo(game.due[2] + game.reach + 300)
    assertNull(s.note(2))

    s.advanceTo(game.end + 40)
    // Over: how it went, with the stars it was played for, and three things to tap at the keys.
    assertEquals("0 stars. Ode to Joy. 2/30 played · 1 in time · 1 wrong", s.readout.contentDescription.toString())
    assertEquals(s.text(R.string.song_over), s.status)
    // The card stands over the keys just beyond the hit line, where the eyes are when the last note has landed,
    // turned up to face them. What was read while playing has gone, and the road rolls up behind it.
    assertTrue(s.card.isEnabled())
    assertFalse(s.panel.isEnabled())
    near(Vector3(SongPlacement.MIDDLE * pitch * where.scale, where.blackUp * where.scale + SongRunway.RESULT_UP,
      -(gate * where.scale + SongRunway.RESULT_BACK)), s.card.getPose().translation)
    assertEquals(SongRunway.facing(false), s.card.getPose().rotation)
    assertSame(s.stage, s.card.parent)
    s.advanceTo(game.end + 440)
    assertEquals(0f, s.picture.rolled, 0f)
    assertTrue(s.notes.isEmpty())
    assertEquals(listOf("Again", "Hard part 72 BPM*", "Slower 57 BPM", "Songs"), s.offers)
    assertEquals(s.text(R.string.song_close), s.button.text.toString())
    assertEquals(2 to 1, s.songs.best(game.chart, SongPace.PRACTICE))
    assertNull(s.songs.best(game.chart, SongPace.FULL))
    // The place where Stop was is not one any more.
    s.tap(s.stop)
    assertSame(game, s.run)
    assertTrue(s.tap(s.again))
    assertNotSame(game, s.run)
    assertEquals(0, s.run.matched)
    assertEquals(72, s.run.bpm)
    assertFalse(s.card.isEnabled())
    assertTrue(s.panel.isEnabled())
    assertTrue(s.armed)
    s.click(R.id.btnStart)
    assertFalse(s.songs.active)
    assertNull(s.stage.parent)
    assertTrue(s.activity.studioHost().roundRunning())
    s.controller.pause().stop().destroy()
  }

  @Test fun allSongsPutsTheListUpInPlaceOfTheWheelAndASongChosenThereWaitsForAPace() {
    val s = Studio()
    s.click(R.id.studioSongs)
    val list = getField<PanelEntity>(s.wheel, "list")
    assertFalse(s.wheel.listing || list.isEnabled())
    // The list is in the room with the keys, where the wheel is, and not a window of the app somewhere else.
    s.deck.all.performClick()
    assertTrue(s.wheel.listing && list.isEnabled())
    assertNull(ShadowDialog.getLatestDialog())
    assertSame(s.stage, list.parent)
    assertFalse(s.sign.isEnabled() || s.panels.any { it.isEnabled() })
    assertTrue(s.songs.active && s.wheel.open)
    near(s.where.wheel + Vector3(0f, SongCarousel.INDEX_UP, SongCarousel.INDEX_FRONT), list.getPose().translation)
    val index = s.wheel.index
    assertEquals(compactSongs.size, index.grid.count)
    val elise = compactSongs.indexOf(s.song("Für Elise"))
    index.search.setText("fur elise")
    assertEquals(compactSongs.count { it.title.startsWith("Für Elise") }, index.grid.count)
    // Opening the library and tapping through to the row in the same gesture leaves it open.
    s.select(index, elise)
    assertTrue(s.wheel.listing)
    assertEquals(0, s.wheel.chosen)
    // Back puts the wheel up again as it was.
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    index.close.performClick()
    assertFalse(s.wheel.listing || list.isEnabled())
    assertTrue(s.sign.isEnabled())
    assertEquals(listOf(0, 1, 2, compactSongs.lastIndex - 1, compactSongs.lastIndex), s.visibleSongs())
    assertEquals(0, s.wheel.chosen)
    s.own()
    s.turnPage(s.deck.all)
    s.select(index, elise)
    // A second event from the same pinch can reach the console that the list just uncovered.
    s.deck.paces[SongPace.PRACTICE.ordinal].performClick()
    assertNull(getField<SongRun?>(s.songs, "run"))
    s.own()
    assertFalse(s.wheel.listing || list.isEnabled())
    assertTrue(s.sign.isEnabled())
    assertFalse(s.wheel.turning)
    assertTrue(DiagLog.shared().text().contains("Für Elise chosen from the list"))
    assertEquals(elise, s.wheel.chosen)
    assertTrue(s.wheel.open)
    assertNull(getField<SongRun?>(s.songs, "run"))
    s.play(SongPace.PRACTICE)
    assertEquals("Für Elise", s.run.chart.title)
    s.controller.pause().stop().destroy()
  }

  @Test fun aHeldNoteRunsOutAtItsKeyAndThreePathsLeadToTheSameKeys() {
    val s = Studio()
    s.choose("Hot Cross Buns", SongHand.NONE)
    assertEquals("Straight", s.visuals.path.contentDescription)
    s.play(SongPace.FULL)
    val run = s.run
    s.advanceTo(run.firstBeat - run.timeFor(2))
    assertTrue(s.lanes.all { it.straight })
    assertTrue(s.note(0)!!.to > .04f)
    s.advanceTo(run.firstBeat)
    s.activity.playStudioKey(4, 2)
    // The rest of the note is still to be seen, and runs out at the key for as long as it is to be held.
    val held = s.note(0)!!
    assertEquals(SongTraffic.State.HELD, held.state)
    assertEquals(0f, held.to, 0f)
    val end = held.end
    s.advanceTo(run.firstBeat + run.timeFor(1))
    assertTrue(s.note(0)!!.end > 0f && s.note(0)!!.end < end)
    s.advanceTo(run.ribbonEnd(0) + 20)
    assertNull(s.note(0))
    s.tap(s.stop)
    assertTrue(s.notes.isEmpty())

    // The button goes round the three ways the notes can come. Each ends on the same keys.
    val places = s.lanes.map { it.x }
    val far = s.picture.reach
    s.visuals.path.performClick()
    assertEquals("Fan", s.visuals.path.contentDescription)
    s.play(SongPace.FULL)
    assertTrue(DiagLog.shared().text().contains("the notes straight in from the sides"))
    for ((lane, x) in s.lanes.zip(places)) assertEquals(x, lane.at(lane.up), .0005f)
    assertTrue(s.lanes.first().at(far) < places.first() - .1f && s.lanes.last().at(far) > places.last() + .1f)
    s.tap(s.stop)
    // It is kept: with Songs closed and opened again the path is the one that was chosen.
    s.click(R.id.studioSongs)
    s.click(R.id.studioSongs)
    assertEquals("Fan", s.visuals.path.contentDescription)
    s.visuals.path.performClick()
    assertEquals("Swoop", s.visuals.path.contentDescription)
    s.play(SongPace.FULL)
    assertTrue(DiagLog.shared().text().contains("the notes swooping in from the sides"))
    for ((lane, x) in s.lanes.zip(places)) assertEquals(x, lane.at(far * SongLane.STRAIGHT / 2), .0005f)
    assertTrue(s.lanes.first().at(far) < places.first() - .1f && s.lanes.last().at(far) > places.last() + .1f)
    s.tap(s.stop)
    s.visuals.path.performClick()
    assertEquals("Straight", s.visuals.path.contentDescription)
    s.controller.pause().stop().destroy()
  }

  @Test fun reducedMotionSnapsTheWheelAndTheRoadAndKeepsNotesOnTime() {
    val s = Studio()
    withReducedMotion {
      s.click(R.id.studioSongs)
      s.deck.next.performClick()
      s.advanceTo(SystemClock.elapsedRealtime() + 20)
      assertFalse(s.wheel.turning)
      s.play(SongPace.FULL)
      s.advanceTo(SystemClock.elapsedRealtime() + 20)
      assertEquals(1f, s.picture.rolled, 0f)
      // The notes still move, for they tell the time.
      val game = s.run
      s.advanceTo(game.firstBeat - 1000)
      assertTrue(s.note(0)!!.to > .05f)
      s.advanceTo(game.firstBeat)
      assertEquals(0f, s.note(0)!!.to, .001f)
    }
    s.controller.pause().stop().destroy()
  }

  @Test fun theCountInOfASongThatWaitsIsOverOnceItsFirstNoteIsPlayed() {
    val s = Studio()
    s.start("Hot Cross Buns", SongHand.NONE, SongPace.STEP)
    val game = s.run
    val beat = game.firstBeat
    // Two beats of the count-in to go, the first note on its way, and its key is played already.
    s.advanceTo(beat - game.timeFor(3))
    assertEquals(2, s.count)
    assertEquals(listOf(4), s.lit)
    s.activity.playStudioKey(4, 2)
    assertEquals("Hot Cross Buns. 1 of 17 played", s.readout.contentDescription.toString())
    assertEquals(0, s.count)
    assertTrue(game.due[1] < beat)
    // Where the last beat of the count-in would have been, the road is on the next note and not counting.
    s.advanceTo(beat - game.timeFor(3) + 500)
    assertEquals(0, game.countdown(SystemClock.elapsedRealtime()))
    assertEquals(0, s.count)
    assertEquals(listOf(2), s.lit)
    s.advanceTo(beat - 20)
    assertTrue(game.waiting)
    assertEquals(0f, s.note(1)!!.to, .002f)
    s.controller.pause().stop().destroy()
  }

  @Test fun stepByStepWaitsAtEachNoteForItsKeyAndNothingIsMissed() {
    val s = Studio()
    s.start("Hot Cross Buns", SongHand.LEFT, SongPace.STEP)
    val game = s.run
    assertTrue(game.waits)
    assertEquals(75, game.bpm)
    assertEquals(s.text(R.string.song_instructions_step), s.status)
    // E D C: the left hand has its little finger on C, so it starts on its third.
    assertEquals(listOf(3, 4, 5), s.picture.fingers.take(3))
    val first = game.due[0]
    val second = game.due[1] - first
    // Four seconds after it was due the first note still lies where it landed, and the song has not moved on.
    s.advanceTo(first + 4000)
    assertEquals(0f, s.note(0)!!.to, .002f)
    assertTrue(game.due[0] >= first + 3980)
    assertEquals(second, game.due[1] - game.due[0])
    assertEquals(0, game.nextExpired)
    assertEquals(listOf(4), s.lit)
    assertEquals("Hot Cross Buns. 0 of 17 played", s.readout.contentDescription.toString())
    // Left alone for two minutes it still waits, but no longer holds the display on. The next key played holds it again.
    val display = s.button
    assertTrue(display.keepScreenOn)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.IDLE_MS)
    assertFalse(display.keepScreenOn)
    assertTrue(s.songs.active)
    assertEquals(0f, s.note(0)!!.to, .002f)
    // The wrong key gets its cross and the note goes on waiting.
    s.activity.playStudioKey(0, 0)
    assertTrue(display.keepScreenOn)
    assertEquals(0 to false, s.answers.single().let { it.semitone to it.good })
    assertEquals(listOf(4), s.lit)
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertTrue(s.answers.isEmpty())
    assertEquals(0f, s.note(0)!!.to, .002f)
    assertEquals(0, game.matched)
    // The right one, and the next note sets off from where it was.
    s.activity.playStudioKey(4, 2)
    assertEquals("Hot Cross Buns. 1 of 17 played", s.readout.contentDescription.toString())
    // Nothing is said of its time: it had to wait.
    assertEquals(listOf(null), s.answers.map { it.word })
    assertEquals(listOf(2), s.lit)
    val at = SystemClock.elapsedRealtime()
    assertTrue(game.due[1] - at in second - 20..second + 20)
    s.advanceTo(game.due[1] - 100)
    // On its way to D: not there yet.
    assertTrue(s.note(1)!!.to > .005f)

    // Every note found, however slowly: all of them played, none missed, and no best to beat in a song that waits.
    for ((i, note) in game.chart.notes.withIndex()) {
      if (game.hit(i)) continue
      s.advanceTo(game.due[i] + 700)
      assertTrue(s.notes.none { it.state == SongTraffic.State.MISSED })
      s.activity.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
    }
    assertEquals(17, game.matched)
    s.advanceTo(game.end + 40)
    // One star for getting through it. None of it was in time: each note had to wait.
    assertEquals("1 star. Hot Cross Buns. 17/17 played · 0 in time · 1 wrong · 17 in a row", s.readout.contentDescription.toString())
    assertNull(s.songs.best(game.chart, SongPace.STEP))
    assertEquals(1, s.songs.stars(game.chart, SongPace.STEP))
    // Songs, tapped above the keys, goes back to the wheel for another, with no trip to the panel.
    assertTrue(s.tap(s.done))
    s.clock.idle()
    assertTrue(s.songs.active && s.wheel.open)
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertFalse(s.panel.isEnabled())
    assertSame(s.stage, s.sign.parent)
    assertNotNull(s.stage.parent)
    assertEquals("Hot Cross Buns. Traditional · 1 of ${compactSongs.size}", s.deck.contentDescription.toString())
    assertEquals(s.text(R.string.song_close), s.button.text.toString())
    s.controller.pause().stop().destroy()
  }

  @Test fun theBestTimeThroughIsRememberedAndShownOnTheButtonThatPlaysAtThatPace() {
    val s = Studio()
    val chart = s.song("Hot Cross Buns")
    s.start(chart.title, SongHand.NONE, SongPace.FULL)
    assertEquals(100, s.run.bpm)
    // No finger numbers were asked for.
    assertTrue(s.picture.fingers.isEmpty())
    s.playThrough(skip = setOf(3, 4))
    // Nearly all of it, and in time: two stars. Three are for all of it.
    assertEquals("2 stars. Hot Cross Buns. 15/17 played · 15 in time · 12 in a row", s.readout.contentDescription.toString())
    assertEquals(15 to 15, s.songs.best(chart, SongPace.FULL))
    assertEquals(2, s.songs.stars(chart, SongPace.FULL))
    // Worse the second time: the best stands, with its stars, and nothing is made of it.
    s.tap(s.again)
    s.ready()
    s.playThrough(skip = setOf(0, 1, 2))
    assertEquals("1 star. Hot Cross Buns. 14/17 played · 14 in time · 14 in a row", s.readout.contentDescription.toString())
    assertEquals(15 to 15, s.songs.best(chart, SongPace.FULL))
    assertEquals(2, s.songs.stars(chart, SongPace.FULL))
    // Better the third.
    s.tap(s.again)
    s.ready()
    s.playThrough()
    assertEquals("3 stars. Best yet. 17/17 played · 17 in time · 17 in a row", s.readout.contentDescription.toString())
    assertEquals(17 to 17, s.songs.best(chart, SongPace.FULL))
    assertEquals(3, s.songs.stars(chart, SongPace.FULL))
    s.tap(s.done)
    s.clock.idle()
    assertEquals(listOf("Step by step" to "waits for each note", "Practice" to "75 BPM", "Full tempo" to "100 BPM · best 17/17"), s.paceLines)
    // The stars are on the button that was played at, and the most of them on the song's card.
    assertEquals(listOf(0, 0, 3), s.paceStars)
    assertEquals(3, s.cards.single { it.chosen }.stars)
    // The best is the song's own: the next one round has none.
    s.deck.next.performClick()
    assertEquals("Full tempo" to "104 BPM", s.paceLines[2])
    s.controller.pause().stop().destroy()
  }

  @Test fun aBestKeptBeforeThereWereStarsIsBeatenOnlyByABetterTimeThrough() {
    val s = Studio()
    val chart = s.song("Hot Cross Buns")
    val kept = s.activity.getSharedPreferences("songs", 0)
    // As an earlier version kept it: the notes played, and how many of them exactly on time. It kept no stars.
    kept.edit().putString("best/hot-cross-buns/FULL", "17/16").commit()
    fun through(late: Int? = null) {
      val game = s.run
      for ((i, note) in game.chart.notes.withIndex()) {
        s.advanceTo(game.due[i] + if (i == late) 100 else 0)
        s.activity.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
      }
      s.advanceTo(game.end + 40)
    }
    s.start(chart.title, SongHand.NONE, SongPace.FULL)
    assertEquals("Full tempo" to "100 BPM · best 17/17", s.paceLines[2])
    // Every note in time, and sixteen of them exactly on time, as before: the best is not beaten by being
    // counted another way, and the first stars there are for the song are not more than it had.
    through(late = 0)
    assertEquals(17 to 16, s.run.close to s.run.perfect)
    assertEquals("3 stars. Hot Cross Buns. 17/17 played · 17 in time · 17 in a row", s.readout.contentDescription.toString())
    assertEquals("17/16", kept.getString("best/hot-cross-buns/FULL", null))
    assertEquals(3, s.songs.stars(chart, SongPace.FULL))
    assertFalse(DiagLog.shared().text().contains("the best yet"))
    // One more exactly on time is better, and from then on the best counts notes in time.
    s.tap(s.again)
    s.ready()
    through()
    assertEquals("3 stars. Best yet. 17/17 played · 17 in time · 17 in a row", s.readout.contentDescription.toString())
    assertEquals("17/17/t", kept.getString("best/hot-cross-buns/FULL", null))
    assertEquals(17 to 17, s.songs.best(chart, SongPace.FULL))
    // Fewer notes than the best of an earlier version, and its first star: no best either.
    kept.edit().putString("best/mary-had-a-little-lamb/FULL", "26/20").commit()
    s.tap(s.next)
    s.ready()
    assertEquals("Mary Had a Little Lamb", s.run.chart.title)
    s.playThrough(skip = (0..7).toSet())
    assertEquals("1 star. Mary Had a Little Lamb. 18/26 played · 18 in time · 18 in a row", s.readout.contentDescription.toString())
    assertEquals(26 to 20, s.songs.best(s.run.chart, SongPace.FULL))
    s.controller.pause().stop().destroy()
  }

  @Test fun starsAndTheBestTimeThroughAreKeptForEachPracticeSpeed() {
    val s = Studio()
    val chart = s.song("Hot Cross Buns")
    val kept = s.activity.getSharedPreferences("songs", 0)
    s.start(chart.title, SongHand.NONE, SongPace.PRACTICE)
    assertEquals(75, s.run.bpm)
    s.playThrough()
    assertEquals("3 stars. Hot Cross Buns. 17/17 played · 17 in time · 17 in a row", s.readout.contentDescription.toString())
    s.tap(s.done)
    s.clock.idle()
    assertEquals("Practice" to "75 BPM · best 17/17", s.paceLines[1])
    assertEquals(listOf(0, 3, 0), s.paceStars)
    // Nine tenths of the tempo is another thing to have played it at: no stars there yet, and no best.
    s.playWing.speed.performClick()
    assertEquals(90, kept.getInt("practiceSpeed", 0))
    assertEquals("Practice" to "90 BPM", s.paceLines[1])
    assertEquals(listOf(0, 0, 0), s.paceStars)
    // The song's card has the most it has been played for at any speed.
    assertEquals(3, s.cards.single { it.chosen }.stars)
    s.play(SongPace.PRACTICE)
    assertEquals(90, s.run.bpm)
    s.playThrough(skip = setOf(3, 4))
    // The first time at this speed: there was nothing to beat.
    assertEquals("2 stars. Hot Cross Buns. 15/17 played · 15 in time · 12 in a row", s.readout.contentDescription.toString())
    assertEquals(15 to 15, s.songs.best(chart, SongPace.PRACTICE))
    assertEquals("15/15/t", kept.getString("best/hot-cross-buns/PRACTICE@90", null))
    assertEquals(2, kept.getInt("stars/hot-cross-buns/PRACTICE@90", -1))
    // What it was played for at three quarters is where it always was, and is there again at that speed.
    assertEquals("17/17/t", kept.getString("best/hot-cross-buns/PRACTICE", null))
    assertEquals(3, kept.getInt("stars/hot-cross-buns/PRACTICE", -1))
    s.tap(s.done)
    s.clock.idle()
    assertEquals(listOf(0, 2, 0), s.paceStars)
    repeat(3) { s.playWing.speed.performClick() }
    assertEquals(75, kept.getInt("practiceSpeed", 0))
    assertEquals("Practice" to "75 BPM · best 17/17", s.paceLines[1])
    assertEquals(listOf(0, 3, 0), s.paceStars)
    // Full tempo is one speed, whatever practice is set to.
    assertEquals(0, s.songs.stars(chart, SongPace.FULL))
    s.controller.pause().stop().destroy()
  }

  @Test fun aRealSongUsesItsCalibratedOctaveAndDeviceEventTimeAndRestoresTheGuide() {
    val s = Studio()
    val span = s.piano()
    val guide = s.guide
    s.click(R.id.studioSongs)
    assertTrue(s.songs.active && s.wheel.open)
    // The stage is where C was played, turned to the board: here the keys run away along -Z, and the
    // player sits at +X. The hit line is 80 mm further up the keys than the front edge, and the middle of
    // the wheel another 165 mm beyond that, over the back of the piano and 100 mm above the keys.
    assertEquals(.10f, s.stage.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.stage.getPose().translation.z, .0001f)
    assertEquals(-1f, (s.stage.getPose().rotation * Vector3.Right).z, .0001f)
    assertTrue(s.where.adjustable)
    assertEquals(.080f, s.where.gate, 0f)
    fun inRoom(at: Vector3) = s.stage.getPose().transformPoint(at)
    fun key(semitone: Int) = inRoom(s.where.top(s.where.base + semitone))
    assertEquals(.10f - .080f, key(0).x, .0005f)
    // Up among the black keys a C is the strip of it to the left of C sharp: four and a half millimetres
    // to the left of where the middle of its front is, which is where it was held.
    assertEquals(-.50f + .1934f * pitch, key(0).z, .0002f)
    // Every black key of the octave is outlined, and has a row of its own for its notes: C sharp and E flat, then
    // F sharp, A flat and B flat, each where a piano has it and not over the crack between its white keys.
    assertEquals(0 until 12, s.picture.outlined)
    for ((black, at) in listOf(1 to .4034f, 3 to 1.5966f, 6 to 3.3549f, 8 to 4.5f, 10 to 5.6451f)) {
      assertEquals(-.50f - at * pitch, key(black).z, .0001f)
      assertEquals(.10f - .080f - SongPlacement.BLACK_BACK, key(black).x, .0005f)
      assertNotNull(s.picture.corners(black))
    }
    // What is drawn for a key is seen on that key.
    for (lane in s.keys) assertEquals(0f, s.beside(lane), .0002f)
    assertEquals(.10f - .245f, inRoom(s.where.wheel).x, .0005f)
    // The wheel is over the middle of the keys lined up, whichever of them the song is played on.
    assertEquals(-.50f - 3.5f * pitch, inRoom(s.where.wheel).z, .0005f)
    // The board climbs a centimetre over its seven keys, and the wheel is over the middle of them.
    assertEquals(.802f + .100f + 3.5f * .01f / 7, inRoom(s.where.wheel).y, .0005f)
    near(s.where.wheel + SongCarousel.FRONT_AT, s.panels[0].getPose().translation)

    // On measured keys the left wing exposes Adjust right away for nudging the hit line and the lanes.
    val settings = s.activity.getSharedPreferences("songs", 0)
    assertEquals(View.VISIBLE, s.visuals.adjust.visibility)
    assertEquals(View.GONE, s.deck.further.visibility)
    assertFalse(s.deck.adjusting)
    s.turnPage(s.visuals.adjust)
    assertTrue(s.deck.adjusting)
    assertEquals(listOf(View.GONE, View.GONE, View.VISIBLE, View.VISIBLE, View.VISIBLE),
      listOf(s.deck.paces[0], s.deck.close, s.deck.further, s.deck.reset, s.deck.adjusted).map { it.visibility })
    assertEquals("Hit line 80 mm up the keys · moved 0 mm", s.adjustLine)
    // The page's places to tap are as large as the others, and apart.
    val nudging = getField<Map<View, android.graphics.RectF>>(s.deck, "places").filterKeys { it.visibility == View.VISIBLE }
    assertEquals(6, nudging.size)
    for ((view, at) in nudging) for ((other, there) in nudging) if (other !== view) assertFalse(android.graphics.RectF.intersects(at, there))
    // Five millimetres further up the keys at a tap: the landing places and the wheel go with the line.
    s.deck.further.performClick()
    assertEquals(.085f, s.where.gate, 0f)
    assertEquals(85, settings.getInt("gate", 0))
    assertEquals(.10f - .085f, key(0).x, .0005f)
    assertEquals(.10f - .085f - SongPlacement.BLACK_BACK, key(1).x, .0005f)
    assertEquals(.10f - .250f, inRoom(s.where.wheel).x, .0005f)
    for (lane in s.keys) assertEquals(0f, s.beside(lane), .0002f)
    near(s.where.wheel + SongCarousel.FRONT_AT, s.panels[0].getPose().translation)
    assertEquals("Hit line 85 mm up the keys · moved 0 mm", s.adjustLine)
    // Two millimetres along the keys at a tap, to the player's right: along the board, away from the low C.
    s.deck.right.performClick()
    assertEquals(2, settings.getInt("slide", 0))
    assertEquals(-.502f, s.stage.getPose().translation.z, .0001f)
    assertEquals(.10f, s.stage.getPose().translation.x, .0001f)
    assertEquals("Hit line 85 mm up the keys · moved 2 mm", s.adjustLine)
    // Neither goes further than could be meant: the line stays on the keys, and the lanes within a key of where they were measured.
    repeat(20) { s.deck.nearer.performClick() }
    assertEquals(.040f, s.where.gate, 0f)
    repeat(40) { s.deck.further.performClick() }
    assertEquals(.125f, s.where.gate, 0f)
    repeat(30) { s.deck.left.performClick() }
    assertEquals(-24, settings.getInt("slide", 0))
    assertEquals(-.476f, s.stage.getPose().translation.z, .0001f)
    // It is all remembered: closed and opened again, the line is where it was put.
    s.turnPage(s.deck.adjusted)
    assertFalse(s.deck.adjusting)
    assertEquals(View.VISIBLE, s.deck.paces[0].visibility)
    s.click(R.id.studioSongs)
    assertFalse(s.songs.active)
    s.click(R.id.studioSongs)
    assertEquals(.125f, s.where.gate, 0f)
    assertEquals(-.476f, s.stage.getPose().translation.z, .0001f)
    // One tap on Reset brings the hit line and sideways shift right back to alignment defaults.
    s.turnPage(s.visuals.adjust)
    s.deck.reset.performClick()
    s.turnPage(s.deck.adjusted)
    assertEquals(.080f, s.where.gate, 0f)
    assertEquals(0, settings.getInt("slide", 0))
    assertEquals(-.50f, s.stage.getPose().translation.z, .0001f)
    // Fresh manual alignment also clears any manual song adjustment automatically.
    s.turnPage(s.visuals.adjust)
    s.deck.further.performClick()
    s.deck.right.performClick()
    s.turnPage(s.deck.adjusted)
    assertEquals(.085f, s.where.gate, 0f)
    s.songs.resetAdjustment()
    assertEquals(.080f, s.where.gate, 0f)
    assertEquals(0, settings.getInt("slide", 0))
    // A key of the piano played at the wheel is nothing to the wheel, and nothing to a round.
    s.midi.onNoteOn(52, 90, "MIDI piano", SystemClock.elapsedRealtime())
    assertTrue(s.songs.active && s.wheel.open)
    assertTrue(s.answers.isEmpty())

    s.choose("Ah, vous dirai-je, maman", SongHand.NONE)
    s.play(SongPace.FULL)
    val game = s.run
    assertEquals(104, game.bpm)
    assertEquals(48, game.baseMidi)
    // The sign stands beside the road, clear of its edge, over the water behind the keys.
    val sign = s.panel.getPose().translation
    val roadside = s.picture.edgeAt(1f, SongRunway.SIGN_OUT)
    assertTrue(sign.x - SongRunway.SIGN_WIDTH / 2 > s.plane.point(roadside, SongRunway.SIGN_OUT).x)
    assertTrue(sign.z < -.080f - .20f && sign.y > s.where.blackUp * s.where.scale)
    // The outlines were for lining up: they are gone while a song is played.
    assertNull(s.picture.outlined)
    assertTrue(DiagLog.shared().text().contains("Ah, vous dirai-je, maman, 104 BPM, base MIDI 48, 42 notes, fingers none, hit line 80 mm up the keys"))
    assertEquals(.10f, s.stage.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.stage.getPose().translation.z, .0001f)
    val scene = getField<Session>(s.songs, "session").scene
    val perception = callInstanceMethod<Any>(scene.perceptionSpace, "getRtScenePose\$scenecore")
    val drawing = callInstanceMethod<Any>(scene.activitySpace, "getRtEntity")
    fun move(x: Float) = callInstanceMethod<Unit>(perception, "setActivitySpacePose",
      ClassParameter.from(Pose::class.java, Pose(Vector3(x, 0f, 0f))))
    move(.20f)
    assertSame(scene.activitySpace, s.stage.parent)
    callInstanceMethod<Unit>(drawing, "onOriginChanged")
    s.clock.idleFor(Duration.ofMillis(32))
    assertEquals(.30f, s.stage.getPose().translation.x, .0001f)
    move(.25f) // Some glasses update the reference space silently.
    s.advanceTo(game.firstBeat + 250)
    assertEquals(.35f, s.stage.getPose().translation.x, .0001f)
    assertSame(game, s.run)
    assertTrue(s.answers.isEmpty()) // A missed onset is not a wrong keypress.
    s.midi.onNoteOn(72, 90, "MIDI piano", game.firstBeat)
    assertTrue(s.answers.isEmpty()) // Outside the measured range. Never fold it down to C3.
    s.midi.onNoteOn(60, 90, "MIDI piano", game.firstBeat)
    val slip = s.answers.single()
    assertEquals(12 to false, slip.semitone to slip.good)
    // The C above, where the strip of it is: a fifth of a key to the left of its middle, flush on the white keys.
    near(Vector3(6.8066f * pitch, 6.8066f * s.where.risePerKey, -.080f), s.where.top(60), .0001f)
    assertEquals(0f, s.beside(12, slip.x, slip.y), .0002f)
    assertEquals(0, game.matched)
    // Red for a wrong key, and the colour of its hand for one in time.
    assertEquals(Look.CORAL, slip.hue)
    s.midi.onNoteOn(48, 90, "MIDI piano", game.firstBeat + 5)
    assertEquals(1, game.perfect)
    assertEquals(2, game.extra)
    val right = s.answers.last()
    assertTrue(right.good && right.fine)
    assertEquals(RoadView.hue(left = false, black = false), right.hue)
    // The road has answered them, and the effects of a round would lie over that.
    assertTrue(getField<List<Any>>(getField<Any>(guide, "effects"), "glyphs").none { getField<GltfModelEntity>(it, "entity").isEnabled() })
    // The playing finds the keys 8 mm along from where they were lined up: the lanes go with them, and the song goes on.
    val (lowC, highC) = span.ends
    val along = Vector3(.008f, 0f, 0f)
    org.robolectric.util.ReflectionHelpers.setField(guide, "span", KeyboardSpan.measure(GuidePoint(lowC.midi, lowC.tip + along), GuidePoint(highC.midi, highC.tip + along)))
    val was = s.stage.getPose().translation
    s.songs.keysMoved()
    assertEquals(was.x + .008f, s.stage.getPose().translation.x, .0005f)
    assertEquals(was.z, s.stage.getPose().translation.z, .0005f)
    assertSame(game, s.run)
    org.robolectric.util.ReflectionHelpers.setField(guide, "span", span)
    s.midi.onDevicesChanged(emptyList())
    assertFalse(s.songs.active)
    assertNull(s.stage.parent)
    assertSame(span, guide.songSpan())
    s.controller.pause().stop().destroy()
  }

  @Test fun aSongAgainstTheClockWaitsToBeStartedAndCountsInFromTheFirstKeyPlayed() {
    val s = Studio()
    s.choose("Ode to Joy", SongHand.RIGHT)
    s.play(SongPace.PRACTICE, ready = false)
    assertTrue(s.armed)
    val laid = s.run
    assertEquals(s.text(R.string.song_instructions_ready), s.status)
    assertEquals("Play any key to start", s.picture.waitingFor)
    assertEquals("Ode to Joy. 0 of 30 played", s.readout.contentDescription.toString())
    assertEquals(s.text(R.string.song_stop), s.button.text.toString())
    // Its road is laid out with the first notes on it, the finger to start with on the first of them, and the key
    // to start on lit. Nothing moves and nothing counts, for as long as the player takes to get there.
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertEquals(5, s.lanes.size)
    assertEquals(3, s.picture.fingers.first())
    assertEquals(listOf(4), s.lit)
    val there = s.places
    assertTrue(there.size > 1 && there.first().second > .1f)
    s.advanceTo(SystemClock.elapsedRealtime() + 8000)
    assertTrue(s.armed)
    assertSame(laid, s.run)
    assertEquals(there, s.places)
    assertEquals(0, s.count)
    assertTrue(s.button.keepScreenOn)
    // Any key, and the song counts in from then. That key is the signal and no note of the song, even
    // where it is the key the song begins on.
    s.activity.playStudioKey(4, 2)
    assertFalse(s.armed)
    val game = s.run
    assertNotSame(laid, game)
    assertEquals(SystemClock.elapsedRealtime(), game.started)
    assertEquals(72, game.bpm)
    assertEquals(0 to 0, game.matched to game.extra)
    assertTrue(s.answers.isEmpty())
    assertNull(s.picture.waitingFor)
    assertEquals(4, s.count)
    // The notes set off from where they lay.
    assertEquals(there, s.places)
    assertEquals(s.text(R.string.song_instructions), s.status)
    assertTrue(DiagLog.shared().text().contains("Ode to Joy counted in at a key played"))
    s.advanceTo(game.started + 450)
    assertTrue(s.note(0)!!.to < there.first().second - .01f)
    s.playThrough()
    assertEquals("3 stars. Ode to Joy. 30/30 played · 30 in time · 30 in a row", s.readout.contentDescription.toString())

    // Again waits in the same way. Left laid out with nobody at the keys, it lets the display rest, and
    // the Songs button puts it away.
    s.tap(s.again)
    assertTrue(s.armed)
    assertEquals("Play any key to start", s.picture.waitingFor)
    assertEquals("Ode to Joy. 0 of 30 played", s.readout.contentDescription.toString())
    assertTrue(s.button.keepScreenOn)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.IDLE_MS + 100)
    assertFalse(s.button.keepScreenOn)
    assertTrue(s.armed && s.songs.active)
    s.click(R.id.studioSongs)
    assertFalse(s.armed)
    assertTrue(s.wheel.open)
    assertNull(s.picture.waitingFor)
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertTrue(DiagLog.shared().text().contains("Ode to Joy put away before a key was played"))
    // A song that waits for each note needs no such start: it waits at its first note anyway.
    s.play(SongPace.STEP, ready = false)
    assertFalse(s.armed)
    assertNull(s.picture.waitingFor)
    assertTrue(s.count > 0)
    // On another path it is the same.
    s.tap(s.stop)
    s.visuals.path.performClick()
    s.play(SongPace.FULL, ready = false)
    assertTrue(s.armed)
    s.advanceTo(SystemClock.elapsedRealtime() + 50)
    assertEquals(listOf(4) to 0, s.lit to s.count)
    s.ready()
    s.advanceTo(s.run.started + 50)
    assertEquals(4, s.count)
    s.controller.pause().stop().destroy()
  }

  @Test fun aLateListenFrameSoundsOnlyTheCurrentChordForItsRemainingTime() {
    val s = Studio()
    s.choose("Ode to Joy (Two Hands)", SongHand.NONE)
    s.deck.listen.performClick()
    s.clock.idle()
    val game = s.run
    val requests = s.captureAudio()
    s.activity.playStudioKey(1, -1)
    assertTrue("Listen already supplies both hands", requests.pianoStrikes().isEmpty())

    // The first frame after the count-in lands 75 ms into beat three. Both
    // opening voices have ended, and two new notes are due together.
    val tick = 2 * game.chart.beatUnits
    val chord = game.chart.notes.filter { it.eighth == tick }
    assertEquals(2, chord.size)
    val now = game.firstBeat + game.timeFor(tick) + 75
    s.advanceTo(now)
    assertEquals(game.chart.notes.count { it.eighth <= tick }, game.matched)
    assertEquals(chord.map { game.strike(it, 75) }, requests.pianoStrikes())
    assertEquals(chord.map { it.semitone }, s.answers.map { it.semitone })
    requests.clear()
    s.advanceTo(now + 32)
    assertTrue(requests.pianoStrikes().isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun listeningPlaysTheSongByItselfAndLeavesItAtTheFrontOfTheWheel() {
    val s = Studio()
    s.choose("Mary Had a Little Lamb", SongHand.NONE)
    assertEquals("Listen to Mary Had a Little Lamb", s.deck.listen.contentDescription.toString())
    s.deck.listen.performClick()
    s.clock.idle()
    val game = s.run
    // At the pace of practice, with nothing to wait for: no hands are needed.
    assertFalse(s.armed || game.waits)
    assertEquals(78, game.bpm)
    assertEquals(s.text(R.string.song_instructions_listen), s.status)
    assertEquals("Mary Had a Little Lamb. Listening", s.readout.contentDescription.toString())
    assertEquals(listOf(4), s.lit)
    assertFalse(s.wheel.open)
    assertNull(s.songs.playing())
    // A key played along with it is neither right nor wrong.
    s.advanceTo(game.due[0] - 30)
    s.activity.playStudioKey(1, -1)
    s.activity.playStudioKey(4, 2)
    assertEquals(0 to 0, game.matched to game.extra)
    assertTrue(s.answers.isEmpty())
    assertEquals(SongTraffic.State.NEXT, s.note(0)!!.state)
    // Each note is played for the listener as it lands, and its key marked.
    s.advanceTo(game.due[0] + 10)
    assertEquals(1, game.matched)
    assertEquals(listOf(4 to true), s.answers.map { it.semitone to it.good })
    assertNull(s.answers.single().word)
    assertEquals(SongTraffic.State.HELD, s.note(0)!!.state)
    assertEquals(listOf(2), s.lit)
    s.advanceTo(game.due[1] + 10)
    assertEquals(2 to true, s.answers.last().let { it.semitone to it.good })
    // Heard through, it is back at the front of the wheel to be played, and nothing has been kept of the hearing.
    for (i in 2 until game.due.size) s.advanceTo(game.due[i] + 5)
    assertEquals(26 to 0, game.matched to game.extra)
    s.advanceTo(game.end + 40)
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertTrue(s.songs.active && s.wheel.open)
    assertEquals(1, s.wheel.chosen)
    assertNull(s.songs.best(game.chart, SongPace.PRACTICE))
    assertFalse(s.activity.getSharedPreferences("songs", 0).contains("stars/mary-had-a-little-lamb/PRACTICE"))
    assertTrue(DiagLog.shared().text().contains("Mary Had a Little Lamb, listening at 78 BPM"))
    assertTrue(DiagLog.shared().text().contains("Mary Had a Little Lamb heard through"))
    // Stop ends it sooner.
    s.deck.listen.performClick()
    s.clock.idle()
    s.advanceTo(s.run.firstBeat + 500)
    assertTrue(s.tap(s.stop))
    assertTrue(s.wheel.open)
    assertTrue(DiagLog.shared().text().contains("Mary Had a Little Lamb stopped while listening"))
    s.controller.pause().stop().destroy()
  }

  @Test fun aSongIsPractisedAPartAtATimeAndNextGoesOnThroughThePartsToTheWholeSong() {
    val s = Studio()
    val ode = s.song("Ode to Joy")
    val kept = s.activity.getSharedPreferences("songs", 0)
    s.choose(ode.title, SongHand.RIGHT)
    assertEquals("Whole song", s.deck.part.contentDescription.toString())
    assertEquals(5, s.lanes.size)
    // The parts go round at a tap: each of four bars, then the whole song again.
    s.deck.part.performClick()
    assertEquals("Part 1 of 2, bars 1–4", s.deck.part.contentDescription.toString())
    assertEquals("Ode to Joy. Part 1 of 2 · bars 1–4", s.deck.contentDescription.toString())
    // Nothing is kept of a part: no best and no stars on the buttons that play it.
    assertEquals(listOf(-1, -1, -1), s.paceStars)
    assertEquals("Practice" to "72 BPM", s.paceLines[1])
    s.deck.part.performClick()
    assertEquals("Part 2 of 2, bars 5–8", s.deck.part.contentDescription.toString())
    s.deck.part.performClick()
    assertEquals("Whole song", s.deck.part.contentDescription.toString())
    assertEquals("Ode to Joy. Beethoven · 4 of ${compactSongs.size}", s.deck.contentDescription.toString())
    assertEquals(listOf(0, 0, 0), s.paceStars)
    s.deck.part.performClick()
    s.play(SongPace.STEP)
    val first = s.run
    assertSame(ode.parts[0], first.chart)
    assertEquals(15, first.due.size)
    assertTrue(DiagLog.shared().text().contains("Ode to Joy, part 1 of 2, step by step"))
    s.playThrough()
    assertEquals("Part 1 of 2. 15/15 played · 15 in time · 15 in a row", s.readout.contentDescription.toString())
    assertEquals("Next part", s.next.contentDescription.toString())
    assertFalse(kept.contains("stars/ode-to-joy/STEP"))
    // On to the second part, at the same pace, with the finger its first note is played with.
    assertTrue(s.tap(s.next))
    val second = s.run
    assertSame(ode.parts[1], second.chart)
    assertTrue(second.waits)
    assertEquals(3, s.picture.fingers.first())
    s.playThrough()
    assertEquals("Part 2 of 2. 15/15 played · 15 in time · 15 in a row", s.readout.contentDescription.toString())
    // After the last part comes the whole song.
    assertEquals("Whole song", s.next.contentDescription.toString())
    s.tap(s.next)
    assertSame(ode, s.run.chart)
    s.tap(s.stop)
    assertEquals("Whole song", s.deck.part.contentDescription.toString())
    // A part stopped is still the part chosen at the wheel. It is that song's: another song comes round whole.
    s.deck.part.performClick()
    s.play(SongPace.STEP)
    s.tap(s.stop)
    assertEquals("Part 1 of 2, bars 1–4", s.deck.part.contentDescription.toString())
    s.deck.next.performClick()
    s.settle()
    assertEquals("Whole song", s.deck.part.contentDescription.toString())
    s.deck.previous.performClick()
    s.settle()
    assertEquals("Whole song", s.deck.part.contentDescription.toString())
    assertEquals(5, s.lanes.size)
    s.controller.pause().stop().destroy()
  }

  @Test fun nextGoesOnToTheNextSongAndAHandOnItsWayToOrFromTheKeysDoesNotTapThePanel() {
    val s = Studio()
    s.start("Hot Cross Buns", SongHand.NONE, SongPace.STEP)
    val game = s.run
    // The panel is at the front of the keys, where the hands are. The song has just been laid out, and the
    // hand that asked for it goes to the keys past where Stop is.
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.LAID_OUT_GUARD_MS - 100)
    s.stop.performClick()
    assertSame(game, s.run)
    assertFalse(s.wheel.open)
    assertTrue(DiagLog.shared().text().contains("Stop tapped 100 ms before the panel had been there long enough to be read: taken for a hand on its way and ignored"))
    s.advanceTo(maxOf(game.due[0], SystemClock.elapsedRealtime() + 100))
    s.activity.playStudioKey(4, 2)
    // A touch of Stop a fifth of a second after a key is the hand that played it, and the song goes on.
    s.advanceTo(SystemClock.elapsedRealtime() + 200)
    s.stop.performClick()
    assertSame(game, s.run)
    assertTrue(s.panel.isEnabled())
    assertTrue(DiagLog.shared().text().contains("Stop tapped 200 ms after a key was played: taken for the playing hand and ignored"))
    s.playThrough()
    assertEquals("3 stars. Hot Cross Buns. 17/17 played · 17 in time · 17 in a row", s.readout.contentDescription.toString())
    // The result goes up where Stop was as the hands are lifted from the last note, which may have been
    // held for seconds. What they touch on their way is no choice of what to do next.
    assertTrue(SystemClock.elapsedRealtime() - game.due.last() > SpatialSongs.TAP_GUARD_MS)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.RESULT_GUARD_MS - 100)
    s.again.performClick()
    s.next.performClick()
    s.done.performClick()
    assertSame(game, s.run)
    assertFalse(s.wheel.open)
    assertTrue(DiagLog.shared().text().contains("Again tapped 100 ms before the panel had been there long enough to be read: taken for a hand on its way and ignored"))
    // The same later, for a key still being played about with.
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.RESULT_GUARD_MS)
    s.activity.playStudioKey(0, 0)
    s.advanceTo(SystemClock.elapsedRealtime() + 100)
    s.again.performClick()
    s.next.performClick()
    s.done.performClick()
    assertSame(game, s.run)
    assertFalse(s.wheel.open)
    assertTrue(DiagLog.shared().text().contains("Again tapped 100 ms after a key was played: taken for the playing hand and ignored"))
    // A tap that is meant: Next is the next song round the wheel, at the pace this one was played at.
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.TAP_GUARD_MS)
    assertEquals("Next song", s.next.contentDescription.toString())
    assertTrue(s.next.performClick())
    assertEquals("Mary Had a Little Lamb", s.run.chart.title)
    assertTrue(s.run.waits)
    assertEquals(4, s.lanes.size)
    // And it is that song which is at the front of the wheel afterwards.
    s.tap(s.stop)
    assertEquals(1, s.wheel.chosen)
    // The just-played songs are neighbors on the wheel. Next at the result still follows the book.
    s.advanceTo(SystemClock.elapsedRealtime() + PanelTaps.GAP_MS)
    s.deck.next.performClick()
    assertSame(compactSongs.first(), compactSongs[s.wheel.chosen])
    s.pickFromList(compactSongs.lastIndex)
    s.settle()
    s.play(SongPace.STEP)
    val last = s.run
    assertSame(compactSongs.last(), last.chart)
    s.playThrough()
    s.tap(s.next)
    assertSame(compactSongs.first(), s.run.chart)
    s.controller.pause().stop().destroy()
  }

  @Test fun theSignDoesNotTakeTheSecondOfTwoTapsForWhatTheNewPageHasPutUnderIt() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.midi.onDevicesChanged(listOf("MIDI piano"))
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)),
      GuidePoint(60, Vector3(.10f, .81f, -.6645f)))!!
    setField(guide, "span", span)
    s.click(R.id.studioSongs)
    // Done on Adjust is where Close is on the page it goes back to. A tap that comes twice does not close Songs.
    s.turnPage(s.visuals.adjust)
    assertTrue(s.deck.adjusting)
    s.deck.adjusted.performClick()
    s.deck.close.performClick()
    assertFalse(s.deck.adjusting)
    assertTrue(s.songs.active)
    assertTrue(s.wheel.open)
    // Nor does opening Adjust immediately take a stray tap on Done.
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    s.visuals.adjust.performClick()
    s.deck.adjusted.performClick()
    assertTrue(s.deck.adjusting)
    // A moment later each is a tap of its own.
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    s.deck.adjusted.performClick()
    assertFalse(s.deck.adjusting)
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    s.deck.close.performClick()
    s.clock.idle()
    assertFalse(s.songs.active)
    s.controller.pause().stop().destroy()
  }

  @Test fun aDelayedTenthKeyReplacesTheMissAndCheersOnce() {
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.FULL)
    val run = s.run
    var cheers = 0
    s.songs.onMark = { _, _, cheered -> if (cheered) cheers++ }
    for (i in 0..9) {
      s.advanceTo(run.due[i] + if (i == 9) run.reach + 32 else 0)
      if (i == 9) assertTrue(run.nextExpired > i)
      s.songs.press(run.baseMidi + run.chart.notes[i].semitone, run.due[i])
    }
    assertTrue(s.answers.last().fine)
    assertEquals("Ode to Joy. 10 of 30 played. 10 in a row", s.readout.contentDescription.toString())
    assertEquals("10 in a row!", s.praise)
    s.advanceTo(run.due[10])
    assertEquals(1, cheers)
    s.controller.pause().stop().destroy()
  }

  @Test fun tenAndTwentyInARowAreCheeredAcrossARoadThatTurnsGold() {
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.FULL)
    val game = s.run
    val gold = mutableListOf<Int>()
    s.songs.onMark = { _, hue, cheered -> if (cheered) gold += hue }
    for (i in 0 until 20) {
      s.advanceTo(game.due[i])
      s.songs.press(game.baseMidi + game.chart.notes[i].semitone, game.due[i])
      // It is said once, and gone well before the next ten.
      assertEquals(when (i) { 9 -> "10 in a row!"; 19 -> "20 in a row!"; else -> if (i in 10..11) s.praise else "" }, s.praise)
      assertEquals(i >= 9, s.picture.heat > 0f)
    }
    assertEquals(listOf(Look.GOLD, Look.GOLD), gold)
    // A slip, and the gold goes out of it.
    s.songs.press(game.baseMidi + 6, SystemClock.elapsedRealtime())
    val hot = s.picture.heat
    s.advanceTo(SystemClock.elapsedRealtime() + 100)
    assertTrue(s.picture.heat < hot)
    s.controller.pause().stop().destroy()
  }

  @Test fun aSlipRestartsTheCountAndPraiseIsGoneEvenWhileTheSongWaits() = withReducedMotion {
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.STEP)
    val game = s.run
    s.advanceTo(game.firstBeat)
    for (i in 0 until 21) {
      if (i == 1) s.songs.press(game.baseMidi + 6, SystemClock.elapsedRealtime())
      s.songs.press(game.baseMidi + game.chart.notes[i].semitone, SystemClock.elapsedRealtime())
      if (i == 10) {
        assertEquals("10 in a row!", s.praise)
        assertEquals(1f, s.picture.heat, 0f)
        s.advanceTo(SystemClock.elapsedRealtime() + RoadView.BANNER_MS)
        assertFalse(s.picture.lively(SystemClock.elapsedRealtime()))
      }
      assertEquals(if (i == 20) "20 in a row!" else "", s.praise)
      s.advanceTo(SystemClock.elapsedRealtime() + 90)
    }
    s.songs.stop()
    assertEquals("", s.praise)
    s.controller.pause().stop().destroy()
  }

  @Test fun aRunOfRightKeysIsCountedOnTheSignAndCheeredAtEveryTenth() {
    val s = Studio()
    s.start("Mary Had a Little Lamb", SongHand.NONE, SongPace.FULL)
    val game = s.run
    fun play(i: Int, late: Long = 0) {
      s.advanceTo(game.due[i] + late)
      val note = game.chart.notes[i].semitone
      s.activity.playStudioKey(note, StudioKeys.whiteIndex(note))
    }
    for (i in 0 until 4) play(i)
    assertEquals("Mary Had a Little Lamb. 4 of 26 played", s.readout.contentDescription.toString())
    // Five in a row are worth a word.
    play(4)
    assertEquals("Mary Had a Little Lamb. 5 of 26 played. 5 in a row", s.readout.contentDescription.toString())
    // A wrong key ends the run.
    s.activity.playStudioKey(6, -1)
    assertEquals("Mary Had a Little Lamb. 5 of 26 played", s.readout.contentDescription.toString())
    // A tenth of a second late is slightly late: in time all the same, and the run goes on.
    for (i in 5 until 14) play(i, late = 110)
    assertEquals("Mary Had a Little Lamb. 14 of 26 played. 9 in a row", s.readout.contentDescription.toString())
    assertEquals("Late", s.answers.last().word)
    assertEquals("", s.praise)
    play(14)
    assertEquals("10 in a row!", s.praise)
    // Most of it was played late, if not by much: all of it counts as in time, and the player is told which way they lean.
    for (i in 15 until 26) play(i, late = 110)
    s.advanceTo(game.end + 40)
    assertEquals("3 stars. Mary Had a Little Lamb · mostly late. 26/26 played · 26 in time · 1 wrong · 21 in a row", s.readout.contentDescription.toString())
    // The log says which way the wrong key lay from the key that was wanted: the same way every time, and it is the marks that are off.
    assertTrue(DiagLog.shared().text().contains("26/26 played, 6 on time, 26 in time, 1 wrong keys (0 the next key down from the one wanted, 1 the next key up, 0 further off), longest run 21, 3 stars, typically 110 ms late"))
    s.controller.pause().stop().destroy()
  }

  @Test fun theSongLastPlayedIsAtTheFrontNextTimeAndItsStarsAreOnItsCardAndInTheList() {
    val before = Studio()
    before.start("Ode to Joy", SongHand.NONE, SongPace.FULL)
    before.playThrough()
    assertEquals(3, before.songs.stars(before.song("Ode to Joy"), SongPace.FULL))
    before.controller.pause().stop().destroy()
    val s = Studio()
    s.click(R.id.studioSongs)
    assertEquals(3, s.wheel.chosen)
    assertEquals("Ode to Joy. Beethoven · 4 of ${compactSongs.size}", s.deck.contentDescription.toString())
    assertEquals(listOf(0, 0, 3), s.paceStars)
    assertEquals(3, s.cards.single { it.chosen }.stars)
    assertTrue(s.cards.filter { !it.chosen }.all { it.stars == 0 })
    // The list of every song has them too, and marks the song that is at the front.
    s.turnPage(s.deck.all)
    val stars = getField<Function1<SongChart, Int>>(s.wheel.index, "stars")
    assertEquals(listOf(0, 0, 0, 3), compactSongs.take(4).map { stars(it) })
    assertEquals(3, getField<Int>(s.wheel.index, "selected"))
    s.controller.pause().stop().destroy()
  }

  @Test fun theKeyToPlayNextIsLitAsAWholeKeyAndAnotherOnePlayedIsRedBesideIt() {
    // The studio's own keys are lit as they are pressed. A picture over them would keep the pointer off them.
    val own = Studio()
    own.start("Mary Had a Little Lamb", SongHand.NONE, SongPace.STEP)
    assertNull(own.picture.corners(4))
    val ownBefore = own.picture.before
    own.controller.pause().stop().destroy()

    val s = Studio()
    s.piano()
    s.start("Mary Had a Little Lamb", SongHand.NONE, SongPace.STEP)
    s.advanceTo(SystemClock.elapsedRealtime() + 50)
    assertTrue(ownBefore < s.picture.before)
    // The song starts on E: the front of that white key is lit, in its own shape, where it is seen from the player's seat.
    assertEquals(listOf(4), s.lit)
    fun corners(key: Int) = s.picture.corners(key)!!.toList().chunked(2).map { (x, y) -> s.plane.point(x, y) }
    fun seen(at: Vector3, on: Vector3) = ((on - s.road.eye) cross (at - s.road.eye).toNormalized()).length
    val e = corners(4)
    assertEquals(4, e.size)
    val base = s.where.base
    assertEquals(0f, seen((e[0] + e[1]) / 2f, s.where.top(base + 4, 2f, -.008f)), .0003f)
    assertEquals(0f, seen((e[2] + e[3]) / 2f, s.where.top(base + 4, 2f, .036f)), .0003f)
    assertTrue((e[1] - e[0]).length in .015f.. .023f)
    // A black key is lit along its top, short of the place where its notes land.
    val sharp = corners(6)
    assertTrue((sharp[1] - sharp[0]).length < .011f)
    assertTrue((sharp[2] - sharp[1]).length > .030f)
    assertTrue(s.picture.corners(6)!![5] < s.plane.seen(s.where.top(base + 6), s.road.eye).second)
    // There are no keys beyond those that were measured.
    assertNull(s.picture.corners(s.where.midiRange.last + 1 - base))
    // The wrong key, F sharp: it is red beside the one still wanted.
    s.advanceTo(s.run.due[0])
    s.midi.onNoteOn(base + 6, 90, "MIDI piano", SystemClock.elapsedRealtime())
    assertEquals(listOf(6 to Look.CORAL), s.answers.map { it.semitone to it.hue })
    assertEquals(listOf(4), s.lit)
    // The right one is in its own colour, and the light for the next key moves on to D.
    s.midi.onNoteOn(base + 4, 90, "MIDI piano", SystemClock.elapsedRealtime())
    assertEquals(4 to RoadView.hue(s.lane(4)), s.answers.last().let { it.semitone to it.hue })
    assertEquals(listOf(2), s.lit)
    s.controller.pause().stop().destroy()
  }

  @Test fun notesComeStraightDownTheirOwnKeysUnlessThePlayerChoseAnotherWay() {
    val kept = RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0)
    val s = Studio()
    s.click(R.id.studioSongs)
    fun way() = callInstanceMethod<SongWay>(s.songs, "getWay")
    assertEquals(SongWay.AHEAD, way())
    // As it was kept up to v2.47: one switch between two paths, and later the name of a third and fourth.
    kept.edit().putBoolean("parallelLanes", true).putString("way", "SWOOP").commit()
    assertEquals(SongWay.AHEAD, way())
    kept.edit().putBoolean("parallelLanes", false).commit()
    assertEquals(SongWay.SWOOP, way())
    kept.edit().putString("way", "FAN").commit()
    assertEquals(SongWay.FAN, way())
    // The hub is gone. What came out of it came in to the keys from elsewhere, and still does.
    kept.edit().putString("way", "HUB").commit()
    assertEquals(SongWay.SWOOP, way())
    // Chosen anew, the old settings say nothing any more.
    s.visuals.path.performClick()
    assertEquals(SongWay.AHEAD, way())
    assertEquals("AHEAD", kept.getString("road", null))
    s.controller.pause().stop().destroy()
  }

  @Test fun stalePreFrontEdgeSongOffsetsAreClearedAutomatically() {
    val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0)
    prefs.edit().putInt("gate", 70).putInt("slide", 4).remove("gateCoord").commit()
    val s = Studio()
    s.click(R.id.studioSongs)
    assertFalse(prefs.contains("gate"))
    assertFalse(prefs.contains("slide"))
    assertEquals(2, prefs.getInt("gateCoord", 0))
    assertEquals(Math.round(SongPlacement.GATE * 1000), callInstanceMethod<Int>(s.songs, "getGate"))
    assertEquals(0, callInstanceMethod<Int>(s.songs, "getSlide"))
    s.controller.pause().stop().destroy()
  }

  @Test fun keysSettlingMidSongMoveTheRoadWithoutAbortingTheSong() {
    val songPrefs = RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0)
    for (way in SongWay.entries) {
      songPrefs.edit().putString("road", way.name).commit()
      val s = Studio()
      s.click(R.id.studioInstrument)
      s.midi.onDevicesChanged(listOf("MIDI piano"))
      val guide = getField<RealPianoGuide>(s.studio, "guide")
      val low = GuidePoint(48, Vector3(.10f, .80f, -.50f))
      val high = GuidePoint(60, Vector3(.10f, .81f, -.6645f))
      setField(guide, "span", KeyboardSpan.measure(low, high)!!)
      s.start("In the Hall of the Mountain King", SongHand.RIGHT, SongPace.PRACTICE)
      val game = s.run
      val ebIndex = game.chart.notes.indexOfFirst { it.semitone == 3 }
      assertTrue(ebIndex >= 2)
      for (i in 0..1) {
        s.advanceTo(game.due[i])
        s.midi.onNoteOn(game.baseMidi + game.chart.notes[i].semitone, 90, "MIDI piano", game.due[i])
      }
      val shift = Vector3(.008f, 0f, 0f)
      setField(guide, "span", KeyboardSpan.measure(GuidePoint(48, low.tip + shift), GuidePoint(60, high.tip + shift))!!)
      val was = s.stage.getPose().translation
      val notes = s.places
      s.songs.keysMoved()
      assertEquals(was.x + .008f, s.stage.getPose().translation.x, .0005f)
      assertEquals(notes, s.places)
      assertTrue(s.panel.isEnabled())
      assertSame(game, s.run)
      assertTrue(s.songs.active)
      for (i in 2..ebIndex) {
        s.advanceTo(game.due[i])
        s.midi.onNoteOn(game.baseMidi + game.chart.notes[i].semitone, 90, "MIDI piano", game.due[i])
      }
      assertTrue(game.matched > ebIndex)
      s.controller.pause().stop().destroy()
    }
  }

  @Test fun quickCorrectionsKeepBothAnswersAndOnlyOneVerdictPerKey() = withReducedMotion {
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.STEP)
    val view = s.view
    val at = s.run.firstBeat
    s.advanceTo(at)
    fun said() = s.answers.map { it.semitone to it.good }
    assertEquals(Look.CORAL, view.feedback(62, false, at))
    assertEquals(RoadView.hue(s.lane(4)), view.feedback(64, true, at))
    assertNull("no such key", view.feedback(1, false, at))
    assertEquals(listOf(2 to false, 4 to true), said())
    view.feedback(64, false, at)
    assertEquals(listOf(2 to false, 4 to false), said())
    view.feedback(64, true, at)
    assertEquals(listOf(2 to false, 4 to true), said())
    // Two keys drummed on leave two answers, and the right one is still there.
    repeat(12) { view.feedback(if (it % 2 == 0) 61 else 62, false, at) }
    assertEquals(listOf(4 to true, 1 to false, 2 to false), said())
    s.advanceTo(at + RoadView.HIT_MS)
    assertTrue(said().isEmpty())
    assertFalse(s.picture.lively(SystemClock.elapsedRealtime()))
    view.feedback(64, true, SystemClock.elapsedRealtime())
    view.hide()
    assertTrue(said().isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun aFinishWithThreeStarsIsToldOfAndPhrasesPlayedCleanlySweepTheRoad() {
    val s = Studio()
    val finished = mutableListOf<Int>()
    val rows = mutableListOf<Int>()
    s.songs.onFinishStars = { finished += it }
    s.songs.onStreak = { rows += it }
    s.start("Hot Cross Buns", SongHand.NONE, SongPace.FULL)
    val game = s.run
    val swept = mutableSetOf<Long>()
    for ((i, note) in game.chart.notes.withIndex()) {
      s.advanceTo(game.due[i])
      s.activity.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
      getField<Long>(s.picture, "sweptAt").let { if (it > 0) swept += it }
    }
    // A light runs out over the road at the end of each phrase that was played without a slip.
    assertTrue("$swept", swept.size in 1..4)
    s.advanceTo(game.end + 40)
    assertEquals(listOf(3), finished)
    assertEquals("the streak is told of key by key", (1..game.due.size).toList(), rows)
    // The card at the keys and the songs' own cards can be drawn as they are now.
    val bmp = android.graphics.Bitmap.createBitmap(640, 260, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    s.readout.measure(
      View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
      View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
    s.readout.layout(0, 0, 640, 200)
    s.readout.draw(canvas)
    val card = s.cards.first()
    card.measure(
      View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
      View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY))
    card.layout(0, 0, 360, 240)
    card.draw(canvas)
    bmp.recycle()
    s.controller.pause().stop().destroy()
  }

  @Test fun virtualEliseUsesTheWrittenDynamicsAndLengthsThroughTheFirstPartnerEntry() {
    val s = Studio()
    s.choose("Für Elise (Two Hands)", SongHand.RIGHT)
    s.playWing.player.performClick()
    s.play(SongPace.STEP)
    val game = s.run
    assertEquals(NoteHand.RIGHT, game.chart.player)
    val requests = s.captureAudio()
    val entry = game.chart.accompaniment.first()
    val opening = game.chart.notes.takeWhile { it.eighth <= entry.eighth }
    assertTrue(opening.any { KeyShape.isBlack(it.semitone) })
    assertEquals(entry.eighth, opening.last().eighth)
    for ((index, note) in opening.withIndex()) {
      s.advanceTo(game.due[index])
      assertTrue("the partner waits for the shared onset", requests.pianoStrikes().isEmpty())
      s.activity.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
      val group = if (note.eighth == entry.eighth) listOf(note, entry) else listOf(note)
      assertEquals(group.map { game.strike(it) }.sortedBy { it.midi }, requests.pianoStrikes().sortedBy { it.midi })
      requests.clear()
    }
    assertEquals(opening.size, game.matched)
    // A wrong key must not reuse the last successful strike or its score duration.
    val wrong = (0..23).first { it !in game.chart.lanes }
    s.activity.playStudioKey(wrong, StudioKeys.whiteIndex(wrong))
    assertEquals(listOf(PianoStrike(60 + wrong, Synth.DEFAULT_VELOCITY, Synth.ALONE)), requests.pianoStrikes())
    assertEquals(1, game.extra)
    s.controller.pause().stop().destroy()
  }

  @Test fun timedPartnerStartsAfterTheSilentReadyTapAndUsesOnlyTheRemainingDuration() {
    val s = Studio()
    s.choose("Ode to Joy (Two Hands)", SongHand.RIGHT)
    s.playWing.player.performClick()
    s.play(SongPace.FULL, ready = false)
    val requests = s.captureAudio()
    assertTrue(s.armed)
    s.activity.playStudioKey(0, 0)
    assertFalse(s.armed)
    assertTrue(requests.pianoStrikes().isEmpty())
    val game = s.run
    val partner = game.chart.accompaniment.first()
    val now = game.firstBeat + 80
    s.advanceTo(now)
    val own = game.baseMidi + game.chart.notes.first().semitone
    s.midi.onNoteOn(own, 111, "Speaker Piano", now)
    assertEquals(1, game.matched)
    assertEquals("MIDI monitoring is off, so only the partner sounds",
      listOf(game.strike(partner, 80)), requests.pianoStrikes())
    s.controller.pause().stop().destroy()
  }

  @Test fun accompanimentScoresOnlyMyHandAndListenStillUsesBoth() {
    val s = Studio()
    val title = "Ode to Joy (Two Hands)"
    s.choose(title, SongHand.RIGHT)
    assertEquals(View.VISIBLE, s.playWing.player.visibility)
    s.playWing.player.performClick()
    assertEquals("You play Right hand", s.playWing.player.contentDescription)
    s.play(SongPace.FULL)
    val game = s.run
    assertEquals(NoteHand.RIGHT, game.chart.player)
    assertTrue(game.chart.notes.all { it.hand == NoteHand.RIGHT })
    for (i in game.due.indices) {
      s.advanceTo(game.due[i])
      s.songs.press(game.baseMidi + game.chart.notes[i].semitone, game.due[i])
    }
    s.advanceTo(game.end + 40)
    assertEquals(game.due.size, game.matched)
    assertEquals(3, s.songs.stars(game.chart, SongPace.FULL))
    assertEquals(0, s.songs.stars(s.song(title), SongPace.FULL))
    assertTrue(s.tap(s.again))
    assertEquals(NoteHand.RIGHT, s.run.chart.player)
    s.songs.open()
    s.settle()
    s.deck.listen.performClick()
    assertSame(s.song(title), s.run.chart)
    assertTrue(s.run.chart.accompaniment.isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun howHardAKeyIsPlayedIsSeenAndChangesNothingAboutTheVerdict() {
    val s = Studio()
    s.start("Ode to Joy (Two Hands)", SongHand.NONE, SongPace.FULL)
    val game = s.run
    val now = game.firstBeat
    s.advanceTo(now)
    s.midi.onNoteOn(game.baseMidi, 10, "MIDI piano", now)
    s.midi.onNoteOn(game.baseMidi + 16, 127, "MIDI piano", now)
    assertEquals(2, game.perfect)
    val (soft, loud) = s.answers
    assertTrue(soft.fine && loud.fine)
    assertEquals(10 / 127f, soft.force, 0f)
    assertEquals(1f, loud.force, 0f)
    // More than there can be is as hard as there is, and a keyboard that does not say is taken to be played as most are.
    s.songs.press(game.baseMidi + 1, now, 999)
    assertEquals(1f, s.answers.last().force, 0f)
    s.songs.press(game.baseMidi + 3, now)
    assertTrue(s.answers.last().force in .4f.. .8f)
    s.songs.stop()
    assertTrue(DiagLog.shared().text().contains("MIDI velocity 10..127"))
    s.controller.pause().stop().destroy()
  }

  @Test fun eachHandIsAnsweredInItsOwnColourAndToldOfItsOwnTiming() {
    val s = Studio()
    s.start("Ode to Joy (Two Hands)", SongHand.NONE, SongPace.FULL)
    val game = s.run
    val now = game.firstBeat
    s.advanceTo(now)
    s.songs.press(game.baseMidi, now)
    s.songs.press(game.baseMidi + 16, now - 100)
    val (left, right) = s.answers
    assertEquals(RoadView.hue(left = true, black = false), left.hue)
    assertEquals(true to null, left.fine to left.word)
    assertEquals(RoadView.hue(left = false, black = false), right.hue)
    assertEquals(false to "Early", right.fine to right.word)
    // Each note is held for as long as it is long: the left hand's outlasts the right hand's.
    fun held() = s.notes.filter { it.state == SongTraffic.State.HELD }.associate { it.semitone to it.end }
    val at = held()
    assertEquals(setOf(0, 16), at.keys)
    s.advanceTo(now + game.timeFor(3))
    assertEquals(setOf(0), held().keys)
    assertTrue(held().getValue(0) < at.getValue(0))
    s.view.hide()
    assertTrue(s.answers.isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun twoHandSongsColourLanesByHandAndLightBothHandsOnChords() {
    val s = Studio()
    s.choose("Ode to Joy (Two Hands)", SongHand.RIGHT)
    assertTrue(s.deck.contentDescription.toString().contains("Two hands"))
    val (left, right) = s.lanes.partition { it.left }
    assertEquals(listOf(0, 4, 5, 7), left.map { it.semitone })
    assertEquals(listOf(12, 14, 16, 17, 19), right.map { it.semitone })
    assertNotEquals(RoadView.hue(left[0]), RoadView.hue(right[0]))

    // Play Step by step: both hands light simultaneously on the opening chord (LH C4 + RH E5 on virtual board).
    s.play(SongPace.STEP)
    val game = s.run
    assertTrue(game.chart.twoHands)
    assertEquals(s.text(R.string.song_instructions_two_hands_step), s.status)
    s.advanceTo(game.firstBeat + 500)
    assertTrue(game.waiting)
    assertEquals(setOf(0, 16), s.lit.toSet())
    assertEquals(setOf(0, 16), s.notes.filter { it.state == SongTraffic.State.NEXT }.map { it.semitone }.toSet())
    // The left hand starts with its little finger, and the right with its middle one.
    assertEquals(listOf(5, 3), s.picture.fingers.take(2))

    // The right hand first: its key is answered, and the left hand's is still lit while the song waits on.
    s.activity.playStudioKey(16, StudioKeys.whiteIndex(16))
    assertEquals(listOf(16 to true), s.answers.map { it.semitone to it.good })
    assertEquals(listOf(0), s.lit)
    assertTrue(game.waiting)
    // The left hand next: its answer is seen beside the other, and the song goes on.
    s.activity.playStudioKey(0, StudioKeys.whiteIndex(0))
    assertEquals(listOf(16 to true, 0 to true), s.answers.map { it.semitone to it.good })
    assertFalse(game.waiting)

    // Finish the song cleanly and confirm 3 stars.
    s.playThrough()
    assertTrue(s.readout.contentDescription.toString().startsWith("3 stars"))
    assertEquals(3, s.songs.stars(game.chart, SongPace.STEP))

    // Return to the wheel and to a song of a single line: it has its three keys, and none in the left hand's colour.
    assertTrue(s.tap(s.done))
    s.choose("Hot Cross Buns", SongHand.NONE)
    assertEquals(listOf(0, 2, 4), s.keys)
    assertTrue(s.lanes.none { it.left })
    s.controller.pause().stop().destroy()
  }

  @Test fun twoHandSongOnMeasuredPianoSpansBothOctavesAndColoursBlackKeysByHand() {
    val s = Studio()
    s.piano(high = GuidePoint(72, Vector3(.10f, .82f, -.829f)))
    s.click(R.id.studioSongs)
    s.choose("Greensleeves (Two Hands)", SongHand.RIGHT)
    // Measured 2-octave span places left hand at C3 (48) and right hand at C4 (60), outlining all 10 black keys.
    assertEquals(48, s.where.base)
    assertEquals(0 until 24, s.picture.outlined)
    for (key in 0 until 24) assertEquals(0f, seenBeside(s, key), .0002f)
    // Greensleeves (Two Hands) has Bb in the left hand and C# + Bb in the right hand, each in a colour of its own.
    val blacks = s.lanes.filter { it.black }
    assertEquals(listOf(10 to true, 13 to false, 22 to false), blacks.map { it.semitone to it.left })
    assertEquals(4, s.lanes.map { RoadView.hue(it) }.toSet().size)

    // Listen mode sounds simultaneous two-hand notes together and returns cleanly to the wheel.
    s.deck.listen.performClick()
    s.clock.idle()
    val game = s.run
    assertEquals(48, game.baseMidi)
    // The road lies in the middle of the keys of both hands. The last is a black one, and what is seen on top of it
    // from the middle is drawn a few millimetres further out.
    assertEquals(s.lanes.first().x, -s.lanes.last().x, .005f)
    for (i in game.due.indices) s.advanceTo(game.due[i] + 5)
    assertEquals(game.due.size, game.matched)
    s.advanceTo(game.end + 40)
    assertTrue(s.wheel.open)
    // Switching back to a single-line song restores 5 black-key outlines and single-octave placement.
    s.choose("Ode to Joy", SongHand.RIGHT)
    assertEquals(60, s.where.base)
    assertEquals(0 until 12, s.picture.outlined)
    s.controller.pause().stop().destroy()
  }

  @Test fun twoHandSongsAreSearchableAndTaggedInBrowser() {
    val s = Studio()
    s.click(R.id.studioSongs)
    s.turnPage(s.deck.all)
    val index = s.wheel.index
    index.search.setText("two hands")
    assertEquals(compactSongs.count { it.twoHands }, index.grid.count)
    val rowView = index.grid.adapter.getView(0, null, index.grid)
    assertTrue(rowView.contentDescription.toString().contains("Two hands"))
    s.controller.pause().stop().destroy()
  }

  @Test fun whatIsDrawnIsSeenOnTheKeysThoughTheRoadLiesOverTheWater() {
    // The studio's own keys are drawn. The road lies over the tops of the black ones, for what lies lower would be inside them.
    val virtual = Studio()
    virtual.start("Für Elise", SongHand.NONE, SongPace.STEP)
    assertFalse(virtual.where.adjustable)
    assertTrue(virtual.plane.point(0f, 0f).y > virtual.where.blackUp * virtual.where.scale)
    for (key in virtual.keys) assertEquals(0f, virtual.beside(key), .0002f)
    virtual.controller.pause().stop().destroy()

    // Measured keys, a little smaller than most. White keys were measured where they are, with the stage 2 mm
    // (scaled) above them, and black ones stand twelve millimetres higher, whatever the size of the keys.
    val s = Studio()
    val scale = .80f
    s.piano(GuidePoint(48, Vector3(.10f, .80f, -.50f)), GuidePoint(60, Vector3(.10f + 7 * pitch * scale, .80f, -.50f)))
    s.start("Für Elise", SongHand.RIGHT, SongPace.STEP)
    s.advanceTo(s.run.firstBeat + 500)
    assertTrue(s.where.adjustable)
    assertEquals(scale, s.where.scale, 1e-4f)
    assertEquals(.80f + SongPlacement.PHYSICAL_ORIGIN_UP * scale, s.stage.getPose().translation.y, 1e-5f)
    val base = s.where.base
    assertEquals(0f, s.where.top(base + 4).y, 1e-5f)
    assertEquals(.012f, s.where.top(base + 3).y, 1e-5f)
    // The road is just clear of the water. That is level with the tops of the white keys, or nearly, and under the black ones.
    val line = s.where.gate * scale
    assertEquals(WaterLevel.at(line) + SongRoad.CLEAR - SongPlacement.PHYSICAL_ORIGIN_UP * scale, s.plane.point(0f, 0f).y, 1e-5f)
    assertTrue(s.plane.point(0f, 0f).y in -.002f.. .012f)
    for (key in s.keys) assertEquals(0f, s.beside(key), .0002f)
    // It rises with the water, so the two never meet.
    for (out in listOf(.1f, .4f, .7f)) {
      val at = s.plane.point(0f, out)
      assertEquals(SongRoad.CLEAR, at.y + SongPlacement.PHYSICAL_ORIGIN_UP * scale - WaterLevel.at(-at.z), .0002f)
    }
    s.controller.pause().stop().destroy()
  }

  @Test fun carouselFavoriteToggleAndBrowserFiltersStayInSyncAndPersist() {
    val s = Studio()
    s.click(R.id.studioSongs)
    assertEquals("Add Hot Cross Buns to favorites", s.deck.favorite.contentDescription.toString())
    assertFalse(s.cards.single { it.chosen }.favorite)

    // Pinning from the carousel deck lights the star on the deck and front card and logs cleanly.
    s.deck.favorite.performClick()
    assertEquals("Remove Hot Cross Buns from favorites", s.deck.favorite.contentDescription.toString())
    assertTrue(s.cards.single { it.chosen }.favorite)
    assertTrue(DiagLog.shared().text().contains("Hot Cross Buns added to favorites"))

    // Verify custom canvas drawing for both favorited SongCard and SongDeck execute without error.
    val bmp = android.graphics.Bitmap.createBitmap(640, 200, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val exact = View.MeasureSpec.EXACTLY
    s.deck.measure(View.MeasureSpec.makeMeasureSpec(560, exact), View.MeasureSpec.makeMeasureSpec(132, exact))
    s.deck.layout(0, 0, 560, 132)
    s.deck.draw(canvas)
    val frontCard = s.cards.single { it.chosen }
    frontCard.measure(View.MeasureSpec.makeMeasureSpec(300, exact), View.MeasureSpec.makeMeasureSpec(132, exact))
    frontCard.layout(0, 0, 300, 132)
    frontCard.draw(canvas)
    bmp.recycle()

    // Open All songs: Favorites chip lists the pinned piece, Two hands filters cleanly, and row star does not close the list.
    s.own()
    s.turnPage(s.deck.all)
    val index = s.wheel.index
    index.categories.getValue(SongCategory.FAVORITES).performClick()
    assertEquals(1, index.grid.count)
    assertEquals("hot-cross-buns", (index.grid.getItemAtPosition(0) as SongChart).id)

    index.categories.getValue(SongCategory.TWO_HANDS).performClick()
    assertEquals(compactSongs.count { it.twoHands }, index.grid.count)
    val odeTwoHandsIdx = compactSongs.indexOfFirst { it.id == "ode-to-joy-two-hands" }
    val odeRow = (0 until index.grid.count).first { (index.grid.getItemAtPosition(it) as SongChart).id == "ode-to-joy-two-hands" }
    val rowView = index.grid.adapter.getView(odeRow, null, index.grid)
    rowView.findViewById<View>(R.id.songFavorite).performClick()
    assertTrue("starring inside All songs keeps the browser open", s.wheel.listing)
    assertTrue(DiagLog.shared().text().contains("Ode to Joy (Two Hands) added to favorites"))

    // Picking a filtered song brings it to the front of the wheel with its favorite star synced.
    s.select(index, odeTwoHandsIdx)
    s.clock.idle()
    s.own()
    assertFalse(s.wheel.listing)
    assertEquals(odeTwoHandsIdx, s.wheel.chosen)
    assertEquals("Remove Ode to Joy (Two Hands) from favorites", s.deck.favorite.contentDescription.toString())
    assertTrue(s.cards.single { it.chosen }.favorite)
    assertTrue(DiagLog.shared().text().contains("Ode to Joy (Two Hands) chosen from the list (two_hands)"))
    s.controller.pause().stop().destroy()

    // Reopening the studio preserves pinned favorites across restarts and allows unpinning from the deck.
    val reopened = Studio()
    reopened.click(R.id.studioSongs)
    assertEquals("Remove Hot Cross Buns from favorites", reopened.deck.favorite.contentDescription.toString())
    assertTrue(reopened.cards.single { it.chosen }.favorite)
    reopened.deck.favorite.performClick()
    assertEquals("Add Hot Cross Buns to favorites", reopened.deck.favorite.contentDescription.toString())
    assertFalse(reopened.cards.single { it.chosen }.favorite)
    assertTrue(DiagLog.shared().text().contains("Hot Cross Buns removed from favorites"))

    reopened.own()
    reopened.turnPage(reopened.deck.all)
    reopened.wheel.index.categories.getValue(SongCategory.FAVORITES).performClick()
    assertEquals(1, reopened.wheel.index.grid.count)
    assertEquals("ode-to-joy-two-hands", (reopened.wheel.index.grid.getItemAtPosition(0) as SongChart).id)
    reopened.controller.pause().stop().destroy()
  }

  @Test fun chordedTwoHandAndTwoOctaveSingleLineLightKeysAndPlaceAcrossBothOctaves() {
    val s = Studio()
    s.piano(GuidePoint(48, Vector3(0f, .80f, -.50f)), GuidePoint(72, Vector3(14 * pitch, .80f, -.50f)))

    // 1) Two-octave single-line melody (16th-note Rondo alla turca) opens on the full 24-key span with 10 black outlines.
    s.choose("Rondo alla turca (Two Octaves)", SongHand.RIGHT)
    assertEquals(48, s.where.base)
    assertEquals(0 until 24, s.picture.outlined)
    s.play(SongPace.STEP)
    assertTrue(s.run.chart.twoOctaves && !s.run.chart.twoHands)
    val firstMidi = s.run.baseMidi + s.run.chart.notes[0].semitone
    s.advanceTo(s.run.firstBeat + 20)
    s.midi.onNoteOn(firstMidi, 90, "MIDI piano")
    assertEquals(1, s.run.matched)

    // 2) Chorded two-hand song (Gymnopédie No. 1) lights all three left-hand chord keys simultaneously on beat 2.
    s.click(R.id.studioSongs)
    s.choose("Gymnopédie No. 1 (Two Hands)", SongHand.RIGHT)
    s.play(SongPace.STEP)
    s.advanceTo(s.run.firstBeat + 20)
    // Hit opening A3 bass note (semitone 9).
    s.midi.onNoteOn(s.run.baseMidi + 9, 90, "MIDI piano")
    assertEquals(1, s.run.matched)
    // The chord is C#3, E3 and G#3.
    assertTrue("${s.lit}", s.lit.containsAll(listOf(1, 4, 8)))
    for (key in s.lit) assertNotNull(s.picture.corners(key))
    s.controller.pause().stop().destroy()
  }

  @Test fun hoveringOrSelectingARowInTheStudioListPreviewsWithoutChoosingAndStopsOnCloseScrollOrPick() {
    val s = Studio()
    val requests = s.captureAudio()
    fun pianoMidis() = requests.pianoStrikes().map { it.midi }

    s.click(R.id.studioSongs)
    s.own()
    s.turnPage(s.deck.all)
    s.clock.idle()
    requests.clear()

    val index = s.wheel.index
    assertTrue(s.wheel.listing)
    assertEquals(0, s.wheel.chosen)
    val eliseRow = (0 until index.grid.count).first { (index.grid.getItemAtPosition(it) as SongChart).id == "fur-elise" }
    val odeRow = (0 until index.grid.count).first { (index.grid.getItemAtPosition(it) as SongChart).id == "ode-to-joy" }
    val odeIdx = compactSongs.indexOfFirst { it.id == "ode-to-joy" }
    val eliseView = index.grid.adapter.getView(eliseRow, null, index.grid)
    val odeView = index.grid.adapter.getView(odeRow, null, index.grid)

    fun hover(view: View, action: Int) {
      val event = android.view.MotionEvent.obtain(0, 0, action, 10f, 10f, 0)
      view.onHoverEvent(event)
      event.recycle()
    }

    // Leaving a row before the hover pause finishes cancels the preview cleanly.
    hover(eliseView, android.view.MotionEvent.ACTION_HOVER_ENTER)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.TUNE_WAIT_MS - 100)
    hover(eliseView, android.view.MotionEvent.ACTION_HOVER_EXIT)
    s.advanceTo(SystemClock.elapsedRealtime() + 600)
    assertTrue(pianoMidis().isEmpty())

    // Hovering a row for a moment plays its opening notes without choosing it or closing the list.
    hover(eliseView, android.view.MotionEvent.ACTION_HOVER_ENTER)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.TUNE_WAIT_MS + 10)
    assertTrue(s.wheel.listing)
    assertEquals(0, s.wheel.chosen)
    assertEquals(listOf(72), pianoMidis())
    assertTrue(DiagLog.shared().text().contains("previewing Für Elise from the list"))
    assertEquals(s.text(R.string.song_stop_short),
      index.grid.adapter.getView(eliseRow, null, index.grid).findViewById<android.widget.TextView>(R.id.songPreview).text.toString())
    s.advanceTo(SystemClock.elapsedRealtime() + 300)
    assertEquals(listOf(72, 71), pianoMidis())

    // Hovering another row stops the first preview immediately and starts the second after the dwell.
    requests.clear()
    hover(odeView, android.view.MotionEvent.ACTION_HOVER_ENTER)
    s.advanceTo(SystemClock.elapsedRealtime() + 200)
    assertTrue(pianoMidis().isEmpty())
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.TUNE_WAIT_MS)
    assertEquals(listOf(64), pianoMidis())

    // Scrolling the list stops any active preview immediately.
    requests.clear()
    val scroller = getField<android.widget.AbsListView.OnScrollListener>(index.grid, "mOnScrollListener")
    scroller.onScrollStateChanged(index.grid, android.widget.AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL)
    scroller.onScrollStateChanged(index.grid, android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE)
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertTrue(pianoMidis().isEmpty())

    // Tapping Hear starts immediately without choosing, and tapping Stop ends it immediately.
    s.own()
    index.grid.adapter.getView(eliseRow, null, index.grid).findViewById<View>(R.id.songPreview).performClick()
    assertTrue(s.wheel.listing)
    assertEquals(listOf(72), pianoMidis())
    s.own()
    index.grid.adapter.getView(eliseRow, null, index.grid).findViewById<View>(R.id.songPreview).performClick()
    requests.clear()
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertTrue(pianoMidis().isEmpty())

    // Closing the list stops the active preview immediately.
    s.own()
    requests.clear()
    index.grid.adapter.getView(eliseRow, null, index.grid).findViewById<View>(R.id.songPreview).performClick()
    assertEquals(listOf(72), pianoMidis())
    s.own()
    index.close.performClick()
    requests.clear()
    assertFalse(s.wheel.listing)
    s.advanceTo(SystemClock.elapsedRealtime() + 2000)
    assertTrue(pianoMidis().isEmpty())

    // Choosing a song from the list stops the row preview and puts the chosen song at the front.
    s.own()
    s.turnPage(s.deck.all)
    s.clock.idle()
    s.own()
    index.grid.adapter.getView(eliseRow, null, index.grid).findViewById<View>(R.id.songPreview).performClick()
    s.own()
    s.select(index, odeIdx)
    s.clock.idle()
    requests.clear()
    assertFalse(s.wheel.listing)
    assertEquals(odeIdx, s.wheel.chosen)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.TUNE_WAIT_MS - 50)
    assertTrue(pianoMidis().isEmpty())

    // Keyboard/D-pad row selection also previews after a moment, and filtering stops it cleanly.
    s.own()
    s.turnPage(s.deck.all)
    s.clock.idle()
    requests.clear()
    index.grid.onItemSelectedListener!!.onItemSelected(index.grid, eliseView, eliseRow, index.grid.adapter.getItemId(eliseRow))
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.TUNE_WAIT_MS + 10)
    assertEquals(listOf(72), pianoMidis())
    s.own()
    index.categories.getValue(SongCategory.TWO_HANDS).performClick()
    requests.clear()
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertTrue(pianoMidis().isEmpty())

    // Scroll position change alone (without touch state callback) also stops an active preview.
    s.own()
    index.categories.getValue(SongCategory.ALL).performClick()
    s.own()
    index.grid.adapter.getView(eliseRow, null, index.grid).findViewById<View>(R.id.songPreview).performClick()
    requests.clear()
    scroller.onScroll(index.grid, 0, 5, index.grid.count)
    scroller.onScroll(index.grid, 1, 5, index.grid.count)
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertTrue(pianoMidis().isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun fallbackSongDialogPreviewPlaysOnHearAndStopsOnDismiss() {
    val s = Studio()
    val requests = s.captureAudio()
    fun pianoMidis() = requests.pianoStrikes().map { it.midi }

    setField(s.songs, "noWheel", true)
    s.click(R.id.studioSongs)
    val dialog = ShadowDialog.getLatestDialog() as AlertDialog
    val browser = dialog.findViewById<SongBrowser>(R.id.songBrowser)!!
    s.clock.idle()
    requests.clear()

    val eliseRow = (0 until browser.grid.count).first { (browser.grid.getItemAtPosition(it) as SongChart).id == "fur-elise" }
    browser.grid.adapter.getView(eliseRow, null, browser.grid).findViewById<View>(R.id.songPreview).performClick()
    s.clock.idle()
    assertTrue(dialog.isShowing)
    assertEquals(listOf(72), pianoMidis())

    requests.clear()
    dialog.dismiss()
    s.advanceTo(SystemClock.elapsedRealtime() + 2000)
    assertTrue(pianoMidis().isEmpty())
    s.controller.pause().stop().destroy()
  }

  @Test fun midiMonitorSoundsHardwareMidiPressesDuringSongsOnlyWhenEnabled() {
    val s = Studio()
    s.start("Ode to Joy", SongHand.RIGHT, SongPace.STEP)
    val requests = s.captureAudio()

    val firstNote = s.run.baseMidi + s.run.chart.notes[0].semitone
    val secondNote = s.run.baseMidi + s.run.chart.notes[1].semitone

    // Default off: hardware MIDI key press in Songs does not fire app piano monitor notes.
    requests.clear()
    s.midi.onNoteOn(firstNote, 84, "Speaker Piano", s.run.due[0])
    s.midi.onNoteOff(firstNote, "Speaker Piano", s.run.due[0] + 100)
    assertTrue(
      "no MIDI monitor output while switch is off",
      requests.none { getField<SynthEngine.Action>(it, "action") == SynthEngine.Action.NOTE_ON && getField<Synth.Kind?>(it, "kind") == Synth.Kind.PIANO },
    )
    assertTrue(
      "no note-off damping queued while switch is off",
      requests.none { getField<SynthEngine.Action>(it, "action") == SynthEngine.Action.NOTE_OFF },
    )

    // Enabled: hardware MIDI key press in Songs queues velocity-sensitive piano NOTE_ON and NOTE_OFF.
    setField(s.activity, "midiSoundOn", true)
    requests.clear()
    s.midi.onNoteOn(secondNote, 112, "KeyStep", s.run.due[1])
    s.midi.onNoteOff(secondNote, "KeyStep", s.run.due[1] + 100)
    assertEquals("one hardware attack with its own velocity and physical release",
      listOf(PianoStrike(secondNote, 112, Synth.HELD)), requests.pianoStrikes())
    assertTrue(
      "hardware MIDI release in Songs damps note",
      requests.any {
        getField<SynthEngine.Action>(it, "action") == SynthEngine.Action.NOTE_OFF &&
          getField<Int>(it, "midi") == secondNote
      },
    )
    s.controller.pause().stop().destroy()
  }
}
