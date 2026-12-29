package com.pianoreflex.trainer

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Comparison verdict between the hummed pitch and the active played key(s). */
enum class PitchVerdict { SILENT, FREE, IN_TUNE, CLOSE, OFF }

/** Microphone stream status shown in the floating pitch monitor. */
enum class PitchStatus { LISTENING, UNAVAILABLE }

/** One raw pitch estimate from a single audio analysis frame. */
data class PitchReading(
  val hz: Float,
  val midiFloat: Float,
  val midi: Int,
  val cents: Int,
  val confidence: Float,
  val rms: Float,
)

/** Immutable UI snapshot displayed by both the XR and 2D floating pitch windows. */
data class PitchMonitorState(
  val active: Boolean = false,
  val status: PitchStatus = PitchStatus.LISTENING,
  val verdict: PitchVerdict = PitchVerdict.SILENT,
  val level: Float = 0f,
  val detectedHz: Float = 0f,
  val detectedMidi: Int = -1,
  val detectedCents: Int = 0,
  val targetMidi: Int = -1,
  val centsFromTarget: Int = 0,
  val octaveShift: Int = 0,
)

/** Shared note naming and frequency conversion helpers (pure Kotlin, no Android dependencies). */
object PitchNotes {
  private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

  fun pitchClassName(midi: Int): String = if (midi < 0) "" else NAMES[Math.floorMod(midi, 12)]

  fun noteName(midi: Int): String {
    if (midi < 0) return ""
    val octave = Math.floorDiv(midi, 12) - 1
    return "${pitchClassName(midi)}$octave"
  }

  fun hzToMidiFloat(hz: Float): Float = (69.0 + 12.0 * (ln(hz / 440.0) / ln(2.0))).toFloat()

  fun midiToHz(midi: Float): Float = (440.0 * 2.0.pow((midi - 69.0) / 12.0)).toFloat()

  fun midiToHz(midi: Int): Float = midiToHz(midi.toFloat())
}

/**
 * Pure-Kotlin YIN pitch detector tuned for human humming (65 Hz .. 1050 Hz, C2–C6).
 *
 * Preallocates all scratch arrays so repeated frame analysis allocates zero intermediate arrays.
 * For capture rates >= 32 kHz, applies a 4-tap binomial low-pass filter and 2x decimation before
 * running YIN, cutting work by ~4x while suppressing high-frequency piano overtones and room hiss.
 */
