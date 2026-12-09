package com.pianoreflex.trainer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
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

/** Gold for a star that has been earned; one still to earn is only its outline. */
internal val STAR_GOLD = Color.rgb(255, 200, 66)
private val STAR_EMPTY = Color.rgb(112, 132, 138)

/**
 * Three stars in a row from [left], each [r] from middle to point, the first [earned] of them filled.
 * They are drawn, not written: a star is not in every font.
 */
internal fun drawStars(canvas: Canvas, ink: Paint, shape: Path, left: Float, y: Float, r: Float, earned: Int) {
  for (star in 0 until 3) {
    val x = left + r + star * r * 2.5f
    shape.rewind()
    for (point in 0 until 10) {
      val reach = if (point % 2 == 0) r else r * .44f
      val angle = Math.toRadians(-90.0 + point * 36.0)
      val px = x + reach * cos(angle).toFloat()
      val py = y + reach * sin(angle).toFloat()
      if (point == 0) shape.moveTo(px, py) else shape.lineTo(px, py)
    }
    shape.close()
    if (star < earned) {
      ink.style = Paint.Style.FILL
      ink.color = STAR_GOLD
    } else {
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = (r * .16f).coerceAtLeast(1.2f)
      ink.color = STAR_EMPTY
    }
    canvas.drawPath(shape, ink)
  }
  ink.style = Paint.Style.FILL
}

/**
 * One song on the wheel. The card at the front is the song that is chosen; any other comes round when
 * tapped, and a card pulled sideways takes the wheel round with it. Under its name are the stars it has
 * been played for: the most at any pace.
 */
internal class SongCard(context: Context, initial: SongChart) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  var chosen = false
    set(value) {
      if (field == value) return
      field = value
      invalidate()
    }

  var stars = 0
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
    canvas.drawText(chart.title, W / 2, 52f, ink)
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    ink.color = if (chosen) Color.rgb(255, 214, 120) else Color.rgb(104, 180, 196)
    ink.textSize = 23f
    while (ink.measureText(chart.composer) > W - 28f && ink.textSize > 15f) ink.textSize -= 1f
    canvas.drawText(chart.composer, W / 2, 84f, ink)
    drawStars(canvas, ink, shape, W / 2 - 31.5f, 108f, 9f, stars)
    canvas.restore()
  }

  companion object {
    const val W = 300f
    const val H = 132f
  }
}

/**
 * The console under the wheel: an arrow at each end to turn the wheel by, and between them the three ways
 * to play the song at the front, each a button that starts it. Under those is what else can be done: see
 * every song at once, practise one part of this one, hear it, or change how songs are shown. Choosing a
 * song and starting it are different places to tap, and only the buttons with the triangle on them start
 * anything to play. The song itself is named once, on its card, right above.
 *
 * What is set once and left alone is on a page of its own, behind Options: whose finger numbers to show,
 * which way the notes come, how fast practice goes and, on measured keys, where the hit line lies.
 */
internal class SongDeck(context: Context, private val listener: Listener) : ViewGroup(context) {
  interface Listener {
    /** One song on, or one back. */
    fun turn(by: Int)
    /** Every song at once, to go straight to one. */
    fun choose()
    fun play(pace: SongPace)
    /** Plays the song by itself, to be heard and watched. */
    fun listen()
    /** The next part of the song to practise by itself, and after the last of them the whole song again. */
    fun part()
    fun path()
    /** The next choice of whose fingers to show. */
    fun fingers()
    /** The next choice of how fast practice goes. */
    fun speed()
    fun close()
    /** The hit line [line] steps further from the player, and the whole runway [slide] steps to the right. */
    fun nudge(line: Int, slide: Int)
  }

  private enum class Page { MAIN, OPTIONS, ADJUST }

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private val places = mutableMapOf<View, RectF>()
  private var title = ""
  private var detail = ""
  private var paceLines = List(3) { "" to "" }
  private var paceStars = List(3) { -1 }
  private var partLine: String? = null
  private var fingerLine = ""
  private var pathLine = ""
  private var speedLine = ""
  private var adjustLine = ""
  private var adjustable = false
  private var page = Page.MAIN
  /** When the page was last turned: long ago, before the first time. */
  private var turnedAt = -PAGE_GUARD_MS
  val adjusting get() = page == Page.ADJUST
  /** Whether the page of things to set is the one showing. */
  val setting get() = page == Page.OPTIONS

