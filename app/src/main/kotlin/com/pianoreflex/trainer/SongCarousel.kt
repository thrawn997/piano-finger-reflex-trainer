package com.pianoreflex.trainer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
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
internal fun drawStars(canvas: Canvas, ink: Paint, shape: Path, left: Float, y: Float, r: Float, earned: Int, reveal: Float = 1f) {
  for (star in 0 until 3) {
    val filled = star < earned
    val phase = if (!filled || reveal >= 1f) 1f else (reveal * 3f - star).coerceIn(0f, 1f)
    val pop = if (filled && reveal < 1f && phase > 0f) 1f + .26f * sin(Math.PI * phase).toFloat() else 1f
    val radius = (if (filled && reveal < 1f) r * (.42f + .58f * phase) else r) * pop
    val x = left + r + star * r * 2.5f
    if (filled && phase > 0f) {
      ink.style = Paint.Style.FILL
      ink.color = ColorUtils.setAlphaComponent(STAR_GOLD, (54 * phase).roundToInt())
      canvas.drawCircle(x, y, radius * 1.18f, ink)
    }
    shape.rewind()
    for (point in 0 until 10) {
      val reach = if (point % 2 == 0) radius else radius * .44f
      val angle = Math.toRadians(-90.0 + point * 36.0)
      val px = x + reach * cos(angle).toFloat()
      val py = y + reach * sin(angle).toFloat()
      if (point == 0) shape.moveTo(px, py) else shape.lineTo(px, py)
    }
    shape.close()
    if (filled && phase > 0f) {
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

/** One five-point star centred at ([x], [y]), drawn directly as vector geometry so it never depends on font glyphs. */
internal fun drawStar(
  canvas: Canvas,
  ink: Paint,
  shape: Path,
  x: Float,
  y: Float,
  r: Float,
  filled: Boolean,
  fillColor: Int = STAR_GOLD,
  strokeColor: Int = STAR_EMPTY,
  glowAlpha: Int = 54,
) {
  if (filled && glowAlpha > 0) {
    ink.style = Paint.Style.FILL
    ink.color = ColorUtils.setAlphaComponent(fillColor, glowAlpha)
    canvas.drawCircle(x, y, r * 1.22f, ink)
  }
  shape.rewind()
  for (point in 0 until 10) {
    val reach = if (point % 2 == 0) r else r * .44f
    val angle = Math.toRadians(-90.0 + point * 36.0)
    val px = x + reach * cos(angle).toFloat()
    val py = y + reach * sin(angle).toFloat()
    if (point == 0) shape.moveTo(px, py) else shape.lineTo(px, py)
  }
  shape.close()
  if (filled) {
    ink.style = Paint.Style.FILL
    ink.color = fillColor
  } else {
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = (r * .18f).coerceAtLeast(1.6f)
    ink.color = strokeColor
  }
  canvas.drawPath(shape, ink)
  ink.style = Paint.Style.FILL
}

/**
 * One song on the wheel. The card at the front is the song that is chosen; any other comes round when
 * tapped, and a card pulled sideways takes the wheel round with it. Under its name are the stars it has
 * been played for and a small trace of the opening phrase.
 */
internal class SongCard(context: Context, initial: SongChart) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private val contour = Path()
  private val bassContour = Path()
  private val clip = Path().apply { addRoundRect(2f, 2f, W - 2f, H - 2f, ROUND - 1f, ROUND - 1f, Path.Direction.CW) }
  private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
  private val titleInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.displayTypeface(); color = Color.WHITE }
  private lateinit var title: StaticLayout
  private lateinit var landscape: SongLandscape
  private var composer = ""
  private var composerSize = 0f
  private var tempo = ""
  private val twoHandsTag = context.getString(R.string.song_two_hands_short)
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

  var favorite = false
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
      bind(value)
      invalidate()
    }

  init {
    contentDescription = "${chart.title}, ${chart.composer}"
    bind(chart)
  }

  // All layout, score sampling and artwork generation happens on a card change, never on hover.
  private fun bind(song: SongChart) {
    landscape = SongLandscape(song.id)
    val meter = when (song.meter) {
      SongMeter.WALTZ -> " · 3/4"
      SongMeter.JIG -> " · 6/8"
      else -> ""
    }
    tempo = (if (song.twoHands) "$twoHandsTag · " else "") + "${song.bpm} BPM$meter"
    // Keep the full name for accessibility. Reserve a second line before shrinking long titles.
    fun layout(size: Float): StaticLayout {
      titleInk.textSize = size
      val builder = StaticLayout.Builder.obtain(song.title, 0, song.title.length, titleInk, 172)
        .setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END)
      if (Build.VERSION.SDK_INT >= 29) builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
      return builder.build()
    }
    title = layout(29f)
    if (title.lineCount > 1) title = layout(22f)
    if (title.getEllipsisCount(title.lineCount - 1) > 0) title = layout(18f)
    if (title.getEllipsisCount(title.lineCount - 1) > 0) title = layout(16f)
    ink.typeface = medium
    ink.textSize = 19f
    composerSize = (19f * 172f / ink.measureText(song.composer).coerceAtLeast(1f)).coerceIn(14f, 19f)
    ink.textSize = composerSize
    composer = TextUtils.ellipsize(song.composer, TextPaint(ink), 172f, TextUtils.TruncateAt.END).toString()

    contour.rewind()
    bassContour.rewind()
    if (song.twoHands) {
      fun voice(hand: NoteHand) = song.notes.asSequence().filter { it.hand == hand }.take(14).toList()
      traceVoice(contour, voice(NoteHand.RIGHT), 194f, 278f, 105f, 111f)
      traceVoice(bassContour, voice(NoteHand.LEFT), 194f, 278f, 115f, 121f)
    } else {
      traceVoice(contour, song.notes.take(18), 194f, 278f, 105f, 119f)
    }
  }

  private fun traceVoice(path: Path, sample: List<SongNote>, left: Float, right: Float, top: Float, bottom: Float) {
    if (sample.size < 2) return
    val minSemi = sample.minOf { it.semitone }.toFloat()
    val span = (sample.maxOf { it.semitone } - minSemi).coerceAtLeast(4f)
    var prevX = 0f
    var prevY = 0f
    sample.forEachIndexed { idx, note ->
      val x = left + (right - left) * idx / (sample.size - 1)
      val y = bottom - (note.semitone - minSemi) / span * (bottom - top)
      if (idx == 0) path.moveTo(x, y) else path.quadTo(prevX, prevY, (prevX + x) / 2f, (prevY + y) / 2f)
      prevX = x
      prevY = y
    }
    path.lineTo(prevX, prevY)
  }

  override fun drawableStateChanged() {
    super.drawableStateChanged()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    val edge = if (chosen) STAR_GOLD else landscape.accent
    canvas.save()
    canvas.clipPath(clip)
    canvas.drawColor(SongLandscape.INK)
    canvas.translate(180f, 0f)
    landscape.draw(canvas)
    canvas.restore()
    if (isPressed || isHovered) {
      ink.color = ColorUtils.setAlphaComponent(edge, if (isPressed) 42 else 22)
      canvas.drawRoundRect(2f, 2f, W - 2f, H - 2f, ROUND, ROUND, ink)
    }
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeJoin = Paint.Join.ROUND
    ink.strokeWidth = 2.2f
    ink.color = if (chart.twoHands) Color.rgb(52, 224, 255) else landscape.accent
    canvas.drawPath(contour, ink)
    if (chart.twoHands) {
      ink.color = Color.rgb(255, 165, 24)
      canvas.drawPath(bassContour, ink)
    }
    ink.color = if (isPressed) Color.WHITE else edge
    ink.strokeWidth = (if (chosen) 4f else 2.4f) + if (isPressed) 2f else if (isHovered) 1.5f else 0f
    canvas.drawRoundRect(3f, 3f, W - 3f, H - 3f, 16f, 16f, ink)

    canvas.save()
    canvas.translate(18f, 39f - title.height * .5f)
    title.draw(canvas)
    canvas.restore()
    ink.style = Paint.Style.FILL
    ink.typeface = medium
    ink.textAlign = Paint.Align.LEFT
    ink.color = landscape.accent
    ink.textSize = composerSize
    canvas.drawText(composer, 19f, if (title.lineCount == 1) 76f else 86f, ink)
    drawStars(canvas, ink, shape, 19f, 110f, 8.6f, stars)
    ink.color = Color.WHITE
    ink.textSize = 15f
    ink.textSize = minOf(15f, 15f * 94f / ink.measureText(tempo).coerceAtLeast(1f))
    canvas.drawText(tempo, 88f, 115f, ink)
    if (favorite) {
      ink.color = SongLandscape.INK
      canvas.drawCircle(W - 21f, 21f, 12.5f, ink)
      drawStar(canvas, ink, shape, W - 21f, 21f, 9f, filled = true, glowAlpha = 0)
    }
    canvas.restore()
  }

  companion object {
    const val W = 300f
    const val H = 132f
    /** How far the corners are rounded, which the panel the card is on is told as well. */
    const val ROUND = 18f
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
    /** Only songs of one kind on the wheel, or with [SongCategory.ALL] every song again. */
    fun kind(category: SongCategory)
    /** Pins or unpins the song currently at the front of the wheel. */
    fun toggleFavorite()
    fun play(pace: SongPace)
    /** Plays the song by itself, to be heard and watched. */
    fun listen()
    /** The next part of the song to practise by itself, and after the last of them the whole song again. */
    fun part()
    fun path()
    /** The next choice of whose fingers to show. */
    fun keyMap()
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

  private enum class Page { MAIN, OPTIONS, ADJUST, KINDS }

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
  private var favorited = false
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
  // Which kind of song the wheel turns through comes first: it decides what the arrows bring round.
  val kinds = target(R.string.song_kinds, 6f, 86f, 102f, 126f) {
    kindCounts = counts()
    describeKinds()
    page(Page.KINDS)
  }
  val all = target(R.string.song_all, 108f, 86f, 168f, 126f) { listener.choose() }
  val favorite = target(R.string.song_favorite, 174f, 86f, 234f, 126f) { listener.toggleFavorite() }
  val part = target(R.string.song_whole, 240f, 86f, 328f, 126f) { listener.part() }
  val listen = target(R.string.song_listen, 334f, 86f, 402f, 126f) { listener.listen() }
  val options = target(R.string.song_options, 408f, 86f, 486f, 126f) { page(Page.OPTIONS) }
  val close = target(R.string.song_close, 492f, 86f, 554f, 126f) { listener.close() }
  /** How many songs there are of each kind: asked for when the page of kinds is opened, not before. */
  var counts: () -> Map<SongCategory, Int> = { emptyMap() }
  private var kindCounts = emptyMap<SongCategory, Int>()
  /** The kind of song the wheel is turning through. */
  var kind = SongCategory.ALL
    set(value) {
      field = value
      kinds.contentDescription = context.getString(R.string.song_kinds) + ": " + context.getString(value.label)
      invalidate()
    }
  /** Each kind of song has a place to tap: five tiles over four pills, and the way back beside those. */
  val kindTiles: Map<SongCategory, View> = KIND_ORDER.withIndex().associate { (i, category) ->
    val upper = i < 5
    val column = if (upper) i else i - 5
    val left = 6f + column * 110f
    category to target(category.label, left, if (upper) 6f else 86f, if (upper && column == 4) 554f else left + 104f, if (upper) 78f else 126f) {
      if ((kindCounts[category] ?: 0) > 0) {
        listener.kind(category)
        page(Page.MAIN)
      }
    }
  }
  val kindsDone = target(R.string.song_adjust_done, 446f, 86f, 554f, 126f) { page(Page.MAIN) }

  private fun describeKinds() {
    for ((category, view) in kindTiles) {
      view.contentDescription = context.getString(R.string.song_kind_count, context.getString(category.label), kindCounts[category] ?: 0)
    }
  }
  val player = target(R.string.song_you_play, 6f, 6f, 140f, 78f) { listener.cyclePlayer() }
  private var playerLine: String? = null
  val fingers = target(R.string.song_fingers, 6f, 6f, 186f, 78f) { listener.fingers() }
  val path = target(R.string.song_parallel, 190f, 6f, 370f, 78f) { listener.path() }
  val speed = target(R.string.song_speed, 374f, 6f, 554f, 78f) { listener.speed() }
  val adjust = target(R.string.song_adjust, 6f, 86f, 116f, 126f) { page(Page.ADJUST) }
  val keyMap = target(R.string.song_key_map, 122f, 86f, 272f, 126f) { listener.keyMap() }
  val repeatMode = target(R.string.song_once, 278f, 86f, 434f, 126f) { listener.cycleRepeat() }
  val done = target(R.string.song_adjust_done, 440f, 86f, 554f, 126f) { page(Page.MAIN) }
  val further = target(R.string.song_line_further, 6f, 6f, 140f, 78f) { listener.nudge(1, 0) }
  val nearer = target(R.string.song_line_nearer, 144f, 6f, 278f, 78f) { listener.nudge(-1, 0) }
  val left = target(R.string.song_slide_left, 282f, 6f, 416f, 78f) { listener.nudge(0, -1) }
  val right = target(R.string.song_slide_right, 420f, 6f, 554f, 78f) { listener.nudge(0, 1) }
  val reset = target(R.string.song_adjust_reset, 354f, 86f, 448f, 126f) { listener.resetAdjust() }
  val adjusted = target(R.string.song_adjust_done, 454f, 86f, 554f, 126f) { page(Page.MAIN) }
  private val pages = mapOf(
    Page.MAIN to paces + listOf(previous, next, kinds, all, favorite, part, listen, options, close),
    Page.KINDS to kindTiles.values + kindsDone,
    Page.OPTIONS to listOf(player, fingers, path, speed, adjust, keyMap, repeatMode, done),
    Page.ADJUST to listOf(further, nearer, left, right, reset, adjusted))

  init {
    setWillNotDraw(false)
    page(Page.MAIN)
  }

  private fun target(label: Int, l: Float, t: Float, r: Float, b: Float, act: () -> Unit) = HoverTarget(context, this).also {
    it.isFocusable = true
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
    if (playerLine == null) player.visibility = GONE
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
    fingerLine: String, pathLine: String, speedLine: String, showMap: Boolean, adjustLine: String?, repeat: SongRepeat,
    playerLine: String? = null, favorited: Boolean = false) {
    this.playerLine = playerLine
    this.favorited = favorited
    val duet = playerLine != null
    player.contentDescription = context.getString(R.string.song_you_play) + " " + playerLine.orEmpty()
    places.getValue(fingers).set(if (duet) 144f else 6f, 6f, if (duet) 278f else 186f, 78f)
    places.getValue(path).set(if (duet) 282f else 190f, 6f, if (duet) 416f else 370f, 78f)
    places.getValue(speed).left = if (duet) 420f else 374f
    requestLayout()
    this.title = title
    this.detail = detail
    this.paceLines = paceLines
    this.paceStars = paceStars
    this.partLine = partLine
    this.fingerLine = fingerLine
    this.pathLine = pathLine
    keyMap.contentDescription = context.getString(if (showMap) R.string.song_key_map_on else R.string.song_key_map_off)
    this.speedLine = speedLine
    repeatMode.contentDescription = context.getString(repeat.label)
    options.contentDescription = playerLine?.takeUnless { it == context.getString(R.string.song_play_both) }
      ?: context.getString(if (repeat == SongRepeat.ONCE) R.string.song_options else repeat.label)
    this.adjustLine = adjustLine ?: ""
    adjustable = adjustLine != null
    contentDescription = "$title. $detail"
    all.contentDescription = context.getString(R.string.song_open_list, title)
    favorite.contentDescription = context.getString(
      if (favorited) R.string.song_favorite_remove else R.string.song_favorite_add,
      title,
    )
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
    for ((view, drawn) in places) {
      val at = reach(drawn)
      view.layout((at.left * sx).roundToInt(), (at.top * sy).roundToInt(), (at.right * sx).roundToInt(), (at.bottom * sy).roundToInt())
    }
  }

  /**
   * What takes a tap is larger than what is drawn, as the design guide for these devices asks: a target
   * of 56dp for a button drawn 48dp or more, which at the half metre this is seen from is 24 mm. The
   * lower row is drawn 20 mm tall. Each button takes the taps out to half-way to its neighbours and to
   * the edges of the console, which makes the lower row 25 mm and leaves no two overlapping.
   */
  private fun reach(drawn: RectF): RectF {
    val upper = drawn.centerY() < SEAM
    return RectF(if (drawn.left <= EDGE) 0f else drawn.left - 2f, if (upper) 0f else SEAM,
      if (drawn.right >= W - EDGE) W else drawn.right + 2f, if (upper) SEAM else H)
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
  private val bold = Ui.displayTypeface()
  private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = 2.2f
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }

  private fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    val width = ink.measureText(text)
    if (width > room) ink.textSize = size * room / width
  }

  /** Upper tiles are laid out like the song cards. The shorter toolbar uses pill-shaped controls. */
  private fun edge(canvas: Canvas, view: View, colour: Int, fill: Int): RectF {
    val at = places.getValue(view)
    val radius = if (at.top > SEAM) at.height() / 2 else 14f
    val pressed = view.isPressed
    val highlighted = view.isHovered || view.isFocused
    ink.style = Paint.Style.FILL
    ink.color = when {
      pressed -> ColorUtils.blendARGB(fill, Color.WHITE, .28f)
      highlighted -> ColorUtils.blendARGB(fill, colour, .20f)
      else -> fill
    }
    canvas.drawRoundRect(at, radius, radius, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = when {
      pressed -> 4.5f
      highlighted -> 4f
      at.top > SEAM -> 1.8f
      else -> 2.5f
    }
    ink.color = when {
      pressed -> Color.WHITE
      highlighted -> ColorUtils.blendARGB(colour, Color.WHITE, .45f)
      else -> colour
    }
    canvas.drawRoundRect(at.left + 1.5f, at.top + 1.5f, at.right - 1.5f, at.bottom - 1.5f, radius - 1.5f, radius - 1.5f, ink)
    ink.style = Paint.Style.FILL
    return at
  }

  /** Graphic marks are decorative. Keep the full label and drop its icon first if space runs out. */
  private fun button(canvas: Canvas, view: View, label: String, colour: Int = QUIET, fill: Int = PANEL) {
    val at = edge(canvas, view, colour, fill)
    ink.color = Color.WHITE
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = medium
    if (at.top < SEAM) {
      // The four directions on the alignment page.
      val x = at.centerX()
      val y = at.top + 21f
      val angle = when (view) {
        further -> -90f
        nearer -> 90f
        left -> 180f
        else -> 0f
      }
      canvas.withRotation(angle, x, y) {
        glyph.color = BRIGHT
        drawLine(x - 10f, y, x + 10f, y, glyph)
        drawLine(x + 3f, y - 7f, x + 10f, y, glyph)
        drawLine(x + 3f, y + 7f, x + 10f, y, glyph)
      }
      fit(label, 21f, at.width() - 16f)
      canvas.drawText(label, x, at.top + 55f, ink)
      return
    }
    val room = at.width() - 12f
    ink.textSize = 14.5f
    // A button with no mark of its own has its words in the middle.
    val marked = view !== part && view !== kinds && view !in kindTiles.values
    val inset = if (marked && ink.measureText(label) + 22f <= room) 22f else 0f
    fit(label, 19f, room - inset)
    if (inset > 0f) {
      val x = at.centerX() - (ink.measureText(label) + inset) / 2f + 8f
      symbol(canvas, view, x, at.centerY(), colour)
    }
    canvas.drawText(label, at.centerX() + inset / 2, at.centerY() + ink.textSize * .36f, ink)
  }

  /** The toolbar icons share a 16-unit grid and a rounded stroke. */
  private fun symbol(canvas: Canvas, view: View, x: Float, y: Float, colour: Int) {
    glyph.color = colour
    canvas.withTranslation(x, y) {
      when (view) {
        all -> for (i in -1..1) {
          drawPoint(-7f, i * 5f, glyph)
          drawLine(-2f, i * 5f, 7f, i * 5f, glyph)
        }
        listen -> {
          drawArc(-7f, -7f, 7f, 7f, 180f, 180f, false, glyph)
          drawRoundRect(-7f, 0f, -4f, 6f, 1f, 1f, glyph)
          drawRoundRect(4f, 0f, 7f, 6f, 1f, 1f, glyph)
        }
        options, adjust -> for (i in 0..1) {
          val cy = if (i == 0) -3.8f else 3.8f
          val cx = if (i == 0) 2f else -2f
          drawLine(-7f, cy, cx - 2f, cy, glyph)
          drawCircle(cx, cy, 2f, glyph)
          drawLine(cx + 2f, cy, 7f, cy, glyph)
        }
        close -> {
          drawLine(-5f, -5f, 5f, 5f, glyph)
          drawLine(-5f, 5f, 5f, -5f, glyph)
        }
        keyMap -> {
          drawRoundRect(-8f, -6f, 8f, 6f, 2f, 2f, glyph)
          drawLine(-2.6f, -6f, -2.6f, 1f, glyph)
          drawLine(2.6f, -6f, 2.6f, 1f, glyph)
        }
        done, adjusted, kindsDone -> {
          drawLine(-7f, 0f, -2f, 5f, glyph)
          drawLine(-2f, 5f, 7f, -5f, glyph)
        }
        repeatMode, reset -> {
          drawArc(-6f, -6f, 6f, 6f, -135f, 280f, false, glyph)
          drawLine(-5f, -7f, -5f, -3f, glyph)
          drawLine(-5f, -3f, -1f, -3f, glyph)
        }
        else -> Unit
      }
    }
  }

  /** Open chevrons browse. Only the solid play triangle starts a performance. */
  private fun browse(canvas: Canvas, view: View, way: Int) {
    val at = edge(canvas, view, BRIGHT, BLUE)
    val x = at.centerX()
    val y = at.centerY()
    shape.rewind()
    shape.moveTo(x - way * 5f, y - 12f)
    shape.lineTo(x + way * 6f, y)
    shape.lineTo(x - way * 5f, y + 12f)
    glyph.color = BRIGHT
    glyph.strokeWidth = 5f
    canvas.drawPath(shape, glyph)
    glyph.strokeWidth = 2.2f
  }

  /** Denser pulses distinguish faster choices without relying on colour or animation. */
  private fun pace(canvas: Canvas, i: Int, view: View) {
    val at = edge(canvas, view, GO, GREEN)
    val x = at.left + 18f
    val y = at.top + if (paceStars[i] < 0) 25f else 19f
    ink.color = ColorUtils.setAlphaComponent(GO, 50)
    canvas.drawCircle(x, y, 10.5f, ink)
    ink.color = GO
    shape.rewind()
    shape.moveTo(x - 3.5f, y - 6f)
    shape.lineTo(x + 6.5f, y)
    shape.lineTo(x - 3.5f, y + 6f)
    shape.close()
    canvas.drawPath(shape, ink)
    ink.color = Color.WHITE
    ink.textAlign = Paint.Align.LEFT
    ink.typeface = bold
    val (label, line) = paceLines[i]
    fit(label, 20f, at.width() - 40f)
    canvas.drawText(label, at.left + 32f, y + ink.textSize * .36f, ink)
    ink.typeface = medium
    ink.color = MINT
    val room = at.width() - 18f
    fit(line, 15f, room)
    // Give a long personal best its own row before the numbers shrink below reading size.
    val split = line.indexOf(" · ")
    if (split > 0 && ink.textSize < 13f && paceStars[i] >= 0) {
      ink.textSize = 15f
      canvas.drawText(line, 0, split, at.left + 9f, at.top + 44f, ink)
      val width = ink.measureText(line, split + 3, line.length)
      if (width > room) ink.textSize = 15f * room / width
      canvas.drawText(line, split + 3, line.length, at.left + 9f, at.top + 62f, ink)
      drawStars(canvas, ink, shape, at.right - 53f, at.top + 39f, 6f, paceStars[i])
      return
    }
    canvas.drawText(line, at.left + 9f, y + 24f, ink)
    if (paceStars[i] < 0) return
    val baseline = at.bottom - 13f
    drawStars(canvas, ink, shape, at.left + 10f, baseline, 6.5f, paceStars[i])
    ink.color = GO
    val pulses = PULSES[i]
    for (bar in pulses.indices) {
      val cx = at.right - 12f - (pulses.lastIndex - bar) * 5f
      val h = pulses[bar]
      canvas.drawRoundRect(cx - 1.4f, baseline - h, cx + 1.4f, baseline + h, 1.4f, 1.4f, ink)
    }
  }

  /** Something to set: what it is, small, over what it is set to. A tap goes on to the next choice. */
  private fun choice(canvas: Canvas, view: View, what: Int, value: String) {
    val at = edge(canvas, view, QUIET, PANEL)
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = medium
    ink.color = BRIGHT
    fit(context.getString(what), 16f, at.width() - 16f)
    canvas.drawText(context.getString(what), at.centerX(), at.top + 27f, ink)
    ink.typeface = bold
    ink.color = Color.WHITE
    fit(value, 21f, at.width() - 16f)
    canvas.drawText(value, at.centerX(), at.top + 54f, ink)
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    ink.style = Paint.Style.FILL
    ink.color = SongLandscape.INK
    canvas.drawRoundRect(0f, 0f, W, H, ROUND, ROUND, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2.5f
    ink.color = BRIGHT
    canvas.drawRoundRect(1.5f, 1.5f, W - 1.5f, H - 1.5f, ROUND - 1f, ROUND - 1f, ink)
    ink.style = Paint.Style.FILL
    when (page) {
      Page.ADJUST -> {
        button(canvas, further, context.getString(R.string.song_line_further))
        button(canvas, nearer, context.getString(R.string.song_line_nearer))
        button(canvas, left, context.getString(R.string.song_slide_left))
        button(canvas, right, context.getString(R.string.song_slide_right))
        ink.textAlign = Paint.Align.LEFT
        ink.color = BRIGHT
        fit(adjustLine, 18f, 332f)
        canvas.drawText(adjustLine, 12f, 103f, ink)
        // What to go by: the outlines are drawn where the black keys should be.
        val hint = context.getString(R.string.song_adjust_hint)
        ink.color = QUIET
        fit(hint, 15f, 332f)
        canvas.drawText(hint, 12f, 122f, ink)
        button(canvas, reset, context.getString(R.string.song_adjust_reset))
        button(canvas, adjusted, context.getString(R.string.song_adjust_done), GO, GREEN)
      }
      Page.OPTIONS -> {
        playerLine?.let { choice(canvas, player, R.string.song_you_play, it) }
        choice(canvas, fingers, R.string.song_fingers, fingerLine.substringAfter(": ").replaceFirstChar { it.uppercase() })
        choice(canvas, path, R.string.song_path, pathLine)
        choice(canvas, speed, R.string.song_speed, speedLine.substringAfter(": "))
        button(canvas, keyMap, keyMap.contentDescription.toString())
        button(canvas, repeatMode, repeatMode.contentDescription.toString(), BRIGHT)
        if (adjustable) button(canvas, adjust, context.getString(R.string.song_adjust))
        button(canvas, done, context.getString(R.string.song_adjust_done), GO, GREEN)
      }
      Page.KINDS -> {
        for ((category, view) in kindTiles) {
          val count = kindCounts[category] ?: 0
          val chosen = category == kind
          val label = context.getString(category.label)
          // A kind with no songs in it is there to be seen, and takes no tap.
          val colour = if (count == 0) ColorUtils.setAlphaComponent(QUIET, 110) else if (chosen) GO else QUIET
          if (places.getValue(view).top < SEAM) {
            val at = edge(canvas, view, colour, if (chosen) GREEN else PANEL)
            ink.textAlign = Paint.Align.CENTER
            ink.typeface = bold
            ink.color = if (count == 0) QUIET else Color.WHITE
            fit(label, 21f, at.width() - 14f)
            canvas.drawText(label, at.centerX(), at.top + 33f, ink)
            ink.typeface = medium
            ink.color = if (count == 0) QUIET else BRIGHT
            ink.textSize = 17f
            canvas.drawText(count.toString(), at.centerX(), at.top + 58f, ink)
          } else {
            button(canvas, view, "$label $count", colour, if (chosen) GREEN else PANEL)
          }
        }
        button(canvas, kindsDone, context.getString(R.string.song_adjust_done), GO, GREEN)
      }
      Page.MAIN -> {
        browse(canvas, previous, -1)
        browse(canvas, next, 1)
        for (i in paces.indices) pace(canvas, i, paces[i])
        button(canvas, kinds, context.getString(if (kind == SongCategory.ALL) R.string.song_kinds else kind.label), if (kind == SongCategory.ALL) BRIGHT else GO,
          if (kind == SongCategory.ALL) BLUE else GREEN)
        // Every song at once is a list, and its mark says so by itself now that the kinds are named beside it.
        edge(canvas, all, BRIGHT, BLUE).let { symbol(canvas, all, it.centerX(), it.centerY(), BRIGHT) }
        val star = edge(canvas, favorite, if (favorited) STAR_GOLD else QUIET, if (favorited) AMBER else PANEL)
        drawStar(canvas, ink, shape, star.centerX(), star.centerY(), 11.5f, filled = favorited,
          fillColor = STAR_GOLD, strokeColor = QUIET, glowAlpha = 60)
        partLine?.let { button(canvas, part, it.substringBefore(",")) }
        button(canvas, listen, context.getString(R.string.song_listen), BRIGHT, BLUE)
        button(canvas, options, options.contentDescription.toString())
        button(canvas, close, context.getString(R.string.song_close_short))
      }
    }
    canvas.restore()
  }

  companion object {
    const val W = 560f
    const val H = 132f
    /** How far the corners are rounded, which the panel the console is on is told as well. */
    const val ROUND = 18f
    /** Where the taps for the upper row end and those for the lower begin, half-way between the two as drawn. */
    private const val SEAM = 82f
    /** The buttons at the ends are drawn this far in from the sides, and take the taps out to them. */
    private const val EDGE = 6f
    /** For this long after the page is turned, nothing on the new one is taken to have been tapped. */
    const val PAGE_GUARD_MS = 350L
    /** The kinds of song in the order of their places: the five most asked for on the tiles, the rest under them. */
    val KIND_ORDER = listOf(SongCategory.ALL, SongCategory.FAVORITES, SongCategory.TWO_HANDS, SongCategory.STARTER, SongCategory.MY_MIDI,
      SongCategory.CALM, SongCategory.GROOVE_FOLK, SongCategory.CLASSICAL, SongCategory.ORIGINALS)
    private val BRIGHT = Color.rgb(126, 222, 255)
    private val QUIET = Color.rgb(189, 196, 241)
    private val GO = Color.rgb(96, 232, 176)
    private val MINT = Color.rgb(185, 250, 226)
    private val PANEL = Color.rgb(25, 30, 57)
    private val BLUE = Color.rgb(14, 39, 65)
    private val GREEN = Color.rgb(7, 54, 52)
    private val AMBER = Color.rgb(62, 43, 24)
    private val PULSES = arrayOf(
      floatArrayOf(2f, 5f, 2f),
      floatArrayOf(2f, 5f, 3f, 6f, 2f),
      floatArrayOf(2f, 4f, 6f, 3f, 5f, 7f, 3f, 5f, 2f),
    )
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
internal class SongCarousel(context: Context, session: Session, stage: Entity, private var catalog: SongCatalog, private val history: SongHistory,
  listener: SongDeck.Listener, private val stars: (SongChart) -> Int, pick: (Int) -> Unit, listed: (Int) -> Unit) {
  private val songs get() = catalog.songs
  private var order = songs.indices.toList()
  /** The kind of song the wheel turns through: every song, or only those of one kind. */
  var kind = SongCategory.ALL
    private set

  /** Every song in the order of the wheel: those played lately first. */
  private fun everySong() = (history.recentIds.mapNotNull(catalog::indexOf) + songs.indices).distinct()

  private fun ofKind(which: SongCategory): List<Int> {
    if (which == SongCategory.ALL) return everySong()
    val favorites = history.favoriteIds.toSet()
    return everySong().filter { catalog.inCategory(it, which, favorites) }
  }

  /** The wheel's songs afresh: of the kind it is narrowed to, or of every kind where [keep] is not of that kind or none are. */
  private fun reorder(keep: Int?) {
    order = ofKind(kind)
    if (order.isEmpty() || keep != null && keep !in order) {
      kind = SongCategory.ALL
      order = everySong()
    }
    deck.kind = kind
  }

  /**
   * The kind of song the wheel was turning through last time. Returns the song to open with: [front] if
   * it is of that kind, or else the first song of the kind; and [front] with every song on the wheel when
   * there are none of the kind any more.
   */
  fun remember(which: SongCategory, front: Int): Int {
    val list = ofKind(which)
    if (list.isEmpty()) return front
    kind = which
    return if (front in list) front else list.first()
  }

  /**
   * Narrows the wheel to songs of one kind, or widens it to all of them. The song at the front stays there
   * if it is of that kind, and otherwise the first of them comes to the front. Returns how many songs the
   * wheel now holds, or 0 with nothing changed when there are none of that kind.
   */
  fun narrow(to: SongCategory): Int {
    val list = ofKind(to)
    if (list.isEmpty()) return 0
    val front = chosen
    kind = to
    order = list
    deck.kind = kind
    target = order.indexOf(front).coerceAtLeast(0)
    position = target.toFloat()
    if (open && !listing) {
      lay()
      mark()
    }
    return order.size
  }
  // At most four cards enter the visible arc. Reuse these surfaces even as the library grows.
  private val cards = List(5) { SongCard(context, songs.first()) }
  private val panels = cards.mapIndexed { i, card ->
    card.isFocusable = true
    card.setOnClickListener {
      // Each card is a panel of its own, and the wheel turns them under a tap.
      val taps = PanelTaps.of(context)
      if (!taps.stray(card)) {
        taps.taken(card)
        catalog.indexOf(card.chart.id)?.let(pick)
      }
    }
    turnByDragging(card, true) { listener.turn(it) }
    PanelEntity.create(session, card, FloatSize2d(CARD_WIDTH, CARD_WIDTH * SongCard.H / SongCard.W), "Song card ${i + 1}", parent = stage)
      .apply { rounded(CARD_WIDTH * SongCard.ROUND / SongCard.W); setEnabled(false) }
  }
  val deck = SongDeck(context, listener).also { made -> made.counts = { SongCategory.values().associateWith { ofKind(it).size } } }
  private val sign = PanelEntity.create(session, deck, FloatSize2d(DECK_WIDTH, DECK_WIDTH * SongDeck.H / SongDeck.W), "Songs", parent = stage)
    .apply { rounded(DECK_WIDTH * SongDeck.ROUND / SongDeck.W); setEnabled(false) }
  /** Every song at once. It takes the place of the wheel and its console while it is up. */
  val index = SongBrowser(context, catalog, history, stars, true, listed) { unlist() }
  private val list = PanelEntity.create(session, index, FloatSize2d(INDEX_WIDTH, INDEX_WIDTH * SongBrowser.H / SongBrowser.W), "All songs", parent = stage)
    .apply { rounded(INDEX_WIDTH * SongDeck.ROUND / SongBrowser.W); setEnabled(false) }
  var listing = false
    private set
  private var hub = Vector3.Zero
  private var adjustable = true
  /** Which card is at the front, counted on round and round: the wheel turns the short way to it. */
  private var target = 0
  private var position = 0f
  private var movedAt = 0L
  var open = false
    private set

  /** The song at the front, or the one coming to it. */
  val chosen get() = order[Math.floorMod(target, order.size)]
  val turning get() = position != target.toFloat()

  /** Sets the wheel about the hub, given where that is on the stage. */
  fun place(hub: Vector3, adjustable: Boolean = this.adjustable) {
    this.hub = hub
    this.adjustable = adjustable
    sign.setPose(Pose(hub + Vector3(0f, DECK_UP, DECK_FRONT), SongRunway.facing(adjustable)))
    val leanOffset = if (adjustable) PanelLean.offset else 0f
    list.setPose(Pose(hub + Vector3(0f, INDEX_UP, INDEX_FRONT), Quaternion.fromEulerAngles(-(INDEX_TILT + leanOffset), 0f, 0f)))
    if (open) lay()
  }

  /** Opens the wheel with a song at the front. */
  fun show(index: Int) {
    DiagLog.log("song", "studio artwork on ${cards.size} reusable song cards")
    reorder(index)
    target = order.indexOf(index).coerceAtLeast(0)
    position = target.toFloat()
    open = true
    listing = false
    list.setEnabled(false)
    deck.home()
    sign.setEnabled(true)
    mark()
    lay()
  }

  /** Replaces the library catalog when custom MIDI songs are imported or deleted. */
  fun updateCatalog(updated: SongCatalog, focusIndex: Int? = null) {
    if (catalog === updated) return
    val currentId = songs.getOrNull(chosen)?.id
    catalog = updated
    val nextIdx = focusIndex?.takeIf { it in songs.indices }
      ?: currentId?.let(catalog::indexOf)
      ?: 0
    reorder(nextIdx)
    target = order.indexOf(nextIdx).coerceAtLeast(0)
    position = target.toFloat()
    index.updateCatalog(updated)
    if (open) {
      lay()
      mark()
    }
  }

  /** Folds the wheel away while a song is played. */
  fun fold() {
    if (listing) {
      index.onPreviewStop?.invoke()
      index.setPreviewing(null)
      index.hideKeyboard()
    }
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
    index.onPreviewStop?.invoke()
    index.setPreviewing(null)
    index.hideKeyboard()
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
  fun choose(index: Int) {
    if (index !in songs.indices) return
    if (index !in order) {
      // A song of another kind was asked for, from the list or by what comes next: the wheel holds every song again.
      val front = chosen
      kind = SongCategory.ALL
      order = everySong()
      deck.kind = kind
      target = order.indexOf(front).coerceAtLeast(0)
      position = target.toFloat()
    }
    val slot = order.indexOf(index)
    turn(offset(slot.toFloat(), Math.floorMod(target, order.size).toFloat()).roundToInt())
  }

  fun refreshFavorites() {
    if (kind == SongCategory.FAVORITES) {
      // The favourites are what the wheel is turning through: one fewer, or one more, and it is laid afresh.
      val front = chosen
      val slot = Math.floorMod(target, order.size)
      reorder(null)
      target = order.indexOf(front).takeIf { it >= 0 } ?: slot.coerceAtMost(order.lastIndex)
      position = target.toFloat()
      if (open && !listing) lay()
    }
    cards.forEachIndexed { slot, card ->
      if (panels[slot].isEnabled()) card.favorite = history.isFavorite(card.chart.id)
    }
  }

  private fun mark() = cards.forEachIndexed { slot, card ->
    val active = panels[slot].isEnabled()
    card.chosen = active && card.chart === songs[chosen]
    if (active) card.favorite = history.isFavorite(card.chart.id)
  }

  /** How many cards round from [from] a card is, the short way: negative to the left. */
  private fun offset(card: Float, from: Float): Float {
    val n = order.size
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
    val leanOffset = if (adjustable) PanelLean.offset else 0f
    for (place in center - 2..center + 2) {
      val slot = Math.floorMod(place, cards.size)
      val panel = panels[slot]
      val round = (place - position) * STEP
      // With fewer songs than places on the arc, each is there once: none comes round to stand at both sides.
      val seen = !listing && abs(round) <= SEEN && shownOnce(place - center, order.size)
      if (seen) {
        val index = order[Math.floorMod(place, order.size)]
        cards[slot].chart = songs[index]
        cards[slot].stars = stars(songs[index])
        cards[slot].favorite = history.isFavorite(songs[index].id)
        cards[slot].chosen = index == chosen
        val angle = Math.toRadians(round.toDouble()).toFloat()
        panel.setPose(Pose(hub + Vector3(RADIUS * sin(angle), CARD_UP, RADIUS * cos(angle)),
          Quaternion.fromAxisAngle(Vector3.Up, round) * Quaternion.fromAxisAngle(Vector3.Right, -(CARD_TILT + leanOffset))))
        // Front card stands largest; adjacent and outer cards taper smoothly round the curve.
        val stepsOut = abs(round) / STEP
        val scale = if (stepsOut <= 1f) FRONT - (FRONT - SIDE) * stepsOut
          else SIDE - (SIDE - FAR) * (stepsOut - 1f).coerceAtMost(1f)
        panel.setScale(scale)
      }
      if (panel.isEnabled() != seen) panel.setEnabled(seen)
    }
  }

  companion object {
    /** Whether the place [steps] round from the front has a card of its own on a wheel of [songs] songs. */
    fun shownOnce(steps: Int, songs: Int) = steps >= -((songs - 1) / 2) && steps <= songs / 2

    const val CARD_WIDTH = .096f
    const val DECK_WIDTH = .280f
    const val INDEX_WIDTH = .360f
    /**
     * Five cards curve round the hub at this distance, a little above its middle, leaning back to face the player.
     */
    const val RADIUS = .148f
    const val CARD_UP = .020f
    const val CARD_TILT = 38f
    /** Degrees from one card to the next. Only those within [SEEN] of the front are shown. */
    const val STEP = 40f
    const val SEEN = 86f
    const val FRONT = 1.12f
    const val SIDE = .84f
    const val FAR = .66f
    /**
     * The console is under the card at the front: this far below the hub, and lined up beneath the front card.
     */
    const val DECK_UP = -.054f
    const val DECK_FRONT = RADIUS
    /** The list of every song stands where the wheel does. */
    const val INDEX_UP = .010f
    const val INDEX_FRONT = .085f
    const val INDEX_TILT = 46f
    private const val EASE_MS = 70f
  }
}
