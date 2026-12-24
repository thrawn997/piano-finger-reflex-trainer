package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.text.LineBreaker
import android.os.Build
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.cos
import kotlin.math.sin

/** A five-pointed star about ([x], [y]), [r] from its middle to a point. It is drawn, not written: a star is not in every font. */
internal fun drawStar(canvas: Canvas, ink: Paint, shape: Path, x: Float, y: Float, r: Float, filled: Boolean, fill: Int = Look.GOLD, edge: Int = Look.EDGE) {
  shape.rewind()
  for (point in 0 until 10) {
    val reach = if (point % 2 == 0) r else r * .46f
    val angle = Math.toRadians(-90.0 + point * 36.0)
    val px = x + reach * cos(angle).toFloat()
    val py = y + reach * sin(angle).toFloat()
    if (point == 0) shape.moveTo(px, py) else shape.lineTo(px, py)
  }
  shape.close()
  ink.strokeJoin = Paint.Join.ROUND
  if (filled) {
    ink.style = Paint.Style.FILL_AND_STROKE
    ink.strokeWidth = r * .16f
    ink.color = fill
  } else {
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = (r * .2f).coerceAtLeast(1.4f)
    ink.color = edge
  }
  canvas.drawPath(shape, ink)
  ink.style = Paint.Style.FILL
}

/** Three stars in a row from [left], the first [earned] of them filled; one still to earn is only its outline. */
internal fun drawStars(canvas: Canvas, ink: Paint, shape: Path, left: Float, y: Float, r: Float, earned: Int, fill: Int = Look.GOLD, edge: Int = Look.EDGE) {
  for (star in 0 until 3) drawStar(canvas, ink, shape, left + r + star * r * 2.5f, y, r, star < earned, fill, edge)
}

/** What a thing is filled with that is chosen: dark enough for white words, and gold enough to be told from the rest. */
internal const val CHOSEN_FILL = 0xFF3A3110.toInt()

/**
 * One song on the wheel: its name over a lake of its own, the stars it has been played for, and the opening of the
 * tune lying on the water, note by note. The card at the front is the song that is chosen; any other comes round when
 * tapped, and a card pulled sideways takes the wheel round with it.
 */