  // The arrows are at the ends of the console, under the cards at the sides of the wheel that they bring round.
  val previous = target(R.string.song_previous, 6f, 6f, 66f, 78f) { listener.turn(-1) }
  val next = target(R.string.song_next_song, 494f, 6f, 554f, 78f) { listener.turn(1) }
  val paces = SongPace.values().mapIndexed { i, pace ->
    target(R.string.song_play, 72f + i * 140f, 6f, 206f + i * 140f, 78f) { listener.play(pace) }
  }
  val all = target(R.string.song_all, 6f, 86f, 132f, 126f) { listener.choose() }
  val part = target(R.string.song_whole, 138f, 86f, 268f, 126f) { listener.part() }
  val listen = target(R.string.song_listen, 274f, 86f, 366f, 126f) { listener.listen() }
  val options = target(R.string.song_options, 372f, 86f, 470f, 126f) { page(Page.OPTIONS) }
  val close = target(R.string.song_close, 476f, 86f, 554f, 126f) { listener.close() }
  val fingers = target(R.string.song_fingers, 6f, 6f, 186f, 78f) { listener.fingers() }
  val path = target(R.string.song_parallel, 190f, 6f, 370f, 78f) { listener.path() }
  val speed = target(R.string.song_speed, 374f, 6f, 554f, 78f) { listener.speed() }
  val adjust = target(R.string.song_adjust, 6f, 86f, 150f, 126f) { page(Page.ADJUST) }
  val done = target(R.string.song_adjust_done, 410f, 86f, 554f, 126f) { page(Page.MAIN) }
  val further = target(R.string.song_line_further, 6f, 6f, 140f, 78f) { listener.nudge(1, 0) }
  val nearer = target(R.string.song_line_nearer, 144f, 6f, 278f, 78f) { listener.nudge(-1, 0) }
  val left = target(R.string.song_slide_left, 282f, 6f, 416f, 78f) { listener.nudge(0, -1) }
  val right = target(R.string.song_slide_right, 420f, 6f, 554f, 78f) { listener.nudge(0, 1) }
  val adjusted = target(R.string.song_adjust_done, 430f, 86f, 554f, 126f) { page(Page.MAIN) }
  private val pages = mapOf(
    Page.MAIN to paces + listOf(previous, next, all, part, listen, options, close),
    Page.OPTIONS to listOf(fingers, path, speed, adjust, done),
    Page.ADJUST to listOf(further, nearer, left, right, adjusted))

  init {
    setWillNotDraw(false)
    page(Page.MAIN)
  }

