package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.view.View
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** A lantern with the name of a chord on it. In millimetres. */
internal class JamLanternView(context: Context) : View(context) {
  private val paper = PaperLantern()
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Look.bold(context)
    textAlign = Paint.Align.LEFT
  }
  private var name = ""
  private var number = 0
  private var lit = 0f
  private var flash = 0f
  private var over = false
  private var seconds = 0f

  /** [lit]: how brightly it burns, and [flash]: how much more than that, as its chord begins. Once that is [over] it goes out. */
  fun tell(name: String, number: Int, lit: Float, flash: Float, over: Boolean, now: Long) {
    if (name != this.name) contentDescription = name
    this.name = name
    this.number = number
    this.lit = lit
    this.flash = flash
    this.over = over
    seconds = now % 100_000L / 1000f
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    // The size of the lantern, and not that of the canvas it happens to be drawn on.
    val across = width / W
    val down = height / H
    canvas.withSave {
      scale(across, down)
      translate(W / 2f, FLOAT_Y)
      // The lantern itself goes with the last of its light.
      if (over && lit < LAST) saveLayerAlpha(null, (255 * lit / LAST).toInt())
      val light = lit * (.90f + .10f * sin(seconds * (6f + number % 3)) * sin(seconds * 3.1f + number))
      paper.shine(this, number, min(1f, light + flash), seconds)
      withTranslation(0f, 1.4f * sin(seconds * 1.3f + number * 2.1f)) {
        paper.body(this, lit, light)
        if (flash > 0f) {
          ink.style = Paint.Style.FILL
          ink.color = faded(Color.WHITE, .55f * flash)
          drawCircle(0f, -28f, 24f + 14f * (1f - flash), ink)
        }
        write(this, name, -28f)
      }
      if (over && lit < .5f) paper.smoke(this, lit)
    }
  }

  /** The name of the chord: its letter, and smaller what comes after that. */
  private fun write(c: Canvas, name: String, middle: Float) {
    if (name.isEmpty()) return
    val sign = name.length > 1 && name[1] != 'm'
    val minor = name.endsWith("m")
    ink.style = Paint.Style.FILL
    ink.textSize = LETTER
    val letter = ink.measureText(name, 0, 1)
    val signed = if (sign) LETTER * .40f else 0f
    ink.textSize = LETTER * .66f
    val less = if (minor) ink.measureText("m") else 0f
    val fit = min(1f, ROOM / (letter + signed + less))
    c.withTranslation(0f, middle) {
      scale(fit, fit)
      val left = -(letter + signed + less) / 2f
      ink.color = faded(Look.INK, min(1f, .25f + lit))
      ink.textSize = LETTER
      drawText(name, 0, 1, left, LETTER * .35f, ink)
      if (sign) sign(ink, name, left + letter + signed * .55f, -LETTER * .16f, LETTER * .40f)
      ink.style = Paint.Style.FILL
      ink.textSize = LETTER * .66f
      if (minor) drawText("m", left + letter + signed, LETTER * .35f, ink)
    }
  }

  companion object {
    const val W = 120f
    const val H = 136f
    /** The waterline, from the top. */
    const val FLOAT_Y = 98f
    private const val LETTER = 32f
    /** Between the sides of the paper. */
    private const val ROOM = 43f
    private const val LAST = .3f
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f
  }
}

/**
 * What is played in a jam, written in the sky as it is heard: a light for every note, as high as it is written on the two staffs, with its
 * letter and a line to it from the one before. All of it drifts off to the left. In millimetres.
 */
internal class JamLineView(context: Context) : View(context) {
  private class Light(val midi: Int, val name: String, val mine: Boolean, val hue: Int, val at: Float, val aside: Float, val step: Int, val born: Long) {
    var answeredAt = 0L
  }

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
  private val stamp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  private val head = StarHead(context)
  private val text = Lettering(context)
  private val box = RectF()
  /** Every star is drawn once, in the size it is seen in, and stamped from then on. */
  private val stars = HashMap<String, Bitmap>()
  private val lights = ArrayDeque<Light>()
  private val bars = ArrayDeque<Float>()
  /** How far it has drifted, and how far it goes in a ms. */
  private var drifted = 0f
  private var pace = 0f
  private var now = 0L
  private var animate = true
  private var title = ""
  private var titleAt = 0L
  private var turnAt = 0L
  private val turnWords = context.getString(R.string.echo_your_turn)
  private var mood = JamMood.STILL_WATER

  fun begin(now: Long) {
    lights.clear()
    bars.clear()
    title = ""
    turnAt = 0L
    drifted = 0f
    this.now = now
    invalidate()
  }

