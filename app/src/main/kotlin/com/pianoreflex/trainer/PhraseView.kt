package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Where a phrase in rhythm stands on the sheet it is written on, in millimetres. */
internal object PhraseShape {
  const val W = 500f
  const val H = 150f
  /** The line the notes sit on. */
  const val LINE = 93f
  /** From the first bar line to the last. */
  const val LEFT = 58f
  const val RIGHT = 484f

  fun slot(phrase: Rhythm.Phrase) = (RIGHT - LEFT) / phrase.beats

  /** Where a beat is, counted from 0, or a time between two of them. */
  fun x(phrase: Rhythm.Phrase, beat: Float) = LEFT + (beat + .5f) * slot(phrase)
}

/**
 * A phrase in rhythm as it is written, on one line: filled heads for one beat, open ones for two, and the count under them. While it is
 * played a light hops along it and lands with every click, and each note burns in the colour that says how it was answered. Everything is
 * in millimetres.
 */
internal class PhraseView(context: Context) : View(context) {
  /** What was played for a note. */
  private class Answer(val press: Rhythm.Press, val offsetMs: Int, val at: Long) {
    val near get() = abs(offsetMs) <= Rhythm.NEAR_MS
  }

  private enum class State { READY, PLAYING, OVER }

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val text = Lettering(context)
  private val path = Path()
  private var state = State.READY
  private var phrase = Rhythm.Phrase(4, emptyList())
  private var beatMs = Rhythm.beatMs(Rhythm.DEFAULT_BPM).toFloat()
  private var answers = arrayOfNulls<Answer>(0)
  /** The beats at which a key was played where nothing is written. */
  private val strays = ArrayList<Float>()
  /** Where the light is, in beats: before the phrase they are below 0. */
  private var beat = 0f
  private var now = 0L
  private var endedAt = 0L
  private var animate = true
  /** How much of it is there, from 0 to 1. */
  private var strength = 1f
  private var figure = ""
  private var unit = ""
  private var words = ""

  private val ready = context.getString(R.string.rhythm_ready)
  private val early = context.getString(R.string.rhythm_early)
  private val late = context.getString(R.string.rhythm_late)
  private val one = context.getString(R.string.rhythm_one)
  private val two = context.getString(R.string.rhythm_two)

  /** Another phrase, to be read before it begins. */
  fun write(phrase: Rhythm.Phrase, bpm: Int, now: Long) {
    this.phrase = phrase
    beatMs = Rhythm.beatMs(bpm).toFloat()
    answers = arrayOfNulls(phrase.notes.size)
    strays.clear()
    state = State.READY
    beat = 0f
    this.now = now
    figure = ""
    words = ""
    contentDescription = "${phrase.metre}/4: " + phrase.notes.joinToString(" ") { "${it.beats}" }
    invalidate()
  }

  fun begin() { state = State.PLAYING }

  /** A key was played for the note [index]. The first for a note is its answer. */
  fun played(index: Int, press: Rhythm.Press, offsetMs: Int, now: Long) {
    if (index in answers.indices && answers[index] == null) answers[index] = Answer(press, offsetMs, now)
    else strays += beat
    invalidate()
  }

  /** It is over: how it went as a [figure] of a [unit], and what there is to say of it in a few [words]. */
  fun over(result: Rhythm.Result, figure: String, unit: String, words: String, now: Long) {
    // Of two keys for one note the nearer counts.
    for ((i, judged) in result.judged.withIndex()) {
      val had = answers[i]
      if (judged.press !== had?.press) answers[i] = judged.press?.let { Answer(it, judged.offsetMs, now) }
    }
    state = State.OVER
    endedAt = now
    this.figure = figure
    this.unit = unit
    this.words = words
    contentDescription = "$figure $unit $words".trim()
    invalidate()
  }

  /** The next picture. */
  fun tell(beat: Float, strength: Float, now: Long, animate: Boolean) {
    // Read through and lying there, it changes only for the light at its beginning, which breathes.
    val still = state == State.OVER && now - endedAt > SETTLED_MS && strength == this.strength
    this.now = now
    this.animate = animate
    this.strength = strength
    this.beat = beat
    if (!still) invalidate()
  }

  /** How many of the notes were answered in time, so far. */
  val inTime get() = answers.count { it?.near == true }

