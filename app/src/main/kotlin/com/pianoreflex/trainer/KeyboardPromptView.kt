package com.pianoreflex.trainer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
  /** In a [run]: how many of its keys have been played. */
  val step: Int = 0,
  val run: RunJudge.Way? = null,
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
  /** Staff notes (Stages 1–2): show tiny gold C/G (or C/F) anchor tags beside the clef until Stage 3. */
  val staffAnchorLabels: Boolean = false,
  /** In a run: whether it goes back to its first key after a slip. */
  val back: Boolean = false,
  /** In a run: how long to take from one key to the next, in ms, or 0 to show nothing of it. */
  val pace: Int = 0,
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
 * glass and only light can be added: a dark card, luminous outlines, white lettering. What is asked for
 * takes up half of it: a letter on a coin, or a staff as large as the card is high. Everything is
 * laid out on a 300 by 108 grid and scaled to the panel, so sizes here are fractions of the card.
 *
 * The right hand is always sky blue and the left rose, as on the phone, so the hand can be read
 * from the colour alone before any word.
 */
internal class KeyboardPromptView(context: Context) : View(context) {
  /** The device's white dot has no business on the card while the hands are on the keys under it. */
  override fun onResolvePointerIcon(event: android.view.MotionEvent, pointerIndex: Int): android.view.PointerIcon? =
    PointerWatch.iconWhilePlaying(context, "the card at the keys") ?: super.onResolvePointerIcon(event, pointerIndex)

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val box = RectF()
  private val shape = Path()
  /** The inside of the border. */
  private val card = Path().apply { addRoundRect(4f, 4f, W - 4f, H - 4f, ROUND - 2f, ROUND - 2f, Path.Direction.CW) }
  private val palm = Path().apply {
    moveTo(-36f, -37f)
    lineTo(57f, -37f)
    quadTo(57f, 0f, 36f, 0f)
    lineTo(5f, 0f)
    quadTo(-16f, 0f, -41f, -27f)
    close()
  }
  private val bold = Look.bold(context)
  private val semibold = Look.semibold(context)
  private val medium = Look.medium(context)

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

