package com.pianoreflex.trainer

import android.os.SystemClock
import android.view.View
import android.widget.Button
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Places the current instruction, requested hints and played notes on a calibrated MIDI keyboard. */
internal class RealPianoGuide(
  private val activity: MainActivity,
  private val session: Session,
  private val model: GltfModel,
  correct: GltfModel?,
  miss: GltfModel?,
  private val say: (Int) -> Unit,
) {
  private val button = activity.findViewById<Button>(R.id.studioGuide)
  private val markers = mutableListOf<GltfModelEntity>()
  private val effects = PianoStrikeEffects(activity, session, correct, miss)
  private var promptPanel: PanelEntity? = null
  private var promptView: KeyboardPromptView? = null
  private var previousPrompt: KeyboardPrompt? = null
  private var previousRoundCue: GuideCue? = null
  private var hint = false
  private var octaveAdvice: Int? = null
  private var visible = false
  private var aligning = false
  private var low: GuidePoint? = null
  private var span: KeyboardSpan? = null
  private var lastCue: GuideCue? = null
  private var capture: Job? = null
  private var timeout: Job? = null
  private var audition: GuideCue.Single? = null
  private var restoreEndpoints: Job? = null
  private var tip: Vector3? = null
  private var observedAt = 0L
  private var message = R.string.guide_first

  init {
    button.setOnClickListener {
      when {
        aligning || span != null -> { clear(); say(R.string.studio_status_real) }
        activity.studioRoundRunning() -> say(R.string.guide_between_rounds)
        !activity.studioMidiConnected() -> say(R.string.guide_connect)
        else -> {
          aligning = true
          tip = null
          setMessage(R.string.guide_first)
          updateButton()
          if (!activity.handsRunning()) activity.startStudioHands()
          restartTimeout()
        }
      }
    }
  }

  private fun restartTimeout() {
    timeout?.cancel()
    timeout = activity.lifecycleScope.launch {
      delay(45_000)
      clear()
      say(R.string.guide_timeout)
    }
  }

  private fun setMessage(id: Int) {
    message = id
    say(id)
  }

  fun show(show: Boolean) {
    if (!show && visible) clear()
    visible = show
    button.visibility = if (show) View.VISIBLE else View.GONE
    if (show && (aligning || span != null)) say(message)
  }

  private fun updateButton() {
    button.setText(when {
      aligning -> R.string.guide_cancel
      span != null -> R.string.guide_hide
      else -> R.string.guide_align
    })
  }

  fun hand(tracked: Boolean, xyz: FloatArray) {
    if (!aligning) return
    val index = HandTracker.TIPS[1] * 3
    tip = if (tracked) Vector3(xyz[index], xyz[index + 1], xyz[index + 2]) else null
    observedAt = SystemClock.uptimeMillis()
  }

  fun trackingStopped(message: String) {
    tip = null
    if (aligning && message != activity.getString(R.string.hands_starting)) {
      clear()
      say(R.string.guide_tracking_unavailable)
    }
  }

  /** Calibration consumes MIDI only while explicitly armed and between rounds. */
  fun acceptMidi(midi: Int): Boolean {
    if (!aligning) {
      val measured = span ?: return false
      octaveAdvice = null
      val white = StudioKeys.whiteIndex(midi)
      if (!activity.studioRoundRunning() && white in measured.first..measured.last) {
        audition = GuideCue.Single(white)
        updateCue()
        restoreEndpoints?.cancel()
        restoreEndpoints = activity.lifecycleScope.launch {
          delay(650)
          audition = null
          updateCue()
        }
      }
      return false
    }
    if (capture?.isActive == true) {
      // Two note-ons during one hold make it unclear which key the fingertip was resting on.
      capture?.cancel()
      setMessage(if (low == null) R.string.guide_retry_first else R.string.guide_retry_second)
      return true
    }
    if (midi % 12 != 0 || low?.let { midi <= it.midi } == true) {
      setMessage(if (low == null) R.string.guide_first else R.string.guide_second)
      return true
    }
    if (low?.let { midi - it.midi > 24 } == true) {
      setMessage(R.string.guide_too_wide)
      return true
    }
    val hold = IndexHold(SystemClock.uptimeMillis())
    setMessage(R.string.guide_hold)
    capture = activity.lifecycleScope.launch {
      // The tracked hand can trail the MIDI note. Sample the settled press while the player holds it.
      delay(200)
      repeat(5) { hold.sample(tip, observedAt); delay(45) }
      val point = hold.center()
      if (point == null) {
        setMessage(if (low == null) R.string.guide_retry_first else R.string.guide_retry_second)
        return@launch
      }
      val first = low
      val played = GuidePoint(midi, point)
      if (first == null) {
        low = played
        restartTimeout()
        setMessage(R.string.guide_second)
        return@launch
      }
      val measured = KeyboardSpan.measure(first, played)
      if (measured == null) {
        setMessage(R.string.guide_spacing)
        return@launch
      }
      try {
        span = measured
        val scene = session.scene
        // One reusable marker per C. This is the greatest number of answers to any single prompt.
        repeat((measured.last - measured.first) / 7 + 1) {
          markers.add(GltfModelEntity.create(session, model).apply { setEnabled(false); parent = scene.activitySpace })
        }
        val label = KeyboardPromptView(activity).apply {
          setOnClickListener {
            if (activity.studioKeyboardPrompt() != null) {
              hint = true
              updateCue()
            }
          }
        }
        promptView = label
        val pose = scene.perceptionSpace.transformPoseTo(measured.promptPose, scene.activitySpace)
        promptPanel = PanelEntity.create(session, label, FloatSize2d(.136f, .0435f), "Piano hand and note", pose)
        promptPanel?.cornerRadius = .007f
        promptPanel?.setEnabled(false)
        promptPanel?.parent = scene.activitySpace
        aligning = false
        timeout?.cancel()
        updateButton()
        setMessage(R.string.guide_ready)
        DiagLog.log("studio", "real key guide aligned between MIDI ${first.midi} and $midi")
        updateCue()
      } catch (e: CancellationException) {
        throw e
      } catch (e: RuntimeException) {
        failed(e)
      }
    }
    return true
  }

  fun updateCue() {
    if (aligning && activity.studioRoundRunning()) {
      clear()
      say(R.string.studio_status_real)
    }
    val measured = span ?: return
    val roundCue = activity.studioGuideCue()
    val prompt = activity.studioKeyboardPrompt()
    if (prompt != previousPrompt || roundCue != previousRoundCue) {
      hint = false
      octaveAdvice = null
    }
    try {
      if (prompt != null) promptView?.display(octaveAdvice?.let { prompt.copy(detail = activity.getString(it)) } ?: prompt)
      val scene = session.scene
      if (prompt != null) promptPanel?.setPose(scene.perceptionSpace.transformPoseTo(measured.promptPose, scene.activitySpace))
      promptView?.offerHint(prompt != null && !hint && roundCue != GuideCue.Clear)
      // Leave the previous instruction steady during the brief pause before the next card.
      if (roundCue == GuideCue.Endpoints && previousRoundCue != roundCue) effects.clear()
      promptPanel?.setEnabled(roundCue != GuideCue.Endpoints)
      previousPrompt = prompt
      previousRoundCue = roundCue
      val cue = when {
        roundCue == GuideCue.Endpoints -> audition ?: roundCue
        hint -> roundCue
        else -> GuideCue.Clear
      }
      val status = if (roundCue == GuideCue.Endpoints) R.string.guide_ready else R.string.guide_active
      if (message != status) setMessage(status)
      if (cue == lastCue) return
      val targets = cue.keys(measured)
      markers.forEachIndexed { index, marker ->
        val white = targets.getOrNull(index)
        if (white != null) {
          val at = Pose(measured.markerAt(white))
          marker.setPose(scene.perceptionSpace.transformPoseTo(at, scene.activitySpace))
        }
        marker.setEnabled(white != null)
      }
      lastCue = cue
    } catch (e: RuntimeException) {
      failed(e)
    }
  }

  fun strike(midi: Int, ok: Boolean) {
    val pose = span?.strikePose(midi) ?: return
    try { effects.show(midi, pose, ok) } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not show played key: $e")
    }
  }

  fun runNeedsRoom(white: Int, direction: Int): Boolean {
    if (span?.needsOtherOctave(white, direction) != true) return false
    octaveAdvice = if (direction > 0) R.string.guide_octave_lower else R.string.guide_octave_higher
    return true
  }

  private fun failed(e: RuntimeException) {
    DiagLog.log("studio", "real key guide unavailable: $e")
    clear()
    say(R.string.guide_failed)
  }

  fun clear() {
    aligning = false
    capture?.cancel()
    timeout?.cancel()
    restoreEndpoints?.cancel()
    audition = null
    low = null
    span = null
    tip = null
    lastCue = null
    for (marker in markers) {
      try {
        marker.parent = null
      } catch (e: IllegalStateException) {
        DiagLog.log("studio", "guide marker already unavailable: $e")
      }
    }
    markers.clear()
    effects.clear()
    try { promptPanel?.parent = null } catch (_: IllegalStateException) { }
    promptPanel = null
    promptView = null
    previousPrompt = null
    previousRoundCue = null
    hint = false
    octaveAdvice = null
    updateButton()
  }
}
