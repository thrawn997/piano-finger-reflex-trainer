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
    val done get() = getField<View>(readout, "done")
    val status get() = activity.findViewById<android.widget.TextView>(R.id.studioStatus).text.toString()
    fun text(id: Int) = activity.getString(id)
    fun song(title: String) = SongChart.library.single { it.title == title }
    /** Opens Songs, chooses a melody and whose fingers to show, and leaves the list of paces open. */
    fun choose(title: String, hand: SongHand): AlertDialog {
      click(R.id.studioSongs)
      pick(SongChart.library.indexOfFirst { it.title == title })
      val paces = ShadowDialog.getLatestDialog() as AlertDialog
      paces.findViewById<android.widget.RadioGroup>(R.id.songFingerHint)!!.findViewWithTag<View>(hand).performClick()
      return paces
    }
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

  @Test fun theVisibleSongPickerStartsFlyingNotesAndVirtualPressesScoreAtTheGate() {
    val s = Studio()
    val paces = s.choose("Ode to Joy", SongHand.RIGHT)
    // Three ways to play it, the gentlest first.
    assertEquals(listOf(s.text(R.string.song_step), s.activity.getString(R.string.song_practice_tempo, 72), s.activity.getString(R.string.song_full_tempo, 96)),
      (0 until paces.listView.adapter.count).map { paces.listView.adapter.getItem(it).toString() })
    s.pick(1)
    val game = s.run
    assertEquals(72, game.bpm)
    assertFalse(game.waits)
    assertFalse(s.activity.studioRoundRunning())
    assertTrue(s.readout.contentDescription.contains("Count in"))
    assertSame(getField<GltfModelEntity>(s.studio, "piano"), s.root.parent)
    // The finger to start on lies in front of its key through the count-in: E with the third.
    val badges = getField<Map<Int, GltfModelEntity>>(s.view, "fingerBadges")
    assertEquals(setOf(1, 2, 3, 4, 5), badges.keys)
    assertEquals(listOf(3), badges.filter { it.value.isEnabled() }.keys.toList())
    assertEquals(2 * KeyboardSpan.FULL_SIZE_PITCH, badges.getValue(3).getPose().translation.x, .0001f)
    val brackets = getField<GltfModelEntity>(s.view, "brackets")
    assertFalse(brackets.isEnabled())
    val chips = getField<Array<GltfModelEntity>>(s.view, "chips")
    s.advanceTo(game.firstBeat - 400)
    val chip = chips[0]
    assertTrue(chip.isEnabled())
    val far = chip.getPose().translation
    assertTrue(brackets.isEnabled())
    val open = brackets.getScale()
    s.advanceTo(game.firstBeat - 35)
    val near = chip.getPose().translation
    assertTrue(near.z > far.z && near.y < far.y)
    assertEquals(2 * KeyboardSpan.FULL_SIZE_PITCH, near.x, .0001f)
    assertTrue(brackets.getScale() < open)
    assertEquals(near.x, brackets.getPose().translation.x, .0001f)
    s.activity.playStudioKey(1, -1) // The actual C-sharp, even though the melody uses only white keys.
    val cross = getField<GltfModelEntity>(s.view, "retry")
    assertTrue(cross.isEnabled())
    assertEquals(KeyboardSpan.FULL_SIZE_PITCH / 2f, cross.getPose().translation.x, .0001f)
    assertTrue(cross.getPose().translation.z < 0 && cross.getPose().translation.y > .01f)
    assertTrue(s.readout.contentDescription.contains("Wrong key"))
    s.activity.playStudioKey(4, 2)
    assertFalse(cross.isEnabled())
    assertFalse(chip.isEnabled())
    assertEquals(1, game.matched)
    assertTrue(s.readout.contentDescription.contains("On time"))
    // The next note is E again, so the third finger stays where it is. Then F with the fourth, on the next key along.
    assertEquals(listOf(3), badges.filter { it.value.isEnabled() }.keys.toList())
    s.advanceTo(game.due[1] - 300)
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.contains("Next E4 · finger 3 · 1/30"))

    // The second E a fifth of a second late. It is the right key: a check, not a cross, and it is not missed as well.
    val check = getField<GltfModelEntity>(s.view, "success")
    s.advanceTo(game.due[1] + 200)
    assertTrue(chips[1].isEnabled())
    assertTrue(chips[1].getPose().translation.z > 0)
    s.activity.playStudioKey(4, 2)
    assertTrue(check.isEnabled())
    assertFalse(cross.isEnabled())
    assertFalse(chips[1].isEnabled())
    assertTrue(s.readout.contentDescription.toString(), s.readout.contentDescription.contains("Right key, late · 2/30"))
    assertEquals(listOf(4), badges.filter { it.value.isEnabled() }.keys.toList())
    assertEquals(3 * KeyboardSpan.FULL_SIZE_PITCH, badges.getValue(4).getPose().translation.x, .0001f)
    s.advanceTo(game.due[2] - 300)
    assertFalse(s.readout.contentDescription.contains("Missed"))
    // F is not played at all: it slides on past its key for as long as it could still be caught, and then it is missed.
    s.advanceTo(game.due[2] + game.reach - 20)
    assertTrue(chips[2].isEnabled())
    s.advanceTo(game.due[2] + game.reach + 40)
    assertFalse(chips[2].isEnabled())
    assertTrue(s.readout.contentDescription.contains("Missed"))

    s.advanceTo(game.end + 40)
    // Over: how it went, and two things to tap at the keys.
    assertEquals("2/30 played · 1 on time · 1 wrong", s.readout.contentDescription.toString())
    assertEquals(s.text(R.string.song_over), s.status)
    assertTrue(callInstanceMethod<Boolean>(s.readout, "getAsking"))
    assertEquals("Again" to "Done", s.again.contentDescription.toString() to s.done.contentDescription.toString())
    assertEquals(2 to 1, s.songs.best(game.chart, SongPace.PRACTICE))
    assertNull(s.songs.best(game.chart, SongPace.FULL))
    assertTrue(s.again.performClick())
    assertNotSame(game, s.run)
    assertEquals(0, s.run.matched)
    assertEquals(72, s.run.bpm)
    assertFalse(callInstanceMethod<Boolean>(s.readout, "getAsking"))
    s.click(R.id.btnStart)
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
    assertTrue(s.activity.studioRoundRunning())
    s.controller.pause().stop().destroy()
  }

  @Test fun theCountInOfASongThatWaitsIsOverOnceItsFirstNoteIsPlayed() {
    val s = Studio()
    s.choose("Hot Cross Buns", SongHand.NONE)
    s.pick(0)
    val game = s.run
    val beat = game.firstBeat
    // Two beats of the count-in to go, the first note on its way down its lane, and its key is played already.
    s.advanceTo(beat - game.timeFor(3))
    assertEquals("Hot Cross Buns. Count in · 2", s.readout.contentDescription.toString())
    s.activity.playStudioKey(4, 2)
    assertEquals("Hot Cross Buns. Right key · 1/17", s.readout.contentDescription.toString())
    assertTrue(game.due[1] < beat)
    // Where the last beat of the count-in would have been, the readout is on the next note and not counting.
    s.advanceTo(beat - game.timeFor(3) + 500)
    assertEquals(0, game.countdown(SystemClock.elapsedRealtime()))
    assertEquals("Hot Cross Buns. Next D4 · 1/17", s.readout.contentDescription.toString())
    s.advanceTo(beat - 20)
    assertEquals("Hot Cross Buns. Play D4 · 1/17", s.readout.contentDescription.toString())
    s.controller.pause().stop().destroy()
  }

  @Test fun stepByStepWaitsAtEachNoteForItsKeyAndNothingIsMissed() {
    val s = Studio()
    s.choose("Hot Cross Buns", SongHand.LEFT)
    s.pick(0)
    val game = s.run
    assertTrue(game.waits)
    assertEquals(75, game.bpm)
    assertEquals(s.text(R.string.song_instructions_step), s.status)
    val chips = getField<Array<GltfModelEntity>>(s.view, "chips")
    val badges = getField<Map<Int, GltfModelEntity>>(s.view, "fingerBadges")
    // E D C: the left hand has its little finger on C, so it starts on its third.
    assertEquals(listOf(3), badges.filter { it.value.isEnabled() }.keys.toList())
    val first = game.due[0]
    val second = game.due[1] - first
    // Four seconds after it was due the first note is still at its key, and the song has not moved on.
    s.advanceTo(first + 4000)
    assertTrue(chips[0].isEnabled())
    assertEquals(0f, chips[0].getPose().translation.z, .0015f)
    assertTrue(game.due[0] >= first + 3980)
    assertEquals(second, game.due[1] - game.due[0])
    assertEquals(0, game.nextExpired)
    assertEquals("Hot Cross Buns. Play E4 · finger 3 · 0/17", s.readout.contentDescription.toString())
    // Left alone for two minutes it still waits, but no longer holds the display on. The next key played holds it again.
    val display = s.activity.findViewById<Button>(R.id.studioSongs)
    assertTrue(display.keepScreenOn)
    s.advanceTo(SystemClock.elapsedRealtime() + SpatialSongs.IDLE_MS)
    assertFalse(display.keepScreenOn)
    assertTrue(chips[0].isEnabled() && s.songs.active)
    assertEquals(0f, chips[0].getPose().translation.z, .0015f)
    // The wrong key gets its cross and the note goes on waiting.
    s.activity.playStudioKey(0, 0)
    assertTrue(display.keepScreenOn)
    assertTrue(getField<GltfModelEntity>(s.view, "retry").isEnabled())
    assertTrue(s.readout.contentDescription.contains("Wrong key"))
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
    assertTrue(chips[1].getPose().translation.z < 0)

    // Every note found, however slowly: all of them played, none missed, and no best to beat in a song that waits.
    for ((i, note) in game.chart.notes.withIndex()) {
      if (game.hit(i)) continue
      s.advanceTo(game.due[i] + 700)
      assertFalse(s.readout.contentDescription.contains("Missed"))
      s.activity.playStudioKey(note.semitone, StudioKeys.whiteIndex(note.semitone))
    }
    assertEquals(17, game.matched)
    s.advanceTo(game.end + 40)
    assertEquals("17/17 played · 0 on time · 1 wrong", s.readout.contentDescription.toString())
    assertNull(s.songs.best(game.chart, SongPace.STEP))
    // Done, tapped at the keys, puts the song away with no trip to the panel.
    assertTrue(s.done.performClick())
    s.clock.idle()
    assertFalse(s.songs.active)
    assertNull(s.root.parent)
    assertEquals(s.text(R.string.song_open), s.activity.findViewById<Button>(R.id.studioSongs).text.toString())
    s.controller.pause().stop().destroy()
  }

  @Test fun theBestTimeThroughIsRememberedAndShownWhereThePaceIsChosen() {
    val s = Studio()
    val chart = s.song("Hot Cross Buns")
    s.choose(chart.title, SongHand.NONE)
    s.pick(2)
    assertEquals(100, s.run.bpm)
    // No finger numbers were asked for.
    assertTrue(getField<Map<Int, GltfModelEntity>>(s.view, "fingerBadges").values.none { it.isEnabled() })
    s.playThrough(skip = setOf(3, 4))
    assertEquals("15/17 played · 15 on time", s.readout.contentDescription.toString())
    assertEquals(15 to 15, s.songs.best(chart, SongPace.FULL))
    // Worse the second time: the best stands, and nothing is made of it.
    s.again.performClick()
    s.playThrough(skip = setOf(0, 1, 2))
    assertEquals("14/17 played · 14 on time", s.readout.contentDescription.toString())
    assertEquals(15 to 15, s.songs.best(chart, SongPace.FULL))
    // Better the third.
    s.again.performClick()
    s.playThrough()
    assertEquals("Best yet · 17/17 played · 17 on time", s.readout.contentDescription.toString())
    assertEquals(17 to 17, s.songs.best(chart, SongPace.FULL))
    s.done.performClick()
    s.clock.idle()
    val paces = s.choose(chart.title, SongHand.NONE)
    assertEquals(listOf(s.text(R.string.song_step), "Practice · 75 BPM", "Full tempo · 100 BPM · best 17/17"),
      (0 until paces.listView.adapter.count).map { paces.listView.adapter.getItem(it).toString() })
    paces.dismiss()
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
    s.songs.start(s.song("Ah, vous dirai-je, maman"), SongPace.FULL)
    s.clock.idle()
    val game = s.run
    assertEquals(104, game.bpm)
    assertEquals(48, game.baseMidi)
    assertNull(getField<GltfModelEntity?>(s.view, "badge"))
    assertEquals(.10f, s.root.getPose().translation.x, .0001f)
    assertEquals(-.50f, s.root.getPose().translation.z, .0001f)
    assertEquals(-1f, (s.root.getPose().rotation * Vector3.Right).z, .0001f)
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
    assertEquals(7 * KeyboardSpan.FULL_SIZE_PITCH, cross.getPose().translation.x, .0001f)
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
}
