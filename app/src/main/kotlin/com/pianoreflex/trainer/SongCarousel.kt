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
 * Shared drawing and hit-target base for the spatial song console panels (center play deck,
 * top category filter arc, and left/right live option wings).
 */
internal abstract class SongPanelSurface(
  context: Context,
  protected val w: Float,
  protected val h: Float,
  protected val seam: Float,
) : ViewGroup(context) {
  protected val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  protected val shape = Path()
  protected val places = mutableMapOf<View, RectF>()
  protected val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
  protected val bold = Ui.displayTypeface()
  protected val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = 2.2f
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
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
  private fun reach(drawn: RectF): RectF {
    val upper = drawn.centerY() < seam
    return RectF(if (drawn.left <= EDGE) 0f else drawn.left - 2f, if (upper) 0f else seam,
      if (drawn.right >= w - EDGE) w else drawn.right + 2f, if (upper) seam else h)
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  protected fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    val width = ink.measureText(text)
    if (width > room) ink.textSize = size * room / width
  }

  protected fun drawShell(canvas: Canvas) {
    ink.style = Paint.Style.FILL
    ink.color = SongLandscape.INK
    canvas.drawRoundRect(0f, 0f, w, h, SongDeck.ROUND, SongDeck.ROUND, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2.5f
    ink.color = BRIGHT
    canvas.drawRoundRect(1.5f, 1.5f, w - 1.5f, h - 1.5f, SongDeck.ROUND - 1f, SongDeck.ROUND - 1f, ink)
    ink.style = Paint.Style.FILL
  }

  /** Upper tiles are laid out like the song cards. Shorter toolbar controls are pill-shaped. */
  protected fun edge(canvas: Canvas, view: View, colour: Int, fill: Int, pillShape: Boolean = places.getValue(view).top > seam): RectF {
    val at = places.getValue(view)
    val radius = if (pillShape) at.height() / 2 else 14f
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
      pillShape -> 1.8f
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

  /** Something to set: what it is, small, over what it is set to. A tap goes on to the next choice. */
  protected fun choice(canvas: Canvas, view: View, what: Int, value: String) {
    val at = edge(canvas, view, QUIET, PANEL, pillShape = false)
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

  protected fun pill(
    canvas: Canvas,
    view: View,
    label: String,
    colour: Int = QUIET,
    fill: Int = PANEL,
    textColour: Int = Color.WHITE,
    icon: ((Canvas, Float, Float, Int) -> Unit)? = null,
  ) {
    val at = edge(canvas, view, colour, fill, pillShape = true)
    ink.color = textColour
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = medium
    val room = at.width() - 12f
    ink.textSize = 14.5f
    val inset = if (icon != null && ink.measureText(label) + 22f <= room) 22f else 0f
    fit(label, 19f, room - inset)
    if (inset > 0f && icon != null) {
      val x = at.centerX() - (ink.measureText(label) + inset) / 2f + 8f
      icon(canvas, x, at.centerY(), colour)
    }
    canvas.drawText(label, at.centerX() + inset / 2, at.centerY() + ink.textSize * .36f, ink)
  }

  companion object {
    const val EDGE = 6f
    val BRIGHT = Color.rgb(126, 222, 255)
    val QUIET = Color.rgb(189, 196, 241)
    val GO = Color.rgb(96, 232, 176)
    val MINT = Color.rgb(185, 250, 226)
    val PANEL = Color.rgb(25, 30, 57)
    val BLUE = Color.rgb(14, 39, 65)
    val GREEN = Color.rgb(7, 54, 52)
    val AMBER = Color.rgb(62, 43, 24)
  }
}

/**
 * One kind of song on the ring that stands on the song wheel. The kind the wheel is turning through is at
 * the front; any other narrows the wheel to it when tapped, and a card pulled sideways takes the ring
 * round. A kind with no songs in it is dimmed and takes no tap.
 */
internal class SongKindCard(context: Context) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val bold = Ui.displayTypeface()
  private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
  var category = SongCategory.ALL
    private set
  var count = -1
    private set
  var chosen = false
    private set
  private var label = ""

  fun show(category: SongCategory, count: Int, chosen: Boolean) {
    if (category == this.category && count == this.count && chosen == this.chosen) return
    this.category = category
    this.count = count
    this.chosen = chosen
    label = context.getString(category.label)
    contentDescription = context.getString(R.string.song_kind_count, label, count)
    invalidate()
  }

  override fun drawableStateChanged() {
    super.drawableStateChanged()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    val empty = count <= 0
    val edge = when {
      empty -> ColorUtils.setAlphaComponent(SongPanelSurface.QUIET, 110)
      chosen -> SongPanelSurface.GO
      else -> SongPanelSurface.QUIET
    }
    // Solid and bright-edged: the glasses add light, and a soft card would wash out over the song cards.
    ink.style = Paint.Style.FILL
    ink.color = if (chosen) SongPanelSurface.GREEN else SongPanelSurface.PANEL
    canvas.drawRoundRect(0f, 0f, W, H, ROUND, ROUND, ink)
    if (!empty && (isPressed || isHovered)) {
      ink.color = ColorUtils.setAlphaComponent(edge, if (isPressed) 60 else 30)
      canvas.drawRoundRect(0f, 0f, W, H, ROUND, ROUND, ink)
    }
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = (if (chosen) 4f else if (empty) 1.6f else 2.6f) + if (empty) 0f else if (isPressed) 2f else if (isHovered) 1.5f else 0f
    ink.color = if (isPressed && !empty) Color.WHITE else edge
    canvas.drawRoundRect(3f, 3f, W - 3f, H - 3f, ROUND - 3f, ROUND - 3f, ink)
    ink.style = Paint.Style.FILL
    ink.textAlign = Paint.Align.CENTER
    ink.typeface = bold
    // An empty kind is still to be read on the glasses, where dim is as good as gone: its name stays white, and a thin
    // faint edge and its count of none say it takes no tap.
    ink.color = Color.WHITE
    ink.textSize = 27f
    ink.textSize = minOf(27f, 27f * (W - 28f) / ink.measureText(label).coerceAtLeast(1f))
    canvas.drawText(label, W / 2, 36f, ink)
    ink.typeface = medium
    ink.textSize = 18f
    ink.color = if (chosen) SongPanelSurface.GO else SongPanelSurface.QUIET
    canvas.drawText(count.toString(), W / 2, 61f, ink)
    canvas.restore()
  }

  companion object {
    const val W = 240f
    const val H = 76f
    const val ROUND = 20f
  }
}

/**
 * Left wing flanking the play deck: live visual and alignment settings always visible at a glance.
 * Note path, finger numbers, key map, and (on aligned keys) runway adjustment.
 */
internal class SongVisualsWing(
  context: Context,
  private val listener: SongDeck.Listener,
  private val onAdjust: () -> Unit,
) : SongPanelSurface(context, W, H, SEAM) {
  private var fingerLine = ""
  private var pathLine = ""
  private var adjustable = false

  val path = target(R.string.song_parallel, 6f, 6f, 138f, 78f) { listener.path() }
  val fingers = target(R.string.song_fingers, 142f, 6f, 274f, 78f) { listener.fingers() }
  val keyMap = target(R.string.song_key_map, 6f, 86f, 274f, 126f) { listener.keyMap() }
  val adjust = target(R.string.song_adjust, 176f, 86f, 274f, 126f) { onAdjust() }

  init {
    contentDescription = context.getString(R.string.song_options)
    adjust.visibility = GONE
  }

  fun show(fingerLine: String, pathLine: String, showMap: Boolean, adjustable: Boolean) {
    this.fingerLine = fingerLine
    this.pathLine = pathLine
    this.adjustable = adjustable
    fingers.contentDescription = fingerLine
    path.contentDescription = pathLine
    keyMap.contentDescription = context.getString(if (showMap) R.string.song_key_map_on else R.string.song_key_map_off)
    places.getValue(keyMap).right = if (adjustable) 170f else 274f
    adjust.visibility = if (adjustable) VISIBLE else GONE
    requestLayout()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    drawShell(canvas)
    choice(canvas, path, R.string.song_path, pathLine)
    choice(canvas, fingers, R.string.song_fingers, fingerLine.substringAfter(": ").replaceFirstChar { it.uppercase() })
    pill(canvas, keyMap, keyMap.contentDescription.toString()) { c, x, y, col ->
      glyph.color = col
      c.withTranslation(x, y) {
        drawRoundRect(-8f, -6f, 8f, 6f, 2f, 2f, glyph)
        drawLine(-2.6f, -6f, -2.6f, 1f, glyph)
        drawLine(2.6f, -6f, 2.6f, 1f, glyph)
      }
    }
    if (adjustable) {
      pill(canvas, adjust, context.getString(R.string.song_adjust)) { c, x, y, col ->
        glyph.color = col
        c.withTranslation(x, y) {
          for (i in 0..1) {
            val cy = if (i == 0) -3.8f else 3.8f
            val cx = if (i == 0) 2f else -2f
            drawLine(-7f, cy, cx - 2f, cy, glyph)
            drawCircle(cx, cy, 2f, glyph)
            drawLine(cx + 2f, cy, 7f, cy, glyph)
          }
        }
      }
    }
    canvas.restore()
  }

  companion object {
    const val W = 280f
    const val H = 132f
    private const val SEAM = 82f
  }
}

/**
 * Right wing flanking the play deck: live playback settings always visible at a glance.
 * Practice speed, repeat/ramp mode, and (on two-hand songs) which hand you play.
 */
internal class SongPlayWing(context: Context, private val listener: SongDeck.Listener) : SongPanelSurface(context, W, H, SEAM) {
  private var speedLine = ""
  private var playerLine: String? = null

  val player = target(R.string.song_you_play, 6f, 6f, 138f, 78f) { listener.cyclePlayer() }
  val speed = target(R.string.song_speed, 6f, 6f, 274f, 78f) { listener.speed() }
  val repeatMode = target(R.string.song_once, 6f, 86f, 274f, 126f) { listener.cycleRepeat() }

  init {
    player.visibility = GONE
  }

  fun show(speedLine: String, repeat: SongRepeat, playerLine: String?) {
    this.speedLine = speedLine
    this.playerLine = playerLine
    val duet = playerLine != null
    player.contentDescription = context.getString(R.string.song_you_play) + " " + playerLine.orEmpty()
    speed.contentDescription = speedLine
    repeatMode.contentDescription = context.getString(repeat.label)
    player.visibility = if (duet) VISIBLE else GONE
    places.getValue(speed).left = if (duet) 142f else 6f
    requestLayout()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    drawShell(canvas)
    playerLine?.let { choice(canvas, player, R.string.song_you_play, it) }
    choice(canvas, speed, R.string.song_speed, speedLine.substringAfter(": "))
    pill(canvas, repeatMode, repeatMode.contentDescription.toString(), BRIGHT) { c, x, y, col ->
      glyph.color = col
      c.withTranslation(x, y) {
        drawArc(-6f, -6f, 6f, 6f, -135f, 280f, false, glyph)
        drawLine(-5f, -7f, -5f, -3f, glyph)
        drawLine(-5f, -3f, -1f, -3f, glyph)
      }
    }
    canvas.restore()
  }

  companion object {
    const val W = 280f
    const val H = 132f
    private const val SEAM = 82f
  }
}

/**
 * The center console under the wheel: an arrow at each end to turn the wheel by, and between them the three ways
 * to play the song at the front, each a button that starts it. Under those are the direct actions for this song:
 * see every song at once, pin as a favourite, practise one part, hear it, or close. Categories live in [SongKindBar]
 * above the wheel and visual/playback options live in [SongVisualsWing] and [SongPlayWing] flanking this console.
 */
internal class SongDeck(context: Context, private val listener: Listener) : SongPanelSurface(context, W, H, SEAM) {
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

  private enum class Page { MAIN, ADJUST }

  private var title = ""
  private var detail = ""
  private var paceLines = List(3) { "" to "" }
  private var paceStars = List(3) { -1 }
  private var partLine: String? = null
  private var adjustLine = ""
  private var adjustable = false
  private var favorited = false
  private var page = Page.MAIN
  val adjusting get() = page == Page.ADJUST

  /** Notified whenever [show] updates the song state, so flanking wings stay in sync. */
  var onShow: ((fingerLine: String, pathLine: String, speedLine: String, showMap: Boolean, adjustable: Boolean, repeat: SongRepeat, playerLine: String?) -> Unit)? = null

  // The arrows are at the ends of the console, under the cards at the sides of the wheel that they bring round.
  val previous = target(R.string.song_previous, 6f, 6f, 66f, 78f) { listener.turn(-1) }
  val next = target(R.string.song_next_song, 494f, 6f, 554f, 78f) { listener.turn(1) }
  val paces = SongPace.values().mapIndexed { i, pace ->
    target(R.string.song_play, 72f + i * 140f, 6f, 206f + i * 140f, 78f) { listener.play(pace) }
  }
  val all = target(R.string.song_all, 6f, 86f, 96f, 126f) { listener.choose() }
  val favorite = target(R.string.song_favorite, 102f, 86f, 182f, 126f) { listener.toggleFavorite() }
  val part = target(R.string.song_whole, 188f, 86f, 318f, 126f) { listener.part() }
  val listen = target(R.string.song_listen, 324f, 86f, 438f, 126f) { listener.listen() }
  val close = target(R.string.song_close, 444f, 86f, 554f, 126f) { listener.close() }
  val further = target(R.string.song_line_further, 6f, 6f, 140f, 78f) { listener.nudge(1, 0) }
  val nearer = target(R.string.song_line_nearer, 144f, 6f, 278f, 78f) { listener.nudge(-1, 0) }
  val left = target(R.string.song_slide_left, 282f, 6f, 416f, 78f) { listener.nudge(0, -1) }
  val right = target(R.string.song_slide_right, 420f, 6f, 554f, 78f) { listener.nudge(0, 1) }
  val reset = target(R.string.song_adjust_reset, 354f, 86f, 448f, 126f) { listener.resetAdjust() }
  val adjusted = target(R.string.song_adjust_done, 454f, 86f, 554f, 126f) { page(Page.MAIN) }
  private val pages = mapOf(
    Page.MAIN to paces + listOf(previous, next, all, favorite, part, listen, close),
    Page.ADJUST to listOf(further, nearer, left, right, reset, adjusted))

  init {
    page(Page.MAIN)
  }

  private fun page(to: Page) {
    val shown = if (to == Page.ADJUST && !adjustable) Page.MAIN else to
    if (shown != page) turnedAt = SystemClock.elapsedRealtime()
    page = shown
    for ((which, views) in pages) for (view in views) view.visibility = if (which == page) VISIBLE else GONE
    if (partLine == null) part.visibility = GONE
    invalidate()
  }

  /** Opens the alignment nudge page when the keys are adjustable. */
  fun openAdjust() = page(Page.ADJUST)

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
    this.favorited = favorited
    this.title = title
    this.detail = detail
    this.paceLines = paceLines
    this.paceStars = paceStars
    this.partLine = partLine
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
    onShow?.invoke(fingerLine, pathLine, speedLine, showMap, adjustable, repeat, playerLine)
    page(page)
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
    val marked = view !== part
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
        close -> {
          drawLine(-5f, -5f, 5f, 5f, glyph)
          drawLine(-5f, 5f, 5f, -5f, glyph)
        }
        adjusted -> {
          drawLine(-7f, 0f, -2f, 5f, glyph)
          drawLine(-2f, 5f, 7f, -5f, glyph)
        }
        reset -> {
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

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    drawShell(canvas)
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
      Page.MAIN -> {
        browse(canvas, previous, -1)
        browse(canvas, next, 1)
        for (i in paces.indices) pace(canvas, i, paces[i])
        // Every song at once is a list, and its mark says so by itself.
        edge(canvas, all, BRIGHT, BLUE).let { symbol(canvas, all, it.centerX(), it.centerY(), BRIGHT) }
        val star = edge(canvas, favorite, if (favorited) STAR_GOLD else QUIET, if (favorited) AMBER else PANEL)
        drawStar(canvas, ink, shape, star.centerX(), star.centerY(), 11.5f, filled = favorited,
          fillColor = STAR_GOLD, strokeColor = QUIET, glowAlpha = 60)
        partLine?.let { button(canvas, part, it.substringBefore(",")) }
        button(canvas, listen, context.getString(R.string.song_listen), BRIGHT, BLUE)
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
    /** For this long after the page is turned, nothing on the new one is taken to have been tapped. */
    const val PAGE_GUARD_MS = 350L
    /** The kinds of song in the order of their places: the five most asked for on the top row, the rest under them. */
    val KIND_ORDER = listOf(SongCategory.ALL, SongCategory.FAVORITES, SongCategory.TWO_HANDS, SongCategory.STARTER, SongCategory.MY_MIDI,
      SongCategory.CALM, SongCategory.GROOVE_FOLK, SongCategory.CLASSICAL, SongCategory.ORIGINALS)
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
    turnKinds()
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
    turnKinds()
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
  val deck = SongDeck(context, listener)
  // The kinds of song stand on the wheel as a ring of their own: five small cards that curve round with the song cards.
  private val kindCards = List(5) { SongKindCard(context) }
  private val kindPanels = kindCards.mapIndexed { i, card ->
    card.isFocusable = true
    card.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (!taps.stray(card)) {
        taps.taken(card)
        if (card.count > 0 && card.category != kind) listener.kind(card.category)
      }
    }
    turnByDragging(card, true) { by -> kindBeside(by)?.let(listener::kind) }
    PanelEntity.create(session, card, FloatSize2d(KIND_WIDTH, KIND_WIDTH * SongKindCard.H / SongKindCard.W), "Song kind ${i + 1}", parent = stage)
      .apply { rounded(KIND_WIDTH * SongKindCard.ROUND / SongKindCard.W); setEnabled(false) }
  }
  private var kindCounts = emptyMap<SongCategory, Int>()
  /** Which kind is at the front of the ring, counted on round and round as the song wheel's cards are. */
  private var kindTarget = 0
  private var kindPosition = 0f
  val visualsWing = SongVisualsWing(context, listener) { deck.openAdjust() }
  val playWing = SongPlayWing(context, listener)
  init {
    visualsWing.tapGroup = deck
    playWing.tapGroup = deck
    deck.onShow = { fingerLine, pathLine, speedLine, showMap, adjustable, repeat, playerLine ->
      visualsWing.show(fingerLine, pathLine, showMap, adjustable)
      playWing.show(speedLine, repeat, playerLine)
    }
  }
  private val sign = PanelEntity.create(session, deck, FloatSize2d(DECK_WIDTH, DECK_WIDTH * SongDeck.H / SongDeck.W), "Songs", parent = stage)
    .apply { rounded(DECK_WIDTH * SongDeck.ROUND / SongDeck.W); setEnabled(false) }
  private val leftWingPanel = PanelEntity.create(session, visualsWing, FloatSize2d(WING_WIDTH, WING_WIDTH * SongVisualsWing.H / SongVisualsWing.W), "Song visuals", parent = stage)
    .apply { rounded(WING_WIDTH * SongDeck.ROUND / SongVisualsWing.W); setEnabled(false) }
  private val rightWingPanel = PanelEntity.create(session, playWing, FloatSize2d(WING_WIDTH, WING_WIDTH * SongPlayWing.H / SongPlayWing.W), "Song playback", parent = stage)
    .apply { rounded(WING_WIDTH * SongDeck.ROUND / SongPlayWing.W); setEnabled(false) }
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
    val deckFacing = SongRunway.facing(adjustable)
    sign.setPose(Pose(hub + Vector3(0f, DECK_UP, DECK_FRONT), deckFacing))
    val leanOffset = if (adjustable) PanelLean.offset else 0f
    val wingRad = Math.toRadians(WING_YAW.toDouble()).toFloat()
    val wingX = DECK_WIDTH * .5f + WING_GAP + WING_WIDTH * .5f * cos(wingRad)
    val wingZ = DECK_FRONT + WING_WIDTH * .5f * sin(wingRad)
    leftWingPanel.setPose(Pose(hub + Vector3(-wingX, DECK_UP, wingZ), Quaternion.fromAxisAngle(Vector3.Up, WING_YAW) * deckFacing))
    rightWingPanel.setPose(Pose(hub + Vector3(wingX, DECK_UP, wingZ), Quaternion.fromAxisAngle(Vector3.Up, -WING_YAW) * deckFacing))
    list.setPose(Pose(hub + Vector3(0f, INDEX_UP, INDEX_FRONT), Quaternion.fromEulerAngles(-(INDEX_TILT + leanOffset), 0f, 0f)))
    if (open) {
      lay()
      layKinds()
    }
  }

  /** Opens the wheel with a song at the front. */
  fun show(index: Int) {
    DiagLog.log("song", "studio artwork on ${cards.size} reusable song cards with a ring of ${kindCards.size} kind cards stacked on them and flanking option wings")
    reorder(index)
    kindPosition = kindTarget.toFloat()
    target = order.indexOf(index).coerceAtLeast(0)
    position = target.toFloat()
    open = true
    listing = false
    list.setEnabled(false)
    deck.home()
    sign.setEnabled(true)
    leftWingPanel.setEnabled(true)
    rightWingPanel.setEnabled(true)
    mark()
    lay()
    layKinds()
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
    kindPanels.forEach { it.setEnabled(false) }
    leftWingPanel.setEnabled(false)
    rightWingPanel.setEnabled(false)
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
    kindPanels.forEach { it.setEnabled(false) }
    leftWingPanel.setEnabled(false)
    rightWingPanel.setEnabled(false)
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
    turnKinds()
    sign.setEnabled(true)
    leftWingPanel.setEnabled(true)
    rightWingPanel.setEnabled(true)
    lay()
    mark()
  }

  /** The nearest kind with songs in it, [by] places round the ring from the one in use: none when it is the only one. */
  private fun kindBeside(by: Int): SongCategory? {
    val kinds = SongDeck.KIND_ORDER
    val from = kinds.indexOf(kind)
    for (step in 1 until kinds.size) {
      val there = kinds[Math.floorMod(from + by * step, kinds.size)]
      if ((kindCounts[there] ?: 0) > 0) return there
    }
    return null
  }

  /** Counts the songs of each kind afresh and sets the ring turning, the short way, to the kind in use. */
  private fun turnKinds() {
    kindCounts = SongCategory.values().associateWith { ofKind(it).size }
    val n = SongDeck.KIND_ORDER.size
    val by = Math.floorMod(SongDeck.KIND_ORDER.indexOf(kind) - kindTarget, n)
    kindTarget += if (by > n / 2) by - n else by
    if (open && !listing) layKinds()
  }

  private fun layKinds() {
    val kinds = SongDeck.KIND_ORDER
    val center = kindPosition.roundToInt()
    val leanOffset = if (adjustable) PanelLean.offset else 0f
    for (place in center - 2..center + 2) {
      val slot = Math.floorMod(place, kindCards.size)
      val panel = kindPanels[slot]
      val round = (place - kindPosition) * STEP
      val seen = open && !listing && abs(round) <= SEEN
      if (seen) {
        val category = kinds[Math.floorMod(place, kinds.size)]
        kindCards[slot].show(category, kindCounts[category] ?: 0, category == kind)
        val angle = Math.toRadians(round.toDouble()).toFloat()
        // The same lean as the song cards, and set back along it: the ring carries their slope on upwards and stands over none of them.
        panel.setPose(Pose(hub + Vector3(KIND_RADIUS * sin(angle), KIND_UP, KIND_RADIUS * cos(angle)),
          Quaternion.fromAxisAngle(Vector3.Up, round) * Quaternion.fromAxisAngle(Vector3.Right, -(CARD_TILT + leanOffset))))
        val stepsOut = abs(round) / STEP
        panel.setScale(if (stepsOut <= 1f) FRONT - (FRONT - SIDE) * stepsOut else SIDE - (SIDE - FAR) * (stepsOut - 1f).coerceAtMost(1f))
      }
      if (panel.isEnabled() != seen) panel.setEnabled(seen)
    }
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
      turnKinds()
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
    } else {
      turnKinds()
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
    if (open && !listing && kindPosition != kindTarget.toFloat()) {
      val left = kindTarget - kindPosition
      kindPosition = if (!animate || abs(left) < .004f) kindTarget.toFloat() else kindPosition + left * (1f - exp(-passed / EASE_MS))
      layKinds()
    }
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
    const val KIND_WIDTH = .080f
    const val WING_WIDTH = .140f
    const val WING_GAP = .012f
    const val WING_YAW = 24f
    const val INDEX_WIDTH = .360f
    /**
     * Five cards curve round the hub at this distance, a little above its middle, leaning back to face the player.
     */
    const val RADIUS = .148f
    const val CARD_UP = .020f
    const val CARD_TILT = 38f
    /** The ring of kinds stands this far above the hub, clear of the top of the front song card, and a little nearer the hub. */
    const val KIND_UP = .058f
    const val KIND_RADIUS = RADIUS - .010f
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
