package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import kotlin.math.roundToInt

/**
 * What the console and its wings say of the song at the front of the wheel.
 *
 * @param paces for each way of playing it, what that is and what there is to say about it.
 * @param stars the stars each has been played for, or -1 where none are kept.
 * @param part which part of the song is chosen, or that it is the whole of it; null for a song too short to have parts.
 * @param speed how fast practice goes, in hundredths of the song's tempo.
 * @param player which hand the player takes, or null in a song for one hand.
 * @param adjust where the hit line is, for the page that moves it, or null on keys that were not measured.
 */
internal data class SongFace(
  val title: String = "",
  val detail: String = "",
  val paces: List<Pair<String, String>> = SongPace.entries.map { "" to "" },
  val stars: List<Int> = SongPace.entries.map { -1 },
  val part: String? = null,
  val favorite: Boolean = false,
  val fingers: SongHand = SongHand.NONE,
  val way: SongWay = SongWay.AHEAD,
  val speed: Int = SongPace.PRACTICE_SPEED,
  val repeat: SongRepeat = SongRepeat.ONCE,
  val player: NoteHand? = null,
  val adjust: String? = null,
) {
  /** The way to play it that is best next: step by step at first, and from two stars at one pace on to the next faster one. */
  val bestPace get() = (stars.indexOfLast { it >= 2 } + 1).coerceAtMost(stars.lastIndex)
}

/** The hand a player can take of a song for two. */
internal val NoteHand.label get() = when (this) {
  NoteHand.NONE -> R.string.song_play_both
  NoteHand.RIGHT -> R.string.song_play_right
  NoteHand.LEFT -> R.string.song_play_left
}

/**
 * What the console and the two wings beside it have in common: how they and the things to press on them are drawn, and
 * how large each of those is to the pointer.
 */
