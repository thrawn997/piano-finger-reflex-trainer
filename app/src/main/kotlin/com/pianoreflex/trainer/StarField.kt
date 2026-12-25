package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sin

/**
 * The falling stars where they are seen: over the water, between its far shore and the keys. Each star is a panel of its
 * own that comes nearer as it falls.
 */
internal class StarField(private val stage: GameStage) {
  private inner class Slot(val picture: Picture<StarView>) {
    var star: FallingStar? = null
    /** When it was caught or lost, or 0 while it is falling, and what for. */
    var endedAt = 0L
    var points = 0
    /** Where the middle of the star is. */
    var at = Vector3.Zero
    val busy get() = star != null
  }

  private val context = stage.context
  private val lanterns = stage.picture(LanternsView(context), LanternsView.wide(LanternsView.APART) / 1000f, LanternsView.HEIGHT, 1300f, "Lanterns")
  private val words = stage.picture(StarWordsView(context), StarWordsView.WIDTH, StarWordsView.HEIGHT, 1300f, "Star words")
  private val score = stage.picture(StarScoreView(context), StarScoreView.WIDTH, StarScoreView.HEIGHT, 2200f, "Star score")
  private val thread = stage.picture(RayView(context), RayView.WIDTH, RayView.HEIGHT, 800f, "Thread to the key")
  private val slots = List(StarGame.MOST + 1) { Slot(stage.picture(StarView(context), StarView.WIDTH, StarView.HEIGHT, 1600f, "Star ${it + 1}")) }

  private var hand = -1
  private var drawnAt = 0L
  private var lanternsAt = 0L
  private var lightingAt = 0L
  private var burning = 0

  private var saidUntil = 0L
  private var caughtAt = 0L

  /** Puts what stays where it is at the keys, once the stage is there. */
  fun lay() {
    stage.stand(words, stage.at(0f, WORDS_UP, WORDS_BACK))
    stage.stand(score, stage.at(0f, SCORE_UP, SCORE_BACK))
    stage.stand(lanterns, stage.at(0f, WaterLevel.at(LANTERNS_BACK) + LanternsView.FLOAT_Y / 1000f - LanternsView.HEIGHT / 2f, LANTERNS_BACK))
  }

  /** A game begins: the lanterns are lit one after another. */
  fun begin(now: Long) {
    clear()
    hand = -1
    burning = 0
    lightingAt = now
    lanternsAt = now
    lanterns.view.out()
    lanterns.show(true)
    score.view.tell(1, 0, 0, 0f)
    score.show(true)
  }

  /** The sky is empty. */
  fun clear() {
    for (slot in slots) empty(slot)
    stage.clear()
  }

  private fun empty(slot: Slot) {
    slot.star = null
    slot.picture.show(false)
  }

  /** Where a star is that is [t] of the way down. */
  private fun way(star: FallingStar, t: Float): Vector3 {
    val low = WaterLevel.at(TO_BACK) + TO_CLEAR
    return stage.at((star.from + (star.to - star.from) * t) * HALF, FROM_UP + (low - FROM_UP) * t.pow(1.12f), FROM_BACK + (TO_BACK - FROM_BACK) * t)
  }

  fun born(star: FallingStar) {
    val slot = slots.firstOrNull { !it.busy } ?: slots.minBy { it.endedAt.takeIf { at -> at != 0L } ?: Long.MAX_VALUE }
    slot.star = star
    slot.endedAt = 0L
    // Which way its tail points, as it is seen from here half way down.
    val turned = stage.facing(way(star, .5f)).inverse
    val from = turned * (way(star, .3f) - way(star, .7f))
    slot.picture.view.show(star, Math.toDegrees(atan2(from.x, from.y).toDouble()).toFloat())
  }

  /** [star] was caught with [key]: light goes up to it from there, and it bursts. */
  fun caught(star: FallingStar, key: Int, points: Int, hue: Int, now: Long) {
    hand = key
    val slot = slots.firstOrNull { it.star === star } ?: return
    slot.endedAt = now
    slot.points = points
    stage.ray(stage.placement.top(key), slot.at, hue, now)
    stage.keys.strike(key, hue, now, LIT_MS)
    caughtAt = now
  }

  fun lost(star: FallingStar, now: Long) {
    val slot = slots.firstOrNull { it.star === star } ?: return
    slot.endedAt = now
    slot.points = 0
  }

  /** Where the player's hands are, for a letter that several keys answer. */
  fun played(key: Int) { hand = key }

  /** No star wanted [key]. */
  fun stray(key: Int, now: Long) {
    hand = key
    stage.keys.strike(key, Look.CORAL, now, LIT_MS)
  }