internal class SongCard(context: Context, initial: SongChart) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private val clip = Path().apply { addRoundRect(1f, 1f, W - 1f, H - 1f, ROUND - 1f, ROUND - 1f, Path.Direction.CW) }
  private val medium = Look.medium(context)
  private val titleInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.bold(context); color = Color.WHITE }
  private lateinit var title: StaticLayout
  private lateinit var landscape: SongLandscape
  private var composer = ""
  private var composerSize = 0f
  private var tempo = ""
  private val twoHandsTag = context.getString(R.string.song_two_hands_short)
  /** The notes heard when the wheel comes to rest here, each a bar on the water: left, top, right, bottom. */
  private var bars = FloatArray(0)
  private var hues = IntArray(0)
  /** When each of them was heard. */
  private var heardAt = LongArray(0)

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
      bind(value)
      invalidate()
    }

  init {
    bind(chart)
  }

  // All layout, score sampling and artwork generation happens on a card change, never on hover.
  private fun bind(song: SongChart) {
    contentDescription = "${song.title}, ${song.composer}"
    landscape = SongLandscape.of(song.id)
    val meter = when (song.meter) {
      SongMeter.WALTZ -> " · 3/4"
      SongMeter.JIG -> " · 6/8"
      else -> ""
    }
    tempo = (if (song.twoHands) "$twoHandsTag · " else "") + "${song.bpm} BPM$meter"
    // Keep the full name for accessibility. Reserve a second line before shrinking long titles.
    fun layout(size: Float): StaticLayout {
      titleInk.textSize = size
      val builder = StaticLayout.Builder.obtain(song.title, 0, song.title.length, titleInk, TEXT)
        .setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END)
      if (Build.VERSION.SDK_INT >= 29) builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
      return builder.build()
    }
    title = layout(29f)
    if (title.lineCount > 1) title = layout(23f)
    if (title.getEllipsisCount(title.lineCount - 1) > 0) title = layout(18.5f)
    if (title.getEllipsisCount(title.lineCount - 1) > 0) title = layout(16f)
    ink.typeface = medium
    ink.textSize = 18f
    composerSize = (18f * TEXT / ink.measureText(song.composer).coerceAtLeast(1f)).coerceIn(14f, 18f)
    ink.textSize = composerSize
    composer = TextUtils.ellipsize(song.composer, TextPaint(ink), TEXT.toFloat(), TextUtils.TruncateAt.END).toString()
    opening(song)
  }

  /** The notes of the first two bars, as long as they sound and as high as they are. */
  private fun opening(song: SongChart) {
    val end = song.openingEnd
    val notes = song.notes.takeWhile { it.eighth < end }
    val low = notes.minOfOrNull { it.semitone } ?: 0
    val span = ((notes.maxOfOrNull { it.semitone } ?: 0) - low).coerceAtLeast(7)
    val wide = (WATER_RIGHT - WATER_LEFT) / end.coerceAtLeast(1)
    bars = FloatArray(notes.size * 4)
    hues = IntArray(notes.size)
    heardAt = LongArray(notes.size) { NEVER }
    for ((i, note) in notes.withIndex()) {
      val left = WATER_LEFT + note.eighth * wide
      val y = WATER_BOTTOM - (note.semitone - low) * (WATER_BOTTOM - WATER_TOP) / span
      bars[4 * i] = left
      bars[4 * i + 1] = y - 1.7f
      bars[4 * i + 2] = maxOf(left + 3.4f, left + minOf(note.length, end - note.eighth) * wide - 1.6f)
      bars[4 * i + 3] = y + 1.7f
      hues[i] = RoadView.hue(note.hand == NoteHand.LEFT, false)
    }
  }

  /** The opening is being heard, and has come as far as its first [notes] notes: the new ones light up. */
  fun hear(notes: Int, now: Long = SystemClock.elapsedRealtime()) {
    for (i in 0 until minOf(notes, heardAt.size)) if (heardAt[i] == NEVER) heardAt[i] = now
    invalidate()
  }

  /** Whether a note of the opening is lit, and how brightly: 1 as it is heard, and 0 before and long after. */
  fun lit(note: Int, now: Long = SystemClock.elapsedRealtime()): Float {
    val at = heardAt[note]
    return if (at == NEVER) 0f else (1f - (now - at) / LIT_MS).coerceIn(0f, 1f)
  }

  /** Nothing of the opening has been heard. */
  fun hush() {
    heardAt.fill(NEVER)
    invalidate()
  }

  override fun drawableStateChanged() {
    super.drawableStateChanged()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    canvas.save()
    canvas.scale(width / W, height / H)
    canvas.save()
    canvas.clipPath(clip)
    canvas.drawColor(SongLandscape.INK)
    canvas.translate(W - PICTURE * SongLandscape.W, 0f)
    canvas.scale(PICTURE, PICTURE)
    landscape.draw(canvas)
    canvas.restore()
    drawOpening(canvas)
    if (isPressed || isHovered) {
      ink.color = ColorUtils.setAlphaComponent(Color.WHITE, if (isPressed) 46 else 22)
      canvas.drawRoundRect(2f, 2f, W - 2f, H - 2f, ROUND, ROUND, ink)
    }
    ink.style = Paint.Style.STROKE
    ink.color = if (isPressed || isHovered) Color.WHITE else if (chosen) Look.GOLD else Look.EDGE
    ink.strokeWidth = if (chosen) 4f else 2.6f
    val edge = ink.strokeWidth / 2f + .5f
    canvas.drawRoundRect(edge, edge, W - edge, H - edge, ROUND - edge, ROUND - edge, ink)
    ink.style = Paint.Style.FILL

    canvas.save()
    canvas.translate(LEFT, (if (title.lineCount == 1) 39f else 37f) - title.height * .5f)
    title.draw(canvas)
    canvas.restore()
    ink.typeface = medium
    ink.textAlign = Paint.Align.LEFT
    ink.color = landscape.accent
    ink.textSize = composerSize
    canvas.drawText(composer, LEFT, if (title.lineCount == 1) 74f else 85f, ink)
    drawStars(canvas, ink, shape, LEFT, 110f, 8.6f, stars)
    ink.color = Look.SOFT
    ink.textSize = 15f
    ink.textSize = minOf(15f, 15f * 96f / ink.measureText(tempo).coerceAtLeast(1f))
    canvas.drawText(tempo, 88f, 115f, ink)
    if (favorite) {
      ink.color = SongLandscape.INK
      canvas.drawCircle(W - 23f, 23f, 13.5f, ink)
      drawStar(canvas, ink, shape, W - 23f, 23.5f, 9f, filled = true)
    }
    canvas.restore()
  }

  private fun drawOpening(canvas: Canvas) {
    val now = SystemClock.elapsedRealtime()
    var alive = false
    for (i in hues.indices) {
      val light = lit(i, now)
      val left = bars[4 * i]
      val top = bars[4 * i + 1]
      val right = bars[4 * i + 2]
      val bottom = bars[4 * i + 3]
      if (light > 0f) {
        alive = true
        val spill = 2.2f + 3.2f * light
        ink.color = ColorUtils.setAlphaComponent(Look.GOLD, (110 * light).toInt())
        canvas.drawRoundRect(left - spill, top - spill, right + spill, bottom + spill, 1.7f + spill, 1.7f + spill, ink)
      }
      ink.color = if (light > 0f) ColorUtils.blendARGB(hues[i], SHINE, light) else hues[i]
      canvas.drawRoundRect(left, top, right, bottom, 1.7f, 1.7f, ink)
    }
    if (alive) postInvalidateOnAnimation()
  }

  companion object {
    const val W = 300f
    const val H = 132f
    /** How far the corners are rounded, which the panel the card is on is told as well. */
    const val ROUND = 22f
    /** The picture is as high as the card, and takes its right half. */
    private const val PICTURE = H / SongLandscape.H
    private const val LEFT = 19f
    private const val TEXT = 166
    /** Where the opening of the tune lies: on the water, in front of the reflection of the moon. */
    private const val WATER_LEFT = 196f
    private const val WATER_RIGHT = 282f
    private const val WATER_TOP = 108f
    private const val WATER_BOTTOM = 121f
    private const val NEVER = Long.MIN_VALUE
    private const val SHINE = 0xFFFFF6D6.toInt()
    /** How long a note goes on shining once it has been heard. */
    private const val LIT_MS = 900f
  }
}

