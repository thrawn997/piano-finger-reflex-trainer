package com.pianoreflex.trainer

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs

/** Abstraction over microphone PCM capture so unit tests can run without hardware. */
internal interface PitchAudioSource {
  val sampleRate: Int
  val description: String
  fun start(): Boolean
  fun read(buffer: ShortArray, offset: Int, count: Int): Int
  fun stop()
}

/** Opens [AudioRecord] with `MIC` (fallback `DEFAULT`), avoiding `VOICE_COMMUNICATION` Bluetooth degradation. */
internal class AndroidPitchAudioSource private constructor(
  private val record: AudioRecord,
  override val sampleRate: Int,
  override val description: String,
) : PitchAudioSource {

  override fun start(): Boolean = try {
    record.startRecording()
    record.recordingState == AudioRecord.RECORDSTATE_RECORDING
  } catch (_: RuntimeException) {
    false
  }

  override fun read(buffer: ShortArray, offset: Int, count: Int): Int = try {
    record.read(buffer, offset, count)
  } catch (_: RuntimeException) {
    AudioRecord.ERROR_INVALID_OPERATION
  }

  override fun stop() {
    try {
      if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
    } catch (_: RuntimeException) {
    }
    try {
      record.release()
    } catch (_: RuntimeException) {
    }
  }

  companion object {
    private val SAMPLE_RATES = intArrayOf(44100, 48000, 16000)
    private val SOURCES = intArrayOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.DEFAULT)

    @SuppressLint("MissingPermission")
    fun open(): PitchAudioSource? {
      for (source in SOURCES) {
        val sourceName = if (source == MediaRecorder.AudioSource.MIC) "MIC" else "DEFAULT"
        for (rate in SAMPLE_RATES) {
          val minBytes = try {
            AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
          } catch (_: RuntimeException) {
            continue
          }
          if (minBytes <= 0) continue
          val frameSize = if (rate >= 32000) 2048 else 1024
          val bufferBytes = maxOf(minBytes * 2, frameSize * 4)
          val record = try {
            AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes)
          } catch (_: RuntimeException) {
            continue
          }
          if (record.state != AudioRecord.STATE_INITIALIZED) {
            try { record.release() } catch (_: RuntimeException) {}
            continue
          }
          val route = try {
            record.routedDevice?.let { d ->
              val name = d.productName?.toString()?.trim().orEmpty()
              if (name.isNotEmpty()) "$name (${AudioRoute.typeLabel(d.type)})" else "device ${d.type}"
            } ?: "default input"
          } catch (_: RuntimeException) {
            "default input"
          }
          return AndroidPitchAudioSource(record, rate, "$rate Hz $sourceName on $route")
        }
      }
      return null
    }
  }
}

/**
 * Coordinates the opt-in microphone hum pitch monitor: runtime `RECORD_AUDIO` permission request,
 * background YIN capture thread, active/recent played-note tracking, and Compose UI snapshots.
 *
 * Defaults OFF and never asks for microphone access until the user switches it ON.
 */
