package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import android.view.View
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sin

/**
 * The falling stars where they are seen: over the water, between its far shore and the keys. Each star is a panel of its
 * own that comes nearer as it falls. The panels are made when a game is first opened and used again for every star: they are
 * only moved, drawn, shown and hidden. Lengths are metres, X to the right along the keys, Y up and -Z away from the player.
 */
internal class StarField(context: Context, private val session: Session) {
  val stage = Entity.create(session, "Falling stars").apply { setEnabled(false) }

  private class Picture<V : View>(val view: V, val panel: PanelEntity) {
    /** What the panel was given to be the size it was asked for. */
    val scale = panel.getScale()
    fun show(on: Boolean) { if (panel.isEnabled(false) != on) panel.setEnabled(on) }
  }

  private inner class Slot(val picture: Picture<StarView>) {
    var star: FallingStar? = null
    /** When it was caught or lost, or 0 while it is falling, and what for. */
    var endedAt = 0L
    var points = 0
    /** Where the middle of the star is. */
    var at = Vector3.Zero
    val busy get() = star != null
  }

  private inner class Ray(val picture: Picture<RayView>) {
    var from = Vector3.Zero
    var to = Vector3.Zero
    var hue = 0
    var at = 0L
  }

  private fun <V : View> picture(view: V, width: Float, height: Float, perMetre: Float, name: String) =
    Picture(view, picturePanel(session, view, FloatSize2d(width, height), perMetre, name, stage) { DiagLog.log("game", it) })

  private val lanterns = picture(LanternsView(context), LanternsView.WIDTH, LanternsView.HEIGHT, 1300f, "Lanterns")
  private val words = picture(StarWordsView(context), StarWordsView.WIDTH, StarWordsView.HEIGHT, 1300f, "Star words")
  private val score = picture(StarScoreView(context), StarScoreView.WIDTH, StarScoreView.HEIGHT, 2200f, "Star score")
  private val thread = picture(RayView(context), RayView.WIDTH, RayView.HEIGHT, 800f, "Thread to the key")
  private val rays = List(2) { Ray(picture(RayView(context), RayView.WIDTH, RayView.HEIGHT, 800f, "Ray ${it + 1}")) }
  private val slots = List(StarGame.MOST + 1) { Slot(picture(StarView(context), StarView.WIDTH, StarView.HEIGHT, 1600f, "Star ${it + 1}")) }

  private lateinit var placement: SongPlacement
  private var middle = 0f
  /** Where the player's eyes are, on the stage. */
  private var eye = Vector3.Zero
  private var hand = -1
  private var drawnAt = 0L
  private var lanternsAt = 0L
  private var lightingAt = 0L
  private var burning = 0

  private var saidUntil = 0L
  private var caughtAt = 0L

  /** Puts it all at the keys, with nothing in the air. [eye] is where it is seen from, on the stage. */
  fun place(where: SongPlacement, eye: Vector3) {
    placement = where
    this.eye = eye
    middle = where.wheel.x
    stage.parent = where.parent
    if (where.parent === session.scene.activitySpace) refresh() else stage.setPose(where.origin)
    val centre = middle / size
    stand(words, Vector3(centre, WORDS_UP, -WORDS_BACK))
    stand(score, Vector3(centre, SCORE_UP, -SCORE_BACK))
    stand(lanterns, Vector3(centre, WaterLevel.at(LANTERNS_BACK) + LanternsView.FLOAT_Y / 1000f - LanternsView.HEIGHT / 2f, -LANTERNS_BACK))
  }

  /** Puts a picture that stays where it is [at] a place on the stage, facing the player. */
  private fun stand(picture: Picture<*>, at: Vector3) {
    val there = at * size
    picture.panel.setPose(Pose(there, facing(there)))
    picture.panel.setScale(picture.scale * size)
  }

  /** A length, or a place, for keys of the size there are. */
  private val size get() = placement.scale

  /** The keys were measured in perception space, and the stage goes where that goes. */
  fun refresh() {
    val scene = session.scene
    if (!::placement.isInitialized || stage.parent !== scene.activitySpace) return
    val at = scene.perceptionSpace.transformPoseTo(placement.origin, scene.activitySpace)
    if (stage.getPose() != at) stage.setPose(at)
  }

  /** The sky is empty, for the card of the game. */
  fun open() {
    clear()
    stage.setEnabled(true)
  }

  /** A game begins: the lanterns are lit one after another. */
  fun begin(now: Long) {
    open()
    hand = -1
    burning = 0
    lightingAt = now
    lanternsAt = now
    lanterns.view.out()
    lanterns.show(true)
    score.view.tell(1, 0, 0, 0f)
    score.show(true)
  }

  fun hide() {
    clear()
    stage.setEnabled(false)
  }

  private fun clear() {
    for (slot in slots) empty(slot)
    for (ray in rays) { ray.at = 0L; ray.picture.show(false) }
    for (picture in listOf(thread, words, score, lanterns)) picture.show(false)
  }

  private fun empty(slot: Slot) {
    slot.star = null
    slot.picture.show(false)
  }

  /** Turned to face the eyes, and otherwise upright. */
  private fun facing(at: Vector3): Quaternion {
    val to = eye - at
    val far = to.length
    if (far < .01f) return Quaternion.Identity
    val round = Math.toDegrees(atan2(to.x, to.z).toDouble()).toFloat()
    val back = Math.toDegrees(asin((to.y / far).coerceIn(-1f, 1f)).toDouble()).toFloat()
    return Quaternion.fromAxisAngle(Vector3.Up, round) * Quaternion.fromAxisAngle(Vector3.Right, -back)
  }

