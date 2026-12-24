package com.pianoreflex.trainer

import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.ExperimentalGltfAnimationApi
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.testing.FakeGltfAnimationFeature
import androidx.xr.scenecore.testing.FakeGltfEntity
import java.io.File
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import org.robolectric.util.ReflectionHelpers.callInstanceMethod
import org.robolectric.util.ReflectionHelpers.getField
import org.robolectric.util.ReflectionHelpers.setField

/**
 * Plays the app at a real piano, from the opening through a round to a song, and films the room.
 *
 * As a test it takes a few frames of each and checks what is in them. With GLASSES_FILM set to a folder it
 * writes the whole film there for tools/glasses_view, to see from the player's seat what a change looks like:
 * docs/development.md says how, and what else can be set.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalGltfAnimationApi::class)
class GlassesFilmTest {
  @get:Rule val scratch = TemporaryFolder()
  private val folder = System.getenv("GLASSES_FILM")
  private val wanted = System.getenv("GLASSES_SCENES").orEmpty().split(",").filter { it.isNotBlank() }
  private val ms = System.getenv("GLASSES_MS")?.toLong() ?: if (folder == null) 1500L else 9000L
  private val song = System.getenv("GLASSES_SONG") ?: "Ode to Joy (Two Hands)"
  private val pace = SongPace.valueOf(System.getenv("GLASSES_PACE") ?: "FULL")

  private val controller by lazy {
    roomQuestionAnswered()
    shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature("android.software.xr.api.spatial", true)
    ShadowChoreographer.setPaused(true)
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    Robolectric.buildActivity(RealPianoGuideTest.MidiActivity::class.java).setup()
  }
  private val activity: MainActivity by lazy { controller.get() }
  private val clock = shadowOf(Looper.getMainLooper())
  private val midi by lazy { getField<NativeMidiController.Listener>(getField<NativeMidiController>(activity, "midi"), "listener") }
  private val studio by lazy { getField<SpatialStudio>(activity, "studio") }
  private val songs get() = getField<SpatialSongs>(studio, "songs")

  @After fun leave() {
    controller.pause().stop().destroy()
    ShadowChoreographer.reset()
  }

  private fun click(id: Int) { activity.findViewById<Button>(id).performClick(); clock.idle() }
  private fun pass(ms: Long) = clock.idleFor(Duration.ofMillis(ms))
  private fun press(note: Int, velocity: Int = 88) = midi.onNoteOn(note, velocity, "Test piano")

  private fun fingertip(right: Boolean, x: Float) {
    val joints = FloatArray(HandJointType.values().size * 3) { Float.NaN }
    floatArrayOf(x, KEYS_UP, KEYS_BACK).copyInto(joints, HandTracker.TIPS[1] * 3)
    getField<HandTracker>(activity, "hands").handListener!!.onHand(right, true, joints)
  }

  /** Opens the studio at a real piano, with the Cs either side of middle C held to line the keys up. */
  private fun open() {
    click(R.id.studioSpace)
    midi.onDevicesChanged(listOf("Test piano"))
    pass(100)
    if (!getField<Boolean>(studio, "realPiano")) click(R.id.studioInstrument)
    fun hold() { fingertip(false, 0f); fingertip(true, 14 * PITCH) }
    hold()
    press(48)
    pass(60)
    press(72)
    hold()
    pass(700)
    // The models play their own animations on the glasses. The library's stand-ins have none until they are given one.
    val session = runBlocking { (Session.create(activity as android.content.Context) as SessionCreateSuccess).session }
    setField(getField<Any>(getField(studio, "guide"), "effects"), "create", { model: GltfModel ->
      GltfModelEntity.create(session, model).also {
        callInstanceMethod<FakeGltfEntity>(it, "getRtGltfEntity\$scenecore").addAnimation(FakeGltfAnimationFeature("clip", 0, 1f))
      }
    })
    // They are built some seconds after the studio has opened.
    repeat(120) { pass(100) }
  }

  private fun film(name: String, block: RoomFilm.() -> Unit): RoomFilm? {
    if (wanted.isNotEmpty() && name !in wanted) return null
    val out = File(folder?.let(::File) ?: scratch.root, name)
    val film = RoomFilm(activity, out)
    film.block()
    val middle = 7 * PITCH
    film.save(Vector3(middle, KEYS_UP + .41f, KEYS_BACK + .33f), Vector3(middle, KEYS_UP + .115f, KEYS_BACK - .30f),
      "{\"c3\":[0,$KEYS_UP,$KEYS_BACK],\"pitch\":$PITCH}")
    println("film: $out, ${film.count} frames, ${film.seen}")
    for (file in film.seen) if (file.endsWith(".glb")) assertTrue(file, File("src/main/assets/studio", file).exists())
    assertTrue(File(out, "film.json").readText().endsWith("]}"))
    return film
  }

  private fun RoomFilm.roll(ms: Long, each: () -> Unit = {}) {
    val until = SystemClock.uptimeMillis() + ms
    while (SystemClock.uptimeMillis() < until) {
      each()
      frame()
      pass(if (folder == null) 250 else 33)
    }
  }

  /** The key for the letter asked for, in the octave of the hand it is asked of. */
  private fun answer(): Int {
    val round = getField<PracticeRound>(activity, "practice")
    return listOf(0, 2, 4, 5, 7, 9, 11)["CDEFGAB".indexOf(round.curNote)] + if (round.curRight) 60 else 48
  }

  @Test fun theRoomIsFilmedFromTheOpeningThroughARoundToASong() {
    open()
    film("opening") { frame() }?.run { assertTrue("$seen", "guide.glb" in seen && "Piano trainer" in seen) }

    film("round") {
      click(R.id.btnStart)
      roll(500)
      repeat(if (folder == null) 2 else 6) { turn ->
        if (turn == 1) {
          press(answer() + 2)
          roll(500)
        }
        press(answer())
        roll(700)
      }
    }?.run { assertTrue("$seen", "strike_ok.glb" in seen && "strike_miss.glb" in seen && "Piano hand and note" in seen) }
    if (activity.studioHost().roundRunning()) click(R.id.btnStart)
    pass(1500)

    click(R.id.studioSongs)
    pass(600)
    val wheel = getField<SongCarousel>(songs, "wheel")
    film("wheel") {
      frame()
      wheel.deck.next.performClick()
      roll(700)
    }?.run { assertTrue("$seen", "Songs" in seen && "Song card 1" in seen) }

    val index = getField<List<SongChart>>(songs, "library").indexOfFirst { it.title == song }
    assertTrue(song, index >= 0)
    callInstanceMethod<Unit>(songs, "pick", from(Int::class.javaPrimitiveType, index))
    pass(1000)
    film("song") {
      wheel.deck.paces[pace.ordinal].performClick()
      pass(300)
      val base = getField<SongPlacement>(songs, "where").base
      if (getField<Boolean>(songs, "armed")) press(base)
      val run = getField<SongRun>(songs, "run")
      assertEquals(song, run.chart.title)
      val played = HashSet<Int>()
      roll(ms) {
        // Every note is played, a little early or late, and now and then the key beside it first.
        for ((i, note) in run.chart.notes.withIndex()) {
          if (i in played || run.due[i] + OFF_THE_BEAT[i % OFF_THE_BEAT.size] > SystemClock.elapsedRealtime()) continue
          played += i
          if (i % 23 == 17) press(base + note.semitone + 1, 70)
          press(base + note.semitone, 70 + i * 13 % 50)
        }
      }
    }?.run { assertTrue("$seen", seen.any { it.startsWith("song_note") } && "Song timing" in seen) }
  }

  private companion object {
    /** Where the keys are: middle C is an octave right of the space's origin, half a metre in front of it. */
    const val KEYS_UP = .74f
    const val KEYS_BACK = -.5f
    const val PITCH = KeyboardSpan.FULL_SIZE_PITCH
    val OFF_THE_BEAT = longArrayOf(0, 12, -18, 25, -8, 5)
  }
}
