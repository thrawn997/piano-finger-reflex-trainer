package com.pianoreflex.trainer

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader.TileMode.CLAMP
import androidx.core.graphics.ColorUtils
import kotlin.random.Random

/** A miniature lake at dusk. The same piece keeps its colours and skyline as the wheel recycles views.
 * Local coordinates cover the rightmost 120 × 132 units of a song card. */
internal class SongLandscape(seed: Int) {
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
  private val x = 54f + random.nextInt(17)
  private val y = 35f + random.nextInt(12)
  private val radius = 13f + random.nextInt(8)
  private val moon = Path().apply {
    addCircle(x, y, radius, Path.Direction.CW)
    if (seed % 3 == 0) {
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
