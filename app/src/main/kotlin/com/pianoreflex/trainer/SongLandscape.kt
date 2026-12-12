package com.pianoreflex.trainer

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader.TileMode.CLAMP
import androidx.core.graphics.ColorUtils
import kotlin.random.Random

/** A miniature lake at dusk. The same piece keeps its colours and skyline as the wheel recycles views.
 * Local coordinates cover the rightmost 120 × 132 units of a song card. */
internal class SongLandscape(id: String) {
  private enum class Scene { PINES, HARBOR, CITY, TEMPLE, PLANET }
  private val seed = id.hashCode()
  private val scene = when (id.removeSuffix("-two-hands")) {
    "night-ferry", "gymnopedie-no-1" -> Scene.HARBOR
    "blue-line-boogie", "midnight-twelve-bar", "rain-on-glass" -> Scene.CITY
    "sakura-sakura", "lantern-waltz" -> Scene.TEMPLE
    "moonlight-sonata-adagio", "moonlight-sonata", "clair-de-lune", "fur-elise" -> Scene.PLANET
    "ode-to-joy" -> Scene.PINES
    else -> Scene.entries[Math.floorMod(seed, Scene.entries.size)]
  }

  private class Sky(val night: Int, val ridge: Int, val dusk: Int, val light: Int)
  companion object {
    private val skies = listOf(
      Sky(0xff18235b.toInt(), 0xff525ccc.toInt(), 0xffff91a5.toInt(), 0xffffefc1.toInt()),
      Sky(0xff0c3053.toInt(), 0xff076d87.toInt(), 0xff67f5c4.toInt(), 0xfff7ffe2.toInt()),
      Sky(0xff451e52.toInt(), 0xffa54071.toInt(), 0xffffae66.toInt(), 0xfffff6ca.toInt()),
      Sky(0xff231557.toInt(), 0xff703bbe.toInt(), 0xffe8a3ff.toInt(), 0xffffe4ec.toInt()),
      Sky(0xff10244f.toInt(), 0xff2262be.toInt(), 0xff65dafa.toInt(), 0xffeeffff.toInt()),
    )
    const val INK = 0xff090f21.toInt()
  }

  private val random = Random(seed)
  private val sky = skies.random(random)
  val accent = ColorUtils.blendARGB(sky.dusk, sky.light, .48f)
  private val x = (if (scene == Scene.PINES || scene == Scene.PLANET) 54f else 46f) + random.nextInt(13)
  private val y = 35f + random.nextInt(12)
  private val radius = 13f + random.nextInt(8)
  private val moon = Path().apply {
    addCircle(x, y, radius, Path.Direction.CW)
    if (seed % 3 == 0 && scene != Scene.PLANET) {
      val shadow = Path().apply { addCircle(x + radius * .45f, y - radius * .34f, radius * .9f, Path.Direction.CW) }
      op(shadow, Path.Op.DIFFERENCE)
    }
  }
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val sunset = LinearGradient(0f, 0f, 0f, 73f, intArrayOf(sky.night, sky.ridge, sky.dusk),
    floatArrayOf(0f, .53f, 1f), CLAMP)
  private val halo = RadialGradient(x, y, radius * 2.3f, ColorUtils.setAlphaComponent(sky.dusk, 220),
    ColorUtils.setAlphaComponent(sky.dusk, 0), CLAMP)
  private val lake = LinearGradient(0f, 83f, 0f, 105f, sky.ridge, INK, CLAMP)
  private val shade = LinearGradient(14f, 0f, 45f, 0f, INK, INK and 0xffffff, CLAMP)

