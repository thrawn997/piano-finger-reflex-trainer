package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.core.graphics.withScale
import kotlin.math.PI
import kotlin.math.sin

/**
 * What to play, as shown above the keys of a real piano.
 *
 * @param hand the hand in words, and [side] the same for drawing: [LEFT], [RIGHT] or [BOTH].
 * @param detail the finger in words, or other advice for this prompt; empty when there is none.
 * @param finger 1 for the thumb to 5 for the little finger, or 0 when [detail] is not a finger.
 */
internal data class KeyboardPrompt(
  val note: String,
  val hand: String,
  val detail: String,
  val side: Int = RIGHT,
  val finger: Int = 0,
  val fingerName: String = "",
  /** In a run: how many of its [steps] notes have been played. */
  val step: Int = 0,
  val steps: Int = 0,
  /** In Hold & play: key letter and finger to keep held down, and whether it is currently held. */
  val holdNote: String = "",
  val holdFinger: Int = 0,
  val holding: Boolean = false,
  /** Staff notes: the key to draw as a note on the treble staff in place of [note], or -1. */
  val staff: Int = -1,
  /** Staff pairs: the upper stacked key to draw alongside [staff], or -1 for a single note. */
  val staffSecond: Int = -1,
  /** Staff pairs: the finger for the upper note (stacked above [finger]), or 0 for a single finger. */
  val secondFinger: Int = 0,
  /** Staff notes: whether [staff] is written on the bass staff, for the left hand. */
  val staffBass: Boolean = false,
  /** Staff notes: whether Treble G, Bass F, and Middle C landmark anchor lines are emphasized. */
  val staffLandmarks: Boolean = false,
) {
  companion object {
    const val LEFT = 0
    const val RIGHT = 1
    const val BOTH = 2
  }
}

/** A short instruction shown in place of a prompt: a step of lining the guide up, or the wait between rounds. */
internal data class KeyboardNotice(val badge: Badge, val title: String, val detail: String, val tone: Tone = Tone.CALM) {
  enum class Badge { ONE, TWO, THREE, PLAY, DONE, RETRY }
  enum class Tone { CALM, GOOD, WARN }
}

/**
 * The card above the keys. It is drawn for lenses the room shows through, where black is clear
 * glass and only light can be added: a dark card, luminous outlines, white lettering. Everything is
 * laid out on a 300 by 108 grid and scaled to the panel, so sizes here are fractions of the card.
 *
 * The right hand is always sky blue and the left rose, as on the phone, so the hand can be read
 * from the colour alone before any word.
 */
internal class KeyboardPromptView(context: Context) : View(context) {
  override fun dispatchHoverEvent(event: android.view.MotionEvent): Boolean {
    PointerWatch.over("the card at the keys", event)
    return super.dispatchHoverEvent(event)
  }

  /** The device's white dot has no business on the card while the hands are on the keys under it. */
  override fun onResolvePointerIcon(event: android.view.MotionEvent, pointerIndex: Int): android.view.PointerIcon? =
    PointerWatch.iconWhilePlaying(context, "the card at the keys") ?: super.onResolvePointerIcon(event, pointerIndex)

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val box = RectF()
  private val shape = Path()
  private val glints = Path().apply {
    glint(18f, 22f, 4.8f)
    glint(85f, 17f, 2.8f)
    glint(88f, 73f, 4.5f)
    addCircle(24f, 15f, 1.1f, Path.Direction.CW)
    addCircle(80f, 79f, 1f, Path.Direction.CW)
    addCircle(13f, 33f, .9f, Path.Direction.CW)
  }
  // A tilted band behind the note. Its faint edge and two moons stay clear of the letter.
  private val orbit = Path().apply {
    addOval(-47f, -14f, 47f, 14f, Path.Direction.CW)
    addOval(-45.5f, -12.6f, 45.5f, 12.6f, Path.Direction.CCW)
  }
  private val facet = Path().apply {
    moveTo(19f, 45f)
    cubicTo(20f, 19f, 48f, 3f, 73f, 21f)
    lineTo(53f, 26f); lineTo(32f, 45f); lineTo(23f, 59f); close()
    moveTo(81f, 30f)
    cubicTo(96f, 59f, 65f, 89f, 38f, 77f)
    lineTo(65f, 71f); lineTo(76f, 55f); close()
  }
  private val palm = Path().apply {
    moveTo(-36f, -37f)
    lineTo(57f, -37f)
    quadTo(57f, 0f, 36f, 0f)
    lineTo(5f, 0f)
    quadTo(-16f, 0f, -41f, -27f)
    close()
  }
  private val glow = RadialGradient(BADGE_X, BADGE_Y + 24f, 43f,
    Color.argb(57, 125, 96, 255), 0x007d60ff, Shader.TileMode.CLAMP)
  private val edgeLight = LinearGradient(12f, 0f, 127f, 0f,
    0x381c4eb8, 0x001c4eb8, Shader.TileMode.CLAMP)
  private val bold = Ui.displayTypeface()
  private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