  private fun target(label: Int, l: Float, t: Float, r: Float, b: Float, act: () -> Unit) = View(context).also {
    it.contentDescription = context.getString(label)
    // A second tap that comes with the one that turned the page is not for what the new page has put under it.
    it.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (SystemClock.elapsedRealtime() - turnedAt >= PAGE_GUARD_MS && !taps.stray(this)) {
        taps.taken(this)
        act()
      }
    }
    places[it] = RectF(l, t, r, b)
    addView(it)
  }

  private fun page(to: Page) {
    val shown = if (to == Page.ADJUST && !adjustable) Page.OPTIONS else to
    if (shown != page) turnedAt = SystemClock.elapsedRealtime()
    page = shown
    for ((which, views) in pages) for (view in views) view.visibility = if (which == page) VISIBLE else GONE
    if (!adjustable) adjust.visibility = GONE
    if (partLine == null) part.visibility = GONE
    invalidate()
  }

  /** Back to the page a song is started from: the wheel has just been opened. */
  fun home() = page(Page.MAIN)

  /**
   * @param paceLines for each way of playing, what it is and what there is to say about it.
   * @param paceStars the stars each has been played for, or -1 where none are kept.
   * @param partLine which part of the song is chosen, or that it is the whole of it; null for a song too short to have parts.
   * @param adjustLine where the hit line is, for the page that moves it, or null on keys that were not measured.
   */
  fun show(title: String, detail: String, paceLines: List<Pair<String, String>>, paceStars: List<Int>, partLine: String?,
    fingerLine: String, pathLine: String, speedLine: String, adjustLine: String?) {
    this.title = title
    this.detail = detail
    this.paceLines = paceLines
    this.paceStars = paceStars
    this.partLine = partLine
    this.fingerLine = fingerLine
    this.pathLine = pathLine
    this.speedLine = speedLine
    this.adjustLine = adjustLine ?: ""
    adjustable = adjustLine != null
    contentDescription = "$title. $detail"
    all.contentDescription = context.getString(R.string.song_open_list, title)
    for ((i, view) in paces.withIndex()) view.contentDescription = context.getString(R.string.song_play_as, paceLines[i].first, title)
    listen.contentDescription = context.getString(R.string.song_listen_to, title)
    part.contentDescription = partLine ?: context.getString(R.string.song_whole)
    fingers.contentDescription = fingerLine
    path.contentDescription = pathLine
    speed.contentDescription = speedLine
    page(page)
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

  /** @param inset room kept clear at the left of the word, for what is drawn there. */
  private fun button(canvas: Canvas, view: View, label: String, colour: Int = QUIET, fill: Int = Color.rgb(30, 46, 54), inset: Float = 0f) {
    val at = places.getValue(view)
    edge(canvas, at, colour, fill)
    ink.color = Color.WHITE
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fit(label, 21f, at.width() - 16f - inset)
    canvas.drawText(label, at.centerX() + inset / 2, at.centerY() + ink.textSize * .36f, ink)
  }

  /** Something to set: what it is, small, over what it is set to. A tap goes on to the next choice. */
  private fun choice(canvas: Canvas, view: View, what: Int, value: String) {
    val at = places.getValue(view)
    edge(canvas, at, QUIET, Color.rgb(30, 46, 54))
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    ink.color = BRIGHT
    fit(context.getString(what), 16f, at.width() - 16f)
    canvas.drawText(context.getString(what), at.centerX(), at.top + 27f, ink)
    ink.typeface = Typeface.DEFAULT_BOLD
    ink.color = Color.WHITE
    fit(value, 21f, at.width() - 16f)
    canvas.drawText(value, at.centerX(), at.top + 54f, ink)
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    ink.style = Paint.Style.FILL
    ink.color = Color.rgb(13, 28, 34)
    canvas.drawRoundRect(0f, 0f, W, H, 18f, 18f, ink)
    when (page) {
      Page.ADJUST -> {
        button(canvas, further, context.getString(R.string.song_line_further))
        button(canvas, nearer, context.getString(R.string.song_line_nearer))
        button(canvas, left, context.getString(R.string.song_slide_left))
        button(canvas, right, context.getString(R.string.song_slide_right))
        ink.textAlign = Paint.Align.LEFT
        ink.color = BRIGHT
        fit(adjustLine, 19f, 404f)
        canvas.drawText(adjustLine, 12f, 103f, ink)
        // What to go by: the outlines are drawn where the black keys should be.
        val hint = context.getString(R.string.song_adjust_hint)
        ink.color = QUIET
        fit(hint, 16f, 404f)
        canvas.drawText(hint, 12f, 122f, ink)
        button(canvas, adjusted, context.getString(R.string.song_adjust_done), GO, Color.rgb(24, 92, 78))
      }
      Page.OPTIONS -> {
        choice(canvas, fingers, R.string.song_fingers, fingerLine.substringAfter(": ").replaceFirstChar { it.uppercase() })
        choice(canvas, path, R.string.song_path, pathLine)
        choice(canvas, speed, R.string.song_speed, speedLine.substringAfter(": "))
        if (adjustable) button(canvas, adjust, context.getString(R.string.song_adjust))
        button(canvas, done, context.getString(R.string.song_adjust_done), GO, Color.rgb(24, 92, 78))
      }
      Page.MAIN -> {
        // An arrow at each end to go round by: the one thing here that is neither green nor grey.
        for ((view, way) in listOf(previous to -1, next to 1)) {
          val at = places.getValue(view)
          edge(canvas, at, BRIGHT, Color.rgb(18, 50, 62))
          arrow(canvas, at.centerX(), at.centerY(), 28f, way, BRIGHT)
        }
        // The three that start the song: green, each with the triangle that means play, and the stars it has been played for.
        for ((i, view) in paces.withIndex()) {
          val at = places.getValue(view)
          edge(canvas, at, GO, Color.rgb(24, 92, 78))
          arrow(canvas, at.left + 18f, at.top + 20f, 14f, 1, GO)
          ink.color = Color.WHITE
          ink.textAlign = Paint.Align.LEFT
          ink.typeface = Typeface.DEFAULT_BOLD
          fit(paceLines[i].first, 20f, at.width() - 38f)
          canvas.drawText(paceLines[i].first, at.left + 30f, at.top + 27f, ink)
          ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
          ink.color = Color.rgb(170, 240, 206)
          fit(paceLines[i].second, 15f, at.width() - 18f)
          canvas.drawText(paceLines[i].second, at.left + 10f, at.top + 46f, ink)
          if (paceStars[i] >= 0) drawStars(canvas, ink, shape, at.left + 10f, at.top + 60f, 6.5f, paceStars[i])
        }
        // Every song at once: three lines for a list, and the word.
        button(canvas, all, context.getString(R.string.song_all), BRIGHT, Color.rgb(18, 50, 62), 26f)
        places.getValue(all).let { at ->
          ink.strokeWidth = 2.6f
          ink.color = BRIGHT
          for (line in -1..1) canvas.drawLine(at.left + 12f, at.centerY() + line * 6.5f, at.left + 28f, at.centerY() + line * 6.5f, ink)
        }
        partLine?.let { button(canvas, part, it.substringBefore(",")) }
        button(canvas, listen, context.getString(R.string.song_listen))
        button(canvas, options, context.getString(R.string.song_options))
        button(canvas, close, context.getString(R.string.song_close_short))
      }
    }
    canvas.restore()
  }

  companion object {
    const val W = 560f
    const val H = 132f
    /** For this long after the page is turned, nothing on the new one is taken to have been tapped. */
    const val PAGE_GUARD_MS = 350L
    private val BRIGHT = Color.rgb(104, 229, 238)
    private val QUIET = Color.rgb(160, 186, 196)
    private val GO = Color.rgb(96, 232, 176)
  }
}

