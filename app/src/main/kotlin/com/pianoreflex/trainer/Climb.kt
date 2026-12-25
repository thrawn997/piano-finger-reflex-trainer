package com.pianoreflex.trainer

import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/**
 * The path through the lessons as it stands in the sky, apart from how it is drawn: a star for each step,
 * climbing from over the hills to the moon. It never jumps: on opening it is drawn up to where the player
 * is, and a step reached fills its ring, lights its star and draws the way to the next.
 */
internal class Climb {
  /** Steps done, and how near the one being worked on is to its mark, from 0 to 1. */
  private var done = 0
  private var close = 0f
  private var known = false

  /** The same as they are drawn: [at] counts in stars and is between two while the way to the next is lit. */
  var at = 0f
    private set
  var near = 0f
    private set
  /** 1 as a star is lit, dying away. */
  var flash = 0f
    private set
  /** How strongly it is all drawn; [goal] is where that is going. */
  var shown = 0f
    private set
  var goal = 0f
  private var opening = true

  /** For each star: 1 where its step was reached ahead of its turn, and how strongly it is marked as one that is looked at on the console. */
  val marks = FloatArray(LessonPath.STEPS * 2)
  private var looked: IntRange = IntRange.EMPTY
  private var cheer = false

  /** Drawn as far as the player has come. */
  val settled get() = known && at == done.toFloat()
  val moving get() = flash > 0f || shown != goal || known && (!settled || near != close) || marking

  /** [early] has the steps beyond [done] that were reached all the same, counted from 0. */
  fun tell(done: Int, near: Float, early: Collection<Int> = emptyList()) {
    this.done = done.coerceIn(0, LessonPath.STEPS)
    close = near.coerceIn(0f, 1f)
    // A history that was cleared or put back is not a climb.
    if (!known) opening = true else if (this.done < at) at = this.done.toFloat()
    for (i in 0 until LessonPath.STEPS) {
      if (i in early && marks[2 * i] == 0f) cheer = known && !opening
      // A star lit ahead of its turn stays lit while the climb comes to it.
      marks[2 * i] = if (i in early || i < this.done && marks[2 * i] > 0f) 1f else 0f
    }
    known = true
  }

  /** The steps the player looks at on the console, counted from 0, or none: a ring goes round their stars, in a colour that is not the one of their own. */
  fun look(steps: IntRange?) { looked = steps ?: IntRange.EMPTY }

  private fun markFor(star: Int) = if (star in looked) 1f else 0f

  private val marking: Boolean get() {
    for (i in 0 until LessonPath.STEPS) if (marks[2 * i + 1] != markFor(i)) return true
    return false
  }

  /** Moves everything on by [elapsed] seconds. True as a step reached since it was last told is lit, and not one lit on opening. */
  fun settle(elapsed: Float): Boolean {
    val most = elapsed * SHOW_RATE
    shown += (goal - shown).coerceIn(-most, most)
    flash = (flash - elapsed / FLASH_S).coerceAtLeast(0f)
    for (i in 0 until LessonPath.STEPS) marks[2 * i + 1] += (markFor(i) - marks[2 * i + 1]).coerceIn(-elapsed * MARK_RATE, elapsed * MARK_RATE)
    if (!known || shown < .5f && goal > 0f) return false
    if (cheer) {
      cheer = false
      return true
    }
    if (at < done) {
      if (!opening && near < 1f && at % 1f == 0f) {
        near = min(1f, near + elapsed / FILL_S)
        return false
      }
      val star = at.toInt() + 1
      at = min(star.toFloat(), at + elapsed * if (opening) OPENING_RATE else CLIMB_RATE)
      if (at == star.toFloat()) {
        near = 0f
        flash = if (opening && star < done) .45f else 1f
        return !opening && marks[2 * star - 2] == 0f
      }
    } else {
      opening = false
      near += (close - near) * (1f - exp(-elapsed * NEAR_RATE))
      if (kotlin.math.abs(close - near) < .002f) near = close
    }
    return false
  }

  companion object {
    private const val SHOW_RATE = 1.6f
    private const val MARK_RATE = 4f
    private const val FLASH_S = 1.3f
    private const val FILL_S = .7f
    private const val OPENING_RATE = 6f
    private const val CLIMB_RATE = .9f
    private const val NEAR_RATE = 2.4f

    /** Where the stars are: metres right of the middle of the sky, and up from the waterline. */
    val STARS = FloatArray(LessonPath.STEPS * 2).also {
      for (i in 0 until LessonPath.STEPS) {
        val t = i / (LessonPath.STEPS - 1f)
        it[2 * i] = -.50f + .615f * t
        it[2 * i + 1] = .186f + .150f * t.pow(.85f) + if (i % 2 == 1) .008f else -.005f
      }
    }
  }
}
