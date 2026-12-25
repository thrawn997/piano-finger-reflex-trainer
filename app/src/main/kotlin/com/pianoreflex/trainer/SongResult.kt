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
 * The song is over: the stars it was played for, what there is to say of it, how it went, and side by side what to
 * do now, from the [SongOffers]. It stands just beyond the line where the notes land, where the eyes are when the
 * last of them has, and not at the player's edge of the keys, which is out of sight from there on glasses that show
 * only what is straight ahead.
 */
internal class SongResult(context: Context, private val tapped: (SongOffer) -> Unit) : ViewGroup(context) {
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
  // The whole lower half can be tapped, with no gaps between one and the next: easier to point at than a button the size of its word.
  private val targets = SongOffer.entries.associateWith { offer ->
    HoverTarget(context, this).also {
      it.isFocusable = true
      it.visibility = GONE
      it.setOnClickListener {
        val taps = PanelTaps.of(context)
        if (!taps.stray(this)) {
          taps.taken(this)
          tapped(offer)
        }
      }
      addView(it)
    }
  }
  /** One of the buttons there are now: what it says, and from where to where it is. */
  internal class Button(val offer: SongOffer, val words: String, val left: Float, val right: Float)
  /** What there is to tap now, from left to right, and what of it is best done, which is the brightest. */
  var buttons = emptyList<Button>()
    private set
  var best = SongOffer.AGAIN
    private set

  init { setWillNotDraw(false) }

  fun target(offer: SongOffer): View = targets.getValue(offer)

  /**
   * @param stars the stars it was played for, or -1 where none are given.
   * @param offers what there is to tap, from left to right, with what it says: where that is in two lines, how fast in the second.
   * @param best the one that stands out.
   */
  fun ask(songId: String, headline: String, result: String, stars: Int, offers: List<Pair<SongOffer, String>>, best: SongOffer) {
    artwork = SongLandscape.of(songId)
    DiagLog.log("song", "result artwork ready, stars=$stars")
    // Keep the full spoken text, even for a long imported title. The score gets both lines
    // and the entire panel width when it includes timing, wrong notes and a streak.
    fun lines(text: String, paint: TextPaint, room: Int, size: Float, min: Float, count: Int): StaticLayout {
      paint.textSize = size
      paint.textSize = (size * room / paint.measureText(text).coerceAtLeast(1f)).coerceIn(min, size)
      // Letters are not exactly as much narrower as they are smaller, and a hair too wide would be a second line.
      while (paint.measureText(text) > room - 1f && paint.textSize > min) paint.textSize -= .2f
      val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, room)
        .setIncludePad(false).setMaxLines(count).setEllipsize(TextUtils.TruncateAt.END)
      if (Build.VERSION.SDK_INT >= 29) builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
      return builder.build()
    }
    title = lines(headline, titleInk, 300, 30f, 17f, 2)
    score = lines(result, scoreInk, 402, 21f, 16f, 2)
    this.stars = stars
    buttons = sideBySide(offers)
    this.best = best
    for (view in targets.values) view.visibility = GONE
    for (button in buttons) target(button.offer).apply {
      contentDescription = button.words.replace("\n", ", ")
      visibility = VISIBLE
    }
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

  /** The buttons across the card, each as wide as its words need, with what is left over shared out among them. */
  private fun sideBySide(offers: List<Pair<SongOffer, String>>): List<Button> {
    ink.typeface = bold
    fun wide(text: String, size: Float) = ink.run { textSize = size; measureText(text) }
    val need = offers.map { (_, words) ->
      2 * PAD + if ('\n' in words) maxOf(wide(words.substringBefore('\n'), UPPER), wide(words.substringAfter('\n'), UNDER)) else wide(words, ALONE)
    }
    val more = (W - 2 * BUTTON_LEFT - GAP * (offers.size - 1) - need.sum()) / offers.size
    var left = BUTTON_LEFT
    return offers.mapIndexed { i, (offer, words) -> Button(offer, words, left, left + need[i] + more).also { left = it.right + GAP } }
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / W
    val sy = (b - t) / H
    for (button in buttons) target(button.offer).layout(Math.round((button.left - GAP / 2) * sx), Math.round((BUTTON_TOP - 4f) * sy),
      Math.round((button.right + GAP / 2) * sx), Math.round(H * sy))
  }

  /** Makes the ink as large as [size], or as much smaller as [text] has to be to find room. */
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
    for (button in buttons) draw(canvas, button)
    ink.textAlign = Paint.Align.LEFT
    canvas.restore()
  }

  private fun draw(canvas: Canvas, button: Button) {
    val left = button.left
    val right = button.right
    val first = button.offer == best
    val over = target(button.offer).isHovered
    val down = target(button.offer).isPressed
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
    val room = right - left - 2 * PAD
    val words = button.words
    if ('\n' in words) {
      // What it does nearly as large as Again, with how fast under it.
      fit(words.substringBefore('\n'), UPPER, room)
      canvas.drawText(words.substringBefore('\n'), x, y - 2f, ink)
      ink.typeface = semibold
      fit(words.substringAfter('\n'), UNDER, room)
      canvas.drawText(words.substringAfter('\n'), x, y + 20f, ink)
    } else {
      fit(words, ALONE, room)
      canvas.drawText(words, x, y + ink.textSize * .355f, ink)
    }
  }

  companion object {
    const val W = 440f
    const val H = 200f
    const val ROUND = 30f
    private const val BUTTON_LEFT = 11f
    private const val BUTTON_TOP = 124f
    private const val GAP = 7f
    /** On either side of the words of a button, and how large they are: alone, over how fast it goes, and that. */
    const val PAD = 9f
    private const val ALONE = 26f
    private const val UPPER = 24f
    private const val UNDER = 18f
    private const val POP_MS = 340f
  }
}