  /** Where a star is that is [t] of the way down. */
  private fun way(star: FallingStar, t: Float): Vector3 {
    val low = WaterLevel.at(TO_BACK) + TO_CLEAR
    return Vector3(middle / size + (star.from + (star.to - star.from) * t) * HALF, FROM_UP + (low - FROM_UP) * t.pow(1.12f),
      -(FROM_BACK + (TO_BACK - FROM_BACK) * t)) * size
  }

  fun born(star: FallingStar) {
    val slot = slots.firstOrNull { !it.busy } ?: slots.minBy { it.endedAt.takeIf { at -> at != 0L } ?: Long.MAX_VALUE }
    slot.star = star
    slot.endedAt = 0L
    // Which way its tail points, as it is seen from here half way down.
    val turned = facing(way(star, .5f)).inverse
    val from = turned * (way(star, .3f) - way(star, .7f))
    slot.picture.view.show(star, Math.toDegrees(atan2(from.x, from.y).toDouble()).toFloat())
  }

  /** [star] was caught with [key]: light goes up to it from there, and it bursts. */
  fun caught(star: FallingStar, key: Int, points: Int, hue: Int, now: Long) {
    hand = key
    val slot = slots.firstOrNull { it.star === star } ?: return
    slot.endedAt = now
    slot.points = points
    val ray = rays.minBy { it.at }
    ray.at = now
    ray.hue = hue
    ray.from = placement.top(key)
    ray.to = slot.at
    caughtAt = now
  }

  fun lost(star: FallingStar, now: Long) {
    val slot = slots.firstOrNull { it.star === star } ?: return
    slot.endedAt = now
    slot.points = 0
  }

  /** Where the player's hands are, for a letter that several keys answer. */
  fun played(key: Int) { hand = key }

  /** Where along the keys a star landed, from the middle of the water. */
  fun along(star: FallingStar) = way(star, 1f).x - middle

  /** A few words over the far shore, until [until]. */
  fun say(small: String, large: String, until: Long) {
    words.view.tell(small, large)
    words.show(true)
    saidUntil = until
  }

  /** The next picture. */
  fun frame(game: StarGame?, now: Long) {
    val animate = ValueAnimator.areAnimatorsEnabled()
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
    for (ray in rays) draw(ray, now, animate)
    draw(game?.helped(now), now, animate)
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
      val since = now - slot.endedAt - if (slot.points > 0) RAY_MS * RayView.HEAD_BY else 0f
      val t = if (animate) since / (if (slot.points > 0) BURST_MS else SINK_MS) else 1f
      if (t >= 1f) return empty(slot)
      if (t >= 0f) view.end(t, slot.points)
    }
    val turned = facing(slot.at)
    val scale = large * size
    slot.picture.panel.setPose(Pose(slot.at + turned * Vector3(0f, StarView.HEAD_DOWN * scale, 0f), turned))
    slot.picture.panel.setScale(slot.picture.scale * scale)
    slot.picture.show(true)
  }

  private fun draw(ray: Ray, now: Long, animate: Boolean) {
    if (ray.at == 0L) return
    val t = (now - ray.at) / RAY_MS
    if (t >= 1f || !animate) {
      ray.at = 0L
      ray.picture.show(false)
      return
    }
    ray.picture.view.ray(aim(ray.picture, ray.from, ray.to), t, ray.hue)
    ray.picture.show(true)
  }

  /** The thread from a star to the key it wants. */
  private fun draw(star: FallingStar?, now: Long, animate: Boolean) {
    val slot = star?.let { slots.firstOrNull { slot -> slot.star === it && slot.endedAt == 0L } }
    if (star == null || slot == null) return thread.show(false)
    val key = placement.top(keyOf(star))
    thread.view.thread(aim(thread, key, slot.at), if (animate) now % THREAD_MS / THREAD_MS.toFloat() else 0f, if (star.sharp) Look.LILAC else Look.MINT)
    thread.show(true)
  }

  /** The key a star wants: of those that will do, the one nearest to where the player's hands are. */
  fun keyOf(star: FallingStar): Int {
    if (star.clef != null || hand < 0) return star.midi
    return placement.midiRange.filter { star.answers(it) }.minByOrNull { abs(it - hand) } ?: star.midi
  }

  /** Lays a long panel from [from] to [to] with its face to the player, and returns how far that is as the panel measures. */
  private fun aim(picture: Picture<RayView>, from: Vector3, to: Vector3): Float {
    val way = to - from
    val far = way.length.coerceAtLeast(.01f)
    val right = way / far
    val lying = Quaternion.fromRotation(Vector3.Right, right)
    val face = lying * Vector3.Backward
    val seen = (eye - (from + to) * .5f).let { it - right * it.dot(right) }.toNormalized()
    val roll = atan2(face.cross(seen).dot(right), face.dot(seen))
    val turned = Quaternion.fromAxisAngle(right, roll * 180f / PI.toFloat()) * lying
    picture.panel.setPose(Pose(from + right * ((RayView.WIDTH / 2f - RayView.START / 1000f) * size), turned))
    picture.panel.setScale(picture.scale * size)
    return far / size
  }

  fun close() {
    for (picture in listOf(lanterns, words, score, thread) + rays.map { it.picture } + slots.map { it.picture }) picture.panel.parent = null
    stage.parent = null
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
    const val RAY_MS = 330f
    private const val THREAD_MS = 520L
    private const val FRESH_MS = 260f
    private const val FLICKER_MS = 60L
    /** From one lantern being lit to the next. */
    private const val LIGHTING_MS = 330L
  }
}