/**
 * Every song at once, to go straight to one: its name, whose it is and the stars it has been played for.
 * It stands where the wheel does while it is up, in the room with the keys, and not on a window of the
 * app somewhere else. The song at the front of the wheel is the one marked. More songs than fit are on
 * further pages.
 */
internal class SongIndex(context: Context, private val songs: List<SongChart>, private val stars: (SongChart) -> Int,
  pick: (Int) -> Unit, back: () -> Unit) : ViewGroup(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private val places = mutableMapOf<View, RectF>()
  private var chosen = 0
  private var shownAt = -SongDeck.PAGE_GUARD_MS
  var page = 0
    private set
  val pages = (songs.size + PER_PAGE - 1) / PER_PAGE

  // A tap that comes with the one that put the list up is not for what the list has put under it.
  private fun target(label: String, at: RectF, act: () -> Unit) = View(context).also {
    it.contentDescription = label
    it.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (SystemClock.elapsedRealtime() - shownAt >= SongDeck.PAGE_GUARD_MS && !taps.stray(this)) {
        taps.taken(this)
        act()
      }
    }
    places[it] = at
    addView(it)
  }

  /** The places of the songs, down each column in turn. */
  val cells = List(PER_PAGE) { slot ->
    val left = 8f + (slot / ROWS) * 236f
    val top = 54f + (slot % ROWS) * 42f
    target("", RectF(left, top, left + 232f, top + 40f)) { songs.getOrNull(page * PER_PAGE + slot)?.let { pick(songs.indexOf(it)) } }
  }
  val back = target(context.getString(R.string.song_list_back), RectF(W - 134f, 7f, W - 8f, 47f), back)
  val earlier = target(context.getString(R.string.song_list_earlier), RectF(W - 330f, 7f, W - 274f, 47f)) { turn(-1) }
  val later = target(context.getString(R.string.song_list_later), RectF(W - 198f, 7f, W - 142f, 47f)) { turn(1) }

  init {
    setWillNotDraw(false)
    contentDescription = context.getString(R.string.song_all)
    lay()
  }

  /** Puts the list up at the page that has the song at the front of the wheel on it. */
  fun show(chosen: Int) {
    this.chosen = chosen
    page = (chosen / PER_PAGE).coerceIn(0, pages - 1)
    shownAt = SystemClock.elapsedRealtime()
    lay()
  }

  private fun turn(by: Int) {
    page = Math.floorMod(page + by, pages)
    shownAt = SystemClock.elapsedRealtime()
    lay()
  }

  private fun lay() {
    for ((slot, cell) in cells.withIndex()) {
      val song = songs.getOrNull(page * PER_PAGE + slot)
      cell.visibility = if (song == null) GONE else VISIBLE
      cell.contentDescription = song?.let { "${it.title}, ${it.composer}" } ?: ""
    }
    earlier.visibility = if (pages > 1) VISIBLE else GONE
    later.visibility = earlier.visibility
    invalidate()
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
    while (ink.measureText(text) > room && ink.textSize > 10f) ink.textSize -= .5f
  }

  private fun edge(canvas: Canvas, at: RectF, colour: Int, fill: Int, width: Float = 2f) {
    ink.style = Paint.Style.FILL
    ink.color = fill
    canvas.drawRoundRect(at, 9f, 9f, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = width
    ink.color = colour
    canvas.drawRoundRect(at.left + 1f, at.top + 1f, at.right - 1f, at.bottom - 1f, 8f, 8f, ink)
    ink.style = Paint.Style.FILL
  }

  private fun arrow(canvas: Canvas, at: RectF, way: Int) {
    shape.rewind()
    shape.moveTo(at.centerX() + way * 8f, at.centerY())
    shape.lineTo(at.centerX() - way * 8f, at.centerY() - 10f)
    shape.lineTo(at.centerX() - way * 8f, at.centerY() + 10f)
    shape.close()
    ink.color = BRIGHT
    canvas.drawPath(shape, ink)
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    ink.style = Paint.Style.FILL
    ink.color = Color.rgb(13, 28, 34)
    canvas.drawRoundRect(0f, 0f, W, H, 18f, 18f, ink)
    ink.textAlign = Paint.Align.LEFT
    ink.typeface = Typeface.DEFAULT_BOLD
    ink.color = Color.WHITE
    ink.textSize = 25f
    canvas.drawText(context.getString(R.string.song_list_title, songs.size), 16f, 36f, ink)
    if (pages > 1) {
      edge(canvas, places.getValue(earlier), BRIGHT, Color.rgb(18, 50, 62))
      arrow(canvas, places.getValue(earlier), -1)
      edge(canvas, places.getValue(later), BRIGHT, Color.rgb(18, 50, 62))
      arrow(canvas, places.getValue(later), 1)
      ink.textAlign = Paint.Align.CENTER
      ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      ink.color = BRIGHT
      ink.textSize = 20f
      canvas.drawText("${page + 1} / $pages", W - 236f, 34f, ink)
    }
    places.getValue(back).let { at ->
      edge(canvas, at, QUIET, Color.rgb(30, 46, 54), 2.5f)
      ink.textAlign = Paint.Align.CENTER
      ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      ink.color = Color.WHITE
      fit(context.getString(R.string.song_list_back), 21f, at.width() - 16f)
      canvas.drawText(context.getString(R.string.song_list_back), at.centerX(), at.centerY() + ink.textSize * .36f, ink)
    }
    for ((slot, cell) in cells.withIndex()) {
      val index = page * PER_PAGE + slot
      val song = songs.getOrNull(index) ?: continue
      val at = places.getValue(cell)
      val front = index == chosen
      edge(canvas, at, if (front) STAR_GOLD else Color.rgb(60, 150, 176), if (front) Color.rgb(20, 44, 52) else Color.rgb(13, 28, 34), if (front) 3f else 1.6f)
      ink.textAlign = Paint.Align.LEFT
      ink.typeface = Typeface.DEFAULT_BOLD
      ink.color = if (front) Color.WHITE else Color.rgb(200, 238, 244)
      fit(song.title, 17.5f, at.width() - 66f)
      canvas.drawText(song.title, at.left + 10f, at.top + 18f, ink)
      ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      ink.color = if (front) Color.rgb(255, 214, 120) else Color.rgb(104, 180, 196)
      fit(song.composer, 13f, at.width() - 20f)
      canvas.drawText(song.composer, at.left + 10f, at.top + 33.5f, ink)
      drawStars(canvas, ink, shape, at.right - 10f - 7f * 5.5f, at.top + 13f, 5.5f, stars(song))
    }
    canvas.restore()
  }

  companion object {
    const val W = 720f
    const val H = 392f
    const val ROWS = 8
    const val PER_PAGE = 3 * ROWS
    private val BRIGHT = Color.rgb(104, 229, 238)
    private val QUIET = Color.rgb(160, 186, 196)
  }
}

