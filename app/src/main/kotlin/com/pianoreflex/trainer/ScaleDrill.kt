package com.pianoreflex.trainer

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * One run of the scale at a time: it waits for each key in order, or with the hands together for
 * both keys of each step, ends at once on a wrong key, and when all fifteen steps are played hands
 * back the run to be measured. A click is optional, one note a beat. All times are on the
 * [SystemClock.elapsedRealtime] clock.
 */
class ScaleDrill(private val view: ScaleView, private val host: Host) {
  interface Host {
    fun scaleClick()
    /** A right key was played: have its finger looked at, and set [Scale.Press.finger] if it is seen. */
    fun scaleFinger(press: Scale.Press, right: Boolean, finger: Int)
    /** Whether fingers are being looked at, so the result waits a moment for the last one. */
    fun scaleFingersChecked(): Boolean
    /** All fifteen keys were played by one hand. [streak] counts the runs in a row that met the mark, this one included. */
    fun scaleDone(run: Scale.Run, streak: Int)
    /** All fifteen steps were played with the hands together. */
    fun scaleTogetherDone(run: Scale.Together, streak: Int)
    /** The run ended at [step] on the key [played]. */
    fun scaleWrongKey(step: Int, played: Int)
  }

  /** Whoever else shows a run of one hand while it is played, besides the card it has in the app's own window. */
  internal interface Watcher {
    /** The key of a [step] was played. */
    fun played(step: Int, press: Scale.Press)
    /** The run ended with another key than that of the [step], and [Host.scaleWrongKey] has been told. */
    fun slipped(step: Int, press: Scale.Press)
    /** It has been played to the end, and [Host.scaleDone] has been told. */
    fun over(run: Scale.Run, streak: Int)
  }
  internal var watcher: Watcher? = null

  var pattern = Scale.Pattern.RIGHT
    private set
  /** How loud the run is asked to be. The hands together are always asked for an even run. */
  var shape = Scale.Shape.EVEN
    private set
  /** Beats a minute of the click, or 0 for no click. */
  var bpm = 0
    private set
  /** True from the start until the run has been handed back or ended. */
  var running = false
    private set
  var position = 0
    private set
  /** Runs in a row that met the mark in this pattern. */
  var streak = 0
    private set

  private val handler = Handler(Looper.getMainLooper())
  private val token = Any()
  private val presses = ArrayList<Scale.Press>()
  private val steps = ArrayList<Scale.Both>()
  private val down = HashMap<Int, Scale.Press>()
  private var leftKeys = Scale.keys(false)
  private var rightKeys = Scale.keys(true)
  /** With the hands together, the hand that has landed on this step and is waiting for the other. */
  private var leftDown: Scale.Press? = null
  private var rightDown: Scale.Press? = null
  private var closing = false

  init { view.show(pattern) }

  /** Chooses the pattern and the click. Ignored while a run is being played. */
  fun set(pattern: Scale.Pattern, bpm: Int, shape: Scale.Shape = this.shape) {
    if (running) return
    val asked = if (pattern.together) Scale.Shape.EVEN else shape
    if (pattern != this.pattern || asked != this.shape) streak = 0
    this.pattern = pattern
    this.shape = asked
    this.bpm = pattern.tempo(bpm)
    leftKeys = Scale.leftKeys(pattern)
    view.show(pattern)
  }

  fun begin() {
    if (running) return
    running = true
    closing = false
    position = 0
    presses.clear()
    steps.clear()
    down.clear()
    leftDown = null
    rightDown = null
    view.show(pattern)
    view.at(0)
    // Where the first key begins the run, that is the first beat.
    if (bpm > 0) after(if (watcher == null) LEAD_MS else Rhythm.beatMs(bpm).toLong()) { tick() }
  }

  private fun after(ms: Long, what: () -> Unit) {
    handler.postAtTime(what, token, SystemClock.uptimeMillis() + ms)
  }

  private fun tick() {
    if (!running || closing) return
    host.scaleClick()
    after(Rhythm.beatMs(bpm).toLong()) { tick() }
  }

  /** Stops without measuring. */
  fun cancel() {
    handler.removeCallbacksAndMessages(token)
    if (!running) return
    running = false
    closing = false
    view.show(pattern)
  }