/**
 * One kind of song on the ring that stands on the song wheel. The kind the wheel is turning through is at
 * the front; any other narrows the wheel to it when tapped, and a card pulled sideways takes the ring
 * round. A kind with no songs in it is dimmed and takes no tap.
 */
internal class SongKindCard(context: Context) : View(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val semibold = Look.semibold(context)
  private val medium = Look.medium(context)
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
    val touched = !empty && (isPressed || isHovered)
    // Solid and bright-edged: the glasses add light, and a soft card would wash out over the lake.
    ink.style = Paint.Style.FILL
    ink.color = if (empty) Look.FIELD else if (chosen) CHOSEN_FILL else Look.RAISED
    canvas.drawRoundRect(0f, 0f, W, H, H / 2, H / 2, ink)
    if (touched) {
      ink.color = ColorUtils.setAlphaComponent(Color.WHITE, if (isPressed) 60 else 28)
      canvas.drawRoundRect(0f, 0f, W, H, H / 2, H / 2, ink)
    }
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = if (chosen) 4f else if (empty) 1.6f else 2.8f
    ink.color = when {
      touched -> Color.WHITE
      chosen -> Look.GOLD
      empty -> ColorUtils.setAlphaComponent(Look.EDGE, 120)
      else -> Look.EDGE
    }
    canvas.drawRoundRect(2.5f, 2.5f, W - 2.5f, H - 2.5f, H / 2 - 2.5f, H / 2 - 2.5f, ink)
    ink.style = Paint.Style.FILL
    ink.textAlign = Paint.Align.LEFT
    // An empty kind is still to be read on the glasses, where dim is as good as gone: its name stays bright, and a thin
    // faint edge and its count of none say it takes no tap.
    val number = count.toString()
    ink.typeface = medium
    ink.textSize = 21f
    val figures = ink.measureText(number)
    ink.typeface = semibold
    ink.textSize = 27f
    ink.textSize = minOf(27f, 27f * (W - 44f - GAP - figures) / ink.measureText(label).coerceAtLeast(1f))
    val name = ink.measureText(label)
    val left = (W - name - GAP - figures) / 2f
    val middle = H / 2 + 9.4f
    ink.color = if (empty) Look.SOFT else Color.WHITE
    canvas.drawText(label, left, middle, ink)
    ink.typeface = medium
    ink.textSize = 21f
    ink.color = if (chosen) Look.GOLD else Look.SOFT
    canvas.drawText(number, left + name + GAP, middle, ink)
    canvas.restore()
  }

  companion object {
    const val W = 240f
    const val H = 68f
    private const val GAP = 10f
  }
}
