package com.pianoreflex.trainer

import android.content.Context
import android.os.SystemClock
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.ExperimentalGltfAnimationApi
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.testing.FakeGltfAnimationFeature
import androidx.xr.scenecore.testing.FakeGltfEntity
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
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

  /** Three steps of the path are done, and one that comes later. */
  private val piano by lazy { AtThePiano { it.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE).edit().putInt("pathReached", 0b10000111).commit() } }

  @After fun leave() = piano.close()

  private fun press(note: Int, velocity: Int = 88) = piano.press(note, velocity)
  private fun pass(ms: Long) = piano.pass(ms)

  /** Opens the studio at a real piano, with the Cs either side of middle C held to line the keys up. */
  private fun open() {
    // Ten of the fourteen clean runs that the fourth step asks for.
    val history = getField<MutableList<TrainerAudioStore.Rep>>(piano.activity, "history")
    for (i in 0 until 10) history += TrainerAudioStore.Rep(System.currentTimeMillis() - 400_000 + i * 5000, StatsStore.RUNS, i % 2 == 0, 1, StatsStore.WHITE_NOTES[i / 2],
      900, true, -1, 2400, 84, true)
    callInstanceMethod<Unit>(piano.activity, "refreshPath", from(Boolean::class.javaPrimitiveType, false))
    piano.open()
    piano.lineUp()
    // The models play their own animations on the glasses. The library's stand-ins have none until they are given one.
    setField(getField<Any>(getField(piano.studio, "guide"), "effects"), "create", { model: GltfModel ->
      GltfModelEntity.create(piano.session, model).also {
        callInstanceMethod<FakeGltfEntity>(it, "getRtGltfEntity\$scenecore").addAnimation(FakeGltfAnimationFeature("clip", 0, 1f))
      }
    })
    // They are built some seconds after the studio has opened.
    repeat(120) { pass(100) }
  }

  private fun film(name: String, block: RoomFilm.() -> Unit): RoomFilm? {
    if (wanted.isNotEmpty() && name !in wanted) return null
    val out = File(folder?.let(::File) ?: scratch.root, name)
    val film = RoomFilm(piano.activity, piano.session, out)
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

  /** Looks a step of a lesson up on the console and begins it. */
  private fun begin(lesson: Int, step: Int): SpatialDock {
    val console = getField<SpatialDock>(piano.studio, "dock")
    for (act in listOf({ console.open(Page.LESSONS) }, { console.openLesson(lesson) }, { console.pickStep(step); Unit }, { console.tap("Step"); Unit })) {
      act()
      pass(500)
    }
    return console
  }

  /** The key for the letter asked for, in the octave of the hand it is asked of. */
  private fun answer(): Int {
    val round = getField<PracticeRound>(piano.activity, "practice")
    return listOf(0, 2, 4, 5, 7, 9, 11)["CDEFGAB".indexOf(round.curNote)] + if (round.curRight) 60 else 48
  }

  @Test fun theRoomIsFilmedFromTheOpeningThroughARoundToASong() {
    open()
    film("opening") { frame() }?.run { assertTrue("$seen", seen.containsAll(listOf("guide.glb", "Piano trainer", "Night lake", "Night sky"))) }

    film("lessons") {
      // A step after the player's own is looked up and put on the card, and the way back is taken.
      val console = getField<SpatialDock>(piano.studio, "dock")
      for (act in listOf({ console.open(Page.LESSONS) }, { console.openLesson(2) }, { console.pickStep(5); Unit }, { console.backToPath() })) {
        roll(1200)
        act()
      }
      roll(1200)
    }?.run { assertTrue("$seen", seen.containsAll(listOf("Piano trainer", "Night sky"))) }

    film("round") {
      piano.click(R.id.btnStart)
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
    if (piano.activity.studioHost().roundRunning()) piano.click(R.id.btnStart)
    pass(1500)

    film("run") {
      setField(piano.activity, "lettersOnly", false)
      setField(piano.activity, "runs", true)
      piano.click(R.id.btnStart)
      roll(500)
      val asked = answer()
      val way = if (getField<PracticeRound>(piano.activity, "practice").curRight) 1 else -1
      val white = StudioKeys.whiteIndex(asked)
      fun play(vararg places: Int) = places.forEach { press(StudioKeys.semitoneOfWhite(white + way * it)); roll(180) }
      // The third key is wrong, and the hand goes on to the end before it goes back.
      play(0, 1, 3, 2, 1, 0)
      roll(900)
      play(0, 1, 2, 3, 4, 3, 2, 1, 0)
      roll(700)
    }?.run { assertTrue("$seen", seen.containsAll(listOf("Key lights", "Piano hand and note"))) }
    if (piano.activity.studioHost().roundRunning()) piano.click(R.id.btnStart)
    setField(piano.activity, "runs", false)
    setField(piano.activity, "lettersOnly", true)
    pass(1500)

    film("rhythm") {
      // A phrase is played: one note early, one late, one not at all.
      val console = begin(3, 7)
      roll(1200)
      press(48)
      val rhythm = piano.activity.rhythm
      val phrase = rhythm.phrase
      val played = HashSet<Int>()
      val down = HashMap<Int, Long>()
      roll(if (folder == null) 7000 else 17_500) {
        val now = SystemClock.elapsedRealtime()
        for ((i, note) in phrase.notes.withIndex()) {
          val off = when (i) { 3 -> -190; 6 -> 200; else -> OFF_THE_BEAT[i % OFF_THE_BEAT.size].toInt() }
          if (i == 7 || i in played || !rhythm.running || Rhythm.beatAt(rhythm.start, rhythm.bpm, note.beat) + off > now) continue
          played += i
          val key = listOf(60, 64, 62, 67, 65, 64)[i % 6]
          press(key, 70 + i * 13 % 50)
          down[key] = now + (note.beats * Rhythm.beatMs(rhythm.bpm) * .88).toLong()
        }
        for (key in down.filterValues { it <= now }.keys) {
          piano.release(key)
          down -= key
        }
      }
      console.tap("Start")
    }?.run { assertTrue("$seen", seen.containsAll(listOf("Phrase 1", "Piano controls")) && ("Ray 1" in seen || "Ray 2" in seen)) }
    pass(1000)

    film("scale") {
      // Three runs: in one the thumb comes late, one goes wrong, and one is as it should be.
      val console = begin(4, 9)
      roll(3600)
      fun play(keys: List<Int>, slow: Int = -1) {
        for ((i, key) in keys.withIndex()) {
          press(key, 74 + i * 13 % 9)
          if (i > 0) piano.release(keys[i - 1])
          roll(if (i + 1 == slow) 640 else 380)
        }
        piano.release(keys.last())
      }
      val keys = Scale.keys(true).toList()
      play(keys, slow = 3)
      roll(2700)
      play(keys.take(3) + 67)
      roll(700)
      play(keys)
      roll(2200)
      console.tap("Start")
    }?.run { assertTrue("$seen", seen.containsAll(listOf("Run 1", "Run 2", "Key lights")) && ("Ray 1" in seen || "Ray 2" in seen)) }
    pass(1000)

    piano.click(R.id.studioSongs)
    val songs = piano.songs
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
    }?.run { assertTrue("$seen", "Song road" in seen && "Song sign" in seen) }
    songs.stop()
    pass(600)

    val games = getField<SpatialGames>(piano.studio, "games")
    piano.click(R.id.studioGames)
    pass(900)
    film("game") {
      frame()
      press(60)
      var seen = 0
      var last = 0L
      roll(if (folder == null) 7000 else ms) {
        // Every star is played well before the water, but for the fourth, which is left to fall.
        val now = SystemClock.elapsedRealtime()
        val star = getField<StarGame?>(getField<StarPlay>(games, "game"), "game")?.stars?.firstOrNull { it.id != 4 && it.down(now) > .45f && now - last > 700 }
        if (star != null) {
          last = now
          press(star.midi, 70 + 13 * seen++ % 50)
        }
      }
    }?.run { assertTrue("$seen", seen.containsAll(listOf("Game card", "Star 1", "Star words", "Star score", "Lanterns", "Stop the game")) && ("Ray 1" in seen || "Ray 2" in seen)) }

    fun card(game: Int) {
      if (getField<Any>(games, "phase").toString() != "READY") {
        games.stop()
        pass(400)
        piano.click(R.id.studioGames)
        pass(900)
      }
      callInstanceMethod<Unit>(games, "choose", from(Int::class.javaPrimitiveType, game))
      pass(900)
    }
    card(1)
    film("echo") {
      frame()
      press(60)
      if (folder == null) pass(3500)
      var last = 0L
      roll(if (folder == null) 1500 else ms) {
        val echo = getField<EchoGame?>(getField<EchoPlay>(games, "game"), "game") ?: return@roll
        val now = SystemClock.elapsedRealtime()
        if (echo.turn && now - last > 430) {
          last = now
          press(echo.notes[echo.played].midi, 70 + echo.played * 7 % 40)
        }
      }
    }?.run { assertTrue("$seen", seen.containsAll(listOf("Game card", "Constellation", "Whose turn", "Lanterns at the keys", "Constellations found"))) }

    card(2)
    film("jam") {
      frame()
      press(60)
      var at = 0
      roll(if (folder == null) 5000 else ms) {
        // A tune of the player's own, bar after bar, over whatever the band plays.
        val jam = getField<JamGame?>(getField<JamPlay>(games, "game"), "game") ?: return@roll
        val beats = (SystemClock.elapsedRealtime() - jam.barAt) * jam.mood.bpm / 60_000f + jam.number * jam.mood.beats
        val (beat, key) = OWN_TUNE[at % OWN_TUNE.size]
        if (jam.bar != null && beats >= 4 + beat + at / OWN_TUNE.size * 16) {
          at++
          press(key, 76 + at * 11 % 30)
        }
      }
    }?.run { assertTrue("$seen", seen.containsAll(listOf("Game card", "What is played", "Chord 1", "Chord 2", "Key lights", "Beside the game", "Stop the game"))) }
  }

  private companion object {
    const val KEYS_UP = AtThePiano.KEYS_UP
    const val KEYS_BACK = AtThePiano.KEYS_BACK
    const val PITCH = AtThePiano.PITCH
    val OFF_THE_BEAT = longArrayOf(0, 12, -18, 25, -8, 5)
    /** The beats of four bars and the keys that are played on them. */
    val OWN_TUNE = listOf(0f to 64, 1f to 67, 1.5f to 69, 2f to 72, 3.5f to 69, 4f to 67, 5.5f to 64, 6f to 62, 8f to 60, 8.5f to 62, 9f to 64, 10f to 67, 11.5f to 64,
      12f to 62, 13f to 67, 13.5f to 69, 14f to 74)
  }
}