internal abstract class SongPanelSurface(
  context: Context,
  protected val w: Float,
  protected val h: Float,
) : ViewGroup(context) {
  protected enum class Plate { QUIET, CHOSEN, GO }

  protected val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  protected val shape = Path()
  protected val places = mutableMapOf<View, RectF>()
  protected val medium = Look.medium(context)
  protected val semibold = Look.semibold(context)
  protected val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = 2.4f
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val go = LinearGradient(0f, 0f, 1f, 0f, Look.MINT, Look.AQUA, Shader.TileMode.CLAMP)
  private val across = Matrix()
  /** When the page was last turned: long ago, before the first time. */
  protected var turnedAt = -SongDeck.PAGE_GUARD_MS
  /** Panels that form one non-overlapping console share a single tap-guard identity. */
  var tapGroup: Any = this

  init {
    setWillNotDraw(false)
  }

  protected fun target(label: Int, l: Float, t: Float, r: Float, b: Float, act: () -> Unit) = HoverTarget(context, this).also {
    it.isFocusable = true
    it.contentDescription = context.getString(label)
    // A second tap that comes with the one that turned the page is not for what the new page has put under it.
    it.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (SystemClock.elapsedRealtime() - turnedAt >= SongDeck.PAGE_GUARD_MS && !taps.stray(tapGroup)) {
        taps.taken(tapGroup)
        act()
      }
    }
    places[it] = RectF(l, t, r, b)
    addView(it)
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / w
    val sy = (b - t) / h
    for ((view, drawn) in places) {
      val at = reach(drawn)
      view.layout((at.left * sx).roundToInt(), (at.top * sy).roundToInt(), (at.right * sx).roundToInt(), (at.bottom * sy).roundToInt())
    }
  }

  /**
   * What takes a tap is larger than what is drawn, as the design guide for these devices asks: a target
   * of 56dp for a button drawn 48dp or more, which at the half metre this is seen from is 24 mm. Each
   * button takes the taps out to half-way to its neighbours and to the edges of the panel, leaving no two overlapping.
   */
  private fun reach(drawn: RectF) = RectF(
    if (drawn.left <= EDGE) 0f else drawn.left - GAP / 2, if (drawn.top < SEAM) 0f else SEAM,
    if (drawn.right >= w - EDGE) w else drawn.right + GAP / 2, if (drawn.bottom > SEAM) h else SEAM)

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  protected fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    val width = ink.measureText(text)
    if (width > room) ink.textSize = size * room / width
  }

  /** A dark field with one bright edge, as every panel of the studio is. */
  protected fun drawShell(canvas: Canvas) {
    ink.style = Paint.Style.FILL
    ink.color = Look.FIELD
    canvas.drawRoundRect(0f, 0f, w, h, ROUND, ROUND, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2f
    ink.color = Look.EDGE
    canvas.drawRoundRect(1f, 1f, w - 1f, h - 1f, ROUND - 1f, ROUND - 1f, ink)
    ink.style = Paint.Style.FILL
  }

  /**
   * Something to press, where [view] is: solid, with an edge that turns white under the pointer. What is chosen is
   * gold, and the one thing to do next is bright all over. Returns where it is.
   */
  protected fun plate(canvas: Canvas, view: View, kind: Plate = Plate.QUIET): RectF {
    val at = places.getValue(view)
    val radius = minOf(at.height() / 2, TILE_ROUND)
    val touched = view.isHovered || view.isFocused || view.isPressed
    ink.style = Paint.Style.FILL
    if (kind == Plate.GO) {
      across.setScale(at.width(), 1f)
      across.postTranslate(at.left, 0f)
      go.setLocalMatrix(across)
      ink.color = Color.BLACK
      ink.shader = go
    } else {
      ink.color = if (kind == Plate.CHOSEN) CHOSEN_FILL else Look.RAISED
    }
    canvas.drawRoundRect(at, radius, radius, ink)
    ink.shader = null
    if (touched) {
      ink.color = ColorUtils.setAlphaComponent(Color.WHITE, if (view.isPressed) 70 else 30)
      canvas.drawRoundRect(at, radius, radius, ink)
    }
    if (touched || kind != Plate.GO) {
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = if (view.isPressed) 4f else if (touched) 3.2f else if (kind == Plate.CHOSEN) 2.6f else 2f
      ink.color = if (touched) Color.WHITE else if (kind == Plate.CHOSEN) Look.GOLD else Look.EDGE
      val inset = ink.strokeWidth / 2
      canvas.drawRoundRect(at.left + inset, at.top + inset, at.right - inset, at.bottom - inset, radius - inset, radius - inset, ink)
      ink.style = Paint.Style.FILL
    }
    return at
  }

  /** How many choices there are, and which of them is set. */
  protected fun dots(canvas: Canvas, middle: Float, y: Float, which: Int, of: Int) {
    for (i in 0 until of) {
      ink.color = if (i == which) Look.GOLD else Look.EDGE
      canvas.drawCircle(middle + (i - (of - 1) / 2f) * 11f, y, if (i == which) 3.6f else 2.4f, ink)
    }
  }

  /**
   * Something to set: what it is, small, over what it is set to, and a dot for each choice there is. A tap goes on to
   * the next. The left [taken] of it is left free for a picture.
   */
  protected fun setting(canvas: Canvas, view: View, what: Int, value: String, which: Int, of: Int, taken: Float = 0f): RectF {
    val at = plate(canvas, view)
    val middle = (at.left + taken + at.right) / 2f
    val room = at.width() - taken - 14f
    val y = at.centerY()
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = medium
    ink.color = Look.SKY
    fit(context.getString(what), 14.5f, room)
    canvas.drawText(context.getString(what), middle, y - 14f, ink)
    ink.typeface = semibold
    ink.color = Color.WHITE
    fit(value, 20f, room)
    canvas.drawText(value, middle, y + 9f, ink)
    dots(canvas, middle, y + 24f, which, of)
    return at
  }

  /** Words on something to press, with a mark before them if there is room for it. */
  protected fun words(canvas: Canvas, at: RectF, label: String, right: Float = at.right, colour: Int = Color.WHITE, tint: Int = Look.SKY,
    mark: ((Canvas) -> Unit)? = null) {
    ink.color = colour
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = semibold
    val room = right - at.left - 16f
    ink.textSize = 15f
    val inset = if (mark != null && ink.measureText(label) + MARK <= room) MARK else 0f
    fit(label, 18f, room - inset)
    val middle = (at.left + right) / 2f
    if (inset > 0f && mark != null) {
      glyph.color = tint
      canvas.withTranslation(middle - (ink.measureText(label) + inset) / 2f + 8f, at.centerY()) { mark(canvas) }
    }
    canvas.drawText(label, middle + inset / 2, at.centerY() + ink.textSize * .35f, ink)
  }

  protected fun goRound(canvas: Canvas) {
    canvas.drawArc(-6.4f, -6.4f, 6.4f, 6.4f, -135f, 280f, false, glyph)
    canvas.drawLine(-5.2f, -7.6f, -5.2f, -3.2f, glyph)
    canvas.drawLine(-5.2f, -3.2f, -.8f, -3.2f, glyph)
  }

  companion object {
    /** Between the edge of a panel and what is on it, and between two things on it. */
    const val EDGE = 8f
    const val GAP = 6f
    const val H = 136f
    /** The two rows. The taps for the upper one end, and those for the lower begin, half-way between them. */
    const val UPPER_END = 82f
    const val LOWER = 88f
    const val SEAM = 85f
    /** How far the corners are rounded, which the panel is told as well. */
    const val ROUND = 26f
    private const val TILE_ROUND = 20f
    private const val MARK = 23f
  }
}

