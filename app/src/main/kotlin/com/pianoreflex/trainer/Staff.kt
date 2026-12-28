package com.pianoreflex.trainer

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withRotation

/**
 * Where a white key sits on a staff. Places are counted in steps, one for each line or space, from
 * the bottom line of the staff upward: 0, 2, 4, 6 and 8 are the five lines and the odd numbers the
 * spaces between. Middle C (MIDI 60) is one ledger line below the treble staff and one above the bass.
 */
object Staff {
  enum class Clef(val bottomLine: Int) {
    /** Lines E4 G4 B4 D5 F5. */
    TREBLE(64),
    /** Lines G2 B2 D3 F3 A3. */
    BASS(43),
    /** The two braced together: a note from middle C up is written on the treble staff, a lower one on the bass. */
    GRAND(64)
  }

  /** The treble notes the single-note drill asks for: middle C up to the A one ledger line above. */
  const val TREBLE_LOW = 60
  const val TREBLE_HIGH = 81

  /** The bass notes the single-note drill asks for: the G on the bottom line up to middle C, or from the C two ledger lines below when reaching down. */
  const val BASS_LOW = 43
  const val BASS_HIGH = 60
  const val BASS_LOWEST = 36

  /** Symmetric staff landmark MIDI pitches: Middle C, Treble G4, and Bass F3. */
  const val MIDDLE_C = 60
  const val TREBLE_LANDMARK_MIDI = 67
  const val BASS_LANDMARK_MIDI = 53
  /** Solid bright gold accent for landmarks on additive XR lenses (no gradients or soft shading). */
  const val LANDMARK_COLOR_XR = 0xFFFFD166.toInt()

  private val WHITE = intArrayOf(0, -1, 1, -1, 2, 3, -1, 4, -1, 5, -1, 6)

  @JvmStatic fun isWhite(midi: Int) = WHITE[Math.floorMod(midi, 12)] >= 0

  /** White keys counted from far below the keyboard, so that neighbouring white keys differ by one. */
  private fun whiteNumber(midi: Int) = Math.floorDiv(midi, 12) * 7 + WHITE[Math.floorMod(midi, 12)]

  /** The single staff a note is written on: the clef itself, or for the braced pair the one the note belongs to. */
  @JvmStatic fun staffOf(clef: Clef, midi: Int) = if (clef != Clef.GRAND) clef else if (midi >= 60) Clef.TREBLE else Clef.BASS

  /** Steps above the bottom line of [clef], which must be a single staff. Negative is below it. Black keys have no place of their own. */
  @JvmStatic fun step(clef: Clef, midi: Int): Int {
    require(isWhite(midi)) { "only white keys have a place of their own: $midi" }
    return whiteNumber(midi) - whiteNumber(clef.bottomLine)
  }

  @JvmStatic fun onLine(step: Int) = Math.floorMod(step, 2) == 0

  /** The steps at which short ledger lines are drawn for a note at [step]: none inside the staff. */
  @JvmStatic fun ledgers(step: Int): IntArray = when {
    step <= -2 -> IntArray(-step / 2) { -2 - 2 * it }
    step >= 10 -> IntArray((step - 8) / 2) { 10 + 2 * it }
    else -> IntArray(0)
  }

  /** The white keys from [low] to [high], both included. */
  @JvmStatic fun whites(low: Int, high: Int): IntArray = (low..high).filter { isWhite(it) }.toIntArray()

  /** Every key from [low] to [high] that is [semitone] above a C: the places one letter has in that stretch. */
  @JvmStatic fun places(low: Int, high: Int, semitone: Int): IntArray = (low..high).filter { Math.floorMod(it, 12) == semitone }.toIntArray()

  /** The letter of a white key, C to B. */
  @JvmStatic fun letter(midi: Int): String = StatsStore.WHITE_NOTES[WHITE[Math.floorMod(midi, 12)]]

  /** A key as it is named in the log: C4 is middle C. */
  @JvmStatic fun name(midi: Int): String = letter(midi) + (Math.floorDiv(midi, 12) - 1)

  /**
   * The staff line index (0..4 from bottom) anchored by [staff]'s clef:
   * line 1 (G4) on treble, line 3 (F3) on bass.
   */
  @JvmStatic fun landmarkLine(staff: Clef): Int = when (staff) {
    Clef.BASS -> 3
    Clef.TREBLE, Clef.GRAND -> 1
  }

  /** Step (0, 2, 4, 6, 8) of [staff]'s clef anchor line: step 2 (G4) on treble, step 6 (F3) on bass. */
  @JvmStatic fun landmarkStep(staff: Clef): Int = landmarkLine(staff) * 2

  /** Step of Middle C (MIDI 60) on [staff]: -2 below treble, 10 above bass. */
  @JvmStatic fun middleCStep(staff: Clef): Int = step(if (staff == Clef.GRAND) Clef.TREBLE else staff, MIDDLE_C)

  /** True when [ledgerStep] on [staff] is the Middle C ledger line. */
  @JvmStatic fun isMiddleCLedger(staff: Clef, ledgerStep: Int): Boolean = ledgerStep == middleCStep(staff)

