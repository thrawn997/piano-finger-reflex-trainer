package com.pianoreflex.trainer

import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.random.Random

/**
 * The game with a band: [JamGame], seen in [JamSky] and heard from a [Band]. The band keeps the time, in the sound itself, and says when each bar
 * is heard; what is seen goes by that. Where there is no sound its bars go by all the same.
 */
internal class JamPlay(private val host: StudioHost, private val stage: GameStage, private val world: GameWorld, private val kept: SharedPreferences) : Game {
  private class Heard(val bar: JamBar, val at: Long)

  override val id = "jam"
  private var sky: JamSky? = null
  private var game: JamGame? = null
  private var band: Band? = null
  /** What the band has begun to play, as it says so from the thread the sound is made on. */
  private val begun = ConcurrentLinkedQueue<Heard>()
  /** The bar that is about to be heard, and is not to be seen before that. */
  private var due: Heard? = null
  /** The celesta's tune in the bar that is heard, and how many of its notes have been. */
  private var tune: JamCall? = null
  private var tuneAt = 0L
  private var sounded = 0
  private var drivenAt = 0L
  private var heard = false

  private var mood: JamMood
    get() = JamMood.of(kept.getString(MOOD, null)) ?: JamMood.STILL_WATER
    set(value) = kept.edit { putString(MOOD, value.id) }

  private fun string(id: Int, vararg with: Any) = stage.context.getString(id, *with)
  private fun many(id: Int, count: Int) = stage.context.resources.getQuantityString(id, count, count)
  private fun name(mood: JamMood) = string(when (mood) {
    JamMood.STILL_WATER -> R.string.jam_still_water
    JamMood.NIGHT_TRAIN -> R.string.jam_night_train
    JamMood.HARBOUR_LIGHTS -> R.string.jam_harbour_lights
    JamMood.PAPER_LANTERNS -> R.string.jam_paper_lanterns
    JamMood.FIRST_SNOW -> R.string.jam_first_snow
  })

  override fun offer() = GameOffer(GameMark.NOTES, string(R.string.jam_name), string(if (host.soundOn()) R.string.jam_how else R.string.jam_silent),
    JamMood.of(kept.getString(MOOD, null))?.let(::name))

  override fun make() {
    Sounds.readBand(stage.context)
    if (sky == null) sky = JamSky(stage)
  }

  override fun lay() { sky?.lay() }

  override fun rest() {
    leave()
    sky?.rest(mood)
  }

  override fun begin(now: Long) {
    leave()
    val mood = mood
    val game = JamGame(mood, stage.placement.midiRange, Random.Default).also { game = it }
    val band = Band { bar, at -> begun += Heard(bar as JamBar, at) }.also { band = it }
    band.next(game.first())
    drivenAt = now
    heard = host.band(band)
    if (!heard) DiagLog.log("game", "the band cannot be heard: ${if (host.soundOn()) "the app's sound does not run" else "the sound of keys is off"}")
    sky?.begin(mood, now)
    world.heat(0f)
    world.night(Night.of(mood))
  }

  override val aside get() = name((game?.let { it.wanted ?: it.mood } ?: mood).next)

  /** On to the next mood, with the next bar. */
  override fun aside(now: Long) {
    val game = game ?: return
    val to = (game.wanted ?: game.mood).next
    game.change(to)?.let { band?.next(it) }
    ask(now)
    DiagLog.log("game", "on to ${to.id}")
  }

  override fun press(midi: Int, now: Long) {
    val game = game ?: return
    val sky = sky ?: return
    val size = game.asked?.keys?.size ?: 0
    val note = game.press(midi)
    sky.played(midi, now)
    world.mark(midi, (if (Staff.isWhite(midi)) Look.GOLD else Look.LILAC) and 0xffffff)
    if (note.answers >= 0) sky.answered(note.answers, size, now)
    if (note.whole) {
      world.cleared()
      DiagLog.log("game", "a tune of $size notes was played back")
    }
    ask(now)
  }

  /** Shows the next key of the celesta's tune, once that has been heard. */
  private fun ask(now: Long) {
    val game = game ?: return
    val asked = game.asked?.takeIf { it !== tune || sounded == it.keys.size }
    sky?.ask(asked?.keys?.get(game.answered) ?: -1, asked != null && game.answered == 0, now)
  }

  override fun frame(now: Long): Boolean {
    val sky = sky ?: return false
    val game = game ?: return false
    val band = band ?: return false
    val since = (now - drivenAt).toInt().coerceIn(0, MOST_AT_ONCE_MS)
    val before = now - since
    drivenAt = now
    if (host.band(band) != heard) {
      heard = !heard
      DiagLog.log("game", if (heard) "the band is heard again" else "the band is not heard any more, and goes on without")
    }
    if (!heard) band.frames(null, since, 1000) { before + it }
    while (true) {
      val next = due ?: begun.poll() ?: break
      due = next.takeIf { now < it.at }
      if (due != null) break
      bar(next, now)
    }
    val was = game.asked
    game.settle(now)?.let(band::next)
    if (game.asked !== was) ask(now)
    tune?.let { tune ->
      while (sounded < tune.keys.size && now >= tuneAt + (tune.at[sounded] * 60_000f / game.mood.bpm).toLong()) {
        sky.called(tune.keys[sounded++], now)
        if (sounded == tune.keys.size) ask(now)
      }
    }
    if (sky.frame(game.coming(now + JamSky.lead(game.wanted ?: game.mood)), now)) world.splash(0f, Look.GOLD and 0xffffff)
    return !game.over(now)
  }

  /** What there is to see of a bar as it is heard. */
  private fun bar(heard: Heard, now: Long) {
    val game = game ?: return
    val sky = sky ?: return
    val bar = heard.bar
    val other = game.bar?.mood != bar.mood
    game.heard(bar, heard.at)?.let { band?.next(it) }
    if (other) {
      mood = bar.mood
      sky.mood(bar.mood, name(bar.mood), now)
      world.night(Night.of(bar.mood))
    }
    sky.bar()
    sky.chord(bar.chord, now)
    world.heat(bar.full / JamMusic.FULLEST.toFloat())
    tune = bar.call
    tuneAt = heard.at
    sounded = 0
    ask(now)
  }

  override fun stop(now: Long): Boolean {
    val game = game ?: return false
    if (game.stopping || game.bar == null) return false
    band?.last(game.stop(now))
    ask(now)
    return true
  }

  override fun end(): GameEnd {
    val game = game!!
    val seconds = game.ms / 1000
    return GameEnd(name(game.mood), String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60), null, listOfNotNull(
      GameLine(many(R.plurals.jam_notes, game.notes)),
      if (game.answers > 0) GameLine(many(R.plurals.jam_answers, game.answers), GameLine.Of.BEST) else null), false)
  }

  override fun told(): String {
    val game = game ?: return "nothing"
    return "${game.mood.id}, bar ${game.number}, ${game.notes} notes, the band as full as ${game.fullest}, ${game.answers} tunes played back" +
      if (heard) "" else ", without sound"
  }

  /** The band goes, and lets go of what it was playing. */
  private fun leave() {
    if (band != null) host.band(null)
    band = null
    game = null
    begun.clear()
    due = null
    tune = null
  }

  override fun clear() {
    leave()
    sky?.clear()
  }

  companion object {
    /** The mood it is played in, kept for the next time. */
    const val MOOD = "jam/mood"
    private const val MOST_AT_ONCE_MS = 1000
  }
}
