package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.withRotation
import kotlin.math.min

/**
 * A whole tune on the treble staff, four bars to a line: filled heads for one beat, open heads for
 * two, a finger number over each note, bar lines and the time signature. The note to play and its
 * bar are lit, and a note turns green or amber once it has been played.
 */
class MelodyView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
  companion object {
    const val NONE = -1
    const val UNPLAYED = 0
    const val GOOD = 1
    const val OFF = 2
    private const val BARS_A_LINE = 4
  }

  private var melody: Melody? = null
  private var marks = IntArray(0)
  private var note = NONE
  private var bar = NONE
  private var caption = ""

  private val ink = Ui.attr(context, com.google.android.material.R.attr.colorOnSurface)
  private val faint = Ui.attr(context, com.google.android.material.R.attr.colorOnSurfaceVariant)
  private val lit = Ui.attr(context, androidx.appcompat.R.attr.colorPrimary)
  private val good = ContextCompat.getColor(context, R.color.tier_fast)
  private val off = 0xFFFFB454.toInt()
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

  fun show(m: Melody) {
    melody = m
    marks = IntArray(m.notes.size)
    note = NONE
    bar = NONE
    caption = ""
    invalidate()
  }

  /** Lights the note to play and the bar it is in; [NONE] lights nothing. */
  fun at(note: Int, bar: Int, caption: String) {
    this.note = note
    this.bar = bar
    this.caption = caption
    invalidate()
  }

  fun mark(note: Int, state: Int) {
    if (note !in marks.indices || marks[note] == state) return
    marks[note] = state
    invalidate()
  }

  fun markOf(note: Int): Int = marks.getOrElse(note) { UNPLAYED }
  val litNote: Int get() = note
  val litBar: Int get() = bar
  val shownCaption: String get() = caption

  override fun onDraw(c: Canvas) {
    val m = melody ?: return
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0f || h <= 0f) return
    val lines = (m.bars + BARS_A_LINE - 1) / BARS_A_LINE
    val lineH = h / lines
    // Room over the staff for a finger number and the high A, and under it for middle C.
    val gap = min(lineH / 10.5f, w / 60f)
    val left = gap * 5.6f
    val right = w - gap * 0.6f
    val thin = (gap * 0.16f).coerceAtLeast(1.5f)

    for (line in 0 until lines) {
      val firstBar = line * BARS_A_LINE
      val barsHere = min(BARS_A_LINE, m.bars - firstBar)
      val bottom = line * lineH + gap * 7.4f
      val slot = (right - left) / (BARS_A_LINE * m.metre)
      val end = left + barsHere * m.metre * slot

      if (bar in firstBar until firstBar + barsHere) {
        fill.color = Ui.withAlpha(lit, 0x26)
        val x = left + (bar - firstBar) * m.metre * slot
        c.drawRoundRect(x, bottom - gap * 6.9f, x + m.metre * slot, bottom + gap * 2.4f, gap * 0.5f, gap * 0.5f, fill)
      }

      stroke.color = faint
      stroke.strokeWidth = thin
      for (l in 0..4) c.drawLine(gap * 0.4f, bottom - l * gap, end, bottom - l * gap, stroke)
      Staff.sign(c, Staff.Clef.TREBLE, gap * 2.0f, bottom, gap, ink)
      stroke.style = Paint.Style.STROKE
      stroke.strokeCap = Paint.Cap.ROUND
      if (line == 0) {
        text.color = ink
        text.textSize = gap * 2.3f
        c.drawText(m.metre.toString(), gap * 4.4f, bottom - gap * 2.15f, text)
        c.drawText("4", gap * 4.4f, bottom - gap * 0.15f, text)
      }
      stroke.color = ink
      for (b in 0..barsHere) {
        val x = left + b * m.metre * slot
        if (b == 0 && line > 0) continue
        stroke.strokeWidth = if (firstBar + b == m.bars) thin * 2.4f else thin
        if (b > 0 || line == 0) c.drawLine(x, bottom - 4f * gap, x, bottom, stroke)
      }

      for ((i, n) in m.notes.withIndex()) {
        val inBar = n.beat / m.metre
        if (inBar !in firstBar until firstBar + barsHere) continue
        val x = left + (n.beat - firstBar * m.metre + 0.5f) * slot
        val step = Staff.step(Staff.Clef.TREBLE, n.midi)
        val y = bottom - step * gap / 2f
        val colour = when {
          marks[i] == GOOD -> good
          marks[i] == OFF -> off
          i == note -> lit
          else -> ink
        }
        stroke.color = colour
        stroke.strokeWidth = thin
        for (ledger in Staff.ledgers(step)) c.drawLine(x - gap * 1.05f, bottom - ledger * gap / 2f, x + gap * 1.05f, bottom - ledger * gap / 2f, stroke)
        // Stems go up from notes below the middle line and down from those on or above it.
        stroke.strokeWidth = thin * 1.2f
        if (step < 4) c.drawLine(x + gap * 0.6f, y, x + gap * 0.6f, y - gap * 3f, stroke)
        else c.drawLine(x - gap * 0.6f, y, x - gap * 0.6f, y + gap * 3f, stroke)
        c.withRotation(-20f, x, y) {
          if (n.beats == 2) {
            stroke.strokeWidth = thin * 1.7f
            drawOval(x - gap * 0.58f, y - gap * 0.38f, x + gap * 0.58f, y + gap * 0.38f, stroke)
          } else {
            fill.color = colour
            drawOval(x - gap * 0.66f, y - gap * 0.46f, x + gap * 0.66f, y + gap * 0.46f, fill)
          }
        }
        text.color = if (i == note) lit else faint
        text.textSize = gap * 1.5f
        c.drawText(n.finger.toString(), x, bottom - gap * 5.6f, text)
        if (i == note) {
          fill.color = lit
          c.drawRoundRect(x - gap * 0.8f, bottom + gap * 1.7f, x + gap * 0.8f, bottom + gap * 2.0f, gap * 0.15f, gap * 0.15f, fill)
        }
      }
    }

    if (caption.isNotEmpty()) {
      text.color = lit
      text.textSize = gap * 2f
      text.textAlign = Paint.Align.RIGHT
      c.drawText(caption, w - gap, gap * 2f, text)
      text.textAlign = Paint.Align.CENTER
    }
  }
}
