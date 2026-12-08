package com.pianoreflex.trainer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dragging [view] sideways turns the wheel: pulled to the left, the next song comes round from the
 * right. A third of the view's width is one song. A touch that turns nothing is a tap.
 *
 * @param once whether a drag turns the wheel one song and no more. A card moves with the wheel, so how
 * far a finger has come along it says nothing once it has turned.
 */
@SuppressLint("ClickableViewAccessibility")
internal fun turnByDragging(view: View, once: Boolean, turn: (Int) -> Unit) {
  var from = 0f
  var turned = false
  view.setOnTouchListener { _, event ->
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> { from = event.x; turned = false }
      MotionEvent.ACTION_MOVE -> if (!(once && turned)) {
        val step = view.width.coerceAtLeast(1) / 3f
        while (event.x - from <= -step && !(once && turned)) { from -= step; turned = true; turn(1) }
        while (event.x - from >= step && !(once && turned)) { from += step; turned = true; turn(-1) }
      }
      MotionEvent.ACTION_UP -> if (!turned) view.performClick()
    }
    true
  }
}

/**
 * One song on the wheel. The card at the front is the song that is chosen; any other comes round when
 * tapped, and a card pulled sideways takes the wheel round with it.
 */
internal class SongCard(context: Context, initial: SongChart) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  var chosen = false
    set(value) {
      if (field == value) return
      field = value
      invalidate()
    }

  var chart = initial
    set(value) {
      if (field === value) return
      field = value
      contentDescription = "${value.title}, ${value.composer}"
      invalidate()
    }

  init { contentDescription = "${chart.title}, ${chart.composer}" }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    ink.style = Paint.Style.FILL
    ink.color = if (chosen) Color.rgb(20, 44, 52) else Color.rgb(13, 28, 34)
    canvas.drawRoundRect(0f, 0f, W, H, 18f, 18f, ink)
    // On see-through glasses the fill is hardly there: the edge is the card.
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = if (chosen) 5f else 2.5f
    ink.color = if (chosen) Color.rgb(255, 200, 66) else Color.rgb(60, 150, 176)
    canvas.drawRoundRect(3f, 3f, W - 3f, H - 3f, 16f, 16f, ink)
    ink.style = Paint.Style.FILL
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = Typeface.DEFAULT_BOLD
    ink.color = if (chosen) Color.WHITE else Color.rgb(168, 226, 236)
    ink.textSize = 34f
    while (ink.measureText(chart.title) > W - 28f && ink.textSize > 17f) ink.textSize -= 1f
    canvas.drawText(chart.title, W / 2, 62f, ink)
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    ink.color = if (chosen) Color.rgb(255, 214, 120) else Color.rgb(104, 180, 196)
    ink.textSize = 23f
    canvas.drawText(chart.composer, W / 2, 100f, ink)
    canvas.restore()
  }

  companion object {
    const val W = 300f
    const val H = 132f
  }
}

/**
 * The sign above the wheel: the chosen song, the three ways to play it, each a button that starts it,
 * and whose finger numbers to show. Choosing a song and starting it are different places to tap, and
 * only the buttons with the triangle on them start anything.
 */
internal class SongDeck(context: Context, private val listener: Listener) : ViewGroup(context) {
  interface Listener {
    /** One song on, or one back. */
    fun turn(by: Int)
    fun choose()
    fun path()
    fun play(pace: SongPace)
    /** The next choice of whose fingers to show. */
    fun fingers()
    fun close()
    /** The hit line [line] steps further from the player, and the whole runway [slide] steps to the right. */
    fun nudge(line: Int, slide: Int)
  }

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private val places = mutableMapOf<View, RectF>()
  private var title = ""
  private var detail = ""
  private var paceLines = List(3) { "" to "" }
  private var fingerLine = ""
  private var adjustLine = ""
  private var adjustable = false
  var adjusting = false
    private set

