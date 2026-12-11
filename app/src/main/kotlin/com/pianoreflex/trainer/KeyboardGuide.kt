package com.pianoreflex.trainer

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.tan

/** One key captured on the physical keyboard, in perception-space metres. */
internal data class GuidePoint(val midi: Int, val tip: Vector3)

/**
 * The measured line along the fronts of the white keys, and optionally the front-to-back plane tilt
 * locked by a third black-key measurement. Pointers to keys stay between the two played Cs; a key
 * that has been played is marked a little way past them too, where the line carries on.
 */
internal class KeyboardSpan private constructor(
  private val low: GuidePoint,
  private val high: GuidePoint,
  cardAt: Float?,
  val pitchDeg: Float = 0f,
  val calibratedPoints: Int = 2,
) {
  val first = low.midi / 12 * 7
  val last = high.midi / 12 * 7

  private val across = high.tip - low.tip
  private val width = hypot(across.x, across.z)
  private val level = level(across)
  /** Plane orientation of the keyboard surface: horizontal level plus any measured front-to-back tilt. */
  val plane: Quaternion = if (pitchDeg == 0f) level else plane(across, pitchDeg)
  /** Upward normal to the keyboard surface. */
  val surfaceUp: Vector3 = if (pitchDeg == 0f) Vector3.Up else plane * Vector3.Up
  // Away from the seated pianist, perpendicular to the line between the two Cs, following any measured plane pitch.
  private val back: Vector3 = if (pitchDeg == 0f) Vector3(across.z / width, 0f, -across.x / width) else plane * Vector3.Forward
  val standBack: Vector3 get() = back
  /** Leant back to face the player, as far as [PanelLean] has it now. */
  private val tilt get() = facing(across)
  /** The symbols above a played key keep the lean they were drawn for, wherever the head is. */
  private val strikeTilt = facingAt(across, LEAN)

  /** How the measured keys compare in size with the full-sized ones the key lights are drawn for. */
  val keyScale = width / (last - first) / FULL_SIZE_PITCH

  private fun keyAt(white: Float) = low.tip + across * ((white - first) / (last - first))

  fun markerAt(white: Int): Vector3 {
    require(white in first..last)
    return markerAbove(keyAt(white.toFloat()))
  }

  /** The white key the card floats above: half-way between the two Cs unless the playing is centred somewhere else. */
  val cardAt = cardAt ?: ((first + last) / 2f)

  val promptPose get() = Pose(keyAt(this.cardAt) + back * .115f + Vector3.Up * .074f, tilt)

  /**
   * Where the trainer's console stands on a measured keyboard: over the back of the piano above the middle
   * of the keys that were lined up, as a music stand is, and facing the player. It is beyond the card with
   * the note to play and above it, and where the songs go round their hub once Songs is opened.
   */
  val standPose get() = Pose(keyAt((first + last) / 2f) + back * STAND_BACK + Vector3.Up * STAND_UP, tilt)

  /** Where the two Cs are, lowest first. */
  val ends get() = low to high

  /** Where this guide takes a white key to be, on the line through its two Cs, however far along. */
  fun at(white: Int): Vector3 = keyAt(white.toFloat())

  /**
   * Whether a played key can be marked. The keys carry on in the same line past the two Cs, but any
   * error in the two fingertips that measured it grows with the distance: so as far again as the Cs
   * are apart, and no further.
   */
  fun reaches(midi: Int): Boolean {
    val beyond = high.midi - low.midi
    return midi in 0..127 && midi in low.midi - beyond..high.midi + beyond
  }

  /**
   * Where a key meets the measured line. A black key lies between its two white neighbours, though not
   * over the crack between them: C sharp and F sharp are to the left of theirs, E flat and B flat to
   * the right, by as much as 3.4 mm on a full-sized keyboard. See [KeyShape].
   */
  private fun onLine(midi: Int): Vector3 = keyAt(Math.floorDiv(midi, 12) * 7 + KeyShape.PIANO.front(Math.floorMod(midi, 12)))

  /**
   * Where the symbol for a played key stands: up the key past the hand that played it, towards its far
   * end, a little above it and leant back to face the player. At the fingertip it was under the hand.
   * The symbol of a black key is further up still and higher, where a black key is.
   */
  fun strikePose(midi: Int): Pose? {
    if (!reaches(midi)) return null
    val white = StudioKeys.whiteIndex(midi) >= 0
    return Pose(onLine(midi) + back * (if (white) STRIKE_BACK else STRIKE_BACK_BLACK) + surfaceUp * (if (white) STRIKE_UP else STRIKE_UP_BLACK), strikeTilt)
  }

  /**
   * Where the light for a played key lies: flush on the measured keyboard plane, just above the fingertips
   * that measured it. The models for black keys carry their own step back and up, see [KeyLight].
   */
  fun lightPose(midi: Int): Pose? = if (reaches(midi)) Pose(onLine(midi) + surfaceUp * LIGHT_UP, plane) else null

  /**
   * How far along the keyboard a point is from a key, in white keys, to the right being positive.
   * The point is in the tracker's space, as the two Cs were; its height and depth are left out.
   */
  fun keysFrom(midi: Int, x: Float, z: Float): Float {
    val key = onLine(midi)
    return ((x - key.x) * across.x + (z - key.z) * across.z) / width / (width / (last - first))
  }

  /**
   * How far above a white key a point is, and how far behind where the key is played, both in white
   * keys. The two Cs were measured on fingertips holding their keys down, so this is the height of a
   * key that is down and the depth such a fingertip plays at: what [KeyboardLearner.Line.from] says
   * of keys found from the playing.
   */
  fun aside(white: Int, tip: Vector3): FloatArray {
    val pitch = width / (last - first)
    val d = tip - keyAt(white.toFloat())
    val along = (d.x * across.x + d.z * across.z) / width
    return floatArrayOf((d.y - along * across.y / width) / pitch, (d.x * across.z - d.z * across.x) / width / pitch)
  }

  fun needsOtherOctave(white: Int, direction: Int): Boolean {
    val other = white - 7 * direction
    return white in first..last && white + 4 * direction !in first..last &&
      other in first..last && other + 4 * direction in first..last
  }

  companion object {
    /** Leant back to face a seated player looking down, for something that runs left to right along [across]. */
    fun facing(across: Vector3): Quaternion = facingAt(across, PanelLean.degrees)

    fun facingAt(across: Vector3, lean: Float): Quaternion =
      Quaternion.fromEulerAngles(-lean, Math.toDegrees(atan2(-across.z, across.x).toDouble()).toFloat(), 0f)

    /**
     * The same lean for a panel the player has put somewhere by hand. The device leaves what it moves
     * standing upright, which is right for something across a room and wrong for something read from
     * above, bent over a piano: it keeps the way it was turned and is leant back again.
     */
    fun leaning(turned: Quaternion): Quaternion {
      val out = turned * Vector3(0f, 0f, 1f)
      if (hypot(out.x, out.z) < .2f) return turned
      return Quaternion.fromEulerAngles(-PanelLean.degrees, Math.toDegrees(atan2(out.x, out.z).toDouble()).toFloat(), 0f)
    }

    /**
     * Degrees a panel at the piano leans back from upright, until it is known where the player's head is:
     * the player is over the keys, looking down at it. See [PanelLean].
     */
    const val LEAN = 45f

    /** Lying flat, for something that runs left to right along [across] with its far end away from the player. */
    fun level(across: Vector3): Quaternion =
      Quaternion.fromEulerAngles(0f, Math.toDegrees(atan2(-across.z, across.x).toDouble()).toFloat(), 0f)

    /** Lying on the keyboard surface along [across], pitched upward toward the back of the keys by [pitchDeg]. */
    fun plane(across: Vector3, pitchDeg: Float): Quaternion =
      Quaternion.fromEulerAngles(pitchDeg, Math.toDegrees(atan2(-across.z, across.x).toDouble()).toFloat(), 0f)

    /** Where one white key's marker goes before the keyboard has been measured. */
    fun markerAbove(tip: Vector3): Vector3 = tip + Vector3.Up * MARKER_UP

    /**
     * Where to float a card for a finger resting on a key, before the keyboard has been measured:
     * past the fingertip and above it, facing back along the finger.
     */
    fun cardFor(tip: Vector3, wrist: Vector3?): Pose {
      var x = 0f
      var z = -1f
      if (wrist != null && wrist.x.isFinite() && wrist.z.isFinite()) {
        val dx = tip.x - wrist.x
        val dz = tip.z - wrist.z
        val length = hypot(dx, dz)
        if (length > .03f) { x = dx / length; z = dz / length }
      }
      return Pose(tip + Vector3(x, 0f, z) * .075f + Vector3.Up * .085f, facing(Vector3(-z, 0f, x)))
    }

    private const val MARKER_UP = .018f
    /** The measuring fingertips are tracked a few millimetres inside the finger, with the key held down. */
    private const val LIGHT_UP = .005f
    /** Metres from one white key to the next on a full-sized keyboard: tools/make_strike_effects.py draws the lights for this. */
    const val FULL_SIZE_PITCH = .0235f
    const val STRIKE_BACK = .088f
    const val STRIKE_UP = .022f
    const val STRIKE_BACK_BLACK = .108f
    const val STRIKE_UP_BLACK = .034f
    const val STAND_BACK = .220f
    const val STAND_UP = .115f
    /** Expected depth behind the white-key front calibration line where the front tip of a black key sits (full size). */
    const val BLACK_FRONT_DEPTH = .048f
    /** Expected vertical step from depressed white keys up to a depressed black key on a level keyboard. */
    const val BLACK_STEP_UP = .012f
    /** Maximum front-to-back depth shift applied from the third black-key point, in full-size metres. */
    const val MAX_DEPTH_SHIFT = .035f
    /** Maximum lateral centering shift applied from the third black-key point, in full-size metres. */
    const val MAX_ALONG_SHIFT = .008f
    /** Ignore vertical noise up to this margin (full-size metres) before tilting the keyboard plane. */
    const val PITCH_DEADZONE = .005f
    /** Maximum front-to-back keyboard plane pitch in degrees. */
    const val MAX_PITCH_DEG = 6f

    fun measure(low: GuidePoint, high: GuidePoint, cardAt: Float? = null, pitchDeg: Float = 0f): KeyboardSpan? {
      if (low.midi !in 0..127 || high.midi !in 0..127 || high.midi - low.midi !in 1..24 ||
          low.midi % 12 != 0 || high.midi % 12 != 0) return null
      val delta = high.tip - low.tip
      val steps = (high.midi - low.midi) / 12 * 7
      val length = hypot(delta.x, delta.z)
      // Covers mini and full-sized keys. Reject a stale fingertip, a tracking jump or hands at different heights.
      if (length / steps !in .014f.. .031f || !delta.y.isFinite() || abs(delta.y) > .012f + length * .12f) return null
      val safePitch = if (pitchDeg.isFinite()) pitchDeg.coerceIn(-MAX_PITCH_DEG, MAX_PITCH_DEG) else 0f
      return KeyboardSpan(low, high, cardAt?.takeIf { it.isFinite() }, safePitch, 2)
    }

    /**
     * Three-point calibration: anchors the two measured Cs against the front tip of a black key between them.
     * Cancels front/back white-key touch offset (preventing overlays from jutting out in front or lagging behind),
     * refines lateral alignment across all three points, and captures gentle keyboard plane tilt while ignoring
     * small single-point height jitter via a deadzone.
     */
    fun measure(low: GuidePoint, high: GuidePoint, black: GuidePoint, cardAt: Float? = null): KeyboardSpan? {
      val base = measure(low, high, cardAt) ?: return null
      if (black.midi !in (low.midi + 1) until high.midi || !KeyShape.isBlack(black.midi - low.midi)) return null
      if (!black.tip.x.isFinite() || !black.tip.y.isFinite() || !black.tip.z.isFinite()) return null
      val scale = base.keyScale
      val across = high.tip - low.tip
      val width = hypot(across.x, across.z)
      val rightUnit = Vector3(across.x / width, 0f, across.z / width)
      val backUnit = Vector3(across.z / width, 0f, -across.x / width)
      val blackWhite = Math.floorDiv(black.midi, 12) * 7 + KeyShape.PIANO.tail(Math.floorMod(black.midi, 12))
      val expectedOnLine = low.tip + across * ((blackWhite - base.first) / (base.last - base.first))
      val d = black.tip - expectedOnLine
      val alongErr = d.x * rightUnit.x + d.z * rightUnit.z
      val depth = d.x * backUnit.x + d.z * backUnit.z
      val rise = d.y
      if (depth !in (.018f * scale)..(.115f * scale)) return null
      if (abs(alongErr) > .020f * scale) return null
      if (rise !in (-.015f * scale)..(.045f * scale)) return null
      val depthShift = (depth - BLACK_FRONT_DEPTH * scale).coerceIn(-MAX_DEPTH_SHIFT * scale, MAX_DEPTH_SHIFT * scale)
      val alongShift = (alongErr / 3f).coerceIn(-MAX_ALONG_SHIFT * scale, MAX_ALONG_SHIFT * scale)
      val extraY = rise - BLACK_STEP_UP * scale
      val deadzone = PITCH_DEADZONE * scale
      val pitchDeg = if (abs(extraY) <= deadzone) 0f else {
        val effectiveY = sign(extraY) * (abs(extraY) - deadzone)
        Math.toDegrees(atan2(effectiveY.toDouble(), depth.toDouble())).toFloat().coerceIn(-MAX_PITCH_DEG, MAX_PITCH_DEG)
      }
      val yShift = if (pitchDeg == 0f) 0f else depthShift * tan(Math.toRadians(pitchDeg.toDouble())).toFloat()
      val shift = rightUnit * alongShift + backUnit * depthShift + Vector3(0f, yShift, 0f)
      return KeyboardSpan(
        GuidePoint(low.midi, low.tip + shift),
        GuidePoint(high.midi, high.tip + shift),
        cardAt?.takeIf { it.isFinite() },
        pitchDeg,
        3,
      )
    }
  }
}