  private fun ridge(base: Float, height: Int) = Path().apply {
    moveTo(0f, 84f)
    var u = 0f
    while (u < 120f) {
      lineTo(u, base - random.nextInt(height))
      u += 4 + random.nextInt(12)
    }
    lineTo(120f, base - random.nextInt(height))
    lineTo(120f, 84f)
    close()
  }
  private val far = ridge(69f, 18)
  private val near = ridge(79f, 15)
  private val shore = Path().apply {
    if (scene != Scene.PINES) return@apply
    // Two headlands framing an opening for the reflection.
    for (side in listOf(0f, 120f)) {
      val reach = .78f + random.nextFloat() * .15f
      val end = side + (x - side) * reach
      moveTo(side, 66f)
      lineTo(end, 86f)
      lineTo(side, 93f)
      close()
      for (i in 0..12) {
        val t = i / 13f
        val trunk = side + (end - side) * t
        val foot = 68f + 20f * t
        val h = (1f - t) * (10 + random.nextInt(26)) + 2
        for (branch in 0..2) {
          val apex = foot - h + branch * h * .23f
          val spread = h * (.085f + branch * .042f) * (if (side == 0f) 1 else -1)
          moveTo(trunk, apex)
          lineTo(trunk + spread, apex + h * .55f)
          lineTo(trunk - spread, apex + h * .55f)
          close()
        }
      }
    }
  }
  private val stars = Path().apply {
    repeat(34) {
      val u = 14f + random.nextInt(102)
      val v = 6f + random.nextInt(46)
      if ((u - x) * (u - x) + (v - y) * (v - y) > (radius + 3) * (radius + 3)) {
        if (it % 8 == 0) glint(u, v, 2.8f) else addCircle(u, v, .35f + random.nextFloat() * .45f, Path.Direction.CW)
      }
    }
  }
  private val ripples = Path().apply {
    repeat(11) {
      val u = x + random.nextFloat() * 14 - 7
      val v = 84f + it * 1.6f
      val r = random.nextFloat() * 7 + 1
      addRoundRect(u - r, v, u + r, v + 1f, .5f, .5f, Path.Direction.CW)
    }
  }

