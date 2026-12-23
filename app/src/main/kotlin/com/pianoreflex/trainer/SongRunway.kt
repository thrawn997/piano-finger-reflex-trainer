package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where a song is played. The origin is where C is played, near the front of the key: its X axis follows
 * the board and -Z points away from the player. Lengths are those of a full-sized keyboard, and [scale]
 * brings them to the keys that are there.
 *
 * @param gate how far back from the origin the notes of white keys land: the hit line, well up the keys.
 * The notes of black keys land [BLACK_BACK] further up, in a row of their own.
 * @param blackUp how far the tops of the black keys are above the origin. On the studio's own virtual
 * board, where black-key meshes rise above white keys, white-key landings share [blackUp] (default
 * [whiteUp]) so pads are not hidden behind neighbouring black keys; on physical keys [whiteUp] stays
 * flush near the white-key surface while black keys sit at [blackUp].
 * @param adjustable whether the keys were measured, so that the player may want to move the line.
 */
internal data class SongPlacement(val parent: Entity, val origin: Pose, val scale: Float, val base: Int, val risePerKey: Float,
  val midiRange: IntRange, val gate: Float, val blackUp: Float, val adjustable: Boolean, val shape: KeyShape = KeyShape.PIANO,
  val whiteUp: Float = blackUp,
  /**
   * Where the wheel of songs stands, in white keys from the C the song starts on: over the middle of the
   * keys that were lined up, wherever on them this song is played. Null where the stage does not move.
   */
  val wheelWhite: Float? = null) {
  /** How far along the keys a key is where its notes land, in white keys from the middle of the C the song starts on. */
  fun across(midi: Int) = shape.tail(midi - base)

  /** How far up the keys the notes of a key land: black keys have a row of their own, behind the white keys' line. */
  fun up(midi: Int) = if (KeyShape.isBlack(midi - base)) gate + BLACK_BACK else gate

  /** Where the notes of a key land. */
  fun landing(midi: Int): Vector3 {
    val along = across(midi)
    val lift = if (KeyShape.isBlack(midi - base)) blackUp else whiteUp
    return Vector3(along * KeyboardSpan.FULL_SIZE_PITCH, along * risePerKey + lift, -up(midi))
  }

  /**
   * Where the light for a key lies: on the front of a white key, in its own middle, and along the top of a
   * black one. What is drawn there is the shape of that part of the key and carries how far it reaches.
   */
  fun key(midi: Int): Pose? {
    if (midi !in midiRange) return null
    val black = KeyShape.isBlack(midi - base)
    val along = if (black) shape.tail(midi - base) else shape.front(midi - base)
    return Pose(Vector3(along * KeyboardSpan.FULL_SIZE_PITCH, along * risePerKey + (if (black) blackUp else 0f) + KEY_LIFT, 0f))
  }

  /** Where the mark for a played key goes: where its notes land, which is where the player is looking. */
  fun contact(midi: Int): Pose? = if (midi in midiRange) Pose(landing(midi) + Vector3(0f, .004f, 0f)) else null

  /** The same keys with the hit line somewhere else along them, and everything moved [slide] to the right. */
  fun nudged(gate: Float, slide: Float) = if (!adjustable) this else
    copy(gate = gate, origin = Pose(origin.translation + origin.rotation * Vector3(slide * scale, 0f, 0f), origin.rotation))

  companion object {
    private const val REACH = 7
    private const val TWO_HAND_REACH = 14
    /** Origin clearance above depressed fingertip calibration height on a physical piano. */
    const val PHYSICAL_ORIGIN_UP = .002f
    /** The light for a key lies this far above it, clear of the key it is drawn on. */
    const val KEY_LIFT = .0015f
    /**
     * Where the hit line lies on measured keys unless the player has moved it. The keys are measured at
     * their front edge (two Cs held near the front lip) and are fourteen centimetres long or so: this is
     * eight centimetres up into the black-key zone, and the row of the black keys' own notes is still
     * short of the far end. Floating level with the black keys, both are seen a little further up still.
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
          starts.minBy { abs(it + SongRunway.TWO_HAND_CENTER_WHITE - span.cardAt) }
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
          SongHand.NONE -> starts.minBy { abs(it + SongLane.HUB_WHITE - span.cardAt) }
        }
      }
      val base = StudioKeys.semitoneOfWhite(startWhite)
      val range = if (twoHands) {
        minOf(low.midi, base).coerceAtLeast(0)..maxOf(high.midi, base + 23).coerceAtMost(127)
      } else {
        low.midi..high.midi
      }
      val at = span.at(startWhite) + span.surfaceUp * (PHYSICAL_ORIGIN_UP * scale)
      val scene = session.scene
      val pose = Pose(at, span.plane)
      return SongPlacement(scene.activitySpace, pose, scale, base,
        (high.tip.y - low.tip.y) / (span.last - span.first) / scale, range, GATE, .012f / scale, true,
        whiteUp = 0f, wheelWhite = wheelWhite(span.first, span.last, startWhite))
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

/** Whose finger numbers a song shows at the keys. */
internal enum class SongHand { NONE, RIGHT, LEFT }

/** Times to the gate for just the beat and bar lines currently in view. */
internal inline fun SongRun.visibleBeats(now: Long, draw: (remaining: Long, isBar: Boolean) -> Unit) {
  // Step moves the end by exactly the same amount as every unplayed note, even after an early
  // press. The first note stops moving once it has been played.
  val origin = end - straightTimeFor(chart.eighths)
  val spacing = chart.beatUnits
  val position = ((now - origin).coerceAtLeast(0L) * bpm * spacing / 60_000).toInt()
  val first = position - (position - chart.pickup).mod(spacing)
  for (e in first..chart.eighths step spacing) {
    if (e < 0) continue
    val remaining = origin + straightTimeFor(e) - now
    if (remaining > approachMs) break
    if (remaining >= 0) draw(remaining, (e - chart.pickup).mod(chart.barUnits) == 0)
  }
}

/**
 * The way of one key's notes: out of the hub that floats behind the keys, along a low arch, and down
 * onto the key where its notes land. In the runway's own frame.
 *
 * Nothing here runs the length of a key. Lanes laid along the keys showed every degree that the two
 * measured Cs were out by, as a line running off its key; a note that comes down onto its key from
 * the hub has only to land on it.
 *
 * @param landing where the notes land.
 * @param gate how far up the keys the hit line is, which the hub is placed by.
 * @param black whether this is the way of a black key's notes, which have a look of their own.
 */
/**
 * How the notes of a song come to their keys when they do not come down parallel lanes: each from its
 * own side of the keys, staying wide and curving in late to land running down its key, each from its own side
 * and straight to its key, or all out of the one hub. The two from the sides start far behind the keys.
 */
internal enum class SongWay { SWOOP, FAN, HUB }

/**
 * @param source where this key's notes set out from, when that is not the hub: see [SongLane.fanSource].
 * @param swoop whether the notes curve in from [source], to land running straight down the key.
 */
internal class SongLane(val landing: Vector3, rise: Float, gate: Float, val black: Boolean = false,
  val hand: NoteHand = NoteHand.NONE, hubCenter: Float = HUB_WHITE, source: Vector3? = null, private val swoop: Boolean = false) {
  /** The way of the notes of the white key [white] keys along, landing on the hit line [lift] above it. */
  constructor(white: Float, rise: Float, gate: Float, lift: Float) :
    this(Vector3(white * KeyboardSpan.FULL_SIZE_PITCH, white * rise + lift, -gate), rise, gate)

  /** Where the notes set out from. */
  val from = source ?: hub(rise, gate, hubCenter)
  private val travel = landing - from
  /**
   * What a swooping note steers by: first straight on towards the player, as wide as it set out, and then
   * a point up the key from where it lands, so that it turns in late and comes in along the key.
   */
  private val wide = Vector3(from.x, from.y, landing.z - SWOOP_TURN)
  private val bend = landing + Vector3(0f, SWOOP_UP, -SWOOP_BACK)
  /** How far a note slides on down its key in the time of one approach, when it is not played. */
  private val slide = if (source == null) HUB_BACK else HUB_BACK * 2f
  val length = travel.length
  /** How much larger than the drawn string this one is. */
  val scale = length / CHORD
  private val yaw = atan2(travel.x, travel.z)
  private val pitch = asin(-travel.y / length)
  /** Turns the string, drawn running away along -Z, to lie from the landing place back to the hub. */
  val turn: Quaternion = turned(yaw, pitch)

  /**
   * Where a note is with [progress] of its approach left, nose first: 1 as it leaves the hub and 0 as
   * it lands, square on its key. Past its time it slides on down the key towards the player, where it
   * can still be caught.
   */
  fun at(progress: Float): Pose {
    if (progress <= 0f) return Pose(landing + Vector3(0f, 0f, -progress * slide), Quaternion.Identity)
    val p = progress.coerceAtMost(1f)
    if (swoop) {
      // Towards the player well out to the side, then round onto the line of the key, so the last of the way
      // is flown along the key.
      val t = 1f - p
      val at = from * (p * p * p) + wide * (3f * p * p * t) + bend * (3f * p * t * t) + landing * (t * t * t)
      val heading = (wide - from) * (p * p) + (bend - wide) * (2f * p * t) + (landing - bend) * (t * t)
      val settling = (p / SETTLE).coerceAtMost(1f)
      return Pose(at, turned(atan2(heading.x, heading.z) * settling, asin(-heading.y / heading.length) * settling))
    }
    val arch = ARCH * scale
    val angle = (PI * p).toFloat()
    // Rising out of the hub and coming down on the key: the nose follows the arch, and over the last
    // of the way it comes round to lie flat along the key.
    val dive = atan2(arch * PI.toFloat() * cos(angle), length)
    val settling = (p / SETTLE).coerceAtMost(1f)
    return Pose(landing + turn * Vector3(0f, arch * sin(angle), -p * length), turned(yaw * settling, (pitch + dive) * settling))
  }

  /** The centerline stays over the same pitch from the far end of the parallel path to the gate. */
  fun parallelAt(progress: Float) = Pose(landing + PARALLEL_TRAVEL * progress.coerceIn(0f, 1f), PARALLEL_TILT)

  companion object {
    val PARALLEL_TRAVEL = Vector3(0f, .040f, -.140f)
    val PARALLEL_TILT = turned(0f, atan2(PARALLEL_TRAVEL.y, -PARALLEL_TRAVEL.z))
    /** The string as tools/make_song_lanes.py draws it: its chord, and the height of the arch over it. */
    const val CHORD = .200f
    const val ARCH = .016f
    /** The hub floats above the middle of the keys a melody can use, C to A, and this far behind and above the hit line. */
    const val HUB_WHITE = 2.25f
    const val HUB_BACK = .165f
    const val HUB_UP = .100f
    /** The part of its way over which a note comes round from the line of its flight to the line of its key. */
    const val SETTLE = .15f

    /** Notes from the sides set out this far behind the hit line, as high as the hub: they pass over the panel at the back of the keys. */
    const val FAR_BACK = .600f
    /** Starting places of the straight way are this much further from the middle of a song's keys than the keys they are for. */
    const val SPREAD = 1.7f
    /**
     * And no further from the middle than this, unless the key itself is: the glasses show a narrow field,
     * and a note that sets out beyond its edge is not seen coming.
     */
    const val FAN_HALF = .160f
    /** A swooping note sets out this much further from the middle than its key, bending towards [SWOOP_HALF] and never past it. */
    const val SWOOP_SPREAD = 4f
    const val SWOOP_HALF = .320f
    /** It holds its line until about this far behind its landing. */
    const val SWOOP_TURN = .250f
    /** How far up the key from its landing, and how far above it, a swooping note then steers for. */
    const val SWOOP_BACK = .120f
    const val SWOOP_UP = .050f

    /**
     * Where the notes for the key landing at [landing] set out from when they come from the sides: far
     * behind the hit line, and out to the key's own side of [middle], which is where the middle of the
     * song's keys is across the keyboard. A key at the middle starts at the middle, and the starting
     * places are in the order of their keys. A [swoop] starts much further out than the straight way.
     */
    fun fanSource(landing: Vector3, middle: Float, rise: Float, gate: Float, swoop: Boolean = false): Vector3 {
      val out = landing.x - middle
      val far = kotlin.math.abs(out)
      val x = middle + if (swoop && far < SWOOP_HALF) SWOOP_HALF * kotlin.math.tanh(out * SWOOP_SPREAD / SWOOP_HALF) else {
        val reach = maxOf(FAN_HALF, far)
        (out * SPREAD).coerceIn(-reach, reach)
      }
      return Vector3(x, x / KeyboardSpan.FULL_SIZE_PITCH * rise + HUB_UP, -(gate + FAR_BACK))
    }

    fun hub(rise: Float, gate: Float, center: Float = HUB_WHITE) =
      Vector3(center * KeyboardSpan.FULL_SIZE_PITCH, center * rise + HUB_UP, -(gate + HUB_BACK))

    /** Turned [yaw] to the right about the vertical and then nose down by [dive], both in radians: +Z goes where a note is headed. */
    fun turned(yaw: Float, dive: Float): Quaternion =
      Quaternion.fromAxisAngle(Vector3.Up, Math.toDegrees(yaw.toDouble()).toFloat()) *
        Quaternion.fromAxisAngle(Vector3.Right, Math.toDegrees(dive.toDouble()).toFloat())
  }
}

/**
 * What is said while a song is played: how it goes on top, and under it, large, the key that comes next.
 * The optional miniature keyboard marks every outstanding pitch in the chord. Each target uses the
 * colour of its runway bar, plus a raised dot for bright rooms where hues are hard to distinguish.
 * Its right-hand end is a place to tap to stop the song. Drawn at panel resolution; the two lines are also
 * exposed to accessibility as ordinary text.
 */
internal class SongReadout(context: Context, stop: () -> Unit) : FrameLayout(context) {
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
  private val check = Path().apply { moveTo(-5.5f, 0f); lineTo(-1.5f, 4f); lineTo(6f, -4f) }
  private var top = ""
  private var bottom = ""
  private var wide = false
  private var duet = false
  private var keys = 0
  private var progress = -1f
  /** The colour of the upper line: how the last note went, or [CALM] when it says something else. */
  var tone = CALM
    private set
  private val stopLabel = context.getString(R.string.song_stop_short)
  private val bold = Ui.displayTypeface()
  val stop = HoverTarget(context, this).apply {
    isFocusable = true
    contentDescription = context.getString(R.string.song_stop)
    setOnClickListener {
      val taps = PanelTaps.of(context)
      if (!taps.stray(this@SongReadout)) {
        taps.taken(this@SongReadout)
        stop()
      }
    }
  }

  private var showMap = false
  private val units get() = if (showMap) W else COMPACT_W
  private val stopLeft get() = units - STOP_WIDTH
  /** Where taps for Stop begin: a little before the square that is drawn, see [STOP_REACH]. */
  private val reachLeft get() = units - STOP_REACH
  private val spacer = View(context)

  init {
    setWillNotDraw(false)
    addView(LinearLayout(context).apply {
      addView(spacer, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, reachLeft))
      addView(this@SongReadout.stop, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, STOP_REACH))
    }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
  }

  fun keyMap(visible: Boolean): Boolean {
    if (visible == showMap) return false
    showMap = visible
    val params = spacer.layoutParams as LinearLayout.LayoutParams
    params.weight = reachLeft
    spacer.layoutParams = params
    invalidate()
    return true
  }

  /** One bit per semitone. A chord may light several keys of the same hand at once. */
  fun show(top: String, bottom: String, chart: SongChart, group: List<Int>, tone: Int, progress: Float) {
    val p = if (progress >= 0f) progress.coerceAtMost(1f) else -1f
    var mask = 0
    for (index in group) mask = mask or (1 shl chart.notes[index].semitone)
    if (this.top == top && this.bottom == bottom && keys == mask && this.tone == tone &&
      this.progress == p && wide == chart.spanTwoOctaves && duet == chart.twoHands) return
    wide = chart.spanTwoOctaves
    duet = chart.twoHands
    keys = mask
    this.tone = tone
    this.top = top
    this.bottom = bottom
    this.progress = p
    contentDescription = "$top. $bottom"
    invalidate()
  }

  private fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    ink.textSize = (size * room / ink.measureText(text).coerceAtLeast(1f)).coerceIn(15f, size)
  }

  private fun noteColor(semitone: Int, black: Boolean): Int = when {
    keys and (1 shl semitone) == 0 -> 0
    !duet -> if (black) VIOLET else GOLD
    semitone < 12 -> if (black) LEFT_ROSE else LEFT_AMBER
    else -> if (black) VIOLET else RIGHT_CYAN
  }

  // A dot with a dark rim marks the target even on lenses where different bright hues wash to white.
  private fun marker(canvas: Canvas, x: Float, y: Float, r: Float) {
    ink.color = SongLandscape.INK
    canvas.drawCircle(x, y, r, ink)
    ink.color = Color.WHITE
    canvas.drawCircle(x, y, r * .48f, ink)
  }

  private fun drawKeys(canvas: Canvas) {
    val left = 17f
    val top = 16f
    val bottom = 87f
    val count = if (wide) 14 else 8
    val width = 122f / count
    for (white in 0 until count) {
      val x = left + white * width
      val gap = if (wide) .6f else 1f
      val lit = noteColor(StudioKeys.semitoneOfWhite(white), false)
      if (lit == 0) {
        // On optical displays the room adds light to all keys. Leave headroom for the targets.
        ink.color = 0xff283958.toInt()
        canvas.drawRoundRect(x + gap, top, x + width - gap, bottom, 2f, 2f, ink)
        ink.color = 0xff475b7c.toInt()
        canvas.drawRoundRect(x + gap, top, x + width - gap, bottom - 4f, 2f, 2f, ink)
      } else {
        ink.color = lit
        canvas.drawRoundRect(x + gap, top, x + width - gap, bottom + 5f, 2f, 2f, ink)
        marker(canvas, x + width / 2, bottom - 9f, width * .36f)
      }
    }
    val half = KeyShape.PIANO.blackWidth * width * .5f
    for (semitone in 0 until if (wide) 24 else 12) {
      if (!KeyShape.isBlack(semitone)) continue
      val x = left + (KeyShape.PIANO.tail(semitone) + .5f) * width
      val lit = noteColor(semitone, true)
      ink.color = SongLandscape.INK
      canvas.drawRoundRect(x - half - 1, top - 2, x + half + 1, top + 45, 1.5f, 1.5f, ink)
      if (lit == 0) {
        ink.color = 0xff293953.toInt()
        canvas.drawRoundRect(x - half, top + 38, x + half, top + 43, 1f, 1f, ink)
      } else {
        ink.color = lit
        canvas.drawRoundRect(x - half, top, x + half, top + 43, 1.5f, 1.5f, ink)
        marker(canvas, x, top + 32, half * .88f)
      }
    }
    if (wide) {
      val center = left + width * 7
      ink.color = Color.WHITE
      canvas.drawRoundRect(center - 1f, top - 5, center + 1f, top + 3f, 1f, 1f, ink)
    }
  }

  private fun verdict(canvas: Canvas, x: Float) {
    canvas.withSave {
      translate(x + 12f, 26f)
      ink.color = ColorUtils.setAlphaComponent(tone, 45)
      drawCircle(0f, 0f, 12f, ink)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 2.2f
      ink.color = tone
      ink.strokeCap = Paint.Cap.ROUND
      ink.strokeJoin = Paint.Join.ROUND
      drawCircle(0f, 0f, 11f, ink)
      when (tone) {
        KeyboardPromptView.MINT -> drawPath(check, ink)
        KeyboardPromptView.AMBER -> {
          drawLine(0f, -6f, 0f, 0f, ink)
          drawLine(0f, 0f, 4f, 3f, ink)
        }
        KeyboardPromptView.CORAL -> {
          drawLine(-4f, -4f, 4f, 4f, ink)
          drawLine(-4f, 4f, 4f, -4f, ink)
        }
        else -> {
          drawLine(-5f, -2f, -5f, 3f, ink)
          drawLine(0f, -6f, 0f, 6f, ink)
          drawLine(5f, -4f, 5f, 2f, ink)
        }
      }
      ink.style = Paint.Style.FILL
    }
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    canvas.save()
    canvas.scale(width / units, height / H)
    ink.textAlign = Paint.Align.LEFT
    ink.style = Paint.Style.FILL
    ink.color = SongLandscape.INK
    canvas.drawRoundRect(0f, 0f, units, H, ROUND, ROUND, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2.5f
    ink.color = tone
    canvas.drawRoundRect(1.5f, 1.5f, units - 1.5f, H - 1.5f, ROUND - 1f, ROUND - 1f, ink)
    // Glowing vertical verdict rail along the left edge so timing reads in peripheral vision.
    ink.style = Paint.Style.FILL
    ink.color = ColorUtils.setAlphaComponent(tone, 65)
    canvas.drawRoundRect(4f, 12f, 12f, H - 14f, 4f, 4f, ink)
    ink.color = tone
    canvas.drawRoundRect(5.5f, 14f, 10f, H - 16f, 2.5f, 2.5f, ink)
    if (showMap) drawKeys(canvas)
    val from = if (showMap) 152f else 19f
    val room = stopLeft - 14f - from
    verdict(canvas, from)
    ink.typeface = medium
    fit(top, 24f, room - 32f)
    val status = TextUtils.ellipsize(top, ink, room - 32f, TextUtils.TruncateAt.MIDDLE)
    canvas.drawText(status, 0, status.length, from + 32f, 34f, ink)
    ink.typeface = bold
    fit(bottom, 39f, room)
    ink.color = Color.WHITE
    // Preserve every pitch in long chords even when the miniature map is visible.
    ink.textScaleX = minOf(1f, room / ink.measureText(bottom).coerceAtLeast(1f))
    canvas.drawText(bottom, from, 77f, ink)
    ink.textScaleX = 1f
    // Reserve the full bottom edge under the text for song progress.
    if (progress >= 0f) {
      val barRight = stopLeft - 14f
      val barY = H - 9.5f
      ink.color = ColorUtils.setAlphaComponent(Color.WHITE, 36)
      canvas.drawRoundRect(from, barY, barRight, barY + 3.8f, 2f, 2f, ink)
      val fillRight = from + (barRight - from) * progress
      if (fillRight > from + 2f) {
        ink.color = if (progress >= .99f) KeyboardPromptView.MINT else CALM
        canvas.drawRoundRect(from, barY, fillRight, barY + 3.8f, 2f, 2f, ink)
        ink.color = ColorUtils.setAlphaComponent(tone, 85)
        canvas.drawCircle(fillRight, barY + 1.9f, 5.2f, ink)
        ink.color = Color.WHITE
        canvas.drawCircle(fillRight, barY + 1.9f, 2.8f, ink)
      }
    }
    // Stop: an outlined square at the right-hand end with shape-matched hover/press highlight.
    val stopHovered = stop.isHovered
    val stopPressed = stop.isPressed
    val quiet = Color.rgb(189, 196, 241)
    ink.style = Paint.Style.FILL
    ink.color = when {
      stopPressed -> ColorUtils.blendARGB(Color.rgb(30, 46, 54), Color.WHITE, .28f)
      stopHovered -> Color.rgb(34, 58, 68)
      else -> Color.rgb(25, 30, 57)
    }
    canvas.drawRoundRect(stopLeft, 10f, units - 10f, 94f, 12f, 12f, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2.5f + if (stopPressed) 2f else if (stopHovered) 1.5f else 0f
    ink.color = when {
      stopPressed -> Color.WHITE
      stopHovered -> ColorUtils.blendARGB(quiet, Color.WHITE, .45f)
      else -> quiet
    }
    canvas.drawRoundRect(stopLeft, 10f, units - 10f, 94f, 12f, 12f, ink)
    ink.style = Paint.Style.FILL
    ink.color = Color.WHITE
    val middle = (stopLeft + units - 10f) / 2
    canvas.drawRoundRect(middle - 10f, 28f, middle + 10f, 48f, 3f, 3f, ink)
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = medium
    fit(stopLabel, 20f, 52f)
    canvas.drawText(stopLabel, middle, 78f, ink)
    canvas.restore()
  }

  companion object {
    const val W = 520f
    const val H = 104f
    const val COMPACT_W = 382f
    private const val STOP_WIDTH = 68f
    /**
     * How much of the right-hand end takes a tap for Stop. The cue is read from 63 cm, where the 56dp the
     * design guide asks of a target is 31 mm: the square is drawn 23 mm wide, and the taps are taken
     * from 4 mm before it to the end of the cue.
     */
    private const val STOP_REACH = 78f
    const val ROUND = 16f
    /** The colours of the bars on the keys, as tools/make_song_lanes.py has them. */
    val GOLD = Color.rgb(255, 161, 31)
    val VIOLET = Color.rgb(255, 102, 235)
    val LEFT_AMBER = Color.rgb(255, 148, 0)
    val LEFT_ROSE = Color.rgb(255, 56, 122)
    val RIGHT_CYAN = Color.rgb(0, 212, 255)
    val CALM = Color.rgb(104, 229, 238)

    /** In time is green, the right key off its beat amber, a wrong or missed one coral: the colours the keys answer in. */
    fun toneOf(mark: SongRun.Mark?): Int = when (mark) {
      null -> CALM
      // In a song that waits, a key played once its note had waited is as asked.
      SongRun.Mark.PERFECT, SongRun.Mark.WAITED -> KeyboardPromptView.MINT
      SongRun.Mark.WRONG, SongRun.Mark.MISSED -> KeyboardPromptView.CORAL
      else -> KeyboardPromptView.AMBER
    }
  }
}

/**
 * The song is over: the stars it was played for, what there is to say of it, how it went, and three things
 * to tap, side by side: play it again, go on to the next, or go back to the songs. It stands just beyond
 * the hit line, where the eyes are when the last note has landed, and not at the player's edge of the keys,
 * which is out of sight from there on glasses that show only what is straight ahead.
 */
internal class SongResult(context: Context, again: () -> Unit, next: () -> Unit, done: () -> Unit,
  practicePart: () -> Unit = {}) : ViewGroup(context) {
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val bold = Ui.displayTypeface()
  private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
  private val awards = SongAwards()
  private val clip = Path().apply { addRoundRect(2f, 2f, W - 2f, H - 2f, ROUND - 1f, ROUND - 1f, Path.Direction.CW) }
  private val mist = LinearGradient(0f, 71f, 0f, 101f, SongLandscape.INK and 0xffffff, SongLandscape.INK, Shader.TileMode.CLAMP)
  private var artwork: SongLandscape? = null
  private val titleInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; color = Color.WHITE }
  private var title: StaticLayout? = null
  private var score: StaticLayout? = null
  private val scoreInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = medium; color = 0xffc6edff.toInt() }
  private var stars = -1
  private var starProgress = 1f
  private var starReveal: ValueAnimator? = null
  private val againLabel = context.getString(R.string.song_again)
  private val doneLabel = context.getString(R.string.song_done)
  val again = target(0, againLabel, again)
  val next = target(1, context.getString(R.string.song_next_song), next)
  val done = target(2, doneLabel, done)
  val practice = target(3, "", practicePart).apply { visibility = GONE }
  private var buttons = resultButtons(this.next.contentDescription.toString())

  private fun resultButtons(nextLabel: String, partLabel: String? = null): List<Pair<View, String>> = buildList {
    add(again to againLabel)
    partLabel?.let { add(practice to it) }
    add(next to nextLabel)
    add(done to doneLabel)
  }

  init { setWillNotDraw(false) }

  // Each equal slice of the lower half is one target: easier to point at than a button the size of its word.
  private fun target(place: Int, label: String, act: () -> Unit) = HoverTarget(context, this).also {
    it.contentDescription = label
    it.isFocusable = true
    it.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (!taps.stray(this)) {
        taps.taken(this)
        act()
      }
    }
    it.tag = place
    addView(it)
  }

  /**
   * @param stars the stars it was played for, or -1 where none are given.
   * @param next what the middle/next place to tap goes on to.
   * @param practicePart non-null when a specific weak phrase can be practised directly from the result card.
   */
  fun ask(songId: String, headline: String, result: String, stars: Int, next: String, practicePart: String? = null) {
    artwork = SongLandscape(songId)
    DiagLog.log("song", "result artwork ready, stars=$stars")
    // Keep the full spoken text, even for a long imported title. The score gets both lines
    // and the entire panel width when it includes timing, wrong notes and a streak.
    fun lines(text: String, paint: TextPaint, room: Int, size: Float, min: Float, count: Int): StaticLayout {
      paint.textSize = size
      paint.textSize = (size * room / paint.measureText(text).coerceAtLeast(1f)).coerceIn(min, size)
      val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, room)
        .setIncludePad(false).setMaxLines(count).setEllipsize(TextUtils.TruncateAt.END)
      if (Build.VERSION.SDK_INT >= 29) builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
      return builder.build()
    }
    title = lines(headline, titleInk, 300, 29f, 16f, 2)
    score = lines(result, scoreInk, 402, 20f, 15f, 2)
    this.stars = stars
    buttons = resultButtons(next, practicePart)
    this.next.contentDescription = next
    practice.contentDescription = practicePart?.replace("\n", ", ") ?: ""
    practice.visibility = if (practicePart != null) VISIBLE else GONE
    val earned = if (stars < 0) null else resources.getQuantityString(R.plurals.song_stars, stars, stars)
    contentDescription = listOfNotNull(earned, headline, result).joinToString(". ")
    starReveal?.cancel()
    if (stars > 0 && ValueAnimator.areAnimatorsEnabled()) {
      starProgress = 0f
      starReveal = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 680L
        interpolator = DecelerateInterpolator(1.4f)
        addUpdateListener { starProgress = it.animatedValue as Float; invalidate() }
        start()
      }
    } else {
      starProgress = 1f
    }
    requestLayout()
    invalidate()
  }

  override fun onDetachedFromWindow() {
    starReveal?.cancel()
    super.onDetachedFromWindow()
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / W
    val sy = (b - t) / H
    val active = buttons
    val gap = 6f
    val step = (W - 2 * BUTTON_LEFT + gap) / active.size
    val btnW = step - gap
    for ((index, pair) in active.withIndex()) {
      val left = BUTTON_LEFT + index * step
      pair.first.layout(Math.round((left - 3f) * sx), Math.round((BUTTON_TOP - 4f) * sy), Math.round((left + btnW + 3f) * sx), Math.round(H * sy))
    }
  }

  private fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    while (ink.measureText(text) > room && ink.textSize > 15f) ink.textSize -= 1f
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    canvas.save()
    canvas.scale(width / W, height / H)
    ink.style = Paint.Style.FILL
    ink.color = SongLandscape.INK
    canvas.drawRoundRect(0f, 0f, W, H, ROUND, ROUND, ink)
    canvas.withSave {
      clipPath(clip)
      translate(W - 130f, 0f)
      scale(130f / 120f, 1f)
      artwork?.draw(this)
      ink.shader = mist
      drawRect(0f, 71f, 120f, 106f, ink)
      ink.shader = null
    }
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = if (stars >= 3) 3f else 2.5f
    ink.color = if (stars >= 3) STAR_GOLD else Color.rgb(126, 222, 255)
    canvas.drawRoundRect(2f, 2f, W - 2f, H - 2f, 16f, 16f, ink)
    if (stars >= 0) awards.draw(canvas, stars, starProgress)
    title?.let {
      canvas.withSave {
        translate(18f, (if (stars >= 0) 65f else 48f) - it.height * .5f)
        it.draw(this)
      }
    }
    score?.let {
      canvas.withSave {
        translate(18f, 103f - it.height * .5f)
        it.draw(this)
      }
    }
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = bold
    val active = buttons
    val gap = 6f
    val step = (W - 2 * BUTTON_LEFT + gap) / active.size
    val btnW = step - gap
    for ((i, pair) in active.withIndex()) {
      val (view, label) = pair
      val left = BUTTON_LEFT + i * step
      val baseFill = when {
        view === again -> Color.rgb(7, 64, 52)
        view === practice -> Color.rgb(36, 27, 12)
        else -> Color.rgb(25, 30, 57)
      }
      val baseEdge = when {
        view === again -> Color.rgb(96, 232, 176)
        view === practice -> Color.rgb(255, 176, 48)
        view === next -> Color.rgb(126, 222, 255)
        else -> Color.rgb(189, 196, 241)
      }
      val hovered = view.isHovered
      val pressed = view.isPressed
      ink.style = Paint.Style.FILL
      ink.color = when {
        pressed -> ColorUtils.blendARGB(baseFill, Color.WHITE, .28f)
        hovered -> ColorUtils.blendARGB(baseFill, baseEdge, .22f)
        else -> baseFill
      }
      canvas.drawRoundRect(left, BUTTON_TOP, left + btnW, H - 10f, 14f, 14f, ink)
      // A dark fill is all but absent on see-through glasses: the bright edge is what shows where to tap.
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 2.5f + if (pressed) 2f else if (hovered) 1.5f else 0f
      ink.color = when {
        pressed -> Color.WHITE
        hovered -> ColorUtils.blendARGB(baseEdge, Color.WHITE, .45f)
        else -> baseEdge
      }
      canvas.drawRoundRect(left + 1.5f, BUTTON_TOP + 1.5f, left + btnW - 1.5f, H - 11.5f, 13f, 13f, ink)
      ink.style = Paint.Style.FILL
      ink.color = Color.WHITE
      val centerX = left + btnW / 2
      val centerY = (BUTTON_TOP + H - 10f) / 2
      if (view === practice && '\n' in label) {
        // Keep the part number as large as Again, with the pace directly underneath.
        val part = label.substringBefore('\n')
        val pace = label.substringAfter('\n')
        fit(part, 24f, btnW - 14f)
        canvas.drawText(part, centerX, centerY - 2f, ink)
        ink.color = baseEdge
        fit(pace, 18f, btnW - 12f)
        canvas.drawText(pace, centerX, centerY + 20f, ink)
      } else {
        fit(label, 25f, btnW - 14f)
        canvas.drawText(label, centerX, centerY + ink.textSize * .36f, ink)
      }
    }
    canvas.restore()
  }

  companion object {
    const val W = 440f
    const val H = 200f
    const val ROUND = 18f
    private const val BUTTON_LEFT = 10f
    private const val BUTTON_TOP = 124f
  }
}