/** The left wing: how the notes come, whose fingers are shown, and on measured keys where the hit line is. */
internal class SongVisualsWing(
  context: Context,
  private val listener: SongDeck.Listener,
  private val onAdjust: () -> Unit,
) : SongPanelSurface(context, W, H) {
  private var face = SongFace()
  private val lane = Path()

  val path = target(R.string.song_path, EDGE, EDGE, 149f, UPPER_END) { listener.path() }
  val fingers = target(R.string.song_fingers, 155f, EDGE, W - EDGE, UPPER_END) { listener.fingers() }
  val adjust = target(R.string.song_adjust, EDGE, LOWER, W - EDGE, H - EDGE) { onAdjust() }

  init {
    contentDescription = context.getString(R.string.song_options)
    adjust.visibility = GONE
  }

  fun show(face: SongFace) {
    this.face = face
    path.contentDescription = context.getString(face.way.label)
    fingers.contentDescription = context.getString(fingersLabel(face.fingers))
    adjust.visibility = if (face.adjust != null) VISIBLE else GONE
    // With nothing under them the two have all of the wing.
    for (view in listOf(path, fingers)) places.getValue(view).bottom = if (face.adjust != null) UPPER_END else H - EDGE
    requestLayout()
    invalidate()
  }

  private fun fingersLabel(hand: SongHand) = when (hand) {
    SongHand.NONE -> R.string.song_fingers_off
    SongHand.RIGHT -> R.string.song_fingers_right_hand
    SongHand.LEFT -> R.string.song_fingers_left_hand
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    drawShell(canvas)
    val at = setting(canvas, path, R.string.song_path, context.getString(face.way.label), face.way.ordinal, SongWay.entries.size, ROAD)
    drawWay(canvas, at.left + ROAD / 2 + 5f, at.centerY(), face.way)
    val whose = context.getString(when (face.fingers) {
      SongHand.NONE -> R.string.song_off
      SongHand.RIGHT -> R.string.song_play_right
      SongHand.LEFT -> R.string.song_play_left
    })
    setting(canvas, fingers, R.string.song_fingers, whose, face.fingers.ordinal, SongHand.entries.size)
    if (face.adjust != null) {
      words(canvas, plate(canvas, adjust), context.getString(R.string.song_adjust)) {
        for (i in 0..1) {
          val y = if (i == 0) -4f else 4f
          val x = if (i == 0) 2.4f else -2.4f
          it.drawLine(-7.5f, y, x - 2.4f, y, glyph)
          it.drawCircle(x, y, 2.4f, glyph)
          it.drawLine(x + 2.4f, y, 7.5f, y, glyph)
        }
      }
    }
    canvas.restore()
  }

  /** The lanes as they are seen from above the keys: straight out, spread out like a fan, or curving in from the sides. */
  private fun drawWay(canvas: Canvas, x: Float, y: Float, way: SongWay) = canvas.withTranslation(x, y) {
    glyph.color = Look.EDGE
    for (side in -1..1) {
      val foot = side * 9f
      val far = when (way) {
        SongWay.AHEAD -> side * 3.5f
        SongWay.FAN, SongWay.SWOOP -> side * 19f
      }
      lane.rewind()
      lane.moveTo(foot, 22f)
      if (way == SongWay.SWOOP) lane.cubicTo(foot * .8f, 2f, far * 1.1f, -2f, far, -22f) else lane.lineTo(far, -22f)
      drawPath(lane, glyph)
      ink.color = RoadView.hue(false, false)
      // One note on each of them, on its way in.
      val t = .30f + .22f * (side + 1)
      val u = 1f - t
      if (way == SongWay.SWOOP) drawCircle(u * u * u * foot + 3 * u * u * t * foot * .8f + 3 * u * t * t * far * 1.1f + t * t * t * far,
        u * u * u * 22f + 3 * u * u * t * 2f - 3 * u * t * t * 2f - t * t * t * 22f, 3.6f, ink)
      else drawCircle(foot + (far - foot) * t, 22f - 44f * t, 3.6f, ink)
    }
    ink.color = Color.WHITE
    drawRoundRect(-15f, 22f, 15f, 25f, 1.5f, 1.5f, ink)
  }

  companion object {
    const val W = 280f
    const val H = SongPanelSurface.H
    private const val ROAD = 48f
  }
}

