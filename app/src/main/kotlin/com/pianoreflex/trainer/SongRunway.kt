package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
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
 * @param gate how far back from the origin the notes land: the hit line, at the far end of the keys.
 * @param blackUp how far the tops of the black keys are above the origin. Up there the hit line is
 * among the black keys, and a white key is a narrow strip between them, not under the middle of its
 * own front: what is drawn at the hit line floats level with the black keys, where it is seen whole.
 * @param adjustable whether the keys were measured, so that the player may want to move the line.
 */
internal data class SongPlacement(val parent: Entity, val origin: Pose, val scale: Float, val base: Int, val risePerKey: Float,
  val midiRange: IntRange, val gate: Float, val blackUp: Float, val adjustable: Boolean) {
  /** Where the mark for a played key goes: on the hit line, where the player is looking. */
  fun contact(midi: Int): Pose? {
    if (midi !in midiRange) return null
    val white = keyPosition(midi) - keyPosition(base)
    return Pose(Vector3(white * KeyboardSpan.FULL_SIZE_PITCH, white * risePerKey + blackUp + .004f, -gate))
  }

  /** The same keys with the hit line somewhere else along them, and everything moved [slide] to the right. */
  fun nudged(gate: Float, slide: Float) = if (!adjustable) this else
    copy(gate = gate, origin = Pose(origin.translation + origin.rotation * Vector3(slide * scale, 0f, 0f), origin.rotation))

  companion object {
    /** Pitch in white-key widths, shared by the note path and the result on the key actually played. */
    fun keyPosition(midi: Int): Float {
      val white = StudioKeys.whiteIndex(midi)
      return if (white >= 0) white.toFloat() else StudioKeys.whiteIndex(midi - 1) + .5f
    }

    private const val REACH = 7
    /**
     * Where the hit line lies on measured keys unless the player has moved it. The keys are measured where
     * two Cs were held, three or four centimetres from their front, and are fourteen long or so: this is
     * short of their far end, and floating level with the black keys it is seen a little further up still.
     */
    const val GATE = .075f
    const val GATE_MIN = .020f
    const val GATE_MAX = .125f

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
      val at = span.at(startWhite) + Vector3.Up * (.006f * scale)
      val scene = session.scene
      val pose = Pose(at, KeyboardSpan.level(high.tip - low.tip))
      return SongPlacement(scene.activitySpace, pose, scale, StudioKeys.semitoneOfWhite(startWhite),
        (high.tip.y - low.tip.y) / (span.last - span.first) / scale, low.midi..high.midi, GATE, .012f / scale, true)
    }

    fun virtual(board: Entity): SongPlacement {
      val scale = StudioKeys.PITCH / KeyboardSpan.FULL_SIZE_PITCH
      val front = .053f
      // Two centimetres short of where the keys of the board end.
      return SongPlacement(board, Pose(Vector3(StudioKeys.whiteX(0), StudioKeys.WHITE_TOP + .006f, front)),
        scale, 60, 0f, 60 until 60 + StudioKeys.KEY_COUNT, (front + StudioKeys.WHITE_HALF_LENGTH - .020f) / scale,
        (StudioKeys.BLACK_TOP - StudioKeys.WHITE_TOP) / scale, false)
    }
  }
}

/** Whose finger numbers a song shows at the keys. */
internal enum class SongHand { NONE, RIGHT, LEFT }

/**
 * The way of one key's notes: out of the hub that floats behind the keys, along a low arch, and down
 * onto the hit line at the far end of the key, [lift] above it. In the runway's own frame.
 *
 * Nothing here runs the length of a key. Lanes laid along the keys showed every degree that the two
 * measured Cs were out by, as a line running off its key; a note that comes down onto its key from
 * the hub has only to land on it.
 */
