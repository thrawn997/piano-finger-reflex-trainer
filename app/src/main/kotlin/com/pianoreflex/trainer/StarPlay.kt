package com.pianoreflex.trainer

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.random.Random

/** The game of falling stars: [StarGame], seen in [StarField]. */
internal class StarPlay(private val host: StudioHost, private val stage: GameStage, private val world: GameWorld, private val kept: SharedPreferences) : Game {
  override val id = "stars"
  private var field: StarField? = null
  private var game: StarGame? = null
  private val best get() = kept.getInt(BEST, 0)

  private fun string(id: Int, vararg with: Any) = stage.context.getString(id, *with)

  override fun offer() = GameOffer(GameMark.STAR, string(R.string.game_stars), string(R.string.game_stars_how),
    best.takeIf { it > 0 }?.let { StarScoreView.points(it) })

  override fun make() { if (field == null) field = StarField(stage) }
  override fun lay() { field?.lay() }
  override fun rest() = clear()

  override fun begin(now: Long) {
    val at = stage.placement
    // A real piano has more keys than the ones that were lined up.
    val keys = if (at.adjustable) PIANO else at.midiRange
    game = StarGame(SongChart.library, StarNotes.at(host.pathStepNumber()), keys, Random.Default).also { it.start(now) }
    field?.begin(now)
    world.heat(0f)
  }

  override fun press(midi: Int, now: Long) {
    val game = game ?: return
    val field = field ?: return
    val before = game.times
    when (val answer = game.press(midi, now)) {
      is StarAnswer.Caught -> {
        val hue = if (answer.star.sharp) Look.LILAC else if (answer.star.clef != null) Look.SKY else Look.GOLD
        field.caught(answer.star, midi, answer.points, hue, now)
        host.starCaught(midi, if (game.times > before) game.times else 0)
        world.mark(midi, hue and 0xffffff)
        world.heat(game.row / HOTTEST)
      }
      StarAnswer.Stray -> {
        field.stray(midi, now)
        world.mark(midi, Glow.WRONG)
        world.heat(0f)
      }
      StarAnswer.Late, StarAnswer.Idle -> field.played(midi)
    }
  }

  override fun frame(now: Long): Boolean {
    val field = field ?: return false
    val game = game
    if (game != null && !game.over) for (event in game.frame(now)) told(event, field, now)
    field.frame(game, now)
    return game?.over == false
  }

  private fun told(event: StarEvent, field: StarField, now: Long) {
    when (event) {
      is StarEvent.Wave -> {
        field.say("", string(R.string.game_wave_number, event.number), now + StarGame.NAMED_MS)
        if (event.number > 1) host.uiTick(3)
        world.night(Night.of(event.song.id))
      }
      is StarEvent.Born -> field.born(event.star)
      is StarEvent.Lost -> {
        field.lost(event.star, now)
        host.starLost()
        world.splash(field.along(event.star), Glow.WRONG)
        world.heat(0f)
      }
      is StarEvent.Cleared -> {
        field.say(string(R.string.game_that_was), event.song.title, now + NAMED_FOR_MS)
        host.milestoneChime(if (event.clean) 2 else 0)
        world.cleared()
        DiagLog.log("game", "wave ${event.number} done${if (event.clean) ", nothing lost and no other key" else ""}: ${event.song.title}")
      }
      StarEvent.Over -> Unit
    }
  }

  override fun end(): GameEnd {
    val game = game!!
    val won = game.score > best
    if (won) kept.edit { putInt(BEST, game.score).putInt(BEST_WAVE, game.wave) }
    val wave = string(R.string.game_wave_number, game.wave)
    val caught = stage.context.resources.getQuantityString(R.plurals.game_stars_caught, game.caught, game.caught)
    return GameEnd(if (won) string(R.string.game_new_best) else wave, StarScoreView.points(game.score), null, listOfNotNull(
      GameLine(caught + " \u00B7 " + string(R.string.game_row, game.longest)),
      game.hardest?.let { GameLine(string(R.string.game_watch, it.replace("\u266F", " sharp")), GameLine.Of.WATCH) },
      GameLine(if (won) wave else string(R.string.game_best) + " " + StarScoreView.points(best), GameLine.Of.BEST)), won)
  }

  override fun told(): String {
    val game = game ?: return "nothing"
    return "wave ${game.wave}, ${game.caught} stars, ${game.score} points, ${game.longest} in a row" + (game.hardest?.let { ", $it lost most" } ?: "")
  }

  override fun clear() {
    game = null
    field?.clear()
  }

  companion object {
    const val BEST = "stars/best"
    const val BEST_WAVE = "stars/wave"
    /** The keys of the smallest full keyboard, five octaves. */
    private val PIANO = 36..96
    /** So many in a row are as good as it gets. */
    private const val HOTTEST = 30f
    private const val NAMED_FOR_MS = 2500L
  }
}