/** The right wing: how fast practice goes, whether a song is played once or again and again, and in a song for two hands which of them is the player's. */
internal class SongPlayWing(context: Context, private val listener: SongDeck.Listener) : SongPanelSurface(context, W, H) {
  private var face = SongFace()

  val player = target(R.string.song_you_play, EDGE, EDGE, 137f, UPPER_END) { listener.cyclePlayer() }
  val speed = target(R.string.song_speed, EDGE, EDGE, W - EDGE, UPPER_END) { listener.speed() }
  val repeatMode = target(R.string.song_once, EDGE, LOWER, W - EDGE, H - EDGE) { listener.cycleRepeat() }

  init {
    player.visibility = GONE
  }

  fun show(face: SongFace) {
    this.face = face
    player.contentDescription = context.getString(R.string.song_you_play) + " " + face.player?.let { context.getString(it.label) }.orEmpty()
    speed.contentDescription = context.getString(R.string.song_speed_value, face.speed)
    repeatMode.contentDescription = context.getString(face.repeat.label)
    player.visibility = if (face.player != null) VISIBLE else GONE
    places.getValue(speed).left = if (face.player != null) 143f else EDGE
    requestLayout()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    drawShell(canvas)
    face.player?.let { setting(canvas, player, R.string.song_you_play, context.getString(it.label), it.ordinal, NoteHand.entries.size) }
    setting(canvas, speed, R.string.song_speed, context.getString(R.string.song_percent, face.speed),
      SongPace.PRACTICE_SPEEDS.indexOf(face.speed), SongPace.PRACTICE_SPEEDS.size)
    val at = plate(canvas, repeatMode)
    words(canvas, at, context.getString(face.repeat.label), right = at.right - 34f, mark = ::goRound)
    dots(canvas, at.right - 28f, at.centerY(), face.repeat.ordinal, SongRepeat.entries.size)
    canvas.restore()
  }

  companion object {
    const val W = 280f
    const val H = SongPanelSurface.H
  }
}

/**
 * The console under the wheel: an arrow at each end to turn the wheel by, and between them the three ways to play the
 * song at the front, each a button that starts it, the best one next the brightest. Under those is what else there is
 * to do with this song: go to any other from the list of them all, pin it as a favourite, take one part of it, hear it,
 * or close. The kinds of song are on the ring above the wheel, and what is seldom changed on the wings at either side.
 */
