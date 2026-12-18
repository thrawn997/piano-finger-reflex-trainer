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
    const val TIMING_NONE = NotationMarkers.TIMING_NONE
    const val TIMING_EARLY = NotationMarkers.TIMING_EARLY
    const val TIMING_LATE = NotationMarkers.TIMING_LATE
    private const val BARS_A_LINE = 4
  }

  private var melody: Melody? = null
  private var marks = IntArray(0)
  private var timings = IntArray(0)
  private var note = NONE
  private var bar = NONE
  private var caption = ""
  private var lookAhead = false
  private var masked = NONE
  private var cued = NONE
  private var landmarks = false
  private var baseDescription: CharSequence? = null
  private var applyingSummary = false

  private val ink = Ui.attr(context, com.google.android.material.R.attr.colorOnSurface)
  private val faint = Ui.attr(context, com.google.android.material.R.attr.colorOnSurfaceVariant)
  private val lit = Ui.attr(context, androidx.appcompat.R.attr.colorPrimary)
  private val landmark = ContextCompat.getColor(context, R.color.staff_landmark)
  private val good = ContextCompat.getColor(context, R.color.tier_fast)
  private val off = 0xFFFFB454.toInt()
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

  override fun setContentDescription(contentDescription: CharSequence?) {
    if (!applyingSummary) baseDescription = contentDescription
    super.setContentDescription(contentDescription)
  }

  /** Appends a TalkBack summary of judged results to the tune description, or clears it when empty. */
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

  fun show(m: Melody) {
    melody = m
    marks = IntArray(m.notes.size)
    timings = IntArray(m.notes.size)
    note = NONE
    bar = NONE
    caption = ""
    masked = NONE
    cued = NONE
    setResultSummary("")
    invalidate()
  }

  /** Enables or disables eye-hand span look-ahead masking and next-note cueing. */
  fun setLookAhead(on: Boolean) {
    if (lookAhead == on) return
    lookAhead = on
    if (!on) {
      masked = NONE
      cued = NONE
    }
    invalidate()
  }

  /** Emphasizes Treble G and Middle C landmark lines on the tune staff. */
  fun setStaffLandmarks(on: Boolean) {
    if (landmarks == on) return
    landmarks = on
    invalidate()
  }

  /** Lights the note to play and the bar it is in; [NONE] lights nothing. */
  fun at(note: Int, bar: Int, caption: String) {
    at(note, bar, caption, false)
  }

  /**
   * Moves the active play position to [note] in [bar]. When look-ahead is on and [note] is valid,
   * [maskActive] dims/masks the active notehead while cueing the upcoming note (`note + 1`).
   */
  fun at(note: Int, bar: Int, caption: String, maskActive: Boolean) {
    this.note = note
    this.bar = bar
    this.caption = caption
    if (!lookAhead || note == NONE) {
      masked = NONE
      cued = NONE
    } else {
      masked = if (maskActive) note else NONE
      val total = melody?.notes?.size ?: 0
      cued = if (note + 1 in 0 until total) note + 1 else NONE
    }
    invalidate()
  }

  /** Subtly cues [upcoming] ahead of onset (for example on the final count-in beat before beat 0). */
  fun cueAhead(upcoming: Int) {
    val total = melody?.notes?.size ?: 0
    val next = if (lookAhead && upcoming in 0 until total) upcoming else NONE
    if (cued == next) return
    cued = next
    invalidate()
  }

  /** Masks or unmasks the currently active notehead when look-ahead is active. */
  fun setMasked(mask: Boolean) {
    val next = if (lookAhead && mask && note != NONE) note else NONE
    if (masked == next) return
    masked = next
    invalidate()
  }

  @JvmOverloads
  fun mark(note: Int, state: Int, timing: Int = TIMING_NONE) {
    if (note !in marks.indices) return
    val dir = if (state == OFF) timing else TIMING_NONE
    if (marks[note] == state && timings[note] == dir) return
    marks[note] = state
    timings[note] = dir
    invalidate()
  }

  fun markOf(note: Int): Int = marks.getOrElse(note) { UNPLAYED }
  fun timingOf(note: Int): Int = timings.getOrElse(note) { TIMING_NONE }
  internal fun glyphOf(note: Int): NotationMarkers.Glyph =
    NotationMarkers.glyphFor(markOf(note) == GOOD, markOf(note) == OFF, timingOf(note))
  val litNote: Int get() = note
  val litBar: Int get() = bar
  val shownCaption: String get() = caption
  val isLookAhead: Boolean get() = lookAhead
  val maskedNote: Int get() = masked
  val cueNote: Int get() = cued
  val hasStaffLandmarks: Boolean get() = landmarks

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
    val anchorLine = Staff.landmarkLine(Staff.Clef.TREBLE)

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

      for (l in 0..4) {
        val isAnchor = landmarks && l == anchorLine
        stroke.color = if (isAnchor) landmark else faint
        stroke.strokeWidth = if (isAnchor) thin * 1.75f else thin
        c.drawLine(gap * 0.4f, bottom - l * gap, end, bottom - l * gap, stroke)
      }
      if (landmarks) {
        // Short solid Middle C reference cue under the clef so the symmetric landmark is always visible.
        stroke.color = landmark
        stroke.strokeWidth = thin * 1.75f
        val midCY = bottom - Staff.middleCStep(Staff.Clef.TREBLE) * gap / 2f
        c.drawLine(gap * 1.2f, midCY, gap * 2.8f, midCY, stroke)
      }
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
        val isMasked = i == masked && marks[i] == UNPLAYED
        val isCued = i == cued && marks[i] == UNPLAYED
        if (isCued) {
          fill.color = Ui.withAlpha(lit, 0x22)
          val halfW = min(slot * 0.40f, gap * 1.35f)
          c.drawRoundRect(x - halfW, bottom - gap * 6.4f, x + halfW, bottom + gap * 1.45f, gap * 0.4f, gap * 0.4f, fill)
        }
        val colour = when {
          marks[i] == GOOD -> good
          marks[i] == OFF -> off
          isMasked -> Ui.withAlpha(faint, 0x38)
          isCued -> lit
          i == note -> lit
          else -> ink
        }
        for (ledger in Staff.ledgers(step)) {
          val isMidC = landmarks && !isMasked && Staff.isMiddleCLedger(Staff.Clef.TREBLE, ledger)
          stroke.color = if (isMidC) landmark else colour
          stroke.strokeWidth = if (isMidC) thin * 1.75f else thin
          c.drawLine(x - gap * 1.05f, bottom - ledger * gap / 2f, x + gap * 1.05f, bottom - ledger * gap / 2f, stroke)
        }
        // Stems go up from notes below the middle line and down from those on or above it.
        stroke.color = colour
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
        if (isMasked) {
          // Soft veil over the active notehead once its beat arrives so the eyes stay ahead.
          fill.color = Ui.withAlpha(faint, 0x26)
          c.drawRoundRect(x - gap * 0.95f, y - gap * 0.72f, x + gap * 0.95f, y + gap * 0.72f, gap * 0.35f, gap * 0.35f, fill)
        }
        text.color = when {
          isMasked -> Ui.withAlpha(faint, 0x38)
          isCued || i == note -> lit
          else -> faint
        }
        text.textSize = gap * 1.5f
        c.drawText(n.finger.toString(), x, bottom - gap * 5.6f, text)
        val glyph = NotationMarkers.glyphFor(marks[i] == GOOD, marks[i] == OFF, timings[i])
        if (glyph != NotationMarkers.Glyph.NONE) {
          NotationMarkers.draw(c, glyph, x, bottom + gap * 1.95f, gap * 0.50f, colour, stroke)
        } else if (i == note) {
          fill.color = if (isMasked) Ui.withAlpha(lit, 0x55) else lit
          c.drawRoundRect(x - gap * 0.8f, bottom + gap * 1.7f, x + gap * 0.8f, bottom + gap * 2.0f, gap * 0.15f, gap * 0.15f, fill)
        } else if (isCued) {
          // Forward eye-hand span cue under the upcoming note.
          stroke.color = lit
          stroke.strokeWidth = thin * 1.4f
          val cy = bottom + gap * 1.85f
          c.drawLine(x - gap * 0.75f, cy, x + gap * 0.55f, cy, stroke)
          c.drawLine(x + gap * 0.2f, cy - gap * 0.32f, x + gap * 0.62f, cy, stroke)
          c.drawLine(x + gap * 0.2f, cy + gap * 0.32f, x + gap * 0.62f, cy, stroke)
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