  /** Where the head of the note [index] is, in metres from the middle of the picture, up being up. */
  fun at(index: Int) = Spot((x(phrase.notes[index].beat.toFloat()) - PhraseShape.W / 2f) / 1000f, (PhraseShape.H / 2f - PhraseShape.LINE) / 1000f)

  private fun x(beat: Float) = PhraseShape.x(phrase, beat)
  private fun since(at: Long, ms: Float) = if (animate) ((now - at) / ms).coerceIn(0f, 1f) else 1f

  private fun line(color: Int, wide: Float, light: Float = 1f) {
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeWidth = wide
    ink.color = faded(color, light * strength)
  }

  private fun solid(color: Int, light: Float = 1f) {
    ink.style = Paint.Style.FILL
    ink.color = faded(color, light * strength)
  }

  override fun onDraw(canvas: Canvas) {
    if (phrase.notes.isEmpty() || strength <= 0f) return
    canvas.withSave {
      scale(width / PhraseShape.W, height / PhraseShape.H)
      sheet(this)
      count(this)
      for ((i, note) in phrase.notes.withIndex()) note(this, note, answers[i])
      for (stray in strays) stray(this, stray)
      when (state) {
        State.READY -> waiting(this)
        State.PLAYING -> hop(this)
        State.OVER -> told(this)
      }
    }
  }

  /** The dark it is written on, its line, the bars and the metre. */
  private fun sheet(c: Canvas) {
    solid(Look.INK, .80f)
    c.drawRoundRect(1f, 1f, PhraseShape.W - 1f, PhraseShape.H - 1f, ROUND, ROUND, ink)
    line(Look.EDGE, 1.1f, .75f)
    c.drawRoundRect(1f, 1f, PhraseShape.W - 1f, PhraseShape.H - 1f, ROUND, ROUND, ink)
    line(Look.SOFT, 1.3f, .75f)
    c.drawLine(PhraseShape.LEFT, PhraseShape.LINE, PhraseShape.RIGHT, PhraseShape.LINE, ink)
    ink.strokeCap = Paint.Cap.BUTT
    for (bar in 0..Rhythm.BARS) {
      val x = PhraseShape.LEFT + bar * phrase.metre * PhraseShape.slot(phrase)
      line(Look.SOFT, 1.7f)
      if (bar == Rhythm.BARS) {
        c.drawLine(x - 5f, PhraseShape.LINE - BAR, x - 5f, PhraseShape.LINE + BAR, ink)
        ink.strokeWidth = 3.6f
      }
      c.drawLine(x, PhraseShape.LINE - BAR, x, PhraseShape.LINE + BAR, ink)
    }
    val white = faded(Color.WHITE, strength)
    text.write(c, "${phrase.metre}", METRE_X, PhraseShape.LINE - 2.5f, 29f, white)
    text.write(c, "4", METRE_X, PhraseShape.LINE + 21.5f, 29f, white)
  }

  /** The numbers to count by, with the one that is clicked lit. */
  private fun count(c: Canvas) {
    val whole = floor(beat).toInt()
    for (b in 0 until phrase.beats) {
      val on = state == State.PLAYING && b == whole
      val fresh = if (on && animate) (1f - (beat - whole) / .35f).coerceIn(0f, 1f) else 0f
      val first = b % phrase.metre == 0
      text.write(c, "${b % phrase.metre + 1}", x(b.toFloat()), COUNT_Y, 14f * (if (on) 1.25f + .35f * fresh * fresh else 1f),
        faded(if (on) Night.mix(Look.SKY, Color.WHITE, fresh) else if (first) Color.WHITE else Look.SOFT, strength), on || first)
    }
  }