/** The same white-key numbering as MIDI input to the round, starting at MIDI 0 = white key 0. */
internal sealed class GuideCue {
  object Endpoints : GuideCue()
  object Clear : GuideCue()
  data class Single(val white: Int) : GuideCue()
  data class Note(val degree: Int, val roomForRun: Int, val alreadyPlayed: Int) : GuideCue()

  fun keys(span: KeyboardSpan): List<Int> = when (this) {
    Endpoints -> listOf(span.first, span.last)
    Clear -> emptyList()
    is Single -> listOf(white).filter { it in span.first..span.last }
    is Note -> (span.first..span.last).filter {
      it % 7 == degree && it != alreadyPlayed && it + roomForRun in span.first..span.last
    }
  }
}

/** Reject motion and missing or stale tracking during a MIDI calibration press. */
internal class IndexHold(private val pressedAt: Long) {
  private val samples = mutableListOf<Vector3>()
  private var valid = true

  fun sample(tip: Vector3?, observedAt: Long) {
    if (tip == null || observedAt < pressedAt - 80 || !tip.x.isFinite() || !tip.y.isFinite() || !tip.z.isFinite()) {
      valid = false
    } else {
      samples.add(tip)
    }
  }

  /**
   * Where the fingertip was held: the middle of where it was seen, leaving out the sample or two furthest
   * from the rest. The tracker now and then puts a fingertip somewhere else for a single frame, and one
   * such frame is no reason to have the player hold the key again; a finger that was moving is.
   */
  fun center(): Vector3? {
    if (!valid || samples.size < 4) return null
    fun middle(of: (Vector3) -> Float) = samples.map(of).sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
    val median = Vector3(middle { it.x }, middle { it.y }, middle { it.z })
    val kept = samples.sortedBy { (it - median).length }.dropLast(if (samples.size >= 8) 2 else if (samples.size >= 5) 1 else 0)
    if (kept.any { a -> kept.any { b -> (a - b).length > STILL } }) return null
    return kept.reduce { a, b -> a + b } / kept.size.toFloat()
  }

  private companion object {
    /** Samples of a fingertip held still are no further apart than this. */
    const val STILL = .008f
  }
}
