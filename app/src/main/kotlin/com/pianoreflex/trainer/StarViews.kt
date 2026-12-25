package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

internal fun faded(rgb: Int, alpha: Float) = ColorUtils.setAlphaComponent(rgb, (alpha.coerceIn(0f, 1f) * 255f).toInt())

/** A star of five points with its corners rounded off, [r] from its middle to the end of a point before they were. */
internal fun starPath(r: Float, waist: Float = .62f): Path {
  val points = Array(10) { i ->
    val a = (-90f + 36f * i) * PI.toFloat() / 180f
    val d = if (i % 2 == 0) r else r * waist
    floatArrayOf(cos(a) * d, sin(a) * d)
  }
  return Path().apply {
    for (i in points.indices) {
      val at = points[i]
      val before = points[(i + 9) % 10]
      val after = points[(i + 1) % 10]
      val cut = if (i % 2 == 0) .34f else .30f
      val x = at[0] + (before[0] - at[0]) * cut
      val y = at[1] + (before[1] - at[1]) * cut
      if (i == 0) moveTo(x, y) else lineTo(x, y)
      quadTo(at[0], at[1], at[0] + (after[0] - at[0]) * cut, at[1] + (after[1] - at[1]) * cut)
    }
    close()
  }
}

/** Drawn and not written: the typeface has no sharp of its own. [x] and [y] are its middle, and it is [high]. */
internal fun Canvas.sharp(ink: Paint, x: Float, y: Float, high: Float) {
  ink.style = Paint.Style.STROKE
  ink.strokeCap = Paint.Cap.BUTT
  ink.strokeWidth = high * .13f
  val across = high * .17f
  for (side in floatArrayOf(-1f, 1f)) drawLine(x + side * across, y - high / 2f - side * high * .06f, x + side * across, y + high / 2f - side * high * .06f, ink)
  ink.strokeWidth = high * .19f
  for (side in floatArrayOf(-1f, 1f)) drawLine(x - high * .37f, y + side * high * .17f + high * .08f, x + high * .37f, y + side * high * .17f - high * .08f, ink)
  ink.strokeCap = Paint.Cap.ROUND
}

/** The same for a flat. */
internal fun Canvas.flat(ink: Paint, x: Float, y: Float, high: Float) {
  ink.style = Paint.Style.STROKE
  ink.strokeCap = Paint.Cap.ROUND
  ink.strokeWidth = high * .13f
  val left = x - high * .20f
  val low = y + high * .46f
  drawLine(left, y - high * .60f, left, low, ink)
  val bowl = Path().apply {
    moveTo(left, y + high * .06f)
    cubicTo(x + high * .06f, y - high * .16f, x + high * .42f, y + high * .02f, x + high * .20f, y + high * .22f)
    cubicTo(x + high * .10f, y + high * .32f, x - high * .06f, y + high * .40f, left, low)
  }
  drawPath(bowl, ink)
}

/** Whichever of the two [name] has after its letter. */
internal fun Canvas.sign(ink: Paint, name: String, x: Float, y: Float, high: Float) = if (name[1] == '\u266D') flat(ink, x, y, high) else sharp(ink, x, y, high)

/**
 * The body of a star with a note on it, [HEAD] millimetres from its middle to a point: what falls in one game and stands in the sky of
 * another. It is drawn round the origin.
 */
internal class StarHead(context: Context) {
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val bold = Look.bold(context)
  val body = starPath(HEAD)

  private fun line(color: Int, wide: Float) {
    ink.shader = null
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = wide
    ink.color = color
  }

