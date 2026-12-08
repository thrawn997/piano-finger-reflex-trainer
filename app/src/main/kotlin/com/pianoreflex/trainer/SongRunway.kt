package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import kotlin.math.abs

/** The gate's origin is the front of C. Its X axis follows the board and -Z points away from the player. */
internal data class SongPlacement(val parent: Entity, val origin: Pose, val scale: Float, val base: Int, val risePerKey: Float,
  val midiRange: IntRange, val blackBack: Float, val blackUp: Float) {
  fun contact(midi: Int): Pose? {
    if (midi !in midiRange) return null
    val black = !StudioKeys.isWhite(midi)
    val white = StudioKeys.whiteIndex(if (black) midi - 1 else midi) - StudioKeys.whiteIndex(base) + if (black) .5f else 0f
    return Pose(Vector3(white * KeyboardSpan.FULL_SIZE_PITCH, white * risePerKey + .004f + (if (black) blackUp else 0f),
      if (black) -blackBack else 0f))
  }

  companion object {
    /**
     * @param hand whose fingers are shown. With more than one octave lined up, the left hand is
     * given the lowest C that fits and the right hand the highest; otherwise the C nearest the card.
     */
    fun physical(session: Session, span: KeyboardSpan, chart: SongChart, hand: SongHand = SongHand.NONE): SongPlacement {
      val (low, high) = span.ends
      val scale = span.keyScale
      val highest = StudioKeys.whiteIndex(chart.lanes.last())
      val starts = span.first..span.last - highest step 7
      val startWhite = when (hand) {
        SongHand.LEFT -> starts.first
        SongHand.RIGHT -> starts.last
        SongHand.NONE -> starts.minBy { abs(it + highest / 2f - span.cardAt) }
      }
      val at = span.at(startWhite) + Vector3.Up * (.006f * scale)
      val scene = session.scene
      val pose = Pose(at, KeyboardSpan.level(high.tip - low.tip))
      return SongPlacement(scene.activitySpace, pose, scale, StudioKeys.semitoneOfWhite(startWhite),
        (high.tip.y - low.tip.y) / (span.last - span.first) / scale, low.midi..high.midi, .060f / scale, .012f / scale)
    }

    fun virtual(board: Entity): SongPlacement {
      val scale = StudioKeys.PITCH / KeyboardSpan.FULL_SIZE_PITCH
      val front = .053f
      return SongPlacement(board, Pose(Vector3(StudioKeys.whiteX(0), StudioKeys.WHITE_TOP + .006f, front)),
        scale, 60, 0f, 60 until 60 + StudioKeys.KEY_COUNT, (front - StudioKeys.BLACK_FRONT + .012f) / scale,
        (StudioKeys.BLACK_TOP - StudioKeys.WHITE_TOP) / scale)
    }
  }
}

/** Whose finger numbers a song shows at the keys. */
internal enum class SongHand { NONE, RIGHT, LEFT }

/**
 * Draw at panel resolution. The two lines are also exposed to accessibility as ordinary text. When a
 * song is over its lower half becomes two things to tap, side by side: play it again, or put it away.
 */