internal class SongLane(white: Float, rise: Float, gate: Float, lift: Float) {
  val landing = Vector3(white * KeyboardSpan.FULL_SIZE_PITCH, white * rise + lift, -gate)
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
    private val PARALLEL_TRAVEL = Vector3(0f, .040f, -.140f)
    private val PARALLEL_TILT = turned(0f, atan2(PARALLEL_TRAVEL.y, -PARALLEL_TRAVEL.z))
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
 * Draw at panel resolution. The two lines are also exposed to accessibility as ordinary text. While a
 * song is playing its right-hand end is a place to tap to stop it. When the song is over it says how
 * that went, with the stars it was played for, and its lower half becomes three things to tap, side by
 * side: play it again, go on to the next, or go back to the songs.
 */
private class SongReadout(context: Context, again: () -> Unit, next: () -> Unit, done: () -> Unit, stop: () -> Unit) : FrameLayout(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private var top = ""
  private var bottom = ""
  private var stars = -1
  private val againLabel = context.getString(R.string.song_again)
  private var nextLabel = context.getString(R.string.song_next_song)
  private val doneLabel = context.getString(R.string.song_done)
  private val stopLabel = context.getString(R.string.song_stop_short)
  val again = target(againLabel, again)
  val next = target(nextLabel, next)
  val done = target(doneLabel, done)
  val stop = target(context.getString(R.string.song_stop), stop)
  private val choices = LinearLayout(context).apply {
    addView(this@SongReadout.again, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    addView(this@SongReadout.next, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    addView(this@SongReadout.done, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    visibility = GONE
  }
  // The right-hand sixth of the panel, its whole height.
  private val stopping = LinearLayout(context).apply {
    addView(View(context), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 5f))
    addView(this@SongReadout.stop, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
  }
  val asking get() = choices.visibility == VISIBLE

  init {
    setWillNotDraw(false)
    addView(stopping, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    addView(choices, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
  }

  // Each part of the panel is one target: easier to point at than a button the size of its word.
  private fun target(label: String, act: () -> Unit) = View(context).apply {
    contentDescription = label
    setOnClickListener { act() }
  }

  fun show(top: String, bottom: String) {
    if (this.top == top && this.bottom == bottom && !asking) return
    this.top = top
    this.bottom = bottom
    choices.visibility = GONE
    stopping.visibility = VISIBLE
    contentDescription = "$top. $bottom"
    invalidate()
  }

  /**
   * The song is over: what there is to say of it, how it went, and what to do next.
   *
   * @param stars the stars it was played for, or -1 where none are given.
   * @param next what the middle place to tap goes on to.
   */
  fun ask(headline: String, result: String, stars: Int, next: String) {
    top = headline
    bottom = result
    this.stars = stars
    nextLabel = next
    this.next.contentDescription = next
    choices.visibility = VISIBLE
    stopping.visibility = GONE
    val earned = if (stars < 0) null else resources.getQuantityString(R.plurals.song_stars, stars, stars)
    contentDescription = listOfNotNull(earned, headline, result).joinToString(". ")
    invalidate()
  }

  private fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    while (ink.measureText(text) > room && ink.textSize > 15f) ink.textSize -= 1f
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    canvas.save()
    canvas.scale(width / 420f, height / 104f)
    ink.textAlign = Paint.Align.LEFT
    ink.style = Paint.Style.FILL
    ink.color = Color.rgb(13, 28, 34)
    canvas.drawRoundRect(0f, 0f, 420f, 104f, 16f, 16f, ink)
    ink.color = Color.rgb(104, 229, 238)
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    if (asking) {
      // The stars, what there is to say of the song, and under that how it went.
      if (stars >= 0) drawStars(canvas, ink, shape, 14f, 17f, 10f, stars)
      val from = if (stars >= 0) 92f else 16f
      ink.typeface = Typeface.DEFAULT_BOLD
      ink.color = Color.WHITE
      fit(top, 22f, 404f - from)
      canvas.drawText(top, from, 25f, ink)
      ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      ink.color = Color.rgb(104, 229, 238)
      fit(bottom, 19f, 388f)
      canvas.drawText(bottom, 16f, 47f, ink)
      ink.typeface = Typeface.DEFAULT_BOLD
      ink.textAlign = Paint.Align.CENTER
      for ((i, label) in listOf(againLabel, nextLabel, doneLabel).withIndex()) {
        val left = 10f + i * 135f
        ink.style = Paint.Style.FILL
        ink.color = if (i == 0) Color.rgb(24, 92, 78) else Color.rgb(40, 58, 66)
        canvas.drawRoundRect(left, 55f, left + 130f, 97f, 12f, 12f, ink)
        // A dark fill is all but absent on see-through glasses: the bright edge is what shows where to tap.
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 2.5f
        ink.color = when (i) { 0 -> Color.rgb(96, 232, 176); 1 -> Color.rgb(104, 229, 238); else -> Color.rgb(160, 186, 196) }
        canvas.drawRoundRect(left + 1.5f, 56.5f, left + 128.5f, 95.5f, 11f, 11f, ink)
        ink.style = Paint.Style.FILL
        ink.color = Color.WHITE
        fit(label, 23f, 114f)
        canvas.drawText(label, left + 65f, 76f + ink.textSize * .36f, ink)
      }
    } else {
      val room = 318f
      fit(top, 26f, room)
      canvas.drawText(top, 16f, 36f, ink)
      ink.typeface = Typeface.DEFAULT_BOLD
      ink.color = Color.WHITE
      fit(bottom, 39f, room)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 3.5f
      ink.color = Color.rgb(22, 117, 154)
      canvas.drawText(bottom, 16f, 83f, ink)
      ink.style = Paint.Style.FILL
      ink.color = Color.WHITE
      canvas.drawText(bottom, 16f, 83f, ink)
      // Stop: an outlined square at the right-hand end, the size of the place that is tapped.
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 2.5f
      ink.color = Color.rgb(160, 186, 196)
      canvas.drawRoundRect(352f, 10f, 410f, 94f, 11f, 11f, ink)
      ink.style = Paint.Style.FILL
      canvas.drawRect(371f, 28f, 391f, 48f, ink)
      ink.textAlign = Paint.Align.CENTER
      ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      fit(stopLabel, 19f, 52f)
      canvas.drawText(stopLabel, 381f, 78f, ink)
    }
    canvas.restore()
  }
}

/** Only the handful of visible chips move each frame. All scene nodes are reused across songs. */
internal class SongRunway(activity: MainActivity, private val session: Session, private val models: Map<String, GltfModel>,
  replay: () -> Unit, next: () -> Unit, done: () -> Unit, stop: () -> Unit) {
  private val root = Entity.create(session, "Song runway")
  /**
   * The same place as the runway, but in plain metres: what is read and tapped keeps its size whatever
   * the size of the keys.
   */
  val stage = Entity.create(session, "Song stage")
  private fun mesh(name: String) = GltfModelEntity.create(session, models.getValue(name), parent = root)
  private val pads = Array(LANES) { mesh("song_pad") }
  private val narrowPads = Array(LANES) { mesh("song_pad_narrow") }
  private val rays = Array(LANES) { mesh("song_ray") }
  private var lanes = emptyMap<Int, SongLane>()
  private var shown: SongChart? = null
  private var strung = false
  // At most one onset per eighth, with five eighths of lookahead and up to one eighth of grace after: seven
  // at once, and one to spare.
  private val chips = Array(8) { mesh("song_note") }
  private var parallel = false
  // Five eighths fit in the window. Allow an extra partial tile for every visible note.
  private var ribbons = emptyArray<GltfModelEntity>()
  private var releases = emptyArray<GltfModelEntity>()
  private var usedTiles = 0
  private var usedReleases = 0
  private val drawn = IntArray(chips.size) { -1 }
  private val brackets = mesh("song_brackets")
  private var bracketNote = -1
  private var parkedNote = -1
  private var parkedMotion = false
  private val fingerBadges = (1..5).associateWith { mesh("song_finger_$it") }
  /** The finger for each note, where the melody and the player's choice of hand give one. */
  private var fingers: List<Int?> = emptyList()
  private var badge: GltfModelEntity? = null
  private var badgeNote = -1
  private lateinit var placement: SongPlacement
  private val success = mesh("song_hit")
  private val retry = mesh("song_retry")
  private var pulse: GltfModelEntity? = null
  private var pulseUntil = 0L
  private val hub = mesh("song_hub")
  private var hubAt = Vector3.Zero
  private var hubSwell = 1f
  private var swellUntil = 0L
  private var swellMs = SWELL_MS
  private var swellBy = SWELL
  private var hurryUntil = 0L
  private var turned = 0f
  private var spunAt = 0L
  private val readout = SongReadout(activity, replay, next, done, stop)
  private val panel = PanelEntity.create(session, readout, FloatSize2d(READOUT_WIDTH, READOUT_WIDTH * 104f / 420f), "Song timing", parent = stage)
  private var rise = 0f

  init {
    root.setEnabled(false)
    stage.setEnabled(false)
  }

  /** Where the hub is on the [stage], in metres: the song cards go round this. */
  val hubOnStage get() = hubAt * placement.scale

  /** Puts the runway on the keys, with nothing of any song on it yet. */
  fun place(where: SongPlacement) {
    placement = where
    root.setEnabled(false)
    stage.setEnabled(false)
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
    // At the player’s edge of the active octave, below the line of sight to the incoming notes.
    val middle = 3.5f
    val front = if (where.adjustable) MEASURED_FRONT * where.scale
      else StudioKeys.WHITE_HALF_LENGTH - where.origin.translation.z
    val cue = Vector3(middle * KeyboardSpan.FULL_SIZE_PITCH * where.scale,
      middle * rise * where.scale, front + CUE_CLEARANCE)
    panel.setPose(Pose(cue, Quaternion.fromEulerAngles(-45f, 0f, 0f)))
    panel.setEnabled(false)
    shown = null
    lanes = emptyMap()
    strung = false
    clear()
    pads.forEach { it.setEnabled(false) }
    narrowPads.forEach { it.setEnabled(false) }
    rays.forEach { it.setEnabled(false) }
    root.setEnabled(true)
    stage.setEnabled(true)
  }

  private fun clear() {
    chips.forEach { it.setEnabled(false) }
    parkedNote = -1
    drawn.fill(-1)
    ribbons.forEach { it.setEnabled(false) }
    releases.forEach { it.setEnabled(false) }
    usedTiles = 0
    usedReleases = 0
    brackets.setEnabled(false)
    bracketNote = -1
    fingerBadges.values.forEach { it.setEnabled(false) }
    fingers = emptyList()
    badge = null
    badgeNote = -1
    success.setEnabled(false)
    retry.setEnabled(false)
    pulse = null
  }

  /** Lays out the keys a melody uses: where each of its notes lands, and the string it comes down. */
  fun lanes(chart: SongChart) {
    if (chart === shown) return
    shown = chart
    lanes = chart.lanes.associateWith { SongLane(SongPlacement.keyPosition(it), rise, placement.gate, placement.blackUp) }
    for (index in 0 until LANES) {
      val lane = chart.lanes.getOrNull(index)?.let { lanes.getValue(it) }
      // A white and a black key can be half a white-key width apart. Keep both gold bars distinct.
      val narrow = lane != null && lanes.values.any {
        it !== lane && abs(it.landing.x - lane.landing.x) < KeyboardSpan.FULL_SIZE_PITCH * .75f
      }
      if (lane != null) {
        val pad = if (narrow) narrowPads[index] else pads[index]
        pad.setPose(Pose(lane.landing))
        rays[index].setPose(Pose(lane.landing, lane.turn))
        rays[index].setScale(lane.scale)
      }
      pads[index].setEnabled(lane != null && !narrow)
      narrowPads[index].setEnabled(narrow)
    }
    string()
  }

  /**
   * The strings from the hub down to the keys are there while a song is played. At the wheel they would
   * run through the card at the front, and the keys of the song chosen are marked without them.
   */
  private fun string() {
    for (index in 0 until LANES) rays[index].setEnabled(strung && index < lanes.size)
  }

  /** Allocate the optional path once, while the player is choosing a pace. */
  fun prepareParallel() {
    if (ribbons.isNotEmpty()) return
    ribbons = Array(5 + chips.size) { mesh("song_ribbon").apply { setEnabled(false) } }
    releases = Array(chips.size) { mesh("song_release").apply { setEnabled(false) } }
  }

  /** A song is about to be played: its keys laid out, its first finger shown, and the cue at the player’s edge. */
  fun begin(chart: SongChart, hand: SongHand, parallel: Boolean) {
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
  }

  fun label(title: String, detail: String) = readout.show(title, detail)

  /**
   * The song is over: shows how it went, with Again, what comes next and Songs to tap.
   *
   * @param stars the stars it was played for, or -1 where none are given.
   */
  fun finished(headline: String, result: String, stars: Int, next: String) {
    clear()
    readout.ask(headline, result, stars, next)
  }

  /** The song waits for the player to be ready: the key it starts on is marked, and nothing moves yet. */
  fun ready(chart: SongChart) {
    brackets.setPose(Pose(lane(chart.notes[0]).landing + Vector3(0f, .001f, 0f)))
    brackets.setScale(1f)
    brackets.setEnabled(true)
    // Neither a note nor none: the first drawing of the song takes the mark over, or puts it away.
    bracketNote = READY
  }

  private fun lane(note: SongNote) = lanes.getValue(note.semitone)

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
    var tiles = 0
    var caps = 0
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
      while (far - near > .0001f && tiles < ribbons.size) {
        val span = minOf(TILE, far - near)
        val tile = ribbons[tiles]
        tile.setPose(lane.parallelAt(near))
        tile.setScale(span / TILE)
        if (tiles >= usedTiles) tile.setEnabled(true)
        tiles++
        near += span
      }
      // A note that extends beyond the horizon has no visible release edge yet.
      if (end <= 1f && caps < releases.size) {
        val cap = releases[caps]
        val edge = lane.parallelAt(end)
        cap.setPose(Pose(edge.translation + Vector3(0f, .0007f, 0f), edge.rotation))
        if (caps >= usedReleases) cap.setEnabled(true)
        caps++
      }
    }
    for (i in tiles until usedTiles) ribbons[i].setEnabled(false)
    for (i in caps until usedReleases) releases[i].setEnabled(false)
    usedTiles = tiles
    usedReleases = caps
  }

  fun draw(run: SongRun, now: Long, animate: Boolean) {
    if (pulse != null && now >= pulseUntil) {
      pulse?.setEnabled(false)
      pulse = null
    }
    // The clock keeps time and accepts input while Step waits. The notes stay put on the compositor.
    if (run.waiting && parkedNote == run.nextExpired && parkedMotion == animate) return
    parkedNote = if (run.waiting) run.nextExpired else -1
    parkedMotion = animate
    if (parallel) drawRibbons(run, now)
    for (slot in chips.indices) {
      val i = drawn[slot]
      if (i >= 0 && (run.hit(i) || i < run.nextExpired)) {
        chips[slot].setEnabled(false)
        drawn[slot] = -1
      }
    }
    var next = -1
    val finalBeat = run.timeFor(run.chart.meter.eighthsPerBeat)
    for (i in run.nextExpired until run.due.size) {
      val remaining = run.due[i] - now
      if (remaining > run.approachMs) break
      if (run.hit(i)) continue
      if (!parallel && next < 0 && remaining <= finalBeat) next = i
      val slot = i % chips.size
      val progress = remaining.toFloat() / run.approachMs
      val lane = lane(run.chart.notes[i])
      chips[slot].setPose(if (parallel) lane.parallelAt(progress) else lane.at(progress))
      // A note grows as it comes out of the hub.
      chips[slot].setScale(when {
        parallel -> .70f
        animate && progress > EMERGING -> .3f + .7f * (1f - progress) / (1f - EMERGING)
        else -> 1f
      })
      if (drawn[slot] != i) {
        chips[slot].setEnabled(true)
        drawn[slot] = i
        // The hub swells as each note leaves it.
        if (progress > .5f) swell(now)
      }
    }
    if (next != bracketNote) {
      if (next >= 0) brackets.setPose(Pose(lane(run.chart.notes[next]).landing + Vector3(0f, .001f, 0f)))
      brackets.setEnabled(next >= 0)
      bracketNote = next
    }
    if (next >= 0) {
      val remaining = ((run.due[next] - now).toFloat() / finalBeat).coerceIn(0f, 1f)
      brackets.setScale(if (animate) .86f + .50f * remaining else 1f)
    }
    // The finger number moves on as soon as its note has been played or has gone by.
    var upcoming = run.nextExpired
    while (upcoming < run.due.size && run.hit(upcoming)) upcoming++
    showFinger(run.chart, upcoming)

  }

  /** The hub turns all the while, faster for a moment when [hurry] is called, and swells as a note leaves it. */
  fun spin(now: Long, animate: Boolean) {
    val passed = (now - spunAt).coerceIn(0, 100)
    spunAt = now
    if (animate && !parallel) {
      turned = (turned + passed * (if (now < hurryUntil) HURRY else TURN)) % 360f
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

  /** The hub leaps for a moment: another ten notes in a row. */
  fun cheer(now: Long) {
    swellBy = CHEER
    swellMs = CHEER_MS
    swellUntil = now + CHEER_MS
  }

  fun feedback(midi: Int, good: Boolean, now: Long) {
    pulse?.setEnabled(false)
    pulse = null
    val contact = placement.contact(midi) ?: return
    val mark = if (good) success else retry
    mark.setPose(contact)
    mark.setEnabled(true)
    pulse = mark
    pulseUntil = now + 210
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
    root.parent = null
    stage.parent = null
  }

  companion object {
    /** No melody uses more keys than this. */
    val LANES = SongChart.library.maxOf { it.lanes.size }
    /** The finger number lies this far towards the player from where its note lands, past the rails a late note slides between. */
    const val BADGE = .046f
    const val READOUT_WIDTH = .168f
    private const val TILE = 1f / 5f
    private const val READY = -2
    // At a 30° downward gaze the high edge of the tilted panel still projects in front of the
    // playable keys. Keep it at white-key height so the player can see and point at the key fronts.
    private const val MEASURED_FRONT = .040f
    private const val CUE_CLEARANCE = .055f
    /** The part of its way that a note spends growing out of the hub. */
    private const val EMERGING = .88f
    private const val SWELL_MS = 180L
    private const val SWELL = .3f
    private const val CHEER_MS = 420L
    private const val CHEER = .8f
    /** Degrees a millisecond. */
    private const val TURN = .04f
    private const val HURRY = .5f
  }
}