  /** Burning, with its [name] on it, if it has one. [strength]: of all of it. */
  fun lit(c: Canvas, name: String?, hue: Int, edge: Int = Color.WHITE, wide: Float = 3f, strength: Float = 1f) {
    line(faded(hue, .26f * strength), 17f)
    c.drawPath(body, ink)
    line(faded(hue, .50f * strength), 8f)
    c.drawPath(body, ink)
    ink.style = Paint.Style.FILL
    ink.color = Color.WHITE
    ink.shader = RadialGradient(0f, 2f, HEAD * .92f, intArrayOf(faded(Night.mix(hue, Color.WHITE, .80f), strength),
      faded(Night.mix(hue, Color.WHITE, .35f), strength), faded(hue, strength)), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    c.drawPath(body, ink)
    line(faded(edge, strength), wide)
    c.drawPath(body, ink)
    if (name != null) letter(c, name, faded(Look.INK, strength))
  }

  /** Only its edge, round the dark. */
  fun hollow(c: Canvas, name: String?, hue: Int, strength: Float) {
    ink.shader = null
    ink.style = Paint.Style.FILL
    ink.color = faded(Look.FIELD, .85f * strength)
    c.drawPath(body, ink)
    line(faded(hue, .30f * strength), 11f)
    c.drawPath(body, ink)
    line(faded(hue, strength), 4.5f)
    c.drawPath(body, ink)
    if (name != null) letter(c, name, faded(Color.WHITE, strength))
  }

  /** The letter, with a sharp or a flat set up beside it. */
  private fun letter(c: Canvas, name: String, color: Int) {
    ink.shader = null
    ink.style = Paint.Style.FILL
    ink.color = color
    ink.typeface = bold
    ink.textAlign = Paint.Align.LEFT
    ink.textSize = LETTER
    val wide = ink.measureText(name, 0, 1)
    val sign = if (name.length > 1) LETTER * .46f else 0f
    val left = -(wide + sign) / 2f
    // Capitals are seven tenths of the type's size.
    c.drawText(name, 0, 1, left, 1.5f + LETTER * .35f, ink)
    if (name.length > 1) c.sign(ink, name, left + wide + sign * .56f, 1.5f - LETTER * .15f, LETTER * .40f)
  }

  companion object {
    const val HEAD = 41f
    private const val LETTER = 43f
  }
}

/**
 * One falling star: the note on it, the light it trails, and how it ends. It is drawn once when it sets out and again
 * only when something about it changes; its way down is its panel's. Everything is in millimetres.
 */
internal class StarView(context: Context) : View(context) {
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val bold = Look.bold(context)
  private val body = StarHead(context)
  private val tail = Path()
  private val plate = RectF()
  private var star: FallingStar? = null
  private var low = false
  private var lean = 0f

  /** How far through its end it is, from 0 to 1, or below 0 while it is still falling; and what it was caught for, or 0 for one that was lost. */
  private var ending = -1f
  private var points = 0

  private val hue get() = star?.let { if (it.clef != null) Look.SKY else if (it.sharp) Look.LILAC else Look.GOLD } ?: Look.GOLD

  /** @param lean how far from straight up its tail points, in degrees clockwise: the way it came from. */
  fun show(star: FallingStar, lean: Float) {
    this.star = star
    this.lean = lean
    low = false
    ending = -1f
    contentDescription = star.name
    invalidate()
  }

  /** It is nearly in the water. */
  fun low(on: Boolean) {
    if (low == on) return
    low = on
    invalidate()
  }

  fun end(at: Float, points: Int) {
    ending = at
    this.points = points
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    val star = star ?: return
    canvas.withSave {
      scale(width / W, height / H)
      translate(W / 2f, HEAD_Y)
      when {
        ending < 0f -> {
          withRotation(lean) { tail(this, star, 1f) }
          head(this, star)
        }
        points > 0 -> caught(this, star, ending)
        else -> lost(this, star, ending)
      }
    }
  }

  private fun solid(color: Int) {
    ink.shader = null
    ink.style = Paint.Style.FILL
    ink.color = color
  }

  private fun line(color: Int, wide: Float) {
    ink.shader = null
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = wide
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeJoin = Paint.Join.ROUND
    ink.color = color
  }

