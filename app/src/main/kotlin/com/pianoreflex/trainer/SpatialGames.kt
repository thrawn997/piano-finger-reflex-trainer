package com.pianoreflex.trainer

import android.content.Context
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.scene
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/**
 * Games at the keys: played for the fun of it, with what the lessons teach. For now there is one, [StarGame], seen in
 * [StarField]. Nothing played in a game goes into the player's history, and no level or step of the path depends on it;
 * only the best score is kept, by itself.
 *
 * @param placement the keys to play at, or null, having said why, while there are none.
 * @param onActive a game takes the keys, or gives them back.
 */
internal class SpatialGames(private val activity: MainActivity, private val session: Session, private val eyes: () -> Vector3?,
  private val placement: () -> SongPlacement?, private val onActive: (Boolean) -> Unit) : Choreographer.FrameCallback {
  private enum class Phase { AWAY, READY, PLAYING, ENDING, OVER }

  private val host: StudioHost = activity.studioHost()
  private val kept = activity.getSharedPreferences("games", Context.MODE_PRIVATE)
  private val clock = Choreographer.getInstance()
  private val button = activity.findViewById<View>(R.id.studioGames)

  /** A key was right or wrong, in the colour that says so. */
  var onMark: ((Int, Int) -> Unit)? = null
  /** How well it is going, from 0 to 1. */
  var onHeat: ((Float) -> Unit)? = null
  /** The song whose notes are falling, or null when none is: the night over the water is that song's. */
  var onWave: ((SongChart?) -> Unit)? = null
  /** A star fell into the water, so far to the right of its middle. */
  var onSplash: ((Float) -> Unit)? = null
  /** A wave has been got through. */
  var onCleared: (() -> Unit)? = null
  /** There has never been a better game. */
  var onBest: (() -> Unit)? = null

  private var phase = Phase.AWAY
  private var available = false
  private var preparing: Job? = null
  private var field: StarField? = null
  private var card: StudioPanel? = null
  private var stopper: StudioPanel? = null
  private var where: SongPlacement? = null
  private var game: StarGame? = null
  private var face by mutableStateOf(GameFace(0))

  private var checkedAt = 0L
  private var overAt = 0L
  private var lastKey = 0L
  private var quietUntil = 0L
  private var ignoredTaps = 0
  private var startedAt = 0L
  private var drawnAt = 0L
  private var pictures = 0
  private var late = 0

  /** Whether a game has the keys. */
  val active get() = phase != Phase.AWAY
  /** A game has its card or itself up at the keys. Not yet while its panels are being made, which takes a moment the first time. */
  var showing = false
    private set

  private val originChanged = Runnable { refresh() }

  init {
    try { session.scene.activitySpace.addOriginChangedListener(ContextCompat.getMainExecutor(activity), originChanged) }
    catch (e: RuntimeException) { DiagLog.log("game", "using periodic keyboard position checks: $e") }
    button.setOnClickListener { if (active) stop() else open() }
  }

  /** Whether there is a piano to play a game at. */
  fun available(on: Boolean) {
    available = on
    button.visibility = if (on) View.VISIBLE else View.GONE
    if (!on) stop()
  }

  private val best get() = kept.getInt(BEST, 0)

  fun open() {
    if (!available || active) return
    where = placement() ?: return
    phase = Phase.READY
    quietUntil = Long.MAX_VALUE
    onActive(true)
    preparing = activity.lifecycleScope.launch {
      try {
        if (field == null) {
          field = StarField(activity, session)
          // The picture in hand goes out before the next panels are made.
          yield()
          val stage = field!!.stage
          card = StudioPanel(activity, session, "Game card", FloatSize2d(SpatialDock.WIDTH, SpatialDock.CARD_HEIGHT), SpatialDock.UNITS, Pose.Identity, stage) {
            GameCard(face, { if (meant("Start")) begin() }) { if (meant("Leave")) stop() }
          }
          stopper = StudioPanel(activity, session, "Stop the game", FloatSize2d(STOP_WIDTH, STOP_HEIGHT), STOP_UNITS, Pose.Identity, stage) {
            GameStop { if (meant("Stop")) stop() }
          }
          DiagLog.log("game", "the falling stars and their cards are made")
        }
        ready()
        showing = true
        onActive(true)
        clock.removeFrameCallback(this@SpatialGames)
        clock.postFrameCallback(this@SpatialGames)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        failed(e)
      }
    }
  }

  /** The card says what the game is. It starts with a key or the button. */
  private fun ready() {
    val at = where ?: return
    lay(at)
    game = null
    face = GameFace(best)
    field?.open()
    card?.entity?.setEnabled(true)
    quietUntil = SystemClock.elapsedRealtime() + OPENED_GUARD_MS
    ignoredTaps = 0
    keepOn(true)
    DiagLog.log("game", "falling stars is ready: best so far $best")
  }

  private fun lay(at: SongPlacement) {
    val eye = at.eye(eyes())
    field?.place(at, eye)
    val card = Vector3(at.wheel.x, KeyboardSpan.STAND_UP * at.scale, -KeyboardSpan.STAND_BACK * at.scale)
    this.card?.entity?.setPose(Pose(card, SongRunway.facing(at.adjustable)))
    val stop = Vector3(at.wheel.x + STOP_ASIDE * at.scale, STOP_UP * at.scale, -STOP_BACK * at.scale)
    stopper?.entity?.setPose(Pose(stop, SongRunway.leaned(eye, stop)))
  }

  private fun begin() {
    val at = where ?: return
    val now = SystemClock.elapsedRealtime()
    val songs = SongChart.library
    // A real piano has more keys than the ones that were lined up.
    val keys = if (at.adjustable) PIANO else at.midiRange
    game = StarGame(songs, StarNotes.at(host.pathStepNumber()), keys, Random.Default).also { it.start(now) }
    phase = Phase.PLAYING
    startedAt = now
    drawnAt = 0L
    pictures = 0
    late = 0
    field?.begin(now)
    card?.entity?.setEnabled(false)
    stopper?.entity?.setEnabled(true)
    keepOn(true)
    host.uiTick(4)
    onHeat?.invoke(0f)
    DiagLog.log("game", "falling stars begins")
  }

  /** A key was played while a game has the keys. Returns whether it took it. */
  fun press(midi: Int): Boolean {
    if (!active) return false
    val now = SystemClock.elapsedRealtime()
    lastKey = now
    when (phase) {
      Phase.READY -> if (now >= quietUntil) begin()
      // The hands are still at the keys as the last star is lost: only a C is taken for wanting another game.
      Phase.OVER -> if (midi.mod(12) == 0 && now >= quietUntil) begin()
      Phase.PLAYING -> play(midi, now)
      else -> Unit
    }
    return true
  }

  private fun play(midi: Int, now: Long) {
    val game = game ?: return
    val field = field ?: return
    val before = game.times
    when (val answer = game.press(midi, now)) {
      is StarAnswer.Caught -> {
        val hue = if (answer.star.sharp) Look.LILAC else if (answer.star.clef != null) Look.SKY else Look.GOLD
        field.caught(answer.star, midi, answer.points, hue, now)
        host.starCaught(midi, if (game.times > before) game.times else 0)
        onMark?.invoke(midi, hue and 0xffffff)
        onHeat?.invoke(game.row / HOTTEST)
      }
      StarAnswer.Stray -> {
        field.played(midi)
        onMark?.invoke(midi, Glow.WRONG)
        onHeat?.invoke(0f)
      }
      StarAnswer.Late, StarAnswer.Idle -> field.played(midi)
    }
  }

  override fun doFrame(frameTimeNanos: Long) {
    if (!active) return
    clock.postFrameCallback(this)
    try { frame(SystemClock.elapsedRealtime()) } catch (e: RuntimeException) { failed(e) }
  }

  private fun frame(now: Long) {
    val field = field ?: return
    if (now - checkedAt >= CHECK_MS) {
      checkedAt = now
      refresh()
    }
    val game = game
    if (game != null && phase == Phase.PLAYING) {
      if (drawnAt != 0L) {
        pictures++
        if (now - drawnAt > LATE_MS) late++
      }
      drawnAt = now
      for (event in game.frame(now)) told(event, field, now)
    }
    if (phase == Phase.ENDING && now >= overAt) over()
    field.frame(game, now)
  }

  private fun told(event: StarEvent, field: StarField, now: Long) {
    when (event) {
      is StarEvent.Wave -> {
        field.say("", activity.getString(R.string.game_wave_number, event.number), now + StarGame.NAMED_MS)
        if (event.number > 1) host.uiTick(3)
        onWave?.invoke(event.song)
      }
      is StarEvent.Born -> field.born(event.star)
      is StarEvent.Lost -> {
        field.lost(event.star, now)
        host.starLost()
        onSplash?.invoke(field.along(event.star))
        onHeat?.invoke(0f)
      }
      is StarEvent.Cleared -> {
        field.say(activity.getString(R.string.game_that_was), event.song.title, now + NAMED_FOR_MS)
        host.milestoneChime(if (event.clean) 2 else 0)
        onCleared?.invoke()
        DiagLog.log("game", "wave ${event.number} done${if (event.clean) ", nothing lost and no other key" else ""}: ${event.song.title}")
      }
      StarEvent.Over -> {
        phase = Phase.ENDING
        overAt = now + ENDING_MS
        stopper?.entity?.setEnabled(false)
      }
    }
  }

  /** The last lantern is out. What there is to say of the game is said where it was started from. */
  private fun over() {
    val game = game ?: return
    phase = Phase.OVER
    val won = game.score > best
    if (won) kept.edit { putInt(BEST, game.score).putInt(BEST_WAVE, game.wave) }
    told(game, "over")
    face = GameFace(best, GameEnd(game.score, game.wave, game.caught, game.longest, game.hardest?.replace("\u266F", " sharp"), won))
    this.game = null
    field?.open()
    card?.entity?.setEnabled(true)
    quietUntil = SystemClock.elapsedRealtime() + RESULT_GUARD_MS
    ignoredTaps = 0
    keepOn(false)
    onHeat?.invoke(0f)
    if (won) {
      host.songFanfare(3)
      onBest?.invoke()
    }
    host.updateLogCopy()
  }

  private fun told(game: StarGame, how: String) = DiagLog.log("game", "falling stars $how: wave ${game.wave}, ${game.caught} stars, ${game.score} points, " +
    "${game.longest} in a row, ${(SystemClock.elapsedRealtime() - startedAt) / 1000} s" + (game.hardest?.let { ", $it lost most" } ?: "") +
    "; $pictures pictures, $late of them late")

  /** A tap this soon after a key was played, or before the card has been there long enough to be read, was not meant. */
  private fun meant(what: String): Boolean {
    val now = SystemClock.elapsedRealtime()
    val taps = PanelTaps.of(activity)
    if (taps.stray(this)) return false
    if (now - lastKey >= SpatialSongs.TAP_GUARD_MS && now >= quietUntil) {
      taps.taken(this)
      return true
    }
    if (ignoredTaps++ < 5) DiagLog.log("game", "$what tapped as a key was played or before it could be read: ignored")
    return false
  }

  /** The keys have been found a little way from where they were. */
  fun keysMoved() {
    if (!active) return
    where = placement() ?: return
    lay(where!!)
  }

  private fun refresh() {
    try { field?.refresh() }
    catch (e: RuntimeException) { DiagLog.log("game", "could not refresh the keyboard position: $e") }
  }

  /** Nobody touches the screen in a game. */
  private fun keepOn(on: Boolean) { if (button.keepScreenOn != on) button.keepScreenOn = on }

  private fun failed(e: Exception) {
    DiagLog.log("game", "the game could not go on: $e")
    stop()
  }

  fun stop() {
    if (!active) return
    preparing?.cancel()
    clock.removeFrameCallback(this)
    if (phase == Phase.PLAYING) game?.let { told(it, "left") }
    phase = Phase.AWAY
    showing = false
    game = null
    keepOn(false)
    try {
      card?.entity?.setEnabled(false)
      stopper?.entity?.setEnabled(false)
      field?.hide()
    } catch (e: RuntimeException) {
      DiagLog.log("game", "the game could not be put away: $e")
    }
    onHeat?.invoke(0f)
    onWave?.invoke(null)
    onActive(false)
  }

  fun close() {
    available(false)
    try { session.scene.activitySpace.removeOriginChangedListener(originChanged) } catch (_: RuntimeException) { }
    button.setOnClickListener(null)
    card?.close()
    stopper?.close()
    card = null
    stopper = null
    try { field?.close() } catch (e: RuntimeException) { DiagLog.log("game", "the field was already gone: $e") }
    field = null
  }

  companion object {
    const val BEST = "stars/best"
    const val BEST_WAVE = "stars/wave"
    /** The keys of the smallest full keyboard, five octaves. */
    private val PIANO = 36..96
    /** So many in a row are as good as it gets. */
    private const val HOTTEST = 30f
    private const val CHECK_MS = 1000L
    private const val LATE_MS = 34L
    const val OPENED_GUARD_MS = 700L
    const val RESULT_GUARD_MS = 1800L
    const val ENDING_MS = 1100L
    private const val NAMED_FOR_MS = 2500L
    const val STOP_WIDTH = .080f
    const val STOP_HEIGHT = .038f
    const val STOP_UNITS = 140f
    const val STOP_ASIDE = .300f
    const val STOP_UP = .046f
    const val STOP_BACK = .165f
  }
}
