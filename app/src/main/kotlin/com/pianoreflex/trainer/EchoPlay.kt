package com.pianoreflex.trainer

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.math.abs
import kotlin.random.Random

/** The game of echoes: [EchoGame], seen in [EchoSky]. Which songs have been found is kept, for the sky they are in. */
internal class EchoPlay(private val host: StudioHost, private val stage: GameStage, private val world: GameWorld, private val kept: SharedPreferences) : Game {
  override val id = "echo"
  private val tunes = EchoGame.tunes(SongChart.library)
  private var sky: EchoSky? = null
  private var game: EchoGame? = null
  /** From the keys the melody is written with to those it is shown and heard on. */
  private var shift = 0
  /** A wrong key was played, and what is heard next is what was heard before. */
  private var again = false
  /** So many notes have just been played back, and are about to be heard again with the next. */
  private var done = 0
  /** Found for the first time in this game. */
  private var fresh = 0

  /** The songs that have been found, in the order that was in, and how many notes of each were played back at the most. */
  private var found: Map<String, Int>
    get() = kept.getString(FOUND, null).orEmpty().split(' ').mapNotNull { entry ->
      entry.split('=').takeIf { it.size == 2 }?.let { (id, notes) -> notes.toIntOrNull()?.let { id to it } }
    }.toMap()
    set(value) = kept.edit { putString(FOUND, value.entries.joinToString(" ") { "${it.key}=${it.value}" }) }

  private fun string(id: Int, vararg with: Any) = stage.context.getString(id, *with)
  private fun many(id: Int, count: Int) = stage.context.resources.getQuantityString(id, count, count)

  override fun offer() = GameOffer(GameMark.CONSTELLATION, string(R.string.echo_name), string(R.string.echo_how),
    found.size.takeIf { it > 0 }?.let { string(R.string.echo_of, it, tunes.size) })

  override fun make() { if (sky == null) sky = EchoSky(stage, tunes) }
  override fun lay() { sky?.lay() }

  override fun rest() {
    game = null
    sky?.show(found)
  }

  override fun begin(now: Long) {
    game = EchoGame(SongChart.library, found.keys, !host.soundOn(), Random.Default).also { it.start(now) }
    again = false
    done = 0
    fresh = 0
    sky?.begin(found, now)
    world.heat(0f)
  }

  /** Of the keys that were lined up, the ones nearest to the middle of the piano that all of [notes] are on. */
  private fun shiftOf(notes: List<EchoNote>): Int {
    val keys = stage.placement.midiRange
    return (-2..2).map { it * 12 }.sortedBy { abs(it) }.firstOrNull { by -> notes.all { it.midi + by in keys } } ?: 0
  }

  override fun press(midi: Int, now: Long) {
    val game = game ?: return
    val sky = sky ?: return
    when (val answer = game.press(midi, now)) {
      is EchoAnswer.Right -> {
        val hue = if (game.notes[answer.index].sharp) Look.LILAC else Look.GOLD
        sky.right(answer.index, midi, hue, now)
        world.mark(midi, hue and 0xffffff)
        world.heat((answer.index + 1f) / game.notes.size)
        if (answer.last) done = game.played
        val found = if (answer.last) game.finished(now) else null
        if (found != null) named(found.song, game.notes.size, sky, now) else if (answer.last) host.uiTick(3)
      }
      is EchoAnswer.Wrong -> {
        again = true
        sky.wrong(answer.index, midi, game.notes[answer.index].midi + shift, now)
        host.starLost()
        world.mark(midi, Glow.WRONG)
        world.heat(0f)
      }
      EchoAnswer.Idle -> Unit
    }
  }

  private fun named(song: SongChart, notes: Int, sky: EchoSky, now: Long) {
    val before = found[song.id] ?: 0
    if (before == 0) fresh++
    if (notes > before) found = found + (song.id to notes)
    sky.found(song.title, now)
    world.cleared()
    DiagLog.log("game", "melody ${game?.melody} found${if (before == 0) " for the first time" else ""}, $notes notes: ${song.title}")
  }

  override fun frame(now: Long): Boolean {
    val sky = sky ?: return false
    val game = game ?: return false
    for (event in game.frame(now)) when (event) {
      is EchoEvent.Melody -> {
        shift = shiftOf(event.notes)
        sky.melody(event.notes, now)
        world.night(game.song?.let { Night.of(it.id) })
      }
      is EchoEvent.Sound -> {
        if (event.index == 0 && !game.found) sky.dim(now)
        again = false
        done = 0
        val key = event.note.midi + shift
        // In gold once it is the player's.
        val hue = if (event.note.sharp) Look.LILAC else if (game.found) Look.GOLD else Look.SKY
        host.songTone(key, Synth.DEFAULT_VELOCITY, event.note.length.toInt())
        sky.sound(event.index, key.takeIf { event.shown }, event.note, hue, now)
        if (event.shown) world.mark(key, hue and 0xffffff)
      }
      is EchoEvent.Turn -> sky.turn(now)
      is EchoEvent.Sung -> sky.fly(event.song.id, now)
    }
    val whose = when {
      game.over || game.found || game.asked == 0 -> EchoTurnView.Turn.NONE
      again -> EchoTurnView.Turn.AGAIN
      game.turn || done > 0 -> EchoTurnView.Turn.PLAY
      else -> EchoTurnView.Turn.LISTEN
    }
    val played = if (done > 0) done else if (whose == EchoTurnView.Turn.LISTEN) game.sounded else game.played
    val help = game.helped(now)
    val home = sky.frame(game.lanterns, whose, played, if (done > 0) done else game.asked, help, help?.let { game.notes[it].midi + shift }, now)
    if (home != null) host.milestoneChime(2)
    return !game.over
  }

  override fun end(): GameEnd {
    val game = game!!
    val found = game.constellations.size
    val won = found > kept.getInt(BEST, 0)
    if (won) kept.edit { putInt(BEST, found) }
    return GameEnd(if (won) string(R.string.game_new_best) else string(R.string.echo_name), "$found", many(R.plurals.echo_constellations, found), listOfNotNull(
      if (game.longest > 0) GameLine(string(R.string.echo_longest, game.longest)) else null,
      if (fresh > 0) GameLine(many(R.plurals.echo_fresh, fresh), GameLine.Of.BEST) else null,
      GameLine(string(R.string.echo_in_sky, this.found.size, tunes.size))), won)
  }

  override fun told(): String {
    val game = game ?: return "nothing"
    return "melody ${game.melody}, ${game.constellations.size} constellations, $fresh of them new, ${game.longest} notes at one time"
  }

  override fun clear() {
    game = null
    sky?.clear()
  }

  companion object {
    const val FOUND = "echo/found"
    const val BEST = "echo/best"
  }
}