  private fun note(c: Canvas, note: Rhythm.Note, answer: Answer?) {
    val x = x(note.beat.toFloat())
    val long = note.beats == 2
    val passed = state == State.OVER || beat > note.beat + .5f
    val struck = if (answer == null) 1f else since(answer.at, 420f)
    val hue = if (answer == null) Color.WHITE else if (answer.near) Look.GOLD else Look.CORAL
    if (answer != null && long) held(c, x, answer, hue)
    if (answer != null) {
      line(hue, .6f + 3.4f * (1f - struck), 1f - struck)
      if (struck < 1f) c.drawCircle(x, PhraseShape.LINE, 9f + 17f * (1f - (1f - struck).pow(3)), ink)
      // On the beat to a hair.
      if (abs(answer.offsetMs) <= SHARP_MS && struck < 1f) {
        path.rewind()
        path.glint(x, PhraseShape.LINE, 34f * (1f - struck * struck))
        solid(Color.WHITE, 1f - struck)
        c.drawPath(path, ink)
      }
      halo(c, x, hue)
    }
    val size = 1f + .42f * (1f - struck).pow(2)
    // Left out, it stays behind without its light.
    if (answer == null && passed) body(c, x, long, Look.EDGE, .50f, 1f)
    else body(c, x, long, if (answer == null) Color.WHITE else Night.mix(hue, Color.WHITE, .10f + .75f * (1f - struck)), 1f, size)
    if (answer != null && !answer.near) text.write(c, if (answer.offsetMs < 0) early else late, x, WORD_Y, 11.5f, faded(Look.CORAL, strength))
  }

  /** The light round the head of a note that was answered. */
  private fun halo(c: Canvas, x: Float, color: Int) = c.withRotation(-20f, x, PhraseShape.LINE) {
    for ((wide, light) in HALO) {
      line(color, wide, light)
      drawOval(x - RX, PhraseShape.LINE - RY, x + RX, PhraseShape.LINE + RY, ink)
    }
  }

  /** The head and the stem of a note. */
  private fun body(c: Canvas, x: Float, long: Boolean, color: Int, light: Float, size: Float) {
    val y = PhraseShape.LINE
    line(color, 2.7f, light)
    c.drawLine(x + RX * .90f, y - 2f, x + RX * .90f, y - STEM, ink)
    c.withRotation(-20f, x, y) {
      val rx = RX * size
      val ry = RY * size
      if (long) {
        line(color, EDGE, light)
        drawOval(x - rx + EDGE / 2f, y - ry + EDGE / 2f, x + rx - EDGE / 2f, y + ry - EDGE / 2f, ink)
      } else {
        solid(color, light)
        drawOval(x - rx, y - ry, x + rx, y + ry, ink)
      }
    }
  }

  /** For as long as the key of a note of two beats is down, a band grows from it along the line, and after both it is at the end of the second. */
  private fun held(c: Canvas, x: Float, answer: Answer, hue: Int) {
    val press = answer.press
    val until = if (press.off >= press.on) press.off else if (state == State.OVER) endedAt else now
    val beats = ((until - press.on) / beatMs).coerceIn(0f, 2f)
    val from = x + RX + 2.5f
    val to = x + beats * (.75f * PhraseShape.slot(phrase) - 2f)
    if (to <= from) return
    val enough = beats >= Rhythm.HELD_BEATS
    line(hue, 9f, .30f)
    c.drawLine(from, PhraseShape.LINE, to, PhraseShape.LINE, ink)
    line(Night.mix(hue, Color.WHITE, if (enough) .45f else .15f), 4.2f)
    c.drawLine(from, PhraseShape.LINE, to, PhraseShape.LINE, ink)
  }

  /** A key was played where nothing is written. */
  private fun stray(c: Canvas, beat: Float) {
    if (beat < -.5f) return
    val x = x(beat)
    line(Look.CORAL, 2.6f)
    for (way in floatArrayOf(-1f, 1f)) c.drawLine(x - 4f, STRAY_Y - 4f * way, x + 4f, STRAY_Y + 4f * way, ink)
  }

  /** Where the light is at a time: it leaves each beat for the next as it is clicked. In the bar before the phrase it hops where it stands. */
  private fun way(beat: Float): Spot {
    val whole = floor(beat)
    val part = beat - whole
    val from = x(max(0f, whole))
    // After the last beat it comes down at the end.
    val to = min(x(max(0f, whole + 1f)), PhraseShape.RIGHT)
    return Spot(from + (to - from) * part, LAND_Y - (if (whole < 0f) HOP * 1.15f else HOP) * 4f * part * (1f - part))
  }