  /** The keys have other names from here on, and time another pace: [title] says why. */
  fun mood(mood: JamMood, title: String, now: Long) {
    this.mood = mood
    pace = BEAT * mood.bpm / 60_000f
    this.title = title
    titleAt = now
    contentDescription = title
  }

  fun bar() {
    if (bars.size == BARS) bars.removeFirst()
    bars.addLast(drifted)
  }

  /** The player is asked to play, or is not any more. */
  fun turn(on: Boolean, now: Long) { turnAt = if (on) now else 0L }

  /** A note is heard. Returns where its light is, in metres from the middle of the picture, up being up. */
  fun note(midi: Int, mine: Boolean, now: Long): Spot {
    if (mine) turnAt = 0L
    val last = lights.lastOrNull()
    val step = step(midi)
    // Two that are heard at once and are written next to each other stand side by side.
    val beside = last != null && now - last.born < TOGETHER_MS && kotlin.math.abs(last.step - step) < 3 && last.aside == 0f
    val hue = if (!mine) Look.SKY else if (Staff.isWhite(midi)) Look.GOLD else Look.LILAC
    val light = Light(midi, mood.name(midi), mine, hue, drifted, if (beside) RADIUS * 1.9f else 0f, step, now)
    if (lights.size == LIGHTS) lights.removeFirst()
    lights.addLast(light)
    invalidate()
    return Spot((NOW_X + light.aside - W / 2f) / 1000f, (H / 2f - y(step)) / 1000f)
  }

  /** The note of the celesta's tune that was last heard and not yet played back has been. */
  fun answered(index: Int, of: Int, now: Long) {
    val tune = lights.filter { !it.mine }.takeLast(of)
    if (index == 0) for (light in tune) light.answeredAt = 0L
    tune.getOrNull(index)?.answeredAt = now
  }

  fun frame(now: Long, animate: Boolean) {
    drifted += pace * (now - this.now).coerceIn(0L, 200L)
    this.now = now
    this.animate = animate
    while (lights.isNotEmpty() && x(lights.first()) < OUT_X) lights.removeFirst()
    while (bars.isNotEmpty() && NOW_X - (drifted - bars.first()) < OUT_X) bars.removeFirst()
    invalidate()
  }

  private fun x(light: Light) = NOW_X - (drifted - light.at) + light.aside
  private fun y(step: Int) = BASE - step * STEP

  /** How many steps over the lowest line of the treble staff a key is written. What is too high or too low for the picture is written an octave off. */
  private fun step(midi: Int): Int {
    var step = Staff.step(Staff.Clef.TREBLE, if (Staff.isWhite(midi)) midi else if (mood.name(midi).endsWith('\u266D')) midi + 1 else midi - 1)
    while (step > HIGHEST) step -= 7
    while (step < LOWEST) step += 7
    return step
  }

  /** What comes to the clefs goes out before them. */
  private fun strength(x: Float) = ((x - OUT_X) / MIST).coerceIn(0f, 1f)

  override fun onDraw(canvas: Canvas) {
    canvas.withSave {
      scale(width / W, height / H)
      staffs(this)
      for (mine in booleanArrayOf(false, true)) lights.filter { it.mine == mine }.zipWithNext { a, b -> line(this, a, b) }
      for (light in lights) if (!light.mine) star(this, light)
      for (light in lights) if (light.mine) star(this, light)
      says(this)
    }
  }

  private fun staffs(c: Canvas) {
    val dim = faded(Look.EDGE, .62f)
    val none = faded(Look.EDGE, 0f)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 1.2f
    ink.color = Color.WHITE
    ink.shader = LinearGradient(0f, 0f, W, 0f, intArrayOf(none, dim, dim, none), floatArrayOf(0f, .07f, .88f, 1f), Shader.TileMode.CLAMP)
    for (line in 0..4) for (step in intArrayOf(2 * line, 2 * line - 12)) c.drawLine(0f, y(step), W, y(step), ink)
    ink.shader = null
    for (bar in bars) (NOW_X - (drifted - bar)).let {
      ink.color = faded(Look.EDGE, .62f * strength(it))
      c.drawLine(it, y(8), it, y(-12), ink)
    }
    Staff.sign(c, Staff.Clef.TREBLE, CLEFS_X, y(0), 2f * STEP, faded(Look.SKY, .9f))
    Staff.sign(c, Staff.Clef.BASS, CLEFS_X, y(-12), 2f * STEP, faded(Look.SKY, .9f))
    ink.color = dim
    // Middle C and what is over and under the staffs have short lines of their own.
    for (light in lights) {
      val x = x(light)
      val on = strength(x)
      ink.color = faded(Look.EDGE, .8f * on)
      for (step in intArrayOf(-2, 10, 12, 14, -14)) {
        val there = when (step) { -2 -> light.step == -2; -14 -> light.step <= -14; else -> light.step >= step }
        if (there) c.drawLine(x - RADIUS * 1.5f, y(step), x + RADIUS * 1.5f, y(step), ink)
      }
    }
  }