  val previous = target(R.string.song_previous, 0f, 0f, 64f, 76f) { listener.turn(-1) }
  val next = target(R.string.song_next_song, 416f, 0f, 480f, 76f) { listener.turn(1) }
  val strip = target(R.string.song_choose, 64f, 0f, 416f, 76f) { listener.choose() }
  val paces = SongPace.values().mapIndexed { i, pace ->
    target(R.string.song_play, 8f + i * 156f, 82f, 158f + i * 156f, 144f) { listener.play(pace) }
  }
  val fingers = target(R.string.song_fingers, 8f, 152f, 152f, 194f) { listener.fingers() }
  val path = target(R.string.song_parallel, 158f, 152f, 293f, 194f) { listener.path() }
  val adjust = target(R.string.song_adjust, 299f, 152f, 378f, 194f) { page(true) }
  val close = target(R.string.song_close, 384f, 152f, 472f, 194f) { listener.close() }
  val further = target(R.string.song_line_further, 8f, 82f, 122f, 144f) { listener.nudge(1, 0) }
  val nearer = target(R.string.song_line_nearer, 126f, 82f, 240f, 144f) { listener.nudge(-1, 0) }
  val left = target(R.string.song_slide_left, 244f, 82f, 354f, 144f) { listener.nudge(0, -1) }
  val right = target(R.string.song_slide_right, 358f, 82f, 472f, 144f) { listener.nudge(0, 1) }
  val adjusted = target(R.string.song_adjust_done, 344f, 152f, 472f, 194f) { page(false) }
  private val browsing = paces + listOf(fingers, path, adjust, close)
  private val nudging = listOf(further, nearer, left, right, adjusted)

  init {
    setWillNotDraw(false)
    // Dragging the name of the song turns the wheel for as long as it is dragged.
    turnByDragging(strip, false) { listener.turn(it) }
    page(false)
  }

  private fun target(label: Int, l: Float, t: Float, r: Float, b: Float, act: () -> Unit) = View(context).also {
    it.contentDescription = context.getString(label)
    it.setOnClickListener { act() }
    places[it] = RectF(l, t, r, b)
    addView(it)
  }

  private fun page(adjusting: Boolean) {
    this.adjusting = adjusting && adjustable
    for (view in browsing) view.visibility = if (this.adjusting) GONE else VISIBLE
    for (view in nudging) view.visibility = if (this.adjusting) VISIBLE else GONE
    if (!adjustable) adjust.visibility = GONE
    invalidate()
  }

  /**
   * @param paceLines for each way of playing, what it is and what there is to say about it.
   * @param adjustLine where the hit line is, for the page that moves it, or null on keys that were not measured.
   */
  fun show(title: String, detail: String, paceLines: List<Pair<String, String>>, fingerLine: String, adjustLine: String?, parallel: Boolean) {
    this.title = title
    this.detail = detail
    this.paceLines = paceLines
    this.fingerLine = fingerLine
    this.adjustLine = adjustLine ?: ""
    adjustable = adjustLine != null
    contentDescription = "$title. $detail"
    strip.contentDescription = context.getString(R.string.song_open_list, title)
    path.contentDescription = context.getString(if (parallel) R.string.song_parallel else R.string.song_hub_path)
    for ((i, view) in paces.withIndex()) view.contentDescription = context.getString(R.string.song_play_as, paceLines[i].first, title)
    fingers.contentDescription = fingerLine
    page(adjusting)
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / W
    val sy = (b - t) / H
    for ((view, at) in places) {
      view.layout((at.left * sx).roundToInt(), (at.top * sy).roundToInt(), (at.right * sx).roundToInt(), (at.bottom * sy).roundToInt())
    }
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  private fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    while (ink.measureText(text) > room && ink.textSize > 12f) ink.textSize -= 1f
  }