/**
 * The songs, going round the hub on a wheel of cards. Three are seen at a time: the one at the front is
 * the song chosen, and the console right under the wheel is about that one. Tap an arrow at an end of the
 * console or a card at the side, or drag a card sideways, and the wheel turns. All of it is in one small
 * part of the view, just beyond the keys: cards, console and keys are seen together.
 *
 * @param pick a card was tapped.
 * @param listed a song was chosen from the list of them all.
 */
internal class SongCarousel(context: Context, session: Session, stage: Entity, private val songs: List<SongChart>,
  listener: SongDeck.Listener, private val stars: (SongChart) -> Int, pick: (Int) -> Unit, listed: (Int) -> Unit) {
  // At most four cards enter the visible arc. Reuse these surfaces even as the library grows.
  private val cards = List(5) { SongCard(context, songs.first()) }
  private val panels = cards.mapIndexed { i, card ->
    card.setOnClickListener {
      // Each card is a panel of its own, and the wheel turns them under a tap.
      val taps = PanelTaps.of(context)
      if (!taps.stray(card)) {
        taps.taken(card)
        pick(songs.indexOf(card.chart))
      }
    }
    turnByDragging(card, true) { listener.turn(it) }
    PanelEntity.create(session, card, FloatSize2d(CARD_WIDTH, CARD_WIDTH * SongCard.H / SongCard.W), "Song card ${i + 1}", parent = stage)
      .apply { setEnabled(false) }
  }
  val deck = SongDeck(context, listener)
  private val sign = PanelEntity.create(session, deck, FloatSize2d(DECK_WIDTH, DECK_WIDTH * SongDeck.H / SongDeck.W), "Songs", parent = stage)
    .apply { setEnabled(false) }
  /** Every song at once. It takes the place of the wheel and its console while it is up. */
  val index = SongIndex(context, songs, stars, listed) { unlist() }
  private val list = PanelEntity.create(session, index, FloatSize2d(INDEX_WIDTH, INDEX_WIDTH * SongIndex.H / SongIndex.W), "All songs", parent = stage)
    .apply { setEnabled(false) }
  var listing = false
    private set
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
    sign.setPose(Pose(hub + Vector3(0f, DECK_UP, DECK_FRONT), SongRunway.FACING))
    list.setPose(Pose(hub + Vector3(0f, INDEX_UP, INDEX_FRONT), Quaternion.fromEulerAngles(-INDEX_TILT, 0f, 0f)))
    if (open) lay()
  }

  /** Opens the wheel with a song at the front. */
  fun show(index: Int) {
    target = index
    position = index.toFloat()
    open = true
    listing = false
    list.setEnabled(false)
    deck.home()
    sign.setEnabled(true)
    mark()
    lay()
  }

  /** Folds the wheel away while a song is played. */
  fun fold() {
    open = false
    listing = false
    panels.forEach { it.setEnabled(false) }
    sign.setEnabled(false)
    list.setEnabled(false)
  }

  /** Puts up every song at once, in place of the wheel. */
  fun list() {
    if (!open || listing) return
    listing = true
    // Where the wheel was going is where it is: nothing turns behind the list.
    position = target.toFloat()
    panels.forEach { it.setEnabled(false) }
    sign.setEnabled(false)
    index.show(chosen)
    list.setEnabled(true)
  }

  /** Back from the list to the wheel as it was. */
  fun unlist() {
    if (!listing) return
    listing = false
    list.setEnabled(false)
    if (!open) return
    sign.setEnabled(true)
    lay()
    mark()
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
      val seen = !listing && abs(round) <= SEEN
      if (seen) {
        val index = Math.floorMod(place, songs.size)
        cards[slot].chart = songs[index]
        cards[slot].stars = stars(songs[index])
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
    const val DECK_WIDTH = .280f
    const val INDEX_WIDTH = .360f
    /**
     * The cards go round the hub at this distance, a little above its middle, leaning back to face the player.
     * The one at the front is five centimetres beyond the hit line and seen just under the hub.
     */
    const val RADIUS = .115f
    const val CARD_UP = .020f
    const val CARD_TILT = 32f
    /** Degrees from one card to the next. Only those within [SEEN] of the front are shown. */
    const val STEP = 45f
    const val SEEN = 80f
    const val FRONT = 1.12f
    const val SIDE = .82f
    /**
     * The console is under the card at the front: this far below the hub, and this far towards the player
     * from it. From the keys upward the player sees keys, console, cards and hub, each clear of the next,
     * in half the height that a sign above the hub took.
     */
    const val DECK_UP = -.054f
    const val DECK_FRONT = .115f
    /** The list of every song stands where the wheel does. */
    const val INDEX_UP = .010f
    const val INDEX_FRONT = .085f
    const val INDEX_TILT = 38f
    private const val EASE_MS = 70f
  }
}
