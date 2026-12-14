package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.min

/**
 * The fifteen keys of the scale in a row, each with its letter and its finger. The step to play is
 * lit, a played step turns green or amber, and the two steps where the hand moves are joined to the
 * one before by a small arc.
 */
class ScaleView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
  companion object {
    const val NONE = -1
    const val UNPLAYED = 0
    const val GOOD = 1
    const val OFF = 2
  }

  private var right = true
  private var marks = IntArray(Scale.NOTES)
  private var step = NONE

  private val ink = Ui.attr(context, com.google.android.material.R.attr.colorOnSurface)
  private val faint = Ui.attr(context, com.google.android.material.R.attr.colorOnSurfaceVariant)
  private val lit = Ui.attr(context, androidx.appcompat.R.attr.colorPrimary)
  private val good = ContextCompat.getColor(context, R.color.tier_fast)
  private val off = 0xFFFFB454.toInt()
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

  fun show(right: Boolean) {
    this.right = right
    marks = IntArray(Scale.NOTES)
    step = NONE
    invalidate()
  }

  /** Lights the step to play; [NONE] lights nothing. */
  fun at(step: Int) {
    this.step = step
    invalidate()
  }

  fun mark(step: Int, state: Int) {
    if (step !in marks.indices || marks[step] == state) return
    marks[step] = state
    invalidate()
  }

  fun markOf(step: Int): Int = marks.getOrElse(step) { UNPLAYED }
  val litStep: Int get() = step

  override fun onDraw(c: Canvas) {
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0f || h <= 0f) return
    val slot = w / Scale.NOTES
    val size = min(slot * 0.62f, h * 0.3f)
    val keys = Scale.keys(right)
    val fingers = Scale.fingers(right)
    val cross = Scale.crossings(right)
    val mid = h / 2f
    val letterY = mid - size * 0.25f
    val fingerY = mid + size * 1.05f
    for (i in 0 until Scale.NOTES) {
      val x = slot * (i + 0.5f)
      val colour = when {
        marks[i] == GOOD -> good
        marks[i] == OFF -> off
        i == step -> lit
        else -> ink
      }
      if (i == step) {
        fill.color = Ui.withAlpha(lit, 0x26)
        c.drawRoundRect(x - slot * 0.46f, mid - size * 1.45f, x + slot * 0.46f, mid + size * 1.5f, size * 0.25f, size * 0.25f, fill)
      }
      text.color = colour
      text.textSize = size
      c.drawText(Staff.letter(keys[i]), x, letterY, text)
      text.color = if (i == step || marks[i] != UNPLAYED) colour else faint
      text.textSize = size * 0.8f
      c.drawText(fingers[i].toString(), x, fingerY, text)
      if (i in cross) {
        // The hand moves between the step before and this one.
        stroke.color = if (i == step) lit else faint
        stroke.strokeWidth = (size * 0.09f).coerceAtLeast(2f)
        c.drawArc(x - slot * 1.0f, fingerY + size * 0.05f, x, fingerY + size * 0.6f, 0f, 180f, false, stroke)
      }
    }
  }
}