internal class HumPitchMonitor @JvmOverloads constructor(
  private val activity: MainActivity,
  private val onEnabledChanged: (Boolean) -> Unit,
  private val onPermissionPromptChanged: () -> Unit,
  private val sourceFactory: () -> PitchAudioSource? = { AndroidPitchAudioSource.open() },
) {
  private val prefs = activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
  private val main = Handler(Looper.getMainLooper())
  private val tracker = PitchTracker()

  var enabled: Boolean = prefs.getBoolean(PREF_ENABLED, false)
    private set

  /** True while the system microphone permission dialog is open so XR window guards stay safe. */
  var askingPermission: Boolean = false
    private set

  var snapshot by mutableStateOf(PitchMonitorState())
    private set

  private var started = false
  private var destroyed = false
  @Volatile private var running = false
  private var worker: Thread? = null
  private var activeSource: PitchAudioSource? = null
  private var lastPostedAtMs = 0L
  private var lastPostedState: PitchMonitorState? = null
  private var unavailable = false
  @Volatile private var noteVersion = 0L

  private val permissionLauncher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    askingPermission = false
    onPermissionPromptChanged()
    if (destroyed) return@registerForActivityResult
    if (granted) {
      DiagLog.log("pitch", "hum pitch: microphone permission granted")
      persist(true)
      enabled = true
      unavailable = false
      onEnabledChanged(true)
      if (started) startCapture()
    } else {
      DiagLog.log("pitch", "hum pitch: microphone permission refused")
      persist(false)
      enabled = false
      stopCapture()
      snapshot = PitchMonitorState()
      onEnabledChanged(false)
    }
  }

  /** Keeps displayed played target notes expiring on schedule even while silent or when the mic is unavailable. */
  private val ticker = object : Runnable {
    override fun run() {
      if (!enabled || !started || destroyed) return
      val now = SystemClock.elapsedRealtime()
      if (unavailable) {
        val target = tracker.notes.activeTargets(now).lastOrNull() ?: -1
        snapshot = PitchMonitorState(active = true, status = PitchStatus.UNAVAILABLE, targetMidi = target)
      } else if (!running) {
        val target = tracker.notes.activeTargets(now).lastOrNull() ?: -1
        snapshot = PitchMonitorState(active = true, status = PitchStatus.LISTENING, targetMidi = target)
      } else {
        // Refresh targetMidi expiration when no new audio frames arrive promptly.
        val cur = snapshot
        val target = tracker.notes.activeTargets(now).lastOrNull() ?: -1
        if (cur.verdict == PitchVerdict.SILENT && cur.targetMidi != target) {
          snapshot = cur.copy(targetMidi = target)
        }
      }
      main.postDelayed(this, TICK_MS)
    }
  }

  /** Enables or disables the monitor, prompting for `RECORD_AUDIO` only when turning ON without permission. */
  fun setEnabled(on: Boolean) {
    if (destroyed) return
    if (!on) {
      persist(false)
      enabled = false
      unavailable = false
      stopCapture()
      snapshot = PitchMonitorState()
      onEnabledChanged(false)
      return
    }
    if (hasPermission()) {
      persist(true)
      enabled = true
      unavailable = false
      onEnabledChanged(true)
      if (started) startCapture()
      return
    }
    if (askingPermission) return
    askingPermission = true
    onPermissionPromptChanged()
    DiagLog.log("pitch", "hum pitch: asking for microphone permission")
    try {
      permissionLauncher.launch(PERMISSION)
    } catch (e: RuntimeException) {
      askingPermission = false
      onPermissionPromptChanged()
      persist(false)
      enabled = false
      snapshot = PitchMonitorState()
      DiagLog.log("pitch", "hum pitch: could not request microphone permission: $e")
      onEnabledChanged(false)
    }
  }

  private fun hasPermission(): Boolean =
    ContextCompat.checkSelfPermission(activity, PERMISSION) == PackageManager.PERMISSION_GRANTED

  private fun persist(on: Boolean) {
    prefs.edit().putBoolean(PREF_ENABLED, on).apply()
  }

  fun onStart() {
    started = true
    if (enabled && hasPermission()) {
      startCapture()
    } else if (enabled && !hasPermission()) {
      // Permission was revoked while the app was in the background.
      DiagLog.log("pitch", "hum pitch: microphone permission no longer granted; turning off")
      persist(false)
      enabled = false
      snapshot = PitchMonitorState()
      onEnabledChanged(false)
    }
  }

  fun onStop() {
    started = false
    stopCapture()
  }

  fun onDestroy() {
    destroyed = true
    started = false
    stopCapture()
    main.removeCallbacksAndMessages(null)
  }

  @JvmOverloads
  fun noteOn(midi: Int, nowMs: Long = SystemClock.elapsedRealtime()) {
    tracker.notes.noteOn(midi, nowMs)
    noteVersion++
    refreshTargetImmediately(nowMs)
  }

  @JvmOverloads
  fun noteOff(midi: Int, nowMs: Long = SystemClock.elapsedRealtime()) {
    tracker.notes.noteOff(midi, nowMs)
    noteVersion++
    refreshTargetImmediately(nowMs)
  }

  @JvmOverloads
  fun noteTap(midi: Int, nowMs: Long = SystemClock.elapsedRealtime()) {
    tracker.notes.noteTap(midi, nowMs)
    noteVersion++
    refreshTargetImmediately(nowMs)
  }

  fun clearNotes() {
    tracker.notes.clear()
    noteVersion++
    refreshTargetImmediately(SystemClock.elapsedRealtime())
  }

  private fun freshTarget(state: PitchMonitorState, capturedVersion: Long): PitchMonitorState =
    if (capturedVersion != noteVersion && (state.verdict == PitchVerdict.SILENT || state.status == PitchStatus.UNAVAILABLE)) {
      state.copy(targetMidi = tracker.notes.activeTargets(SystemClock.elapsedRealtime()).lastOrNull() ?: -1)
    } else {
      state
    }

  private fun refreshTargetImmediately(nowMs: Long) {
    if (!enabled) return
    val cur = snapshot
    val target = tracker.notes.activeTargets(nowMs).lastOrNull() ?: -1
    if (cur.verdict == PitchVerdict.SILENT || cur.status == PitchStatus.UNAVAILABLE) {
      snapshot = cur.copy(active = true, targetMidi = target)
    }
  }

  private fun startCapture() {
    if (running || destroyed) return
    tracker.resetPitch()
    unavailable = false
    snapshot = PitchMonitorState(
      active = true,
      status = PitchStatus.LISTENING,
      targetMidi = tracker.notes.activeTargets(SystemClock.elapsedRealtime()).lastOrNull() ?: -1,
    )
    main.removeCallbacks(ticker)
    main.postDelayed(ticker, TICK_MS)

    val source = try {
      sourceFactory()
    } catch (e: RuntimeException) {
      DiagLog.log("pitch", "hum pitch: could not open microphone: $e")
      null
    }
    if (source == null) {
      unavailable = true
      snapshot = PitchMonitorState(
        active = true,
        status = PitchStatus.UNAVAILABLE,
        targetMidi = tracker.notes.activeTargets(SystemClock.elapsedRealtime()).lastOrNull() ?: -1,
      )
      DiagLog.log("pitch", "hum pitch: microphone unavailable")
      return
    }
    activeSource = source
    running = true
    lastPostedAtMs = 0L
    lastPostedState = null
    val thread = Thread({ runCaptureLoop(source) }, "hum-pitch").apply {
      isDaemon = true
      start()
    }
    worker = thread
  }

  private fun stopCapture() {
    running = false
    main.removeCallbacks(ticker)
    val source = activeSource
    activeSource = null
    if (source != null) {
      try { source.stop() } catch (_: RuntimeException) {}
    }
    val thread = worker
    worker = null
    if (thread != null && thread !== Thread.currentThread()) {
      try { thread.join(300L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }
    tracker.resetPitch()
  }

  private fun runCaptureLoop(source: PitchAudioSource) {
    try {
      Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
    } catch (_: RuntimeException) {
    }
    val ok = try {
      source.start()
    } catch (e: RuntimeException) {
      DiagLog.log("pitch", "hum pitch: failed to start recording: $e")
      false
    }
    if (!ok) {
      source.stop()
      main.post {
        if (activeSource === source) activeSource = null
        running = false
        if (enabled && started && !destroyed) {
          unavailable = true
          snapshot = PitchMonitorState(
            active = true,
            status = PitchStatus.UNAVAILABLE,
            targetMidi = tracker.notes.activeTargets(SystemClock.elapsedRealtime()).lastOrNull() ?: -1,
          )
        }
      }
      DiagLog.log("pitch", "hum pitch: microphone failed to start")
      return
    }

    DiagLog.log("pitch", "hum pitch listening at ${source.description}")
    val detector = PitchDetector(source.sampleRate)
    val frameSize = detector.frameSize
    val hopSize = frameSize / 2
    val frame = ShortArray(frameSize)
    val hop = ShortArray(hopSize)
    var filled = 0
    var frames = 0
    var pitched = 0
    var loggedFirst = false
    var errors = 0

    try {
      while (running) {
        val read = source.read(hop, 0, hopSize)
        if (!running) break
        if (read <= 0) {
          errors++
          if (errors >= MAX_READ_ERRORS) {
            DiagLog.log("pitch", "hum pitch stopped after $errors read errors (last=$read)")
            break
          }
          try { Thread.sleep(20L) } catch (_: InterruptedException) { break }
          continue
        }
        errors = 0
        if (read >= frameSize) {
          System.arraycopy(hop, read - frameSize, frame, 0, frameSize)
          filled = frameSize
        } else {
          val keep = minOf(filled, frameSize - read)
          if (keep > 0) System.arraycopy(frame, filled - keep, frame, 0, keep)
          System.arraycopy(hop, 0, frame, keep, read)
          filled = keep + read
        }
        if (filled < frameSize) continue

        frames++
        val reading = detector.detect(frame, frameSize)
        if (reading != null) pitched++
        val now = SystemClock.elapsedRealtime()
        val capturedVersion = noteVersion
        val state = tracker.evaluate(reading, detector.lastRms, now)
        if (!loggedFirst && state.detectedMidi >= 0) {
          loggedFirst = true
          DiagLog.log("pitch", String.format(Locale.US, "hum pitch first reading: %s (%.1f Hz)",
            PitchNotes.noteName(state.detectedMidi), state.detectedHz))
        }
        val prev = lastPostedState
        val changedMeaningfully = prev == null ||
          prev.verdict != state.verdict ||
          prev.detectedMidi != state.detectedMidi ||
          prev.targetMidi != state.targetMidi
        if (changedMeaningfully || now - lastPostedAtMs >= POST_INTERVAL_MS) {
          lastPostedAtMs = now
          lastPostedState = state
          main.post {
            if (running && enabled && !destroyed) snapshot = freshTarget(state, capturedVersion)
          }
        }
      }
    } finally {
      source.stop()
      DiagLog.log("pitch", "hum pitch stopped (frames=$frames, pitched=$pitched)")
      main.post {
        if (activeSource === source) activeSource = null
        val failed = errors >= MAX_READ_ERRORS
        if (running && failed && enabled && started && !destroyed) {
          running = false
          unavailable = true
          snapshot = PitchMonitorState(
            active = true,
            status = PitchStatus.UNAVAILABLE,
            targetMidi = tracker.notes.activeTargets(SystemClock.elapsedRealtime()).lastOrNull() ?: -1,
          )
        }
      }
    }
  }

  /** Direct state injection for Robolectric UI/layout tests. */
  internal fun injectStateForTest(state: PitchMonitorState) {
    snapshot = state
  }

  companion object {
    const val PREF_ENABLED = "humPitchOn"
    const val PERMISSION = Manifest.permission.RECORD_AUDIO
    private const val POST_INTERVAL_MS = 40L
    private const val TICK_MS = 250L
    private const val MAX_READ_ERRORS = 10
  }
}
