package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withTranslation
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** Where the run of a scale stands on its sheet, in millimetres: fifteen lights, up and back. */
internal object HillShape {
  const val LEFT = 38f
  const val RIGHT = 462f
  const val LOW = 110f
  const val HIGH = 29f
  private const val TOP = Scale.NOTES / 2

  /** A [step] of the run, counted from 0, or a time between two of them. */
  fun x(step: Float) = LEFT + (RIGHT - LEFT) * step / (Scale.NOTES - 1)
  fun y(step: Int) = LOW - (LOW - HIGH) * (if (step <= TOP) step else 2 * TOP - step) / TOP
}

/**
 * The run of a scale as a hill of lights, with the finger in each and the letter of its key below. The next one to be played pulses like its
 * key, and each burns once it has been played. Afterwards they stand as they came: as far apart as in the playing, beside rings where an even
 * run has them, and as large as they were struck.
 */
internal class HillView(context: Context) : SheetView(context) {
  /** A run as it was played: where each light stands in it, how large it is, whether the hand let go before it, and which are what to work on. */
  private class Told(run: Scale.Run) {
    private val mean = run.presses.map { it.velocity }.average().toFloat()
    val x = FloatArray(Scale.NOTES) { HillShape.x((run.presses[it].on - run.presses[0].on) / run.paceMs.coerceAtLeast(1f)) }
    val large = FloatArray(Scale.NOTES) { if (mean <= 0f) 1f else (.35f + .65f * run.presses[it].velocity / mean).coerceIn(.65f, 1.35f) }
    val apart = run.medianGap.let { heard -> BooleanArray(Scale.NOTES) { heard != null && it > 0 && run.gaps[it - 1] > Scale.MARK_GAP_MS } }
    val work = when (run.lack) {
      Scale.Lack.FINGER -> setOf(run.wrongFingerStep)
      Scale.Lack.TIMING -> setOf(run.timedOff.first)
      Scale.Lack.STRIKING -> setOf(run.struckOff.first)
      Scale.Lack.CROSSING -> Scale.crossings(run.right).toSet()
      else -> emptySet()
    }
  }

  private var rightHand = true
  private var fingers = Scale.fingers(true)
  private var letters = emptyList<String>()
  private var moves = Scale.crossings(true)
  /** When each was played, or 0. */
  private val at = LongArray(Scale.NOTES)
  private var played = 0
  /** Where a wrong key ended the run, or -1. */
  private var slip = -1
  private var come = ""
  private var go = ""
  private var stars = 0
  private var pace = 0
  private var writtenAt = 0L
  private var told: Told? = null

  override val left = 24f
  override val right = 476f
  override val room = 178f

  private val handIs = listOf(R.string.scale_left, R.string.scale_right).map(context::getString)
  private val starts = context.getString(R.string.scale_starts)
  private val thumbUnder = context.getString(R.string.scale_under)
  private val threeOver = context.getString(R.string.scale_over)

  /** A run of the [right] or the left hand, after so many good ones in a row. How fast it is to go is shown once, with [pace] ms from key to key. */
  fun write(right: Boolean, stars: Int, pace: Int, now: Long) {
    rightHand = right
    fingers = Scale.fingers(right)
    letters = Scale.keys(right).map(Staff::letter)
    moves = Scale.crossings(right)
    this.stars = stars
    this.pace = pace
    writtenAt = now
    clear()
    fresh("${handIs[if (right) 1 else 0]}: ${fingers.joinToString(" ")}", now)
  }

  private fun clear() {
    at.fill(0L)
    played = 0
    slip = -1
    told = null
  }

  override fun begin() {
    clear()
    super.begin()
  }

  /** The key of a [step] was played. */
  fun played(step: Int, now: Long) {
    at[step] = now
    played = step + 1
    invalidate()
  }

  /** A wrong key was played where [step] comes next. A few words say which it was to be, and where to [go]. */
  fun slipped(step: Int, come: String, go: String, now: Long) {
    slip = step
    this.come = come
    this.go = go
    wait("$come $go", now)
  }

  /** The [run] was played to the end, and is one of so many good ones in a row. */
  fun over(run: Scale.Run, stars: Int, figure: String, unit: String, words: String, now: Long) {
    told = Told(run)
    this.stars = stars
    over(figure, unit, words, now)
  }

  /** Where the light of a [step] is before the end, in metres from the middle of the sheet, up being up. */
  fun at(step: Int) = Spot((HillShape.x(step.toFloat()) - W / 2f) / 1000f, (H / 2f - HillShape.y(step)) / 1000f)

  /** They go where they came in the playing. */
  private val settled get() = if (told == null) 0f else 1f - (1f - since(endedAt + 200L, 650f)).pow(3)
  private fun x(step: Int): Float {
    val even = HillShape.x(step.toFloat())
    return even + ((told?.x?.get(step) ?: even) - even) * settled
  }

  override fun draw(c: Canvas, state: State) {
    way(c, state)
    if (state != State.OVER) for (step in moves) move(c, step)
    for (i in 0 until Scale.MARK_RUNS) star(c, i)
    for (step in 0 until Scale.NOTES) light(c, step, state)
    if (state != State.READY) return
    val slipped = slip >= 0
    text.write(c, if (slipped) come else handIs[if (rightHand) 1 else 0], left, 36f, 21f,
      lit(if (slipped) Look.CORAL else if (rightHand) KeyboardPromptView.SKY else KeyboardPromptView.ROSE), align = Paint.Align.LEFT, room = room)
    text.write(c, if (slipped) go else starts, right, 35f, if (slipped) 21f else 15f, lit(if (slipped) Look.MINT else Look.SOFT), slipped, Paint.Align.RIGHT, room)
  }