/** Only the handful of visible chips move each frame. All scene nodes are reused across songs. */
internal class SongRunway(activity: MainActivity, private val session: Session, private val models: Map<String, GltfModel>,
  replay: () -> Unit, next: () -> Unit, done: () -> Unit, stop: () -> Unit, practicePart: () -> Unit = {}) {
  private val root = Entity.create(session, "Song runway")
  /**
   * The same place as the runway, but in plain metres: what is read and tapped keeps its size whatever
   * the size of the keys.
   */
  val stage = Entity.create(session, "Song stage")
  private fun mesh(name: String) = GltfModelEntity.create(session, models.getValue(name), parent = root)

  /**
   * What marks the keys of a song that are of one kind: the bar the notes of each land on, and the
   * string they come down. Gold and cyan for white keys in single-line songs; warm amber/rose for
   * left-hand keys and cool cyan/violet for right-hand keys in two-hand songs.
   */
  private inner class Marks(val black: Boolean, val hand: NoteHand, pad: String, ray: String, count: Int) {
    val pads = Array(count) { mesh(pad) }
    val rays = Array(count) { mesh(ray) }
    var used = 0
  }
  private val marks = arrayOf(
    Marks(false, NoteHand.NONE, "song_pad", "song_ray", TWO_HAND_WHITE_LANES),
    Marks(true, NoteHand.NONE, "song_pad_black", "song_ray_black", TWO_HAND_BLACK_LANES))
  private val twoHandMarks = arrayOf(
    Marks(false, NoteHand.LEFT, "song_pad_left", "song_ray_left", 7),
    Marks(true, NoteHand.LEFT, "song_pad_left_black", "song_ray_left_black", BLACK_LANES),
    Marks(false, NoteHand.RIGHT, "song_pad_right", "song_ray", 7),
    Marks(true, NoteHand.RIGHT, "song_pad_black", "song_ray_black", BLACK_LANES))
  /**
   * Every black key of the octave on measured keys, outlined whether the song uses it or not: the twos and
   * threes say which key is which, and show at once whether what is drawn lies on the keys. Two-octave songs
   * add the upper octave's five black keys as well.
   */
  private val outlines = Array(BLACKS.size) { mesh("song_black") }
  private val upperOutlines = Array(BLACKS.size) { mesh("song_black").apply { setEnabled(false) } }
  private var lanes = emptyMap<Int, SongLane>()
  private var shown: SongChart? = null
  private var activeTwoHands = false
  private var strung = false
  // Up to multi-note chords and 16th-note runs across five eighths lookahead plus grace: 32 slots.
  private val chips = Array(32) { mesh("song_note") }
  private val blackChips = Array(chips.size) { mesh("song_note_black") }
  private val leftChips = Array(chips.size) { mesh("song_note_left") }
  private val leftBlackChips = Array(chips.size) { mesh("song_note_left_black") }
  private val drawnKind = IntArray(chips.size)
  private var parallel = false
  private var way = SongWay.HUB

  /** Shapes of one kind that each drawing takes as many of as it needs: the rest are put away. */
  private inner class Pool(name: String, size: Int) {
    private val all = Array(size) { mesh(name).apply { setEnabled(false) } }
    private var used = 0
    private var taken = 0
    fun take(): GltfModelEntity? = all.getOrNull(taken)?.also { taken++ }
    /** Shows what was taken, once it has been put where it belongs. */
    fun show(shape: GltfModelEntity) { if (taken > used) shape.setEnabled(true) }
    fun drawn() {
      for (i in taken until used) all[i].setEnabled(false)
      used = taken
      taken = 0
    }
    fun clear() {
      taken = 0
      drawn()
    }
  }
  // Five eighths fit in the window. Allow extra tiles for held notes across both hands.
  // Indices: 0 = white/right-white, 1 = black/right-black, 2 = left-white, 3 = left-black.
  private var ribbons = emptyArray<Pool>()
  private var releases = emptyArray<Pool>()
  private var holds: Pool? = null
  private var barlines: Pool? = null
  private var beatlines: Pool? = null
  private var twoBarlines: Pool? = null
  private var twoBeatlines: Pool? = null
  private val drawn = IntArray(chips.size) { -1 }
  private val brackets = mesh("song_brackets")
  private val blackBrackets = mesh("song_brackets_black")
  private val rightBrackets = mesh("song_brackets_right").apply { setEnabled(false) }
  private val leftBlackBrackets = mesh("song_brackets_left_black").apply { setEnabled(false) }
  private var bracketBlack = false
  private var bracketNote = -1
  private var leftBracketNote = -1
  private var rightBracketNote = -1
  private var parkedNote = -1
  private var parkedMatched = -1
  private var parkedMotion = false
  private val fingerBadges = (1..5).associateWith { mesh("song_finger_$it") }
  private val leftFingerBadges = (1..5).associateWith { mesh("song_finger_$it").apply { setEnabled(false) } }
  /** The finger for each note, where the arrangement and the player's choice of hand give one. */
  private var fingers: List<Int?> = emptyList()
  private var badge: GltfModelEntity? = null
  private var leftBadge: GltfModelEntity? = null
  private var badgeNote = -1
  private var leftBadgeNote = -1
  private lateinit var placement: SongPlacement
  /**
   * The key to play next, lit as a whole key: the front of a white key, or the top of a black one.
   * In two-hand songs, [leftNextKeys] lights the left hand's next key in warm amber/rose simultaneously.
   * Extra pooled key lights allow within-hand chords (dyads/triads) to glow on every key at once.
   */
  private val nextKeys = arrayOf(mesh("song_key"), mesh("song_key_black"))
  private val leftNextKeys = arrayOf(
    mesh("song_key_left").apply { setEnabled(false) },
    mesh("song_key_left_black").apply { setEnabled(false) })
  private val extraNextWhite = Array(3) { mesh("song_key").apply { setEnabled(false) } }
  private val extraNextBlack = Array(3) { mesh("song_key_black").apply { setEnabled(false) } }
  private val extraLeftNextWhite = Array(3) { mesh("song_key_left").apply { setEnabled(false) } }
  private val extraLeftNextBlack = Array(3) { mesh("song_key_left_black").apply { setEnabled(false) } }
  private var litRightMidis = emptyList<Int>()
  private var litLeftMidis = emptyList<Int>()
  /** What was just played, on the key it was played on: green for the key wanted, red for another. White keys first, then black. */
  private val playedKeys = arrayOf(mesh("song_key_ok"), mesh("song_key_ok_black"), mesh("song_key_bad"), mesh("song_key_bad_black"))
  private val leftPlayedKeys = arrayOf(
    mesh("song_key_ok").apply { setEnabled(false) },
    mesh("song_key_ok_black").apply { setEnabled(false) })
  private val success = mesh("song_hit")
  private val leftSuccess = mesh("song_hit").apply { setEnabled(false) }
  private val retry = mesh("song_retry")
  private val hitPulse = KeyPulse(success, true, playedKeys, 0)
  private val leftHitPulse = KeyPulse(leftSuccess, true, leftPlayedKeys, 0)
  private val slipPulse = KeyPulse(retry, false, playedKeys, 2)

  /** Checks (one per hand in two-hand play) and a cross can overlap, even on the same frame. */
  private inner class KeyPulse(private val mark: GltfModelEntity, private val good: Boolean,
    private val lights: Array<GltfModelEntity>, private val offset: Int) {
    var midi = -1
      private set
    private var start = 0L
    private var origin = Pose()
    private var light: GltfModelEntity? = null
    private var litUntil = 0L
    private var showing = false
    // One timing outline per hand at a time. Listen, the waiting verdict and errors use the plain mark.
    private val accents = if (!good) emptyMap() else SpatialSongs.ACCENTS
      .filter { it != "song_hold" && it in models }.associateWith { mesh(it).apply { setEnabled(false) } }
    private var accent: GltfModelEntity? = null

    // Two tiny stars per hand share the milestone model. No entities are created while playing.
    private val sparks = if (good && SpatialSongs.STREAK_STAR in models)
      Array(2) { mesh(SpatialSongs.STREAK_STAR).apply { setEnabled(false) } } else emptyArray()
    private var strength = 0f
    private var sparkling = false

    private fun stopSparks() {
      if (sparkling) for (spark in sparks) spark.setEnabled(false)
      sparkling = false
      strength = 0f
    }

    private fun drawSparks(elapsed: Long, animate: Boolean) {
      if (strength == 0f) return
      if (!animate || elapsed >= 180L) return stopSparks()
      val u = elapsed.coerceAtLeast(0) / 180f
      val lift = (.003f + .009f * strength) * 4f * u * (1f - u)
      val spread = .005f + (.002f + .003f * strength) * u
      val scale = (.12f + .08f * strength) * (1f - u * u)
      for (i in sparks.indices) {
        val x = if (i == 0) -spread else spread
        val spark = sparks[i]
        // The star's centre is 30 mm along its own Y axis before scaling and turning flat.
        spark.setPose(Pose(origin.translation + Vector3(x, lift, .008f + .004f * u + .030f * scale), STAR_TILT))
        spark.setScale(scale)
        if (!sparkling) spark.setEnabled(true)
      }
      sparkling = true
    }

    private fun clearAccent() {
      stopSparks()
      accent?.setEnabled(false)
      accent = null
    }

    fun clear() {
      clearAccent()
      midi = -1
      showing = false
      mark.setEnabled(false)
      mark.setScale(1f)
      light?.setEnabled(false)
      light = null
    }

    fun show(key: Int, contact: Pose, now: Long, timing: SongRun.Mark?, phrase: Boolean, velocity: Int) {
      clearAccent()
      if (!phrase && timing == SongRun.Mark.PERFECT && sparks.isNotEmpty()) strength = velocity.coerceIn(0, 127) / 127f
      val name = when {
        phrase -> "song_phrase"
        timing == SongRun.Mark.PERFECT -> "song_perfect"
        timing == SongRun.Mark.EARLY || timing == SongRun.Mark.AHEAD -> "song_early"
        timing == SongRun.Mark.LATE || timing == SongRun.Mark.BEHIND -> "song_late"
        else -> null
      }
      if (name != null) accent = accents[name]?.apply {
        setPose(contact)
        setScale(1f)
        setEnabled(true)
      }
      midi = key
      start = now
      origin = contact
      showing = true
      mark.setPose(contact)
      mark.setScale(1f)
      mark.setEnabled(true)
      light?.setEnabled(false)
      val black = KeyShape.isBlack(key - placement.base)
      light = lights[offset + (if (black) 1 else 0)]
      litUntil = now + if (good) PLAYED_OK_MS else PLAYED_BAD_MS
      val at = placement.key(key) ?: return
      light?.setPose(Pose(at.translation + Vector3(0f, .0008f, 0f)))
      light?.setEnabled(true)
    }

    fun corrected(now: Long) {
      litUntil = minOf(litUntil, now + 160)
    }

    fun draw(now: Long, animate: Boolean) {
      if (midi < 0) return
      drawSparks(now - start, animate)
      if (light != null && now >= litUntil) {
        light?.setEnabled(false)
        light = null
      }
      if (!showing) {
        if (light == null) midi = -1
        return
      }
      if (now >= start + 230) {
        clearAccent()
        showing = false
        mark.setEnabled(false)
        mark.setScale(1f)
      } else if (animate && now > start) {
        val u = (now - start) / 230f
        // The outline expands in the key plane while the check lifts away.
        accent?.setScale(1f + .14f * (1f - (1f - u) * (1f - u)))
        val scale = if (u < .28f) 1f + .28f * sin(PI.toFloat() * (u / .28f) * .5f)
          else 1.28f - .56f * ((u - .28f) / .72f)
        mark.setScale(if (good) scale else 1f - .22f * u)
        val delta = if (good) Vector3(0f, .009f * (1f - (1f - u) * (1f - u)), 0f)
          else Vector3(.002f * sin(2f * PI.toFloat() * 3f * u) * (1f - u), 0f, 0f)
        mark.setPose(Pose(origin.translation + delta, origin.rotation))
      }
    }
  }

  private val padBySemitone = mutableMapOf<Int, GltfModelEntity>()
  private var padPulsed: GltfModelEntity? = null
  private var padPulseStart = 0L
  private var padPulseUntil = 0L
  private var leftPadPulsed: GltfModelEntity? = null
  private var leftPadPulseStart = 0L
  private var leftPadPulseUntil = 0L
  private val hub = mesh("song_hub")
  private var hubAt = Vector3.Zero
  private var hubSwell = 1f
  private var streakStars = emptyArray<GltfModelEntity>()
  private var starOrigin: Vector3? = null
  private var starsVisible = false
  private var starStart = 0L
  private var starDuration = 0L
  private var swellUntil = 0L
  private var swellMs = SWELL_MS
  private var swellBy = SWELL
  private var hurryUntil = 0L
  private var turned = 0f
  private var spunAt = 0L
  private val readout = SongReadout(activity, stop)
  private val panel = PanelEntity.create(session, readout, FloatSize2d(COMPACT_WIDTH, READOUT_WIDTH * SongReadout.H / SongReadout.W), "Song timing", parent = stage)
    .apply { rounded(READOUT_WIDTH * SongReadout.ROUND / SongReadout.W) }
  private val result = SongResult(activity, replay, next, done, practicePart)
  private val card = PanelEntity.create(session, result, FloatSize2d(RESULT_WIDTH, RESULT_WIDTH * SongResult.H / SongResult.W), "Song result", parent = stage)
    .apply { rounded(RESULT_WIDTH * SongResult.ROUND / SongResult.W) }
  private var rise = 0f

  init {
    root.setEnabled(false)
    stage.setEnabled(false)
  }

  /** Where the hub is on the [stage], in metres: the song cards go round this. */
  val hubOnStage get() = hubAt * placement.scale

  /** A song is being played, and the hub is over its keys; otherwise the wheel is up, at its own place. */
  private var playing = false

  private fun hubCenter(where: SongPlacement = placement) = when {
    playing -> if (activeTwoHands) TWO_HAND_CENTER_WHITE else SongLane.HUB_WHITE
    else -> where.wheelWhite ?: if (activeTwoHands) TWO_HAND_CENTER_WHITE else SongLane.HUB_WHITE
  }
  private fun cueCenter() = if (activeTwoHands) TWO_HAND_CENTER_WHITE else CUE_WHITE

  private fun positionStagePanels(where: SongPlacement) {
    hubAt = SongLane.hub(rise, where.gate, hubCenter(where))
    hub.setPose(Pose(hubAt, Quaternion.fromAxisAngle(Vector3.Up, turned)))
    val scale = where.scale
    val level = where.blackUp * scale
    val line = where.gate * scale
    val cueWhite = cueCenter()
    panel.setPose(Pose(Vector3(cueWhite * KeyboardSpan.FULL_SIZE_PITCH * scale,
      (cueWhite * rise + where.blackUp) * scale + CUE_UP,
      -(line + SongLane.HUB_BACK * scale + CUE_BACK)), facing(where.adjustable)))
    // How it went stands where the eyes are when the last note has landed: over the keys, just beyond the hit line.
    card.setPose(Pose(Vector3(hubAt.x * scale, hubCenter(where) * rise * scale + level + RESULT_UP, -(line + RESULT_BACK)), facing(where.adjustable)))
  }

  /** Puts the runway on the keys, with nothing of any song on it yet. */
  fun place(where: SongPlacement) {
    root.setEnabled(false)
    stage.setEnabled(false)
    panel.setEnabled(false)
    card.setEnabled(false)
    shown = null
    activeTwoHands = false
    playing = false
    lanes = emptyMap()
    strung = false
    clear()
    for (kind in marks + twoHandMarks) {
      kind.pads.forEach { it.setEnabled(false) }
      kind.rays.forEach { it.setEnabled(false) }
      kind.used = 0
    }
    relocate(where)
    root.setEnabled(true)
    stage.setEnabled(true)
  }

  /**
   * Moves the runway to [where] without clearing any song currently loaded or playing on it.
   * Used when key-learning nudges alignment mid-song so active lanes stay valid.
   */
  fun relocate(where: SongPlacement) {
    placement = where
    root.parent = where.parent
    stage.parent = where.parent
    if (where.parent === session.scene.activitySpace) refreshPhysicalOrigin() else {
      root.setPose(where.origin)
      stage.setPose(where.origin)
    }
    root.setScale(where.scale)
    rise = where.risePerKey
    positionStagePanels(where)
    for ((index, semitone) in BLACKS.withIndex()) {
      // The studio's own keys are drawn, and what is drawn on them is on them.
      if (where.adjustable) {
        outlines[index].setPose(Pose(where.landing(where.base + semitone)))
        upperOutlines[index].setPose(Pose(where.landing(where.base + semitone + 12)))
      }
      outlines[index].setEnabled(where.adjustable)
      upperOutlines[index].setEnabled(where.adjustable && shown?.spanTwoOctaves == true)
    }
    val activeChart = shown ?: return
    shown = null
    lanes(activeChart)
    val prevRight = litRightMidis
    val prevLeft = litLeftMidis
    if (prevRight.isNotEmpty() || prevLeft.isNotEmpty()) {
      litRightMidis = emptyList()
      litLeftMidis = emptyList()
      applyNextLights(prevRight, left = false)
      applyNextLights(prevLeft, left = true)
    }
    val markedBadge = badgeNote
    val markedLeftBadge = leftBadgeNote
    if (markedBadge >= 0 || markedLeftBadge >= 0) {
      badgeNote = -1
      leftBadgeNote = -1
      showFingers(activeChart, listOfNotNull(markedLeftBadge.takeIf { it >= 0 }, markedBadge.takeIf { it >= 0 }))
    }
    parkedNote = -1
    parkedMatched = -1
    bracketNote = -1
    leftBracketNote = -1
    rightBracketNote = -1
  }

  private fun clear() {
    chips.forEach { it.setEnabled(false) }
    blackChips.forEach { it.setEnabled(false) }
    leftChips.forEach { it.setEnabled(false) }
    leftBlackChips.forEach { it.setEnabled(false) }
    parkedNote = -1
    parkedMatched = -1
    drawn.fill(-1)
    drawnKind.fill(0)
    ribbons.forEach { it.clear() }
    releases.forEach { it.clear() }
    holds?.clear()
    barlines?.clear()
    beatlines?.clear()
    twoBarlines?.clear()
    twoBeatlines?.clear()
    brackets.setEnabled(false)
    blackBrackets.setEnabled(false)
    rightBrackets.setEnabled(false)
    leftBlackBrackets.setEnabled(false)
    bracketNote = -1
    bracketBlack = false
    leftBracketNote = -1
    rightBracketNote = -1
    fingerBadges.values.forEach { it.setEnabled(false) }
    leftFingerBadges.values.forEach { it.setEnabled(false) }
    fingers = emptyList()
    badge = null
    leftBadge = null
    badgeNote = -1
    leftBadgeNote = -1
    hitPulse.clear()
    leftHitPulse.clear()
    slipPulse.clear()
    clearStars()
    padPulsed?.setScale(1f)
    padPulsed = null
    leftPadPulsed?.setScale(1f)
    leftPadPulsed = null
    nextKeys.forEach { it.setEnabled(false) }
    leftNextKeys.forEach { it.setEnabled(false) }
    extraNextWhite.forEach { it.setEnabled(false) }
    extraNextBlack.forEach { it.setEnabled(false) }
    extraLeftNextWhite.forEach { it.setEnabled(false) }
    extraLeftNextBlack.forEach { it.setEnabled(false) }
    litRightMidis = emptyList()
    litLeftMidis = emptyList()
    playedKeys.forEach { it.setEnabled(false) }
    leftPlayedKeys.forEach { it.setEnabled(false) }
  }

  private fun applyNextLights(midis: List<Int>, left: Boolean) {
    if (left) {
      if (midis == litLeftMidis) return
      litLeftMidis = midis
    } else {
      if (midis == litRightMidis) return
      litRightMidis = midis
    }
    val primary = if (left) leftNextKeys else nextKeys
    val extrasW = if (left) extraLeftNextWhite else extraNextWhite
    val extrasB = if (left) extraLeftNextBlack else extraNextBlack
    var wUsed = 0
    var bUsed = 0
    for (midi in midis) {
      val at = placement.key(midi) ?: continue
      val black = KeyShape.isBlack(midi - placement.base)
      val light = if (black) {
        if (bUsed == 0) primary[1] else extrasB.getOrNull(bUsed - 1)
      } else {
        if (wUsed == 0) primary[0] else extrasW.getOrNull(wUsed - 1)
      } ?: continue
      light.setPose(at)
      light.setEnabled(true)
      if (black) bUsed++ else wUsed++
    }
    if (wUsed == 0) primary[0].setEnabled(false)
    if (bUsed == 0) primary[1].setEnabled(false)
    for (i in (wUsed - 1).coerceAtLeast(0) until extrasW.size) extrasW[i].setEnabled(false)
    for (i in (bUsed - 1).coerceAtLeast(0) until extrasB.size) extrasB[i].setEnabled(false)
  }

  /** Lights the next key(s) — including all keys of a two-hand or within-hand chord — or puts them away. */
  private fun lightNextGroup(notes: List<SongNote>) {
    val twoHands = shown?.twoHands == true
    if (!twoHands) {
      applyNextLights(emptyList(), left = true)
      applyNextLights(notes.map { placement.base + it.semitone }.distinct(), left = false)
      return
    }
    applyNextLights(notes.filter { it.hand == NoteHand.LEFT }.map { placement.base + it.semitone }.distinct(), left = true)
    applyNextLights(notes.filter { it.hand == NoteHand.RIGHT }.map { placement.base + it.semitone }.distinct(), left = false)
  }

  /** Lays out the keys a song uses: where each of its notes lands, and the string it comes down. */
  fun lanes(chart: SongChart) {
    if (chart === shown) return
    shown = chart
    val center = hubCenter()
    // From the sides, the notes are spread about the middle of the keys this song uses.
    val across = chart.lanes.map { placement.landing(placement.base + it).x }
    val middle = if (across.isEmpty()) 0f else (across.min() + across.max()) / 2f
    lanes = chart.lanes.associateWith {
      val landing = placement.landing(placement.base + it)
      SongLane(landing, rise, placement.gate, KeyShape.isBlack(it), chart.laneHand(it), center,
        if (way == SongWay.HUB) null else SongLane.fanSource(landing, middle, rise, placement.gate, way == SongWay.SWOOP), way == SongWay.SWOOP)
    }
    padPulsed?.setScale(1f)
    padPulsed = null
    leftPadPulsed?.setScale(1f)
    leftPadPulsed = null
    padBySemitone.clear()
    val active = if (chart.twoHands) twoHandMarks else marks
    val inactive = if (chart.twoHands) marks else twoHandMarks
    for (kind in inactive) {
      kind.pads.forEach { it.setEnabled(false) }
      kind.rays.forEach { it.setEnabled(false) }
      kind.used = 0
    }
    for (kind in active) {
      val mine = lanes.entries.filter { it.value.black == kind.black && it.value.hand == kind.hand }
      for (index in kind.pads.indices) {
        val entry = mine.getOrNull(index)
        val lane = entry?.value
        if (lane != null) {
          kind.pads[index].setPose(Pose(lane.landing))
          kind.pads[index].setScale(1f)
          kind.rays[index].setPose(Pose(lane.landing, lane.turn))
          kind.rays[index].setScale(lane.scale)
          padBySemitone[entry.key] = kind.pads[index]
        }
        kind.pads[index].setEnabled(lane != null)
      }
      kind.used = mine.size
    }
    for (outline in upperOutlines) outline.setEnabled(placement.adjustable && chart.spanTwoOctaves)
    string()
  }

  /**
   * The strings from the hub down to the keys are there while a song is played. At the wheel they would
   * run through the card at the front, and the keys of the song chosen are marked without them.
   */
  private fun string() {
    for (kind in marks + twoHandMarks) for (index in kind.rays.indices) kind.rays[index].setEnabled(strung && index < kind.used)
  }

  /** Allocate the optional path once, while the player is choosing a pace. */
  fun prepareParallel() {
    if (ribbons.isNotEmpty()) return
    ribbons = arrayOf(
      Pool("song_ribbon", 5 + chips.size), Pool("song_ribbon_black", 5 + chips.size),
      Pool("song_ribbon_left", 5 + chips.size), Pool("song_ribbon_left_black", 5 + chips.size))
    releases = arrayOf(
      Pool("song_release", chips.size), Pool("song_release_black", chips.size),
      Pool("song_release_left", chips.size), Pool("song_release_left_black", chips.size))
    if ("song_hold" in models) holds = Pool("song_hold", 20)
    barlines = Pool("song_barline", 3)
    beatlines = Pool("song_beatline", 6)
    twoBarlines = Pool("song_barline_two", 3)
    twoBeatlines = Pool("song_beatline_two", 6)
    if (SpatialSongs.STREAK_STAR in models) {
      streakStars = Array(2) { mesh(SpatialSongs.STREAK_STAR).apply { setEnabled(false) } }
    }
  }

  /** A song is about to be played: its keys laid out, its first finger shown, and the cue at the player’s edge. */
  fun begin(chart: SongChart, hand: SongHand, parallel: Boolean, showMap: Boolean = false, way: SongWay = SongWay.HUB) {
    if (parallel) prepareParallel()
    this.parallel = parallel
    this.way = if (parallel) SongWay.HUB else way
    activeTwoHands = chart.spanTwoOctaves
    playing = true
    positionStagePanels(placement)
    // The hub and its strings are for notes that come out of the hub.
    hub.setEnabled(!parallel && way == SongWay.HUB)
    strung = !parallel && way == SongWay.HUB
    shown = null
    lanes(chart)
    string()
    clear()
    fingers = chart.notes.indices.map { if (hand == SongHand.NONE) null else chart.finger(it, hand == SongHand.RIGHT) }
    // The opening finger(s) are there through the count-in.
    val openingGroup = openingIndices(chart)
    showFingers(chart, openingGroup)
    card.setEnabled(false)
    if (readout.keyMap(showMap)) {
      val width = if (showMap) READOUT_WIDTH else COMPACT_WIDTH
      panel.size = FloatSize2d(width, READOUT_WIDTH * SongReadout.H / SongReadout.W)
    }
    panel.setEnabled(true)
  }

  /** Back to choosing: the keys of the chosen melody stay laid out, and everything of the song that was played goes. */
  fun browse() {
    parallel = false
    val wide = activeTwoHands
    val moved = wide || playing
    activeTwoHands = false
    playing = false
    if (moved) positionStagePanels(placement)
    if (wide) {
      val current = shown
      if (current != null) {
        shown = null
        lanes(current)
      }
    }
    hub.setEnabled(true)
    strung = false
    string()
    clear()
    panel.setEnabled(false)
    card.setEnabled(false)
  }

  fun label(title: String, detail: String, chart: SongChart, group: List<Int>, mark: SongRun.Mark? = null, progress: Float = -1f) =
    readout.show(title, detail, chart, group, SongReadout.toneOf(mark), progress)

  /** The colour the upper line of the cue is in. */
  val labelTone get() = readout.tone

  /**
   * The song is over: shows how it went, with Again, optional weak Part, what comes next and Songs to tap.
   *
   * @param stars the stars it was played for, or -1 where none are given.
   */
  fun finished(headline: String, result: String, stars: Int, next: String, practicePart: String? = null) {
    clear()
    // The strings run through where the result stands.
    strung = false
    string()
    panel.setEnabled(false)
    this.result.ask(shown?.id.orEmpty(), headline, result, stars, next, practicePart)
    card.setEnabled(true)
  }

  private fun activeBracket(black: Boolean): GltfModelEntity = if (black) blackBrackets else brackets

  private fun twoHandBracket(lane: SongLane): GltfModelEntity = when {
    lane.hand == NoteHand.LEFT && lane.black -> leftBlackBrackets
    lane.hand == NoteHand.LEFT -> brackets
    lane.black -> blackBrackets
    else -> rightBrackets
  }

  private fun openingIndices(chart: SongChart): List<Int> {
    if (chart.notes.isEmpty()) return emptyList()
    val eighth = chart.notes[0].eighth
    return chart.notes.indices.takeWhile { chart.notes[it].eighth == eighth }
  }

  /** The song waits for the player to be ready: the opening key(s) are marked, and nothing moves yet. */
  fun ready(chart: SongChart) {
    brackets.setEnabled(false)
    blackBrackets.setEnabled(false)
    rightBrackets.setEnabled(false)
    leftBlackBrackets.setEnabled(false)
    val opening = openingIndices(chart)
    if (!chart.twoHands) {
      val first = lane(chart.notes[0])
      bracketBlack = first.black
      activeBracket(first.black).apply {
        setPose(Pose(first.landing + Vector3(0f, .001f, 0f)))
        setScale(bracketSize(first))
        setEnabled(true)
      }
      bracketNote = READY
    } else {
      leftBracketNote = -1
      rightBracketNote = -1
      for (idx in opening) {
        val lane = lane(chart.notes[idx])
        twoHandBracket(lane).apply {
          setPose(Pose(lane.landing + Vector3(0f, .001f, 0f)))
          setScale(bracketSize(lane))
          setEnabled(true)
        }
        if (lane.hand == NoteHand.LEFT) leftBracketNote = READY else rightBracketNote = READY
      }
    }
    lightNextGroup(opening.map { chart.notes[it] })
  }

  private fun lane(note: SongNote) = lanes.getValue(note.semitone)

  private fun laneKind(lane: SongLane) = (if (lane.hand == NoteHand.LEFT) 2 else 0) + (if (lane.black) 1 else 0)

  /** The brackets close on the bar of a white key; that of a black key is narrower. */
  private fun bracketSize(lane: SongLane) = if (lane.black) BLACK_BRACKETS else 1f

  /** Lays finger number(s) on their key(s), just this side of where each note lands, or puts them away. */
  private fun showFingers(chart: SongChart, indices: List<Int>) {
    if (!chart.twoHands) {
      if (leftBadge != null) {
        leftBadge?.setEnabled(false)
        leftBadge = null
        leftBadgeNote = -1
      }
      val note = indices.firstOrNull() ?: -1
      if (note == badgeNote) return
      badgeNote = note
      val next = fingers.getOrNull(note)?.let { fingerBadges.getValue(it) }
      if (next !== badge) badge?.setEnabled(false)
      badge = next
      next?.apply {
        setPose(Pose(lane(chart.notes[note]).landing + Vector3(0f, .003f, BADGE)))
        setEnabled(true)
      }
      return
    }
    val lIdx = indices.firstOrNull { chart.notes[it].hand == NoteHand.LEFT } ?: -1
    if (lIdx != leftBadgeNote) {
      leftBadgeNote = lIdx
      val next = fingers.getOrNull(lIdx)?.let { leftFingerBadges.getValue(it) }
      if (next !== leftBadge) leftBadge?.setEnabled(false)
      leftBadge = next
      next?.apply {
        setPose(Pose(lane(chart.notes[lIdx]).landing + Vector3(0f, .003f, BADGE)))
        setEnabled(true)
      }
    }
    val rIdx = indices.firstOrNull { chart.notes[it].hand == NoteHand.RIGHT } ?: -1
    if (rIdx != badgeNote) {
      badgeNote = rIdx
      val next = fingers.getOrNull(rIdx)?.let { fingerBadges.getValue(it) }
      if (next !== badge) badge?.setEnabled(false)
      badge = next
      next?.apply {
        setPose(Pose(lane(chart.notes[rIdx]).landing + Vector3(0f, .003f, BADGE)))
        setEnabled(true)
      }
    }
  }

  /** Fill the visible interval with at most five eighths of reusable geometry plus partial end tiles. */
  private fun drawRibbons(run: SongRun, now: Long) {
    val window = run.approachMs.toFloat()
    val startIndex = if (run.chart.twoHands || run.chart.hasWithinHandChords) 0 else (run.nextExpired - 1).coerceAtLeast(0)
    for (i in startIndex until run.due.size) {
      val start = (run.ribbonStart(i) - now) / window
      if (start >= 1f) break
      if (i < run.nextExpired && !run.hit(i)) continue
      val release = run.ribbonEnd(i)
      val end = (release - now) / window
      val note = run.chart.notes[i]
      var nextSame = i + 1
      while (nextSame < run.due.size && (run.chart.notes[nextSame].hand != note.hand || run.chart.notes[nextSame].eighth == note.eighth)) nextSame++
      val joinsRepeat = nextSame < run.due.size && run.chart.notes[nextSame].semitone == note.semitone &&
        release >= run.ribbonStart(nextSame) - 1L
      // Cut a notch in the body where two strikes on the same lane meet. Keep the cap exactly on time.
      val far = (if (joinsRepeat) end - TILE / 6f else end).coerceAtMost(1f)
      var near = if (run.hit(i)) 0f else start.coerceAtLeast(0f)
      if (end <= near) continue
      val lane = lane(note)
      val kind = laneKind(lane)
      while (far - near > .0001f) {
        val span = minOf(TILE, far - near)
        val tile = ribbons[kind].take() ?: break
        tile.setPose(lane.parallelAt(near))
        tile.setScale(span / TILE)
        ribbons[kind].show(tile)
        // Keep the hand-coloured rails visible. Only the struck length drains in mint.
        if (run.hit(i) && note.length >= run.chart.beatUnits) {
          val pool = holds
          pool?.take()?.let { core ->
            val edge = lane.parallelAt(near)
            core.setPose(Pose(edge.translation + Vector3(0f, .0008f, 0f), edge.rotation))
            core.setScale(span / TILE)
            pool.show(core)
          }
        }
        near += span
      }
      // A note that extends beyond the horizon has no visible release edge yet.
      if (end <= 1f) releases[kind].take()?.let { cap ->
        val edge = lane.parallelAt(end)
        cap.setPose(Pose(edge.translation + Vector3(0f, .0007f, 0f), edge.rotation))
        releases[kind].show(cap)
      }
    }
    ribbons.forEach { it.drawn() }
    releases.forEach { it.drawn() }
    holds?.drawn()
  }

  /** Bar and beat dividers sliding down the parallel runway across all white keys beneath notes and ribbons. */
  private fun drawBeats(run: SongRun, now: Long) {
    val wide = run.chart.spanTwoOctaves
    val barPool = (if (wide) twoBarlines else barlines) ?: return
    val beatPool = (if (wide) twoBeatlines else beatlines) ?: return
    if (wide) {
      barlines?.clear()
      beatlines?.clear()
    } else {
      twoBarlines?.clear()
      twoBeatlines?.clear()
    }
    val baseAt = Vector3(0f, placement.whiteUp - .0006f, -placement.gate)
    val beatTurn = if (rise == 0f) SongLane.PARALLEL_TILT else SongLane.PARALLEL_TILT *
      Quaternion.fromEulerAngles(0f, 0f, Math.toDegrees(atan2(rise.toDouble(), KeyboardSpan.FULL_SIZE_PITCH.toDouble())).toFloat())
    val window = run.approachMs.toFloat()
    run.visibleBeats(now) { remaining, isBar ->
      val progress = remaining / window
      val pool = if (isBar) barPool else beatPool
      val entity = pool.take() ?: return@visibleBeats
      entity.setPose(Pose(baseAt + SongLane.PARALLEL_TRAVEL * progress, beatTurn))
      pool.show(entity)
    }
    barPool.drawn()
    beatPool.drawn()
  }

  /** The shape in a slot: right/single white, right/single black, left white, or left black. */
  private fun chip(slot: Int) = when (drawnKind[slot]) {
    1 -> blackChips[slot]
    2 -> leftChips[slot]
    3 -> leftBlackChips[slot]
    else -> chips[slot]
  }

  private fun drawPadPulse(now: Long, animate: Boolean) {
    val activePad = padPulsed
    if (activePad != null) {
      if (now >= padPulseUntil || !animate) {
        activePad.setScale(1f)
        padPulsed = null
      } else if (now > padPulseStart) {
        val u = ((now - padPulseStart).toFloat() / (padPulseUntil - padPulseStart).coerceAtLeast(1L)).coerceIn(0f, 1f)
        activePad.setScale(1f + .22f * (1f - u) * (1f - u))
      }
    }
    val activeLeftPad = leftPadPulsed
    if (activeLeftPad != null) {
      if (now >= leftPadPulseUntil || !animate) {
        activeLeftPad.setScale(1f)
        leftPadPulsed = null
      } else if (now > leftPadPulseStart) {
        val u = ((now - leftPadPulseStart).toFloat() / (leftPadPulseUntil - leftPadPulseStart).coerceAtLeast(1L)).coerceIn(0f, 1f)
        activeLeftPad.setScale(1f + .22f * (1f - u) * (1f - u))
      }
    }
  }

  fun draw(run: SongRun, now: Long, animate: Boolean) {
    hitPulse.draw(now, animate)
    leftHitPulse.draw(now, animate)
    slipPulse.draw(now, animate)
    drawStars(now, animate)
    drawPadPulse(now, animate)
    // The clock keeps time and accepts input while Step waits. The notes stay put on the compositor.
    if (run.waiting && parkedNote == run.nextExpired && parkedMatched == run.matched && parkedMotion == animate) return
    parkedNote = if (run.waiting) run.nextExpired else -1
    parkedMatched = if (run.waiting) run.matched else -1
    parkedMotion = animate
    if (parallel) {
      drawRibbons(run, now)
      drawBeats(run, now)
    }
    for (slot in chips.indices) {
      val i = drawn[slot]
      if (i >= 0 && (run.hit(i) || i < run.nextExpired)) {
        chip(slot).setEnabled(false)
        drawn[slot] = -1
      }
    }
    var next = -1
    var nextLeft = -1
    var nextRight = -1
    val finalBeat = run.straightTimeFor(run.chart.beatUnits)
    val fromFar = !parallel && way != SongWay.HUB
    val approach = if (fromFar) run.farApproachMs else run.approachMs
    // Notes from far back are already on their way as a song starts: those grow into view where they are.
    val arriving = if (!animate || !fromFar) 1f else ((now - run.started).toFloat() / ARRIVE_MS).coerceIn(.3f, 1f)
    // No more notes at once than there are shapes: a slot belongs to the nearest note that uses it.
    for (i in run.nextExpired until minOf(run.due.size, run.nextExpired + chips.size)) {
      val remaining = run.due[i] - now
      if (remaining > approach) break
      if (run.hit(i)) continue
      val note = run.chart.notes[i]
      // Whichever way the notes come, the brackets close on the next note(s) over their last beat.
      if (remaining <= finalBeat) {
        if (next < 0) next = i
        if (run.chart.twoHands) {
          if (note.hand == NoteHand.LEFT && nextLeft < 0) nextLeft = i
          if (note.hand == NoteHand.RIGHT && nextRight < 0) nextRight = i
        }
      }
      val slot = i % chips.size
      val progress = remaining.toFloat() / approach
      val lane = lane(note)
      val kind = laneKind(lane)
      if (drawn[slot] != i) {
        if (drawn[slot] >= 0) chip(slot).setEnabled(false)
        drawnKind[slot] = kind
      }
      val chip = chip(slot)
      chip.setPose(if (parallel) lane.parallelAt(progress) else lane.at(progress))
      // A note grows as it comes out of the hub.
      chip.setScale(when {
        parallel -> .70f
        animate && progress > EMERGING -> minOf(arriving, .3f + .7f * (1f - progress) / (1f - EMERGING))
        else -> arriving
      })
      if (drawn[slot] != i) {
        chip.setEnabled(true)
        drawn[slot] = i
        // The hub swells as each note leaves it.
        if (progress > .5f) swell(now)
      }
    }
    val countBeats = run.countdown(now)
    if (!run.chart.twoHands) {
      rightBrackets.setEnabled(false)
      leftBlackBrackets.setEnabled(false)
      if (next >= 0 || (countBeats > 0 && run.due.isNotEmpty())) {
        val target = if (next >= 0) next else READY
        val noteIdx = if (next >= 0) next else 0
        val lane = lane(run.chart.notes[noteIdx])
        if (target != bracketNote || lane.black != bracketBlack) {
          brackets.setEnabled(false)
          blackBrackets.setEnabled(false)
          bracketBlack = lane.black
          activeBracket(lane.black).apply {
            setPose(Pose(lane.landing + Vector3(0f, .001f, 0f)))
            setEnabled(true)
          }
          bracketNote = target
        }
        val scale = if (next >= 0) {
          val remaining = ((run.due[next] - now).toFloat() / finalBeat).coerceIn(0f, 1f)
          if (animate) .86f + .50f * remaining else 1f
        } else {
          val phase = ((run.firstBeat - now).coerceAtLeast(0L) % finalBeat).toFloat() / finalBeat
          if (animate) 1f + .32f * phase else 1f
        }
        activeBracket(lane.black).setScale(bracketSize(lane) * scale)
      } else if (bracketNote != -1) {
        brackets.setEnabled(false)
        blackBrackets.setEnabled(false)
        bracketNote = -1
      }
    } else {
      val opening = if (countBeats > 0) openingIndices(run.chart) else emptyList()
      val lIdx = if (nextLeft >= 0) nextLeft else opening.firstOrNull { run.chart.notes[it].hand == NoteHand.LEFT } ?: -1
      val rIdx = if (nextRight >= 0) nextRight else opening.firstOrNull { run.chart.notes[it].hand == NoteHand.RIGHT } ?: -1
      val lTarget = if (nextLeft >= 0) nextLeft else if (lIdx >= 0) READY else -1
      val rTarget = if (nextRight >= 0) nextRight else if (rIdx >= 0) READY else -1
      if (lTarget >= 0) {
        val lane = lane(run.chart.notes[lIdx])
        if (lTarget != leftBracketNote) {
          brackets.setEnabled(false)
          leftBlackBrackets.setEnabled(false)
          twoHandBracket(lane).apply {
            setPose(Pose(lane.landing + Vector3(0f, .001f, 0f)))
            setEnabled(true)
          }
          leftBracketNote = lTarget
        }
        val scale = if (nextLeft >= 0) {
          val remaining = ((run.due[nextLeft] - now).toFloat() / finalBeat).coerceIn(0f, 1f)
          if (animate) .86f + .50f * remaining else 1f
        } else {
          val phase = ((run.firstBeat - now).coerceAtLeast(0L) % finalBeat).toFloat() / finalBeat
          if (animate) 1f + .32f * phase else 1f
        }
        twoHandBracket(lane).setScale(bracketSize(lane) * scale)
      } else if (leftBracketNote != -1) {
        brackets.setEnabled(false)
        leftBlackBrackets.setEnabled(false)
        leftBracketNote = -1
      }
      if (rTarget >= 0) {
        val lane = lane(run.chart.notes[rIdx])
        if (rTarget != rightBracketNote) {
          rightBrackets.setEnabled(false)
          blackBrackets.setEnabled(false)
          twoHandBracket(lane).apply {
            setPose(Pose(lane.landing + Vector3(0f, .001f, 0f)))
            setEnabled(true)
          }
          rightBracketNote = rTarget
        }
        val scale = if (nextRight >= 0) {
          val remaining = ((run.due[nextRight] - now).toFloat() / finalBeat).coerceIn(0f, 1f)
          if (animate) .86f + .50f * remaining else 1f
        } else {
          val phase = ((run.firstBeat - now).coerceAtLeast(0L) % finalBeat).toFloat() / finalBeat
          if (animate) 1f + .32f * phase else 1f
        }
        twoHandBracket(lane).setScale(bracketSize(lane) * scale)
      } else if (rightBracketNote != -1) {
        rightBrackets.setEnabled(false)
        blackBrackets.setEnabled(false)
        rightBracketNote = -1
      }
    }
    // The finger number(s) and key light(s) move on as soon as each note has been played or has gone by.
    val upcoming = run.upcomingGroup()
    showFingers(run.chart, upcoming)
    lightNextGroup(upcoming.map { run.chart.notes[it] })
  }

  /** The hub turns all the while, faster when [hurry] is called or on a [hot] streak, and swells as a note leaves it. */
  fun spin(now: Long, animate: Boolean, hot: Boolean = false) {
    val passed = (now - spunAt).coerceIn(0, 100)
    spunAt = now
    if (animate && !parallel) {
      val speed = when {
        now < hurryUntil -> HURRY
        hot -> STREAK_TURN
        else -> TURN
      }
      turned = (turned + passed * speed) % 360f
      hub.setPose(Pose(hubAt, Quaternion.fromAxisAngle(Vector3.Up, turned)))
    }
    val swell = if (animate && !parallel && now < swellUntil) 1f + swellBy * (swellUntil - now) / swellMs else 1f
    if (swell != hubSwell) {
      hubSwell = swell
      hub.setScale(swell)
    }
  }

  /** The songs are being turned through: the hub goes round with them. */
  fun hurry(now: Long) { hurryUntil = now + 450 }

  /** The hub swells for a moment: a note has left it, or one of a song's opening notes has sounded. */
  fun swell(now: Long) {
    // Not while it is still cheering: that is the larger of the two, and the longer.
    if (swellBy > SWELL && now < swellUntil) return
    swellBy = SWELL
    swellMs = SWELL_MS
    swellUntil = now + SWELL_MS
  }

  /** Another ten in a row. Measured keys already have their own celebration. */
  fun cheer(now: Long, midi: Int, beatMs: Long) {
    if (!parallel) {
      swellBy = CHEER
      swellMs = CHEER_MS
      swellUntil = now + CHEER_MS
    } else if (placement.shape == KeyShape.STUDIO && streakStars.isNotEmpty()) {
      starOrigin = placement.contact(midi)?.translation ?: return
      starStart = now
      starsVisible = false
      starDuration = minOf(CHEER_MS, beatMs)
    }
  }

  private fun clearStars() {
    if (starOrigin == null) return
    starOrigin = null
    for (star in streakStars) star.setEnabled(false)
  }

  /** Two stars on the player's side of the check, away from the next falling note. */
  private fun drawStars(now: Long, animate: Boolean) {
    val origin = starOrigin ?: return
    val elapsed = now - starStart
    if (elapsed >= starDuration) return clearStars()
    if (!animate && starsVisible) return
    val u = if (animate) elapsed.toFloat() / starDuration else .4f
    val spread = .0045f + .0035f * (1f - (1f - u) * (1f - u))
    val scale = .36f * minOf(1f, (1f - u) * 3f)
    // The centre of the existing star sits 30 mm up its local Y axis. Lay it flat like the check.
    val centre = origin + Vector3(0f, .003f * u, .014f + .030f * scale)
    for (i in streakStars.indices) {
      val star = streakStars[i]
      star.setPose(Pose(centre + Vector3(if (i == 0) -spread else spread, 0f, 0f), STAR_TILT))
      star.setScale(scale)
      if (!starsVisible) star.setEnabled(true)
    }
    starsVisible = true
  }

  fun feedback(midi: Int, good: Boolean, now: Long, timing: SongRun.Mark? = null, phrase: Boolean = false, velocity: Int = 0) {
    val contact = placement.contact(midi) ?: return
    val leftHand = good && shown?.twoHands == true && midi - placement.base < 12
    val targetPulse = when {
      !good -> slipPulse
      leftHand -> leftHitPulse
      else -> hitPulse
    }
    if (good) {
      if (slipPulse.midi == midi) slipPulse.clear() else slipPulse.corrected(now)
    } else {
      if (hitPulse.midi == midi) hitPulse.clear()
      if (leftHitPulse.midi == midi) leftHitPulse.clear()
    }
    targetPulse.show(midi, contact, now, timing, phrase, velocity)
    val pad = padBySemitone[midi - placement.base]
    if (leftHand) {
      leftPadPulsed?.setScale(1f)
      leftPadPulsed = pad
      leftPadPulseStart = now
      leftPadPulseUntil = now + 180
    } else if (good || pad === padPulsed) {
      padPulsed?.setScale(1f)
      padPulsed = if (good) pad else null
      padPulseStart = now
      padPulseUntil = now + 180
    } else if (!good && pad === leftPadPulsed) {
      leftPadPulsed?.setScale(1f)
      leftPadPulsed = null
    }
  }

  /** Calibration lives in perception space. Moving the parent keeps the entire running phrase aligned. */
  fun refreshPhysicalOrigin() {
    val scene = session.scene
    if (root.parent !== scene.activitySpace || !::placement.isInitialized) return
    val at = scene.perceptionSpace.transformPoseTo(placement.origin, scene.activitySpace)
    if (root.getPose() != at) {
      root.setPose(at)
      stage.setPose(at)
    }
  }

  fun hide() {
    hitPulse.clear()
    leftHitPulse.clear()
    slipPulse.clear()
    clearStars()
    holds?.clear()
    root.parent = null
    stage.parent = null
  }

  companion object {
    /** No single-line melody uses more keys than this, nor more white keys or black keys than these. */
    const val WHITE_LANES = 8 // C through the next C
    const val BLACK_LANES = 5
    const val LANES = WHITE_LANES + BLACK_LANES
    /** Two-hand and two-octave arrangements span two full octaves: fourteen white keys and ten black keys. */
    const val TWO_HAND_WHITE_LANES = 14
    const val TWO_HAND_BLACK_LANES = 10
    const val TWO_HAND_LANES = TWO_HAND_WHITE_LANES + TWO_HAND_BLACK_LANES
    /** Halfway across the fourteen white keys (C through B an octave above) for two-hand songs. */
    const val TWO_HAND_CENTER_WHITE = 6.5f
    /** The black keys of an octave, in semitones from its C. */
    private val BLACKS = intArrayOf(1, 3, 6, 8, 10)
    private const val BLACK_BRACKETS = .8f
    /** The finger number lies this far towards the player from where its note lands, past the rails a late note slides between. */
    const val BADGE = .046f
    const val READOUT_WIDTH = .208f
    const val COMPACT_WIDTH = READOUT_WIDTH * SongReadout.COMPACT_W / SongReadout.W
    const val RESULT_WIDTH = .220f
    /** What is read is turned up to face a player who looks down on the keys. */
    /** A little further back than the console, which is higher: 48 degrees for a head in the usual place. */
    val FACING: Quaternion get() = Quaternion.fromEulerAngles(-(PanelLean.degrees + 3f), 0f, 0f)
    fun facing(adjustable: Boolean): Quaternion = if (adjustable) FACING else Quaternion.fromEulerAngles(-(KeyboardSpan.LEAN + 3f), 0f, 0f)
    /** Halfway across the eight white keys from C through the next C. */
    const val CUE_WHITE = 3.5f
    /** Clearance from the far end of the approach. */
    const val CUE_UP = .025f
    const val CUE_BACK = .030f
    const val RESULT_UP = .050f
    const val RESULT_BACK = .055f
    private const val TILE = 1f / 5f
    private const val READY = -2
    /** The part of its way that a note spends growing out of the hub. */
    private const val EMERGING = .88f
    private const val ARRIVE_MS = 400f
    private const val SWELL_MS = 180L
    private const val SWELL = .3f
    private val STAR_TILT = Quaternion.fromEulerAngles(-90f, 0f, 0f)
    private const val CHEER_MS = 420L
    private const val CHEER = .8f
    /** How long the key that was played stays lit: a wrong one for longer, to be seen beside the one wanted. */
    const val PLAYED_OK_MS = 260L
    const val PLAYED_BAD_MS = 520L
    /** Degrees a millisecond. */
    private const val TURN = .04f
    private const val STREAK_TURN = .095f
    private const val HURRY = .5f
  }
}
