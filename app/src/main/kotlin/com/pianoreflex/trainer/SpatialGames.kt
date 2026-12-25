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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/**
 * Games at the keys: played for the fun of it, with what the lessons teach. Their card is where they are chosen from, begun, and told how
 * they went.
 *
 * @param placement the keys to play at, or null, having said why, while there are none.
 * @param onActive a game takes the keys, or gives them back.
 */
internal class SpatialGames(private val activity: MainActivity, private val session: Session, private val eyes: () -> Vector3?,
  private val placement: () -> SongPlacement?, private val onActive: (Boolean) -> Unit, private val world: GameWorld) : Choreographer.FrameCallback {
  private enum class Phase { AWAY, READY, PLAYING, ENDING, OVER }

  private val host: StudioHost = activity.studioHost()
  private val kept = activity.getSharedPreferences("games", Context.MODE_PRIVATE)
  private val clock = Choreographer.getInstance()
  private val button = activity.findViewById<View>(R.id.studioGames)

  private var phase = Phase.AWAY
  private var available = false
  private var preparing: Job? = null
  private var stage: GameStage? = null
  private var games = emptyList<Game>()
  private var game: Game? = null
  private var card: StudioPanel? = null
  private var stopper: StudioPanel? = null
  private var asider: StudioPanel? = null
  private var aside by mutableStateOf("")
  private var where: SongPlacement? = null
  private var face by mutableStateOf(GamesFace(emptyList(), 0))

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

  fun open() {
    if (!available || active) return
    where = placement() ?: return
    phase = Phase.READY
    quietUntil = Long.MAX_VALUE
    onActive(true)
    prepare {
      val stage = stage ?: GameStage(activity, session, eyes).also {
        stage = it
        games = listOf(StarPlay(host, it, world, kept), EchoPlay(host, it, world, kept), JamPlay(host, it, world, kept))
      }
      if (card == null) {
        card = StudioPanel(activity, session, "Game card", FloatSize2d(SpatialDock.WIDTH, SpatialDock.CARD_HEIGHT), SpatialDock.UNITS, Pose.Identity, stage.entity) {
          GameCard(face, { if (meant("A game")) choose(it) }, { if (meant("Start")) begin() }) { if (meant("Leave")) stop() }
        }
        stopper = StudioPanel(activity, session, "Stop the game", FloatSize2d(STOP_WIDTH, STOP_HEIGHT), STOP_UNITS, Pose.Identity, stage.entity) {
          GameStop { if (meant("Stop")) finish() }
        }
        // The picture in hand goes out before the next panels are made.
        yield()
      }
      ready(games.firstOrNull { it.id == kept.getString(LAST, null) } ?: games.first())
      showing = true
      onActive(true)
      clock.removeFrameCallback(this)
      clock.postFrameCallback(this)
    }
  }

  private fun prepare(work: suspend () -> Unit) {
    preparing = activity.lifecycleScope.launch {
      try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
    }
  }

  /** The card says what games there are, and what there is to do in the one that is chosen. It starts with a key or the button. */
  private suspend fun ready(chosen: Game) {
    game?.clear()
    game = chosen
    face = GamesFace(games.map { it.offer() }, games.indexOf(chosen))
    lay(where ?: return)
    stage?.entity?.setEnabled(true)
    card?.entity?.setEnabled(true)
    yield()
    if (chosen.aside != null && asider == null) {
      asider = StudioPanel(activity, session, "Beside the game", FloatSize2d(ASIDE_WIDTH, STOP_HEIGHT), ASIDE_WIDTH / STOP_WIDTH * STOP_UNITS, Pose.Identity, stage!!.entity) {
        GameAside(aside) { if (meant(aside)) game?.aside(SystemClock.elapsedRealtime())?.also { host.uiTick(2) } }
      }
      lay(where!!)
      yield()
    }
    chosen.make()
    chosen.lay()
    chosen.rest()
    quietUntil = SystemClock.elapsedRealtime() + OPENED_GUARD_MS
    ignoredTaps = 0
    keepOn(true)
    DiagLog.log("game", "${chosen.id} is ready: best so far ${chosen.offer().best ?: "none"}")
  }

  /** Another game than the one whose card this is. */
  private fun choose(index: Int) {
    val other = games.getOrNull(index)
    if (phase != Phase.READY || other == null || other === game || preparing?.isActive == true) return
    kept.edit { putString(LAST, other.id) }
    host.uiTick(2)
    quietUntil = Long.MAX_VALUE
    prepare { ready(other) }
  }

  private fun lay(at: SongPlacement) {
    val stage = stage ?: return
    stage.place(at)
    val card = stage.at(0f, KeyboardSpan.STAND_UP, KeyboardSpan.STAND_BACK)
    this.card?.entity?.setPose(Pose(card, SongRunway.facing(at.adjustable)))
    for ((button, aside) in listOf(stopper to STOP_ASIDE, asider to STOP_WIDTH / 2f - ASIDE_WIDTH / 2f - STOP_ASIDE)) {
      val to = stage.at(aside, STOP_UP, STOP_BACK)
      button?.entity?.setPose(Pose(to, SongRunway.leaned(stage.eye, to)))
    }
  }

  private fun begin() {
    val game = game ?: return
    val now = SystemClock.elapsedRealtime()
    phase = Phase.PLAYING
    startedAt = now
    drawnAt = 0L
    pictures = 0
    late = 0
    kept.edit { putString(LAST, game.id) }
    game.begin(now)
    card?.entity?.setEnabled(false)
    stopper?.entity?.setEnabled(true)
    aside = game.aside.orEmpty()
    asider?.entity?.setEnabled(aside.isNotEmpty())
    keepOn(true)
    host.uiTick(4)
    DiagLog.log("game", "${game.id} begins")
  }

  /** A key was played while a game has the keys. Returns whether it took it. */
  fun press(midi: Int): Boolean {
    if (!active) return false
    val now = SystemClock.elapsedRealtime()
    lastKey = now
    when (phase) {
      Phase.READY -> if (now >= quietUntil) begin()
      // The hands are still at the keys as a game ends: only a C is taken for wanting another.
      Phase.OVER -> if (midi.mod(12) == 0 && now >= quietUntil) begin()
      Phase.PLAYING -> game?.press(midi, now)
      else -> Unit
    }
    return true
  }

  override fun doFrame(frameTimeNanos: Long) {
    if (!active) return
    clock.postFrameCallback(this)
    try { frame(SystemClock.elapsedRealtime()) } catch (e: RuntimeException) { failed(e) }
  }

  private fun frame(now: Long) {
    if (now - checkedAt >= CHECK_MS) {
      checkedAt = now
      refresh()
    }
    val game = game ?: return
    when (phase) {
      Phase.PLAYING -> {
        if (drawnAt != 0L) {
          pictures++
          if (now - drawnAt > LATE_MS) late++
        }
        drawnAt = now
        val on = game.frame(now)
        game.aside?.let { if (it != aside) aside = it }
        if (!on) {
          phase = Phase.ENDING
          overAt = now + ENDING_MS
          buttonsOff()
        }
      }
      // What was going on as it ended is seen through.
      Phase.ENDING -> {
        game.frame(now)
        if (now >= overAt) over(game)
      }
      else -> Unit
    }
  }

  /** The button beside the keys: a game that has an end of its own comes to it, and any other is left. */
  private fun finish() {
    if (phase == Phase.PLAYING && game?.stop(SystemClock.elapsedRealtime()) == true) buttonsOff() else stop()
  }

  private fun buttonsOff() {
    stopper?.entity?.setEnabled(false)
    asider?.entity?.setEnabled(false)
  }

  /** What there is to say of the game is said where it was started from. */
  private fun over(game: Game) {
    phase = Phase.OVER
    told(game, "over")
    val end = game.end()
    game.clear()
    game.rest()
    face = GamesFace(games.map { it.offer() }, games.indexOf(game), end)
    card?.entity?.setEnabled(true)
    quietUntil = SystemClock.elapsedRealtime() + RESULT_GUARD_MS
    ignoredTaps = 0
    keepOn(false)
    world.heat(0f)
    if (end.won) {
      host.songFanfare(3)
      world.best()
    }
    host.updateLogCopy()
  }

  private fun told(game: Game, how: String) = DiagLog.log("game", "${game.id} $how: ${game.told()}, ${(SystemClock.elapsedRealtime() - startedAt) / 1000} s; " +
    "$pictures pictures, $late of them late")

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
    if (!active || stage == null) return
    val at = placement() ?: return
    where = at
    lay(at)
    game?.lay()
  }

  private fun refresh() {
    try { stage?.refresh() }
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
    keepOn(false)
    try {
      card?.entity?.setEnabled(false)
      buttonsOff()
      game?.clear()
      stage?.entity?.setEnabled(false)
    } catch (e: RuntimeException) {
      DiagLog.log("game", "the game could not be put away: $e")
    }
    world.heat(0f)
    world.night(null)
    onActive(false)
  }

  fun close() {
    available(false)
    try { session.scene.activitySpace.removeOriginChangedListener(originChanged) } catch (_: RuntimeException) { }
    button.setOnClickListener(null)
    card?.close()
    stopper?.close()
    asider?.close()
    card = null
    stopper = null
    asider = null
    try { stage?.close() } catch (e: RuntimeException) { DiagLog.log("game", "the stage was already gone: $e") }
    stage = null
    games = emptyList()
    game = null
  }

  companion object {
    /** The game that was played last. */
    const val LAST = "last"
    private const val CHECK_MS = 1000L
    private const val LATE_MS = 34L
    const val OPENED_GUARD_MS = 700L
    const val RESULT_GUARD_MS = 1800L
    const val ENDING_MS = 1100L
    const val STOP_WIDTH = .080f
    const val STOP_HEIGHT = .038f
    const val STOP_UNITS = 140f
    const val ASIDE_WIDTH = .112f
    const val STOP_ASIDE = .300f
    const val STOP_UP = .046f
    const val STOP_BACK = .165f
  }
}
