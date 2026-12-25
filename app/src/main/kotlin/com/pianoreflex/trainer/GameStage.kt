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
import kotlin.math.asin
import kotlin.math.atan2

/** A view on a panel of its own, at a place on the stage. */
internal class Picture<V : View>(val view: V, private val panel: PanelEntity) {
  /** What the panel was given to be the size it was asked for. */
  private var scale = panel.getScale()

  fun show(on: Boolean) { if (panel.isEnabled(false) != on) panel.setEnabled(on) }

  /** Puts its middle somewhere, [large] times the size it was made. */
  fun put(at: Vector3, turned: Quaternion, large: Float) {
    panel.setPose(Pose(at, turned))
    panel.setScale(scale * large)
  }

  /** Makes it another size, with so many pixels to the metre. */
  fun resize(to: FloatSize2d, perMetre: Float) {
    panel.resizePicture(to, perMetre) { DiagLog.log("game", "a picture keeps its size: $it") }
    scale = panel.getScale()
  }

  /** Lays it somewhere as it is. */
  fun lie(at: Pose) = panel.setPose(at)

  fun close() { panel.parent = null }
}

/**
 * Where the games are played: a stage at the keys, and the light that goes between the keys and what is over them.
 * The panels of a game are made when it is first opened and used again after that: they are only moved, drawn, shown and
 * hidden. Lengths are metres, X to the right along the keys, Y up and -Z away from the player.
 *
 * @param eyes where the player's eyes are, in the space the keys were measured in, or null while that is not known.
 */
internal class GameStage(val context: Context, private val session: Session, private val eyes: () -> Vector3?) {
  val entity = Entity.create(session, "Games").apply { setEnabled(false) }

  private inner class Ray(val picture: Picture<RayView>) {
    var from = Vector3.Zero
    var to = Vector3.Zero
    var hue = 0
    var at = 0L
  }

  private val pictures = ArrayList<Picture<*>>()
  private val rays = ArrayList<Ray>().also { rays(it, 2) }
  /** The keys, to be lit. */
  val keys = KeyLights(this)
  private var lookedAt = 0L

  lateinit var placement: SongPlacement
    private set
  /** The middle of the keys, along them. */
  var middle = 0f
    private set
  /** Where the player's eyes are. */
  var eye = Vector3.Zero
    private set

  /** A length, or a place, for keys of the size there are. */
  val size get() = placement.scale

  fun <V : View> picture(view: V, width: Float, height: Float, perMetre: Float, name: String) =
    Picture(view, picturePanel(session, view, FloatSize2d(width, height), perMetre, name, entity) { DiagLog.log("game", it) }).also { pictures += it }

  /** So many lights can be on their way at once, from now on. */
  fun rays(count: Int) = rays(rays, count)
  private fun rays(all: ArrayList<Ray>, count: Int) {
    while (all.size < count) all += Ray(picture(RayView(context), RayView.WIDTH, RayView.HEIGHT, 800f, "Ray ${all.size + 1}"))
  }

  /** Looks where the player's eyes are now: from somewhere else the tops of the keys are seen in another place. */
  private fun look(now: Long) {
    if (now - lookedAt < LOOK_MS) return
    lookedAt = now
    val at = placement.eye(eyes())
    if ((at - eye).length < LEANED) return
    eye = at
    keys.look()
  }

  /** Brings the stage to the keys. */
  fun place(where: SongPlacement) {
    placement = where
    eye = where.eye(eyes())
    middle = where.wheel.x
    entity.parent = where.parent
    if (where.parent === session.scene.activitySpace) refresh() else entity.setPose(where.origin)
    keys.lay()
  }

  /** The keys were measured in perception space, and the stage goes where that goes. */
  fun refresh() {
    val scene = session.scene
    if (!::placement.isInitialized || entity.parent !== scene.activitySpace) return
    val at = scene.perceptionSpace.transformPoseTo(placement.origin, scene.activitySpace)
    if (entity.getPose() != at) entity.setPose(at)
  }

  /** A place [aside] of the middle of the keys, over them and behind their front, for keys of any size. */
  fun at(aside: Float, up: Float, back: Float) = Vector3(middle + aside * size, up * size, -back * size)

  /** Puts a picture [at] a place on the stage, facing the player. */
  fun stand(picture: Picture<*>, at: Vector3, large: Float = 1f) = picture.put(at, facing(at), size * large)

  /** Turned to face the eyes, and otherwise upright. */
  fun facing(at: Vector3): Quaternion {
    val to = eye - at
    val far = to.length
    if (far < .01f) return Quaternion.Identity
    val round = Math.toDegrees(atan2(to.x, to.z).toDouble()).toFloat()
    val back = Math.toDegrees(asin((to.y / far).coerceIn(-1f, 1f)).toDouble()).toFloat()
    return Quaternion.fromAxisAngle(Vector3.Up, round) * Quaternion.fromAxisAngle(Vector3.Right, -back)
  }

  /** Lays a long panel from [from] to [to] with its face to the player, and returns how far that is as the panel measures. */
  fun aim(picture: Picture<RayView>, from: Vector3, to: Vector3): Float {
    val way = to - from
    val far = way.length.coerceAtLeast(.01f)
    val right = way / far
    val lying = Quaternion.fromRotation(Vector3.Right, right)
    val face = lying * Vector3.Backward
    val seen = (eye - (from + to) * .5f).let { it - right * it.dot(right) }.toNormalized()
    val roll = atan2(face.cross(seen).dot(right), face.dot(seen))
    val turned = Quaternion.fromAxisAngle(right, roll * 180f / PI.toFloat()) * lying
    picture.put(from + right * ((RayView.WIDTH / 2f - RayView.START / 1000f) * size), turned, size)
    return far / size
  }

  /** Light goes [from] one place [to] another. */
  fun ray(from: Vector3, to: Vector3, hue: Int, now: Long) {
    val ray = rays.minBy { it.at }
    ray.at = now
    ray.from = from
    ray.to = to
    ray.hue = hue
  }

  /** The next picture of the light. */
  fun frame(now: Long, animate: Boolean) {
    look(now)
    keys.frame(now, animate)
    for (ray in rays) {
      if (ray.at == 0L) continue
      val t = (now - ray.at) / RAY_MS
      if (t >= 1f || !animate) {
        ray.at = 0L
        ray.picture.show(false)
        continue
      }
      ray.picture.view.ray(aim(ray.picture, ray.from, ray.to), t, ray.hue)
      ray.picture.show(true)
    }
  }

  /** Every picture is put away. */
  fun clear() {
    for (ray in rays) ray.at = 0L
    keys.out()
    for (picture in pictures) picture.show(false)
  }

  fun close() {
    for (picture in pictures) picture.close()
    entity.parent = null
  }

  companion object {
    const val RAY_MS = 330f
    /** Enough for a light on a black key to be a millimetre beside it. */
    private const val LEANED = .040f
    private const val LOOK_MS = 100L

    val animate get() = ValueAnimator.areAnimatorsEnabled()
  }
}