  /** What it leaves behind it on its way: a bright core in a wide veil, a few streaks, and sparks. */
  private fun tail(c: Canvas, star: FallingStar, strength: Float) {
    fun taper(half: Float, long: Float, from: Int, to: Int) {
      tail.rewind()
      tail.moveTo(-half, 0f)
      tail.cubicTo(-half, -long * .35f, -half * .25f, -long * .7f, 0f, -long)
      tail.cubicTo(half * .25f, -long * .7f, half, -long * .35f, half, 0f)
      tail.close()
      ink.style = Paint.Style.FILL
      ink.color = Color.WHITE
      ink.shader = LinearGradient(0f, 0f, 0f, -long, from, to, Shader.TileMode.CLAMP)
      c.drawPath(tail, ink)
      ink.shader = null
    }
    val hue = hue
    taper(30f, TAIL, faded(hue, .55f * strength), faded(hue, 0f))
    taper(17f, TAIL * .80f, faded(hue, .95f * strength), faded(hue, 0f))
    taper(7f, TAIL * .62f, faded(Color.WHITE, strength), faded(Color.WHITE, 0f))
    val random = Random(star.id)
    line(hue, 2.2f)
    for (side in floatArrayOf(-1f, 1f)) for (k in 0..1) {
      val x = side * (24f + 9f * k)
      val from = -(26f + 34f * random.nextFloat())
      val long = 46f + 60f * random.nextFloat()
      ink.shader = LinearGradient(0f, from, 0f, from - long, faded(hue, .95f * strength), faded(hue, 0f), Shader.TileMode.CLAMP)
      c.drawLine(x, from, x * .8f, from - long, ink)
    }
    ink.shader = null
    for (k in 0 until 9) {
      val y = -(44f + 160f * random.nextFloat())
      val x = (random.nextFloat() * 2f - 1f) * (32f + y * .10f)
      spark(c, x, y, (2.6f + 4.2f * random.nextFloat()) * (1f + y / 260f), if (k % 3 == 0) Color.WHITE else hue, strength)
    }
  }

  /** A glint of four points. */
  private fun spark(c: Canvas, x: Float, y: Float, r: Float, color: Int, strength: Float) {
    tail.rewind()
    tail.moveTo(x, y - r)
    tail.quadTo(x, y, x + r, y)
    tail.quadTo(x, y, x, y + r)
    tail.quadTo(x, y, x - r, y)
    tail.quadTo(x, y, x, y - r)
    solid(faded(color, strength))
    c.drawPath(tail, ink)
  }

  private fun head(c: Canvas, star: FallingStar) {
    val hue = hue
    if (star.clef != null) {
      plate.set(-PLATE / 2, -PLATE_HIGH / 2, PLATE / 2, PLATE_HIGH / 2)
      line(faded(hue, .30f), 13f)
      c.drawRoundRect(plate, 20f, 20f, ink)
      solid(Look.FIELD or (0xFF shl 24))
      c.drawRoundRect(plate, 20f, 20f, ink)
      line(if (low) Look.CORAL else hue, 4.5f)
      c.drawRoundRect(plate, 20f, 20f, ink)
      Staff.draw(c, star.clef, intArrayOf(star.midi), 2f, 0f, 9.6f, PLATE - 20f, Color.WHITE, Look.GOLD)
      return
    }
    body.lit(c, star.name, hue, if (low) Look.CORAL else Color.WHITE, if (low) 5f else 3f)
  }