internal class SongDeck(context: Context, private val listener: Listener) : SongPanelSurface(context, W, H) {
  interface Listener {
    /** One song on, or one back. */
    fun turn(by: Int)
    /** Every song at once, to go straight to one. */
    fun choose()
    /** Only songs of one kind on the wheel, or with [SongCategory.ALL] every song again. */
    fun kind(category: SongCategory)
    /** Pins or unpins the song currently at the front of the wheel. */
    fun toggleFavorite()
    fun play(pace: SongPace)
    /** Plays the song by itself, to be heard and watched. */
    fun listen()
    /** The next part of the song to practise by itself, and after the last of them the whole song again. */
    fun part()
    /** The next way for the notes to come. */
    fun path()
    /** The next choice of whose fingers to show. */
    fun fingers()
    /** The next choice of how fast practice goes. */
    fun speed()
    fun cycleRepeat()
    fun cyclePlayer()
    fun close()
    /** The hit line [line] steps further from the player, and the whole runway [slide] steps to the right. */
    fun nudge(line: Int, slide: Int)
    /** Returns the hit line and runway shift to alignment defaults. */
    fun resetAdjust()
  }

  private enum class Page { MAIN, ADJUST }

  private var face = SongFace()
  private var page = Page.MAIN
  val adjusting get() = page == Page.ADJUST

  // The arrows are at the ends of the console, under the cards at the sides of the wheel that they bring round.
  val previous = target(R.string.song_previous, EDGE, EDGE, 68f, UPPER_END) { listener.turn(-1) }
  val next = target(R.string.song_next_song, 492f, EDGE, W - EDGE, UPPER_END) { listener.turn(1) }
  val paces = SongPace.entries.mapIndexed { i, pace ->
    target(R.string.song_play, 74f + i * 139f, EDGE, 208f + i * 139f, UPPER_END) { listener.play(pace) }
  }
  val all = target(R.string.song_all, EDGE, LOWER, 0f, H - EDGE) { listener.choose() }
  val favorite = target(R.string.song_favorite, 0f, LOWER, 0f, H - EDGE) { listener.toggleFavorite() }
  val part = target(R.string.song_whole, 0f, LOWER, 0f, H - EDGE) { listener.part() }
  val listen = target(R.string.song_listen, 0f, LOWER, 0f, H - EDGE) { listener.listen() }
  val close = target(R.string.song_close, 0f, LOWER, W - EDGE, H - EDGE) { listener.close() }
  val further = target(R.string.song_line_further, EDGE, EDGE, 139f, UPPER_END) { listener.nudge(1, 0) }
  val nearer = target(R.string.song_line_nearer, 145f, EDGE, 277f, UPPER_END) { listener.nudge(-1, 0) }
  val left = target(R.string.song_slide_left, 283f, EDGE, 415f, UPPER_END) { listener.nudge(0, -1) }
  val right = target(R.string.song_slide_right, 421f, EDGE, W - EDGE, UPPER_END) { listener.nudge(0, 1) }
  val reset = target(R.string.song_adjust_reset, 350f, LOWER, 445f, H - EDGE) { listener.resetAdjust() }
  val adjusted = target(R.string.song_adjust_done, 451f, LOWER, W - EDGE, H - EDGE) { page(Page.MAIN) }
  private val pages = mapOf(
    Page.MAIN to paces + listOf(previous, next, all, favorite, part, listen, close),
    Page.ADJUST to listOf(further, nearer, left, right, reset, adjusted))

  init {
    page(Page.MAIN)
  }

  private fun page(to: Page) {
    val shown = if (to == Page.ADJUST && face.adjust == null) Page.MAIN else to
    if (shown != page) turnedAt = SystemClock.elapsedRealtime()
    page = shown
    for ((which, views) in pages) for (view in views) view.visibility = if (which == page) VISIBLE else GONE
    if (face.part == null) part.visibility = GONE
    // The lower row fills the console, whether or not there are parts to choose from.
    val row = if (face.part == null) listOf(all to 158f, favorite to 78f, listen to 158f, close to 132f)
      else listOf(all to 122f, favorite to 60f, part to 124f, listen to 114f, close to 100f)
    var x = EDGE
    for ((view, wide) in row) {
      places.getValue(view).let { it.left = x; it.right = x + wide }
      x += wide + GAP
    }
    requestLayout()
    invalidate()
  }