class PitchDetector(
  val sampleRate: Int,
  val frameSize: Int = if (sampleRate >= 32000) 2048 else 1024,
) {
  private val decimate = sampleRate >= 32000
  private val effectiveRate = if (decimate) sampleRate / 2f else sampleRate.toFloat()
  private val work = FloatArray(frameSize)
  private val decimated = FloatArray(if (decimate) frameSize / 2 else frameSize)
  private val maxWin = decimated.size / 2
  private val diff = FloatArray(maxWin)
  private val cmnd = FloatArray(maxWin)

  /** Root-mean-square amplitude (0..1) measured on the most recent [detect] call. */
  var lastRms: Float = 0f
    private set

  /**
   * Estimates the fundamental frequency of [samples]`[0 until count]`.
   * Returns `null` when the frame is too quiet, too short, or unpitched (e.g. broadband noise).
   */
  fun detect(samples: ShortArray, count: Int = samples.size): PitchReading? {
    val n = min(count, min(samples.size, frameSize))
    if (n < MIN_SAMPLES) {
      lastRms = 0f
      return null
    }
    var mean = 0.0
    for (i in 0 until n) mean += samples[i] / 32768.0
    mean /= n
    var energy = 0.0
    for (i in 0 until n) {
      val v = (samples[i] / 32768.0 - mean).toFloat()
      work[i] = v
      energy += (v * v).toDouble()
    }
    val rms = sqrt(energy / n).toFloat()
    lastRms = rms
    if (rms < MIN_RMS) return null

    val len: Int
    if (decimate) {
      len = n / 2
      // 4-tap binomial low-pass [0.125, 0.375, 0.375, 0.125] before 2x decimation.
      for (i in 0 until len) {
        val base = i * 2
        val s0 = if (base > 0) work[base - 1] else work[0]
        val s1 = work[base]
        val s2 = if (base + 1 < n) work[base + 1] else work[n - 1]
        val s3 = if (base + 2 < n) work[base + 2] else work[n - 1]
        decimated[i] = 0.125f * s0 + 0.375f * s1 + 0.375f * s2 + 0.125f * s3
      }
    } else {
      len = n
      for (i in 0 until len) decimated[i] = work[i]
    }

    val win = len / 2
    val tauMin = max(2, floor(effectiveRate / MAX_HZ).toInt())
    val tauMax = min(win - 1, ceil(effectiveRate / MIN_HZ).toInt())
    if (tauMin >= tauMax) return null

    // Step 1 & 2: YIN squared difference function and cumulative mean normalized difference.
    diff[0] = 0f
    cmnd[0] = 1f
    var runningSum = 0f
    for (tau in 1..tauMax) {
      var sum = 0f
      for (j in 0 until win) {
        val d = decimated[j] - decimated[j + tau]
        sum += d * d
      }
      diff[tau] = sum
      runningSum += sum
      cmnd[tau] = if (runningSum > 1e-12f) sum * tau / runningSum else 1f
    }

    // Step 3: Absolute threshold — take the first valley below YIN_THRESHOLD, then walk to its minimum.
    var bestTau = -1
    var tau = tauMin
    while (tau <= tauMax) {
      if (cmnd[tau] < YIN_THRESHOLD) {
        while (tau + 1 <= tauMax && cmnd[tau + 1] < cmnd[tau]) tau++
        bestTau = tau
        break
      }
      tau++
    }
    if (bestTau < 0) return null

    // Step 4: Parabolic interpolation guarded by strict convexity.
    val refinedTau = if (bestTau in (tauMin + 1) until tauMax) {
      val s0 = cmnd[bestTau - 1]
      val s1 = cmnd[bestTau]
      val s2 = cmnd[bestTau + 1]
      val denom = 2f * (s0 - 2f * s1 + s2)
      if (denom > 1e-6f) {
        val shift = ((s0 - s2) / denom).coerceIn(-0.5f, 0.5f)
        bestTau + shift
      } else {
        bestTau.toFloat()
      }
    } else {
      bestTau.toFloat()
    }

    if (refinedTau <= 0f || !refinedTau.isFinite()) return null
    val hz = effectiveRate / refinedTau
    if (!hz.isFinite() || hz < MIN_HZ || hz > MAX_HZ) return null

    val midiFloat = PitchNotes.hzToMidiFloat(hz)
    val midi = midiFloat.roundToInt()
    val cents = ((midiFloat - midi) * 100f).roundToInt().coerceIn(-50, 50)
    val confidence = (1f - cmnd[bestTau]).coerceIn(0f, 1f)
    return PitchReading(hz, midiFloat, midi, cents, confidence, rms)
  }

  companion object {
    const val MIN_HZ = 65f
    const val MAX_HZ = 1050f
    const val MIN_RMS = 0.005f
    const val YIN_THRESHOLD = 0.15f
    private const val MIN_SAMPLES = 256

    /** Maps an RMS amplitude to a smooth 0..1 UI meter level. */
    fun levelOf(rms: Float): Float {
      if (!rms.isFinite() || rms <= 0.0015f) return 0f
      val db = 20.0 * ln(rms.toDouble()) / ln(10.0)
      return ((db + 52.0) / 40.0).toFloat().coerceIn(0f, 1f)
    }
  }
}