  /** From light to light. After the run it is broken where the hand let go of one key before it had the next. */
  private fun way(c: Canvas, state: State) {
    for (step in 1 until Scale.NOTES) {
      if (state == State.OVER && told?.apart?.get(step) == true) continue
      if (state != State.OVER && step in moves) line(Look.LILAC, 3.6f)
      else if (at[step] != 0L) line(Look.GOLD, 2f, .8f)
      else line(Look.SOFT, 1.4f, .55f)
      c.drawLine(x(step - 1), HillShape.y(step - 1), x(step), HillShape.y(step), ink)
    }
  }

  /** The two places where the hand moves: the thumb goes under it, inside the hill, or it goes over the thumb. */
  private fun move(c: Canvas, step: Int) {
    val x = (x(step - 1) + x(step)) / 2f
    val y = (HillShape.y(step - 1) + HillShape.y(step)) / 2f
    val up = step <= Scale.NOTES / 2
    val thumb = fingers[step] == 1
    val way = if (up == thumb) 1f else -1f
    text.write(c, if (thumb) thumbUnder else threeOver, x + way * (if (thumb) 24f else 13f), y + if (thumb) 27f else -15f, 11.5f, lit(Look.LILAC), true,
      if (way > 0) Paint.Align.LEFT else Paint.Align.RIGHT)
  }

  /** How many good runs in a row there have been, at the foot of the hill. */
  private fun star(c: Canvas, i: Int) = c.withTranslation(W / 2f + (i - (Scale.MARK_RUNS - 1) / 2f) * 25f, 121f) {
    if (i < stars) {
      solid(Look.GOLD)
      drawPath(STAR, ink)
    } else {
      line(Look.EDGE, 1.7f)
      drawPath(STAR, ink)
    }
  }

  private fun light(c: Canvas, step: Int, state: State) {
    val x = x(step)
    val y = HillShape.y(step)
    val over = state == State.OVER
    val struck = if (at[step] == 0L) 1f else since(at[step], 380f)
    val next = !over && step == if (state == State.PLAYING) played else 0
    val work = over && step in told!!.work || step == slip
    val large = if (over) 1f + (told!!.large[step] - 1f) * settled else 1f + .38f * (1f - struck).pow(2)
    val r = LIGHT * large
    if (over) {
      // Where an even run has it.
      line(Look.SOFT, 1f, .6f * settled)
      c.drawCircle(HillShape.x(step.toFloat()), y, LIGHT, ink)
    }
    val hue = if (work) Look.CORAL else if (next) Look.MINT else if (at[step] != 0L) Look.GOLD else Look.EDGE
    solid(Look.INK)
    c.drawCircle(x, y, r, ink)
    val burns = at[step] != 0L && !next || work
    val lead = lead(step, state)
    if (burns) {
      // What was played of a run that went wrong stands back.
      val there = if (state == State.READY && !work) .5f else 1f
      solid(hue, .20f * there)
      c.drawCircle(x, y, r + 3.6f, ink)
      solid(Night.mix(hue, Color.WHITE, .7f * (1f - struck)), .92f * there)
      c.drawCircle(x, y, r, ink)
      if (struck < 1f) {
        line(hue, .6f + 3f * (1f - struck), 1f - struck)
        c.drawCircle(x, y, LIGHT + 13f * (1f - (1f - struck).pow(3)), ink)
      }
    } else {
      val beat = if (!next) 0f else if (animate) .5f + .5f * sin(now % 100_000L / 1000f * 2f * PI.toFloat() * 1.5f) else 1f
      solid(if (lead > 0f) Color.WHITE else hue, if (lead > 0f) .75f * lead else if (next) .25f + .35f * beat else 0f)
      c.drawCircle(x, y, r, ink)
      line(if (next) hue else Night.mix(hue, Color.WHITE, lead), if (next) 2.6f + .8f * beat else 1.8f + 1.2f * lead)
      c.drawCircle(x, y, r - 1f, ink)
    }
    val bright = burns || lead > .5f
    text.write(c, "${fingers[step]}", x, y + 5.7f * large, 16f * large, lit(if (bright) Look.INK else Color.WHITE), edge = !bright)
    text.write(c, letters[step], x, y + r + 11f, 12f, lit(if (next || work) Color.WHITE else Look.SOFT), next || work)
  }

  /** Once, before it is begun, the lights go on one after the other as fast as it is to go. */
  private fun lead(step: Int, state: State): Float {
    if (state != State.READY || slip >= 0 || pace == 0 || !animate) return 0f
    val since = (now - writtenAt - LEAD_AFTER_MS) / pace.toFloat() - step
    return if (since < 0f || since > 1.5f) 0f else (1f - since / 1.5f).pow(1.5f)
  }

  companion object {
    /** How large a light is, from its middle. */
    private const val LIGHT = 11f
    private const val LEAD_AFTER_MS = 1100L
    private val STAR = starPath(10.5f)
  }
}