  /** Opens the alignment nudge page when the keys are adjustable. */
  fun openAdjust() = page(Page.ADJUST)

  /** Back to the page a song is started from: the wheel has just been opened. */
  fun home() = page(Page.MAIN)

  fun show(face: SongFace) {
    this.face = face
    contentDescription = "${face.title}. ${face.detail}"
    all.contentDescription = context.getString(R.string.song_open_list, face.title)
    favorite.contentDescription = context.getString(if (face.favorite) R.string.song_favorite_remove else R.string.song_favorite_add, face.title)
    for ((i, view) in paces.withIndex()) view.contentDescription = context.getString(R.string.song_play_as, face.paces[i].first, face.title)
    listen.contentDescription = context.getString(R.string.song_listen_to, face.title)
    part.contentDescription = face.part ?: context.getString(R.string.song_whole)
    page(page)
  }

  /** Only the solid triangle starts the song: an open one turns the wheel. */
  private fun browse(canvas: Canvas, view: View, way: Int) {
    val at = plate(canvas, view)
    canvas.withTranslation(at.centerX(), at.centerY()) {
      shape.rewind()
      shape.moveTo(-way * 5f, -13f)
      shape.lineTo(way * 7f, 0f)
      shape.lineTo(-way * 5f, 13f)
      glyph.color = Color.WHITE
      glyph.strokeWidth = 5f
      drawPath(shape, glyph)
      glyph.strokeWidth = 2.4f
    }
  }

  private fun pace(canvas: Canvas, i: Int, view: View) {
    val best = i == face.bestPace
    val at = plate(canvas, view, if (best) Plate.GO else Plate.QUIET)
    val left = at.left + 13f
    val room = at.width() - 24f
    val stars = face.stars[i]
    val (label, line) = face.paces[i]
    ink.textAlign = Paint.Align.LEFT
    ink.typeface = semibold
    ink.color = if (best) Look.INK else Color.WHITE
    fit(label, 21f, room)
    canvas.drawText(label, left, at.top + 25f, ink)
    ink.typeface = medium
    ink.color = if (best) Look.INK else Look.SOFT
    fit(line, 15f, room)
    // A personal best goes to the row of the stars before its numbers shrink below reading size.
    val split = if (ink.textSize < 13f && stars >= 0) line.indexOf(" · ") else -1
    if (split > 0) {
      ink.textSize = 15f
      canvas.drawText(line, 0, split, left, at.top + 45f, ink)
      val rest = line.substring(split + 3)
      ink.textAlign = Paint.Align.RIGHT
      fit(rest, 14f, room - 58f)
      canvas.drawText(rest, at.right - 11f, at.bottom - 9f, ink)
    } else {
      canvas.drawText(line, left, at.top + 45f, ink)
      // A song starts from here.
      val x = at.right - 21f
      val y = at.bottom - 14f
      shape.rewind()
      shape.moveTo(x - 4.5f, y - 7f)
      shape.lineTo(x + 7f, y)
      shape.lineTo(x - 4.5f, y + 7f)
      shape.close()
      ink.color = if (best) Look.INK else Color.WHITE
      canvas.drawPath(shape, ink)
    }
    if (stars >= 0) drawStars(canvas, ink, shape, left, at.bottom - 14f, 7f, stars,
      if (best) Look.INK else Look.GOLD, if (best) ColorUtils.setAlphaComponent(Look.INK, 150) else Look.EDGE)
  }

