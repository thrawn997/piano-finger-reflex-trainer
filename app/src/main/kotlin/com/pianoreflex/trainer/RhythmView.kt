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
 * A phrase of the Rhythm drill as written rhythm on one line: filled heads for one beat, open heads
 * for two, bar lines, the time signature, and the count under each beat. The beat being clicked is
 * lit, and a note turns green or amber once it has been played in or out of time.
 */
class RhythmView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
  companion object {
    const val NO_BEAT = Int.MIN_VALUE
    const val UNPLAYED = 0
    const val IN_TIME = 1
    const val OFF_TIME = 2
    const val TIMING_NONE = NotationMarkers.TIMING_NONE
    const val TIMING_EARLY = NotationMarkers.TIMING_EARLY
    const val TIMING_LATE = NotationMarkers.TIMING_LATE
  }

  private var phrase: Rhythm.Phrase? = null
  private var marks = IntArray(0)
  private var timings = IntArray(0)
  private var cursor = NO_BEAT
  private var caption = ""
  private var baseDescription: CharSequence? = null
  private var applyingSummary = false

  private val ink = Ui.attr(context, com.google.android.material.R.attr.colorOnSurface)
  private val faint = Ui.attr(context, com.google.android.material.R.attr.colorOnSurfaceVariant)
  private val lit = Ui.attr(context, androidx.appcompat.R.attr.colorPrimary)
  private val good = ContextCompat.getColor(context, R.color.tier_fast)
  private val off = 0xFFFFB454.toInt()
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

  override fun setContentDescription(contentDescription: CharSequence?) {
    if (!applyingSummary) baseDescription = contentDescription
    super.setContentDescription(contentDescription)
  }

  /** Appends a TalkBack summary of judged timing results to the phrase description, or clears it when empty. */
  fun setResultSummary(summary: String) {
    applyingSummary = true
    try {
      val base = baseDescription?.toString().orEmpty()
      super.setContentDescription(when {
        summary.isEmpty() -> baseDescription
        base.isEmpty() -> summary
        else -> "$base. $summary"
      })
    } finally {
      applyingSummary = false
    }
  }

  fun show(p: Rhythm.Phrase) {
    phrase = p
    marks = IntArray(p.notes.size)
    timings = IntArray(p.notes.size)
    cursor = NO_BEAT
    caption = ""
    setResultSummary("")
    invalidate()
  }

  /** Lights a beat of the phrase; a negative beat is the count-in, and [NO_BEAT] lights none. */
  fun beat(beat: Int, caption: String) {
    cursor = beat
    this.caption = caption
    invalidate()
  }

  @JvmOverloads
  fun mark(note: Int, state: Int, timing: Int = TIMING_NONE) {
    if (note !in marks.indices) return
    val dir = if (state == OFF_TIME) timing else TIMING_NONE
    if (marks[note] == state && timings[note] == dir) return
    marks[note] = state
    timings[note] = dir
    invalidate()
  }

  fun markOf(note: Int): Int = marks.getOrElse(note) { UNPLAYED }
  fun timingOf(note: Int): Int = timings.getOrElse(note) { TIMING_NONE }
  internal fun glyphOf(note: Int): NotationMarkers.Glyph =
    NotationMarkers.glyphFor(markOf(note) == IN_TIME, markOf(note) == OFF_TIME, timingOf(note))
  val litBeat: Int get() = cursor
  val shownCaption: String get() = caption

  override fun onDraw(c: Canvas) {
    val p = phrase ?: return
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0f || h <= 0f) return
    val sig = min(w * 0.09f, h * 0.5f)
    val slot = (w - sig - w * 0.02f) / p.beats
    val rx = min(slot * 0.30f, h * 0.085f)
    val ry = rx * 0.74f
    val line = h * 0.56f
    val thin = (rx * 0.2f).coerceAtLeast(2f)

    // The line the notes sit on, and the bar lines.
    stroke.color = faint
    stroke.strokeWidth = thin
    c.drawLine(sig, line, sig + slot * p.beats, line, stroke)
    stroke.color = ink
    for (bar in 0..Rhythm.BARS) {
      val x = sig + bar * p.metre * slot
      stroke.strokeWidth = if (bar == Rhythm.BARS) thin * 2.2f else thin
      c.drawLine(x, line - rx * 2.6f, x, line + rx * 2.6f, stroke)
    }

    // The time signature, one number over the other.
    text.color = ink
    text.textSize = rx * 2.6f
    c.drawText(p.metre.toString(), sig * 0.5f, line - rx * 0.25f, text)
    c.drawText("4", sig * 0.5f, line + rx * 2.1f, text)

    // The count under each beat, with the one being clicked lit.
    text.textSize = rx * 1.5f
    for (b in 0 until p.beats) {
      val x = sig + (b + 0.5f) * slot
      val now = b == cursor
      if (now) {
        fill.color = Ui.withAlpha(lit, 0x38)
        c.drawRoundRect(x - slot * 0.46f, line - rx * 4.6f, x + slot * 0.46f, line + rx * 5.8f, rx * 0.4f, rx * 0.4f, fill)
        fill.color = lit
        c.drawRoundRect(x - slot * 0.42f, line + rx * 3.1f, x + slot * 0.42f, line + rx * 3.5f, rx * 0.2f, rx * 0.2f, fill)
      }
      text.color = if (now) lit else faint
      c.drawText((b % p.metre + 1).toString(), x, line + rx * 5.2f, text)
    }

    for ((i, n) in p.notes.withIndex()) {
      val x = sig + (n.beat + 0.5f) * slot
      val colour = when (marks[i]) { IN_TIME -> good; OFF_TIME -> off; else -> ink }
      stroke.color = colour
      stroke.strokeWidth = thin * 1.3f
      c.drawLine(x + rx - thin * 0.5f, line, x + rx - thin * 0.5f, line - rx * 4.2f, stroke)
      if (n.beats == 2) {
        stroke.strokeWidth = thin * 1.6f
        c.drawOval(x - rx + thin * 0.8f, line - ry + thin * 0.8f, x + rx - thin * 0.8f, line + ry - thin * 0.8f, stroke)
      } else {
        fill.color = colour
        c.drawOval(x - rx, line - ry, x + rx, line + ry, fill)
      }
      val glyph = NotationMarkers.glyphFor(marks[i] == IN_TIME, marks[i] == OFF_TIME, timings[i])
      if (glyph != NotationMarkers.Glyph.NONE) {
        NotationMarkers.draw(c, glyph, x, line + rx * 2.15f, rx * 0.58f, colour, stroke)
      }
    }

    if (caption.isNotEmpty()) {
      text.color = lit
      text.textSize = min(h * 0.16f, rx * 2.4f)
      c.drawText(caption, w * 0.5f, text.textSize * 1.1f, text)
    }
  }
}