  /** @return true when the press was the scale's, so nothing else should answer it. */
  fun noteOn(midi: Int, velocity: Int, at: Long): Boolean {
    if (!running) return false
    if (closing) {
      // Whoever goes on at once with the next run need not wait for the last of this one.
      if (watcher == null || midi != presses.firstOrNull()?.midi || at - presses.last().on < RELEASE_WAIT_MS) return true
      conclude()
      return false
    }
    val press = Scale.Press(at, midi, velocity)
    if (pattern.together) {
      val l = leftKeys[position]
      val r = rightKeys[position]
      when {
        l == r && midi == l -> { leftDown = press; rightDown = press }
        midi == l && leftDown == null -> { leftDown = press; host.scaleFinger(press, false, Scale.leftFingers(pattern)[position]) }
        midi == r && rightDown == null -> { rightDown = press; host.scaleFinger(press, true, Scale.fingers(true)[position]) }
        else -> { wrong(press); return true }
      }
      down[midi] = press
      val left = leftDown
      val right = rightDown
      if (left == null || right == null) return true
      steps += Scale.Both(left, right)
      leftDown = null
      rightDown = null
    } else {
      val right = pattern == Scale.Pattern.RIGHT
      val keys = if (right) rightKeys else leftKeys
      // The first key once more, before anything has followed it, only begins the run anew.
      if (position == 1 && midi == keys[0]) {
        position = 0
        presses.clear()
      }
      if (midi != keys[position]) { wrong(press); return true }
      down[midi] = press
      presses += press
      host.scaleFinger(press, right, Scale.fingers(right)[position])
      watcher?.played(position, press)
    }
    view.mark(position, ScaleView.GOOD)
    position++
    if (position < Scale.NOTES) { view.at(position); return true }
    // The key before may still be coming up, and the glasses report a finger a little after the key.
    closing = true
    handler.removeCallbacksAndMessages(token)
    view.at(ScaleView.NONE)
    after(if (host.scaleFingersChecked()) FINGER_WAIT_MS else RELEASE_WAIT_MS) { conclude() }
    return true
  }

  private fun wrong(press: Scale.Press) {
    handler.removeCallbacksAndMessages(token)
    running = false
    streak = 0
    view.mark(position, ScaleView.OFF)
    view.at(ScaleView.NONE)
    view.setResultSummary(view.context.getString(R.string.scale_a11y_wrong_key, position, Scale.NOTES, position + 1))
    host.scaleWrongKey(position, press.midi)
    if (!pattern.together) watcher?.slipped(position, press)
  }

  fun noteOff(midi: Int, at: Long): Boolean {
    if (!running) return false
    down.remove(midi)?.off = at
    return true
  }

  /**
   * A key of the on-screen piano, which has one octave: [whiteStep] counts white keys up from its
   * lowest C. It stands for the playing hand's octave, and with the hands together it plays both
   * hands' keys of the step at once when it is the right hand's.
   */
  fun screenKey(whiteStep: Int, isDown: Boolean, at: Long): Int {
    val up = Scale.keys(true)[whiteStep % 7] - 60 + 12 * (whiteStep / 7)
    val pitch = (if (pattern == Scale.Pattern.LEFT) 48 else 60) + up
    if (!running) return pitch
    if (!isDown) { noteOff(pitch, at); return pitch }
    if (pattern.together && !closing && pitch == rightKeys[position] && leftKeys[position] != pitch) noteOn(leftKeys[position], 0, at)
    if (running) noteOn(pitch, 0, at)
    return pitch
  }

  private fun conclude() {
    handler.removeCallbacksAndMessages(token)
    running = false
    closing = false
    if (pattern.together) {
      val run = Scale.Together(pattern, steps.toList())
      val bad = if (run.wrongFingerStep >= 0) 1 else 0
      if (run.wrongFingerStep >= 0) view.mark(run.wrongFingerStep, ScaleView.OFF)
      view.setResultSummary(scaleSummary(Scale.NOTES - bad, bad))
      streak = if (run.lack == null) streak + 1 else 0
      host.scaleTogetherDone(run, streak)
      return
    }
    val run = Scale.Run(pattern == Scale.Pattern.RIGHT, presses.toList(), SystemClock.elapsedRealtime())
    val bad = if (run.wrongFingerStep >= 0) 1 else 0
    if (run.wrongFingerStep >= 0) view.mark(run.wrongFingerStep, ScaleView.OFF)
    view.setResultSummary(scaleSummary(Scale.NOTES - bad, bad))
    streak = if (run.lack(shape) == null) streak + 1 else 0
    host.scaleDone(run, streak)
    watcher?.over(run, streak)
  }

  private fun scaleSummary(good: Int, wrongFingers: Int): String {
    val ctx = view.context
    val base = ctx.getString(R.string.scale_a11y_summary, good, Scale.NOTES)
    return if (wrongFingers > 0) "$base, ${ctx.getString(R.string.scale_a11y_wrong_finger, wrongFingers)}" else base
  }

  companion object {
    const val LEAD_MS = 400L
    const val RELEASE_WAIT_MS = 300L
    const val FINGER_WAIT_MS = 900L
  }
}