private class SongReadout(context: Context, again: () -> Unit, done: () -> Unit) : FrameLayout(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private var top = ""
  private var bottom = ""
  private val againLabel = context.getString(R.string.song_again)
  private val doneLabel = context.getString(R.string.song_done)
  val again = target(againLabel, again)
  val done = target(doneLabel, done)
  private val choices = LinearLayout(context).apply {
    addView(this@SongReadout.again, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    addView(this@SongReadout.done, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    visibility = GONE
  }
  val asking get() = choices.visibility == VISIBLE

  init {
    setWillNotDraw(false)
    addView(choices, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
  }

  // Each half of the panel is one target: easier to point at than a button the size of its word.
  private fun target(label: String, act: () -> Unit) = View(context).apply {
    contentDescription = label
    setOnClickListener { act() }
  }

  fun show(top: String, bottom: String) {
    if (this.top == top && this.bottom == bottom && !asking) return
    this.top = top
    this.bottom = bottom
    choices.visibility = GONE
    contentDescription = "$top. $bottom"
    invalidate()
  }

  /** The song is over: its result, and what to do next. */
  fun ask(result: String) {
    top = result
    bottom = ""
    choices.visibility = VISIBLE
    contentDescription = result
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
    ink.color = Color.rgb(13, 28, 34)
    canvas.drawRoundRect(0f, 0f, 420f, 104f, 16f, 16f, ink)
    ink.color = Color.rgb(104, 229, 238)
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fit(top, 26f, 388f)
    canvas.drawText(top, 16f, 36f, ink)
    ink.typeface = Typeface.DEFAULT_BOLD
    if (asking) {
      ink.textAlign = Paint.Align.CENTER
      for ((i, label) in listOf(againLabel, doneLabel).withIndex()) {
        val left = 12f + i * 202f
        ink.style = Paint.Style.FILL
        ink.color = if (i == 0) Color.rgb(24, 92, 78) else Color.rgb(40, 58, 66)
        canvas.drawRoundRect(left, 50f, left + 194f, 94f, 12f, 12f, ink)
        // A dark fill is all but absent on see-through glasses: the bright edge is what shows where to tap.
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 2.5f
        ink.color = if (i == 0) Color.rgb(96, 232, 176) else Color.rgb(160, 186, 196)
        canvas.drawRoundRect(left + 1.5f, 51.5f, left + 192.5f, 92.5f, 11f, 11f, ink)
        ink.style = Paint.Style.FILL
        ink.color = Color.WHITE
        fit(label, 26f, 170f)
        canvas.drawText(label, left + 97f, 81f, ink)
      }
    } else {
      ink.color = Color.WHITE
      fit(bottom, 31f, 388f)
      canvas.drawText(bottom, 16f, 81f, ink)
    }
    canvas.restore()
  }
}

/** Only the handful of visible chips move each frame. All scene nodes are reused across songs. */
internal class SongRunway(activity: MainActivity, private val session: Session, private val models: Map<String, GltfModel>,
  replay: () -> Unit, done: () -> Unit) {
  private val root = Entity.create(session, "Song runway")
  private fun mesh(name: String) = GltfModelEntity.create(session, models.getValue(name), parent = root)
  private val rails = Array(6) { mesh("song_lane") }
  // At most one onset per eighth, with five eighths of lookahead and up to one eighth of grace after: seven
  // at once, and one to spare.
  private val chips = Array(8) { mesh("song_note") }
  private val drawn = IntArray(chips.size) { -1 }
  private val brackets = mesh("song_brackets")
  private var bracketNote = -1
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
  private val readout = SongReadout(activity, replay, done)
  private val panel = PanelEntity.create(session, readout, FloatSize2d(.162f, .040f), "Song timing", parent = root)
  private var rise = 0f

  private fun at(white: Int, progress: Float, lift: Float = 0f) = Pose(Vector3(
    white * KeyboardSpan.FULL_SIZE_PITCH, white * rise + progress.coerceAtLeast(0f) * .043f + lift, -progress * .146f))

  fun place(where: SongPlacement, chart: SongChart, hand: SongHand) {
    placement = where
    root.setEnabled(false)
    root.parent = where.parent
    if (where.parent === session.scene.activitySpace) refreshPhysicalOrigin() else root.setPose(where.origin)
    root.setScale(where.scale)
    rise = where.risePerKey
    rails.forEachIndexed { index, rail ->
      val pitch = chart.lanes.getOrNull(index)
      if (pitch != null) rail.setPose(at(StudioKeys.whiteIndex(pitch), 0f))
      rail.setEnabled(pitch != null)
    }
    chips.forEach { it.setEnabled(false) }
    drawn.fill(-1)
    brackets.setEnabled(false)
    bracketNote = -1
    fingerBadges.values.forEach { it.setEnabled(false) }
    fingers = chart.notes.indices.map { if (hand == SongHand.NONE) null else chart.finger(it, hand == SongHand.RIGHT) }
    badge = null
    badgeNote = -1
    // The finger to start on is there through the count-in.
    showFinger(chart, 0)
    success.setEnabled(false)
    retry.setEnabled(false)
    pulse = null
    val middle = StudioKeys.whiteIndex(chart.lanes.last()) * .5f
    panel.setPose(Pose(Vector3(middle * KeyboardSpan.FULL_SIZE_PITCH, middle * rise + .073f, -.151f),
      Quaternion.fromEulerAngles(-38f, 0f, 0f)))
    root.setEnabled(true)
  }

  fun label(title: String, detail: String) = readout.show(title, detail)

  /** The song is over: shows how it went, with Again and Done to tap. */
  fun finished(result: String) = readout.ask(result)

  /** Lays the number of the finger for a note just in front of its key, or puts the number away. */
  private fun showFinger(chart: SongChart, note: Int) {
    if (note == badgeNote) return
    badgeNote = note
    val next = fingers.getOrNull(note)?.let { fingerBadges.getValue(it) }
    if (next !== badge) badge?.setEnabled(false)
    badge = next
    next?.apply {
      val key = StudioKeys.whiteIndex(chart.notes[note].semitone)
      setPose(Pose(Vector3(key * KeyboardSpan.FULL_SIZE_PITCH, key * rise + .003f, .013f)))
      setEnabled(true)
    }
  }

  fun draw(run: SongRun, now: Long) {
    for (slot in chips.indices) {
      val i = drawn[slot]
      if (i >= 0 && (run.hit(i) || i < run.nextExpired)) {
        chips[slot].setEnabled(false)
        drawn[slot] = -1
      }
    }
    var next = -1
    val finalBeat = run.timeFor(2)
    for (i in run.nextExpired until run.due.size) {
      val remaining = run.due[i] - now
      if (remaining > run.approachMs) break
      if (run.hit(i)) continue
      if (next < 0 && remaining <= finalBeat) next = i
      val slot = i % chips.size
      chips[slot].setPose(at(StudioKeys.whiteIndex(run.chart.notes[i].semitone), remaining.toFloat() / run.approachMs))
      if (drawn[slot] != i) {
        chips[slot].setEnabled(true)
        drawn[slot] = i
      }
    }
    if (next != bracketNote) {
      if (next >= 0) brackets.setPose(at(StudioKeys.whiteIndex(run.chart.notes[next].semitone), 0f, .001f))
      brackets.setEnabled(next >= 0)
      bracketNote = next
    }
    if (next >= 0) {
      val remaining = ((run.due[next] - now).toFloat() / finalBeat).coerceIn(0f, 1f)
      brackets.setScale(.86f + .50f * remaining)
    }
    // The finger number moves on as soon as its note has been played or has gone by.
    var upcoming = run.nextExpired
    while (upcoming < run.due.size && run.hit(upcoming)) upcoming++
    showFinger(run.chart, upcoming)
    if (pulse != null && now >= pulseUntil) {
      pulse?.setEnabled(false)
      pulse = null
    }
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
    if (root.getPose() != at) root.setPose(at)
  }

  fun hide() { root.parent = null }
}