  /** Where along the keys a star landed, from the middle of the water. */
  fun along(star: FallingStar) = way(star, 1f).x - stage.middle

  /** A few words over the far shore, until [until]. */
  fun say(small: String, large: String, until: Long) {
    words.view.tell(small, large)
    words.show(true)
    saidUntil = until
  }

  /** The next picture. */
  fun frame(game: StarGame?, now: Long) {
    val animate = GameStage.animate
    val elapsed = if (drawnAt == 0L) 0f else ((now - drawnAt) / 1000f).coerceIn(0f, .1f)
    drawnAt = now
    if (now >= saidUntil) words.show(false)
    if (game != null) score.view.tell(maxOf(1, game.wave), game.score, game.row, if (animate) 1f - ((now - caughtAt) / FRESH_MS).coerceIn(0f, 1f) else 0f)
    val lit = minOf(game?.lanterns ?: 0, if (animate) ((now - lightingAt) / LIGHTING_MS).toInt() else StarGame.LANTERNS)
    if (lit != burning || lanterns.view.changing || now - lanternsAt >= FLICKER_MS) {
      lanterns.view.tell(lit, now, ((now - lanternsAt) / 1000f).coerceAtMost(.1f), animate)
      burning = lit
      lanternsAt = now
    }
    for (slot in slots) draw(slot, now, animate)
    draw(game?.helped(now), now, animate)
    stage.frame(now, animate)
  }

  private fun draw(slot: Slot, now: Long, animate: Boolean) {
    val star = slot.star ?: return
    val view = slot.picture.view
    var large = 1f
    if (slot.endedAt == 0L) {
      val t = star.down(now)
      slot.at = way(star, t)
      view.low(t > StarGame.LOW)
      if (animate) {
        val since = (now - star.born) / GROW_MS
        large = if (since < 1f) .15f + .85f * (1f - (1f - since).pow(3)) else 1f + .025f * sin(now % 100_000L / 210f + star.id)
      }
    } else {
      // The ray is on its way: it falls on until that has reached it.
      val since = now - slot.endedAt - if (slot.points > 0) GameStage.RAY_MS * RayView.HEAD_BY else 0f
      val t = if (animate) since / (if (slot.points > 0) BURST_MS else SINK_MS) else 1f
      if (t >= 1f) return empty(slot)
      if (t >= 0f) view.end(t, slot.points)
    }
    val turned = stage.facing(slot.at)
    val scale = large * stage.size
    slot.picture.put(slot.at + turned * Vector3(0f, StarView.HEAD_DOWN * scale, 0f), turned, scale)
    slot.picture.show(true)
  }

  /** The thread from a star to the key it wants, which is lit. */
  private fun draw(star: FallingStar?, now: Long, animate: Boolean) {
    val slot = star?.let { slots.firstOrNull { slot -> slot.star === it && slot.endedAt == 0L } }
    if (star == null || slot == null) {
      stage.keys.ask(null, Look.MINT, now)
      return thread.show(false)
    }
    val key = keyOf(star)
    val hue = if (star.sharp) Look.LILAC else Look.MINT
    thread.view.thread(stage.aim(thread, stage.placement.top(key), slot.at), if (animate) now % THREAD_MS / THREAD_MS.toFloat() else 0f, hue)
    thread.show(true)
    stage.keys.ask(key, hue, now)
  }

  /** The key a star wants: of those that will do, the one nearest to where the player's hands are. */
  fun keyOf(star: FallingStar): Int {
    if (star.clef != null || hand < 0) return star.midi
    return stage.placement.midiRange.filter { star.answers(it) }.minByOrNull { abs(it - hand) } ?: star.midi
  }

  companion object {
    /** Half the width the stars set out over. */
    private const val HALF = .50f
    /** Where they set out, just this side of the sky, and where they go in, just behind the keys. */
    const val FROM_UP = .335f
    const val FROM_BACK = .835f
    const val TO_BACK = .195f
    /** How far over the water the middle of a star is when it touches it. */
    private const val TO_CLEAR = .026f
    private const val WORDS_UP = .180f
    private const val WORDS_BACK = .850f
    /** Between the keys and where the stars go in. */
    const val SCORE_UP = .040f
    const val SCORE_BACK = .160f
    private const val LANTERNS_BACK = .610f
    private const val GROW_MS = 420f
    const val BURST_MS = 720f
    const val SINK_MS = 760f
    private const val THREAD_MS = 520L
    /** For how long a key is lit that was played. */
    private const val LIT_MS = 240L
    private const val FRESH_MS = 260f
    private const val FLICKER_MS = 60L
    /** From one lantern being lit to the next. */
    private const val LIGHTING_MS = 330L
  }
}
