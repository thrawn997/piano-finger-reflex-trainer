package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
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
      floatArrayOf(0f, .25f, .59f, 1f), CLAMP)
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
  private val blue = if (night) 0xff3645a3.toInt() else 0xffb7d3ff.toInt()
  private val horizon = if (night) 0xffff91cd.toInt() else 0xffffac8c.toInt()
  private val sky = LinearGradient(0f, 0f, 0f, 180f, intArrayOf(surface, blue, horizon, surface),
    floatArrayOf(0f, .30f, .63f, 1f), CLAMP)
  private val fade = LinearGradient(0f, 0f, 360f, 0f, intArrayOf(surface, surface and 0xffffff, surface and 0xffffff, surface),
    floatArrayOf(0f, .24f, .76f, 1f), CLAMP)
  private val mist = LinearGradient(0f, 123f, 0f, 179f, surface and 0xffffff, surface, CLAMP)
  private val distant = if (night) 0xff6555b9.toInt() else 0xffaaa8df.toInt()
  private val close = if (night) 0xff292e71.toInt() else 0xff707bbb.toInt()
  private val pines = if (night) 0xff091939.toInt() else 0xff344783.toInt()
  private val ice = if (night) 0xffeecafc.toInt() else 0xfffff9f0.toInt()
  private val glow = RadialGradient(180f, 108f, 106f,
    if (night) 0xffffadb5.toInt() else 0xffffedc4.toInt(), 0x00ffe5bb, CLAMP)
  private val curtain = LinearGradient(0f, 14f, 1.5f, 64f,
    if (night) 0x006ffff3 else 0x00ffffff, if (night) 0xb263eeda.toInt() else 0xe6ffffff.toInt(), CLAMP)
  private val aurora = Path().apply {
    moveTo(-10f, 66f)
    cubicTo(67f, 8f, 97f, 82f, 183f, 46f)
    cubicTo(259f, 13f, 254f, 76f, 372f, 34f)
    lineTo(372f, 0f); lineTo(-10f, 0f); close()
    moveTo(188f, 38f)
    cubicTo(248f, 9f, 291f, 58f, 370f, 17f)
    cubicTo(325f, 55f, 233f, 25f, 188f, 38f); close()
  }
  private val lake = LinearGradient(0f, 130f, 0f, 174f,
    intArrayOf(ice, if (night) 0xff7256b6.toInt() else 0xff96c6fc.toInt(), surface),
    floatArrayOf(0f, .46f, 1f), CLAMP)
  private val wake = Path().apply {
    val r = Random(364)
    repeat(32) {
      val y = 132f + r.nextInt(29)
      val x = 69f + r.nextInt(221)
      addRoundRect(x, y, x + 2f + r.nextInt(18), y + .85f, .4f, .4f, Path.Direction.CW)
    }
  }
  private val stars = Path().apply {
    for (i in 0..38) {
      val x = 8f + random.nextInt(343)
      val y = 22f + random.nextInt(58)
      if (i % 7 == 0) glint(x, y, 3.2f) else addCircle(x, y, .35f + random.nextFloat() * .6f, Path.Direction.CW)
    }
  }
  private val peaks = Path().apply {
    moveTo(0f, 69f)
    lineTo(27f, 81f); lineTo(52f, 55f); lineTo(66f, 67f); lineTo(74f, 63f)
    lineTo(116f, 98f); lineTo(139f, 84f); lineTo(184f, 118f); lineTo(225f, 82f)
    lineTo(251f, 96f); lineTo(282f, 73f); lineTo(289f, 74f); lineTo(311f, 54f)
    lineTo(340f, 75f); lineTo(360f, 65f)
    lineTo(360f, 134f); lineTo(0f, 134f); close()
  }
  private val facets = Path().apply {
    moveTo(52f, 55f); lineTo(43f, 93f); lineTo(27f, 81f); close()
    moveTo(74f, 63f); lineTo(57f, 102f); lineTo(52f, 55f); lineTo(66f, 67f); close()
    moveTo(311f, 54f); lineTo(315f, 91f); lineTo(282f, 98f); close()
    moveTo(311f, 54f); lineTo(340f, 75f); lineTo(329f, 93f); close()
  }
  private val snow = Path().apply {
    moveTo(52f, 55f); lineTo(62f, 64f); lineTo(53f, 61f); lineTo(50f, 68f)
    lineTo(49f, 63f); lineTo(38f, 70f); close()
    moveTo(74f, 63f); lineTo(97f, 82f); lineTo(75f, 70f); lineTo(72f, 73f); close()
    moveTo(311f, 54f); lineTo(317f, 69f); lineTo(311f, 63f); lineTo(306f, 69f)
    lineTo(306f, 63f); lineTo(289f, 74f); close()
    moveTo(282f, 73f); lineTo(277f, 83f); lineTo(276f, 80f); lineTo(262f, 88f); close()
  }
  private val slopes = Path().apply {
    moveTo(0f, 68f)
    cubicTo(42f, 73f, 88f, 126f, 172f, 130f)
    cubicTo(279f, 133f, 305f, 73f, 360f, 63f)
    lineTo(360f, 130f); lineTo(0f, 130f); close()
  }
  private fun treeline() = Path().apply {
    for (i in 0..32) {
      val x = i * 3.6f
      val base = 104f + x * .32f
      val h = (10 + random.nextInt(29)) * (1 - x / 131f)
      for (branch in 0..3) {
        val tip = base - h + branch * h * .2f
        val w = h * (.07f + .03f * branch)
        moveTo(x, tip); lineTo(x + w, tip + h * .39f); lineTo(x - w, tip + h * .39f); close()
      }
    }
    moveTo(0f, 102f); lineTo(124f, 141f); lineTo(0f, 161f); close()
  }
  private val west = treeline()
  private val east = treeline()

  fun draw(canvas: Canvas) = canvas.withSave {
    clipRect(0f, 0f, 360f, 180f)
    ink.color = Color.WHITE
    ink.shader = sky
    drawRect(0f, 0f, 360f, 180f, ink)
    ink.shader = curtain
    drawPath(aurora, ink)
    ink.shader = glow
    drawCircle(180f, 108f, 106f, ink)
    ink.shader = null
    ink.color = light
    drawPath(stars, ink)
    if (dock) {
      ink.color = 0xffffe6a9.toInt()
      drawOval(161.6f, 41f, 198.4f, 133f, ink)
    }
    ink.color = distant
    drawPath(peaks, ink)
    ink.color = ColorUtils.blendARGB(distant, close, .47f)
    drawPath(facets, ink)
    ink.color = ice
    drawPath(snow, ink)
    ink.color = close
    drawPath(slopes, ink)
    ink.color = Color.WHITE
    ink.shader = lake
    drawRect(0f, 130f, 360f, 180f, ink)
    ink.shader = null
    ink.color = 0x90ffffff.toInt()
    drawPath(wake, ink)
    ink.color = pines
    drawPath(west, ink)
    withSave {
      scale(-1f, 1f, 180f, 90f)
      drawPath(east, ink)
    }
    ink.color = if (dock) light else ColorUtils.setAlphaComponent(light, 110)
    drawRoundRect(164f, 137f, 188f, 138.6f, 1f, 1f, ink)
    drawRoundRect(179f, 141f, 198f, 142.6f, 1f, 1f, ink)
    drawRoundRect(166f, 145f, 183f, 146.6f, 1f, 1f, ink)
    drawRoundRect(174f, 150f, 189f, 151.6f, 1f, 1f, ink)
    ink.color = Color.WHITE
    if (dock) {
      ink.shader = fade
      drawRect(0f, 0f, 360f, 180f, ink)
    }
    ink.shader = mist
    drawRect(0f, 123f, 360f, 180f, ink)
    ink.shader = null
  }
}
