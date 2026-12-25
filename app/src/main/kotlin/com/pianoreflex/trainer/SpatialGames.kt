package com.pianoreflex.trainer

import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import kotlinx.coroutines.yield

/**
 * Games at the keys: played for the fun of it, with what the lessons teach. Their card is where they are chosen from, begun, and told how
 * they went.
 *
 * @param keys the keys to play at, or null, having said why, while there are none.
 * @param onActive a game takes the keys, or gives them back.
 */
internal class SpatialGames(activity: MainActivity, session: Session, eyes: () -> Vector3?, private val keys: () -> SongPlacement?, onActive: (Boolean) -> Unit,
  private val world: GameWorld) : StageShow(activity, session, eyes, onActive) {
  private enum class Phase { AWAY, READY, PLAYING, ENDING, OVER }

  private val kept = activity.getSharedPreferences("games", Context.MODE_PRIVATE)
  private val button = activity.findViewById<View>(R.id.studioGames)

  private var phase = Phase.AWAY
  private var available = false
  private var games = emptyList<Game>()
  private var game: Game? = null
  private var card: StudioPanel? = null
  private var stopper: StudioPanel? = null
  private var asider: StudioPanel? = null
  private var aside by mutableStateOf("")
  private var face by mutableStateOf(GamesFace(emptyList(), 0))

  private var overAt = 0L
  private var lastKey = 0L
  private var quietUntil = 0L
  private var ignoredTaps = 0

  override val active get() = phase != Phase.AWAY
  /** A game has its card or itself up at the keys. Not yet while its panels are being made, which takes a moment the first time. */
  var showing = false
    private set

  init {
    button.setOnClickListener { if (active) stop() else open() }
  }

  override fun placement() = keys()

  /** Whether there is a piano to play a game at. */
  fun available(on: Boolean) {
    available = on
    button.visibility = if (on) View.VISIBLE else View.GONE
    if (!on) stop()
  }

  fun open() {
    if (!available || active || !find()) return
    phase = Phase.READY
    quietUntil = Long.MAX_VALUE
    onActive(true)
    prepare {
      val stage = stage()
      if (games.isEmpty()) games = listOf(StarPlay(host, stage, world, kept), EchoPlay(host, stage, world, kept), JamPlay(host, stage, world, kept))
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
      roll()
    }
  }

  /** The card says what games there are, and what there is to do in the one that is chosen. It starts with a key or the button. */
  private suspend fun ready(chosen: Game) {
    game?.clear()
    game = chosen
    face = GamesFace(games.map { it.offer() }, games.indexOf(chosen))
    lay()
    stage?.entity?.setEnabled(true)
    card?.entity?.setEnabled(true)
    yield()
    if (chosen.aside != null && asider == null) {
      asider = StudioPanel(activity, session, "Beside the game", FloatSize2d(ASIDE_WIDTH, STOP_HEIGHT), ASIDE_WIDTH / STOP_WIDTH * STOP_UNITS, Pose.Identity, stage!!.entity) {
        GameAside(aside) { if (meant(aside)) game?.aside(SystemClock.elapsedRealtime())?.also { host.uiTick(2) } }
      }
      lay()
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
    if (phase != Phase.READY || other == null || other === game || preparingIt) return
    kept.edit { putString(LAST, other.id) }
    host.uiTick(2)
    quietUntil = Long.MAX_VALUE
    prepare { ready(other) }
  }

  override fun lay(stage: GameStage, at: SongPlacement) {
    val card = stage.at(0f, KeyboardSpan.STAND_UP, KeyboardSpan.STAND_BACK)
    this.card?.entity?.setPose(Pose(card, SongRunway.facing(at.adjustable)))
    for ((button, aside) in listOf(stopper to STOP_ASIDE, asider to STOP_WIDTH / 2f - ASIDE_WIDTH / 2f - STOP_ASIDE)) {
      val to = stage.at(aside, STOP_UP, STOP_BACK)
      button?.entity?.setPose(Pose(to, SongRunway.leaned(stage.eye, to)))
    }
    game?.lay()
  }

  private fun begin() {
    val game = game ?: return
    val now = SystemClock.elapsedRealtime()
    phase = Phase.PLAYING
    counted(now)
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

  override fun frame(now: Long) {
    val game = game ?: return
    when (phase) {
      Phase.PLAYING -> {
        picture(now)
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

  private fun told(game: Game, how: String) = DiagLog.log("game", "${game.id} $how: ${game.told()}, ${counts()}")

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

  /** Nobody touches the screen in a game. */
  private fun keepOn(on: Boolean) { if (button.keepScreenOn != on) button.keepScreenOn = on }

  override fun stop() {
    if (!active) return
    halt()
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

  override fun close() {
    available(false)
    button.setOnClickListener(null)
    card?.close()
    stopper?.close()
    asider?.close()
    card = null
    stopper = null
    asider = null
    games = emptyList()
    game = null
    super.close()
  }

  companion object {
    /** The game that was played last. */
    const val LAST = "last"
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
