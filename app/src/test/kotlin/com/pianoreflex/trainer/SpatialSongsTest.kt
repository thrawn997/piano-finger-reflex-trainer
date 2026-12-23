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
import androidx.xr.scenecore.Entity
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpatialSongsTest {
  @Before fun theRoomQuestionWasAnsweredBefore() = roomQuestionAnswered()

  /**
   * Most of what follows is about the notes that fly out of the hub, which is the path a player has to ask
   * for now: one that comes straight down its own key is what a song is played on unless they do.
   */
  @Before fun thePlayerAskedForTheHubPath() {
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().putBoolean("parallelLanes", false).putString("way", "HUB").commit()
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
    val root get() = getField<Entity>(view, "root")
    /** What is read while a song is played, beside its keys, and the card that says how it went once it is over. */
    val panel get() = getField<PanelEntity>(view, "panel")
    val card get() = getField<PanelEntity>(view, "card")
    val cue get() = getField<View>(view, "readout")
    val result get() = getField<View>(view, "result")
    /** Whichever of the two is up. */
    val readout get() = if (card.isEnabled()) result else cue
    val again get() = getField<View>(result, "again")
    val next get() = getField<View>(result, "next")
    val armed get() = getField<Boolean>(songs, "armed")
    val done get() = getField<View>(result, "done")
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
    fun panel(song: Int) = panels[cards.indices.single { panels[it].isEnabled() && cards[it].chart === SongChart.library[song] }]
    fun visibleSongs() = cards.indices.filter { panels[it].isEnabled() }.map { SongChart.library.indexOf(cards[it].chart) }.sorted()

    val panels get() = getField<List<PanelEntity>>(wheel, "panels")
    val sign get() = getField<PanelEntity>(wheel, "sign")
    val hub get() = getField<GltfModelEntity>(view, "hub")
    private val marks get() = getField<Array<Any>>(view, "marks")
    /** The gold bars of white keys and then the violet ones of black keys, and the strings down to each. */
    val whitePads get() = getField<Array<GltfModelEntity>>(marks[0], "pads")
    val blackPads get() = getField<Array<GltfModelEntity>>(marks[1], "pads")
    val pads get() = whitePads + blackPads
    val rays get() = getField<Array<GltfModelEntity>>(marks[0], "rays") + getField<Array<GltfModelEntity>>(marks[1], "rays")
    val outlines get() = getField<Array<GltfModelEntity>>(view, "outlines")
    val chips get() = getField<Array<GltfModelEntity>>(view, "chips")
    /** The lengths of ribbon or the ends of them that the parallel path draws with, for white keys or for black. */
    fun pool(name: String, black: Boolean) =
      getField<Array<GltfModelEntity>>(getField<Array<Any>>(view, name)[if (black) 1 else 0], "all")
    val blackChips get() = getField<Array<GltfModelEntity>>(view, "blackChips")
    /** How far along the keys the notes of a key land, counted in semitones from the C the song starts on. */
    fun along(semitone: Int) = where.across(where.base + semitone) * KeyboardSpan.FULL_SIZE_PITCH
    val badges get() = getField<Map<Int, GltfModelEntity>>(view, "fingerBadges")
    val where get() = getField<SongPlacement>(songs, "where")
    val button get() = activity.findViewById<Button>(R.id.studioSongs)
    val hand get() = callInstanceMethod<SongHand>(songs, "hand")
    /** What the sign says of each way to play the song at the front: its name, and its tempo and best. */
    val paceLines get() = getField<List<Pair<String, String>>>(deck, "paceLines")
    val status get() = activity.findViewById<android.widget.TextView>(R.id.studioStatus).text.toString()
    fun text(id: Int) = activity.getString(id)
    fun song(title: String) = SongChart.library.single { it.title == title }
    /** Lets the wheel come to rest. */
    fun settle() = repeat(10) { advanceTo(SystemClock.elapsedRealtime() + 90) }
    /** Opens Songs if need be, turns the wheel to a melody with the arrow on the sign, and chooses whose fingers to show. */
    fun choose(title: String, hand: SongHand) {
      if (!songs.active) click(R.id.studioSongs)
      val index = SongChart.library.indexOfFirst { it.title == title }
      var turns = 0
      while (wheel.chosen != index) { deck.next.performClick(); check(++turns <= SongChart.library.size) }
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
      val row = (0 until grid.count).first { grid.getItemAtPosition(it) === SongChart.library[index] }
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
  private fun near(expected: Vector3, actual: Vector3, within: Float = .0005f) =
    assertTrue("expected $expected but was $actual", (expected - actual).length <= within)
  private fun shown(entities: Array<GltfModelEntity>) = entities.count { it.isEnabled() }

  @Test fun metronomeChoicePersistsAndSilencesTheCountInWhenOff() {
    val s = Studio()
    val choices = s.activity.findViewById<android.view.ViewGroup>(R.id.groupFeedback)
      .findViewById<android.view.ViewGroup>(R.id.rowChoices)
    val audio = SynthEngine()
    getField<SynthEngine>(s.activity, "audio").stop()
    setField(s.activity, "audio", audio)
    val requests = getField<java.util.Queue<*>>(audio, "queue")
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
      for (e in 0 until chart.eighths) {
        val at = run.firstBeat + run.straightTimeFor(e)
        val onBeat = (e - chart.pickup) % chart.beatUnits == 0
        assertEquals(if (onBeat) e else -1, run.metronomeBeat(at))
        assertEquals(-1, run.metronomeBeat(at + 100))
      }
      assertEquals(-1, run.metronomeBeat(run.end))
    }
    val step = SongRun(SongChart.library.first(), 60, 96, 0, waits = true)
    step.hold(step.firstBeat + 10000)
    assertEquals(-1, step.metronomeBeat(step.due[0]))
    step.press(64, step.due[0])
    assertEquals(2, step.metronomeBeat(step.due[1]))
  }

  @Test fun blackKeysUseVioletBracketsAndParallelLanesDrawBeatsAndBars() {
    val s = Studio()
    s.choose("Für Elise", SongHand.RIGHT)
    s.visuals.path.performClick()
    s.play(SongPace.STEP)
    val whiteBrackets = getField<GltfModelEntity>(s.view, "brackets")
    val blackBrackets = getField<GltfModelEntity>(s.view, "blackBrackets")
    assertTrue(whiteBrackets.isEnabled())
    assertFalse(blackBrackets.isEnabled())

    val bars = getField<Array<GltfModelEntity>>(getField<Any>(s.view, "barlines"), "all")
    val beats = getField<Array<GltfModelEntity>>(getField<Any>(s.view, "beatlines"), "all")
    s.advanceTo(s.run.firstBeat - s.run.timeFor(2))
    assertTrue(bars.any { it.isEnabled() })
    assertTrue(beats.any { it.isEnabled() })

    val firstBlack = s.run.chart.notes.indexOfFirst { KeyShape.isBlack(it.semitone) }
    assertTrue(firstBlack > 0)
    for (i in 0 until firstBlack) {
      s.advanceTo(s.run.due[i])
      s.activity.playStudioKey(s.run.chart.notes[i].semitone, -1)
    }
    s.advanceTo(s.run.due[firstBlack] - s.run.timeFor(1).coerceAtLeast(1) / 2)
    assertFalse(whiteBrackets.isEnabled())
    assertTrue(blackBrackets.isEnabled())
    val blackLanding = s.where.landing(s.where.base + s.run.chart.notes[firstBlack].semitone)
    near(blackLanding + Vector3(0f, .001f, 0f), blackBrackets.getPose().translation)

    s.tap(s.stop)
    assertFalse(blackBrackets.isEnabled())
    assertTrue(bars.none { it.isEnabled() })
    assertTrue(beats.none { it.isEnabled() })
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
    val practice = getField<android.view.View>(s.result, "practice")
    assertEquals(android.view.View.VISIBLE, practice.visibility)
    assertEquals("Part 2, 72 BPM", practice.contentDescription.toString())
    assertTrue(s.tap(practice))
    assertEquals(1, s.run.chart.part)
    assertFalse(s.run.waits)
    assertTrue(s.armed)
    s.controller.pause().stop().destroy()
  }

  @Test fun aSuggestedPartStillWaitsThroughAgainAndNext() {
    val s = Studio()
    s.activity.getSharedPreferences("songs", 0).edit().putInt("practiceSpeed", 50).commit()
    s.start("Ode to Joy", SongHand.LEFT, SongPace.STEP)
    val run = s.run
    for ((i, note) in run.chart.notes.withIndex()) {
      s.advanceTo(run.due[i] + if (i < 10) 500 else 0)
      s.songs.press(run.baseMidi + note.semitone, SystemClock.elapsedRealtime())
    }
    s.advanceTo(run.end + 40)
    val retry = getField<View>(s.result, "practice")
    assertEquals("Part 1, Waits", retry.contentDescription.toString())
    val stars = s.songs.stars(run.chart, SongPace.STEP)
    assertTrue(s.tap(retry))
    for ((index, action) in listOf(0 to s.again, 0 to s.next, 1 to null)) {
      assertSame(run.chart.parts[index], s.run.chart)
      assertTrue(s.run.waits)
      assertFalse(s.armed)
      assertEquals(48, s.run.bpm)
      assertEquals(SongHand.LEFT, s.hand)
      s.advanceTo(s.run.firstBeat + 5000)
      assertTrue(s.run.waiting)
      s.playThrough()
      assertEquals(View.GONE, retry.visibility)
      assertEquals(stars, s.songs.stars(run.chart, SongPace.STEP))
      if (action != null) assertTrue(s.tap(action))
    }
    s.controller.pause().stop().destroy()
  }

  @Test fun fullTempoSuggestsThePlayersPracticeSpeed() {
    val s = Studio()
    s.activity.getSharedPreferences("songs", 0).edit().putInt("practiceSpeed", 60).commit()
    s.start("Ode to Joy", SongHand.RIGHT, SongPace.FULL)
    s.playThrough((24..29).toSet())
    val retry = getField<View>(s.result, "practice")
    assertEquals("Part 2, 57 BPM", retry.contentDescription.toString())
    assertTrue(s.tap(retry))
    assertTrue(s.armed)
    assertFalse(s.run.waits)
    assertEquals(57, s.run.bpm)
    s.controller.pause().stop().destroy()
  }

  @Test fun theWholeBookFitsTheWheelAndAccidentalsLandOnTheirOwnKeys() {
    val s = Studio()
    s.click(R.id.studioSongs)
    for (chart in SongChart.library) {
      s.settle()
      val i = s.wheel.chosen
      assertSame(chart, SongChart.library[i])
      assertEquals((-2..2).map { (i + it + SongChart.library.size) % SongChart.library.size }.sorted(),
        s.visibleSongs())
      assertTrue(s.deck.contentDescription.toString().startsWith(chart.title))
      s.deck.next.performClick()
    }
    s.start("Für Elise", SongHand.RIGHT, SongPace.STEP)
    val elise = s.run
    // The black keys of a melody have violet bars of their own, in a row behind the hit line, each over its key.
    val blacks = elise.chart.lanes.filter { KeyShape.isBlack(it) }
    assertEquals(blacks.size, shown(s.blackPads))
    assertEquals(elise.chart.lanes.size - blacks.size, shown(s.whitePads))
    val flat = s.blackPads[blacks.indexOf(10)]
    assertTrue(flat.isEnabled())
    val landing = flat.getPose().translation
    assertEquals(5.5f * pitch, landing.x, .0001f)
    assertEquals(-(s.where.gate + SongPlacement.BLACK_BACK), landing.z, .0001f)
    // The white keys' bars are on the hit line, none of them where a black key's is.
    for (pad in s.whitePads.filter { it.isEnabled() }) assertEquals(-s.where.gate, pad.getPose().translation.z, .0001f)
    // The studio's own keys are drawn, and need no outlines to show where they are.
    assertEquals(0, shown(s.outlines))
    // Play through the alternating C/B and the G to the first B-flat.
    for (i in 0 until elise.chart.notes.indexOfFirst { it.semitone == 10 }) {
      s.advanceTo(elise.due[i])
      val note = elise.chart.notes[i].semitone
      s.activity.playStudioKey(note, StudioKeys.whiteIndex(note))
    }
    val next = elise.chart.notes.indexOfFirst { it.semitone == 10 }
    s.advanceTo(elise.due[next] + 500)
    assertTrue(s.readout.contentDescription.toString().contains("Play B♭4 · right hand"))
    s.activity.playStudioKey(10, -1)
    val check = getField<GltfModelEntity>(s.view, "success")
    assertTrue(check.isEnabled())
    assertEquals(landing.x, check.getPose().translation.x, .0001f)
    assertEquals(landing.z, check.getPose().translation.z, .0001f)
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
    assertEquals("Hot Cross Buns. Traditional · 1 of ${SongChart.library.size}", s.deck.contentDescription.toString())
    assertEquals(listOf("Step by step" to "waits for each note", "Practice" to "75 BPM", "Full tempo" to "100 BPM"), s.paceLines)
    assertEquals("Step by step: play Hot Cross Buns", s.deck.paces[0].contentDescription.toString())
    assertEquals(5, s.cards.size)
    val last = SongChart.library.lastIndex
    for (slot in s.cards.indices.filter { s.panels[it].isEnabled() }) {
      val chart = s.cards[slot].chart
      assertEquals("${chart.title}, ${chart.composer}", s.cards[slot].contentDescription)
    }
    // Five cards are seen: the chosen one at the front of the hub, nearest the player, and two each side of it, smaller.
    assertEquals(listOf(0, 1, 2, last - 1, last), s.visibleSongs())
    assertEquals("1-ghosts-i", SongChart.library[last].id)
    assertEquals("2-ghosts-i", SongChart.library[last - 1].id)
    assertEquals(listOf(0), s.cards.indices.filter { s.cards[it].chosen })
    val hub = s.view.hubOnStage
    near(s.hub.getPose().translation * s.where.scale, hub)
    assertSame(s.stage, s.panels[0].parent)
    near(hub + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panels[0].getPose().translation)
    assertEquals(SongCarousel.FRONT, s.panels[0].getScale(), .001f)
    val right = s.panels[1].getPose().translation
    val left = s.panel(last).getPose().translation
    assertTrue(right.x > hub.x + .08f && left.x < hub.x - .08f)
    assertEquals(right.z, left.z, .0001f)
    assertTrue(right.z < s.panels[0].getPose().translation.z && right.z > hub.z)
    assertEquals(SongCarousel.SIDE, s.panels[1].getScale(), .001f)
    // Every card faces outwards from the hub and leans back, to be read from above the keys.
    for (i in listOf(0, 1, last)) {
      val faces = s.panel(i).getPose().rotation * Vector3(0f, 0f, 1f)
      val out = s.panel(i).getPose().translation - hub
      assertTrue(faces.y > .3f && faces.x * out.x >= 0f && faces.z > 0f)
    }
    // The console is right under the card at the front, between it and the keys: keys, console, cards and
    // hub are seen one above the other, close together, and nothing of the picker is up over the hub.
    val sign = s.sign.getPose().translation
    val front = s.panel(0).getPose().translation
    assertEquals(hub.x, sign.x, .0001f)
    assertEquals(front.z, sign.z, .001f)
    assertTrue(sign.y < front.y - .05f && sign.y > 0f)
    assertTrue(front.y > hub.y && front.y < hub.y + .04f)
    assertEquals(SongRunway.FACING, s.sign.getPose().rotation)
    // The keys of the song at the front are marked already: C, D and E, at the hit line, level with the
    // black keys. The strings down to them from the hub wait for the song: here they would cross the card.
    assertEquals(3 to 0, shown(s.pads) to shown(s.rays))
    assertEquals(0, shown(s.chips))
    val gate = s.where.gate
    val up = s.where.blackUp
    // At the hit line an E is the strip of it that shows beside its black key, to the right of the middle of its front.
    assertEquals(2.1413f * pitch, s.along(4), .0001f)
    near(Vector3(s.along(4), up, -gate), s.pads[2].getPose().translation)

    // Tapping the card at the side chooses it: it comes round to the front, and nothing starts.
    val turned = s.hub.getPose().rotation
    assertTrue(s.cards[1].performClick())
    assertEquals(1, s.wheel.chosen)
    assertTrue(s.wheel.turning)
    assertEquals(listOf(1), s.cards.indices.filter { s.cards[it].chosen })
    assertEquals("Mary Had a Little Lamb. Traditional · 2 of ${SongChart.library.size}", s.deck.contentDescription.toString())
    assertEquals("Practice" to "78 BPM", s.paceLines[1])
    s.advanceTo(SystemClock.elapsedRealtime() + 60)
    val moving = s.panels[1].getPose().translation
    assertTrue(moving.x < right.x && moving.x > hub.x + .005f)
    assertNotEquals(turned, s.hub.getPose().rotation)
    s.settle()
    assertFalse(s.wheel.turning)
    near(hub + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panels[1].getPose().translation)
    assertEquals(listOf(0, 1, 2, 3, last), s.visibleSongs())
    assertNull(getField<SongRun?>(s.songs, "run"))
    // Mary goes up to G: four keys now.
    assertEquals(4 to 0, shown(s.pads) to shown(s.rays))
    near(Vector3(4 * pitch, up, -gate), s.pads[3].getPose().translation)
    // Once the wheel has come to rest the opening of the tune is heard, the hub swelling with each note.
    assertTrue(getField<Int>(s.songs, "tuneNote") > 0)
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
    val finalChart = SongChart.library.last()
    assertEquals("${finalChart.title}. ${finalChart.composer} · ${last + 1} of ${last + 1}", s.deck.contentDescription.toString())
    assertEquals(listOf(0, 1, last - 2, last - 1, last), s.visibleSongs())
    near(hub + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panel(last).getPose().translation)
    assertEquals(SongChart.library.last().lanes.size to 0, shown(s.pads) to shown(s.rays))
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
    assertFalse(getField<GltfModelEntity>(s.view, "retry").isEnabled())

    // A green button starts the song that is at the front, at that pace. The wheel folds away and the readout takes its place.
    s.play(SongPace.FULL)
    val game = s.run
    assertEquals("Hot Cross Buns" to 100, game.chart.title to game.bpm)
    assertFalse(s.wheel.open || s.sign.isEnabled() || s.panels.any { it.isEnabled() })
    assertTrue(s.panel.isEnabled())
    // Its three strings are strung from the hub down to its keys.
    assertEquals(3 to 3, shown(s.pads) to shown(s.rays))
    near(s.hub.getPose().translation, s.rays[2].getPose().translation +
      s.rays[2].getPose().rotation * Vector3(0f, 0f, -SongLane.CHORD * s.rays[2].getScale()))
    near(s.pads[2].getPose().translation, s.rays[2].getPose().translation)
    assertEquals(s.text(R.string.song_stop), s.button.text.toString())
    assertEquals(s.text(R.string.song_instructions), s.status)
    // The sign is out of sight, and a tap that is still on its way to it starts nothing more.
    s.deck.paces[0].performClick()
    s.deck.next.performClick()
    assertSame(game, s.run)
    // Stop, at the end of the readout, goes back to the wheel with that song still at the front.
    s.advanceTo(game.firstBeat + 200)
    assertTrue(s.tap(s.stop))
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertTrue(s.songs.active && s.wheel.open)
    assertEquals(0, s.wheel.chosen)
    assertEquals(0, shown(s.chips))
    assertEquals(3 to 0, shown(s.pads) to shown(s.rays))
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
    assertNull(s.root.parent)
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
    val catalog = SongCatalog(SongChart.library)
    val twoHands = SongChart.library.indices.filter { catalog.inCategory(it, SongCategory.TWO_HANDS) }
    assertTrue(twoHands.size in 5 until SongChart.library.size)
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
    val other = SongChart.library.indices.first { it !in twoHands }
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
    assertTrue(s.shownKinds().size == 5 && s.leftWingPanel.isEnabled() && s.rightWingPanel.isEnabled())
    val frontCard = s.panel(s.wheel.chosen).getPose().translation
    val deckPos = s.sign.getPose().translation
    val kindPos = s.kindPanel(SongCategory.ALL).getPose().translation
    val leftPos = s.leftWingPanel.getPose().translation
    val rightPos = s.rightWingPanel.getPose().translation
    // The front kind card stands clear above the front song card and no nearer the player; each kind card to the side
    // is above the song card at the same turn of the wheel and curves back with it. The wings flank the deck as before.
    val songHalf = SongCarousel.CARD_WIDTH * SongCarousel.FRONT * SongCard.H / SongCard.W * .5f
    val kindHalf = SongCarousel.KIND_WIDTH * SongCarousel.FRONT * SongKindCard.H / SongKindCard.W * .5f
    val lean = Math.toRadians(SongCarousel.CARD_TILT.toDouble() + PanelLean.offset)
    assertEquals(0f, kindPos.x - frontCard.x, .0005f)
    assertTrue("the kind card's foot is not above the song card's head", kindPos.y - frontCard.y > (songHalf + kindHalf) * Math.cos(lean).toFloat() + .003f)
    assertTrue(kindPos.z < frontCard.z)
    val sideKinds = s.kindPanels.filter { it.isEnabled() }.map { it.getPose().translation }.filter { Math.abs(it.x - kindPos.x) > .01f }
    assertEquals(4, sideKinds.size)
    assertTrue(sideKinds.all { it.z < kindPos.z && Math.abs(it.y - kindPos.y) < .0001f })
    assertTrue(DiagLog.shared().text().contains("a ring of 5 kind cards stacked on them"))
    assertEquals(deckPos.y, leftPos.y, .0001f)
    assertEquals(deckPos.y, rightPos.y, .0001f)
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
    assertEquals(setOf(s.visuals.path, s.visuals.fingers, s.visuals.keyMap), leftPlaces.keys)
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
    assertEquals(listOf(3), s.badges.filter { it.value.isEnabled() }.keys.toList())
    s.tap(s.stop)
    s.visuals.fingers.performClick()
    assertEquals(SongHand.NONE, s.hand)
    s.play(SongPace.STEP)
    assertTrue(s.badges.values.none { it.isEnabled() })
    s.controller.pause().stop().destroy()
  }

  @Test fun theOldListOfSongsIsStillThereUnderALongPress() {
    val s = Studio()
    assertTrue(s.button.performLongClick())
    s.clock.idle()
    s.pick(SongChart.library.indexOfFirst { it.title == "Ode to Joy" })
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
    assertEquals("Ode to Joy. Beethoven · 4 of ${SongChart.library.size}", s.deck.contentDescription.toString())
    // With Songs open the long press does nothing of its own.
    assertFalse(s.button.performLongClick())
    s.controller.pause().stop().destroy()
  }

  @Test fun thePlainListDialogCyclesAllFourNotePaths() {
    val s = Studio()
    assertTrue(s.button.performLongClick())
    s.clock.idle()
    s.pick(0)
    val paces = ShadowDialog.getLatestDialog() as AlertDialog
    val pathButton = paces.findViewById<android.widget.Button>(R.id.songNotePath)!!
    // @Before sets Hub path; tapping cycles through all four modes.
    assertEquals("Note path: Hub path", pathButton.text.toString())
    pathButton.performClick()
    assertEquals("Note path: Parallel lanes", pathButton.text.toString())
    pathButton.performClick()
    assertEquals("Note path: Swoop from sides", pathButton.text.toString())
    pathButton.performClick()
    assertEquals("Note path: Straight from sides", pathButton.text.toString())
    s.pick(2)
    assertTrue(DiagLog.shared().text().contains("straight in from the sides"))
    s.tap(s.stop)
    assertEquals("Straight from sides", s.visuals.path.contentDescription)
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
    assertEquals(3 to 3, shown(s.pads) to shown(s.rays))
    // Stop has no wheel to go back to: the song is put away, as it was before there was a wheel.
    assertTrue(s.tap(s.stop))
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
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

  @Test fun notesFlyOutOfTheHubAndAreScoredWhereTheyLandAtTheFarEndOfTheKeys() {
    val s = Studio()
    s.start("Ode to Joy", SongHand.RIGHT, SongPace.PRACTICE)
    val game = s.run
    assertEquals(72, game.bpm)
    assertFalse(game.waits)
    assertFalse(s.activity.studioHost().roundRunning())
    assertTrue(s.readout.contentDescription.contains("Count in"))
    assertSame(getField<GltfModelEntity>(s.studio, "piano"), s.root.parent)
    // On the virtual piano the row of the black keys' notes is two centimetres short of the far end of its
    // keys, and the hit line before it, well in among the black keys.
    val where = s.where
    val gate = where.gate
    assertEquals(StudioKeys.PITCH / pitch, where.scale, .0001f)
    assertEquals(-StudioKeys.WHITE_HALF_LENGTH + .020f, s.root.getPose().translation.z - (gate + SongPlacement.BLACK_BACK) * where.scale, .0001f)
    assertTrue(s.root.getPose().translation.z - gate * where.scale < StudioKeys.BLACK_FRONT - .030f)
    // What lands there is level with the tops of the black keys.
    assertEquals((StudioKeys.BLACK_TOP - StudioKeys.WHITE_TOP) / where.scale, where.blackUp, .0001f)
    val landing = Vector3(s.along(4), where.blackUp, -gate)
    val hub = s.hub.getPose().translation
    near(SongLane.hub(0f, gate), hub)
    // The finger to start on lies on its key through the count-in, this side of the hit line: E with the third.
    val badges = s.badges
    assertEquals(setOf(1, 2, 3, 4, 5), badges.keys)
    assertEquals(listOf(3), badges.filter { it.value.isEnabled() }.keys.toList())
    near(landing + Vector3(0f, .003f, SongRunway.BADGE), badges.getValue(3).getPose().translation)
    val brackets = getField<GltfModelEntity>(s.view, "brackets")
    assertTrue(brackets.isEnabled())
    val chips = s.chips
    // The first note comes out of the hub five eighths before it is due, small, and the hub swells as it leaves.
    s.advanceTo(game.due[0] - game.approachMs + 30)
    val chip = chips[0]
    assertTrue(chip.isEnabled())
    assertTrue((chip.getPose().translation - hub).length < .012f)
    assertTrue(chip.getScale() < .5f)
    assertTrue(s.hub.getScale() > 1.1f)
    // The second E leaves a quarter after the first, and the hub swells again; between notes it is its own size.
    s.advanceTo(game.due[1] - game.approachMs + 30)
    assertTrue(chips[1].isEnabled() && s.hub.getScale() > 1.1f)
    s.advanceTo(game.firstBeat - 700)
    assertEquals(1f, chip.getScale(), 0f)
    assertEquals(1f, s.hub.getScale(), 0f)
    s.advanceTo(game.firstBeat - 400)
    val far = chip.getPose().translation
    assertTrue(far.x > landing.x && far.x < hub.x && far.y > .01f && far.z < landing.z)
    assertTrue(brackets.isEnabled())
    val open = brackets.getScale()
    s.advanceTo(game.firstBeat - 35)
    val close = chip.getPose().translation
    assertTrue(close.z > far.z && close.y < far.y)
    near(landing, close, .006f)
    assertTrue(brackets.getScale() < open)
    near(landing + Vector3(0f, .001f, 0f), brackets.getPose().translation)
    s.activity.playStudioKey(1, -1) // The actual C-sharp, even though the melody uses only white keys.
    val cross = getField<GltfModelEntity>(s.view, "retry")
    assertTrue(cross.isEnabled())
    // The cross is over the black key that was played, in the black keys' own row behind the hit line.
    near(Vector3(pitch / 2f, .004f + where.blackUp, -gate - SongPlacement.BLACK_BACK), cross.getPose().translation)
    assertTrue(s.readout.contentDescription.contains("Wrong key"))
    s.activity.playStudioKey(4, 2)
    assertTrue(cross.isEnabled()) // The correction and slip both arrived before the next frame.
    assertFalse(chip.isEnabled())
    assertEquals(1, game.matched)
    assertTrue(s.readout.contentDescription.contains("On time"))
    val check = getField<GltfModelEntity>(s.view, "success")
    assertTrue(check.isEnabled())
    near(landing + Vector3(0f, .004f, 0f), check.getPose().translation)
    // The next note is E again, so the third finger stays where it is. Then F with the fourth, on the next key along.
    assertEquals(listOf(3), badges.filter { it.value.isEnabled() }.keys.toList())
    s.advanceTo(game.due[1] - 300)
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.contains("Next E4 · right 3"))

    // The second E a fifth of a second late. It has landed, and is sliding down its key towards the player,
    // square to it. It is the right key: a check, not a cross, and it is not missed as well.
    s.advanceTo(game.due[1] + 200)
    assertTrue(chips[1].isEnabled())
    val late = chips[1].getPose()
    assertEquals(landing.x, late.translation.x, .00001f)
    assertTrue(late.translation.z > landing.z + .01f && late.translation.z <= landing.z + .0331f)
    assertEquals(androidx.xr.runtime.math.Quaternion.Identity, late.rotation)
    s.activity.playStudioKey(4, 2)
    assertTrue(check.isEnabled())
    assertFalse(cross.isEnabled())
    assertFalse(chips[1].isEnabled())
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.contains("Right key, late · 2/30"))
    assertEquals(listOf(4), badges.filter { it.value.isEnabled() }.keys.toList())
    assertEquals(s.along(5), badges.getValue(4).getPose().translation.x, .0001f)
    s.advanceTo(game.due[2] - 300)
    assertFalse(s.readout.contentDescription.contains("Missed"))
    // F is not played at all: it slides on down its key for as long as it could still be caught, and then it is missed.
    s.advanceTo(game.due[2] + game.reach - 20)
    assertTrue(chips[2].isEnabled())
    s.advanceTo(game.due[2] + game.reach + 40)
    assertFalse(chips[2].isEnabled())
    assertTrue(s.readout.contentDescription.contains("Missed"))

    s.advanceTo(game.end + 40)
    // Over: how it went, with the stars it was played for, and three things to tap at the keys.
    assertEquals("0 stars. Ode to Joy. 2/30 played · 1 in time · 1 wrong", s.readout.contentDescription.toString())
    assertEquals(s.text(R.string.song_over), s.status)
    // The card stands over the keys just beyond the hit line, where the eyes are when the last note has landed,
    // turned up to face them. What was read while playing has gone, and the strings that would run through the card.
    assertTrue(s.card.isEnabled())
    assertFalse(s.panel.isEnabled())
    assertEquals(0, shown(s.rays))
    near(Vector3(s.view.hubOnStage.x, s.where.blackUp * s.where.scale + SongRunway.RESULT_UP,
      -(s.where.gate * s.where.scale + SongRunway.RESULT_BACK)), s.card.getPose().translation)
    assertEquals(SongRunway.FACING, s.card.getPose().rotation)
    assertSame(s.stage, s.card.parent)
    assertEquals(listOf("Again", "Next song", "Songs"), listOf(s.again, s.next, s.done).map { it.contentDescription.toString() })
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
    assertNull(s.root.parent)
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
    near(s.view.hubOnStage + Vector3(0f, SongCarousel.INDEX_UP, SongCarousel.INDEX_FRONT), list.getPose().translation)
    val index = s.wheel.index
    assertEquals(SongChart.library.size, index.grid.count)
    val elise = SongChart.library.indexOf(s.song("Für Elise"))
    index.search.setText("fur elise")
    assertEquals(SongChart.library.count { it.title.startsWith("Für Elise") }, index.grid.count)
    // Opening the library and tapping through to the row in the same gesture leaves it open.
    s.select(index, elise)
    assertTrue(s.wheel.listing)
    assertEquals(0, s.wheel.chosen)
    // Back puts the wheel up again as it was.
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    index.close.performClick()
    assertFalse(s.wheel.listing || list.isEnabled())
    assertTrue(s.sign.isEnabled())
    assertEquals(listOf(0, 1, 2, SongChart.library.lastIndex - 1, SongChart.library.lastIndex), s.visibleSongs())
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

  @Test fun keyMapCanBeEnabledAndHiddenWithoutMovingTheCueOrChangingTheSong() {
    val s = Studio()
    s.click(R.id.studioSongs)
    assertEquals("Key map off", s.visuals.keyMap.contentDescription)
    s.visuals.keyMap.performClick()
    s.play(SongPace.STEP)
    assertTrue(s.activity.getSharedPreferences("songs", 0).getBoolean("keyMap", false))
    assertEquals(SongRunway.READOUT_WIDTH, s.panel.size.width, .0001f)
    val mappedPose = s.panel.getPose()
    s.tap(s.stop)
    assertEquals("Key map on", s.visuals.keyMap.contentDescription)
    s.visuals.keyMap.performClick()
    s.play(SongPace.STEP)
    assertEquals(SongRunway.COMPACT_WIDTH, s.panel.size.width, .0005f)
    assertEquals(mappedPose, s.panel.getPose())
    assertEquals("Hot Cross Buns", s.run.chart.title)
    s.controller.pause().stop().destroy()
  }

  @Test fun parallelNotesKeepTheirPitchAndTheirTailsReachTheGateAfterAStrike() {
    val s = Studio()
    s.choose("Hot Cross Buns", SongHand.NONE)
    s.visuals.path.performClick()
    assertEquals("Parallel lanes", s.visuals.path.contentDescription)
    s.play(SongPace.FULL)
    val run = s.run
    val tiles = s.pool("ribbons", black = false)
    val caps = s.pool("releases", black = false)
    val x = s.along(4) // E, then D.
    val head = s.chips[0]
    s.advanceTo(run.firstBeat - run.timeFor(2))
    assertTrue(head.isEnabled())
    assertEquals(x, head.getPose().translation.x, .0001f)
    assertFalse(s.hub.isEnabled())
    assertEquals(0, shown(s.rays))
    // The brackets close on the key over the note's last beat, as they do on the hub path: the beat is seen coming.
    val closing = getField<GltfModelEntity>(s.view, "brackets")
    assertTrue(closing.isEnabled())
    assertEquals(x, closing.getPose().translation.x, .0001f)
    assertTrue(closing.getScale() > 1f)
    assertTrue(shown(tiles) > 0 && shown(caps) > 0)
    val gate = -s.where.gate
    assertTrue(head.getPose().translation.z < gate - .04f)
    val cue = s.panel.getPose().translation
    assertEquals(SongRunway.CUE_WHITE * pitch * s.where.scale, cue.x, .0001f)
    assertEquals(SongRunway.COMPACT_WIDTH, s.panel.size.width, .0005f)
    assertEquals((SongRunway.CUE_WHITE * s.where.risePerKey + s.where.blackUp) * s.where.scale + SongRunway.CUE_UP, cue.y, .0001f)
    assertTrue(cue.z < (-s.where.gate + SongLane.PARALLEL_TRAVEL.z) * s.where.scale)
    assertEquals(SongRunway.FACING, s.panel.getPose().rotation)
    s.advanceTo(run.firstBeat)
    s.activity.playStudioKey(4, 2)
    assertFalse(head.isEnabled())
    assertEquals("On time · 1/17. Next D4", s.readout.contentDescription.toString())
    val edge = caps.single { it.isEnabled() && kotlin.math.abs(it.getPose().translation.x - x) < .001f }
    val initial = edge.getPose().translation.z
    s.advanceTo(run.firstBeat + run.timeFor(1))
    assertTrue(edge.getPose().translation.z > initial)
    assertTrue(tiles.any { it.isEnabled() && kotlin.math.abs(it.getPose().translation.x - x) < .001f })
    s.advanceTo(run.ribbonEnd(0) + 20)
    assertTrue(tiles.none { it.isEnabled() && kotlin.math.abs(it.getPose().translation.x - x) < .001f })
    s.tap(s.stop)
    assertTrue(s.hub.isEnabled())
    assertEquals(0, shown(tiles) + shown(caps))
    s.click(R.id.studioSongs)
    s.click(R.id.studioSongs)
    // The button goes round four ways. From parallel lanes: swooping in from the sides, with no hub and no strings.
    assertEquals("Parallel lanes", s.visuals.path.contentDescription)
    s.visuals.path.performClick()
    assertEquals("Swoop from sides", s.visuals.path.contentDescription)
    s.play(SongPace.FULL)
    assertTrue(!s.hub.isEnabled() && shown(s.rays) == 0)
    assertTrue(DiagLog.shared().text().contains("swooping in from the sides, from "))
    // The notes are under way for twice as long as on the other paths, from far behind the keys, and grow into view as the song starts.
    val far = s.run
    assertEquals(2f * far.approachMs, far.farApproachMs.toFloat(), 2f)
    s.advanceTo(far.started + 40)
    assertTrue(s.chips[0].isEnabled() && s.chips[0].getScale() < .5f)
    assertTrue(s.chips[0].getPose().translation.z < s.hub.getPose().translation.z - .1f)
    s.advanceTo(far.started + 600)
    assertEquals(1f, s.chips[0].getScale(), 0f)
    assertTrue("seen earlier than the other paths show it", far.due[0] - far.approachMs > far.started + 600)
    s.tap(s.stop)
    s.click(R.id.studioSongs)
    s.click(R.id.studioSongs)
    s.visuals.path.performClick()
    assertEquals("Straight from sides", s.visuals.path.contentDescription)
    s.visuals.path.performClick()
    assertEquals("Hub path", s.visuals.path.contentDescription)
    s.play(SongPace.FULL)
    assertTrue(s.hub.isEnabled() && shown(s.rays) == 3)
    s.controller.pause().stop().destroy()
  }

  @Test fun repeatedNotesHaveABreakInTheRibbonAndACapOnTheNextAttack() {
    val s = Studio()
    s.choose("Ode to Joy", SongHand.NONE)
    s.visuals.path.performClick()
    s.play(SongPace.FULL)
    val run = s.run
    s.advanceTo(run.firstBeat - run.timeFor(1))
    val second = s.chips[1].getPose().translation
    val tiles = s.pool("ribbons", black = false)
    val caps = s.pool("releases", black = false)
    // Both E notes occupy the same lane. Find the rear edge of the first E's last tile.
    val rear = tiles.filter { it.isEnabled() && kotlin.math.abs(it.getPose().translation.x - second.x) < .001f &&
      it.getPose().translation.z > second.z + .001f }.minOf { it.getPose().translation.z - .140f / 5 * it.getScale() }
    assertTrue(rear - second.z in .003f.. .006f)
    assertTrue(caps.any { it.isEnabled() && (it.getPose().translation - second).length < .001f })
    s.controller.pause().stop().destroy()
  }

  @Test fun reducedMotionSnapsTheWheelAndKeepsNotesOnTime() {
    val s = Studio()
    withReducedMotion {
      s.click(R.id.studioSongs)
      val hub = s.hub.getPose()
      s.deck.next.performClick()
      s.advanceTo(SystemClock.elapsedRealtime() + 20)
      assertFalse(s.wheel.turning)
      assertEquals(hub, s.hub.getPose())
      s.play(SongPace.FULL)
      val game = s.run
      s.advanceTo(game.firstBeat - game.approachMs + 20)
      val head = s.chips.first()
      val far = head.getPose()
      assertTrue(head.isEnabled())
      assertEquals(1f, head.getScale(), 0f)
      s.advanceTo(game.firstBeat)
      assertTrue(head.getPose().translation.z > far.translation.z)
      assertEquals(hub, s.hub.getPose())
      assertEquals(1f, s.hub.getScale(), 0f)
    }
    s.controller.pause().stop().destroy()
  }

  @Test fun theCountInOfASongThatWaitsIsOverOnceItsFirstNoteIsPlayed() {
    val s = Studio()
    s.start("Hot Cross Buns", SongHand.NONE, SongPace.STEP)
    val game = s.run
    val beat = game.firstBeat
    // Two beats of the count-in to go, the first note on its way down from the hub, and its key is played already.
    s.advanceTo(beat - game.timeFor(3))
    assertEquals("Count in · 2. Next E4", s.readout.contentDescription.toString())
    s.activity.playStudioKey(4, 2)
    assertEquals("Right key · 1/17. Next D4", s.readout.contentDescription.toString())
    assertTrue(game.due[1] < beat)
    // Where the last beat of the count-in would have been, the readout is on the next note and not counting.
    s.advanceTo(beat - game.timeFor(3) + 500)
    assertEquals(0, game.countdown(SystemClock.elapsedRealtime()))
    assertEquals("Hot Cross Buns · 1/17. Next D4", s.readout.contentDescription.toString())
    s.advanceTo(beat - 20)
    assertEquals("Hot Cross Buns · 1/17. Play D4", s.readout.contentDescription.toString())
    s.controller.pause().stop().destroy()
  }

  @Test fun stepByStepWaitsAtEachNoteForItsKeyAndNothingIsMissed() {
    val s = Studio()
    s.start("Hot Cross Buns", SongHand.LEFT, SongPace.STEP)
    val game = s.run
    assertTrue(game.waits)
    assertEquals(75, game.bpm)
    assertEquals(s.text(R.string.song_instructions_step), s.status)
    val chips = s.chips
    val badges = s.badges
    val landing = Vector3(s.along(4), s.where.blackUp, -s.where.gate)
    // E D C: the left hand has its little finger on C, so it starts on its third.
    assertEquals(listOf(3), badges.filter { it.value.isEnabled() }.keys.toList())
    val first = game.due[0]
    val second = game.due[1] - first
    // Four seconds after it was due the first note is still where it landed, on the hit line, and the song has not moved on.
    s.advanceTo(first + 4000)
    assertTrue(chips[0].isEnabled())
    near(landing, chips[0].getPose().translation, .0015f)
    assertTrue(game.due[0] >= first + 3980)
    assertEquals(second, game.due[1] - game.due[0])
    assertEquals(0, game.nextExpired)
    assertEquals("Hot Cross Buns · 0/17. Play E4 · left 3", s.readout.contentDescription.toString())
    // Left alone for two minutes it still waits, but no longer holds the display on. The next key played holds it again.
    val display = s.button
    assertTrue(display.keepScreenOn)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.IDLE_MS)
    assertFalse(display.keepScreenOn)
    assertTrue(chips[0].isEnabled() && s.songs.active)
    near(landing, chips[0].getPose().translation, .0015f)
    val parkedHub = s.hub.getPose()
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertEquals(parkedHub, s.hub.getPose())
    // The wrong key gets its cross and the note goes on waiting.
    s.activity.playStudioKey(0, 0)
    assertTrue(display.keepScreenOn)
    assertTrue(getField<GltfModelEntity>(s.view, "retry").isEnabled())
    assertEquals("Wrong key · 0/17. Play E4 · left 3", s.readout.contentDescription.toString())
    s.advanceTo(SystemClock.elapsedRealtime() + 1000)
    assertTrue(chips[0].isEnabled())
    assertEquals(0, game.matched)
    // The right one, and the next note sets off from where it was.
    s.activity.playStudioKey(4, 2)
    assertFalse(chips[0].isEnabled())
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.contains("Right key · 1/17"))
    assertEquals(listOf(4), badges.filter { it.value.isEnabled() }.keys.toList())
    val at = SystemClock.elapsedRealtime()
    assertTrue(game.due[1] - at in second - 20..second + 20)
    s.advanceTo(game.due[1] - 100)
    assertTrue(chips[1].isEnabled())
    // On its way down to D: not there yet.
    assertTrue(chips[1].getPose().translation.z < landing.z && chips[1].getPose().translation.y > landing.y)

    // Every note found, however slowly: all of them played, none missed, and no best to beat in a song that waits.
    for ((i, note) in game.chart.notes.withIndex()) {
      if (game.hit(i)) continue
      s.advanceTo(game.due[i] + 700)
      assertFalse(s.readout.contentDescription.contains("Missed"))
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
    assertNotNull(s.root.parent)
    assertEquals("Hot Cross Buns. Traditional · 1 of ${SongChart.library.size}", s.deck.contentDescription.toString())
    assertEquals(s.text(R.string.song_close), s.button.text.toString())
    s.controller.pause().stop().destroy()
  }

  @Test fun theBestTimeThroughIsRememberedAndShownOnTheButtonThatPlaysAtThatPace() {
    val s = Studio()
    val chart = s.song("Hot Cross Buns")
    s.start(chart.title, SongHand.NONE, SongPace.FULL)
    assertEquals(100, s.run.bpm)
    // No finger numbers were asked for.
    assertTrue(s.badges.values.none { it.isEnabled() })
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
    assertEquals(listOf(0, 0, 3), getField<List<Int>>(s.deck, "paceStars"))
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
    assertEquals(listOf(0, 3, 0), getField<List<Int>>(s.deck, "paceStars"))
    // Nine tenths of the tempo is another thing to have played it at: no stars there yet, and no best.
    s.playWing.speed.performClick()
    assertEquals(90, kept.getInt("practiceSpeed", 0))
    assertEquals("Practice" to "90 BPM", s.paceLines[1])
    assertEquals(listOf(0, 0, 0), getField<List<Int>>(s.deck, "paceStars"))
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
    assertEquals(listOf(0, 2, 0), getField<List<Int>>(s.deck, "paceStars"))
    repeat(3) { s.playWing.speed.performClick() }
    assertEquals(75, kept.getInt("practiceSpeed", 0))
    assertEquals("Practice" to "75 BPM · best 17/17", s.paceLines[1])
    assertEquals(listOf(0, 3, 0), getField<List<Int>>(s.deck, "paceStars"))
    // Full tempo is one speed, whatever practice is set to.
    assertEquals(0, s.songs.stars(chart, SongPace.FULL))
    s.controller.pause().stop().destroy()
  }

  @Test fun aRealSongUsesItsCalibratedOctaveAndDeviceEventTimeAndRestoresTheGuide() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.midi.onDevicesChanged(listOf("MIDI piano"))
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)),
      GuidePoint(60, Vector3(.10f, .81f, -.6645f)))!!
    setField(guide, "span", span)
    s.click(R.id.studioSongs)
    assertTrue(s.songs.active && s.wheel.open)
    // The runway is where C was played, turned to the board: here the keys run away along -Z, and the
    // player sits at +X. The hit line is 80 mm further up the keys than the front edge, and the
    // hub another 165 mm beyond that, over the back of the piano and 100 mm above the keys.
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
    assertEquals(-1f, (s.root.getPose().rotation * Vector3.Right).z, .0001f)
    assertEquals(s.root.getPose(), s.stage.getPose())
    assertTrue(s.where.adjustable)
    assertEquals(.080f, s.where.gate, 0f)
    fun inRoom(entity: Entity) = s.root.getPose().transformPoint(entity.getPose().translation)
    assertEquals(.10f - .080f, inRoom(s.pads[0]).x, .0005f)
    // Up among the black keys a C is the strip of it to the left of C sharp: four and a half millimetres
    // to the left of where the middle of its front is, which is where it was held.
    assertEquals(-.50f + .1934f * pitch, inRoom(s.pads[0]).z, .0002f)
    assertEquals(.10f - .245f, inRoom(s.hub).x, .0005f)
    // Every black key of the octave is outlined, in the row its notes land in: C sharp and E flat, then
    // F sharp, A flat and B flat, each where a piano has it and not over the crack between its white keys.
    assertEquals(5, shown(s.outlines))
    for ((index, at) in listOf(.4034f, 1.5966f, 3.3549f, 4.5f, 5.6451f).withIndex())
      assertEquals(-.50f - at * pitch, inRoom(s.outlines[index]).z, .0001f)
    for (outline in s.outlines) assertEquals(.10f - .080f - SongPlacement.BLACK_BACK, inRoom(outline).x, .0005f)
    // At the wheel the hub is over the middle of the keys lined up, whichever of them the song is played on.
    assertEquals(-.50f - 3.5f * pitch, inRoom(s.hub).z, .0005f)
    // The board climbs a centimetre over its seven keys, and the hub is over the middle of them.
    assertEquals(.802f + .100f + 3.5f * .01f / 7, inRoom(s.hub).y, .0005f)
    // The sign and the cards are in the same place, in plain metres.
    near(s.view.hubOnStage, s.hub.getPose().translation, .0001f)
    near(s.view.hubOnStage + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panels[0].getPose().translation)

    // On measured keys the left wing exposes Adjust right away for nudging the hit line and runway.
    val settings = s.activity.getSharedPreferences("songs", 0)
    assertEquals(View.VISIBLE, s.visuals.adjust.visibility)
    assertEquals(View.GONE, s.deck.further.visibility)
    assertFalse(s.deck.adjusting)
    s.turnPage(s.visuals.adjust)
    assertTrue(s.deck.adjusting)
    assertEquals(listOf(View.GONE, View.GONE, View.VISIBLE, View.VISIBLE, View.VISIBLE),
      listOf(s.deck.paces[0], s.deck.close, s.deck.further, s.deck.reset, s.deck.adjusted).map { it.visibility })
    assertEquals("Hit line 80 mm up the keys · moved 0 mm", getField<String>(s.deck, "adjustLine"))
    // The page's places to tap are as large as the others, and apart.
    val nudging = getField<Map<View, android.graphics.RectF>>(s.deck, "places").filterKeys { it.visibility == View.VISIBLE }
    assertEquals(6, nudging.size)
    for ((view, at) in nudging) for ((other, there) in nudging) if (other !== view) assertFalse(android.graphics.RectF.intersects(at, there))
    // Five millimetres further up the keys at a tap: the landing places, the hub and the wheel all go with the line.
    s.deck.further.performClick()
    assertEquals(.085f, s.where.gate, 0f)
    assertEquals(85, settings.getInt("gate", 0))
    assertEquals(.10f - .085f, inRoom(s.pads[0]).x, .0005f)
    assertEquals(.10f - .085f - SongPlacement.BLACK_BACK, inRoom(s.outlines[0]).x, .0005f)
    assertEquals(.10f - .250f, inRoom(s.hub).x, .0005f)
    near(s.view.hubOnStage + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panels[0].getPose().translation)
    assertEquals("Hit line 85 mm up the keys · moved 0 mm", getField<String>(s.deck, "adjustLine"))
    // Two millimetres along the keys at a tap, to the player's right: along the board, away from the low C.
    s.deck.right.performClick()
    assertEquals(2, settings.getInt("slide", 0))
    assertEquals(-.502f, s.root.getPose().translation.z, .0001f)
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(s.root.getPose(), s.stage.getPose())
    assertEquals("Hit line 85 mm up the keys · moved 2 mm", getField<String>(s.deck, "adjustLine"))
    // Neither goes further than could be meant: the line stays on the keys, and the runway within a key of where it was measured.
    repeat(20) { s.deck.nearer.performClick() }
    assertEquals(.040f, s.where.gate, 0f)
    repeat(40) { s.deck.further.performClick() }
    assertEquals(.125f, s.where.gate, 0f)
    repeat(30) { s.deck.left.performClick() }
    assertEquals(-24, settings.getInt("slide", 0))
    assertEquals(-.476f, s.root.getPose().translation.z, .0001f)
    // It is all remembered: closed and opened again, the line is where it was put.
    s.turnPage(s.deck.adjusted)
    assertFalse(s.deck.adjusting)
    assertEquals(View.VISIBLE, s.deck.paces[0].visibility)
    s.click(R.id.studioSongs)
    assertFalse(s.songs.active)
    s.click(R.id.studioSongs)
    assertEquals(.125f, s.where.gate, 0f)
    assertEquals(-.476f, s.root.getPose().translation.z, .0001f)
    // One tap on Reset brings the hit line and sideways shift right back to alignment defaults.
    s.turnPage(s.visuals.adjust)
    s.deck.reset.performClick()
    s.turnPage(s.deck.adjusted)
    assertEquals(.080f, s.where.gate, 0f)
    assertEquals(0, settings.getInt("slide", 0))
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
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
    assertFalse(getField<GltfModelEntity>(s.view, "retry").isEnabled())

    s.choose("Ah, vous dirai-je, maman", SongHand.NONE)
    s.play(SongPace.FULL)
    val game = s.run
    assertEquals(104, game.bpm)
    assertEquals(48, game.baseMidi)
    val cue = s.panel.getPose().translation
    assertEquals(SongRunway.CUE_WHITE * pitch, cue.x, .0001f)
    assertEquals(-(.080f + SongLane.HUB_BACK + SongRunway.CUE_BACK), cue.z, .0001f)
    assertTrue(cue.y < s.view.hubOnStage.y && cue.y > s.where.blackUp * s.where.scale)
    assertNull(getField<GltfModelEntity?>(s.view, "badge"))
    assertTrue(DiagLog.shared().text().contains("Ah, vous dirai-je, maman, 104 BPM, base MIDI 48, 42 notes, fingers none, hit line 80 mm up the keys"))
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
    val scene = getField<Session>(s.songs, "session").scene
    val perception = callInstanceMethod<Any>(scene.perceptionSpace, "getRtScenePose\$scenecore")
    val drawing = callInstanceMethod<Any>(scene.activitySpace, "getRtEntity")
    fun move(x: Float) = callInstanceMethod<Unit>(perception, "setActivitySpacePose",
      ClassParameter.from(Pose::class.java, Pose(Vector3(x, 0f, 0f))))
    move(.20f)
    assertSame(scene.activitySpace, s.root.parent)
    callInstanceMethod<Unit>(drawing, "onOriginChanged")
    s.clock.idleFor(Duration.ofMillis(32))
    assertEquals(.30f, s.root.getPose().translation.x, .0001f)
    // What is read and tapped goes with the keys too.
    assertEquals(s.root.getPose(), s.stage.getPose())
    move(.25f) // Some glasses update the reference space silently.
    s.advanceTo(game.firstBeat + 250)
    assertEquals(.35f, s.root.getPose().translation.x, .0001f)
    assertSame(game, s.run)
    val cross = getField<GltfModelEntity>(s.view, "retry")
    assertFalse(cross.isEnabled()) // A missed onset is not a wrong keypress.
    s.midi.onNoteOn(72, 90, "MIDI piano", game.firstBeat)
    assertFalse(cross.isEnabled()) // Outside the measured range. Never fold it down to C3.
    s.midi.onNoteOn(60, 90, "MIDI piano", game.firstBeat)
    assertTrue(cross.isEnabled())
    // The C above, where the strip of it is: a fifth of a key to the left of its middle, flush on the white keys.
    near(Vector3(6.8066f * pitch, .004f + 6.8066f * s.where.risePerKey, -.080f), cross.getPose().translation, .0001f)
    assertEquals(0, game.matched)
    // What the cue says of it is in the colour the key answered in: coral for a wrong key, green for one in time.
    s.advanceTo(game.firstBeat + 260)
    assertEquals(KeyboardPromptView.CORAL, s.view.labelTone)
    s.midi.onNoteOn(48, 90, "MIDI piano", game.firstBeat + 5)
    assertEquals(1, game.perfect)
    assertEquals(2, game.extra)
    s.advanceTo(game.firstBeat + 270)
    assertEquals(KeyboardPromptView.MINT, s.view.labelTone)
    // At a real piano the keys played get what they get in a round: a cross above the wrong one, the burst above one on time.
    fun struck(kind: Strike) = getField<List<Any>>(getField<Any>(guide, "effects"), "glyphs")
      .filter { getField<Strike>(it, "kind") == kind && getField<GltfModelEntity>(it, "entity").isEnabled() }
      .map { getField<Int>(it, "midi") }
    assertEquals(listOf(72, 60), struck(Strike.WRONG)) // The C above the song as well: it was a wrong key, and is where it was played.
    assertEquals(listOf(48), struck(Strike.RIGHT))
    // The playing finds the keys 8 mm along from where they were lined up: the lanes go with them, and the song goes on.
    val (lowC, highC) = span.ends
    val along = Vector3(.008f, 0f, 0f)
    org.robolectric.util.ReflectionHelpers.setField(guide, "span", KeyboardSpan.measure(GuidePoint(lowC.midi, lowC.tip + along), GuidePoint(highC.midi, highC.tip + along)))
    val was = s.root.getPose().translation
    s.songs.keysMoved()
    assertEquals(was.x + .008f, s.root.getPose().translation.x, .0005f)
    assertEquals(was.z, s.root.getPose().translation.z, .0005f)
    assertSame(game, s.run)
    org.robolectric.util.ReflectionHelpers.setField(guide, "span", span)
    s.midi.onDevicesChanged(emptyList())
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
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
    assertEquals("Ode to Joy · 72 BPM. Play any key to start", s.readout.contentDescription.toString())
    assertEquals(s.text(R.string.song_stop), s.button.text.toString())
    // Its keys are laid out, the finger to start with lies on its key, and that key is marked. Nothing
    // moves: no count, no notes, and the hub rests, for as long as the player takes to get there.
    assertEquals(5 to 5, shown(s.pads) to shown(s.rays))
    assertEquals(listOf(3), s.badges.filter { it.value.isEnabled() }.keys.toList())
    val brackets = getField<GltfModelEntity>(s.view, "brackets")
    assertTrue(brackets.isEnabled())
    near(Vector3(s.along(4), s.where.blackUp + .001f, -s.where.gate), brackets.getPose().translation)
    assertEquals(1f, brackets.getScale(), 0f)
    s.advanceTo(SystemClock.elapsedRealtime() + 100)
    val hub = s.hub.getPose()
    s.advanceTo(SystemClock.elapsedRealtime() + 8000)
    assertTrue(s.armed)
    assertSame(laid, s.run)
    assertEquals(0, shown(s.chips))
    assertEquals(hub, s.hub.getPose())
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
    assertFalse(getField<GltfModelEntity>(s.view, "success").isEnabled())
    assertEquals("Count in · 4. Next E4 · right 3", s.readout.contentDescription.toString())
    assertEquals(s.text(R.string.song_instructions), s.status)
    assertTrue(DiagLog.shared().text().contains("Ode to Joy counted in at a key played"))
    // During the count-in the brackets pulse gently on the first key, then close on each note as it lands.
    s.advanceTo(game.started + 200)
    assertTrue(brackets.isEnabled())
    val pulse = brackets.getScale()
    assertTrue(pulse > 1f)
    s.advanceTo(game.started + 450)
    assertTrue(brackets.getScale() < pulse)
    assertNotEquals(hub, s.hub.getPose())
    s.advanceTo(game.firstBeat - 300)
    assertTrue(brackets.isEnabled())
    s.playThrough()
    assertEquals("3 stars. Ode to Joy. 30/30 played · 30 in time · 30 in a row", s.readout.contentDescription.toString())

    // Again waits in the same way. Left laid out with nobody at the keys, it lets the display rest, and
    // the Songs button puts it away.
    s.tap(s.again)
    assertTrue(s.armed)
    assertEquals("Ode to Joy · 72 BPM. Play any key to start", s.readout.contentDescription.toString())
    assertTrue(s.button.keepScreenOn)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.IDLE_MS + 100)
    assertFalse(s.button.keepScreenOn)
    assertTrue(s.armed && s.songs.active)
    s.click(R.id.studioSongs)
    assertFalse(s.armed)
    assertTrue(s.wheel.open)
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertTrue(DiagLog.shared().text().contains("Ode to Joy put away before a key was played"))
    // A song that waits for each note needs no such start: it waits at its first note anyway.
    s.play(SongPace.STEP, ready = false)
    assertFalse(s.armed)
    assertTrue(s.readout.contentDescription.toString().startsWith("Count in"))
    // In the other way of showing the notes it is the same, and the mark on the first key goes when the song begins.
    s.tap(s.stop)
    s.visuals.path.performClick()
    s.play(SongPace.FULL, ready = false)
    assertTrue(s.armed && brackets.isEnabled())
    assertFalse(s.hub.isEnabled())
    s.ready()
    s.advanceTo(s.run.started + 50)
    assertTrue(brackets.isEnabled() && brackets.getScale() > 1f)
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
    assertEquals("Listening · Mary Had a Little Lamb. Next E4", s.readout.contentDescription.toString())
    assertFalse(s.wheel.open)
    assertNull(s.songs.playing())
    // A key played along with it is neither right nor wrong.
    val check = getField<GltfModelEntity>(s.view, "success")
    val cross = getField<GltfModelEntity>(s.view, "retry")
    s.advanceTo(game.due[0] - 30)
    s.activity.playStudioKey(1, -1)
    s.activity.playStudioKey(4, 2)
    assertEquals(0 to 0, game.matched to game.extra)
    assertFalse(check.isEnabled() || cross.isEnabled())
    assertTrue(s.chips[0].isEnabled())
    // Each note is played for the listener as it lands, and its key marked.
    s.advanceTo(game.due[0] + 10)
    assertEquals(1, game.matched)
    assertTrue(check.isEnabled())
    near(Vector3(s.along(4), s.where.blackUp + .004f, -s.where.gate), check.getPose().translation)
    assertFalse(s.chips[0].isEnabled())
    assertEquals("Listening · Mary Had a Little Lamb. Next D4", s.readout.contentDescription.toString())
    s.advanceTo(game.due[1] + 10)
    assertEquals(2 * pitch / 2, check.getPose().translation.x, .0001f)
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
    assertEquals(5, shown(s.pads))
    // The parts go round at a tap: each of four bars, then the whole song again.
    s.deck.part.performClick()
    assertEquals("Part 1 of 2, bars 1–4", s.deck.part.contentDescription.toString())
    assertEquals("Ode to Joy. Part 1 of 2 · bars 1–4", s.deck.contentDescription.toString())
    // Nothing is kept of a part: no best and no stars on the buttons that play it.
    assertEquals(listOf(-1, -1, -1), getField<List<Int>>(s.deck, "paceStars"))
    assertEquals("Practice" to "72 BPM", s.paceLines[1])
    s.deck.part.performClick()
    assertEquals("Part 2 of 2, bars 5–8", s.deck.part.contentDescription.toString())
    s.deck.part.performClick()
    assertEquals("Whole song", s.deck.part.contentDescription.toString())
    assertEquals("Ode to Joy. Beethoven · 4 of ${SongChart.library.size}", s.deck.contentDescription.toString())
    assertEquals(listOf(0, 0, 0), getField<List<Int>>(s.deck, "paceStars"))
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
    assertEquals(listOf(3), s.badges.filter { it.value.isEnabled() }.keys.toList())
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
    assertEquals(5, shown(s.pads))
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
    assertEquals(4, shown(s.pads))
    // And it is that song which is at the front of the wheel afterwards.
    s.tap(s.stop)
    assertEquals(1, s.wheel.chosen)
    // The just-played songs are neighbors on the wheel. Next at the result still follows the book.
    s.advanceTo(SystemClock.elapsedRealtime() + PanelTaps.GAP_MS)
    s.deck.next.performClick()
    assertSame(SongChart.library.first(), SongChart.library[s.wheel.chosen])
    s.pickFromList(SongChart.library.lastIndex)
    s.settle()
    s.play(SongPace.STEP)
    val last = s.run
    assertSame(SongChart.library.last(), last.chart)
    s.playThrough()
    s.tap(s.next)
    assertSame(SongChart.library.first(), s.run.chart)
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
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.contains("On time"))
    assertTrue(s.readout.contentDescription.contains("10 in a row"))
    s.advanceTo(run.due[10])
    assertEquals(1, cheers)
    s.controller.pause().stop().destroy()
  }

  @Test fun goldStarsOpenBesideTheCheckOnlyAtTenAndTwentyOnVirtualLanes() {
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().putBoolean("parallelLanes", true).commit()
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.FULL)
    val game = s.run
    val stars = getField<Array<GltfModelEntity>>(s.view, "streakStars")
    val check = getField<GltfModelEntity>(s.view, "success")
    assertEquals(2, stars.size)
    for (i in 0 until 20) {
      s.advanceTo(game.due[i])
      val midi = game.baseMidi + game.chart.notes[i].semitone
      s.songs.press(midi, game.due[i])
      if (i == 9 || i == 19) {
        assertTrue(check.isEnabled())
        assertTrue(stars.all { it.isEnabled() })
        val x = s.where.contact(midi)!!.translation.x
        val left = stars.first().getPose().translation.x
        assertTrue(left < x && stars.last().getPose().translation.x > x)
        s.advanceTo(game.due[i] + 100)
        assertTrue(stars.first().getPose().translation.x < left)
        s.advanceTo(game.due[i] + 450)
      }
      assertTrue(stars.none { it.isEnabled() })
    }
    s.controller.pause().stop().destroy()
  }

  @Test fun aSlipRestartsTheCountAndStillStarsClearEvenWhileWaiting() = withReducedMotion {
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().putBoolean("parallelLanes", true).commit()
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.STEP)
    val game = s.run
    val stars = getField<Array<GltfModelEntity>>(s.view, "streakStars")
    s.advanceTo(game.firstBeat)
    for (i in 0 until 21) {
      if (i == 1) s.songs.press(game.baseMidi + 6, SystemClock.elapsedRealtime())
      s.songs.press(game.baseMidi + game.chart.notes[i].semitone, SystemClock.elapsedRealtime())
      if (i == 10) {
        assertTrue(stars.all { it.isEnabled() })
        val poses = stars.map { it.getPose() }
        s.advanceTo(SystemClock.elapsedRealtime() + 100)
        assertEquals(poses, stars.map { it.getPose() })
        s.advanceTo(SystemClock.elapsedRealtime() + 400)
      }
      assertEquals(if (i == 20) 2 else 0, stars.count { it.isEnabled() })
      s.advanceTo(SystemClock.elapsedRealtime() + 90)
    }
    s.songs.stop()
    assertTrue(stars.none { it.isEnabled() })
    s.controller.pause().stop().destroy()
  }

  @Test fun aRunOfRightKeysIsCountedAtTheKeysAndTheHubLeapsAtEveryTenth() {
    val s = Studio()
    s.start("Mary Had a Little Lamb", SongHand.NONE, SongPace.FULL)
    val game = s.run
    fun play(i: Int, late: Long = 0) {
      s.advanceTo(game.due[i] + late)
      val note = game.chart.notes[i].semitone
      s.activity.playStudioKey(note, StudioKeys.whiteIndex(note))
    }
    for (i in 0 until 4) play(i)
    assertEquals("On time · 4/26. Next E4", s.readout.contentDescription.toString())
    // Five in a row are worth a word.
    play(4)
    assertEquals("On time · 5/26 · 5 in a row. Next E4", s.readout.contentDescription.toString())
    // A wrong key ends the run.
    s.activity.playStudioKey(6, -1)
    assertEquals("Wrong key · 5/26. Next E4", s.readout.contentDescription.toString())
    // A tenth of a second late is slightly late: in time all the same, and the run goes on.
    for (i in 5 until 14) play(i, late = 110)
    assertEquals("Slightly late · 14/26 · 9 in a row. Next D4", s.readout.contentDescription.toString())
    s.advanceTo(game.due[14] - 100)
    assertTrue(s.hub.getScale() < 1.35f)
    // At the tenth the hub leaps: further than it swells for a note setting out, and for longer.
    play(14)
    s.advanceTo(SystemClock.elapsedRealtime() + 16)
    assertTrue(s.hub.getScale() > 1.6f)
    s.advanceTo(SystemClock.elapsedRealtime() + 200)
    assertTrue(s.hub.getScale() > 1.3f)
    s.advanceTo(SystemClock.elapsedRealtime() + 300)
    assertTrue(s.hub.getScale() < 1.35f)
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
    assertEquals("Ode to Joy. Beethoven · 4 of ${SongChart.library.size}", s.deck.contentDescription.toString())
    assertEquals(listOf(0, 0, 3), getField<List<Int>>(s.deck, "paceStars"))
    assertEquals(3, s.cards.single { it.chosen }.stars)
    assertTrue(s.cards.filter { !it.chosen }.all { it.stars == 0 })
    // The list of every song has them too, and marks the song that is at the front.
    s.turnPage(s.deck.all)
    val stars = getField<Function1<SongChart, Int>>(s.wheel.index, "stars")
    assertEquals(listOf(0, 0, 0, 3), SongChart.library.take(4).map { stars(it) })
    assertEquals(3, getField<Int>(s.wheel.index, "selected"))
    s.controller.pause().stop().destroy()
  }

  @Test fun theKeyToPlayNextIsLitAsAWholeKeyAndThePlayedOneGreenOrRed() {
    val s = Studio()
    s.start("Mary Had a Little Lamb", SongHand.NONE, SongPace.STEP)
    val next = getField<Array<GltfModelEntity>>(s.view, "nextKeys")
    val played = getField<Array<GltfModelEntity>>(s.view, "playedKeys")
    s.advanceTo(SystemClock.elapsedRealtime() + 50)
    // The song starts on E: the front of that white key is lit, in its own shape, just above the key.
    val e = s.where.base + 4
    assertTrue(next[0].isEnabled() && !next[1].isEnabled())
    near(s.where.key(e)!!.translation, next[0].getPose().translation)
    assertEquals(SongPlacement.KEY_LIFT, s.where.key(e)!!.translation.y - s.where.key(e)!!.translation.x / pitch * s.where.risePerKey, 1e-5f)
    // A black key is lit along its top, up where black keys stand.
    assertTrue(s.where.key(s.where.base + 6)!!.translation.y > s.where.key(e)!!.translation.y + .005f)
    assertNull(s.where.key(s.where.midiRange.last + 1))
    // The wrong key, F sharp: that black key shows red beside the one still wanted, for half a second.
    s.advanceTo(s.run.due[0])
    s.activity.playStudioKey(6, -1)
    assertEquals(listOf(false, false, false, true), played.map { it.isEnabled() })
    assertTrue(next[0].isEnabled())
    s.advanceTo(SystemClock.elapsedRealtime() + SongRunway.PLAYED_BAD_MS + 40)
    assertEquals(0, shown(played))
    // The right one flashes green, and the light for the next key moves on to D.
    s.activity.playStudioKey(4, StudioKeys.whiteIndex(4))
    assertEquals(listOf(true, false, false, false), played.map { it.isEnabled() })
    s.advanceTo(SystemClock.elapsedRealtime() + 60)
    near(s.where.key(s.where.base + 2)!!.translation, next[0].getPose().translation)
    s.advanceTo(SystemClock.elapsedRealtime() + SongRunway.PLAYED_OK_MS)
    assertEquals(0, shown(played))
    s.controller.pause().stop().destroy()
  }

  @Test fun notesComeStraightDownTheirOwnKeysUnlessThePlayerAsksForTheHub() {
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().remove("parallelLanes").commit()
    val s = Studio()
    s.click(R.id.studioSongs)
    assertTrue(callInstanceMethod<Boolean>(s.songs, "getParallel"))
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

  @Test fun keysSettlingMidSongMovesTheRunwayWithoutAbortingTheSong() {
    val songPrefs = RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0)
    for (parallel in listOf(false, true)) {
      songPrefs.edit().putBoolean("parallelLanes", parallel).commit()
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
      val was = s.root.getPose().translation
      s.songs.keysMoved()
      assertEquals(was.x + .008f, s.root.getPose().translation.x, .0005f)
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

  @Test fun quickCorrectionsKeepTwoLocalMarksAndOnlyOneVerdictPerKey() = withReducedMotion {
    val s = Studio()
    s.start("Ode to Joy", SongHand.NONE, SongPace.STEP)
    val view = s.view
    val game = s.run
    val at = game.firstBeat
    s.advanceTo(at)
    val check = getField<GltfModelEntity>(view, "success")
    val cross = getField<GltfModelEntity>(view, "retry")
    val lights = getField<Array<GltfModelEntity>>(view, "playedKeys")
    view.feedback(62, false, at)
    view.feedback(64, true, at + 60)
    view.feedback(1, false, at + 61)
    view.draw(game, at + 100, false)
    assertTrue(check.isEnabled() && cross.isEnabled())
    assertEquals(s.where.contact(62), cross.getPose())
    assertEquals(s.where.contact(64), check.getPose())
    assertEquals(listOf(true, false, true, false), lights.map { it.isEnabled() })
    view.draw(game, at + 235, false)
    assertTrue(check.isEnabled())
    assertFalse(cross.isEnabled())
    assertEquals(1, lights.count { it.isEnabled() })
    view.feedback(64, false, at + 245)
    assertFalse(check.isEnabled())
    assertTrue(cross.isEnabled())
    view.feedback(64, true, at + 260)
    assertFalse(cross.isEnabled())
    repeat(12) { view.feedback(if (it % 2 == 0) 61 else 62, false, at + 270 + it) }
    assertEquals(2, lights.count { it.isEnabled() })
    view.draw(game, at + 900, false)
    assertTrue(lights.none { it.isEnabled() })
    assertFalse(check.isEnabled() || cross.isEnabled())
    view.feedback(64, true, at + 910)
    view.hide()
    assertFalse(check.isEnabled())
    assertTrue(lights.none { it.isEnabled() })
    s.controller.pause().stop().destroy()
  }

  @Test fun threeStarFinishFiresCelebrationCallbackAndObsidianCardsRenderCleanly() {
    val s = Studio()
    val finished = mutableListOf<Pair<Int, Int>>()
    s.songs.onFinishStars = { stars, base -> finished += stars to base }
    s.start("Hot Cross Buns", SongHand.NONE, SongPace.FULL)
    val game = s.run
    // Landing pad pulses on contact and settles smoothly on subsequent frames.
    s.advanceTo(game.due[0])
    s.activity.playStudioKey(game.chart.notes[0].semitone, StudioKeys.whiteIndex(game.chart.notes[0].semitone))
    val pads = getField<Map<Int, GltfModelEntity>>(s.view, "padBySemitone")
    val hitPad = pads.getValue(game.chart.notes[0].semitone)
    s.advanceTo(game.due[0] + 40)
    assertTrue("landing pad swells after hit", hitPad.getScale() > 1.05f)
    s.advanceTo(game.due[0] + 240)
    assertEquals(1f, hitPad.getScale(), .001f)
    // Finish remaining notes cleanly for 3 stars.
    for (i in 1 until game.chart.notes.size) {
      s.advanceTo(game.due[i])
      val note = game.chart.notes[i]
      s.activity.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
    }
    s.advanceTo(game.end + 40)
    assertEquals(listOf(3 to game.baseMidi), finished)
    // Verify Obsidian Glass SongReadout & SongCard custom drawing execute cleanly with progress & melodic contour.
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

  @Test fun twoMidiVelocitiesLiftSparksIndependentlyWithoutChangingTheVerdict() {
    val s = Studio()
    s.start("Ode to Joy (Two Hands)", SongHand.NONE, SongPace.FULL)
    val game = s.run
    val now = game.firstBeat
    s.advanceTo(now)
    fun sparks(name: String) = getField<Array<GltfModelEntity>>(getField<Any>(s.view, name), "sparks")
    val left = sparks("leftHitPulse")
    val right = sparks("hitPulse")
    s.midi.onNoteOn(game.baseMidi, 10, "MIDI piano", now)
    s.midi.onNoteOn(game.baseMidi + 16, 127, "MIDI piano", now)
    assertEquals(2, game.perfect)
    assertEquals(2, shown(left))
    assertEquals(2, shown(right))
    s.view.draw(game, now + 90, true)
    val peak = right.first().getPose()
    assertTrue(peak.translation.y > left.first().getPose().translation.y + .007f)
    s.view.feedback(game.baseMidi + 16, true, now + 90, SongRun.Mark.PERFECT, velocity = 999)
    s.view.draw(game, now + 180, true)
    assertEquals(peak, right.first().getPose())
    assertEquals(0, shown(left))
    s.view.draw(game, now + 185, false)
    assertEquals(0, shown(right))
    s.view.feedback(game.baseMidi, true, now + 190, SongRun.Mark.PERFECT)
    s.view.draw(game, now + 200, true)
    assertEquals(0, shown(left))
    s.view.feedback(game.baseMidi, true, now + 210, SongRun.Mark.PERFECT, velocity = 70)
    s.view.draw(game, now + 210, false)
    assertEquals(0, shown(left))
    s.songs.stop()
    assertTrue(DiagLog.shared().text().contains("MIDI velocity 10..127"))
    s.controller.pause().stop().destroy()
  }

  @Test fun eachHandGetsItsOwnTimingRingAndTheHeldStripDrainsAtTheGate() {
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().putBoolean("parallelLanes", true).commit()
    val s = Studio()
    s.start("Ode to Joy (Two Hands)", SongHand.NONE, SongPace.FULL)
    val game = s.run
    val now = game.firstBeat
    s.advanceTo(now)
    val view = s.view
    fun accents(name: String) = getField<Map<String, GltfModelEntity>>(getField<Any>(view, name), "accents")
    val left = accents("leftHitPulse")
    val right = accents("hitPulse")
    val strips = getField<Array<GltfModelEntity>>(getField<Any>(view, "holds"), "all")
    assertEquals(0, shown(strips))
    s.songs.press(game.baseMidi, now)
    s.songs.press(game.baseMidi + 16, now - 100)
    assertTrue(left.getValue("song_perfect").isEnabled())
    val early = right.getValue("song_early")
    assertTrue(early.isEnabled())
    val length = shown(strips)
    assertTrue(length >= 4)
    view.draw(game, now + 100, true)
    assertTrue(early.getScale() > 1f)
    view.feedback(game.baseMidi + 16, true, now + 120, SongRun.Mark.LATE)
    assertFalse(early.isEnabled())
    assertTrue(right.getValue("song_late").isEnabled())
    view.draw(game, now + 400, true)
    assertTrue((left.values + right.values).none { it.isEnabled() })
    view.draw(game, now + game.timeFor(3), true)
    assertTrue(shown(strips) in 1 until length)
    view.feedback(game.baseMidi, true, now + 1100, SongRun.Mark.PERFECT, phrase = true)
    view.draw(game, now + 1160, false)
    assertTrue(left.getValue("song_phrase").isEnabled())
    assertEquals(1f, left.getValue("song_phrase").getScale(), .001f)
    view.feedback(game.baseMidi, true, now + 1200) // Listen uses a plain check.
    assertTrue(left.values.none { it.isEnabled() })
    view.feedback(game.baseMidi, true, now + 1210, SongRun.Mark.PERFECT)
    view.hide()
    assertTrue(left.values.none { it.isEnabled() })
    assertEquals(0, shown(strips))
    s.controller.pause().stop().destroy()
  }

  @Test fun twoHandSongsColourLanesByHandAndLightBothHandsOnChords() {
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().putBoolean("parallelLanes", true).commit()
    val s = Studio()
    s.choose("Ode to Joy (Two Hands)", SongHand.RIGHT)
    assertTrue(s.deck.contentDescription.toString().contains("Two hands"))
    // Two-hand songs use the dedicated hand-coloured pad pools rather than single-line pads.
    val twoHandMarks = getField<Array<Any>>(s.view, "twoHandMarks")
    val leftWhitePads = getField<Array<GltfModelEntity>>(twoHandMarks[0], "pads")
    val rightWhitePads = getField<Array<GltfModelEntity>>(twoHandMarks[2], "pads")
    assertEquals(0, shown(s.whitePads))
    assertEquals(4, shown(leftWhitePads)) // C, E, F, G in lower octave
    assertEquals(5, shown(rightWhitePads)) // C, D, E, F, G in upper octave

    // Play Step by step: both hands light simultaneously on the opening chord (LH C4 + RH E5 on virtual board).
    s.play(SongPace.STEP)
    val game = s.run
    assertTrue(game.chart.twoHands)
    assertEquals(s.text(R.string.song_instructions_two_hands_step), s.status)
    val leftChips = getField<Array<GltfModelEntity>>(s.view, "leftChips")
    val leftNextKeys = getField<Array<GltfModelEntity>>(s.view, "leftNextKeys")
    val rightNextKeys = getField<Array<GltfModelEntity>>(s.view, "nextKeys")
    val leftBrackets = getField<GltfModelEntity>(s.view, "brackets")
    val rightBrackets = getField<GltfModelEntity>(s.view, "rightBrackets")
    val leftBadges = getField<Map<Int, GltfModelEntity>>(s.view, "leftFingerBadges")
    val twoBars = getField<Array<GltfModelEntity>>(getField<Any>(s.view, "twoBarlines"), "all")
    val oneBars = getField<Array<GltfModelEntity>>(getField<Any>(s.view, "barlines"), "all")
    val leftRibbons = getField<Array<GltfModelEntity>>(getField<Array<Any>>(s.view, "ribbons")[2], "all")
    val rightRibbons = getField<Array<GltfModelEntity>>(getField<Array<Any>>(s.view, "ribbons")[0], "all")

    s.advanceTo(game.firstBeat + 500)
    assertTrue(game.waiting)
    assertTrue(leftChips[0].isEnabled())
    assertTrue(s.chips[1].isEnabled())
    assertTrue(leftNextKeys[0].isEnabled() && rightNextKeys[0].isEnabled())
    assertTrue(leftBrackets.isEnabled() && rightBrackets.isEnabled())
    assertTrue(leftBadges.getValue(5).isEnabled()) // LH C -> pinky 5
    assertTrue(s.badges.getValue(3).isEnabled()) // RH E -> middle 3
    assertTrue(shown(leftRibbons) > 0 && shown(rightRibbons) > 0)
    assertTrue(shown(twoBars) > 0 && shown(oneBars) == 0)
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.toString().contains("Play L C4 (5) + R E5 (3)"))

    // Press right hand first: right chip hides, right green check shows, cue updates to left hand while still waiting.
    s.activity.playStudioKey(16, StudioKeys.whiteIndex(16))
    val rightCheck = getField<GltfModelEntity>(s.view, "success")
    val leftCheck = getField<GltfModelEntity>(s.view, "leftSuccess")
    assertTrue(rightCheck.isEnabled())
    assertFalse(s.chips[1].isEnabled())
    assertTrue(leftChips[0].isEnabled())
    assertFalse(rightNextKeys[0].isEnabled())
    assertTrue(leftNextKeys[0].isEnabled())
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.toString().contains("Play C4 · left 5"))

    // Press left hand next: left green check shows alongside right green check, and the song advances.
    s.activity.playStudioKey(0, StudioKeys.whiteIndex(0))
    assertTrue(leftCheck.isEnabled() && rightCheck.isEnabled())
    assertFalse(leftChips[0].isEnabled())
    assertFalse(game.waiting)

    // Finish the song cleanly and confirm 3 stars.
    s.playThrough()
    assertTrue(s.readout.contentDescription.toString().startsWith("3 stars"))
    assertEquals(3, s.songs.stars(game.chart, SongPace.STEP))

    // Return to wheel and switch back to a single-line song: single-octave pads and pools return unchanged.
    assertTrue(s.tap(s.done))
    s.choose("Hot Cross Buns", SongHand.NONE)
    assertEquals(3, shown(s.whitePads))
    assertEquals(0, shown(leftWhitePads))
    assertEquals(0, shown(rightWhitePads))
    s.controller.pause().stop().destroy()
  }

  @Test fun twoHandSongOnMeasuredPianoSpansBothOctavesAndColoursBlackKeysByHand() {
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.midi.onDevicesChanged(listOf("MIDI piano"))
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)),
      GuidePoint(72, Vector3(.10f, .82f, -.829f)))!!
    setField(guide, "span", span)
    s.click(R.id.studioSongs)
    s.choose("Greensleeves (Two Hands)", SongHand.RIGHT)
    // Measured 2-octave span places left hand at C3 (48) and right hand at C4 (60), outlining all 10 black keys.
    assertEquals(48, s.where.base)
    val upperOutlines = getField<Array<GltfModelEntity>>(s.view, "upperOutlines")
    assertEquals(5, shown(s.outlines))
    assertEquals(5, shown(upperOutlines))
    // Greensleeves (Two Hands) has Bb in the left hand (rose black lane) and C# + Bb in the right hand (violet black lanes).
    val twoHandMarks = getField<Array<Any>>(s.view, "twoHandMarks")
    val leftBlackPads = getField<Array<GltfModelEntity>>(twoHandMarks[1], "pads")
    val rightBlackPads = getField<Array<GltfModelEntity>>(twoHandMarks[3], "pads")
    assertEquals(1, shown(leftBlackPads))
    assertEquals(2, shown(rightBlackPads))

    // Listen mode sounds simultaneous two-hand notes together and returns cleanly to the wheel.
    s.deck.listen.performClick()
    s.clock.idle()
    val game = s.run
    assertEquals(48, game.baseMidi)
    // Hub centres symmetrically between both octaves during two-hand hub play.
    assertEquals(SongRunway.TWO_HAND_CENTER_WHITE * pitch, s.hub.getPose().translation.x, .0005f)
    for (i in game.due.indices) s.advanceTo(game.due[i] + 5)
    assertEquals(game.due.size, game.matched)
    s.advanceTo(game.end + 40)
    assertTrue(s.wheel.open)
    // Switching back to a single-line song restores 5 black-key outlines and single-octave placement.
    s.choose("Ode to Joy", SongHand.RIGHT)
    assertEquals(60, s.where.base)
    assertEquals(5, shown(s.outlines))
    assertEquals(0, shown(upperOutlines))
    s.controller.pause().stop().destroy()
  }

  @Test fun twoHandSongsAreSearchableAndTaggedInBrowser() {
    val s = Studio()
    s.click(R.id.studioSongs)
    s.turnPage(s.deck.all)
    val index = s.wheel.index
    index.search.setText("two hands")
    assertEquals(twoHandSongs().size, index.grid.count)
    val rowView = index.grid.adapter.getView(0, null, index.grid)
    assertTrue(rowView.contentDescription.toString().contains("Two hands"))
    s.controller.pause().stop().destroy()
  }

  @Test fun physicalWhiteKeyOverlaysSitFlushWhileVirtualKeepsBlackUp() {
    // Virtual studio board lifts white-key landings to blackUp so virtual black keys do not hide pads.
    val virtual = Studio()
    virtual.start("Mary Had a Little Lamb", SongHand.NONE, SongPace.STEP)
    assertFalse(virtual.where.adjustable)
    assertEquals(virtual.where.blackUp, virtual.where.whiteUp, 1e-5f)
    assertTrue(virtual.where.whiteUp > .010f)
    virtual.controller.pause().stop().destroy()

    // Measured physical keys place origin 2 mm (scaled) above span.at and keep whiteUp = 0f.
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().putBoolean("parallelLanes", true).commit()
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.midi.onDevicesChanged(listOf("MIDI piano"))
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val scale = .80f
    val width = 7 * pitch * scale
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(.10f, .80f, -.50f)),
      GuidePoint(60, Vector3(.10f + width, .80f, -.50f)))!!
    setField(guide, "span", span)
    s.choose("Für Elise", SongHand.RIGHT)
    s.play(SongPace.STEP)
    s.advanceTo(s.run.firstBeat + 500)

    assertTrue(s.where.adjustable)
    assertEquals(scale, s.where.scale, 1e-4f)
    assertEquals(.80f + SongPlacement.PHYSICAL_ORIGIN_UP * scale, s.root.getPose().translation.y, 1e-5f)
    assertEquals(0f, s.where.whiteUp, 0f)
    assertEquals(.012f / scale, s.where.blackUp, 1e-4f)
    // White key (E = semitone 4) sits at Y = 0; black key (D# = semitone 3) stays elevated at blackUp.
    assertEquals(0f, s.where.landing(s.where.base + 4).y, 1e-5f)
    assertEquals(s.where.blackUp, s.where.landing(s.where.base + 3).y, 1e-5f)
    assertEquals(SongPlacement.KEY_LIFT, s.where.key(s.where.base + 4)!!.translation.y, 1e-5f)
    assertEquals(s.where.blackUp + SongPlacement.KEY_LIFT, s.where.key(s.where.base + 3)!!.translation.y, 1e-5f)
    // Parallel beat/bar lines start beneath whiteUp (at -0.0006 m + first beat travel), not elevated to blackUp.
    val beats = getField<Array<GltfModelEntity>>(getField<Any>(s.view, "beatlines"), "all")
    val bars = getField<Array<GltfModelEntity>>(getField<Any>(s.view, "barlines"), "all")
    val shownLines = (beats + bars).filter { it.isEnabled() }
    assertTrue(shownLines.isNotEmpty())
    val minY = shownLines.minOf { it.getPose().translation.y }
    assertTrue("lowest beat/bar divider should follow whiteUp (~0 mm), got $minY", minY < .002f)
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
    assertEquals(twoHandSongs().size, index.grid.count)
    val odeTwoHandsIdx = SongChart.library.indexOfFirst { it.id == "ode-to-joy-two-hands" }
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
    RuntimeEnvironment.getApplication().getSharedPreferences("songs", 0).edit().putBoolean("parallelLanes", true).commit()
    val s = Studio()
    s.click(R.id.studioInstrument)
    s.midi.onDevicesChanged(listOf("MIDI piano"))
    val guide = getField<RealPianoGuide>(s.studio, "guide")
    val span = KeyboardSpan.measure(GuidePoint(48, Vector3(0f, .80f, -.50f)),
      GuidePoint(72, Vector3(14 * pitch, .80f, -.50f)))!!
    setField(guide, "span", span)

    // 1) Two-octave single-line melody (16th-note Rondo alla turca) opens on the full 24-key span with 10 black outlines.
    s.choose("Rondo alla turca (Two Octaves)", SongHand.RIGHT)
    val upperOutlines = getField<Array<GltfModelEntity>>(s.view, "upperOutlines")
    assertEquals(48, s.where.base)
    assertEquals(5, shown(s.outlines))
    assertEquals(5, shown(upperOutlines))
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
    val leftPrimary = getField<Array<GltfModelEntity>>(s.view, "leftNextKeys")
    val leftExtraW = getField<Array<GltfModelEntity>>(s.view, "extraLeftNextWhite")
    val leftExtraB = getField<Array<GltfModelEntity>>(s.view, "extraLeftNextBlack")
    // Chord (C#3, E3, G#3) uses 1 white light (E3) + 2 black lights (C#3 primary + G#3 extra).
    val litLeft = (leftPrimary + leftExtraW + leftExtraB).count { it.isEnabled() }
    assertEquals("all 3 keys of the left-hand chord (C#, E, G#) must glow at once", 3, litLeft)
    s.controller.pause().stop().destroy()
  }

  @Test fun hoveringOrSelectingARowInTheStudioListPreviewsWithoutChoosingAndStopsOnCloseScrollOrPick() {
    val s = Studio()
    val audio = SynthEngine()
    getField<SynthEngine>(s.activity, "audio").stop()
    setField(s.activity, "audio", audio)
    val requests = getField<java.util.Queue<*>>(audio, "queue")
    fun pianoMidis(): List<Int> = requests
      .filter { getField<Synth.Kind>(it, "kind") == Synth.Kind.PIANO }
      .map { getField<Int>(it, "midi") }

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
    val odeIdx = SongChart.library.indexOfFirst { it.id == "ode-to-joy" }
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
    val audio = SynthEngine()
    getField<SynthEngine>(s.activity, "audio").stop()
    setField(s.activity, "audio", audio)
    val requests = getField<java.util.Queue<*>>(audio, "queue")
    fun pianoMidis(): List<Int> = requests
      .filter { getField<Synth.Kind>(it, "kind") == Synth.Kind.PIANO }
      .map { getField<Int>(it, "midi") }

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
    val audio = SynthEngine()
    getField<SynthEngine>(s.activity, "audio").stop()
    setField(s.activity, "audio", audio)
    val requests = getField<java.util.Queue<*>>(audio, "queue")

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
    val onReq = requests.firstOrNull {
      getField<SynthEngine.Action>(it, "action") == SynthEngine.Action.NOTE_ON &&
        getField<Synth.Kind?>(it, "kind") == Synth.Kind.PIANO
    }
    assertNotNull("hardware MIDI press in Songs sounds app piano when enabled", onReq)
    assertEquals(secondNote, getField<Int>(onReq, "midi"))
    assertEquals(112, getField<Int>(onReq, "velocity"))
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
