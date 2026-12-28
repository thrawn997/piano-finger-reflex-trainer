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

  /** Where a hint or audition pointer stands above any key (white or black) between the two Cs. */
  fun markerAtMidi(midi: Int): Vector3 {
    val white = StudioKeys.whiteIndex(midi)
    if (white >= 0) return markerAt(white)
    require(midi in low.midi..high.midi)
    return onLine(midi) + back * (BLACK_FRONT_DEPTH * keyScale) + surfaceUp * (BLACK_STEP_UP * keyScale + MARKER_UP)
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

  /**
   * Two fingertips two octaves apart, each followed to a few millimetres, cannot say how wide a key is
   * to better than a few per cent, and 3% is a centimetre by the far end. Nothing real is that near
   * full size without being full size: compact and mini keys are a tenth and more smaller. So keys that
   * measure within [NEARLY_FULL] of full size are taken to be full size, about the middle of the two
   * Cs, which two fingertips do say well. Other keys are left as measured.
   */
  fun fullSized(): KeyboardSpan {
    if (keyScale == 1f || kotlin.math.abs(keyScale - 1f) > NEARLY_FULL) return this
    val half = Vector3(across.x / width, 0f, across.z / width) * ((last - first) * FULL_SIZE_PITCH / 2f)
    val rise = Vector3(0f, across.y / 2f, 0f)
    val middle = low.tip + across * .5f
    return KeyboardSpan(GuidePoint(low.midi, middle - half - rise), GuidePoint(high.midi, middle + half + rise), cardAt, pitchDeg, calibratedPoints)
  }

  /**
   * The same keys moved [along] metres along themselves, to the right being positive: where they are
   * drawn once the eye has said how far the picture sits from them. See [PictureCheck].
   */
  fun shifted(along: Float): KeyboardSpan {
    val by = Vector3(across.x / width, 0f, across.z / width) * along
    return KeyboardSpan(GuidePoint(low.midi, low.tip + by), GuidePoint(high.midi, high.tip + by), cardAt, pitchDeg, calibratedPoints)
  }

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
   * 3D pose in perception space for a spatialized audio cue anchored to [midi]. Notes outside the
   * aligned span clamp cleanly to the nearest endpoint; negative [midi] centres over the keyboard.
   */
  fun audioPose(midi: Int): Pose {
    val clamped = if (midi < 0) (low.midi + high.midi) / 2 else midi.coerceIn(low.midi, high.midi)
    val white = StudioKeys.whiteIndex(clamped) >= 0
    val depth = if (white) AUDIO_BACK else BLACK_FRONT_DEPTH * keyScale
    return Pose(onLine(clamped) + back * depth + surfaceUp * AUDIO_UP, plane)
  }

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
      level(across) * Quaternion.fromAxisAngle(Vector3.Right, pitchDeg)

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
    /** Keys measured within this of full size are full-sized keys measured a little wrong. See [fullSized]. */
    const val NEARLY_FULL = .035f
    const val STRIKE_BACK = .088f
    const val STRIKE_UP = .022f
    const val STRIKE_BACK_BLACK = .108f
    const val STRIKE_UP_BLACK = .034f
    /** Where a 3D point-source audio cue sits above the physical key surface, in metres. */
    const val AUDIO_BACK = .045f
    const val AUDIO_UP = .035f
    const val STAND_BACK = .245f
    const val STAND_UP = .205f
    /** Raw offset of a held black key from the 2-C line, in metres: along the keys, up, and back behind the line. */
    internal data class BlackOffset(val along: Float, val rise: Float, val depth: Float, val scale: Float)

    /**
     * Expected distance (full-size metres) behind the Z = 0 white-key calibration line where an index
     * fingertip pad rests when holding the front tip of a black key.
     *
     * Key-light models place Z = 0 at 8 mm behind the literal white-key front lip
     * (see `tools/make_strike_effects.py`). Across published keyboard
     * dimensions, the white front apron (lip to black-key base) and black-key top front edge (past
     * the front bevel) span:
     * - DIN 8995 acoustic piano standard (`Pianoteilung.svg`): 45 mm apron (~50 mm to top front edge)
     * - Fatar TP/8O 61-key semi-weighted (CAD RTEC.733.01): 45.2 mm apron, 54.1 mm top front edge
     * - Fatar TP/9S 61-key synth (CAD 94163200): 48.0 mm apron, 53.5 mm top front edge
     * - Roland GO:KEYS 3 61-key portable (950 x 286 mm spec): ~48.4 mm apron, ~53-55 mm top front edge
     * - Fatar TP/40GH 88-key graded hammer (CAD RTEC.733.01): 49.1 mm apron, 60.9 mm top front edge
     *
     * With an index fingertip pad resting ~6-8 mm onto the flat top past the front bevel, the tracked
     * tip lands ~57-67 mm behind the white lip, or 49-59 mm behind Z = 0; 54 mm is the midpoint.
     * No black-key fingertip recordings exist in the repository yet, so `RealPianoGuide` logs the raw
     * measured black-key offset on every 3-point attempt to refine this from device logs.
     */
    const val BLACK_FRONT_DEPTH = .054f
    /**
     * Soft depth deadzone (in physical metres, unscaled) around [BLACK_FRONT_DEPTH] before shifting
     * the two-C line front-to-back. Covers both the +-5 mm apron/bevel spread across keyboards
     * (49-59 mm) and single-fingertip XR depth noise (sigma = 8.1-8.9 mm in the recorded XREAL
     * sessions under `app/src/test/resources/`), so an already well-placed two-C alignment is not
     * degraded by replacing a two-point depth average with one noisy point, while larger white-key
     * front/back offsets are still pulled back onto the keys.
     */
    const val DEPTH_DEADZONE = .010f
    /**
     * Expected vertical step (full-size metres) from depressed white keys up to a depressed black key
     * on a level keyboard. Published resting step heights span 10.0 mm on synth/organ keybeds
     * (Doepfer specs and Fatar CAD drawings: TP/9S 58 vs 48 mm, TP/8O 70 vs 60 mm; ~10.5-11 mm
     * depressed since shorter black levers dip slightly less) to 12.0-12.7 mm on acoustic pianos and
     * hammer actions (standard regulation ~12.5 mm with ~10 mm white dip and ~9.5-10 mm black dip,
     * ~12-13 mm depressed); 11.5 mm is the midpoint of that 10-13 mm range.
     */
    const val BLACK_STEP_UP = .0115f
    /** Maximum front-to-back depth shift applied from the third black-key point, in full-size metres. */
    const val MAX_DEPTH_SHIFT = .035f
    /** Maximum lateral centering shift applied from the third black-key point, in full-size metres. */
    const val MAX_ALONG_SHIFT = .008f
    /**
     * Ignore vertical discrepancy up to this margin (in physical metres, unscaled) before tilting
     * the keyboard plane. In the recorded XREAL sessions (`hand-at-key-presses.csv` and
     * `finger-at-key-presses.csv`), single-fingertip height residuals have sigma = 5.2-5.9 mm (range
     * -9 to +10 mm), giving sigma ~6.7 mm for `black.y - expectedOnLine.y` on a level keyboard plus
     * +-1.5 mm of key-height variation across instruments. A 12 mm deadzone (~1.8 sigma) keeps level
     * keyboards flat under normal tracking jitter instead of amplifying height noise across a ~54 mm
     * lever arm into multi-degree false plane tilts.
     */
    const val PITCH_DEADZONE = .012f
    /** Maximum front-to-back keyboard plane pitch in degrees. */
    const val MAX_PITCH_DEG = 6f

    /** Measures where [black] lies relative to the line through [low] and [high], before range checks. */
    fun blackOffset(low: GuidePoint, high: GuidePoint, black: GuidePoint): BlackOffset? {
      val base = measure(low, high) ?: return null
      if (black.midi !in (low.midi + 1) until high.midi || !KeyShape.isBlack(black.midi - low.midi)) return null
      if (!black.tip.x.isFinite() || !black.tip.y.isFinite() || !black.tip.z.isFinite()) return null
      val across = high.tip - low.tip
      val width = hypot(across.x, across.z)
      val rightUnit = Vector3(across.x / width, 0f, across.z / width)
      val backUnit = Vector3(across.z / width, 0f, -across.x / width)
      val blackWhite = Math.floorDiv(black.midi, 12) * 7 + KeyShape.PIANO.tail(Math.floorMod(black.midi, 12))
      val expectedOnLine = low.tip + across * ((blackWhite - base.first) / (base.last - base.first))
      val d = black.tip - expectedOnLine
      val alongErr = d.x * rightUnit.x + d.z * rightUnit.z
      val depth = d.x * backUnit.x + d.z * backUnit.z
      return BlackOffset(alongErr, d.y, depth, base.keyScale)
    }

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
     * The first C and the second, out of where each may have been held: with both hands in view, either
     * index fingertip may have been the one on the key, and a hand at rest is not it. The pair that
     * measures as a keyboard is taken, and of several the one nearest to keys of full size; the earlier
     * of [firsts] and of [seconds] wins a tie. Null when no pair measures as keys.
     */
    fun pair(firsts: List<GuidePoint>, seconds: List<GuidePoint>): Triple<GuidePoint, GuidePoint, KeyboardSpan>? =
      firsts.flatMap { a -> seconds.mapNotNull { b -> measure(a, b)?.let { Triple(a, b, it) } } }
        .minByOrNull { abs(it.third.keyScale - 1f) }

    /** How far apart each first and second fingertip were, for the log when none of them measures as keys. */
    fun spacing(firsts: List<GuidePoint>, seconds: List<GuidePoint>): String = firsts.flatMap { a -> seconds.map { b ->
      val delta = b.tip - a.tip
      val steps = ((b.midi - a.midi) / 12 * 7).coerceAtLeast(1)
      "%.1f mm a key and %+.0f mm up".format(java.util.Locale.US, hypot(delta.x, delta.z) / steps * 1000f, delta.y * 1000f)
    } }.joinToString("; ") + ", where keys are 14 to 31 mm apart"

    /**
     * Three-point calibration: checks the two measured Cs against the front tip of a black key between
     * them. Applies a soft-deadzone depth correction so large front/back white-key touch offsets are
     * pulled back onto the keys without disturbing an already-good two-C line across different keyboard
     * geometries, refines lateral centering across all three points, and captures pronounced keyboard
     * plane tilt while keeping level keyboards steady under realistic fingertip height jitter.
     */
    fun measure(low: GuidePoint, high: GuidePoint, black: GuidePoint, cardAt: Float? = null): KeyboardSpan? {
      val off = blackOffset(low, high, black) ?: return null
      val scale = off.scale
      val across = high.tip - low.tip
      val width = hypot(across.x, across.z)
      val rightUnit = Vector3(across.x / width, 0f, across.z / width)
      val backUnit = Vector3(across.z / width, 0f, -across.x / width)
      if (off.depth !in (.018f * scale)..(.115f * scale)) return null
      if (abs(off.along) > .020f * scale) return null
      if (off.rise !in (-.015f * scale)..(.045f * scale)) return null
      val expectedDepth = BLACK_FRONT_DEPTH * scale
      val rawDepthErr = off.depth - expectedDepth
      val depthShift = if (abs(rawDepthErr) <= DEPTH_DEADZONE) 0f else {
        (sign(rawDepthErr) * (abs(rawDepthErr) - DEPTH_DEADZONE)).coerceIn(-MAX_DEPTH_SHIFT * scale, MAX_DEPTH_SHIFT * scale)
      }
      val alongShift = (off.along / 3f).coerceIn(-MAX_ALONG_SHIFT * scale, MAX_ALONG_SHIFT * scale)
      val extraY = off.rise - BLACK_STEP_UP * scale
      val pitchDeg = if (abs(extraY) <= PITCH_DEADZONE) 0f else {
        val effectiveY = sign(extraY) * (abs(extraY) - PITCH_DEADZONE)
        // Floor the lever arm at expected black-key depth so white Cs held far back cannot divide
        // vertical jitter by a short baseline and exaggerate false plane tilt.
        val lever = maxOf(off.depth, expectedDepth)
        Math.toDegrees(atan2(effectiveY.toDouble(), lever.toDouble())).toFloat().coerceIn(-MAX_PITCH_DEG, MAX_PITCH_DEG)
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
  data class SingleMidi(val midi: Int) : GuideCue()
  /** Two exact MIDI keys to light together on a hint (e.g. stacked Staff pairs). */
  data class PairMidi(val lowMidi: Int, val highMidi: Int) : GuideCue()
  /** Physical reference keys to gently point out during an interactive Lesson Guide slide. */
  data class Anchors(val keysMidi: List<Int>) : GuideCue()
  data class Note(val degree: Int, val roomForRun: Int, val alreadyPlayed: Int) : GuideCue()
  /** A black-key pitch class (semitone 1, 3, 6, 8 or 10 within an octave) to point out on a hint. */
  data class Black(val semitone: Int) : GuideCue()

  fun keys(span: KeyboardSpan): List<Int> = when (this) {
    Endpoints -> listOf(span.first, span.last)
    Clear, is SingleMidi, is PairMidi, is Anchors, is Black -> emptyList()
    is Single -> listOf(white).filter { it in span.first..span.last }
    is Note -> (span.first..span.last).filter {
      it % 7 == degree && it != alreadyPlayed && it + roomForRun in span.first..span.last
    }
  }

  /** MIDI note numbers between the two aligned Cs to mark with pointers, covering both white and black keys. */
  fun midis(span: KeyboardSpan): List<Int> = when (this) {
    is Black -> (span.ends.first.midi..span.ends.second.midi).filter {
      KeyShape.isBlack(it) && Math.floorMod(it, 12) == semitone
    }
    is SingleMidi -> listOf(midi).filter { it in span.ends.first.midi..span.ends.second.midi }
    is PairMidi -> listOf(lowMidi, highMidi).filter { span.reaches(it) }
    is Anchors -> keysMidi.filter { span.reaches(it) }.distinct()
    else -> keys(span).map { StudioKeys.semitoneOfWhite(it) }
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

/**
 * Two Cs that are held once more, and once more after that, with the keyboard left where it is. No two holds put them in the same
 * place: a fingertip is seen some millimetres off, and is not put on the same spot of the key every time. Their middle is the
 * nearer to the keys the more of them there are.
 */
internal class HeldCs {
  private val holds = ArrayList<Pair<GuidePoint, GuidePoint>>()
  private var lastAt = 0L
  /** How many holds in a row there have been by now. */
  val count get() = holds.size

  fun clear() = holds.clear()

  /**
   * [low] and [high] have been held, at [now] in ms. Returns where they are by all the holds of the row. One that comes late, is of other
   * keys, or is so far off that the keyboard must have been moved, begins a new row.
   */
  fun add(low: GuidePoint, high: GuidePoint, now: Long): Pair<GuidePoint, GuidePoint> {
    val before = middle()
    if (before != null) {
      val along = (before.second.tip - before.first.tip).let { Vector3(it.x, 0f, it.z).toNormalized() }
      fun near(one: GuidePoint, other: GuidePoint): Boolean {
        val off = one.tip - other.tip
        val aside = off.dot(along)
        return one.midi == other.midi && abs(aside) <= ALONG && (off - along * aside).length <= ACROSS
      }
      if (now - lastAt > ROW_MS || !near(low, before.first) || !near(high, before.second)) clear()
    }
    holds += low to high
    lastAt = now
    return middle()!!
  }

  private fun middle(): Pair<GuidePoint, GuidePoint>? {
    if (holds.isEmpty()) return null
    fun of(all: List<GuidePoint>) = GuidePoint(all.last().midi, all.map { it.tip }.reduce { a, b -> a + b } / all.size.toFloat())
    return of(holds.map { it.first }) to of(holds.map { it.second })
  }

  companion object {
    /** The next hold of a row begins no later than this after the last one. */
    const val ROW_MS = 30_000L
    /** No C of a row is further than this from the middle of those before it: along the keys, where a centimetre is a keyboard that was moved, and across them. */
    const val ALONG = .008f
    const val ACROSS = .018f
    /** After so many, one more makes no difference that can be seen. */
    const val ENOUGH = 4
  }
}