  /** It bursts: a flash, a ring, its pieces flying off, and over it all what it was worth. */
  private fun caught(c: Canvas, star: FallingStar, t: Float) {
    val hue = hue
    val out = 1f - (1f - t).pow(3)
    val left = 1f - t
    if (t < .30f) {
      solid(faded(Color.WHITE, 1f - t / .30f))
      c.drawCircle(0f, 0f, HEAD * (.9f + 1.1f * out), ink)
    }
    line(faded(hue, left * left), 9f * left + 1f)
    c.drawCircle(0f, 0f, HEAD * .7f + 62f * out, ink)
    line(faded(Color.WHITE, left * left * .9f), 3f * left + .5f)
    c.drawCircle(0f, 0f, HEAD * .5f + 44f * out, ink)
    val random = Random(star.id)
    for (k in 0 until PIECES) {
      val a = (360f * k / PIECES + 22f * random.nextFloat()) * PI.toFloat() / 180f
      val far = (52f + 44f * random.nextFloat()) * out
      val drop = 26f * t * t
      val size = (6f + 7f * random.nextFloat()) * left.pow(.7f)
      val color = when (k % 3) { 0 -> Color.WHITE; 1 -> hue; else -> Night.mix(hue, Color.WHITE, .4f) }
      c.withTranslation(cos(a) * far, sin(a) * far + drop) {
        c.withRotation(k * 47f + 260f * t) {
          if (k % 2 == 0) {
            val was = size / HEAD
            c.scale(was, was)
            solid(color)
            c.drawPath(body.body, ink)
          } else spark(c, 0f, 0f, size * .8f, color, 1f)
        }
      }
    }
    // Up and out of the smoke, and gone last.
    val shown = min(1f, (1f - t) / .30f)
    ink.shader = null
    ink.typeface = bold
    ink.textAlign = Paint.Align.CENTER
    ink.textSize = 33f * min(1f, .6f + t * 3f)
    val y = 10f - 34f * out
    ink.style = Paint.Style.STROKE
    ink.strokeJoin = Paint.Join.ROUND
    ink.strokeWidth = 8f
    ink.color = faded(Look.INK, .85f * shown)
    val words = "+$points"
    c.drawText(words, 0f, y, ink)
    solid(faded(Color.WHITE, shown))
    c.drawText(words, 0f, y, ink)
  }

  /** It goes out in the water, which closes over it in rings. */
  private fun lost(c: Canvas, star: FallingStar, t: Float) {
    val out = 1f - (1f - t).pow(2)
    if (t < .45f) c.withSave {
      val sunk = t / .45f
      clipRect(-W / 2f, -H, W / 2f, WATERLINE)
      translate(0f, HEAD * 1.9f * sunk)
      head(this, star)
    }
    for (k in 0..2) {
      val a = (out - .16f * k).coerceAtLeast(0f)
      if (a == 0f) continue
      line(faded(if (k == 1) Color.WHITE else Look.CORAL, (1f - t) * (1f - .2f * k)), 5.5f * (1f - t) + 1f)
      val r = 20f + 74f * a
      plate.set(-r, WATERLINE - r * .24f, r, WATERLINE + r * .24f)
      c.drawOval(plate, ink)
    }
    val random = Random(star.id)
    solid(faded(Look.SKY, 1f - t))
    for (k in 0 until 9) {
      val x = (random.nextFloat() * 2f - 1f) * 46f
      val high = 34f + 44f * random.nextFloat()
      c.drawCircle(x * out, WATERLINE - high * 4f * t * (1f - t), (4.2f - 2.6f * t) * (.6f + .6f * random.nextFloat()), ink)
    }
  }

  companion object {
    const val W = 200f
    const val H = 340f
    /** Where the middle of the star is, from the top: its tail over it, and room round it to burst in. */
    const val HEAD_Y = 236f
    private const val HEAD = StarHead.HEAD
    private const val TAIL = 226f
    private const val PLATE = 116f
    private const val PLATE_HIGH = 92f
    /** Under its middle, as it goes in. */
    private const val WATERLINE = 22f
    private const val PIECES = 14
    /** The width of the panel, in metres. */
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f
    /** From the middle of the panel down to the middle of the star. */
    const val HEAD_DOWN = (HEAD_Y - H / 2f) / 1000f
  }
}

/**
 * Light between a key and a star. Either a ray that goes from one, at the left of the picture, to the other, or the thread that
 * hangs from a star to the key it wants, which is then at the left. Everything is in millimetres.
 */
internal class RayView(context: Context) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
  private var hue = Look.GOLD
  private var long = 0f
  private var ray = -1f
  private var phase = 0f

  /** A ray to something [metres] away, [t] of the way through its life. */
  fun ray(metres: Float, t: Float, hue: Int) {
    long = metres * 1000f
    ray = t
    this.hue = hue
    invalidate()
  }

