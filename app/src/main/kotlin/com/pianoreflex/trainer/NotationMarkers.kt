package com.pianoreflex.trainer

import android.graphics.Canvas
import android.graphics.Paint

/**
 * Shared non-colour geometric feedback markers for [RhythmView], [MelodyView], and [ScaleView]
 * so judged results never rely on hue alone (WCAG 1.4.1) and stay legible in grayscale:
 *
 * - Good / in time: checkmark (`✓`)
 * - Early (off time before beat): left-pointing chevron (`<`)
 * - Late (off time after beat): right-pointing chevron (`>`)
 * - Wrong / generic off: cross (`×`)
 */
internal object NotationMarkers {
  const val TIMING_NONE = 0
  const val TIMING_EARLY = -1
  const val TIMING_LATE = 1

  enum class Glyph { NONE, CHECK, EARLY, LATE, CROSS }

  /** Resolves which non-colour glyph represents a judged state and optional timing direction. */
  fun glyphFor(good: Boolean, off: Boolean, timing: Int = TIMING_NONE): Glyph = when {
    good -> Glyph.CHECK
    off && timing == TIMING_EARLY -> Glyph.EARLY
    off && timing == TIMING_LATE -> Glyph.LATE
    off -> Glyph.CROSS
    else -> Glyph.NONE
  }

  /** Draws [glyph] centred at ([cx], [cy]) with half-size [radius] using solid rounded strokes. */
  fun draw(c: Canvas, glyph: Glyph, cx: Float, cy: Float, radius: Float, color: Int, paint: Paint) {
    if (glyph == Glyph.NONE || radius <= 0f) return
    paint.style = Paint.Style.STROKE
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeJoin = Paint.Join.ROUND
    paint.color = color
    paint.strokeWidth = (radius * 0.38f).coerceAtLeast(2f)
    when (glyph) {
      Glyph.CHECK -> {
        c.drawLine(cx - radius * 0.85f, cy + radius * 0.05f, cx - radius * 0.18f, cy + radius * 0.72f, paint)
        c.drawLine(cx - radius * 0.18f, cy + radius * 0.72f, cx + radius * 0.90f, cy - radius * 0.68f, paint)
      }
      Glyph.EARLY -> {
        c.drawLine(cx + radius * 0.55f, cy - radius * 0.72f, cx - radius * 0.55f, cy, paint)
        c.drawLine(cx - radius * 0.55f, cy, cx + radius * 0.55f, cy + radius * 0.72f, paint)
      }
      Glyph.LATE -> {
        c.drawLine(cx - radius * 0.55f, cy - radius * 0.72f, cx + radius * 0.55f, cy, paint)
        c.drawLine(cx + radius * 0.55f, cy, cx - radius * 0.55f, cy + radius * 0.72f, paint)
      }
      Glyph.CROSS -> {
        c.drawLine(cx - radius * 0.68f, cy - radius * 0.68f, cx + radius * 0.68f, cy + radius * 0.68f, paint)
        c.drawLine(cx - radius * 0.68f, cy + radius * 0.68f, cx + radius * 0.68f, cy - radius * 0.68f, paint)
      }
      Glyph.NONE -> Unit
    }
  }
}
