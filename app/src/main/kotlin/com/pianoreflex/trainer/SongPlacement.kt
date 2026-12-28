package com.pianoreflex.trainer

import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.scene
import kotlin.math.abs

/** Whose finger numbers a song shows. */
internal enum class SongHand { NONE, RIGHT, LEFT }

/**
 * Where a song is played. The origin is where C is played, near the front of the key: its X axis follows
 * the board and -Z points away from the player. Lengths are those of a full-sized keyboard, and [scale]
 * brings them to the keys that are there.
 *
 * @param base the C the song starts on.
 * @param risePerKey how much higher each white key was measured than the one before it.
 * @param midiRange the keys that are there to be played.
 * @param gate how far back from the origin the notes of white keys land: the hit line, well up the keys.
 * The notes of black keys land [BLACK_BACK] further up, in a row of their own.
 * @param blackUp how far the tops of the black keys are above the origin.
 * @param adjustable whether the keys were measured, so that the player may want to move the line.
 * @param wheelWhite where the wheel of songs stands, in white keys from the C the song starts on: over the
 * middle of the keys that were lined up, wherever on them this song is played.
 */
internal data class SongPlacement(val parent: Entity, val origin: Pose, val scale: Float, val base: Int, val risePerKey: Float,
  val midiRange: IntRange, val gate: Float, val blackUp: Float, val adjustable: Boolean, val shape: KeyShape = KeyShape.PIANO,
  val wheelWhite: Float = TWO_OCTAVE_MIDDLE) {
  /** How far along the keys a key is where its notes land, in white keys from the middle of the C the song starts on. */
  fun across(midi: Int) = shape.tail(midi - base)

  /** How far up the keys the notes of a key land: black keys have a row of their own, behind the white keys' line. */
  fun up(midi: Int) = if (KeyShape.isBlack(midi - base)) gate + BLACK_BACK else gate

  /** A place on the top of a key, in metres on the stage: [across] white keys from the origin and [up] from the front of the keys. */
  fun top(midi: Int, across: Float = this.across(midi), up: Float = this.up(midi)): Vector3 {
    val lift = if (KeyShape.isBlack(midi - base)) blackUp else 0f
    return Vector3(across * KeyboardSpan.FULL_SIZE_PITCH, across * risePerKey + lift, -up) * scale
  }

  /** The middle of the wheel of songs, on the stage. */
  val wheel get() = Vector3(wheelWhite * KeyboardSpan.FULL_SIZE_PITCH, wheelWhite * risePerKey + WHEEL_UP, -(gate + WHEEL_BACK)) * scale

  /** Where the player looks from, on the stage: from [head], given in the space the keys were measured in, or else from where someone sits. */
  fun eye(head: Vector3?): Vector3 {
    val seated = Vector3(wheel.x, EYE_UP, EYE_BACK)
    if (!adjustable || head == null) return seated
    val from = origin.rotation.inverse * (head - origin.translation)
    // What cannot be the head of someone at the keys is not gone by.
    return if (from.y in .15f..1.2f && from.z in -.05f..1.2f && abs(from.x) < 1.2f) from else seated
  }

  /** Shift the reference C, leaving the wheel and every physical key fixed in the room. */
  fun fitted(song: SongChart, keys: IntRange?): SongPlacement? {
    val range = keys ?: midiRange
    val extent = song.extent
    val preferred = song.originalBase ?: if (extent.last < 24) base else {
      val middle = (extent.first + extent.last) / 2f
      base + Math.round(wheelWhite * 12 / 7 - middle)
    }
    val target = SongKeyboard.base(extent, range, preferred) ?: return null
    if (target == base && range == midiRange) return this
    val whites = (target - base) / 12 * 7
    val offset = Vector3(whites * KeyboardSpan.FULL_SIZE_PITCH, whites * risePerKey, 0f) * scale
    return copy(base = target, midiRange = range, wheelWhite = wheelWhite - whites,
      origin = Pose(origin.translation + origin.rotation * offset, origin.rotation))
  }

  /** The same keys with the hit line somewhere else along them, and everything moved [slide] to the right. */
  fun nudged(gate: Float, slide: Float) = if (!adjustable) this else
    copy(gate = gate, origin = Pose(origin.translation + origin.rotation * Vector3(slide * scale, 0f, 0f), origin.rotation))

  companion object {
    private const val REACH = 7
    private const val TWO_HAND_REACH = 14
    /** The middle of the keys a melody uses, C to A, and of the two octaves of a song for both hands, in white keys from the C. */
    const val MIDDLE = 2.25f
    const val TWO_OCTAVE_MIDDLE = 6.5f
    /** The eyes of someone seated, over and before the front of the keys. */
    const val EYE_UP = .41f
    const val EYE_BACK = .33f
    /** The wheel floats this far behind and above the hit line. */
    const val WHEEL_BACK = .165f
    const val WHEEL_UP = .100f
    /** Origin clearance above depressed fingertip calibration height on a physical piano. */
    const val PHYSICAL_ORIGIN_UP = .002f
    /**
     * Where the hit line lies on measured keys unless the player has moved it. The keys are measured at
     * their front edge (two Cs held near the front lip) and are fourteen centimetres long or so: this is
     * eight centimetres up into the black-key zone, and the row of the black keys' own notes is still
     * short of the far end.
     */
    const val GATE = .080f
    const val GATE_MIN = .040f
    const val GATE_MAX = .125f
    /**
     * How far behind the hit line the notes of black keys land. In one row with the white keys' notes,
     * twelve keys are fourteen millimetres apart and the lining up has to be right to a few millimetres
     * for a sharp to be told from the key beside it. In two rows, each is told by which row it is in.
     */
    const val BLACK_BACK = .020f

    /**
     * @param hand whose fingers are shown. With more than one octave lined up, the left hand is
     * given the lowest C that fits and the right hand the highest; otherwise the C nearest the card.
     * @param twoHands when true, places two adjacent octaves (left hand lower, right hand upper).
     */
    fun physical(session: Session, span: KeyboardSpan, hand: SongHand = SongHand.NONE, twoHands: Boolean = false): SongPlacement {
      val (low, high) = span.ends
      val scale = span.keyScale
      val startWhite = if (twoHands) {
        val spanWhites = span.last - span.first
        if (spanWhites >= TWO_HAND_REACH) {
          val starts = span.first..span.last - TWO_HAND_REACH step 7
          starts.minBy { abs(it + TWO_OCTAVE_MIDDLE - span.cardAt) }
        } else if (low.midi >= 60 && span.reaches(low.midi - 12)) {
          span.first - 7
        } else {
          span.first
        }
      } else {
        val starts = span.first..span.last - REACH step 7
        when (hand) {
          SongHand.LEFT -> starts.first
          SongHand.RIGHT -> starts.last
          SongHand.NONE -> starts.minBy { abs(it + MIDDLE - span.cardAt) }
        }
      }
      val base = StudioKeys.semitoneOfWhite(startWhite)
      val range = if (twoHands) {
        minOf(low.midi, base).coerceAtLeast(0)..maxOf(high.midi, base + 23).coerceAtMost(127)
      } else {
        low.midi..high.midi
      }
      val at = span.at(startWhite) + span.surfaceUp * (PHYSICAL_ORIGIN_UP * scale)
      val pose = Pose(at, span.plane)
      return SongPlacement(session.scene.activitySpace, pose, scale, base,
        (high.tip.y - low.tip.y) / (span.last - span.first) / scale, range, GATE, .012f / scale, true,
        wheelWhite = wheelWhite(span.first, span.last, startWhite))
    }

    /**
     * The middle of the keys lined up, [first] to [last], counted in white keys from the one a song starts
     * on. The wheel stands there, so that it stays put while the songs on it are played in different places.
     */
    fun wheelWhite(first: Int, last: Int, startWhite: Int) = (first + last) / 2f - startWhite

    fun virtual(board: Entity): SongPlacement {
      val scale = StudioKeys.PITCH / KeyboardSpan.FULL_SIZE_PITCH
      val front = .076f
      // The black keys' row is two centimetres short of where the keys of the board end, and the hit line before it.
      return SongPlacement(board, Pose(Vector3(StudioKeys.whiteX(0), StudioKeys.WHITE_TOP + .006f, front)),
        scale, 60, 0f, 60 until 60 + StudioKeys.KEY_COUNT, (front + StudioKeys.WHITE_HALF_LENGTH - .020f) / scale - BLACK_BACK,
        (StudioKeys.BLACK_TOP - StudioKeys.WHITE_TOP) / scale, false, KeyShape.STUDIO)
    }
  }
}
