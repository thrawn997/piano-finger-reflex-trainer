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
    val panel get() = getField<PanelEntity>(view, "panel")
    val readout get() = getField<View>(view, "readout")
    val again get() = getField<View>(readout, "again")
    val next get() = getField<View>(readout, "next")
    val armed get() = getField<Boolean>(songs, "armed")
    val done get() = getField<View>(readout, "done")
    val stop get() = getField<View>(readout, "stop")
    val stage get() = view.stage
    val wheel get() = getField<SongCarousel>(songs, "wheel")
    val deck get() = wheel.deck
    val cards get() = getField<List<SongCard>>(wheel, "cards")
    fun panel(song: Int) = panels[cards.indices.single { panels[it].isEnabled() && cards[it].chart === SongChart.library[song] }]
    fun visibleSongs() = cards.indices.filter { panels[it].isEnabled() }.map { SongChart.library.indexOf(cards[it].chart) }.sorted()

    val panels get() = getField<List<PanelEntity>>(wheel, "panels")
    val sign get() = getField<PanelEntity>(wheel, "sign")
    val hub get() = getField<GltfModelEntity>(view, "hub")
    val pads get() = getField<Array<GltfModelEntity>>(view, "pads")
    val rays get() = getField<Array<GltfModelEntity>>(view, "rays")
    val chips get() = getField<Array<GltfModelEntity>>(view, "chips")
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
      while (this.hand != hand) { deck.fingers.performClick(); check(++turns < 4) }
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
      return view.performClick()
    }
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
      val list = (ShadowDialog.getLatestDialog() as AlertDialog).listView
      list.performItemClick(null, index, list.adapter.getItemId(index))
      clock.idle()
    }
    init { click(R.id.studioSpace) }
  }

  private val pitch = KeyboardSpan.FULL_SIZE_PITCH
  private fun near(expected: Vector3, actual: Vector3, within: Float = .0005f) =
    assertTrue("expected $expected but was $actual", (expected - actual).length <= within)
  private fun shown(entities: Array<GltfModelEntity>) = entities.count { it.isEnabled() }

  @Test fun theWholeBookFitsTheWheelAndAccidentalsLandOnTheirOwnKeys() {
    val s = Studio()
    s.click(R.id.studioSongs)
    for (chart in SongChart.library) {
      s.settle()
      val i = s.wheel.chosen
      assertSame(chart, SongChart.library[i])
      assertEquals(listOf((i + SongChart.library.lastIndex) % SongChart.library.size, i,
        (i + 1) % SongChart.library.size).sorted(), s.visibleSongs())
      assertTrue(s.deck.contentDescription.toString().startsWith(chart.title))
      s.deck.next.performClick()
    }
    s.start("Für Elise", SongHand.RIGHT, SongPace.STEP)
    val elise = s.run
    val narrow = getField<Array<GltfModelEntity>>(s.view, "narrowPads")
    val flat = elise.chart.lanes.indexOf(10)
    assertTrue(narrow[flat].isEnabled())
    assertFalse(s.pads[flat].isEnabled())
    val landing = narrow[flat].getPose().translation
    assertEquals(5.5f * pitch, landing.x, .0001f)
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
    assertEquals(next + 1, elise.matched)
    s.controller.pause().stop().destroy()
  }

  @Test fun songsOpenOnAWheelThatTurnsAndOnlyTheGreenButtonsStartASong() {
    val s = Studio()
    s.click(R.id.studioSongs)
    // Open, with nothing playing: the wheel, the sign over it, and the first song at the front.
    assertTrue(s.songs.active)
    assertNull(getField<SongRun?>(s.songs, "run"))
    assertFalse(s.activity.studioRoundRunning())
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
    // Three cards are seen: the chosen one at the front of the hub, nearest the player, and one each side of it, smaller.
    assertEquals(listOf(0, 1, last), s.visibleSongs())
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
    // The sign is over the hub, above the cards.
    val sign = s.sign.getPose().translation
    assertEquals(hub.x, sign.x, .0001f)
    assertTrue(sign.y > s.panels[0].getPose().translation.y + .1f)
    // The keys of the song at the front are marked already: C, D and E, at the hit line, level with the
    // black keys. The strings down to them from the hub wait for the song: here they would cross the card.
    assertEquals(3 to 0, shown(s.pads) to shown(s.rays))
    assertEquals(0, shown(s.chips))
    val gate = s.where.gate
    val up = s.where.blackUp
    near(Vector3(2 * pitch, up, -gate), s.pads[2].getPose().translation)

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
    assertEquals(listOf(0, 1, 2), s.visibleSongs())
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
    assertEquals("Amazing Grace. Traditional · New Britain · ${last + 1} of ${last + 1}", s.deck.contentDescription.toString())
    assertEquals(listOf(0, last - 1, last), s.visibleSongs())
    near(hub + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panel(last).getPose().translation)
    assertEquals(SongChart.library.last().lanes.size to 0, shown(s.pads) to shown(s.rays))
    // And the name of the song is a thing to drag: a third of its width to the left brings the next one round.
    s.deck.layout(0, 0, 960, 400)
    val strip = getField<View>(s.deck, "strip")
    val from = SystemClock.uptimeMillis()
    fun touch(action: Int, x: Float) = strip.dispatchTouchEvent(android.view.MotionEvent.obtain(from, from, action, x, 20f, 0))
    touch(android.view.MotionEvent.ACTION_DOWN, 500f)
    touch(android.view.MotionEvent.ACTION_MOVE, 500f - strip.width / 3f + 5f)
    assertEquals(last, s.wheel.chosen)
    touch(android.view.MotionEvent.ACTION_MOVE, 500f - strip.width / 3f - 5f)
    assertEquals(0, s.wheel.chosen)
    touch(android.view.MotionEvent.ACTION_MOVE, 500f - 2 * strip.width / 3f - 5f)
    assertEquals(1, s.wheel.chosen)
    touch(android.view.MotionEvent.ACTION_MOVE, 500f - strip.width / 3f + 5f)
    assertEquals(0, s.wheel.chosen)
    touch(android.view.MotionEvent.ACTION_UP, 500f - strip.width / 3f + 5f)
    s.settle()
    assertNull(getField<SongRun?>(s.songs, "run"))
    // So is a card: pulled sideways it takes the wheel round one song, however far it is pulled, since it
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
    pull(android.view.MotionEvent.ACTION_DOWN, 300f)
    pull(android.view.MotionEvent.ACTION_MOVE, 330f)
    pull(android.view.MotionEvent.ACTION_UP, 330f)
    assertEquals(0, s.wheel.chosen)
    s.settle()
    assertNull(getField<SongRun?>(s.songs, "run"))

    // A key played at the wheel is not a round's, and not a wrong note of anything.
    s.activity.playStudioKey(4, 2)
    assertFalse(s.activity.studioRoundRunning())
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

  @Test fun theSignsPlacesToTapDoNotOverlapAndTheHandForFingerNumbersGoesRound() {
    val s = Studio()
    s.click(R.id.studioSongs)
    val places = getField<Map<View, android.graphics.RectF>>(s.deck, "places")
    val visible = places.filterKeys { it.visibility == View.VISIBLE }
    // The song, the three ways to play it, and under them Listen, Options and Close. Hot Cross Buns is four
    // bars, too short to practise in parts: there is no button for that.
    assertEquals(9, visible.size)
    assertEquals(listOf(View.VISIBLE, View.VISIBLE, View.VISIBLE, View.GONE),
      listOf(s.deck.listen, s.deck.options, s.deck.close, s.deck.part).map { it.visibility })
    fun apart(shown: Map<View, android.graphics.RectF>) {
      for ((view, at) in shown) {
        assertTrue(at.left >= 0f && at.top >= 0f && at.right <= SongDeck.W && at.bottom <= SongDeck.H)
        // Big enough to point at from above the keys: two centimetres wide at least and most of one high, on a sign 24 cm across.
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
    // What is set once and left is behind Options: whose finger numbers, which way the notes come, how fast
    // practice goes. On the virtual piano there is nothing to adjust: the keys are where they are drawn.
    assertFalse(s.deck.setting)
    assertEquals(View.GONE, s.deck.fingers.visibility)
    s.turnPage(s.deck.options)
    assertTrue(s.deck.setting)
    assertFalse(s.where.adjustable)
    val setting = places.filterKeys { it.visibility == View.VISIBLE }
    assertEquals(setOf(s.deck.previous, s.deck.next, s.deck.strip, s.deck.fingers, s.deck.path, s.deck.speed, s.deck.done), setting.keys)
    apart(setting)
    // No finger numbers, then the right hand's, then the left's, and round again. It is remembered.
    assertEquals(SongHand.NONE, s.hand)
    assertEquals("Fingers: off", s.deck.fingers.contentDescription.toString())
    s.deck.fingers.performClick()
    assertEquals(SongHand.RIGHT, s.hand)
    assertEquals("Fingers: right hand", s.deck.fingers.contentDescription.toString())
    s.deck.fingers.performClick()
    assertEquals(SongHand.LEFT, s.hand)
    assertEquals("Fingers: left hand", s.deck.fingers.contentDescription.toString())
    // Practice goes at three quarters of the song's tempo unless another share of it is chosen: the same for step by step.
    assertEquals("Practice speed: 75%", s.deck.speed.contentDescription.toString())
    s.deck.speed.performClick()
    assertEquals("Practice speed: 90%", s.deck.speed.contentDescription.toString())
    assertEquals(listOf("Step by step" to "waits for each note", "Practice" to "90 BPM", "Full tempo" to "100 BPM"), s.paceLines)
    s.deck.speed.performClick()
    assertEquals("Practice" to "50 BPM", s.paceLines[1])
    assertEquals(50, s.activity.getSharedPreferences("songs", 0).getInt("practiceSpeed", 0))
    repeat(2) { s.deck.speed.performClick() }
    assertEquals("Practice" to "75 BPM", s.paceLines[1])
    // Done goes back to the page a song is started from.
    s.turnPage(s.deck.done)
    assertFalse(s.deck.setting)
    assertEquals(listOf(View.VISIBLE, View.GONE), listOf(s.deck.paces[0].visibility, s.deck.fingers.visibility))
    s.play(SongPace.STEP)
    // E D C: the left hand has its little finger on C, so it starts on its third.
    assertEquals(listOf(3), s.badges.filter { it.value.isEnabled() }.keys.toList())
    s.tap(s.stop)
    s.deck.fingers.performClick()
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
    assertFalse(s.activity.studioRoundRunning())
    assertTrue(s.readout.contentDescription.contains("Count in"))
    assertSame(getField<GltfModelEntity>(s.studio, "piano"), s.root.parent)
    // On the virtual piano the hit line is two centimetres short of the far end of its keys.
    val where = s.where
    val gate = where.gate
    assertEquals(StudioKeys.PITCH / pitch, where.scale, .0001f)
    assertEquals(-StudioKeys.WHITE_HALF_LENGTH + .020f, s.root.getPose().translation.z - gate * where.scale, .0001f)
    // What lands there is level with the tops of the black keys.
    assertEquals((StudioKeys.BLACK_TOP - StudioKeys.WHITE_TOP) / where.scale, where.blackUp, .0001f)
    val landing = Vector3(2 * pitch, where.blackUp, -gate)
    val hub = s.hub.getPose().translation
    near(SongLane.hub(0f, gate), hub)
    // The finger to start on lies on its key through the count-in, this side of the hit line: E with the third.
    val badges = s.badges
    assertEquals(setOf(1, 2, 3, 4, 5), badges.keys)
    assertEquals(listOf(3), badges.filter { it.value.isEnabled() }.keys.toList())
    near(landing + Vector3(0f, .003f, SongRunway.BADGE), badges.getValue(3).getPose().translation)
    val brackets = getField<GltfModelEntity>(s.view, "brackets")
    assertFalse(brackets.isEnabled())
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
    // The cross is on the hit line too, where the player is looking, over the black key.
    near(Vector3(pitch / 2f, .004f + where.blackUp, -gate), cross.getPose().translation)
    assertTrue(s.readout.contentDescription.contains("Wrong key"))
    s.activity.playStudioKey(4, 2)
    assertFalse(cross.isEnabled())
    assertFalse(chip.isEnabled())
    assertEquals(1, game.matched)
    assertTrue(s.readout.contentDescription.contains("On time"))
    val check = getField<GltfModelEntity>(s.view, "success")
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
    assertEquals(3 * pitch, badges.getValue(4).getPose().translation.x, .0001f)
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
    assertTrue(callInstanceMethod<Boolean>(s.readout, "getAsking"))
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
    assertFalse(callInstanceMethod<Boolean>(s.readout, "getAsking"))
    assertTrue(s.armed)
    s.click(R.id.btnStart)
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
    assertTrue(s.activity.studioRoundRunning())
    s.controller.pause().stop().destroy()
  }

  @Test fun tappingTheTitleOpensTheListAndSelectionWaitsForAPace() {
    val s = Studio()
    s.click(R.id.studioSongs)
    val title = s.deck.strip
    s.deck.layout(0, 0, 960, 400)
    fun touch(action: Int, x: Float) {
      val event = android.view.MotionEvent.obtain(0, 0, action, x, 20f, 0)
      try { title.dispatchTouchEvent(event) } finally { event.recycle() }
    }
    touch(android.view.MotionEvent.ACTION_DOWN, 400f)
    touch(android.view.MotionEvent.ACTION_MOVE, 20f)
    touch(android.view.MotionEvent.ACTION_UP, 20f)
    assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
    touch(android.view.MotionEvent.ACTION_DOWN, 400f)
    touch(android.view.MotionEvent.ACTION_UP, 400f)
    assertTrue(ShadowDialog.getLatestDialog().isShowing)
    val index = SongChart.library.indexOf(s.song("Für Elise"))
    s.pick(index)
    assertEquals(index, s.wheel.chosen)
    assertTrue(s.wheel.open)
    assertNull(getField<SongRun?>(s.songs, "run"))
    s.play(SongPace.PRACTICE)
    assertEquals("Für Elise", s.run.chart.title)
    s.controller.pause().stop().destroy()
  }

  @Test fun parallelNotesKeepTheirPitchAndTheirTailsReachTheGateAfterAStrike() {
    val s = Studio()
    s.choose("Hot Cross Buns", SongHand.NONE)
    s.deck.path.performClick()
    assertEquals("Parallel lanes", s.deck.path.contentDescription)
    s.play(SongPace.FULL)
    val run = s.run
    val tiles = getField<Array<GltfModelEntity>>(s.view, "ribbons")
    val caps = getField<Array<GltfModelEntity>>(s.view, "releases")
    val x = 2 * pitch // E, then D.
    val head = s.chips[0]
    s.advanceTo(run.firstBeat - run.timeFor(2))
    assertTrue(head.isEnabled())
    assertEquals(x, head.getPose().translation.x, .0001f)
    assertFalse(s.hub.isEnabled())
    assertEquals(0, shown(s.rays))
    assertFalse(getField<GltfModelEntity>(s.view, "brackets").isEnabled())
    assertTrue(shown(tiles) > 0 && shown(caps) > 0)
    val gate = -s.where.gate
    assertTrue(head.getPose().translation.z < gate - .04f)
    val cue = s.panel.getPose().translation
    assertEquals(3.5f * pitch * s.where.scale, cue.x, .0001f)
    assertTrue(cue.y < s.view.hubOnStage.y)
    val panelHalfDepth = SongRunway.READOUT_WIDTH * 104 / 420 / 2 * .7072f
    val sightlineDepth = (s.where.origin.translation.y + cue.y + panelHalfDepth - StudioKeys.WHITE_TOP) / kotlin.math.tan(Math.PI / 6)
    assertTrue(s.where.origin.translation.z + cue.z - panelHalfDepth - sightlineDepth > StudioKeys.WHITE_HALF_LENGTH)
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
    assertEquals("Parallel lanes", s.deck.path.contentDescription)
    s.deck.path.performClick()
    s.play(SongPace.FULL)
    assertTrue(s.hub.isEnabled() && shown(s.rays) == 3)
    s.controller.pause().stop().destroy()
  }

  @Test fun repeatedNotesHaveABreakInTheRibbonAndACapOnTheNextAttack() {
    val s = Studio()
    s.choose("Ode to Joy", SongHand.NONE)
    s.deck.path.performClick()
    s.play(SongPace.FULL)
    val run = s.run
    s.advanceTo(run.firstBeat - run.timeFor(1))
    val second = s.chips[1].getPose().translation
    val tiles = getField<Array<GltfModelEntity>>(s.view, "ribbons")
    val caps = getField<Array<GltfModelEntity>>(s.view, "releases")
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
    val landing = Vector3(2 * pitch, s.where.blackUp, -s.where.gate)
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
    kept.edit().putString("best/Hot Cross Buns/FULL", "17/16").commit()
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
    assertEquals("17/16", kept.getString("best/Hot Cross Buns/FULL", null))
    assertEquals(3, s.songs.stars(chart, SongPace.FULL))
    assertFalse(DiagLog.shared().text().contains("the best yet"))
    // One more exactly on time is better, and from then on the best counts notes in time.
    s.tap(s.again)
    s.ready()
    through()
    assertEquals("3 stars. Best yet. 17/17 played · 17 in time · 17 in a row", s.readout.contentDescription.toString())
    assertEquals("17/17/t", kept.getString("best/Hot Cross Buns/FULL", null))
    assertEquals(17 to 17, s.songs.best(chart, SongPace.FULL))
    // Fewer notes than the best of an earlier version, and its first star: no best either.
    kept.edit().putString("best/Mary Had a Little Lamb/FULL", "26/20").commit()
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
    s.turnPage(s.deck.options)
    s.deck.speed.performClick()
    assertEquals(90, kept.getInt("practiceSpeed", 0))
    assertEquals("Practice" to "90 BPM", s.paceLines[1])
    assertEquals(listOf(0, 0, 0), getField<List<Int>>(s.deck, "paceStars"))
    // The song's card has the most it has been played for at any speed.
    assertEquals(3, s.cards.single { it.chosen }.stars)
    s.turnPage(s.deck.done)
    s.play(SongPace.PRACTICE)
    assertEquals(90, s.run.bpm)
    s.playThrough(skip = setOf(3, 4))
    // The first time at this speed: there was nothing to beat.
    assertEquals("2 stars. Hot Cross Buns. 15/17 played · 15 in time · 12 in a row", s.readout.contentDescription.toString())
    assertEquals(15 to 15, s.songs.best(chart, SongPace.PRACTICE))
    assertEquals("15/15/t", kept.getString("best/Hot Cross Buns/PRACTICE@90", null))
    assertEquals(2, kept.getInt("stars/Hot Cross Buns/PRACTICE@90", -1))
    // What it was played for at three quarters is where it always was, and is there again at that speed.
    assertEquals("17/17/t", kept.getString("best/Hot Cross Buns/PRACTICE", null))
    assertEquals(3, kept.getInt("stars/Hot Cross Buns/PRACTICE", -1))
    s.tap(s.done)
    s.clock.idle()
    assertEquals(listOf(0, 2, 0), getField<List<Int>>(s.deck, "paceStars"))
    s.turnPage(s.deck.options)
    repeat(3) { s.deck.speed.performClick() }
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
    // player sits at +X. The hit line is 75 mm further up the keys than the fingertips were, and the
    // hub another 165 mm beyond that, over the back of the piano and 100 mm above the keys.
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
    assertEquals(-1f, (s.root.getPose().rotation * Vector3.Right).z, .0001f)
    assertEquals(s.root.getPose(), s.stage.getPose())
    assertTrue(s.where.adjustable)
    assertEquals(.075f, s.where.gate, 0f)
    fun inRoom(entity: Entity) = s.root.getPose().transformPoint(entity.getPose().translation)
    assertEquals(.10f - .075f, inRoom(s.pads[0]).x, .0005f)
    assertEquals(-.50f, inRoom(s.pads[0]).z, .0005f)
    assertEquals(.10f - .240f, inRoom(s.hub).x, .0005f)
    assertEquals(-.50f - 2.25f * pitch, inRoom(s.hub).z, .0005f)
    // The board climbs a centimetre over its seven keys, and the hub is over the third of them.
    assertEquals(.806f + .100f + 2.25f * .01f / 7, inRoom(s.hub).y, .0005f)
    // The sign and the cards are in the same place, in plain metres.
    near(s.view.hubOnStage, s.hub.getPose().translation, .0001f)
    near(s.view.hubOnStage + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panels[0].getPose().translation)

    // On measured keys the sign has a page for putting the hit line and the runway where the player sees them belong.
    val settings = s.activity.getSharedPreferences("songs", 0)
    assertEquals(View.GONE, s.deck.adjust.visibility)
    s.turnPage(s.deck.options)
    assertEquals(View.VISIBLE, s.deck.adjust.visibility)
    assertEquals(View.GONE, s.deck.further.visibility)
    assertFalse(s.deck.adjusting)
    s.turnPage(s.deck.adjust)
    assertTrue(s.deck.adjusting)
    assertEquals(listOf(View.GONE, View.GONE, View.VISIBLE, View.VISIBLE),
      listOf(s.deck.paces[0], s.deck.close, s.deck.further, s.deck.adjusted).map { it.visibility })
    assertEquals("Hit line 75 mm up the keys · moved 0 mm", getField<String>(s.deck, "adjustLine"))
    // The page's places to tap are as large as the others, and apart.
    val nudging = getField<Map<View, android.graphics.RectF>>(s.deck, "places").filterKeys { it.visibility == View.VISIBLE }
    assertEquals(8, nudging.size)
    for ((view, at) in nudging) for ((other, there) in nudging) if (other !== view) assertFalse(android.graphics.RectF.intersects(at, there))
    // Five millimetres further up the keys at a tap: the landing places, the hub and the wheel all go with the line.
    s.deck.further.performClick()
    assertEquals(.080f, s.where.gate, 0f)
    assertEquals(80, settings.getInt("gate", 0))
    assertEquals(.10f - .080f, inRoom(s.pads[0]).x, .0005f)
    assertEquals(.10f - .245f, inRoom(s.hub).x, .0005f)
    near(s.view.hubOnStage + Vector3(0f, SongCarousel.CARD_UP, SongCarousel.RADIUS), s.panels[0].getPose().translation)
    assertEquals("Hit line 80 mm up the keys · moved 0 mm", getField<String>(s.deck, "adjustLine"))
    // Two millimetres along the keys at a tap, to the player's right: along the board, away from the low C.
    s.deck.right.performClick()
    assertEquals(2, settings.getInt("slide", 0))
    assertEquals(-.502f, s.root.getPose().translation.z, .0001f)
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(s.root.getPose(), s.stage.getPose())
    assertEquals("Hit line 80 mm up the keys · moved 2 mm", getField<String>(s.deck, "adjustLine"))
    // Neither goes further than could be meant: the line stays on the keys, and the runway within a key of where it was measured.
    repeat(20) { s.deck.nearer.performClick() }
    assertEquals(.020f, s.where.gate, 0f)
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
    // Back to where it was measured.
    s.turnPage(s.deck.options)
    s.turnPage(s.deck.adjust)
    repeat(10) { s.deck.nearer.performClick() }
    repeat(12) { s.deck.right.performClick() }
    s.turnPage(s.deck.adjusted)
    assertEquals(.075f, s.where.gate, 0f)
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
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
    assertEquals(3.5f * pitch * s.where.scale, cue.x, .0001f)
    assertTrue(cue.z > .04f * s.where.scale && cue.y < s.view.hubOnStage.y)
    assertNull(getField<GltfModelEntity?>(s.view, "badge"))
    assertTrue(DiagLog.shared().text().contains("Ah, vous dirai-je, maman, 104 BPM, base MIDI 48, 42 notes, fingers none, hit line 75 mm up the keys"))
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
    near(Vector3(7 * pitch, .004f + .012f + 7 * s.where.risePerKey, -.075f), cross.getPose().translation, .0001f)
    assertEquals(0, game.matched)
    s.midi.onNoteOn(48, 90, "MIDI piano", game.firstBeat + 5)
    assertEquals(1, game.perfect)
    assertEquals(2, game.extra)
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
    near(Vector3(2 * pitch, s.where.blackUp + .001f, -s.where.gate), brackets.getPose().translation)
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
    // The mark on the first key gives way to the song's own, which closes on each note as it lands.
    s.advanceTo(game.started + 200)
    assertFalse(brackets.isEnabled())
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
    s.deck.path.performClick()
    s.play(SongPace.FULL, ready = false)
    assertTrue(s.armed && brackets.isEnabled())
    assertFalse(s.hub.isEnabled())
    s.ready()
    s.advanceTo(s.run.started + 50)
    assertFalse(brackets.isEnabled())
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
    near(Vector3(2 * pitch, s.where.blackUp + .004f, -s.where.gate), check.getPose().translation)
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
    assertFalse(s.activity.getSharedPreferences("songs", 0).contains("stars/Mary Had a Little Lamb/PRACTICE"))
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
    assertFalse(kept.contains("stars/Ode to Joy/STEP"))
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
    // From the last song Next goes round to the first.
    s.deck.previous.performClick()
    s.deck.previous.performClick()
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
    s.choose("Hot Cross Buns", SongHand.NONE)
    // Done is where Close is on the page it goes back to. A tap that comes twice does not close Songs.
    s.turnPage(s.deck.options)
    assertTrue(s.deck.setting)
    s.deck.done.performClick()
    s.deck.close.performClick()
    assertFalse(s.deck.setting)
    assertTrue(s.songs.active)
    assertTrue(s.wheel.open)
    // Nor does one on Options go on to Done, which its right edge is under.
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    s.deck.options.performClick()
    s.deck.done.performClick()
    assertTrue(s.deck.setting)
    // A moment later each is a tap of its own.
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    s.deck.done.performClick()
    assertFalse(s.deck.setting)
    s.advanceTo(SystemClock.elapsedRealtime() + SongDeck.PAGE_GUARD_MS)
    s.deck.close.performClick()
    s.clock.idle()
    assertFalse(s.songs.active)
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
    assertTrue(DiagLog.shared().text().contains("26/26 played, 6 on time, 26 in time, 1 wrong keys, longest run 21, 3 stars, typically 110 ms late"))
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
    s.deck.strip.performClick()
    val list = (ShadowDialog.getLatestDialog() as AlertDialog).listView
    assertEquals("Ode to Joy · Beethoven  ★★★", list.adapter.getItem(3).toString())
    assertEquals("Hot Cross Buns · Traditional", list.adapter.getItem(0).toString())
    s.controller.pause().stop().destroy()
  }
}
