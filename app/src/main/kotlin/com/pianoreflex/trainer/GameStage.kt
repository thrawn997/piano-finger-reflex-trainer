package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.PI
import kotlin.math.atan2

/**
 * Where the games are played: a stage at the keys, and the light that goes between the keys and what is over them.
 * The panels of a game are made when it is first opened and used again after that: they are only moved, drawn, shown and
 * hidden.
 */
internal class GameStage(context: Context, session: Session, eyes: () -> Vector3?) : KeyStage(context, session, "Games", eyes) {
  private inner class Ray(val picture: Picture<RayView>) {
    var from = Vector3.Zero
    var to = Vector3.Zero
    var hue = 0
    var at = 0L
  }

  private val rays = ArrayList<Ray>().also { rays(it, 2) }

  /** So many lights can be on their way at once, from now on. */
  fun rays(count: Int) = rays(rays, count)
  private fun rays(all: ArrayList<Ray>, count: Int) {
    while (all.size < count) all += Ray(picture(RayView(context), RayView.WIDTH, RayView.HEIGHT, 800f, "Ray ${all.size + 1}"))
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

  override fun frame(now: Long, animate: Boolean) {
    super.frame(now, animate)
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

  override fun clear() {
    for (ray in rays) ray.at = 0L
    super.clear()
  }

  companion object {
    const val RAY_MS = 330f

    val animate get() = ValueAnimator.areAnimatorsEnabled()
  }
}