  /** A thread to something [metres] away. [phase] goes round from 0 to 1 as its beads run down to the key. */
  fun thread(metres: Float, phase: Float, hue: Int) {
    long = metres * 1000f
    ray = -1f
    this.phase = phase
    this.hue = hue
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.withSave {
      scale(width / W, height / H)
      translate(START, H / 2f)
      if (ray >= 0f) beam(this) else thread(this)
    }
  }

  private fun beam(c: Canvas) {
    val head = min(1f, ray / HEAD_BY)
    val left = 1f - ((ray - HEAD_BY) / (1f - HEAD_BY)).coerceIn(0f, 1f)
    // Its foot leaves the key as it fades.
    val from = long * (1f - left).pow(2) * .7f
    val to = long * head
    ink.style = Paint.Style.STROKE
    for ((wide, color) in listOf(24f to faded(hue, .26f * left), 12f to faded(hue, .62f * left), 4.6f to faded(Color.WHITE, left))) {
      ink.strokeWidth = wide * (.35f + .65f * left)
      ink.color = color
      c.drawLine(from, 0f, to, 0f, ink)
    }
    ink.style = Paint.Style.FILL
    ink.color = faded(hue, .55f * left)
    c.drawCircle(0f, 0f, 9f + 15f * (1f - left), ink)
    ink.color = faded(Color.WHITE, left)
    c.drawCircle(0f, 0f, 8f * left, ink)
    if (head < 1f) c.drawCircle(to, 0f, 9f, ink)
  }

  private fun thread(c: Canvas) {
    ink.style = Paint.Style.FILL
    val gap = 24f
    // From under the star to just over the key, the beads running down.
    var x = long - 46f - gap * phase
    while (x > 16f) {
      ink.color = faded(hue, (.45f + .55f * (1f - x / long)))
      c.drawCircle(x, 0f, 2.7f, ink)
      x -= gap
    }
  }

  companion object {
    /** Longer than any ray there can be. */
    const val W = 1240f
    const val H = 56f
    /** Where it comes from, from the left. */
    const val START = 28f
    /** The part of its life in which a ray reaches the star. */
    const val HEAD_BY = .28f
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f
  }
}

/** A lantern of paper on the water, drawn round the place where it touches it. In millimetres. */
internal class PaperLantern {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val paper = Path()

  /** Its light round it and on the water, as bright as [light] at the moment [seconds]. Lanterns with another number [i] move otherwise. */
  fun shine(c: Canvas, i: Int, light: Float, seconds: Float) {
    if (light <= 0f) return
    // In dashes that get shorter and fainter towards the player.
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    for (k in 0 until 6) {
      val y = 5f + 5.4f * k
      val half = (22f - 2.6f * k) * (.75f + .25f * sin(seconds * 2.3f + k * 1.9f + i))
      ink.strokeWidth = 2.6f
      ink.color = faded(if (k % 2 == 0) Look.GOLD else 0xFFFF9A4D.toInt(), light * (.85f - .12f * k))
      c.drawLine(-half + 3f * sin(seconds * 1.7f + k), y, half + 3f * sin(seconds * 1.7f + k), y, ink)
    }
    ink.style = Paint.Style.FILL
    ink.shader = RadialGradient(0f, -30f, 46f, faded(0xFFFFA24D.toInt(), .50f * light), faded(0xFFFFA24D.toInt(), 0f), Shader.TileMode.CLAMP)
    c.drawCircle(0f, -30f, 46f, ink)
    ink.shader = null
  }

