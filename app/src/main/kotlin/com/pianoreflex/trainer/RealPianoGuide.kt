package com.pianoreflex.trainer

import android.os.SystemClock
import android.view.View
import android.widget.Button
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.scene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Optional note markers for a physical MIDI keyboard, calibrated in the current XR session. */
internal class RealPianoGuide(
  private val activity: MainActivity,
  private val session: Session,
  private val model: GltfModel,
  private val say: (Int) -> Unit,
) {
  private val button = activity.findViewById<Button>(R.id.studioGuide)
  private val markers = mutableListOf<GltfModelEntity>()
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
    val cue = if (roundCue == GuideCue.Endpoints) audition ?: roundCue else roundCue
    if (cue == lastCue) return
    try {
      val scene = session.scene
      val targets = cue.keys(measured)
      markers.forEachIndexed { index, marker ->
        val white = targets.getOrNull(index)
        if (white != null) {
          val at = Pose(measured.markerAt(white))
          marker.setPose(scene.perceptionSpace.transformPoseTo(at, scene.activitySpace))
        }
        marker.setEnabled(white != null)
      }
      val status = if (roundCue == GuideCue.Endpoints) R.string.guide_ready else R.string.guide_active
      if (message != status) setMessage(status)
      lastCue = cue
    } catch (e: RuntimeException) {
      failed(e)
    }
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
    updateButton()
  }
}