/** Tracks currently held and recently released MIDI/keyboard notes for humming comparison. */
class PlayedNoteTracker(
  private val recentMs: Long = RECENT_MS,
  private val maxHoldMs: Long = MAX_HOLD_MS,
  private val chordWindowMs: Long = CHORD_WINDOW_MS,
) {
  private val held = LinkedHashMap<Int, Long>()
  private val recent = LinkedHashMap<Int, Long>()

  @Synchronized
  fun noteOn(midi: Int, nowMs: Long) {
    if (midi < 0 || midi > 127) return
    held[midi] = nowMs
    recent[midi] = nowMs
  }

  @Synchronized
  fun noteOff(midi: Int, nowMs: Long) {
    if (midi < 0 || midi > 127) return
    held.remove(midi)
    recent[midi] = nowMs
  }

  /** Records a momentary key tap (e.g. an on-screen black key with no separate release event). */
  @Synchronized
  fun noteTap(midi: Int, nowMs: Long) {
    if (midi < 0 || midi > 127) return
    recent[midi] = nowMs
  }

  @Synchronized
  fun clear() {
    held.clear()
    recent.clear()
  }

  /**
   * Returns held notes if any are still down (and not stale past [maxHoldMs]); otherwise returns
   * the most recently played note(s) played within [chordWindowMs] of the latest press/release
   * while still inside [recentMs].
   */
  @Synchronized
  fun activeTargets(nowMs: Long): List<Int> {
    prune(held, nowMs, maxHoldMs)
    prune(recent, nowMs, recentMs)
    if (held.isNotEmpty()) return held.keys.toList()
    if (recent.isEmpty()) return emptyList()
    val latest = recent.values.maxOrNull() ?: return emptyList()
    return recent.entries
      .filter { latest - it.value <= chordWindowMs }
      .map { it.key }
  }

  private fun prune(map: MutableMap<Int, Long>, nowMs: Long, maxAgeMs: Long) {
    val it = map.entries.iterator()
    while (it.hasNext()) {
      val age = nowMs - it.next().value
      if (age < 0L || age > maxAgeMs) it.remove()
    }
  }

  companion object {
    const val RECENT_MS = 2500L
    const val MAX_HOLD_MS = 15_000L
    const val CHORD_WINDOW_MS = 120L
  }
}

/**
 * Stabilizes frame-by-frame [PitchReading] values (3-frame median, 2-frame onset confirmation,
 * EMA smoothing, micro-dropout hold) and compares the stabilized pitch against [PlayedNoteTracker].
 */