  // Movement: what is to be played springs up when it changes, and a ring of light leaves it; the border flashes with a result, a miss shakes.
  private var landed = 1f
  private var arrived = 1f
  private var flash = 0f
  private var flashColor = MINT
  private var shaken = 0f
  private var held = 0f
  private var lander: ValueAnimator? = null
  private var arriver: ValueAnimator? = null
  private var flasher: ValueAnimator? = null
  private var shaker: ValueAnimator? = null
  private var holder: ValueAnimator? = null
  /** The light that goes along a run once to show its pace: which key it is at, or -1 while there is none. */
  private var ahead = -1f
  private var leader: ValueAnimator? = null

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
    if (moved && value.run != null && value.pace > 0 && value.step == 0 && !value.back) lead(value.run, value.pace) else if (moved || value.back) alone()
    val holdPart = if (value.holdNote.isNotEmpty()) {
      context.getString(if (value.holding) R.string.hold_cue_holding else R.string.hold_cue_press, value.holdNote, value.holdFinger)
    } else ""
    contentDescription = listOf(value.hand, holdPart, if (value.staff >= 0) context.getString(R.string.guide_card_staff) else value.note, value.detail)
      .filter { it.isNotEmpty() }.joinToString(", ")
    // The keys of a run follow so close on one another that the next finger only bobs. A new prompt has to be noticed by someone looking at the keys.
    if (moved && (value.step > 0 || value.back)) land(.8f)
    else if (moved) {
      land(.5f)
      arriver = run(arriver, ARRIVE_MS, null) { arrived = it }
    }
    invalidate()
  }

  fun display(value: KeyboardNotice) {
    if (notice == value) return
    val retried = value.tone == KeyboardNotice.Tone.WARN
    notice = value
    prompt = null
    stepComplete = false
    alone()
    cheer = null
    cheerUntil = 0L
    removeCallbacks(cheerOver)
    contentDescription = listOf(value.title, value.detail.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString(". ")
    land(.8f)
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

  /** Shows once how fast a run is to go, before it is begun. */
  private fun lead(run: RunJudge.Way, pace: Int) {
    alone()
    // It would only sit at the end of its way with system animations off.
    if (!ValueAnimator.areAnimatorsEnabled()) return
    val whole = LEAD_AFTER_MS + pace * (run.keys - 1) + LEAD_STAY_MS
    leader = run(null, whole, null) {
      val keys = (it * whole - LEAD_AFTER_MS) / pace
      ahead = if (it == 1f || keys < 0f) -1f else keys.coerceAtMost(run.keys - 1f)
    }
  }

  /** The player goes at their own pace. */
  private fun alone() {
    leader?.cancel()
    leader = null
    ahead = -1f
  }

  private fun land(from: Float) {
    lander = run(lander, 240, OvershootInterpolator(2.4f)) { landed = from + (1f - from) * it }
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
    for (a in listOf(lander, arriver, flasher, shaker, holder, leader)) a?.cancel()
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
      if (cue != null && arrived < 1f) ripple(this, if (cue.staff >= 0) STAFF_X else COIN_X, accent)
      withSave {
        translate(shaken, 0f)
        if (cue != null) prompt(this, cue, accent) else notice(this, note!!, accent)
      }
      if (hintOffered) corner(this, accent)
      // While it lasts, a caution or cheer banner takes the place of the progress bar and last time, only during prompts.
      if (cue != null && !cautionBand(this) && !cheerBand(this) && !paceBand(this, cue)) {
        footer(this)
      }
      if (cue != null && momentumOf > 0) gauge(this)
    }
  }

  private fun frame(c: Canvas, edge: Int) {
    ink.style = Paint.Style.FILL
    // The middle stays dark, for the words. What happens travels around the bright rim.
    ink.color = CARD
    c.drawRoundRect(1.5f, 1.5f, W - 1.5f, H - 1.5f, ROUND, ROUND, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 3.2f + 3.2f * flash + if (pointedAt) 2f else 0f
    ink.color = edge
    c.drawRoundRect(3f, 3f, W - 3f, H - 3f, ROUND - 1.5f, ROUND - 1.5f, ink)
    ink.style = Paint.Style.FILL
  }

  /** The ring of light a new note sends over the card, under the words. It is caught from the corner of an eye, which a letter that has changed is not. */
  private fun ripple(c: Canvas, x: Float, accent: Int) {
    c.withSave {
      clipPath(card)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 2f + 9f * (1f - arrived)
      ink.color = ColorUtils.blendARGB(Color.WHITE, accent, (arrived * 2f).coerceAtMost(1f))
      drawCircle(x, COIN_Y, COIN_R + (W - x) * (1f - (1f - arrived) * (1f - arrived)), ink)
      ink.style = Paint.Style.FILL
    }
  }

  /** What is to be read first: a bright rim round a quiet middle or, for something to press, [solid] light. */
  private fun coin(c: Canvas, accent: Int, solid: Boolean = false, large: Float = landed, inside: Canvas.() -> Unit) {
    c.withScale(large, large, COIN_X, COIN_Y) {
      ink.style = Paint.Style.FILL
      ink.color = if (solid) accent else ColorUtils.blendARGB(CARD, accent, .14f)
      drawCircle(COIN_X, COIN_Y, COIN_R, ink)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 4.4f
      ink.color = accent
      drawCircle(COIN_X, COIN_Y, COIN_R, ink)
      if (held > 0f) {
        ink.strokeWidth = 5f
        ink.color = MINT
        ink.strokeCap = Paint.Cap.ROUND
        box.set(COIN_X - COIN_R, COIN_Y - COIN_R, COIN_X + COIN_R, COIN_Y + COIN_R)
        drawArc(box, -90f, 360f * held, false, ink)
        ink.strokeCap = Paint.Cap.BUTT
      }
      ink.style = Paint.Style.FILL
      inside()
    }
  }

  /** The staff as it is on paper, and the note to play on it in the colour of its hand. Its lines stay put: only the note lands. */
  private fun staff(c: Canvas, cue: KeyboardPrompt, accent: Int) {
    val notes = if (cue.staffSecond >= 0) intArrayOf(cue.staff, cue.staffSecond) else intArrayOf(cue.staff)
    // A bass note under the staff needs room for its ledger lines: the staff moves up to give it.
    val lift = if (cue.staffBass && cue.staff < Staff.BASS_LOW) STAFF_GAP * .9f else 0f
    Staff.draw(c, if (cue.staffBass) Staff.Clef.BASS else Staff.Clef.TREBLE, notes, STAFF_X, COIN_Y - lift, STAFF_GAP, STAFF_WIDTH,
      Color.WHITE, accent, cue.staffLandmarks, Staff.LANDMARK_COLOR_XR, landed, cue.staffAnchorLabels)
  }

  private fun letter(c: Canvas, note: String) {
    if (note.length == 2 && (note[1] == '\u266F' || note[1] == '\u266D')) {
      val name = note.substring(0, 1)
      val sign = note.substring(1)
      ink.typeface = bold
      ink.textSize = 52f
      val wide = ink.measureText(name)
      ink.textSize = 38f
      val more = ink.measureText(sign)
      val left = COIN_X - (wide + more - 3f) / 2f
      text(c, name, left + wide / 2f, COIN_Y + 1f, 52f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
      text(c, sign, left + wide + more / 2f - 3f, COIN_Y - 6f, 38f, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
      return
    }
    val most = COIN_R * 1.45f
    val size = if (note.length > 1) 42f else 62f
    ink.typeface = bold
    ink.textSize = size
    val wide = ink.measureText(note)
    text(c, note, COIN_X, COIN_Y, if (wide > most) size * most / wide else size, Color.WHITE, bold, Paint.Align.CENTER, middle = true)
  }

  private fun prompt(c: Canvas, cue: KeyboardPrompt, accent: Int) {
    val onStaff = cue.staff >= 0
    // In a run the letter is where it begins, and stays.
    if (onStaff) staff(c, cue, accent) else coin(c, accent, large = if (cue.step > 0) 1f else landed) { letter(this, cue.note) }
    val right = cue.side == KeyboardPrompt.RIGHT
    val from = if (onStaff) STAFF_X + STAFF_WIDTH / 2f + 14f else TEXT_X
    // The hint's ring is in the corner, and the hand's name stops short of it.
    val room = W - (if (hintOffered) 38f else 20f) - from
    ink.letterSpacing = .05f
    if (cue.run != null) {
      fitted(c, cue.hand.uppercase(), from, 29f, if (cue.back) 21f else 17f, if (cue.back) Color.WHITE else accent, if (cue.back) bold else semibold, room)
      ink.letterSpacing = 0f
      way(c, cue, cue.run, accent)
    } else if (cue.holdNote.isNotEmpty()) {
      fitted(c, cue.hand.uppercase(), from, 28f, 16f, accent, semibold, room)
      ink.letterSpacing = 0f
      held(c, cue, accent)
    } else if (onStaff) {
      // Beside a staff there is room for a hand, and over it for its name.
      fitted(c, cue.hand.uppercase(), from, 25f, 15f, accent, semibold, room)
      ink.letterSpacing = 0f
      val middle = (from + W - 20f) / 2f
      when {
        cue.finger > 0 && cue.secondFinger > 0 -> {
          text(c, cue.secondFinger.toString(), from + 9f, 55f, 25f, Color.WHITE, bold, Paint.Align.CENTER)
          text(c, cue.finger.toString(), from + 9f, 80f, 25f, Color.WHITE, bold, Paint.Align.CENTER)
          hand(c, middle + 12f, 80f, .42f, right, cue.finger, accent, secondFinger = cue.secondFinger)
        }
        cue.finger > 0 -> {
          text(c, cue.finger.toString(), from, 76f, 42f, Color.WHITE, bold, Paint.Align.LEFT)
          hand(c, middle + 15f, 80f, .42f, right, cue.finger, accent)
        }
        cue.detail.isNotEmpty() -> {
          fitted(c, cue.detail, from, 43f, 13.5f, GOLD, semibold, room)
          hand(c, middle, 84f, .36f, right, 0, accent)
        }
        else -> hand(c, middle, 81f, .50f, right, 0, accent)
      }
    } else if (cue.finger > 0 && cue.secondFinger > 0) {
      fitted(c, cue.hand.uppercase(), from, 32f, 18f, accent, semibold, room)
      ink.letterSpacing = 0f
      text(c, cue.secondFinger.toString(), from + 12f, 57f, 26f, Color.WHITE, bold, Paint.Align.CENTER)
      text(c, cue.finger.toString(), from + 12f, 82f, 26f, Color.WHITE, bold, Paint.Align.CENTER)
      fitted(c, cue.fingerName, from + 32f, 70f, 16f, TEXT, medium, 60f)
      hand(c, HAND_X, 80f, .52f, right, cue.finger, accent, secondFinger = cue.secondFinger)
    } else if (cue.finger > 0) {
      fitted(c, cue.hand.uppercase(), from, 32f, 18f, accent, semibold, room)
      ink.letterSpacing = 0f
      val after = from + number(c, cue.finger, from, 79f, 50f) + 8f
      if (cue.side == KeyboardPrompt.BOTH) {
        fitted(c, cue.fingerName, after, 78f, 21f, TEXT, medium, 190f - after)
        hand(c, 214f, 80f, .32f, false, cue.finger, ROSE)
        hand(c, 256f, 80f, .32f, true, cue.finger, SKY)
      } else {
        fitted(c, cue.fingerName, after, 78f, 21f, TEXT, medium, 203f - after)
        hand(c, HAND_X, 80f, .52f, right, cue.finger, accent)
      }
    } else if (cue.detail.isNotEmpty()) {
      fitted(c, cue.hand.uppercase(), from, 38f, 19f, accent, semibold, room)
      ink.letterSpacing = 0f
      fitted(c, cue.detail, from, 70f, 24f, AMBER, semibold, W - 26f - from)
    } else {
      // Nothing but a letter and a hand: the hand is as large as the letter, in words and as itself.
      val words = cue.hand.uppercase().split(' ', limit = 2)
      words.forEachIndexed { i, word -> fitted(c, word, from, (if (words.size > 1) 45f else 59f) + i * 29f, 28f, accent, bold, 92f) }
      ink.letterSpacing = 0f
      if (cue.side == KeyboardPrompt.BOTH) {
        hand(c, 214f, 78f, .32f, false, 0, ROSE)
        hand(c, 256f, 78f, .32f, true, 0, SKY)
      } else hand(c, HAND_X, 79f, .52f, right, 0, accent)
    }
  }

  /** A finger's number, large; how wide it came out. */
  private fun number(c: Canvas, finger: Int, x: Float, baseline: Float, size: Float): Float {
    text(c, finger.toString(), x, baseline, size, Color.WHITE, bold, Paint.Align.LEFT)
    return ink.measureText(finger.toString())
  }

  /** Hold & play: the finger to play with, and under it the key that is kept down meanwhile. */
  private fun held(c: Canvas, cue: KeyboardPrompt, accent: Int) {
    val tone = if (cue.holding) MINT else AMBER
    if (cue.finger > 0) {
      val after = TEXT_X + number(c, cue.finger, TEXT_X, 58f, 36f) + 7f
      fitted(c, cue.fingerName, after, 56f, 18f, TEXT, medium, 214f - after)
      hand(c, 246f, 60f, .36f, cue.side == KeyboardPrompt.RIGHT, cue.finger, accent, cue.holdFinger, tone)
    }
    box.set(TEXT_X, 65f, 278f, 84f)
    ink.style = Paint.Style.FILL
    ink.color = if (cue.holding) tone else ColorUtils.blendARGB(CARD, tone, .16f)
    c.drawRoundRect(box, 9.5f, 9.5f, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 1.8f
    ink.color = tone
    c.drawRoundRect(box, 9.5f, 9.5f, ink)
    ink.style = if (cue.holding) Paint.Style.FILL else Paint.Style.STROKE
    ink.strokeWidth = 2f
    val words = if (cue.holding) Look.INK else Color.WHITE
    if (cue.holding) ink.color = Look.INK
    c.drawCircle(TEXT_X + 12f, 74.5f, 4f, ink)
    ink.style = Paint.Style.FILL
    val text = context.getString(if (cue.holding) R.string.guide_holding_cue else R.string.guide_hold_cue, cue.holdNote, cue.holdFinger)
    fitted(c, text, TEXT_X + 21f, 78.9f, 12.6f, words, bold, 278f - TEXT_X - 28f)
  }

  private fun notice(c: Canvas, note: KeyboardNotice, accent: Int) {
    val solid = note.badge == KeyboardNotice.Badge.PLAY || note.badge == KeyboardNotice.Badge.DONE
    coin(c, accent, solid) {
      when (note.badge) {
        KeyboardNotice.Badge.ONE -> letter(this, "1")
        KeyboardNotice.Badge.TWO -> letter(this, "2")
        KeyboardNotice.Badge.THREE -> letter(this, "3")
        KeyboardNotice.Badge.RETRY -> letter(this, "!")
        KeyboardNotice.Badge.PLAY -> {
          shape.rewind()
          shape.moveTo(COIN_X - 11f, COIN_Y - 18f)
          shape.lineTo(COIN_X + 20f, COIN_Y)
          shape.lineTo(COIN_X - 11f, COIN_Y + 18f)
          shape.close()
          // Corners as round as the lettering's.
          ink.color = Look.INK
          ink.strokeWidth = 5f
          ink.strokeJoin = Paint.Join.ROUND
          ink.style = Paint.Style.FILL_AND_STROKE
          drawPath(shape, ink)
          ink.style = Paint.Style.FILL
        }
        KeyboardNotice.Badge.DONE -> {
          ink.style = Paint.Style.STROKE
          ink.strokeWidth = 7.5f
          ink.strokeCap = Paint.Cap.ROUND
          ink.strokeJoin = Paint.Join.ROUND
          ink.color = Look.INK
          shape.rewind()
          shape.moveTo(COIN_X - 16f, COIN_Y + 1f)
          shape.lineTo(COIN_X - 5f, COIN_Y + 12f)
          shape.lineTo(COIN_X + 17f, COIN_Y - 12f)
          drawPath(shape, ink)
          ink.style = Paint.Style.FILL
          ink.strokeCap = Paint.Cap.BUTT
        }
      }
    }
    val room = W - TEXT_X - 16f
    if (note.detail.isEmpty()) {
      fitted(c, note.title, TEXT_X, 62f, 26f, Color.WHITE, semibold, room)
      return
    }
    val lines = wrapped(note.detail, 16.5f, medium, room)
    fitted(c, note.title, TEXT_X, if (lines.size > 1) 38f else 46f, 25f, Color.WHITE, semibold, room)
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
  private fun paceBand(c: Canvas, cue: KeyboardPrompt): Boolean {
    if (cue.run == null || cue.step != 0 || cue.back || ahead < 0f) return false
    val text = context.getString(if (cue.run == RunJudge.Way.TURN) R.string.card_run_turn_cue else R.string.card_run_pace_cue)
    return messageBand(c, text, SKY)
  }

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
    } else if (accent == SKY) {
      c.drawCircle(17f, 94f, 4f, ink)
      c.drawCircle(W - 17f, 94f, 4f, ink)
    } else {
      c.drawRoundRect(14f, 86f, 19f, 101f, 2.5f, 2.5f, ink)
      c.drawRoundRect(W - 19f, 86f, W - 14f, 101f, 2.5f, 2.5f, ink)
    }
    ink.letterSpacing = .05f
    fitted(c, word.uppercase(), W / 2f, 99.4f, 15f, accent, bold, W - 54f, Paint.Align.CENTER)
    ink.letterSpacing = 0f
    return true
  }

  /** A run as the way its fingers go, up and back for the right hand and down and back for the left. The next one is lit. */
  private fun way(c: Canvas, cue: KeyboardPrompt, run: RunJudge.Way, accent: Int) {
    // Fewer keys are larger, and take up as much of the card.
    val large = if (run == RunJudge.Way.WHOLE) 1f else TURN_LARGE
    val rise = (if (cue.side == KeyboardPrompt.LEFT) WAY_RISE else -WAY_RISE) * large
    val along = WAY_STEP * large
    val from = WAY_X + (WAY_STEP * (RunJudge.Way.WHOLE.keys - 1) - along * (run.keys - 1)) / 2f
    fun x(i: Int) = from + i * along
    fun y(i: Int) = WAY_Y + (run.offset[i] - run.reach / 2f) * rise
    for (i in 0 until run.keys) {
      val next = i == cue.step && !stepComplete
      if (next) c.withScale(landed, landed, x(i), y(i)) {
        ink.style = Paint.Style.FILL
        ink.color = accent
        drawCircle(x(i), y(i), 12f * large, ink)
      }
      val color = if (next) Look.INK else if (i <= cue.step && (i < cue.step || stepComplete)) MINT else TEXT
      text(c, run.finger[i].toString(), x(i), y(i), (if (next) 20f else 18f) * large, color, bold, Paint.Align.CENTER, middle = true)
    }
    if (ahead < 0f || cue.step > 0) return
    // It rests on a finger for as long as its key would sound, and is quick to the next.
    val i = ahead.toInt()
    val on = ((ahead - i - LEAD_RESTS) / (1f - LEAD_RESTS)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    val to = minOf(i + 1, run.keys - 1)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2.6f
    ink.color = Color.WHITE
    c.drawCircle(x(i) + (x(to) - x(i)) * on, y(i) + (y(to) - y(i)) * on, (11f + 3f * (1f - (ahead - i) * 4f).coerceAtLeast(0f)) * large, ink)
    ink.style = Paint.Style.FILL
  }

  /** Quick right answers in a row, as a bar that rises up the right-hand edge and turns gold at the top. */
  private fun gauge(c: Canvas) {
    val x = W - 12.5f
    val top = 42f
    val foot = 81f
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeWidth = 4.5f
    ink.color = TRACK
    c.drawLine(x, foot, x, top, ink)
    if (momentum > 0) {
      ink.color = if (momentum >= momentumOf) GOLD else MINT
      c.drawLine(x, foot, x, foot + (top - foot) * (momentum / momentumOf.toFloat()).coerceAtMost(1f), ink)
    }
    ink.strokeCap = Paint.Cap.BUTT
    ink.style = Paint.Style.FILL
  }

  /** Along the bottom: how far through the round, or how much of its time is left, and the last answer's time. */
  private fun footer(c: Canvas) {
    var left = 18f
    var right = W - 18f
    last?.let {
      text(c, it, right, 100f, 14f, lastColor, semibold, Paint.Align.RIGHT)
      right -= ink.measureText(it) + 10f
    }
    var tone = MINT
    val reached = if (sprintTotal > 0) {
      tone = if (sprintLeft <= 10) AMBER else SKY
      val clock = "${sprintLeft}s"
      text(c, clock, left, 100f, 14f, tone, semibold, Paint.Align.LEFT)
      left += ink.measureText(clock) + 9f
      sprintLeft.coerceIn(0, sprintTotal) / sprintTotal.toFloat()
    } else if (of > 0) done.coerceIn(0, of) / of.toFloat() else return
    if (right < left + 10f) return
    ink.style = Paint.Style.STROKE
    ink.strokeCap = Paint.Cap.ROUND
    ink.strokeWidth = 5f
    ink.color = TRACK
    c.drawLine(left + 2.5f, 95f, right - 2.5f, 95f, ink)
    if (reached > 0f) {
      ink.color = tone
      c.drawLine(left + 2.5f, 95f, left + 2.5f + (right - left - 5f) * reached, 95f, ink)
    }
    ink.strokeCap = Paint.Cap.BUTT
    ink.style = Paint.Style.FILL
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
    /** How long the light of a new prompt takes to cross the card. */
    private const val ARRIVE_MS = 460L
    const val H = 108f
    /** How far the corners are rounded, which the panel the card is on is told as well. */
    const val ROUND = 20f
    private const val COIN_X = 55f
    private const val COIN_Y = 48f
    private const val COIN_R = 36f
    private const val TEXT_X = 105f
    /** The middle of a hand that has the right of the card to itself. */
    private const val HAND_X = 240f
    /** The way of a run: where its first finger stands, the middle of its height, and how far along and up the next is. */
    private const val WAY_X = 116f
    private const val WAY_Y = 58.5f
    private const val WAY_STEP = 19.7f
    private const val WAY_RISE = 7.2f
    private const val TURN_LARGE = 1.4f
    /** The light that shows the pace: how long after the prompt it sets out and stays at the end, and how much of the time between two keys it rests on the first. */
    private const val LEAD_AFTER_MS = 500L
    private const val LEAD_STAY_MS = 260L
    private const val LEAD_RESTS = .5f
    /** The staff: its middle, how long its lines are, and how far apart. */
    private const val STAFF_X = 94f
    private const val STAFF_WIDTH = 156f
    private const val STAFF_GAP = 10.2f
    private val FINGER_UP = floatArrayOf(33f, 50f, 60f, 53f, 36f)
    private val FINGER_DX = floatArrayOf(-32f, -26f, -2f, 22f, 47f)

    const val CARD = Look.FIELD
    val TEXT = Look.SOFT
    /** What a bar runs along. */
    private val TRACK = Color.argb(64, 255, 255, 255)
    val SKY = Color.rgb(120, 200, 255)
    val ROSE = Color.rgb(255, 150, 200)
    val IVORY = Color.rgb(240, 236, 220)
    val MINT = Color.rgb(77, 255, 153)
    val CORAL = Color.rgb(255, 92, 72)
    val AMBER = Color.rgb(255, 176, 48)
    val GOLD = Color.rgb(255, 200, 66)
  }
}
