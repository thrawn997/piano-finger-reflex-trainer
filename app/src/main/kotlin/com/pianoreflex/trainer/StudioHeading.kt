package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import androidx.core.graphics.withSave
import com.google.android.material.textview.MaterialTextView

/** Native wrapping heading over a still skyline. Keep the illustration outside the text at large scales. */
class StudioHeading(context: Context, attrs: AttributeSet) : MaterialTextView(context, attrs) {
  private val scene = SongLandscape(if (id == R.id.progressTitle) "fur-elise" else "night-ferry")
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private val stars = Path().apply {
    glint(26f, 23f, 3.5f)
    glint(124f, 80f, 2.6f)
    glint(166f, 21f, 4f)
    glint(208f, 67f, 2.1f)
    glint(235f, 40f, 3.7f)
    addCircle(225f, 43f, 1.1f, Path.Direction.CW)
    addCircle(229f, 55f, .7f, Path.Direction.CW)
    for (i in 1..25) {
      addCircle(11f + (i * 43 % 221), if (i % 2 == 0) 11f + (i * 13 % 19) else 79f + (i * 13 % 17),
        if (i % 5 == 0) 1.1f else .6f, Path.Direction.CW)
    }
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    val radius = 26f * resources.displayMetrics.density
    shape.rewind()
    shape.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, Path.Direction.CW)
    ink.shader = LinearGradient(0f, 0f, w * .52f, 0f, 0xff192c59.toInt(), SongLandscape.INK, Shader.TileMode.CLAMP)
  }

  override fun onDraw(canvas: Canvas) {
    // A shared window canvas can be much larger than this view.
    val w = width.toFloat()
    val h = height.toFloat()
    canvas.withSave {
      clipPath(shape)
      if (layoutDirection == LAYOUT_DIRECTION_RTL) scale(-1f, 1f, w / 2f, 0f)
      drawRect(0f, 0f, w, h, ink)
      val space = w - paddingStart - paint.measureText(text, 0, text.length)
      // A uniform scale keeps the moon round. Omit the scene when a large label needs the room.
      val unit = h / 98f
      if (space >= unit * 105f) {
        withSave {
          translate(w - 120f * unit, -4f * unit)
          scale(unit, unit)
          scene.draw(this)
        }
      }
      if (lineCount == 1 && textSize < h * .48f && space >= unit * 105f) {
        scale(minOf(h / 106f, w / 360f), h / 106f)
        drawPath(stars, starlight)
      }
    }
    super.onDraw(canvas)
  }

  private val starlight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99bfeeff.toInt() }
}