  /** All symmetric landmark MIDI pitches associated with [clef]. */
  @JvmStatic fun landmarkMidis(clef: Clef): IntArray = when (clef) {
    Clef.TREBLE -> intArrayOf(MIDDLE_C, TREBLE_LANDMARK_MIDI)
    Clef.BASS -> intArrayOf(BASS_LANDMARK_MIDI, MIDDLE_C)
    Clef.GRAND -> intArrayOf(BASS_LANDMARK_MIDI, MIDDLE_C, TREBLE_LANDMARK_MIDI)
  }

  /**
   * Horizontal [startX, endX] span for the short Middle C landmark reference ledger cue placed
   * between the clef sign and the notehead column so it never collides with either.
   */
  @JvmStatic fun middleCReferenceSpan(cx: Float, width: Float): FloatArray {
    val left = cx - width / 2f
    return floatArrayOf(left + width * 0.30f, left + width * 0.46f)
  }

  // Made when first drawn with, so that the places above can be worked out where there is no screen.
  private val ink by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }
  private val path by lazy { Path() }
  private val oval by lazy { RectF() }

  /**
   * Draws a staff with [notes] on it, stacked at one place along it. It is drawn for lenses that add
   * light: solid bright lines and solid noteheads, no shading.
   *
   * @param cx the middle of the staff, left to right.
   * @param middleY the middle line of the staff, or for the braced pair the place of middle C between the two.
   * @param gap the distance between two lines.
   * @param width the length of the lines.
   * @param landmarks when true, emphasizes Treble G4, Bass F3, and Middle C ledger anchors with solid lines.
   * @param landmarkColor solid high-contrast colour for landmark lines.
   * @param headSize how large the noteheads are drawn, where 1 is their proper size: for one that is just landing.
   */
  @JvmStatic
  @JvmOverloads
  fun draw(
    c: Canvas,
    clef: Clef,
    notes: IntArray,
    cx: Float,
    middleY: Float,
    gap: Float,
    width: Float,
    lineColor: Int,
    noteColor: Int,
    landmarks: Boolean = false,
    landmarkColor: Int = LANDMARK_COLOR_XR,
    headSize: Float = 1f,
    anchorLabels: Boolean = false,
  ) {
    val left = cx - width / 2f
    val staves = if (clef == Clef.GRAND) listOf(Clef.TREBLE, Clef.BASS) else listOf(clef)
    // Middle C is two steps below the treble staff and two above the bass, so braced they sit three lines' room apart.
    fun bottomY(staff: Clef) = when {
      clef != Clef.GRAND -> middleY + 2f * gap
      staff == Clef.TREBLE -> middleY - gap
      else -> middleY + 5f * gap
    }
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.BUTT
    val baseStroke = gap * .16f
    val landmarkStroke = gap * .28f
    for (staff in staves) {
      val bottom = bottomY(staff)
      val anchorLine = landmarkLine(staff)
      for (line in 0..4) {
        val isLandmark = landmarks && line == anchorLine
        ink.strokeWidth = if (isLandmark) landmarkStroke else baseStroke
        ink.color = if (isLandmark) landmarkColor else lineColor
        c.drawLine(left, bottom - line * gap, left + width, bottom - line * gap, ink)
      }
      clef(c, staff, left + gap * 1.5f, bottom, gap, lineColor)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = baseStroke
      ink.color = lineColor
    }
    if (clef == Clef.GRAND) {
      ink.strokeWidth = gap * .36f
      ink.color = lineColor
      c.drawLine(left, bottomY(Clef.TREBLE) - 4f * gap, left, bottomY(Clef.BASS), ink)
    }
    val noteX = cx + width * .14f
    var drewMiddleCLedger = false
    for (i in notes.indices) {
      val midi = notes[i]
      if (!isWhite(midi)) continue
      val staff = staffOf(clef, midi)
      val at = step(staff, midi)
      val bottom = bottomY(staff)
      // When two notes sit a second apart (one step), shift the upper notehead right so the pair stays readable.
      var shifted = false
      for (j in notes.indices) {
        val other = notes[j]
        if (other < midi && isWhite(other) && staffOf(clef, other) == staff && step(staff, other) == at - 1) {
          shifted = true
          break
        }
      }
      val x = if (shifted) noteX + gap * 1.18f else noteX
      ink.style = Paint.Style.STROKE
      for (ledger in ledgers(at)) {
        val isMidC = landmarks && isMiddleCLedger(staff, ledger)
        if (isMidC) drewMiddleCLedger = true
        ink.strokeWidth = if (isMidC) landmarkStroke else baseStroke
        ink.color = if (isMidC) landmarkColor else lineColor
        c.drawLine(x - gap * 1.15f, bottom - ledger * gap / 2f, x + gap * 1.15f, bottom - ledger * gap / 2f, ink)
      }
      val y = bottom - at * gap / 2f
      ink.style = Paint.Style.FILL
      ink.color = noteColor
      c.withRotation(-20f, x, y) {
        val head = gap * headSize
        oval.set(x - head * .68f, y - head * .47f, x + head * .68f, y + head * .47f)
        drawOval(oval, ink)
      }
    }
    if (landmarks && !drewMiddleCLedger) {
      // Short solid Middle C ledger reference cue beside the clef so the symmetric anchor is always visible.
      val refStaff = if (clef == Clef.BASS) Clef.BASS else Clef.TREBLE
      val midCY = bottomY(refStaff) - middleCStep(refStaff) * gap / 2f
      val span = middleCReferenceSpan(cx, width)
      ink.style = Paint.Style.STROKE
      ink.strokeCap = Paint.Cap.BUTT
      ink.strokeWidth = landmarkStroke
      ink.color = landmarkColor
      c.drawLine(span[0], midCY, span[1], midCY, ink)
    }
    if (landmarks && anchorLabels && clef != Clef.GRAND) {
      // Subtle solid-gold clef-side anchor tags (G/C on treble, F/C on bass) while learning Stages 1-2.
      val bottom = bottomY(clef)
      val anchorY = bottom - landmarkLine(clef) * gap
      val midCY = bottom - middleCStep(clef) * gap / 2f
      val tagX = left + width * 0.34f
      val prevSize = ink.textSize
      val prevAlign = ink.textAlign
      val prevFace = ink.typeface
      ink.style = Paint.Style.FILL
      ink.color = landmarkColor
      ink.textAlign = Paint.Align.CENTER
      ink.typeface = android.graphics.Typeface.DEFAULT_BOLD
      ink.textSize = gap * 0.92f
      val dy = -(ink.ascent() + ink.descent()) / 2f
      c.drawText(if (clef == Clef.BASS) "F" else "G", tagX, anchorY - gap * 0.55f + dy, ink)
      val cTagX = middleCReferenceSpan(cx, width)[0] - gap * 0.55f
      c.drawText("C", cTagX, midCY + dy, ink)
      ink.textSize = prevSize
      ink.textAlign = prevAlign
      ink.typeface = prevFace
    }
    ink.style = Paint.Style.FILL
  }

  /** The clef sign alone, for a view that draws its own staff: [bottom] is the bottom line and [gap] the distance between lines. */
  @JvmStatic fun sign(c: Canvas, staff: Clef, x: Float, bottom: Float, gap: Float, color: Int) {
    clef(c, staff, x, bottom, gap, color)
    ink.style = Paint.Style.FILL
  }

  /** A plain sign for each clef, drawn in strokes so that it does not depend on a music font being on the device. */
  private fun clef(c: Canvas, staff: Clef, x: Float, bottom: Float, gap: Float, color: Int) {
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeJoin = Paint.Join.ROUND
    ink.strokeWidth = gap * .2f
    ink.color = color
    path.rewind()
    if (staff == Clef.TREBLE) {
      // The curl sits round the second line from the bottom, which is G.
      val g = bottom - gap
      path.moveTo(x, g)
      path.cubicTo(x - gap * .55f, g - gap * .1f, x - gap * .5f, g + gap * .75f, x + gap * .1f, g + gap * .75f)
      path.cubicTo(x + gap * .95f, g + gap * .75f, x + gap * 1.0f, g - gap * .7f, x + gap * .05f, g - gap * .8f)
      path.cubicTo(x - gap * 1.1f, g - gap * .9f, x - gap * 1.25f, g + gap * .9f, x - gap * .2f, g + gap * 1.3f)
      path.cubicTo(x - gap * 1.2f, g + gap * .6f, x - gap * .9f, g - gap * 1.2f, x + gap * .1f, g - gap * 2.3f)
      path.cubicTo(x + gap * .9f, g - gap * 3.3f, x + gap * .45f, g - gap * 4.6f, x - gap * .1f, g - gap * 4.2f)
      path.cubicTo(x - gap * .5f, g - gap * 3.8f, x - gap * .2f, g - gap * 1.5f, x + gap * .25f, g + gap * 1.9f)
      path.cubicTo(x + gap * .35f, g + gap * 2.7f, x - gap * .45f, g + gap * 2.8f, x - gap * .6f, g + gap * 2.2f)
      c.drawPath(path, ink)
    } else {
      // The head sits on the second line from the top, which is F, with a dot either side of it.
      val f = bottom - 3f * gap
      path.moveTo(x - gap * .7f, f + gap * .1f)
      path.cubicTo(x - gap * .8f, f - gap * 1.2f, x + gap * .9f, f - gap * 1.3f, x + gap * .8f, f + gap * .1f)
      path.cubicTo(x + gap * .7f, f + gap * 1.4f, x - gap * .1f, f + gap * 2.2f, x - gap * .9f, f + gap * 2.7f)
      // A heavier stroke than the treble sign's: it is a smaller shape, and on lenses that add light a thin one fades.
      ink.strokeWidth = gap * .36f
      c.drawPath(path, ink)
      ink.style = Paint.Style.FILL
      c.drawCircle(x - gap * .6f, f, gap * .34f, ink)
      c.drawCircle(x + gap * 1.5f, f - gap * .5f, gap * .21f, ink)
      c.drawCircle(x + gap * 1.5f, f + gap * .5f, gap * .21f, ink)
    }
    ink.strokeCap = Paint.Cap.BUTT
  }
}
