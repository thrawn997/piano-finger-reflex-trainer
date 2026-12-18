package com.pianoreflex.trainer

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.abs

/**
 * Plays a written tune two ways. Step by step waits for each right key. With the beat counts one bar
 * in and clicks every beat, and each press is set against the note it answers. All times are on the
 * [SystemClock.elapsedRealtime] clock.
 */
class MelodyDrill(private val view: MelodyView, private val tunes: List<Melody>, private val host: Host) {
  interface Host {
    fun melodyClick(accent: Boolean)
    /** A right key was played: have its finger looked at, and set [Melody.Press.finger] if it is seen. */
    fun melodyFinger(press: Melody.Press, note: Melody.Note)
    /** Whether fingers are being looked at, so the result waits a moment for the last one. */
    fun melodyFingersChecked(): Boolean
    fun melodyDone(result: Melody.Result, start: Long, end: Long)
    /** Calibrated audio/MIDI lag in ms (used only in timed "with the beat" mode). */
    fun timingOffsetMs(): Int = 0
  }

  var index = 0
    private set
  var stepped = true
    private set
  var bpm = Melody.DEFAULT_BPM
    private set
  var lookAhead = false
    private set
  var running = false
    private set
  /** When the first beat falls, or for a tune that waits, when it was started. */
  var start = 0L
    private set
  val melody: Melody get() = tunes[index]
  /** The note being waited for in a tune that waits. */
  var position = 0
    private set

  private val handler = Handler(Looper.getMainLooper())
  private val token = Any()
  private val presses = ArrayList<Melody.Press>()
  private val down = HashMap<Int, Melody.Press>()
  private var wrong = IntArray(0)
  private var activeOffsetMs = 0

  init { view.show(melody) }

  /** Chooses the tune, the way of playing it and the tempo. Ignored while a tune is being played. */
  fun set(index: Int, stepped: Boolean, bpm: Int) {
    if (running) return
    this.index = Math.floorMod(index, tunes.size)
    this.stepped = stepped
    this.bpm = Melody.tempo(bpm)
    view.show(melody)
  }

  /** Enables or disables eye-hand span look-ahead mode. Ignored while a tune is being played. */
  fun setLookAhead(on: Boolean) {
    if (running) return
    lookAhead = on
    view.setLookAhead(on)
  }

  /** Enables or disables Treble G / Middle C landmark lines on the tune staff. */
  fun setStaffLandmarks(on: Boolean) {
    view.setStaffLandmarks(on)
  }

  fun begin() {
    if (running) return
    running = true
    activeOffsetMs = if (stepped) 0 else TimingCalibration.clamp(host.timingOffsetMs())
    presses.clear()
    down.clear()
    view.setLookAhead(lookAhead)
    view.show(melody)
    val now = SystemClock.elapsedRealtime()
    if (stepped) {
      start = now
      position = 0
      wrong = IntArray(melody.notes.size)
      // Give a short opening glance on the first note while cueing the second, then dim/mask it.
      view.at(0, 0, "", maskActive = false)
      if (lookAhead) {
        handler.postAtTime({
          if (running && stepped && position == 0 && view.markOf(0) == MelodyView.UNPLAYED) {
            view.setMasked(true)
          }
        }, token, SystemClock.uptimeMillis() + GLANCE_MS)
      }
      return
    }
    start = now + LEAD_MS + (melody.metre * Rhythm.beatMs(bpm)).toLong()
    val up = SystemClock.uptimeMillis()
    for (b in -melody.metre..melody.beats) {
      handler.postAtTime({ tick(b) }, token, up + (Rhythm.beatAt(start, bpm, b) - now))
    }
  }

  /** Stops without judging. */
  fun cancel() {
    handler.removeCallbacksAndMessages(token)
    if (!running) return
    running = false
    view.show(melody)
  }

  private fun tick(beat: Int) {
    if (!running) return
    val m = melody
    if (beat >= m.beats) { finish(); return }
    host.melodyClick(Math.floorMod(beat, m.metre) == 0)
    if (beat < 0) {
      view.at(MelodyView.NONE, MelodyView.NONE, view.context.getString(R.string.rhythm_count_in, beat + m.metre + 1))
      if (lookAhead && beat == -1) view.cueAhead(0)
    } else {
      view.at(m.notes.indexOfLast { it.beat <= beat }, beat / m.metre, "", maskActive = lookAhead)
    }
  }

  private fun finish() {
    running = false
    handler.removeCallbacksAndMessages(token)
    val end = SystemClock.elapsedRealtime()
    view.at(MelodyView.NONE, MelodyView.NONE, "")
    val conclude = Runnable {
      val result = if (stepped) Melody.judgeStepped(melody, presses.toList(), wrong)
        else Melody.judgeTimed(melody, bpm, start, presses, end, activeOffsetMs)
      if (!stepped) {
        for ((i, j) in result.judged.withIndex()) {
          view.mark(i, if (j.press == null) MelodyView.UNPLAYED else if (j.rightKey && j.inTime) MelodyView.GOOD else MelodyView.OFF)
        }
      }
      host.melodyDone(result, start, end)
    }
    // The glasses report a finger a little after the key: the last note's is waited for.
    if (host.melodyFingersChecked()) handler.postDelayed(conclude, FINGER_WAIT_MS) else conclude.run()
  }

  /** @return true when the press was the tune's, so nothing else should answer it. */
  fun noteOn(midi: Int, velocity: Int, at: Long): Boolean {
    if (!running) return false
    val m = melody
    val press = Melody.Press(at, midi, velocity)
    down[midi] = press
    if (stepped) {
      val asked = m.notes[position]
      if (midi != asked.midi) {
        wrong[position]++
        view.mark(position, MelodyView.OFF)
        if (lookAhead) view.setMasked(false)
        return true
      }
      presses += press
      host.melodyFinger(press, asked)
      view.mark(position, if (wrong[position] == 0) MelodyView.GOOD else MelodyView.OFF)
      position++
      handler.removeCallbacksAndMessages(token)
      if (position >= m.notes.size) finish() else view.at(position, m.notes[position].beat / m.metre, "", maskActive = lookAhead)
      return true
    }
    presses += press
    val i = Melody.nearest(m, bpm, start, at, activeOffsetMs)
    if (i >= 0) {
      val asked = m.notes[i]
      val right = midi == asked.midi
      if (right) host.melodyFinger(press, asked)
      if (view.markOf(i) == MelodyView.UNPLAYED) {
        val near = abs(at - activeOffsetMs - Rhythm.beatAt(start, bpm, asked.beat)) <= Melody.NEAR_MS
        view.mark(i, if (right && near) MelodyView.GOOD else MelodyView.OFF)
      }
    }
    return true
  }

  fun noteOff(midi: Int, at: Long): Boolean {
    if (!running) return false
    down.remove(midi)?.off = at
    return true
  }

  companion object {
    const val LEAD_MS = 400L
    const val GLANCE_MS = 450L
    const val FINGER_WAIT_MS = 900L
  }
}