  /** The lantern itself, burning as brightly as [light], with its edges in the colours of one that is so far [lit]. */
  fun body(c: Canvas, lit: Float, light: Float) {
    paper.rewind()
    paper.moveTo(-15f, -3f)
    paper.cubicTo(-27f, -14f, -27f, -42f, -14f, -53f)
    paper.lineTo(14f, -53f)
    paper.cubicTo(27f, -42f, 27f, -14f, 15f, -3f)
    paper.close()
    ink.style = Paint.Style.FILL
    ink.color = 0xFF141B40.toInt()
    c.drawPath(paper, ink)
    if (lit > 0f) {
      ink.shader = RadialGradient(0f, -22f, 38f, intArrayOf(faded(0xFFFFF6D8.toInt(), light), faded(Look.GOLD, light), faded(0xFFFF8A3D.toInt(), light)),
        floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP)
      c.drawPath(paper, ink)
      ink.shader = null
    }
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeWidth = 1.4f
    ink.color = if (lit > .5f) 0xB3A8420F.toInt() else faded(Look.EDGE, .55f)
    for (y in floatArrayOf(-14f, -28f, -42f)) c.drawLine(-22f + (if (y == -28f) -1.5f else 1f), y, 22f + (if (y == -28f) 1.5f else -1f), y, ink)
    ink.strokeWidth = 3f
    ink.color = Night.mix(Look.EDGE, 0xFFFFE2A6.toInt(), lit)
    c.drawPath(paper, ink)
    ink.strokeWidth = 5f
    c.drawLine(-12f, -55f, 12f, -55f, ink)
    c.drawLine(-15f, -1.5f, 15f, -1.5f, ink)
  }

  /** The smoke of one that has just gone out, [lit] of whose light is left. */
  fun smoke(c: Canvas, lit: Float) {
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 3f
    ink.color = faded(Look.SOFT, lit * .9f)
    val up = 1f - lit
    paper.rewind()
    paper.moveTo(0f, -58f)
    paper.cubicTo(9f, -66f - 6f * up, -9f, -74f - 8f * up, 3f + 5f * up, -82f - 9f * up)
    c.drawPath(paper, ink)
  }
}

/** The lanterns on the water: as many burn as there are stars that may still be lost. Everything is in millimetres. */
internal class LanternsView(context: Context, private val apart: Float = APART) : View(context) {
  private val paper = PaperLantern()
  /** How brightly each burns, from 0 to 1, on its way to where it should be. */
  private val lit = FloatArray(StarGame.LANTERNS)
  private var burning = 0
  private var seconds = 0f

  /** Whether any of them is on its way from burning to not, or back. */
  val changing get() = lit.indices.any { lit[it] != goal(it) }

  private fun goal(i: Int) = if (i < burning) 1f else 0f

  /** All of them are out, with no smoke over them. */
  fun out() {
    burning = 0
    lit.fill(0f)
    invalidate()
  }

  fun tell(burning: Int, now: Long, elapsed: Float, animate: Boolean) {
    this.burning = burning
    seconds = now % 100_000L / 1000f
    for (i in lit.indices) {
      val to = goal(i)
      val step = elapsed / if (to > lit[i]) .45f else .8f
      lit[i] = if (!animate) to else if (to > lit[i]) min(to, lit[i] + step) else maxOf(to, lit[i] - step)
    }
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.withSave {
      scale(width / wide(apart), height / H)
      for (i in lit.indices) withTranslation(wide(apart) / 2f + (i - 1) * apart, FLOAT_Y) { lantern(this, i, lit[i]) }
    }
  }

  private fun lantern(c: Canvas, i: Int, lit: Float) {
    val light = lit * (.88f + .12f * sin(seconds * (7f + i) + 2f * i) * sin(seconds * 3.1f + i))
    paper.shine(c, i, light, seconds)
    c.withTranslation(0f, 1.6f * sin(seconds * 1.3f + i * 2.1f)) { paper.body(this, lit, light) }
    if (lit > 0f && lit < 1f && i >= burning) paper.smoke(c, lit)
  }

  companion object {
    const val H = 136f
    /** The waterline, from the top. */
    const val FLOAT_Y = 98f
    const val APART = 330f
    const val HEIGHT = H / 1000f

    /** With the lanterns so far from each other, there is the room of one at either end. */
    fun wide(apart: Float) = 2f * apart + 120f
  }
}

