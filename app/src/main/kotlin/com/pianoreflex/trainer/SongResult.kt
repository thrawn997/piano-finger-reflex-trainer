package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave

/**
 * The song is over: the stars it was played for, what there is to say of it, how it went, and what to do now,
 * side by side: play it again or the part of it that went worst, go on to the next, or go back to the songs. It
 * stands just beyond the line where the notes land, where the eyes are when the last of them has, and not at the
 * player's edge of the keys, which is out of sight from there on glasses that show only what is straight ahead.
 */
internal class SongResult(context: Context, again: () -> Unit, next: () -> Unit, done: () -> Unit,
  practicePart: () -> Unit = {}) : ViewGroup(context) {
  private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val bold = Look.bold(context)
  private val semibold = Look.semibold(context)
  private val awards = SongAwards()
  private val clip = Path().apply { addRoundRect(2f, 2f, W - 2f, H - 2f, ROUND - 1f, ROUND - 1f, Path.Direction.CW) }
  private val mist = LinearGradient(0f, 71f, 0f, 101f, SongLandscape.INK and 0xffffff, SongLandscape.INK, Shader.TileMode.CLAMP)
  private var artwork: SongLandscape? = null
  private val titleInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; color = Color.WHITE }
  private var title: StaticLayout? = null
  private var score: StaticLayout? = null
  private val scoreInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Look.medium(context); color = Look.SOFT }
  private var stars = -1
  /** How long the card has been up, in ms, while its stars light up one after another. */
  private var since = Float.MAX_VALUE
  private var starReveal: ValueAnimator? = null
  private val againLabel = context.getString(R.string.song_again)
  private val doneLabel = context.getString(R.string.song_done)
  val again = target(againLabel, again)
  val next = target(context.getString(R.string.song_next_song), next)
  val done = target(doneLabel, done)
  val practice = target("", practicePart).apply { visibility = GONE }
  private var buttons = buttons(this.next.contentDescription.toString())
  /** What is best done now, which is the brightest: the part that went worst, the next one after all three stars, or once more. */
  var best: View = this.again
    private set

  private fun buttons(nextLabel: String, partLabel: String? = null): List<Pair<View, String>> = buildList {
    add(again to againLabel)
    partLabel?.let { add(practice to it) }
    add(next to nextLabel)
    add(done to doneLabel)
  }

  init { setWillNotDraw(false) }

  // Each equal slice of the lower half is one target: easier to point at than a button the size of its word.
  private fun target(label: String, act: () -> Unit) = HoverTarget(context, this).also {
    it.contentDescription = label
    it.isFocusable = true
    it.setOnClickListener {
      val taps = PanelTaps.of(context)
      if (!taps.stray(this)) {
        taps.taken(this)
        act()
      }
    }
    addView(it)
  }

  /**
   * @param stars the stars it was played for, or -1 where none are given.
   * @param next what the place to tap for the next one goes on to.
   * @param practicePart non-null when a weak part can be practised straight from here.
   */
  fun ask(songId: String, headline: String, result: String, stars: Int, next: String, practicePart: String? = null) {
    artwork = SongLandscape.of(songId)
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
    title = lines(headline, titleInk, 300, 30f, 17f, 2)
    score = lines(result, scoreInk, 402, 21f, 16f, 2)
    this.stars = stars
    buttons = buttons(next, practicePart)
    best = if (practicePart != null) practice else if (stars >= 3 || stars < 0) this.next else again
    this.next.contentDescription = next
    practice.contentDescription = practicePart?.replace("\n", ", ") ?: ""
    practice.visibility = if (practicePart != null) VISIBLE else GONE
    val earned = if (stars < 0) null else resources.getQuantityString(R.plurals.song_stars, stars, stars)
    contentDescription = listOfNotNull(earned, headline, result).joinToString(". ")
    starReveal?.cancel()
    if (stars > 0 && ValueAnimator.areAnimatorsEnabled()) {
      since = 0f
      starReveal = ValueAnimator.ofFloat(0f, Fireworks.opensAt(stars - 1) + POP_MS).apply {
        duration = Fireworks.opensAt(stars - 1) + POP_MS.toLong()
        interpolator = LinearInterpolator()
        addUpdateListener { since = it.animatedValue as Float; invalidate() }
        start()
      }
    } else {
      since = Float.MAX_VALUE
    }
    requestLayout()
    invalidate()
  }

  private fun come(star: Int) = ((since - Fireworks.opensAt(star)) / POP_MS).coerceIn(0f, 1f)

  override fun onDetachedFromWindow() {
    starReveal?.cancel()
    super.onDetachedFromWindow()
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  private inline fun eachButton(act: (view: View, label: String, left: Float, right: Float) -> Unit) {
    val step = (W - 2 * BUTTON_LEFT + GAP) / buttons.size
    for ((i, button) in buttons.withIndex()) act(button.first, button.second, BUTTON_LEFT + i * step, BUTTON_LEFT + (i + 1) * step - GAP)
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / W
    val sy = (b - t) / H
    eachButton { view, _, left, right ->
      view.layout(Math.round((left - 3f) * sx), Math.round((BUTTON_TOP - 4f) * sy), Math.round((right + 3f) * sx), Math.round(H * sy))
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
    ink.strokeWidth = 3f
    ink.color = if (stars >= 3) Night.mix(Look.EDGE, Look.GOLD, come(2)) else Look.EDGE
    canvas.drawRoundRect(1.5f, 1.5f, W - 1.5f, H - 1.5f, ROUND - 1.5f, ROUND - 1.5f, ink)
    if (stars >= 0) awards.draw(canvas, stars, ::come)
    title?.let {
      canvas.withSave {
        translate(20f, (if (stars >= 0) 65f else 48f) - it.height * .5f)
        it.draw(this)
      }
    }
    score?.let {
      canvas.withSave {
        translate(20f, 103f - it.height * .5f)
        it.draw(this)
      }
    }
    ink.textAlign = Paint.Align.CENTER
    eachButton { view, label, left, right -> button(canvas, view, label, left, right) }
    ink.textAlign = Paint.Align.LEFT
    canvas.restore()
  }

  private fun button(canvas: Canvas, view: View, label: String, left: Float, right: Float) {
    val first = view === best
    val over = view.isHovered
    val down = view.isPressed
    val bottom = H - 11f
    val round = 26f
    ink.style = Paint.Style.FILL
    ink.color = if (down) ColorUtils.blendARGB(Look.RAISED, Color.WHITE, .3f) else Look.RAISED
    if (first) ink.shader = LinearGradient(left, 0f, right, 0f, if (down) Color.WHITE else Look.MINT, Look.AQUA, Shader.TileMode.CLAMP)
    canvas.drawRoundRect(left, BUTTON_TOP, right, bottom, round, round, ink)
    ink.shader = null
    if (!first || over || down) {
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = if (over || down) 4f else 2.5f
      ink.color = if (over || down) Color.WHITE else Look.EDGE
      canvas.drawRoundRect(left + 1.5f, BUTTON_TOP + 1.5f, right - 1.5f, bottom - 1.5f, round - 1.5f, round - 1.5f, ink)
    }
    ink.style = Paint.Style.FILL
    ink.typeface = if (first) bold else semibold
    ink.color = if (first) Look.INK else Color.WHITE
    val x = (left + right) / 2
    val y = (BUTTON_TOP + bottom) / 2
    if ('\n' in label) {
      // The part as large as Again, with its pace under it.
      fit(label.substringBefore('\n'), 24f, right - left - 16f)
      canvas.drawText(label.substringBefore('\n'), x, y - 2f, ink)
      ink.typeface = semibold
      fit(label.substringAfter('\n'), 18f, right - left - 14f)
      canvas.drawText(label.substringAfter('\n'), x, y + 20f, ink)
    } else {
      fit(label, 26f, right - left - 18f)
      canvas.drawText(label, x, y + ink.textSize * .355f, ink)
    }
  }

  companion object {
    const val W = 440f
    const val H = 200f
    const val ROUND = 30f
    private const val BUTTON_LEFT = 11f
    private const val BUTTON_TOP = 124f
    private const val GAP = 7f
    private const val POP_MS = 340f
  }
}