  /** One of the four directions on the alignment page. */
  private fun nudge(canvas: Canvas, view: View, label: Int, angle: Float) {
    val at = plate(canvas, view)
    val x = at.centerX()
    val y = at.top + 24f
    canvas.withRotation(angle, x, y) {
      glyph.color = Look.SKY
      drawLine(x - 10f, y, x + 10f, y, glyph)
      drawLine(x + 3f, y - 7f, x + 10f, y, glyph)
      drawLine(x + 3f, y + 7f, x + 10f, y, glyph)
    }
    ink.typeface = semibold
    ink.textAlign = Paint.Align.CENTER
    ink.color = Color.WHITE
    fit(context.getString(label), 19f, at.width() - 16f)
    canvas.drawText(context.getString(label), x, at.top + 58f, ink)
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    drawShell(canvas)
    when (page) {
      Page.ADJUST -> {
        nudge(canvas, further, R.string.song_line_further, -90f)
        nudge(canvas, nearer, R.string.song_line_nearer, 90f)
        nudge(canvas, left, R.string.song_slide_left, 180f)
        nudge(canvas, right, R.string.song_slide_right, 0f)
        ink.textAlign = Paint.Align.LEFT
        ink.typeface = medium
        ink.color = Color.WHITE
        val line = face.adjust.orEmpty()
        fit(line, 17f, 322f)
        canvas.drawText(line, 16f, 105f, ink)
        // What to go by: the outlines are drawn where the black keys should be.
        val hint = context.getString(R.string.song_adjust_hint)
        ink.color = Look.SOFT
        fit(hint, 14.5f, 322f)
        canvas.drawText(hint, 16f, 124f, ink)
        words(canvas, plate(canvas, reset), context.getString(R.string.song_adjust_reset), mark = ::goRound)
        words(canvas, plate(canvas, adjusted, Plate.GO), context.getString(R.string.song_adjust_done), colour = Look.INK, tint = Look.INK) {
          it.drawLine(-7f, 0f, -2f, 5f, glyph)
          it.drawLine(-2f, 5f, 7f, -5f, glyph)
        }
      }
      Page.MAIN -> {
        browse(canvas, previous, -1)
        browse(canvas, next, 1)
        for (i in paces.indices) pace(canvas, i, paces[i])
        words(canvas, plate(canvas, all), context.getString(R.string.song_all)) {
          for (i in -1..1) {
            it.drawPoint(-7f, i * 5.4f, glyph)
            it.drawLine(-2f, i * 5.4f, 7f, i * 5.4f, glyph)
          }
        }
        val star = plate(canvas, favorite, if (face.favorite) Plate.CHOSEN else Plate.QUIET)
        drawStar(canvas, ink, shape, star.centerX(), star.centerY() + .8f, 11f, filled = face.favorite, edge = Look.SOFT)
        face.part?.let { words(canvas, plate(canvas, part, if (it == context.getString(R.string.song_whole)) Plate.QUIET else Plate.CHOSEN), it.substringBefore(",")) }
        words(canvas, plate(canvas, listen), context.getString(R.string.song_listen)) {
          it.drawArc(-7.4f, -7.4f, 7.4f, 7.4f, 180f, 180f, false, glyph)
          it.drawRoundRect(-7.6f, 0f, -4.2f, 6.6f, 1.2f, 1.2f, glyph)
          it.drawRoundRect(4.2f, 0f, 7.6f, 6.6f, 1.2f, 1.2f, glyph)
        }
        words(canvas, plate(canvas, close), context.getString(R.string.song_close_short)) {
          it.drawLine(-5f, -5f, 5f, 5f, glyph)
          it.drawLine(-5f, 5f, 5f, -5f, glyph)
        }
      }
    }
    canvas.restore()
  }

  companion object {
    const val W = 560f
    const val H = SongPanelSurface.H
    /** For this long after the page is turned, nothing on the new one is taken to have been tapped. */
    const val PAGE_GUARD_MS = 350L
    /** The kinds of song in the order of their places: the five most asked for are up when the ring is opened. */
    val KIND_ORDER = listOf(SongCategory.ALL, SongCategory.FAVORITES, SongCategory.TWO_HANDS, SongCategory.STARTER, SongCategory.MY_MIDI,
      SongCategory.CALM, SongCategory.GROOVE_FOLK, SongCategory.CLASSICAL, SongCategory.ORIGINALS,
      SongCategory.BEGINNER, SongCategory.INTERMEDIATE, SongCategory.ADVANCED)
  }
}