/** Words that stand clear of whatever is behind them, with an edge of night round them. */
internal class Lettering(context: Context) {
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    fontFeatureSettings = EVEN_FIGURES
    strokeJoin = Paint.Join.ROUND
  }
  private val bold = Look.bold(context)
  private val semibold = Look.semibold(context)

  /** Writes [words] on the line [y], no wider than [room], and returns how wide they came out. On something bright they are dark, and have no [edge]. */
  fun write(c: Canvas, words: String, x: Float, y: Float, size: Float, color: Int, heavy: Boolean = true, align: Paint.Align = Paint.Align.CENTER,
    room: Float = Float.MAX_VALUE, spacing: Float = 0f, edge: Boolean = true): Float {
    ink.typeface = if (heavy) bold else semibold
    ink.textAlign = align
    ink.letterSpacing = spacing
    ink.textSize = size
    val wide = ink.measureText(words)
    if (wide > room) ink.textSize = size * room / wide
    if (edge) {
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = ink.textSize * .26f
      ink.color = NIGHT
      c.drawText(words, x, y, ink)
    }
    ink.style = Paint.Style.FILL
    ink.color = color
    c.drawText(words, x, y, ink)
    return minOf(wide, room)
  }

  companion object {
    const val NIGHT = 0xD9071026.toInt()
  }
}

/** A few words over the far shore while there is nothing in the sky: the wave that is coming, or the song that was. In millimetres. */
internal class StarWordsView(context: Context) : View(context) {
  private val text = Lettering(context)
  private var small = ""
  private var large = ""

  fun tell(small: String, large: String) {
    if (small == this.small && large == this.large) return
    this.small = small
    this.large = large
    contentDescription = "$small $large".trim()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.withSave {
      scale(width / W, height / H)
      if (small.isNotEmpty()) text.write(this, small.uppercase(), W / 2f, 26f, 22f, Look.SKY, false, spacing = .08f)
      text.write(this, large, W / 2f, if (small.isNotEmpty()) 84f else 76f, 58f, Color.WHITE, room = W - 40f)
    }
  }

  companion object {
    const val W = 560f
    const val H = 112f
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f
  }
}

/** How the game stands: which wave it is, the points, and how many times they count, just behind the keys. In millimetres. */
internal class StarScoreView(context: Context) : View(context) {
  private val text = Lettering(context)
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }
  private val ring = RectF()
  private val waveWord = context.getString(R.string.game_wave)
  private var wave = -1
  private var score = 0
  private var row = 0
  /** How far the last star caught is behind it, from 1 at the moment of it down to 0. */
  private var fresh = 0f

  fun tell(wave: Int, score: Int, row: Int, fresh: Float) {
    if (wave == this.wave && score == this.score && row == this.row && fresh == this.fresh) return
    this.wave = wave
    this.score = score
    this.row = row
    this.fresh = fresh
    contentDescription = "$waveWord $wave. ${points(score)}"
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.withSave {
      scale(width / W, height / H)
      val word = text.write(this, waveWord.uppercase(), 6f, 35f, 11f, Look.SKY, false, Paint.Align.LEFT, spacing = .08f)
      if (wave > 0) text.write(this, "$wave", 12f + word, 35f, 25f, Color.WHITE, align = Paint.Align.LEFT)
      text.write(this, points(score), W / 2f, 38f, 38f * (1f + .08f * fresh), Night.mix(Color.WHITE, Look.GOLD, fresh), room = 130f)
      val times = StarGame.times(row)
      val x = W - 28f
      val y = H / 2f
      ring.set(x - RING, y - RING, x + RING, y + RING)
      ink.strokeWidth = 6.6f
      ink.color = Lettering.NIGHT
      drawCircle(x, y, RING, ink)
      ink.strokeWidth = 3.6f
      ink.color = faded(Look.EDGE, .75f)
      drawCircle(x, y, RING, ink)
      ink.color = Look.GOLD
      if (row > 0) drawArc(ring, -90f, 360f * StarGame.towardsNext(row), false, ink)
      text.write(this, "\u00D7$times", x, y + 6.8f, 19f, if (times > 1) Look.GOLD else Look.SOFT)
    }
  }

  companion object {
    const val W = 300f
    const val H = 50f
    private const val RING = 20f
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f

    fun points(score: Int): String = "%,d".format(Locale.US, score)
  }
}