class PitchTracker(
  val notes: PlayedNoteTracker = PlayedNoteTracker(),
  private val holdMs: Long = HOLD_MS,
) {
  private val medianBuf = FloatArray(3)
  private var medianCount = 0
  private var medianIndex = 0
  private var lastRawAtMs = -1L

  private var pendingMidi = Float.NaN
  private var pendingCount = 0

  private var smoothedMidi = Float.NaN
  private var lastVoicedAtMs = -1L

  /** Clears stabilized pitch state without touching played note history. */
  @Synchronized
  fun resetPitch() {
    medianCount = 0
    medianIndex = 0
    lastRawAtMs = -1L
    pendingMidi = Float.NaN
    pendingCount = 0
    smoothedMidi = Float.NaN
    lastVoicedAtMs = -1L
  }

  @Synchronized
  fun resetAll() {
    resetPitch()
    notes.clear()
  }

  /** Evaluates one detector frame against active played notes and returns a UI snapshot. */
  @Synchronized
  fun evaluate(reading: PitchReading?, rms: Float, nowMs: Long): PitchMonitorState {
    val level = PitchDetector.levelOf(rms)
    val targets = notes.activeTargets(nowMs)

    val stableMidi: Float
    if (reading != null) {
      if (lastRawAtMs >= 0L && nowMs - lastRawAtMs > GAP_RESET_MS) {
        medianCount = 0
        medianIndex = 0
      }
      lastRawAtMs = nowMs
      medianBuf[medianIndex] = reading.midiFloat
      medianIndex = (medianIndex + 1) % medianBuf.size
      if (medianCount < medianBuf.size) medianCount++
      val filtered = medianOfBuffer()

      if (smoothedMidi.isNaN() || (lastVoicedAtMs >= 0L && nowMs - lastVoicedAtMs > holdMs)) {
        // Require 2 consecutive voiced frames within ONSET_SEMITONES to reject transient clicks.
        if (!pendingMidi.isNaN() && abs(filtered - pendingMidi) <= ONSET_SEMITONES) {
          pendingCount++
        } else {
          pendingMidi = filtered
          pendingCount = 1
        }
        if (pendingCount >= ONSET_FRAMES) {
          smoothedMidi = filtered
          lastVoicedAtMs = nowMs
          stableMidi = smoothedMidi
        } else {
          stableMidi = Float.NaN
        }
      } else {
        if (abs(filtered - smoothedMidi) <= ONSET_SEMITONES) {
          smoothedMidi += EMA_ALPHA * (filtered - smoothedMidi)
        } else {
          smoothedMidi = filtered
        }
        pendingMidi = filtered
        pendingCount = ONSET_FRAMES
        lastVoicedAtMs = nowMs
        stableMidi = smoothedMidi
      }
    } else {
      pendingMidi = Float.NaN
      pendingCount = 0
      val stillHeld = !smoothedMidi.isNaN() && lastVoicedAtMs >= 0L && nowMs - lastVoicedAtMs in 0L..holdMs
      stableMidi = if (stillHeld) smoothedMidi else {
        smoothedMidi = Float.NaN
        Float.NaN
      }
    }

    if (stableMidi.isNaN()) {
      return PitchMonitorState(
        active = true,
        status = PitchStatus.LISTENING,
        verdict = PitchVerdict.SILENT,
        level = level,
        targetMidi = targets.lastOrNull() ?: -1,
      )
    }

    val detectedMidi = stableMidi.roundToInt()
    val detectedCents = ((stableMidi - detectedMidi) * 100f).roundToInt().coerceIn(-50, 50)
    val detectedHz = PitchNotes.midiToHz(stableMidi)

    if (targets.isEmpty()) {
      return PitchMonitorState(
        active = true,
        status = PitchStatus.LISTENING,
        verdict = PitchVerdict.FREE,
        level = level,
        detectedHz = detectedHz,
        detectedMidi = detectedMidi,
        detectedCents = detectedCents,
      )
    }

    val match = bestMatch(stableMidi, targets)
    val absCents = abs(match.centsFromTarget)
    val verdict = when {
      absCents <= IN_TUNE_CENTS -> PitchVerdict.IN_TUNE
      absCents <= CLOSE_CENTS -> PitchVerdict.CLOSE
      else -> PitchVerdict.OFF
    }
    return PitchMonitorState(
      active = true,
      status = PitchStatus.LISTENING,
      verdict = verdict,
      level = level,
      detectedHz = detectedHz,
      detectedMidi = detectedMidi,
      detectedCents = detectedCents,
      targetMidi = match.targetMidi,
      centsFromTarget = match.centsFromTarget,
      octaveShift = match.octaveShift,
    )
  }

  private fun medianOfBuffer(): Float = when (medianCount) {
    1 -> medianBuf[0]
    2 -> (medianBuf[0] + medianBuf[1]) * 0.5f
    else -> {
      val a = medianBuf[0]
      val b = medianBuf[1]
      val c = medianBuf[2]
      max(min(a, b), min(max(a, b), c))
    }
  }

  private data class Match(val targetMidi: Int, val octaveShift: Int, val centsFromTarget: Int)

  private fun bestMatch(detectedMidiFloat: Float, targets: List<Int>): Match {
    var best: Match? = null
    for (target in targets) {
      val octaveShift = ((detectedMidiFloat - target) / 12f).roundToInt()
      val centsFromTarget = ((detectedMidiFloat - (target + octaveShift * 12)) * 100f).roundToInt().coerceIn(-600, 600)
      val candidate = Match(target, octaveShift, centsFromTarget)
      val cur = best
      if (cur == null ||
        abs(candidate.centsFromTarget) < abs(cur.centsFromTarget) ||
        (abs(candidate.centsFromTarget) == abs(cur.centsFromTarget) && abs(candidate.octaveShift) < abs(cur.octaveShift))
      ) {
        best = candidate
      }
    }
    return best!!
  }

  companion object {
    const val HOLD_MS = 220L
    const val GAP_RESET_MS = 350L
    const val ONSET_FRAMES = 2
    const val ONSET_SEMITONES = 1.5f
    const val EMA_ALPHA = 0.35f
    const val IN_TUNE_CENTS = 30
    const val CLOSE_CENTS = 75
  }
}