  private fun edge(canvas: Canvas, at: RectF, colour: Int, fill: Int) {
    ink.style = Paint.Style.FILL
    ink.color = fill
    canvas.drawRoundRect(at, 12f, 12f, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2.5f
    ink.color = colour
    canvas.drawRoundRect(at.left + 1.5f, at.top + 1.5f, at.right - 1.5f, at.bottom - 1.5f, 11f, 11f, ink)
    ink.style = Paint.Style.FILL
  }

  /** A triangle pointing right (+1) or left (-1), [size] across, with its middle at x, y. */
  private fun arrow(canvas: Canvas, x: Float, y: Float, size: Float, way: Int, colour: Int) {
    shape.rewind()
    shape.moveTo(x + way * size * .5f, y)
    shape.lineTo(x - way * size * .5f, y - size * .6f)
    shape.lineTo(x - way * size * .5f, y + size * .6f)
    shape.close()
    ink.style = Paint.Style.FILL
    ink.color = colour
    canvas.drawPath(shape, ink)
  }

  private fun button(canvas: Canvas, view: View, label: String, colour: Int = QUIET, fill: Int = Color.rgb(30, 46, 54)) {
    val at = places.getValue(view)
    edge(canvas, at, colour, fill)
    ink.color = Color.WHITE
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fit(label, 21f, at.width() - 16f)
    canvas.drawText(label, at.centerX(), at.centerY() + ink.textSize * .36f, ink)
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    ink.style = Paint.Style.FILL
    ink.color = Color.rgb(13, 28, 34)
    canvas.drawRoundRect(0f, 0f, W, H, 18f, 18f, ink)
    // The song, with an arrow at each end to go round by.
    arrow(canvas, 32f, 38f, 26f, -1, BRIGHT)
    arrow(canvas, 448f, 38f, 26f, 1, BRIGHT)
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = Typeface.DEFAULT_BOLD
    ink.color = Color.WHITE
    fit(title, 31f, 276f)
    canvas.drawText(title, W / 2, 36f, ink)
    ink.strokeWidth = 3f
    ink.color = BRIGHT
    for (y in 17..29 step 6) canvas.drawLine(75f, y.toFloat(), 91f, y.toFloat(), ink)
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    ink.color = BRIGHT
    fit(detail, 20f, 340f)
    canvas.drawText(detail, W / 2, 63f, ink)
    if (adjusting) {
      button(canvas, further, context.getString(R.string.song_line_further))
      button(canvas, nearer, context.getString(R.string.song_line_nearer))
      button(canvas, left, context.getString(R.string.song_slide_left))
      button(canvas, right, context.getString(R.string.song_slide_right))
      ink.textAlign = Paint.Align.LEFT
      ink.color = BRIGHT
      fit(adjustLine, 20f, 324f)
      canvas.drawText(adjustLine, 12f, 180f, ink)
      button(canvas, adjusted, context.getString(R.string.song_adjust_done), GO, Color.rgb(24, 92, 78))
    } else {
      // The three that start the song: green, each with the triangle that means play.
      for ((i, view) in paces.withIndex()) {
        val at = places.getValue(view)
        edge(canvas, at, GO, Color.rgb(24, 92, 78))
        arrow(canvas, at.left + 19f, at.top + 22f, 15f, 1, GO)
        ink.color = Color.WHITE
        ink.textAlign = Paint.Align.LEFT
        ink.typeface = Typeface.DEFAULT_BOLD
        fit(paceLines[i].first, 21f, at.width() - 40f)
        canvas.drawText(paceLines[i].first, at.left + 32f, at.top + 29f, ink)
        ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        ink.color = Color.rgb(170, 240, 206)
        fit(paceLines[i].second, 16f, at.width() - 20f)
        canvas.drawText(paceLines[i].second, at.left + 10f, at.top + 52f, ink)
      }
      button(canvas, fingers, fingerLine)
      button(canvas, path, path.contentDescription.toString())
      if (adjustable) button(canvas, adjust, context.getString(R.string.song_adjust))
      button(canvas, close, context.getString(R.string.song_close_short))
    }
    canvas.restore()
  }

  companion object {
    const val W = 480f
    const val H = 200f
    private val BRIGHT = Color.rgb(104, 229, 238)
    private val QUIET = Color.rgb(160, 186, 196)
    private val GO = Color.rgb(96, 232, 176)
  }
}

/**
 * The songs, going round the hub on a wheel of cards. Three are seen at a time: the one at the front is
 * the song chosen, and the sign above the wheel is about that one. Tap a card at the side or an arrow on
 * the sign, or drag a card or the song's name sideways, and the wheel turns.
 */
internal class SongCarousel(context: Context, session: Session, stage: Entity, private val songs: List<SongChart>,
  listener: SongDeck.Listener, pick: (Int) -> Unit) {
  // At most four cards enter the visible arc. Reuse these surfaces even as the library grows.
  private val cards = List(5) { SongCard(context, songs.first()) }
  private val panels = cards.mapIndexed { i, card ->
    card.setOnClickListener { pick(songs.indexOf(card.chart)) }
    turnByDragging(card, true) { listener.turn(it) }
    PanelEntity.create(session, card, FloatSize2d(CARD_WIDTH, CARD_WIDTH * SongCard.H / SongCard.W), "Song card ${i + 1}", parent = stage)
      .apply { setEnabled(false) }
  }
  val deck = SongDeck(context, listener)
  private val sign = PanelEntity.create(session, deck, FloatSize2d(DECK_WIDTH, DECK_WIDTH * SongDeck.H / SongDeck.W), "Songs", parent = stage)
    .apply { setEnabled(false) }
  private var hub = Vector3.Zero
  /** Which card is at the front, counted on round and round: the wheel turns the short way to it. */
  private var target = 0
  private var position = 0f
  private var movedAt = 0L
  var open = false
    private set

  /** The song at the front, or the one coming to it. */
  val chosen get() = Math.floorMod(target, songs.size)
  val turning get() = position != target.toFloat()

  /** Sets the wheel about the hub, given where that is on the stage. */
  fun place(hub: Vector3) {
    this.hub = hub
    sign.setPose(Pose(hub + Vector3(0f, DECK_UP, DECK_BACK), Quaternion.fromEulerAngles(-30f, 0f, 0f)))
    if (open) lay()
  }

  /** Opens the wheel with a song at the front. */
  fun show(index: Int) {
    target = index
    position = index.toFloat()
    open = true
    sign.setEnabled(true)
    mark()
    lay()
  }

  /** Folds the wheel away while a song is played. */
  fun fold() {
    open = false
    panels.forEach { it.setEnabled(false) }
    sign.setEnabled(false)
  }

  fun turn(by: Int) {
    target += by
    mark()
  }

  /** Brings a song round to the front, the short way. */
  fun choose(index: Int) = turn(offset(index.toFloat(), chosen.toFloat()).roundToInt())

  private fun mark() = cards.forEachIndexed { slot, card -> card.chosen = panels[slot].isEnabled() && card.chart === songs[chosen] }

  /** How many cards round from [from] a card is, the short way: negative to the left. */
  private fun offset(card: Float, from: Float): Float {
    val n = songs.size
    return ((card - from) % n + n * 1.5f) % n - n * .5f
  }

  /** Moves the wheel on towards the chosen song. Returns whether it is still turning. */
  fun frame(now: Long, animate: Boolean): Boolean {
    val passed = (now - movedAt).coerceIn(0, 100)
    movedAt = now
    if (!open || !turning) return false
    val left = target - position
    position = if (!animate || abs(left) < .004f) target.toFloat() else position + left * (1f - exp(-passed / EASE_MS))
    lay()
    return turning
  }

  private fun lay() {
    val center = position.roundToInt()
    for (place in center - 2..center + 2) {
      val slot = Math.floorMod(place, cards.size)
      val panel = panels[slot]
      val round = (place - position) * STEP
      val seen = abs(round) <= SEEN
      if (seen) {
        val index = Math.floorMod(place, songs.size)
        cards[slot].chart = songs[index]
        cards[slot].chosen = index == chosen
        val angle = Math.toRadians(round.toDouble()).toFloat()
        panel.setPose(Pose(hub + Vector3(RADIUS * sin(angle), CARD_UP, RADIUS * cos(angle)),
          Quaternion.fromAxisAngle(Vector3.Up, round) * Quaternion.fromAxisAngle(Vector3.Right, -CARD_TILT)))
        // The one at the front stands out; the others shrink away to the sides.
        panel.setScale(FRONT - (FRONT - SIDE) * (abs(round) / STEP).coerceAtMost(1f))
      }
      if (panel.isEnabled() != seen) panel.setEnabled(seen)
    }
  }

  companion object {
    const val CARD_WIDTH = .096f
    const val DECK_WIDTH = .240f
    /** The cards go round the hub at this distance, a little below its middle, leaning back to face the player. */
    const val RADIUS = .125f
    const val CARD_UP = -.012f
    const val CARD_TILT = 26f
    /** Degrees from one card to the next. Only those within [SEEN] of the front are shown. */
    const val STEP = 45f
    const val SEEN = 80f
    const val FRONT = 1.12f
    const val SIDE = .82f
    /** The sign is this far above the hub, and a little behind it. */
    const val DECK_UP = .115f
    const val DECK_BACK = -.035f
    private const val EASE_MS = 70f
  }
}
