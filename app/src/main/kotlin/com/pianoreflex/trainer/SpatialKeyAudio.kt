package com.pianoreflex.trainer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PointSourceParams
import androidx.xr.scenecore.SpatialAudioTrack
import androidx.xr.scenecore.SpatialAudioTrackBuilder
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.scene
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opt-in spatialized 3D audio cue path for Android XR Full Space using SceneCore
 * [SpatialAudioTrackBuilder] / [PointSourceParams] anchored to a lightweight [Entity] moved to the
 * active aligned key's 3D pose in `activitySpace`.
 *
 * Uses a mono [AudioTrack] configured with [AudioAttributes.USAGE_ASSISTANCE_SONIFICATION] and
 * [AudioAttributes.CONTENT_TYPE_SONIFICATION] as required so Android XR does not bypass
 * spatialization. Any unavailability, missing [SpatialCapability.SPATIAL_AUDIO] capability, or
 * runtime failure disables spatial playback cleanly so callers fall back silently to stereo
 * [SynthEngine].
 */
class SpatialKeyAudio internal constructor(
  private val context: Context,
  private val sessionProvider: () -> Session?,
  private val poseForKey: (Int) -> Pose?,
  private val backend: Backend = SceneCoreBackend,
) {
  companion object {
    const val PREF_KEY = "spatialKeyAudio"
  }

  /** Kinds of cues supported by spatialized 3D key audio. */
  enum class Cue { PIANO, CHIME, HAND_NUDGE }

  /** Abstraction over SceneCore + AudioTrack so unit tests can verify placement and failure fallback cleanly. */
  internal interface Backend {
    fun hasSpatialAudio(session: Session): Boolean
    fun createAnchor(session: Session): Entity
    fun configureBuilder(session: Session, builder: AudioTrack.Builder, anchor: Entity)
    fun sourceTypeLabel(session: Session, track: AudioTrack): String
    fun startStream(context: Context, session: Session, anchor: Entity): StreamHandle
  }

  internal interface StreamHandle {
    /** [ms] is how long the note is held, as [Synth.noteOn] has it. */
    fun enqueue(pitch: Int, cue: Cue, velocity: Int, ms: Int)
    fun stop()
  }

  private var anchor: Entity? = null
  private var stream: StreamHandle? = null
  private var boundSession: Session? = null
  private var unavailable = false
  private var loggedFirstCue = false
  private var cuesPlaced = 0
  private var fallbacks = 0

  /** True once the anchor entity and spatial audio stream are initialized and ready. */
  val active: Boolean get() = anchor != null && stream != null && !unavailable

  /** Number of cues successfully placed and queued spatially since last open. */
  val placedCount: Int get() = cuesPlaced

  /**
   * Attempts to play a cue of [kind] at [pitch] positioned in 3D space at [anchorMidi]'s aligned
   * key pose. Must be called on the main thread (SceneCore entity poses are main-thread only).
   *
   * @return true if the cue was placed and queued on the spatial track; false if the caller should
   * fall back to the regular stereo [SynthEngine].
   */
  fun play(anchorMidi: Int, pitch: Int, cue: Cue, velocity: Int = Synth.DEFAULT_VELOCITY, ms: Int = Synth.ALONE): Boolean {
    val current = sessionProvider()
    if (current == null) {
      fallbacks++
      return false
    }
    if (boundSession !== current) {
      resetForSession(current)
    }
    if (unavailable) {
      fallbacks++
      return false
    }
    val pose = poseForKey(anchorMidi)
    if (pose == null) {
      fallbacks++
      return false
    }
    if (!ensureStarted(current)) {
      fallbacks++
      return false
    }
    val entity = anchor ?: run {
      fallbacks++
      return false
    }
    val activeStream = stream ?: run {
      fallbacks++
      return false
    }
    return try {
      entity.setPose(pose)
      activeStream.enqueue(pitch, cue, velocity, ms)
      cuesPlaced++
      if (!loggedFirstCue) {
        loggedFirstCue = true
        val label = if (anchorMidi >= 0) Staff.name(anchorMidi) else "keyboard centre"
        DiagLog.log(
          "audio",
          String.format(
            Locale.US,
            "spatial key audio: first cue placed at aligned key %s (%.2f %.2f %.2f m)",
            label,
            pose.translation.x,
            pose.translation.y,
            pose.translation.z,
          ),
        )
      }
      true
    } catch (t: Throwable) {
      DiagLog.log("audio", "spatial key audio failed while placing cue, falling back to stereo synth: ${t.javaClass.simpleName}: ${t.message}")
      markUnavailable()
      fallbacks++
      false
    }
  }

  /** Stops the spatial stream and detaches the anchor entity. Safe to call repeatedly. */
  fun stop() {
    val placed = cuesPlaced
    val fellBack = fallbacks
    val hadStream = stream != null || anchor != null
    try { stream?.stop() } catch (_: Throwable) {}
    stream = null
    try { anchor?.parent = null } catch (_: Throwable) {}
    anchor = null
    if (hadStream && (placed > 0 || fellBack > 0)) {
      DiagLog.log("audio", "spatial key audio closed: $placed cues placed at keys" +
        if (fellBack > 0) ", $fellBack fell back to stereo" else "")
    }
    loggedFirstCue = false
    cuesPlaced = 0
    fallbacks = 0
  }

  /** Resets availability state so a freshly toggled preference or reopened session can try again. */
  fun reset() {
    stop()
    boundSession = null
    unavailable = false
  }

  private fun resetForSession(next: Session) {
    stop()
    boundSession = next
    unavailable = false
  }

  private fun markUnavailable() {
    unavailable = true
    try { stream?.stop() } catch (_: Throwable) {}
    stream = null
    try { anchor?.parent = null } catch (_: Throwable) {}
    anchor = null
  }

  private fun ensureStarted(session: Session): Boolean {
    if (anchor != null && stream != null) return true
    if (unavailable) return false
    return try {
      if (!backend.hasSpatialAudio(session)) {
        DiagLog.log("audio", "spatial key audio unavailable: device does not report SPATIAL_AUDIO capability, using stereo synth")
        markUnavailable()
        return false
      }
      val entity = backend.createAnchor(session)
      anchor = entity
      val handle = backend.startStream(context, session, entity)
      stream = handle
      true
    } catch (t: Throwable) {
      DiagLog.log("audio", "spatial key audio unavailable: ${t.javaClass.simpleName}: ${t.message}, falling back to stereo synth")
      markUnavailable()
      false
    }
  }

  internal object SceneCoreBackend : Backend {
    private class Request(val midi: Int, val kind: Synth.Kind, val velocity: Int, val ms: Int)

    override fun hasSpatialAudio(session: Session): Boolean =
      SpatialCapability.SPATIAL_AUDIO in session.scene.spatialCapabilities

    override fun createAnchor(session: Session): Entity =
      Entity.create(session, "Spatial key audio", Pose(), session.scene.activitySpace)

    override fun configureBuilder(session: Session, builder: AudioTrack.Builder, anchor: Entity) {
      SpatialAudioTrackBuilder.setPointSourceParams(session, builder, PointSourceParams(), anchor)
    }

    override fun sourceTypeLabel(session: Session, track: AudioTrack): String = try {
      SpatialAudioTrack.getSpatialSourceType(session, track).toString()
    } catch (t: Throwable) {
      "unknown (${t.javaClass.simpleName})"
    }

    override fun startStream(context: Context, session: Session, anchor: Entity): StreamHandle {
      val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      val rate = property(am, AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE, 48000).coerceIn(22050, 96000)
      val burst = property(am, AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER, 256).coerceIn(64, 2048)
      val minBytes = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
      val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
      val format = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(rate)
        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
        .build()
      val builder = AudioTrack.Builder()
        .setAudioAttributes(attrs)
        .setAudioFormat(format)
        .setBufferSizeInBytes(maxOf(minBytes, burst * 2 * 8))
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
      configureBuilder(session, builder, anchor)
      val track = builder.build()
      try {
        val sourceType = sourceTypeLabel(session, track)
        val capacity = track.bufferCapacityInFrames
        val target = minOf(capacity, maxOf(burst * 3, rate / 100))
        if (target > 0) track.bufferSizeInFrames = target
        track.play()
        DiagLog.log("audio", "spatial key audio initialized: PointSourceParams ready (sourceType=$sourceType, rate=$rate Hz, burst=$burst)")
      } catch (t: Throwable) {
        try { track.release() } catch (_: Throwable) {}
        throw t
      }

      val queue = ConcurrentLinkedQueue<Request>()
      val alive = AtomicBoolean(true)
      val thread = Thread({
        try {
          Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
          val synth = Synth(rate, Sounds.shared())
          val mix = FloatArray(burst)
          val pcm = ShortArray(burst)
          var closing = false
          while (true) {
            if (!closing && !alive.get()) {
              closing = true
              synth.allOff()
            }
            if (closing && synth.silent()) break
            while (!closing) {
              val req = queue.poll() ?: break
              synth.noteOn(req.midi, req.kind, req.velocity, req.ms)
            }
            synth.render(mix, burst)
            for (i in 0 until burst) pcm[i] = (mix[i] * 32767f).toInt().toShort()
            var offset = 0
            while (offset < pcm.size) {
              val sent = track.write(pcm, offset, pcm.size - offset)
              if (sent <= 0) return@Thread
              offset += sent
            }
          }
          track.stop()
        } catch (_: Throwable) {
          // Never crash on audio errors; stereo SynthEngine remains available.
        } finally {
          try { track.release() } catch (_: Throwable) {}
        }
      }, "spatial-synth")
      thread.isDaemon = true
      thread.start()

      return object : StreamHandle {
        override fun enqueue(pitch: Int, cue: Cue, velocity: Int, ms: Int) {
          if (alive.get()) {
            val kind = when (cue) {
              Cue.PIANO -> Synth.Kind.PIANO
              Cue.CHIME -> Synth.Kind.CHIME
              Cue.HAND_NUDGE -> Synth.Kind.HAND_NUDGE
            }
            queue.add(Request(pitch, kind, velocity, ms))
          }
        }

        override fun stop() {
          alive.set(false)
        }
      }
    }

    private fun property(am: AudioManager?, key: String, fallback: Int): Int = try {
      am?.getProperty(key)?.trim()?.toInt() ?: fallback
    } catch (_: RuntimeException) {
      fallback
    }
  }
}