  private fun line(c: Canvas, a: Light, b: Light) {
    val from = x(a)
    val to = x(b)
    if (to - from > LOOSE) return
    val on = min(strength(from), strength(to)) * if (b.mine) 1f else .75f
    if (on <= 0f) return
    val grown = if (animate) min(1f, (now - b.born) / 140f) else 1f
    ink.style = Paint.Style.STROKE
    for ((wide, color) in listOf(5.5f to faded(b.hue, .26f * on), 1.9f to faded(Night.mix(b.hue, Color.WHITE, .35f), on))) {
      ink.strokeWidth = wide
      ink.color = color
      c.drawLine(from, y(a.step), from + (to - from) * grown, y(a.step) + (y(b.step) - y(a.step)) * grown, ink)
    }
  }

  private fun star(c: Canvas, light: Light) {
    val x = x(light)
    val on = strength(x)
    if (on <= 0f) return
    val y = y(light.step)
    val age = if (animate) ((now - light.born) / 460f).coerceIn(0f, 1f) else 1f
    val again = if (light.answeredAt == 0L) 1f else if (animate) ((now - light.answeredAt) / 460f).coerceIn(0f, 1f) else 1f
    val hue = if (light.answeredAt == 0L) light.hue else Look.GOLD
    ring(c, x, y, hue, age, on)
    ring(c, x, y, Look.GOLD, again, on)
    val size = (1f + .55f * (1f - age).pow(2) + .55f * (1f - again).pow(2)) * ROOM
    box.set(x - size, y - size, x + size, y + size)
    stamp.alpha = (255 * on).toInt()
    c.drawBitmap(stars.getOrPut("${light.name}$hue") { typeset(light.name, hue) }, null, box, stamp)
  }

  private fun typeset(name: String, hue: Int): Bitmap {
    val side = ceil(2f * ROOM * width / W).toInt().coerceAtLeast(1)
    return createBitmap(side, side).also {
      val c = Canvas(it)
      c.translate(side / 2f, side / 2f)
      (side / (2f * ROOM) * RADIUS / StarHead.HEAD).let { scale -> c.scale(scale, scale) }
      head.lit(c, name, hue)
    }
  }

  private fun ring(c: Canvas, x: Float, y: Float, hue: Int, t: Float, on: Float) {
    if (t >= 1f) return
    val spread = 1f - (1f - t).pow(3)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = .5f + 2.6f * (1f - spread)
    ink.color = faded(hue, (1f - spread) * on)
    c.drawCircle(x, y, RADIUS + 16f * spread, ink)
  }

  private fun says(c: Canvas) {
    val t = (now - titleAt) / TITLE_MS
    if (title.isNotEmpty() && t < 1f) {
      // It comes quickly and goes slowly.
      val shown = min(1f, t / .06f) * min(1f, (1f - t) / .25f)
      c.withSave {
        saveLayerAlpha(0f, 0f, W, H, (255 * shown).toInt())
        text.write(this, title, W / 2f, y(-2) + 17f, 58f, Color.WHITE, room = W - 80f)
        restore()
      }
    }
    if (turnAt != 0L) text.write(c, turnWords, NOW_X, y(12) - 2f, 21f * (1f + .06f * sin(now % 100_000L / 1000f * 8f)), Look.MINT, room = 170f)
  }

  companion object {
    const val W = 960f
    const val H = 268f
    private const val STEP = 8f
    /** The lowest line of the treble staff, from the top, and how far over and under it notes are written. */
    private const val BASE = 134f
    private const val HIGHEST = 14
    private const val LOWEST = -15
    /** Where a note is written as it is heard. */
    const val NOW_X = 700f
    private const val CLEFS_X = 60f
    /** From the middle of a star to a point, and room round that for its light. */
    private const val RADIUS = 13.5f
    private const val ROOM = 20f
    /** As far as a beat goes. */
    private const val BEAT = 74f
    /** Notes further apart than this have no line between them. */
    private const val LOOSE = 240f
    private const val OUT_X = 95f
    private const val MIST = 55f
    private const val TOGETHER_MS = 70L
    private const val TITLE_MS = 2600f
    private const val LIGHTS = 80
    private const val BARS = 8
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f
  }
}
