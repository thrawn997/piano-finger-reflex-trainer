package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader.TileMode.CLAMP
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.core.view.isVisible
import kotlin.random.Random

/** A still panorama behind the note row. The header, feedback and timer stay on the plain card. */
class PracticeSky(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
  private val surface = Ui.attr(context, com.google.android.material.R.attr.colorSurfaceBright)
  private val night = ColorUtils.calculateLuminance(surface) < .45
  private val vista = MountainVista(surface, night)
  private val clear = surface and 0xffffff
  private val mask = Paint().apply {
    shader = LinearGradient(0f, 0f, 360f, 0f, intArrayOf(clear, surface, surface, clear),
      floatArrayOf(0f, .24f, .76f, 1f), CLAMP)
  }
  private lateinit var row: View
  private lateinit var fingers: View

  override fun onFinishInflate() {
    super.onFinishInflate()
    row = findViewById(R.id.promptRow)
    fingers = findViewById(R.id.fingerCol)
  }

  override fun dispatchDraw(canvas: Canvas) {
    if (row.height > 0) canvas.withSave {
      translate(0f, row.top.toFloat())
      scale(width / 360f, row.height / 180f)
      vista.draw(this)
      // Keep a plain field under the finger number, including when the layout stacks.
      if (fingers.isVisible) drawRect(0f, 0f, 360f, 180f, mask)
    }
    super.dispatchDraw(canvas)
  }
}

/** Layers in a 360 × 180 viewport. No bitmap assets, animation clock or frame-time geometry. */
internal class MountainVista(surface: Int, night: Boolean, private val dock: Boolean = false) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val random = Random(799)
  private val light = if (night) 0xffbdfcff.toInt() else 0xff5f64ac.toInt()
  private val blue = if (night) 0xff5054ad.toInt() else 0xffc0daff.toInt()
  private val horizon = if (night) 0xffd899fa.toInt() else 0xffffd6c4.toInt()
  private val sky = LinearGradient(0f, 0f, 0f, 180f, intArrayOf(surface, blue, horizon, surface),
    floatArrayOf(0f, .42f, .7f, 1f), CLAMP)
  private val fade = LinearGradient(0f, 0f, 360f, 0f, intArrayOf(surface, surface and 0xffffff, surface and 0xffffff, surface),
    floatArrayOf(0f, .24f, .76f, 1f), CLAMP)
  private val mist = LinearGradient(0f, 123f, 0f, 179f, surface and 0xffffff, surface, CLAMP)
  private val distant = if (night) 0xff745dc3.toInt() else 0xffb8b9eb.toInt()
  private val close = if (night) 0xff242c66.toInt() else 0xff808dcc.toInt()
  private val pines = if (night) 0xff111933.toInt() else 0xff46568f.toInt()
  private val stars = Path().apply {
    for (i in 0..44) {
      val x = 8f + random.nextInt(343)
      val y = 22f + random.nextInt(58)
      if (i % 7 == 0) glint(x, y, 4f) else addCircle(x, y, .45f + random.nextFloat(), Path.Direction.CW)
    }
  }
  private val peaks = Path().apply {
    moveTo(0f, 67f)
    lineTo(34f, 83f); lineTo(61f, 53f); lineTo(108f, 99f); lineTo(130f, 86f)
    lineTo(199f, 126f); lineTo(247f, 89f); lineTo(262f, 94f); lineTo(305f, 51f)
    lineTo(340f, 75f); lineTo(360f, 65f)
    lineTo(360f, 134f); lineTo(0f, 134f); close()
  }
  private val snow = Path().apply {
    moveTo(61f, 53f); lineTo(87f, 79f); lineTo(65f, 67f); lineTo(62f, 71f); close()
    moveTo(305f, 51f); lineTo(274f, 82f); lineTo(298f, 66f); lineTo(301f, 70f); close()
  }
  private val slopes = Path().apply {
    moveTo(0f, 68f)
    cubicTo(42f, 73f, 88f, 126f, 172f, 130f)
    cubicTo(279f, 133f, 305f, 73f, 360f, 63f)
    lineTo(360f, 135f); lineTo(0f, 135f); close()
  }
  private val forest = Path().apply {
    for (i in 0..26) {
      val u = i * 4f
      val base = 95f + u * .4f
      val h = (12 + random.nextInt(33)) * (1 - u / 116f)
      for (branch in 0..2) {
        val tip = base - h + branch * h * .22f
        val w = h * (.08f + .04f * branch)
        moveTo(u, tip); lineTo(u + w, tip + h * .55f); lineTo(u - w, tip + h * .55f); close()
      }
    }
    moveTo(0f, 92f); lineTo(120f, 139f); lineTo(0f, 157f); close()
  }

  fun draw(canvas: Canvas) = canvas.withSave {
    clipRect(0f, 0f, 360f, 180f)
    ink.shader = sky
    drawRect(0f, 0f, 360f, 180f, ink)
    ink.shader = null
    ink.color = light
    drawPath(stars, ink)
    if (dock) {
      ink.color = 0xffffe6a9.toInt()
      drawOval(161.6f, 41f, 198.4f, 133f, ink)
    }
    ink.color = distant
    drawPath(peaks, ink)
    ink.color = ColorUtils.blendARGB(distant, light, .6f)
    drawPath(snow, ink)
    ink.color = close
    drawPath(slopes, ink)
    ink.color = pines
    drawPath(forest, ink)
    withSave {
      scale(-1f, 1f, 180f, 90f)
      drawPath(forest, ink)
    }
    ink.color = if (dock) light else ColorUtils.setAlphaComponent(light, 110)
    drawRoundRect(164f, 137f, 188f, 138.6f, 1f, 1f, ink)
    drawRoundRect(179f, 141f, 198f, 142.6f, 1f, 1f, ink)
    drawRoundRect(166f, 145f, 183f, 146.6f, 1f, 1f, ink)
    drawRoundRect(174f, 150f, 189f, 151.6f, 1f, 1f, ink)
    if (dock) {
      ink.shader = fade
      drawRect(0f, 0f, 360f, 180f, ink)
    }
    ink.shader = mist
    drawRect(0f, 123f, 360f, 180f, ink)
    ink.shader = null
  }
}
