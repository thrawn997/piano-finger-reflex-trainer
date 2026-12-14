package com.pianoreflex.trainer

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * One run of the scale at a time: it waits for each key in order, ends at once on a wrong key, and
 * when all fifteen are played hands back the run to be measured. A click is optional, one note a
 * beat. All times are on the [SystemClock.elapsedRealtime] clock.
 */
class ScaleDrill(private val view: ScaleView, private val host: Host) {
  interface Host {
    fun scaleClick()
    /** A right key was played: have its finger looked at, and set [Scale.Press.finger] if it is seen. */
    fun scaleFinger(press: Scale.Press, step: Int)
    /** Whether fingers are being looked at, so the result waits a moment for the last one. */
    fun scaleFingersChecked(): Boolean
    /** All fifteen keys were played. [streak] counts the runs in a row that met the mark, this one included. */
    fun scaleDone(run: Scale.Run, streak: Int)
    /** The run ended at [step] on the key [played], after [presses] right ones. */
    fun scaleWrongKey(step: Int, played: Int, presses: List<Scale.Press>)
  }

  var right = true
    private set
  /** Beats a minute of the click, or 0 for no click. */
  var bpm = 0
    private set
  /** True from the start until the run has been handed back or ended. */
  var running = false
    private set
  var position = 0
    private set
  /** Runs in a row that met the mark with this hand. */
  var streak = 0
    private set

  private val handler = Handler(Looper.getMainLooper())
  private val token = Any()
  private val presses = ArrayList<Scale.Press>()
  private val down = HashMap<Int, Scale.Press>()
  private var keys = Scale.keys(true)
  private var closing = false

  init { view.show(right) }

  /** Chooses the hand and the click. Ignored while a run is being played. */
  fun set(right: Boolean, bpm: Int) {
    if (running) return
    if (right != this.right) streak = 0
    this.right = right
    this.bpm = if (bpm <= 0) 0 else bpm.coerceIn(Scale.MIN_BPM, Scale.MAX_BPM)
    keys = Scale.keys(right)
    view.show(right)
  }

  fun begin() {
    if (running) return
    running = true
    closing = false
    position = 0
    presses.clear()
    down.clear()
    view.show(right)
    view.at(0)
    if (bpm > 0) after(LEAD_MS) { tick() }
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
    view.show(right)
  }

  /** @return true when the press was the scale's, so nothing else should answer it. */
  fun noteOn(midi: Int, velocity: Int, at: Long): Boolean {
    if (!running) return false
    if (closing) return true
    if (midi != keys[position]) {
      handler.removeCallbacksAndMessages(token)
      running = false
      streak = 0
      view.mark(position, ScaleView.OFF)
      view.at(ScaleView.NONE)
      host.scaleWrongKey(position, midi, presses.toList())
      return true
    }
    val press = Scale.Press(at, midi, velocity)
    down[midi] = press
    presses += press
    host.scaleFinger(press, position)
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

  fun noteOff(midi: Int, at: Long): Boolean {
    if (!running) return false
    down.remove(midi)?.off = at
    return true
  }

  private fun conclude() {
    running = false
    closing = false
    val run = Scale.Run(right, presses.toList(), SystemClock.elapsedRealtime())
    if (run.wrongFingerStep >= 0) view.mark(run.wrongFingerStep, ScaleView.OFF)
    streak = if (run.lack == null) streak + 1 else 0
    host.scaleDone(run, streak)
  }

  companion object {
    const val LEAD_MS = 400L
    const val RELEASE_WAIT_MS = 300L
    const val FINGER_WAIT_MS = 900L
  }
}