  private var prompt: KeyboardPrompt? = null
  private var notice: KeyboardNotice? = null
  private var hintOffered = false
  private var startOffered = false
  private var skipOffered = false
  private var done = 0
  private var of = 0
  private var sprintLeft = 0
  private var sprintTotal = 0
  private var last: String? = null
  private var lastColor = TEXT
  /** A word about the answer just given, shown along the bottom until [cautionUntil]. */
  private var caution: String? = null
  private var cautionUntil = 0L
  private val cautionOver = Runnable { caution = null; invalidate() }
  /** Something won with the answer just given: a best time, a key gone up a level, the day's goal. Along the bottom, in gold. */
  private var cheer: String? = null
  private var cheerUntil = 0L
  private val cheerOver = Runnable { cheer = null; invalidate() }
  private var momentum = 0
  private var momentumOf = 0
  private var stepComplete = false

  // Movement: the badge lands when the prompt changes, the border flashes with a result, a miss shakes.
  private var landed = 1f
  private var flash = 0f
  private var flashColor = MINT
  private var shaken = 0f
  private var held = 0f
  private var lander: ValueAnimator? = null
  private var flasher: ValueAnimator? = null
  private var shaker: ValueAnimator? = null
  private var holder: ValueAnimator? = null

  override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
    super.onInitializeAccessibilityNodeInfo(info)
    if (isClickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,
      context.getString(when {
        startOffered -> R.string.guide_start_round
        skipOffered -> R.string.guide_skip_third
        else -> R.string.guide_show_hint
      })))
  }

  /** Whether a tap would reveal where the note is. */
  fun offerHint(available: Boolean) {
    if (hintOffered == available) return
    hintOffered = available
    touchable()
  }

  /** Whether a tap would start a round. */
  fun offerStart(available: Boolean) {
    if (startOffered == available) return
    startOffered = available
    touchable()
  }

  /** Whether a tap skips the optional third black-key alignment step and finishes with two Cs. */
  fun offerSkip(available: Boolean) {
    if (skipOffered == available) return
    skipOffered = available
    touchable()
  }

  val offersStart get() = startOffered
  val offersSkip get() = skipOffered

  private fun touchable() {
    val on = hintOffered || startOffered || skipOffered
    isClickable = on
    isFocusable = on
    invalidate()
  }

  /**
   * Pointed at or held, a card a tap would do something to says so with a heavier edge. The colour of the
   * edge is the hand that is asked for, and stays that.
   */
  private val pointedAt get() = isClickable && (isHovered || isPressed)

  override fun drawableStateChanged() {
    super.drawableStateChanged()
    invalidate()
  }

  fun display(value: KeyboardPrompt) {
    val fresh = prompt != value || notice != null
    val moved = prompt?.let {
      it.note != value.note || it.side != value.side || it.finger != value.finger ||
        it.staff != value.staff || it.staffSecond != value.staffSecond || it.secondFinger != value.secondFinger
    } ?: true
    notice = null
    hold(0)
    if (!fresh) return
    stepComplete = false
    prompt = value
    val holdPart = if (value.holdNote.isNotEmpty()) {
      context.getString(if (value.holding) R.string.hold_cue_holding else R.string.hold_cue_press, value.holdNote, value.holdFinger)
    } else ""
    contentDescription = listOf(value.hand, holdPart, if (value.staff >= 0) context.getString(R.string.guide_card_staff) else value.note, value.detail)
      .filter { it.isNotEmpty() }.joinToString(", ")
    if (moved) lander = run(lander, 220, OvershootInterpolator(2.4f)) { landed = .8f + .2f * it }
    invalidate()
  }

  fun display(value: KeyboardNotice) {
    if (notice == value) return
    val retried = value.tone == KeyboardNotice.Tone.WARN
    notice = value
    prompt = null
    stepComplete = false
    cheer = null
    cheerUntil = 0L
    removeCallbacks(cheerOver)
    contentDescription = listOf(value.title, value.detail.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString(". ")
    lander = run(lander, 220, OvershootInterpolator(2.4f)) { landed = .8f + .2f * it }
    if (retried) shake()
    invalidate()
  }

  /** How far through the round the player is; [of] 0 hides the bar. */
  fun progress(done: Int, of: Int) {
    if (this.done == done && this.of == of) return
    this.done = done
    this.of = of
    invalidate()
  }

  /** Seconds remaining in a timed sprint, or [total] 0 for prompt-count rounds. */
  fun sprint(secondsLeft: Int, totalSeconds: Int) {
    val left = secondsLeft.coerceAtLeast(0)
    if (this.sprintLeft == left && this.sprintTotal == totalSeconds) return
    this.sprintLeft = left
    this.sprintTotal = totalSeconds
    invalidate()
  }

  /** The time of the last right answer, kept in the corner until the next one. */
  fun result(text: String?, quick: Boolean) {
    last = text
    lastColor = if (quick) MINT else TEXT
    invalidate()
  }

  /**
   * How many quick right answers in a row, of how many that fill the gauge up the right-hand edge.
   * [of] 0 leaves it out.
   */
  fun momentum(level: Int, of: Int) {
    if (momentum == level && momentumOf == of) return
    momentum = level
    momentumOf = of
    invalidate()
  }

  /** Something won with the last answer, said along the bottom in gold for as long as it takes to read. */
  fun cheer(text: String) {
    cheer = text
    cheerUntil = SystemClock.uptimeMillis() + CAUTION_MS
    removeCallbacks(cheerOver)
    postDelayed(cheerOver, CAUTION_MS)
    announceForAccessibility(text)
    flash(GOLD)
  }

  /** What the card is cheering just now, if anything. */
  val cheerShown get() = cheer?.takeIf { SystemClock.uptimeMillis() < cheerUntil }
  val momentumShown get() = if (momentumOf > 0) momentum else -1

  /** A right answer: the border answers in mint. */
  fun right() {
    stepComplete = true
    flash(MINT)
  }

  /** A wrong note: the border answers in coral and the card shakes its head. */
  fun wrong() {
    flash(CORAL)
    shake()
  }

  /**
   * The right note with the hand that was not asked for. It is seen a moment after the note, when the
   * next prompt may already be up, so the word goes along the bottom and leaves the prompt alone.
   * With [again] the note was scored as wrong for it and the same prompt is to be played again: the
   * time it had been given goes, and the card shakes its head as it does at a wrong note.
   */
  fun wrongHand(text: String, again: Boolean = false) {
    caution = text
    cautionUntil = SystemClock.uptimeMillis() + CAUTION_MS
    removeCallbacks(cautionOver)
    postDelayed(cautionOver, CAUTION_MS)
    announceForAccessibility(text)
    flash(AMBER)
    if (again) {
      last = null
      shake()
    }
  }

  /** What the card says about the last answer's hand just now, if anything. */
  val cautionShown get() = caution?.takeIf { SystemClock.uptimeMillis() < cautionUntil }

  /** Fills a ring around the badge over [millis] while a key is being held; 0 clears it. */
  fun hold(millis: Long) {
    holder?.cancel()
    held = 0f
    // A ring that cannot fill would only sit there full, so with system animations off there is none.
    if (millis > 0 && ValueAnimator.areAnimatorsEnabled()) holder = run(null, millis, null) { held = it }
    invalidate()
  }

  private fun flash(color: Int) {
    flashColor = color
    flasher = run(flasher, 460, DecelerateInterpolator(1.5f)) { flash = 1f - it }
  }

  private fun shake() {
    shaker = run(shaker, 340, null) { shaken = 5f * sin(2f * PI.toFloat() * 3.5f * it) * (1f - it) * (1f - it) }
  }

  private fun run(old: ValueAnimator?, millis: Long, curve: android.animation.TimeInterpolator?, step: (Float) -> Unit): ValueAnimator? {
    old?.cancel()
    // With system animations off the card simply shows its settled state.
    if (!ValueAnimator.areAnimatorsEnabled()) {
      step(1f)
      invalidate()
      return null
    }
    return ValueAnimator.ofFloat(0f, 1f).apply {
      duration = millis
      interpolator = curve ?: android.view.animation.LinearInterpolator()
      addUpdateListener { step(it.animatedValue as Float); invalidate() }
      start()
    }
  }

  override fun onDetachedFromWindow() {
    removeCallbacks(cautionOver)
    removeCallbacks(cheerOver)
    for (a in listOf(lander, flasher, shaker, holder)) a?.cancel()
    super.onDetachedFromWindow()
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val cue = prompt
    val note = notice
    if (cue == null && note == null) return
    canvas.withScale(width / W, height / H) {
      val accent = when {
        note != null -> when (note.tone) {
          KeyboardNotice.Tone.GOOD -> MINT
          KeyboardNotice.Tone.WARN -> AMBER
          KeyboardNotice.Tone.CALM -> IVORY
        }
        cue!!.side == KeyboardPrompt.LEFT -> ROSE
        cue.side == KeyboardPrompt.RIGHT -> SKY
        else -> IVORY
      }
      frame(this, ColorUtils.blendARGB(accent, flashColor, flash))
      withSave {
        translate(shaken, 0f)
        if (cue != null) prompt(this, cue, accent) else notice(this, note!!, accent)
      }
      if (hintOffered) corner(this, accent)
      // While it lasts, a caution or cheer banner takes the place of the progress bar and last time, only during prompts.
      if (cue != null && !cautionBand(this) && !cheerBand(this)) {
        footer(this)
        if (cue.steps > 0) trail(this, cue.step, cue.steps)
      }
      if (cue != null && momentumOf > 0) gauge(this)
    }
  }

  private fun frame(c: Canvas, edge: Int) {
    ink.style = Paint.Style.FILL
    // Keep the centre dark on additive displays. Feedback travels around the bright rim.
    ink.color = CARD
    c.drawRoundRect(1.5f, 1.5f, W - 1.5f, H - 1.5f, ROUND, ROUND, ink)
    ink.shader = edgeLight
    c.drawRoundRect(1.5f, 1.5f, W - 1.5f, H - 1.5f, ROUND, ROUND, ink)
    ink.shader = null
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 3.2f + 2.6f * flash + if (pointedAt) 2f else 0f
    ink.color = edge
    c.drawRoundRect(3f, 3f, W - 3f, H - 3f, 18.5f, 18.5f, ink)
    ink.style = Paint.Style.FILL
  }

  /** Keep a bright rim and a quiet centre behind the letter. */
  private fun badge(c: Canvas, accent: Int, inside: Canvas.() -> Unit) {
    ink.color = accent
    c.drawPath(glints, ink)
    c.withSave {
      translate(BADGE_X, BADGE_Y)
      rotate(-22f)
      ink.color = ColorUtils.setAlphaComponent(accent, 190)
      drawPath(orbit, ink)
      ink.color = Color.WHITE
      drawCircle(-42f, 6f, 2.1f, ink)
      drawCircle(43f, -5f, 1.8f, ink)
    }
    c.withScale(landed, landed, BADGE_X, BADGE_Y) {
      ink.style = Paint.Style.FILL
      ink.color = ColorUtils.blendARGB(CARD, accent, .095f)
      drawCircle(BADGE_X, BADGE_Y, BADGE_R, ink)
      ink.shader = glow
      drawCircle(BADGE_X, BADGE_Y, BADGE_R, ink)
      ink.shader = null
      ink.color = ColorUtils.setAlphaComponent(accent, 36)
      drawPath(facet, ink)
      // A broken inner arc leaves breathing room around accidentals.
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 1.4f
      ink.color = ColorUtils.setAlphaComponent(accent, 175)
      val inner = BADGE_R - 4.2f
      box.set(BADGE_X - inner, BADGE_Y - inner, BADGE_X + inner, BADGE_Y + inner)
      drawArc(box, 202f, 82f, false, ink)
      drawArc(box, 22f, 82f, false, ink)
      ink.strokeWidth = 3.8f
      ink.color = accent
      drawCircle(BADGE_X, BADGE_Y, BADGE_R, ink)
      if (held > 0f) {
        ink.strokeWidth = 4.4f
        ink.color = MINT
        ink.strokeCap = Paint.Cap.ROUND
        box.set(BADGE_X - BADGE_R, BADGE_Y - BADGE_R, BADGE_X + BADGE_R, BADGE_Y + BADGE_R)
        drawArc(box, -90f, 360f * held, false, ink)
        ink.strokeCap = Paint.Cap.BUTT
      }
      ink.style = Paint.Style.FILL
      inside()
    }
  }

  private fun prompt(c: Canvas, cue: KeyboardPrompt, accent: Int) {
    badge(c, accent) {
      if (cue.staff >= 0) {
        // White on the dark badge: on lenses that add light the lines have to be solid to be seen at all.
        val gap = BADGE_R / 4.4f
        val notes = if (cue.staffSecond >= 0) intArrayOf(cue.staff, cue.staffSecond) else intArrayOf(cue.staff)
        // A bass note under the staff needs room for its ledger lines: the staff moves up in the badge to give it.
        val lift = if (cue.staffBass && cue.staff < Staff.BASS_LOW) gap * 1.4f else 0f
        Staff.draw(this, if (cue.staffBass) Staff.Clef.BASS else Staff.Clef.TREBLE, notes, BADGE_X, BADGE_Y - lift, gap, BADGE_R * 1.72f, Color.WHITE, Color.WHITE, cue.staffLandmarks, Staff.LANDMARK_COLOR_XR)
      } else if (cue.note.length == 2 && (cue.note[1] == '\u266F' || cue.note[1] == '\u266D')) {
        val letter = cue.note.substring(0, 1)
        val acc = cue.note.substring(1)
        ink.typeface = bold
        ink.textSize = 50f
        val lw = ink.measureText(letter)
        ink.textSize = 36f
        val aw = ink.measureText(acc)
        val total = lw + aw - 3f
        val left = BADGE_X - total / 2f
        text(this, letter, left + lw / 2f, BADGE_Y + 1f, 50f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
        text(this, acc, left + lw + aw / 2f - 3f, BADGE_Y - 6f, 36f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
      } else {
        val base = if (cue.note.length > 1) 40f else 60f
        ink.typeface = bold
        ink.textSize = base
        val wide = ink.measureText(cue.note)
        val maxW = BADGE_R * 1.40f
        val size = if (wide > maxW && wide > 0f) base * maxW / wide else base
        text(this, cue.note, BADGE_X, BADGE_Y, size, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
      }
    }
    val hands = if (cue.side == KeyboardPrompt.BOTH && cue.finger > 0) 2 else if (cue.finger > 0) 1 else 0
    val hasHold = cue.holdNote.isNotEmpty()
    val room = if (hands == 0) 176f else if (hasHold) 114f else if (hands == 1) 94f else 84f
    // With advice on the lower line the hand's name moves up beside the hint ring, and must stop short of it.
    val beside = if (hintOffered && (cue.detail.isNotEmpty() || hasHold)) minOf(176f, W - 21f - 10.5f - 7f - TEXT_X) else room
    ink.letterSpacing = .06f
    if (hasHold) {
      fitted(c, cue.hand.uppercase(), TEXT_X, 28f, 16f, accent, bold, beside)
    } else {
      fitted(c, cue.hand.uppercase(), TEXT_X, if (cue.detail.isEmpty()) 56f else 36f, if (cue.detail.isEmpty()) 24f else 19f, accent, bold, beside)
    }
    ink.letterSpacing = 0f
    if (hasHold) {
      val fingerColor = if (cue.holding) MINT else AMBER
      if (cue.finger > 0) {
        val number = cue.finger.toString()
        text(c, number, TEXT_X, 57f, 34f, Color.WHITE, bold, Paint.Align.LEFT)
        ink.textSize = 34f
        ink.typeface = bold
        val after = TEXT_X + ink.measureText(number) + 7f
        fitted(c, cue.fingerName, after, 55f, 18f, TEXT, medium, room - (after - TEXT_X))
        hand(c, 246f, 60f, .36f, cue.side == KeyboardPrompt.RIGHT, cue.finger, accent, cue.holdFinger, fingerColor)
      }
      box.set(TEXT_X, 65f, 278f, 83f)
      ink.style = Paint.Style.FILL
      ink.color = ColorUtils.blendARGB(CARD, fingerColor, if (cue.holding) .22f else .14f)
      c.drawRoundRect(box, 9f, 9f, ink)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 1.8f
      ink.color = fingerColor
      c.drawRoundRect(box, 9f, 9f, ink)
      ink.style = if (cue.holding) Paint.Style.FILL else Paint.Style.STROKE
      ink.strokeWidth = 2f
      c.drawCircle(TEXT_X + 12f, 74f, 4f, ink)
      ink.style = Paint.Style.FILL
      val holdText = context.getString(if (cue.holding) R.string.guide_holding_cue else R.string.guide_hold_cue, cue.holdNote, cue.holdFinger)
      fitted(c, holdText, TEXT_X + 21f, 78f, 12.2f, Color.WHITE, bold, 278f - TEXT_X - 28f)
    } else if (cue.finger > 0 && cue.secondFinger > 0) {
      // Stacked finger numbers (upper note's finger over lower note's finger) beside the right hand with both fingers lit.
      text(c, cue.secondFinger.toString(), TEXT_X + 14f, 57f, 26f, Color.WHITE, bold, Paint.Align.CENTER)
      text(c, cue.finger.toString(), TEXT_X + 14f, 83f, 26f, Color.WHITE, bold, Paint.Align.CENTER)
      fitted(c, cue.fingerName, TEXT_X + 34f, 70f, 16f, TEXT, medium, room - 34f)
      hand(c, 236f, 76f, .50f, cue.side == KeyboardPrompt.RIGHT, cue.finger, accent, secondFinger = cue.secondFinger)
    } else if (cue.finger > 0) {
      val number = cue.finger.toString()
      text(c, number, TEXT_X, 78f, 46f, Color.WHITE, bold, Paint.Align.LEFT)
      ink.textSize = 46f
      ink.typeface = bold
      val after = TEXT_X + ink.measureText(number) + 9f
      fitted(c, cue.fingerName, after, 76f, 22f, TEXT, medium, room - (after - TEXT_X))
      if (hands == 1) {
        hand(c, 236f, 76f, .50f, cue.side == KeyboardPrompt.RIGHT, cue.finger, accent)
      } else {
        hand(c, 213f, 76f, .30f, false, cue.finger, ROSE)
        hand(c, 255f, 76f, .30f, true, cue.finger, SKY)
      }
    } else if (cue.detail.isNotEmpty()) {
      fitted(c, cue.detail, TEXT_X, 70f, 24f, AMBER, bold, room)
    }
  }

  private fun notice(c: Canvas, note: KeyboardNotice, accent: Int) {
    badge(c, accent) {
      when (note.badge) {
        KeyboardNotice.Badge.ONE -> text(this, "1", BADGE_X, BADGE_Y, 50f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
        KeyboardNotice.Badge.TWO -> text(this, "2", BADGE_X, BADGE_Y, 50f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
        KeyboardNotice.Badge.THREE -> text(this, "3", BADGE_X, BADGE_Y, 50f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
        KeyboardNotice.Badge.RETRY -> text(this, "!", BADGE_X, BADGE_Y, 50f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
        KeyboardNotice.Badge.PLAY -> {
          shape.rewind()
          shape.moveTo(BADGE_X - 10f, BADGE_Y - 16f)
          shape.lineTo(BADGE_X + 17f, BADGE_Y)
          shape.lineTo(BADGE_X - 10f, BADGE_Y + 16f)
          shape.close()
          ink.color = Color.WHITE
          drawPath(shape, ink)
        }
        KeyboardNotice.Badge.DONE -> {
          ink.style = Paint.Style.STROKE
          ink.strokeWidth = 6.5f
          ink.strokeCap = Paint.Cap.ROUND
          ink.strokeJoin = Paint.Join.ROUND
          ink.color = Color.WHITE
          shape.rewind()
          shape.moveTo(BADGE_X - 15f, BADGE_Y + 1f)
          shape.lineTo(BADGE_X - 5f, BADGE_Y + 12f)
          shape.lineTo(BADGE_X + 16f, BADGE_Y - 12f)
          drawPath(shape, ink)
          ink.style = Paint.Style.FILL
          ink.strokeCap = Paint.Cap.BUTT
        }
      }
    }
    val room = W - TEXT_X - 16f
    if (note.detail.isEmpty()) {
      fitted(c, note.title, TEXT_X, 62f, 25f, Color.WHITE, bold, room)
      return
    }
    val lines = wrapped(note.detail, 16.5f, medium, room)
    fitted(c, note.title, TEXT_X, if (lines.size > 1) 38f else 46f, 24f, Color.WHITE, bold, room)
    lines.forEachIndexed { i, line ->
      fitted(c, line, TEXT_X, (if (lines.size > 1) 61f else 72f) + i * 20f, 16.5f, if (note.tone == KeyboardNotice.Tone.CALM) TEXT else accent, medium, room)
    }
  }

  /** A hint is there for the asking, top right: a small ring with a question mark. */
  private fun corner(c: Canvas, accent: Int) {
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 1.8f
    ink.color = accent
    c.drawCircle(W - 21f, 21f, 10.5f, ink)
    ink.style = Paint.Style.FILL
    text(c, "?", W - 21f, 21f, 15f, accent, bold, Paint.Align.CENTER, middle = true)
  }

  private fun cautionBand(c: Canvas) = messageBand(c, cautionShown, AMBER)
  private fun cheerBand(c: Canvas) = messageBand(c, cheerShown, GOLD)

  /** Dark lettering disappears against a bright piano. Light the words and keep the tint at the ends. */
  private fun messageBand(c: Canvas, word: String?, accent: Int): Boolean {
    if (word == null) return false
    ink.style = Paint.Style.FILL
    ink.color = accent
    if (accent == GOLD) {
      // The shape also distinguishes praise from a caution in bright rooms.
      shape.rewind()
      shape.glint(19f, 93.5f, 6f)
      shape.glint(W - 19f, 93.5f, 6f)
      c.drawPath(shape, ink)
    } else {
      c.drawRoundRect(14f, 86f, 19f, 101f, 2.5f, 2.5f, ink)
      c.drawRoundRect(W - 19f, 86f, W - 14f, 101f, 2.5f, 2.5f, ink)
    }
    ink.letterSpacing = .05f
    fitted(c, word.uppercase(), W / 2f, 98.6f, 14.5f, accent, bold, W - 54f, Paint.Align.CENTER)
    ink.letterSpacing = 0f
    return true
  }

  /** The notes of a run as a row of dots under the text column, clear of the badge and footer bar. */
  private fun trail(c: Canvas, step: Int, steps: Int) {
    ink.style = Paint.Style.FILL
    for (i in 0 until steps) {
      val completed = i < step || (stepComplete && i == step)
      val current = !stepComplete && i == step
      if (current) {
        ink.color = ColorUtils.setAlphaComponent(SKY, 90)
        c.drawCircle(TEXT_X + 3f + i * 11f, 86.5f, 5.2f, ink)
      }
      ink.color = if (completed) MINT else if (i == step) Color.WHITE else ColorUtils.setAlphaComponent(Color.WHITE, 60)
      c.drawCircle(TEXT_X + 3f + i * 11f, 86.5f, if (current) 3.1f else 2.5f, ink)
    }
  }

  /** Quick right answers in a row, as a luminous gauge that fills up the right-hand edge and turns gold when full. */
  private fun gauge(c: Canvas) {
    ink.style = Paint.Style.FILL
    val full = momentum >= momentumOf
    for (i in 0 until momentumOf) {
      val bottom = 82f - i * 6f
      val lit = i < momentum
      val tone = if (full) GOLD else MINT
      if (lit) {
        ink.color = ColorUtils.setAlphaComponent(tone, 68)
        c.drawRoundRect(W - 15f, bottom - 5.2f, W - 6f, bottom + 1f, 2.4f, 2.4f, ink)
      }
      ink.color = if (!lit) ColorUtils.setAlphaComponent(Color.WHITE, 38) else tone
      c.drawRoundRect(W - 13.5f, bottom - 4.2f, W - 7.5f, bottom, 1.6f, 1.6f, ink)
    }
  }

  /** Along the bottom: how far through the round (or sprint countdown), and the last time. */
  private fun footer(c: Canvas) {
    val time = last
    var right = W - 16f
    if (time != null) {
      text(c, time, right, 99.5f, 13.5f, lastColor, bold, Paint.Align.RIGHT)
      ink.textSize = 13.5f
      right -= ink.measureText(time) + 9f
    }
    if (sprintTotal > 0) {
      val timerColor = if (sprintLeft <= 10) AMBER else SKY
      val timerLabel = "${sprintLeft}s"
      text(c, timerLabel, 16f, 99.5f, 13.5f, timerColor, bold, Paint.Align.LEFT)
      ink.textSize = 13.5f
      val barLeft = 16f + ink.measureText(timerLabel) + 8f
      if (right > barLeft + 8f) {
        ink.color = ColorUtils.setAlphaComponent(Color.WHITE, 40)
        c.drawRoundRect(barLeft, 93f, right, 97f, 2f, 2f, ink)
        val fraction = sprintLeft.coerceIn(0, sprintTotal) / sprintTotal.toFloat()
        val reached = barLeft + (right - barLeft) * fraction
        if (reached > barLeft + 2f) {
          ink.color = timerColor
          c.drawRoundRect(barLeft, 93f, reached, 97f, 2f, 2f, ink)
          ink.color = Color.WHITE
          c.drawCircle(reached, 95f, 2.5f, ink)
        }
      }
      return
    }
    if (of <= 0) return
    ink.color = ColorUtils.setAlphaComponent(Color.WHITE, 40)
    c.drawRoundRect(16f, 93f, right, 97f, 2f, 2f, ink)
    val reached = 16f + (right - 16f) * (done.coerceIn(0, of) / of.toFloat())
    if (reached > 18f) {
      ink.color = MINT
      c.drawRoundRect(16f, 93f, reached, 97f, 2f, 2f, ink)
      ink.color = Color.WHITE
      c.drawCircle(reached, 95f, 2.5f, ink)
    }
  }

  /** A small hand seen from above, fingers up, with the finger(s) to use lit and ringed at the tip (and an optional held anchor pinned). Stands on [base]. */
  private fun hand(c: Canvas, cx: Float, base: Float, s: Float, right: Boolean, finger: Int, accent: Int,
    holdFinger: Int = 0, holdColor: Int = AMBER, secondFinger: Int = 0) {
    c.withSave {
      translate(cx, base)
      scale(if (right) s else -s, s)
      val dim = ColorUtils.blendARGB(CARD, accent, .42f)
      ink.style = Paint.Style.FILL
      ink.color = dim
      drawPath(palm, ink)
      // The thumb angles out, making the two hands distinguishable by shape as well as colour.
      // Paint the target(s) last so the index finger never covers the tilted thumb.
      fun drawDigit(f: Int) = withSave {
        val active = f == finger || (secondFinger in 1..5 && f == secondFinger)
        val held = f == holdFinger && !active
        val x = FINGER_DX[f - 1]
        val top = -30f - FINGER_UP[f - 1]
        if (f == 1) rotate(-41f, x, -25f)
        if (active) {
          ink.color = ColorUtils.setAlphaComponent(accent, 78)
          drawCircle(x, top + 10f, 18f, ink)
          ink.style = Paint.Style.STROKE
          ink.strokeWidth = 2.8f
          ink.color = accent
          drawArc(x - 16f, top - 6f, x + 16f, top + 26f, 205f, 130f, false, ink)
          ink.style = Paint.Style.FILL
        }
        box.set(x - 10f, top, x + 10f, if (f == 1) -15f else -25f)
        ink.color = if (active) accent else if (held) holdColor else dim
        drawRoundRect(box, 10f, 10f, ink)
        if (active) {
          ink.color = CARD
          drawCircle(x, top + 10f, 5.8f, ink)
          ink.color = Color.WHITE
          drawCircle(x, top + 10f, 3.6f, ink)
        } else if (held) {
          ink.color = CARD
          drawRect(x - 5.5f, top + 8f, x + 5.5f, top + 13f, ink)
        }
      }
      for (f in 1..5) if (f != finger && f != secondFinger && f != holdFinger) drawDigit(f)
      if (holdFinger in 1..5 && holdFinger != finger && holdFinger != secondFinger) drawDigit(holdFinger)
      if (secondFinger in 1..5 && secondFinger != finger) drawDigit(secondFinger)
      if (finger in 1..5) drawDigit(finger)
    }
  }

  private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, face: Typeface, align: Paint.Align, middle: Boolean = false) {
    ink.style = Paint.Style.FILL
    ink.typeface = face
    ink.textSize = size
    ink.textAlign = align
    ink.color = color
    c.drawText(value, x, if (middle) y - (ink.ascent() + ink.descent()) / 2f else y, ink)
    ink.textAlign = Paint.Align.LEFT
  }

  /** One line, made smaller if it would run past [room]. */
  private fun fitted(
    c: Canvas, value: String, x: Float, baseline: Float, size: Float, color: Int, face: Typeface, room: Float,
    align: Paint.Align = Paint.Align.LEFT,
  ) {
    ink.typeface = face
    ink.textSize = size
    val wide = ink.measureText(value)
    text(c, value, x, baseline, if (wide > room && wide > 0f) size * room / wide else size, color, face, align)
  }

  /** Up to two lines: as written where the text has a line break, else broken at the space that leaves them most even. */
  private fun wrapped(value: String, size: Float, face: Typeface, room: Float): List<String> {
    if ('\n' in value) return value.split('\n').take(2)
    ink.typeface = face
    ink.textSize = size
    if (ink.measureText(value) <= room) return listOf(value)
    var best: List<String>? = null
    var bestWidth = Float.MAX_VALUE
    var at = value.indexOf(' ')
    while (at > 0) {
      val first = value.substring(0, at)
      val second = value.substring(at + 1)
      val widest = maxOf(ink.measureText(first), ink.measureText(second))
      if (widest < bestWidth) {
        bestWidth = widest
        best = listOf(first, second)
      }
      at = value.indexOf(' ', at + 1)
    }
    return best ?: listOf(value)
  }

  internal companion object {
    const val W = 300f
    /** How long the word about a wrong hand stays: long enough to be read in a glance away from the next prompt. */
    const val CAUTION_MS = 2200L
    const val H = 108f
    /** How far the corners are rounded, which the panel the card is on is told as well. */
    const val ROUND = 20f
    private const val BADGE_X = 52f
    private const val BADGE_Y = 47f
    private const val BADGE_R = 35f
    private const val TEXT_X = 101f
    private val FINGER_UP = floatArrayOf(33f, 50f, 60f, 53f, 36f)
    private val FINGER_DX = floatArrayOf(-32f, -26f, -2f, 22f, 47f)

    val CARD = SongLandscape.INK
    val TEXT = Color.rgb(205, 218, 228)
    val SKY = Color.rgb(120, 200, 255)
    val ROSE = Color.rgb(255, 150, 200)
    val IVORY = Color.rgb(240, 236, 220)
    val MINT = Color.rgb(77, 255, 153)
    val CORAL = Color.rgb(255, 92, 72)
    val AMBER = Color.rgb(255, 176, 48)
    val GOLD = Color.rgb(255, 200, 66)
  }
}