  // Scenery is built once per visible cover. Positions in the sky leave room for the
  // favourite mark, and the bottom 26 units belong to the live score trace.
  private val silhouette = Path()
  private val lights = Path()
  private val detail = Path()
  private val highLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sky.light }

  init {
    when (scene) {
      Scene.HARBOR -> lighthouse()
      Scene.TEMPLE -> pagoda()
      Scene.CITY -> city()
      Scene.PLANET -> planet()
      Scene.PINES -> Unit
    }
  }

  private fun Path.block(l: Float, t: Float, r: Float, b: Float) = addRect(l, t, r, b, Path.Direction.CW)

  private fun lighthouse() {
    with(silhouette) {
      moveTo(65f, 88f)
      lineTo(81f, 77f); lineTo(97f, 74f); lineTo(111f, 66f); lineTo(120f, 68f)
      lineTo(120f, 94f); close()
      moveTo(83f, 79f); lineTo(87f, 43f); lineTo(95f, 43f); lineTo(99f, 79f); close()
      block(84f, 43f, 98f, 46f)
      block(86f, 36f, 96f, 44f)
      moveTo(84f, 37f); lineTo(91f, 30f); lineTo(98f, 37f); close()
      block(90.4f, 27f, 91.6f, 34f)
      // A little boat in front of the further shore.
      moveTo(29f, 83f); lineTo(49f, 83f); lineTo(45f, 87f); lineTo(33f, 87f); close()
    }
    with(lights) {
      block(88f, 38f, 94f, 42f)
      block(90f, 53f, 92f, 56f)
      block(90f, 65f, 92f, 68f)
      moveTo(39f, 66f); lineTo(39f, 81f); lineTo(31f, 81f); close()
      moveTo(41f, 68f); lineTo(48f, 81f); lineTo(41f, 81f); close()
    }
    detail.moveTo(91f, 40f); detail.lineTo(18f, 23f); detail.lineTo(18f, 50f); detail.close()
  }

  private fun city() {
    var u = 14f
    while (u < 120f) {
      val roof = if (u in 35f..67f) 68f + random.nextInt(12) else 43f + random.nextInt(31)
      val w = 6f + random.nextInt(6)
      silhouette.block(u, roof, u + w, 85f)
      silhouette.block(u + 1f, roof - 3f, u + w - 1f, roof)
      for (floor in 1..((84f - roof) / 4f).toInt()) {
        val v = 82f - floor * 4
        if (random.nextBoolean()) lights.block(u + 1, v, u + 2.5f, v + 2)
        if (random.nextBoolean()) lights.block(u + w - 3, v, u + w - 1.5f, v + 2)
      }
      if (random.nextBoolean()) detail.block(u + 2, 87f, u + 3, 90f + random.nextInt(8))
      u += w + 1
    }
    silhouette.block(81f, 35f, 93f, 69f)
    silhouette.block(83f, 30f, 91f, 35f)
    silhouette.block(85f, 26f, 89f, 30f)
    silhouette.block(86.4f, 17f, 87.6f, 26f)
    lights.glint(87f, 17f, 3f)
    for (i in 0..2) lights.block(83f + i * 3, 37f, 84.3f + i * 3, 51f)
  }

  private fun pagoda() {
    silhouette.moveTo(64f, 87f)
    silhouette.quadTo(82f, 72f, 120f, 66f)
    silhouette.lineTo(120f, 92f); silhouette.close()
    silhouette.block(88f, 25f, 89.5f, 43f)
    for (tier in 0..2) {
      val v = 32f + tier * 13
      val w = 14f + tier * 3
      with(silhouette) {
        block(81f, v + 9, 96f, v + 21)
        moveTo(88.5f, v)
        quadTo(88.5f + w * .55f, v + 10, 88.5f + w, v + 7)
        quadTo(88.5f + w, v + 12, 88.5f, v + 12)
        quadTo(88.5f - w, v + 12, 88.5f - w, v + 7)
        quadTo(88.5f - w * .55f, v + 10, 88.5f, v)
      }
      for (j in 0..3) lights.block(83f + j * 3, v + 12, 85f + j * 3, v + 16)
    }
    repeat(18) {
      val u = 25f + random.nextInt(47)
      val v = 20f + random.nextInt(59)
      detail.addOval(u, v, u + 2.6f, v + 1.4f, Path.Direction.CW)
    }
  }

  private fun planet() {
    val orbit = Matrix().apply { setRotate(-23f, x, y) }
    val ring = Path().apply {
      addOval(x - 2 * radius, y - .47f * radius, x + 2 * radius, y + .47f * radius, Path.Direction.CW)
      addOval(x - 1.65f * radius, y - .33f * radius, x + 1.65f * radius, y + .33f * radius, Path.Direction.CCW)
      transform(orbit)
    }
    lights.op(ring, moon, Path.Op.DIFFERENCE)
    detail.op(ring, moon, Path.Op.INTERSECT)
    // Only the near arc crosses the planet.
    val front = Path().apply { block(0f, y, 120f, 100f); transform(orbit) }
    detail.op(front, Path.Op.INTERSECT)
    lights.addCircle(101f, 44f, 3f, Path.Direction.CW)
    lights.addCircle(93f, 50f, 1.4f, Path.Direction.CW)
  }

  private val detailColor = when (scene) {
    Scene.PLANET -> sky.ridge
    Scene.TEMPLE -> 0xffffb5dc.toInt()
    Scene.HARBOR -> ColorUtils.setAlphaComponent(sky.light, 85)
    else -> ColorUtils.setAlphaComponent(accent, 155)
  }

  fun draw(canvas: Canvas) = with(canvas) {
    paint.shader = sunset
    drawRect(0f, 0f, 120f, 84f, paint)
    paint.shader = halo
    drawRect(0f, 0f, 120f, 84f, paint)
    paint.shader = null
    paint.color = sky.light
    drawPath(stars, paint)
    drawPath(moon, paint)
    paint.color = ColorUtils.blendARGB(sky.ridge, sky.dusk, .4f)
    drawPath(far, paint)
    paint.color = sky.night
    drawPath(near, paint)
    paint.shader = lake
    drawRect(0f, 84f, 120f, 106f, paint)
    paint.shader = null
    paint.color = INK
    drawPath(shore, paint)
    drawPath(silhouette, paint)
    paint.color = detailColor
    drawPath(detail, paint)
    drawPath(lights, highLight)
    paint.color = accent
    drawPath(ripples, paint)
    paint.shader = shade
    drawRect(0f, 0f, 45f, 106f, paint)
    paint.shader = null
  }
}

/** A four-point highlight with curved sides, distinct from the five-point score stars. */
internal fun Path.glint(x: Float, y: Float, r: Float) {
  moveTo(x, y - r)
  quadTo(x, y, x + r * .8f, y)
  quadTo(x, y, x, y + r)
  quadTo(x, y, x - r * .8f, y)
  quadTo(x, y, x, y - r)
  close()
}
