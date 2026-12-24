package com.pianoreflex.trainer

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader.TileMode.CLAMP
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The result card's three faceted stars. The only moving pieces follow the existing reveal. */
internal class SongAwards {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
  private val star = Path()
  private val facets = Path()
  private val sparks = Path().apply {
    glint(18f, -13f, 3.4f)
    glint(-17f, 9f, 2.5f)
    glint(-12f, -15f, 1.8f)
  }
  private val gold = LinearGradient(0f, -17f, 0f, 16f,
    intArrayOf(0xfffffff1.toInt(), 0xffffdf63.toInt(), 0xffff8d14.toInt()), null, CLAMP)
  private val halo = RadialGradient(0f, 0f, 27f, 0xbaff8c12.toInt(), 0x00ff8c12, CLAMP)

  init {
    // Ten rays from the centre make alternating light and dark faces.
    for (i in 0..10) {
      val r = if (i % 2 == 0) 17f else 8.4f
      val angle = (i - 2.5) * PI / 5
      val x = r * cos(angle).toFloat()
      val y = r * sin(angle).toFloat()
      if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
      if (i % 2 == 0) facets.moveTo(0f, 0f)
      facets.lineTo(x, y)
      if (i % 2 != 0) facets.close()
    }
    star.close()
  }

  /** [come] is how far each of the [earned] stars has come, from 0 where only its outline is there to 1. */
  fun draw(canvas: Canvas, earned: Int, come: (Int) -> Float) {
    for (index in 0..2) canvas.withSave {
      translate(36f + index * 44f, 28f)
      val t = if (index < earned) come(index) else 0f
      if (t == 0f) {
        ink.color = 0xff92a6c7.toInt()
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 1.9f
        drawPath(star, ink)
      } else {
        val lift = sin(PI * t).toFloat()
        val size = .55f + .45f * t + .26f * lift
        scale(size, size)
        ink.style = Paint.Style.FILL
        ink.color = Color.WHITE
        ink.shader = halo
        drawCircle(0f, 0f, 27f, ink)
        ink.shader = gold
        drawPath(star, ink)
        ink.shader = null
        ink.color = 0x74fffad6
        drawPath(facets, ink)
        ink.style = Paint.Style.STROKE
        ink.color = 0xffffec9f.toInt()
        ink.strokeWidth = 1.1f
        drawPath(star, ink)
        if (earned == 3 || lift > 0f) {
          ink.style = Paint.Style.FILL
          ink.color = Color.WHITE
          val spread = 1f + .15f * lift
          scale(spread, spread)
          if (index == 1) scale(-1f, 1f)
          drawPath(sparks, ink)
        }
      }
    }
  }
}
