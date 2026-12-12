package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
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
 * @param blackUp how far the tops of the black keys are above the origin. Up there the hit line is
 * among the black keys, and a white key is a narrow strip between them, not under the middle of its
 * own front: what is drawn at the hit line floats level with the black keys, where it is seen whole,
 * and over the strip of its key that shows there, which [shape] knows.
 * @param adjustable whether the keys were measured, so that the player may want to move the line.
 */
internal data class SongPlacement(val parent: Entity, val origin: Pose, val scale: Float, val base: Int, val risePerKey: Float,
  val midiRange: IntRange, val gate: Float, val blackUp: Float, val adjustable: Boolean, val shape: KeyShape = KeyShape.PIANO) {
  /** How far along the keys a key is where its notes land, in white keys from the middle of the C the song starts on. */
  fun across(midi: Int) = shape.tail(midi - base)

  /** How far up the keys the notes of a key land: black keys have a row of their own, behind the white keys' line. */
  fun up(midi: Int) = if (KeyShape.isBlack(midi - base)) gate + BLACK_BACK else gate

  /** Where the notes of a key land. */
  fun landing(midi: Int): Vector3 {
    val along = across(midi)
    return Vector3(along * KeyboardSpan.FULL_SIZE_PITCH, along * risePerKey + blackUp, -up(midi))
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
     */
    fun physical(session: Session, span: KeyboardSpan, hand: SongHand = SongHand.NONE): SongPlacement {
      val (low, high) = span.ends
      val scale = span.keyScale
      val starts = span.first..span.last - REACH step 7
      val startWhite = when (hand) {
        SongHand.LEFT -> starts.first
        SongHand.RIGHT -> starts.last
        SongHand.NONE -> starts.minBy { abs(it + SongLane.HUB_WHITE - span.cardAt) }
      }
      val at = span.at(startWhite) + span.surfaceUp * (.006f * scale)
      val scene = session.scene
      val pose = Pose(at, span.plane)
      return SongPlacement(scene.activitySpace, pose, scale, StudioKeys.semitoneOfWhite(startWhite),
        (high.tip.y - low.tip.y) / (span.last - span.first) / scale, low.midi..high.midi, GATE, .012f / scale, true)
    }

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
  val origin = end - timeFor(chart.eighths)
  val spacing = chart.meter.eighthsPerBeat
  val position = ((now - origin).coerceAtLeast(0L) * bpm * spacing / 60_000).toInt()
  val first = position - (position - chart.pickup).mod(spacing)
  for (e in first..chart.eighths step spacing) {
    if (e < 0) continue
    val remaining = origin + timeFor(e) - now
    if (remaining > approachMs) break
    if (remaining >= 0) draw(remaining, (e - chart.pickup).mod(chart.meter.eighths) == 0)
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
internal class SongLane(val landing: Vector3, rise: Float, gate: Float, val black: Boolean = false) {
  /** The way of the notes of the white key [white] keys along, landing on the hit line [lift] above it. */
  constructor(white: Float, rise: Float, gate: Float, lift: Float) :
    this(Vector3(white * KeyboardSpan.FULL_SIZE_PITCH, white * rise + lift, -gate), rise, gate)

  private val travel = landing - hub(rise, gate)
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
    if (progress <= 0f) return Pose(landing + Vector3(0f, 0f, -progress * HUB_BACK), Quaternion.Identity)
    val p = progress.coerceAtMost(1f)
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

    fun hub(rise: Float, gate: Float) =
      Vector3(HUB_WHITE * KeyboardSpan.FULL_SIZE_PITCH, HUB_WHITE * rise + HUB_UP, -(gate + HUB_BACK))

    /** Turned [yaw] to the right about the vertical and then nose down by [dive], both in radians: +Z goes where a note is headed. */
    fun turned(yaw: Float, dive: Float): Quaternion =
      Quaternion.fromAxisAngle(Vector3.Up, Math.toDegrees(yaw.toDouble()).toFloat()) *
        Quaternion.fromAxisAngle(Vector3.Right, Math.toDegrees(dive.toDouble()).toFloat())
  }
}

/**
 * What is said while a song is played: how it goes on top, and under it, large, the key that comes next.
 * At its left that key is shown on a small keyboard, gold for a white key and violet for a black one, as
 * its bar on the keys is: which key it is can be told there whatever the eye makes of the keys themselves.
 * Its right-hand end is a place to tap to stop the song. Drawn at panel resolution; the two lines are also
 * exposed to accessibility as ordinary text.
 */
private class SongReadout(context: Context, stop: () -> Unit) : FrameLayout(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private var top = ""
  private var bottom = ""
  private var key = NO_KEY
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

  /** @param key the key that comes next, in semitones from the C the song starts on, or [NO_KEY]. */
  fun show(top: String, bottom: String, key: Int = NO_KEY, tone: Int = CALM, progress: Float = -1f) {
    val p = if (progress >= 0f) progress.coerceIn(0f, 1f) else -1f
    if (this.top == top && this.bottom == bottom && this.key == key && this.tone == tone && this.progress == p) return
    this.tone = tone
    this.top = top
    this.bottom = bottom
    this.key = key
    this.progress = p
    contentDescription = "$top. $bottom"
    invalidate()
  }

  private fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    while (ink.measureText(text) > room && ink.textSize > 15f) ink.textSize -= 1f
  }

  /** An octave and the C above it, which is as far as any melody goes, with the next key lit. */
  private fun drawKeys(canvas: Canvas) {
    val left = 16f
    val width = 15.2f
    val top = 14f
    val bottom = 84f
    ink.style = Paint.Style.FILL
    for (white in 0..7) {
      val semitone = StudioKeys.semitoneOfWhite(white)
      val x0 = left + white * width + 1f
      val x1 = left + (white + 1) * width - 1f
      ink.color = if (semitone == key) GOLD else Color.rgb(162, 188, 198)
      canvas.drawRoundRect(x0, top, x1, bottom, 2.5f, 2.5f, ink)
      if (semitone == key) {
        ink.color = Color.argb(120, 255, 255, 255)
        canvas.drawRoundRect(x0 + 1.5f, top + 2f, x1 - 1.5f, bottom - 4f, 1.5f, 1.5f, ink)
      }
    }
    val black = KeyShape.PIANO.blackWidth * width
    for (semitone in 0..11) {
      if (!KeyShape.isBlack(semitone)) continue
      val x = left + (KeyShape.PIANO.tail(semitone) + .5f) * width
      // Dark is not there on see-through glasses: a black key is the gap it leaves in the white ones, and its edge.
      ink.style = Paint.Style.FILL
      ink.color = if (semitone == key) VIOLET else Color.rgb(10, 22, 28)
      canvas.drawRect(x - black / 2 - 1f, top - 1f, x + black / 2 + 1f, top + 43f, ink)
      if (semitone == key) continue
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 1.2f
      ink.color = Color.rgb(108, 72, 168)
      canvas.drawRect(x - black / 2, top, x + black / 2, top + 42f, ink)
    }
    ink.style = Paint.Style.FILL
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    canvas.save()
    canvas.scale(width / units, height / H)
    ink.textAlign = Paint.Align.LEFT
    ink.style = Paint.Style.FILL
    ink.color = KeyboardPromptView.CARD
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
    ink.color = tone
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val from = if (showMap) 152f else 18f
    val room = stopLeft - 14f - from
    fit(top, 26f, room)
    canvas.drawText(top, from, 35f, ink)
    ink.typeface = bold
    fit(bottom, 39f, room)
    ink.style = Paint.Style.FILL
    ink.color = Color.WHITE
    canvas.drawText(bottom, from, 80f, ink)
    // Sleek bottom song-progress micro-bar.
    if (progress >= 0f) {
      val barRight = stopLeft - 14f
      val barY = H - 9.5f
      ink.color = ColorUtils.setAlphaComponent(Color.WHITE, 36)
      canvas.drawRoundRect(from, barY, barRight, barY + 3.8f, 2f, 2f, ink)
      val fillRight = from + (barRight - from) * progress
      if (fillRight > from + 2f) {
        ink.color = if (progress >= .99f) KeyboardPromptView.MINT else CALM
        canvas.drawRoundRect(from, barY, fillRight, barY + 3.8f, 2f, 2f, ink)
        ink.color = Color.WHITE
        canvas.drawCircle(fillRight, barY + 1.9f, 2.4f, ink)
      }
    }
    // Stop: an outlined square at the right-hand end with shape-matched hover/press highlight.
    val stopHovered = stop.isHovered
    val stopPressed = stop.isPressed
    val quiet = Color.rgb(160, 186, 196)
    ink.style = Paint.Style.FILL
    ink.color = when {
      stopPressed -> ColorUtils.blendARGB(Color.rgb(30, 46, 54), Color.WHITE, .28f)
      stopHovered -> Color.rgb(34, 58, 68)
      else -> Color.rgb(20, 36, 44)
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
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fit(stopLabel, 20f, 52f)
    canvas.drawText(stopLabel, middle, 78f, ink)
    canvas.restore()
  }

  companion object {
    const val W = 520f
    const val H = 104f
    const val NO_KEY = -1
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
private class SongResult(context: Context, again: () -> Unit, next: () -> Unit, done: () -> Unit,
  practicePart: () -> Unit = {}) : ViewGroup(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private val bold = Ui.displayTypeface()
  private var headline = ""
  private var result = ""
  private var stars = -1
  private var starProgress = 1f
  private var starReveal: ValueAnimator? = null
  private val againLabel = context.getString(R.string.song_again)
  private var practiceLabel: String? = null
  private var nextLabel = context.getString(R.string.song_next_song)
  private val doneLabel = context.getString(R.string.song_done)
  val again = target(0, againLabel, again)
  val next = target(1, nextLabel, next)
  val done = target(2, doneLabel, done)
  val practice = target(3, "", practicePart).apply { visibility = GONE }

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
  fun ask(headline: String, result: String, stars: Int, next: String, practicePart: String? = null) {
    this.headline = headline
    this.result = result
    this.stars = stars
    nextLabel = next
    this.next.contentDescription = next
    practiceLabel = practicePart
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

  private fun activeButtons(): List<Pair<View, String>> = buildList {
    add(again to againLabel)
    practiceLabel?.let { add(practice to it) }
    add(next to nextLabel)
    add(done to doneLabel)
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / W
    val sy = (b - t) / H
    val active = activeButtons()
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
    ink.color = KeyboardPromptView.CARD
    canvas.drawRoundRect(0f, 0f, W, H, ROUND, ROUND, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = if (stars >= 3) 3f else 2.5f
    ink.color = if (stars >= 3) STAR_GOLD else Color.rgb(95, 211, 230)
    canvas.drawRoundRect(2f, 2f, W - 2f, H - 2f, 16f, 16f, ink)
    ink.style = Paint.Style.FILL
    // The stars, large and in the middle; without them, the words have their room.
    val starred = stars >= 0
    if (starred) drawStars(canvas, ink, shape, W / 2 - 3.5f * 17f, 31f, 17f, stars, starProgress)
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = bold
    ink.color = Color.WHITE
    fit(headline, if (starred) 26f else 30f, W - 32f)
    canvas.drawText(headline, W / 2, if (starred) 78f else 52f, ink)
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    ink.color = Color.rgb(122, 234, 242)
    fit(result, 21f, W - 32f)
    canvas.drawText(result, W / 2, if (starred) 106f else 92f, ink)
    ink.typeface = bold
    val active = activeButtons()
    val gap = 6f
    val step = (W - 2 * BUTTON_LEFT + gap) / active.size
    val btnW = step - gap
    for ((i, pair) in active.withIndex()) {
      val (view, label) = pair
      val left = BUTTON_LEFT + i * step
      val baseFill = when {
        view === again -> Color.rgb(8, 42, 34)
        view === practice -> Color.rgb(36, 27, 12)
        else -> Color.rgb(13, 30, 38)
      }
      val baseEdge = when {
        view === again -> Color.rgb(96, 232, 176)
        view === practice -> Color.rgb(255, 176, 48)
        view === next -> Color.rgb(104, 229, 238)
        else -> Color.rgb(160, 186, 196)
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
   * What marks the keys of a melody that are of one kind: the bar the notes of each land on, and the
   * string they come down. Gold and cyan for white keys; violet for black keys, whose bars lie in a row
   * of their own further up, so that a sharp is told from the key beside it at a glance.
   */
  private inner class Marks(val black: Boolean, pad: String, ray: String, count: Int) {
    val pads = Array(count) { mesh(pad) }
    val rays = Array(count) { mesh(ray) }
    var used = 0
  }
  private val marks = arrayOf(Marks(false, "song_pad", "song_ray", WHITE_LANES), Marks(true, "song_pad_black", "song_ray_black", BLACK_LANES))
  /**
   * Every black key of the octave on measured keys, outlined whether the song uses it or not: the twos and
   * threes say which key is which, and show at once whether what is drawn lies on the keys.
   */
  private val outlines = Array(BLACKS.size) { mesh("song_black") }
  private var lanes = emptyMap<Int, SongLane>()
  private var shown: SongChart? = null
  private var strung = false
  // At most one onset per eighth, with five eighths of lookahead and up to one eighth of grace after: seven
  // at once, and one to spare. A slot holds the note of a white key or of a black one, each with its own shape.
  private val chips = Array(8) { mesh("song_note") }
  private val blackChips = Array(chips.size) { mesh("song_note_black") }
  private val drawnBlack = BooleanArray(chips.size)
  private var parallel = false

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
  // Five eighths fit in the window. Allow an extra partial tile for every visible note. White keys first, then black.
  private var ribbons = emptyArray<Pool>()
  private var releases = emptyArray<Pool>()
  private var barlines: Pool? = null
  private var beatlines: Pool? = null
  private val drawn = IntArray(chips.size) { -1 }
  private val brackets = mesh("song_brackets")
  private val blackBrackets = mesh("song_brackets_black")
  private var bracketBlack = false
  private var bracketNote = -1
  private var parkedNote = -1
  private var parkedMotion = false
  private val fingerBadges = (1..5).associateWith { mesh("song_finger_$it") }
  /** The finger for each note, where the melody and the player's choice of hand give one. */
  private var fingers: List<Int?> = emptyList()
  private var badge: GltfModelEntity? = null
  private var badgeNote = -1
  private lateinit var placement: SongPlacement
  /**
   * The key to play next, lit as a whole key: the front of a white key, or the top of a black one. Which
   * key that is can be read from it wherever the bars at the hit line seem to lie.
   */
  private val nextKeys = arrayOf(mesh("song_key"), mesh("song_key_black"))
  private var nextKey: GltfModelEntity? = null
  private var nextKeyMidi = -1
  /** What was just played, on the key it was played on: green for the key wanted, red for another. White keys first, then black. */
  private val playedKeys = arrayOf(mesh("song_key_ok"), mesh("song_key_ok_black"), mesh("song_key_bad"), mesh("song_key_bad_black"))
  private val success = mesh("song_hit")
  private val retry = mesh("song_retry")
  private val hitPulse = KeyPulse(success, true)
  private val slipPulse = KeyPulse(retry, false)

  /** One check and one cross can overlap, even if both events arrive on the same frame. */
  private inner class KeyPulse(private val mark: GltfModelEntity, private val good: Boolean) {
    var midi = -1
      private set
    private var start = 0L
    private var origin = Pose()
    private var light: GltfModelEntity? = null
    private var litUntil = 0L
    private var showing = false

    fun clear() {
      midi = -1
      showing = false
      mark.setEnabled(false)
      mark.setScale(1f)
      light?.setEnabled(false)
      light = null
    }

    fun show(key: Int, contact: Pose, now: Long) {
      midi = key
      start = now
      origin = contact
      showing = true
      mark.setPose(contact)
      mark.setScale(1f)
      mark.setEnabled(true)
      light?.setEnabled(false)
      val black = KeyShape.isBlack(key - placement.base)
      light = playedKeys[(if (good) 0 else 2) + (if (black) 1 else 0)]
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
      if (light != null && now >= litUntil) {
        light?.setEnabled(false)
        light = null
      }
      if (!showing) {
        if (light == null) midi = -1
        return
      }
      if (now >= start + 230) {
        showing = false
        mark.setEnabled(false)
        mark.setScale(1f)
      } else if (animate && now > start) {
        val u = (now - start) / 230f
        val scale = if (u < .28f) 1f + .28f * sin(PI.toFloat() * (u / .28f) * .5f)
          else 1.28f - .56f * ((u - .28f) / .72f)
        mark.setScale(if (good) scale else 1f - .22f * u)
        val offset = if (good) Vector3(0f, .009f * (1f - (1f - u) * (1f - u)), 0f)
          else Vector3(.002f * sin(2f * PI.toFloat() * 3f * u) * (1f - u), 0f, 0f)
        mark.setPose(Pose(origin.translation + offset, origin.rotation))
      }
    }
  }

  private val padBySemitone = mutableMapOf<Int, GltfModelEntity>()
  private var padPulsed: GltfModelEntity? = null
  private var padPulseStart = 0L
  private var padPulseUntil = 0L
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

  /** Puts the runway on the keys, with nothing of any song on it yet. */
  fun place(where: SongPlacement) {
    root.setEnabled(false)
    stage.setEnabled(false)
    panel.setEnabled(false)
    card.setEnabled(false)
    shown = null
    lanes = emptyMap()
    strung = false
    clear()
    for (kind in marks) {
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
    hubAt = SongLane.hub(rise, where.gate)
    hub.setPose(Pose(hubAt, Quaternion.fromAxisAngle(Vector3.Up, turned)))
    val scale = where.scale
    val level = where.blackUp * scale
    val line = where.gate * scale
    panel.setPose(Pose(Vector3(CUE_WHITE * KeyboardSpan.FULL_SIZE_PITCH * scale,
      (CUE_WHITE * rise + where.blackUp) * scale + CUE_UP,
      -(line + SongLane.HUB_BACK * scale + CUE_BACK)), facing(where.adjustable)))
    // How it went stands where the eyes are when the last note has landed: over the keys, just beyond the hit line.
    card.setPose(Pose(Vector3(hubAt.x * scale, SongLane.HUB_WHITE * rise * scale + level + RESULT_UP, -(line + RESULT_BACK)), facing(where.adjustable)))
    for ((index, semitone) in BLACKS.withIndex()) {
      // The studio's own keys are drawn, and what is drawn on them is on them.
      if (where.adjustable) outlines[index].setPose(Pose(where.landing(where.base + semitone)))
      outlines[index].setEnabled(where.adjustable)
    }
    val activeChart = shown ?: return
    shown = null
    lanes(activeChart)
    if (nextKeyMidi >= 0) {
      val midi = nextKeyMidi
      nextKeyMidi = -1
      placement.key(midi)?.let { at ->
        nextKey?.setPose(at)
        nextKeyMidi = midi
      }
    }
    val markedBadge = badgeNote
    if (markedBadge >= 0) {
      badgeNote = -1
      showFinger(activeChart, markedBadge)
    }
    parkedNote = -1
    bracketNote = -1
  }

  private fun clear() {
    chips.forEach { it.setEnabled(false) }
    blackChips.forEach { it.setEnabled(false) }
    parkedNote = -1
    drawn.fill(-1)
    ribbons.forEach { it.clear() }
    releases.forEach { it.clear() }
    barlines?.clear()
    beatlines?.clear()
    brackets.setEnabled(false)
    blackBrackets.setEnabled(false)
    bracketNote = -1
    bracketBlack = false
    fingerBadges.values.forEach { it.setEnabled(false) }
    fingers = emptyList()
    badge = null
    badgeNote = -1
    hitPulse.clear()
    slipPulse.clear()
    clearStars()
    padPulsed?.setScale(1f)
    padPulsed = null
    nextKeys.forEach { it.setEnabled(false) }
    nextKey = null
    nextKeyMidi = -1
    playedKeys.forEach { it.setEnabled(false) }
  }

  /** Lights the key to play next as a key, or puts that light away when there is none. */
  private fun lightNext(note: SongNote?) {
    val midi = if (note == null) -1 else placement.base + note.semitone
    if (midi == nextKeyMidi) return
    nextKeyMidi = midi
    val at = if (midi < 0) null else placement.key(midi)
    val light = if (at == null) null else nextKeys[if (KeyShape.isBlack(midi - placement.base)) 1 else 0]
    if (light !== nextKey) nextKey?.setEnabled(false)
    nextKey = light
    if (light != null && at != null) {
      light.setPose(at)
      light.setEnabled(true)
    }
  }

  /** Lays out the keys a melody uses: where each of its notes lands, and the string it comes down. */
  fun lanes(chart: SongChart) {
    if (chart === shown) return
    shown = chart
    lanes = chart.lanes.associateWith {
      SongLane(placement.landing(placement.base + it), rise, placement.gate, KeyShape.isBlack(it))
    }
    padPulsed?.setScale(1f)
    padPulsed = null
    padBySemitone.clear()
    for (kind in marks) {
      val mine = lanes.entries.filter { it.value.black == kind.black }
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
    string()
  }

  /**
   * The strings from the hub down to the keys are there while a song is played. At the wheel they would
   * run through the card at the front, and the keys of the song chosen are marked without them.
   */
  private fun string() {
    for (kind in marks) for (index in kind.rays.indices) kind.rays[index].setEnabled(strung && index < kind.used)
  }

  /** Allocate the optional path once, while the player is choosing a pace. */
  fun prepareParallel() {
    if (ribbons.isNotEmpty()) return
    ribbons = arrayOf(Pool("song_ribbon", 5 + chips.size), Pool("song_ribbon_black", 5 + chips.size))
    releases = arrayOf(Pool("song_release", chips.size), Pool("song_release_black", chips.size))
    barlines = Pool("song_barline", 3)
    beatlines = Pool("song_beatline", 6)
    if (SpatialSongs.STREAK_STAR in models) {
      streakStars = Array(2) { mesh(SpatialSongs.STREAK_STAR).apply { setEnabled(false) } }
    }
  }

  /** A song is about to be played: its keys laid out, its first finger shown, and the cue at the player’s edge. */
  fun begin(chart: SongChart, hand: SongHand, parallel: Boolean, showMap: Boolean = false) {
    if (parallel) prepareParallel()
    this.parallel = parallel
    hub.setEnabled(!parallel)
    strung = !parallel
    lanes(chart)
    string()
    clear()
    fingers = chart.notes.indices.map { if (hand == SongHand.NONE) null else chart.finger(it, hand == SongHand.RIGHT) }
    // The finger to start on is there through the count-in.
    showFinger(chart, 0)
    card.setEnabled(false)
    if (readout.keyMap(showMap)) {
      val width = if (showMap) READOUT_WIDTH else COMPACT_WIDTH
      panel.size = FloatSize2d(width, READOUT_WIDTH * SongReadout.H / SongReadout.W)
    }
    val scale = placement.scale
    // The back of the runway clears both launch paths. Keep the cue low when switching paths so
    // the player looking down at the landing keys can read the same spot throughout a session.
    panel.setPose(Pose(Vector3(CUE_WHITE * KeyboardSpan.FULL_SIZE_PITCH * scale,
      (CUE_WHITE * rise + placement.blackUp) * scale + CUE_UP,
      -(placement.gate + SongLane.HUB_BACK) * scale - CUE_BACK), facing(placement.adjustable)))
    panel.setEnabled(true)
  }

  /** Back to choosing: the keys of the chosen melody stay laid out, and everything of the song that was played goes. */
  fun browse() {
    parallel = false
    hub.setEnabled(true)
    strung = false
    string()
    clear()
    panel.setEnabled(false)
    card.setEnabled(false)
  }

  /** @param key the key that comes next, in semitones from the C the song starts on, or -1 when there is none to show. */
  fun label(title: String, detail: String, key: Int = -1, mark: SongRun.Mark? = null, progress: Float = -1f) =
    readout.show(title, detail, key, SongReadout.toneOf(mark), progress)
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
    this.result.ask(headline, result, stars, next, practicePart)
    card.setEnabled(true)
  }

  private fun activeBracket(black: Boolean): GltfModelEntity = if (black) blackBrackets else brackets

  /** The song waits for the player to be ready: the key it starts on is marked, and nothing moves yet. */
  fun ready(chart: SongChart) {
    val first = lane(chart.notes[0])
    brackets.setEnabled(false)
    blackBrackets.setEnabled(false)
    bracketBlack = first.black
    activeBracket(first.black).apply {
      setPose(Pose(first.landing + Vector3(0f, .001f, 0f)))
      setScale(bracketSize(first))
      setEnabled(true)
    }
    // Neither a note nor none: the first drawing of the song takes the mark over, or puts it away.
    bracketNote = READY
    lightNext(chart.notes[0])
  }

  private fun lane(note: SongNote) = lanes.getValue(note.semitone)

  /** The brackets close on the bar of a white key; that of a black key is narrower. */
  private fun bracketSize(lane: SongLane) = if (lane.black) BLACK_BRACKETS else 1f

  /** Lays the number of the finger for a note on its key, just this side of where the note lands, or puts the number away. */
  private fun showFinger(chart: SongChart, note: Int) {
    if (note == badgeNote) return
    badgeNote = note
    val next = fingers.getOrNull(note)?.let { fingerBadges.getValue(it) }
    if (next !== badge) badge?.setEnabled(false)
    badge = next
    next?.apply {
      setPose(Pose(lane(chart.notes[note]).landing + Vector3(0f, .003f, BADGE)))
      setEnabled(true)
    }
  }

  /** Fill the visible interval with at most five eighths of reusable geometry plus partial end tiles. */
  private fun drawRibbons(run: SongRun, now: Long) {
    val window = run.approachMs.toFloat()
    for (i in (run.nextExpired - 1).coerceAtLeast(0) until run.due.size) {
      val start = (run.ribbonStart(i) - now) / window
      if (start >= 1f) break
      if (i < run.nextExpired && !run.hit(i)) continue
      val release = run.ribbonEnd(i)
      val end = (release - now) / window
      val note = run.chart.notes[i]
      val joinsRepeat = run.chart.notes.getOrNull(i + 1)?.semitone == note.semitone && release >= run.ribbonStart(i + 1) - 1L
      // Cut a notch in the body where two strikes on the same lane meet. Keep the cap exactly on time.
      val far = (if (joinsRepeat) end - TILE / 6f else end).coerceAtMost(1f)
      var near = if (run.hit(i)) 0f else start.coerceAtLeast(0f)
      if (end <= near) continue
      val lane = lane(note)
      val kind = if (lane.black) 1 else 0
      while (far - near > .0001f) {
        val span = minOf(TILE, far - near)
        val tile = ribbons[kind].take() ?: break
        tile.setPose(lane.parallelAt(near))
        tile.setScale(span / TILE)
        ribbons[kind].show(tile)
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
  }

  /** Bar and beat dividers sliding down the parallel runway across all white keys beneath notes and ribbons. */
  private fun drawBeats(run: SongRun, now: Long) {
    val barPool = barlines ?: return
    val beatPool = beatlines ?: return
    val baseAt = Vector3(0f, placement.blackUp - .0006f, -placement.gate)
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

  /** The shape in a slot: the note of a white key or of a black one, whichever the slot holds. */
  private fun chip(slot: Int) = if (drawnBlack[slot]) blackChips[slot] else chips[slot]

  fun draw(run: SongRun, now: Long, animate: Boolean) {
    hitPulse.draw(now, animate)
    slipPulse.draw(now, animate)
    drawStars(now, animate)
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
    // The clock keeps time and accepts input while Step waits. The notes stay put on the compositor.
    if (run.waiting && parkedNote == run.nextExpired && parkedMotion == animate) return
    parkedNote = if (run.waiting) run.nextExpired else -1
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
    val finalBeat = run.timeFor(run.chart.meter.eighthsPerBeat)
    for (i in run.nextExpired until run.due.size) {
      val remaining = run.due[i] - now
      if (remaining > run.approachMs) break
      if (run.hit(i)) continue
      // Whichever way the notes come, the brackets close on the next one over its last beat: the beat can be seen coming.
      if (next < 0 && remaining <= finalBeat) next = i
      val slot = i % chips.size
      val progress = remaining.toFloat() / run.approachMs
      val lane = lane(run.chart.notes[i])
      if (drawn[slot] != i) {
        if (drawn[slot] >= 0) chip(slot).setEnabled(false)
        drawnBlack[slot] = lane.black
      }
      val chip = chip(slot)
      chip.setPose(if (parallel) lane.parallelAt(progress) else lane.at(progress))
      // A note grows as it comes out of the hub.
      chip.setScale(when {
        parallel -> .70f
        animate && progress > EMERGING -> .3f + .7f * (1f - progress) / (1f - EMERGING)
        else -> 1f
      })
      if (drawn[slot] != i) {
        chip.setEnabled(true)
        drawn[slot] = i
        // The hub swells as each note leaves it.
        if (progress > .5f) swell(now)
      }
    }
    val countBeats = run.countdown(now)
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
    // The finger number moves on as soon as its note has been played or has gone by.
    var upcoming = run.nextExpired
    while (upcoming < run.due.size && run.hit(upcoming)) upcoming++
    showFinger(run.chart, upcoming)
    lightNext(run.chart.notes.getOrNull(upcoming))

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

  fun feedback(midi: Int, good: Boolean, now: Long) {
    val contact = placement.contact(midi) ?: return
    val other = if (good) slipPulse else hitPulse
    if (other.midi == midi) other.clear() else if (good) slipPulse.corrected(now)
    (if (good) hitPulse else slipPulse).show(midi, contact, now)
    val pad = padBySemitone[midi - placement.base]
    if (good || pad === padPulsed) {
      padPulsed?.setScale(1f)
      padPulsed = if (good) pad else null
      padPulseStart = now
      padPulseUntil = now + 180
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
    slipPulse.clear()
    clearStars()
    root.parent = null
    stage.parent = null
  }

  companion object {
    /** No melody uses more keys than this, nor more white keys or black keys than these. */
    const val WHITE_LANES = 8 // C through the next C
    const val BLACK_LANES = 5
    const val LANES = WHITE_LANES + BLACK_LANES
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