  private fun hop(c: Canvas) {
    if (beat >= phrase.beats - .02f) return
    val whole = floor(beat)
    val part = beat - whole
    val first = whole.toInt().mod(phrase.metre) == 0
    if (whole < 0f && beat >= -phrase.metre) {
      val fresh = if (animate) (1f - part / .30f).coerceIn(0f, 1f) else 0f
      text.write(c, "${whole.toInt() + phrase.metre + 1}", x(0f) + 34f, 45f, 40f * (1f + .28f * fresh * fresh), faded(Night.mix(Look.SKY, Color.WHITE, fresh), strength))
    }
    // It lands with the click: a ring, larger on the first beat of a bar.
    val spread = part / .42f
    if (spread < 1f && beat >= -phrase.metre) {
      line(Look.SKY, .5f + 2.6f * (1f - spread), 1f - spread)
      c.drawCircle(x(max(0f, whole)), LAND_Y, 5f + (if (first) 20f else 12f) * (1f - (1f - spread).pow(3)), ink)
    }
    if (animate && beat >= -phrase.metre) for (k in TRAIL downTo 1) {
      val was = way(beat - k * .028f)
      solid(Look.SKY, .34f * (1f - k / (TRAIL + 1f)))
      c.drawCircle(was.x, was.y, 5.2f * (1f - .10f * k), ink)
    }
    val at = if (beat < -phrase.metre) Spot(x(0f), LAND_Y) else way(beat)
    light(c, at.x, at.y, if (first) 1.15f else 1f)
  }

  private fun light(c: Canvas, x: Float, y: Float, size: Float) {
    solid(Look.SKY, .16f)
    c.drawCircle(x, y, 13f * size, ink)
    solid(Look.SKY, .42f)
    c.drawCircle(x, y, 8.4f * size, ink)
    solid(Color.WHITE)
    c.drawCircle(x, y, 5.2f * size, ink)
  }

  /** Before it begins: what begins it, and how long the two kinds of note are. */
  private fun waiting(c: Canvas) {
    light(c, x(0f), LAND_Y, 1f + if (animate) .14f * sin(now % 100_000L / 1000f * 2f * PI.toFloat() * .8f) else 0f)
    text.write(c, ready, PhraseShape.LEFT + 30f, 32f, 21f, faded(Color.WHITE, strength), align = Paint.Align.LEFT, room = 190f)
    val y = 27f
    var x = PhraseShape.RIGHT
    for ((long, word) in listOf(true to two, false to one)) {
      x -= text.write(c, word, x, y + 4f, 13f, faded(Look.SOFT, strength), false, Paint.Align.RIGHT) + 12f
      line(Look.SOFT, 1.8f)
      c.drawLine(x + 5.2f, y - 1f, x + 5.2f, y - 17f, ink)
      c.withRotation(-20f, x, y) {
        if (long) {
          line(Look.SOFT, 2.2f)
          drawOval(x - 4.9f, y - 3.3f, x + 4.9f, y + 3.3f, ink)
        } else {
          solid(Look.SOFT)
          drawOval(x - 6f, y - 4.4f, x + 6f, y + 4.4f, ink)
        }
      }
      x -= 24f
    }
  }

  private fun told(c: Canvas) {
    val pop = 1f - (1f - since(endedAt, 300f)).pow(3)
    val wide = text.write(c, figure, PhraseShape.LEFT, 38f, 34f * (.7f + .3f * pop), faded(Color.WHITE, strength), align = Paint.Align.LEFT)
    text.write(c, unit, PhraseShape.LEFT + wide + 7f, 38f, 17f, faded(Look.SOFT, strength * pop), false, Paint.Align.LEFT)
    text.write(c, words, PhraseShape.RIGHT, 36f, 17f, faded(Look.GOLD, strength * pop), align = Paint.Align.RIGHT, room = 250f)
  }

  companion object {
    /** Half the width and the height of the head of a note, and the length of its stem. */
    private const val RX = 9.2f
    private const val RY = 6.6f
    private const val STEM = 38f
    private const val EDGE = 3.4f
    private val HALO = listOf(13f to .16f, 7f to .30f)
    private const val BAR = 17f
    private const val METRE_X = 32f
    private const val COUNT_Y = 134f
    private const val WORD_Y = 113f
    private const val STRAY_Y = 111f
    /** Where the light lands, over the ends of the stems, and how high it hops. */
    private const val LAND_Y = 47f
    private const val HOP = 27f
    private const val TRAIL = 6
    private const val ROUND = 12f
    /** Nearer to its beat than this, a note glints. */
    private const val SHARP_MS = 40
    private const val SETTLED_MS = 600L
  }
}
