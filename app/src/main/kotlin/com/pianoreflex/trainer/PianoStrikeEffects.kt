package com.pianoreflex.trainer

import android.os.SystemClock
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.ExperimentalGltfAnimationApi
import androidx.xr.scenecore.GltfAnimationStartOptions
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.scene
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is shown above a key of a real piano when it is played. Each is one model in assets/studio. */
enum class Strike(val asset: String, val millis: Long, val atOnce: Int) {
  /** A step on the way to an answer: one note of a run, or the first hand of two. */
  STEP("strike_tick", 400, 4),
  /** The prompt answered. */
  RIGHT("strike_ok", 780, 3),
  WRONG("strike_miss", 640, 2),
  /** A milestone, shown around the check: a level gained, a personal best, the daily goal. */
  MILESTONE("strike_star", 1040, 2),
}

/**
 * Blooms the effects above the keys. The models carry their own animation, made by
 * tools/make_strike_effects.py. Where a device will not play it, the whole symbol is moved by hand
 * instead: it lands, lifts and shrinks away, and a wrong note shakes.
 */
@OptIn(ExperimentalGltfAnimationApi::class)
internal class PianoStrikeEffects(
  private val activity: MainActivity,
  private val session: Session,
  private val models: Map<Strike, GltfModel>,
  private val create: (GltfModel) -> GltfModelEntity = { GltfModelEntity.create(session, it) },
) {
  private class Glyph(val entity: GltfModelEntity, val kind: Strike) {
    var midi = -1
    var showing: Job? = null
  }

  // Oldest first, so a fast passage takes over the effect that has been up the longest.
  private val glyphs = mutableListOf<Glyph>()
  private var noted = false
  private var preparing: Job? = null

  /**
   * Builds the effects ahead of time, a little apart. Building one takes long enough to be felt, and
   * left to the first right note of a round it would land on the very moment the answer should appear.
   */
  fun prepare() {
    if (preparing?.isActive == true) return
    preparing = activity.lifecycleScope.launch {
      // Whatever asked for this (the alignment card appearing, say) is drawn first.
      delay(PREPARE_AFTER_MS)
      try {
        // One of each first, so every kind of answer is ready early; then the spares for fast passages.
        for (round in 1..Strike.values().maxOf { it.atOnce }) {
          for (kind in Strike.values()) {
            val model = models[kind] ?: continue
            if (glyphs.count { it.kind == kind } >= minOf(round, kind.atOnce)) continue
            glyphs.add(0, Glyph(create(model).apply { setEnabled(false) }, kind))
            delay(PREPARE_GAP_MS)
          }
        }
        DiagLog.log("studio", "strike effects ready ahead of time, ${glyphs.size} in all")
      } catch (e: CancellationException) {
        throw e
      } catch (e: RuntimeException) {
        // They are still made as they are needed.
        DiagLog.log("studio", "strike effects could not be made ahead of time: $e")
      }
    }
  }

  fun show(midi: Int, at: Pose, kind: Strike) {
    val model = models[kind] ?: return
    val scene = session.scene
    if (kind != Strike.MILESTONE) {
      // An older cross and a fresh check on the same key would read as one muddled symbol.
      for (old in glyphs) if (old.midi == midi && old.kind != Strike.MILESTONE && old.showing?.isActive == true) hide(old)
    }
    val same = glyphs.filter { it.kind == kind }
    // Of the idle ones, the one shown most recently: the device has drawn it before, so it comes up at once.
    val glyph = same.lastOrNull { it.showing?.isActive != true }
      ?: if (same.size < kind.atOnce) Glyph(create(model), kind) else same.first()
    glyphs.remove(glyph)
    glyphs.add(glyph)
    glyph.midi = midi
    glyph.showing?.cancel()

    // The effect is laid out in the room, where up is up, then handed to the scene.
    fun placed(offset: Vector3) = scene.perceptionSpace.transformPoseTo(at.copy(translation = at.translation + offset), scene.activitySpace)
    val base = placed(Vector3.Zero)
    val up = placed(Vector3.Up).translation - base.translation
    val along = placed(at.transformPoint(Vector3.Right) - at.translation).translation - base.translation
    val entity = glyph.entity
    // Out of sight while it is set up. One taken over from an older note is still showing.
    entity.setEnabled(false)
    entity.setPose(base)
    entity.setScale(1f)
    entity.parent = scene.activitySpace
    val clip = try {
      entity.getAnimations().firstOrNull()?.also {
        try { it.stop() } catch (ignored: RuntimeException) { }
        it.start(GltfAnimationStartOptions(shouldLoop = false))
      }
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "strike animation would not start: $e")
      null
    } catch (e: LinkageError) {
      // The animation feature is marked experimental. A device without it still gets the effect, moved by hand.
      DiagLog.log("studio", "strike animation is not offered here: $e")
      null
    }
    if (!noted) {
      noted = true
      DiagLog.log("studio", if (clip != null) "strike effects play their own animation, ${clip.duration.toMillis()} ms for ${kind.asset}"
        else "strike effects are moved by hand, the models offer no animation here")
    }
    glyph.showing = activity.lifecycleScope.launch {
      try {
        if (clip != null) {
          // The device takes a moment to begin the animation it was asked for. Shown before that, the
          // model's resting pose, a complete symbol, would flash up ahead of the bloom.
          delay(SETTLE_MS)
          entity.setEnabled(true)
          // Every part has shrunk away by the end; hide it inside that tail, before the device can reset the pose.
          delay((clip.duration.toMillis().takeIf { it > 0 } ?: kind.millis) - TAIL_MS - SETTLE_MS)
        } else {
          entity.setEnabled(true)
          val began = SystemClock.uptimeMillis()
          val length = kind.millis - TAIL_MS
          while (true) {
            val ms = SystemClock.uptimeMillis() - began
            if (ms >= length) break
            entity.setScale(landing(ms, length))
            val shake = if (kind == Strike.WRONG) shake(ms) else 0f
            val lift = if (kind == Strike.WRONG) 0f else LIFT * easeOut(ms / length.toFloat())
            entity.setPose(base.copy(translation = base.translation + up * lift + along * shake))
            delay(FRAME_MS)
          }
        }
        entity.setEnabled(false)
      } catch (e: CancellationException) {
        // Replaced by a newer note or put away: not a failure.
        throw e
      } catch (e: IllegalStateException) {
        DiagLog.log("studio", "strike effect unavailable: $e")
      }
    }
  }

  private fun hide(glyph: Glyph) {
    glyph.showing?.cancel()
    try { glyph.entity.setEnabled(false) } catch (ignored: IllegalStateException) { }
  }

  /** Puts away whatever is showing, keeping the effects ready for the next note. */
  fun hideAll() = glyphs.forEach(::hide)

  fun clear() {
    preparing?.cancel()
    for (glyph in glyphs) {
      glyph.showing?.cancel()
      try { glyph.entity.parent = null } catch (ignored: IllegalStateException) { }
    }
    glyphs.clear()
  }

  internal companion object {
    /** How long before its end an effect is put away. The models are empty for this long at least. */
    const val TAIL_MS = 60L
    /** How long a model that plays its own animation stays out of sight while the device begins it: about two frames. */
    const val SETTLE_MS = 24L
    const val FRAME_MS = 16L
    const val PREPARE_AFTER_MS = 250L
    const val PREPARE_GAP_MS = 34L
    const val LIFT = .008f

    fun easeOut(x: Float): Float {
      val left = 1f - x.coerceIn(0f, 1f)
      return 1f - left * left * left
    }

    /** Size of a symbol moved by hand: lands a little too big, settles, and shrinks away at the end. */
    fun landing(ms: Long, length: Long): Float {
      val leaving = ((ms - (length - 150f)) / 150f).coerceIn(0f, 1f)
      val arrive = when {
        ms < 90 -> .55f + .60f * easeOut(ms / 90f)
        ms < 170 -> 1.15f - .15f * ((ms - 90) / 80f)
        else -> 1f
      }
      return (arrive * (1f - leaving * leaving * leaving)).coerceAtLeast(.01f)
    }

    /** Metres to one side for a wrong note: a quick shake that dies away. */
    fun shake(ms: Long): Float {
      val since = (ms - 50) / 1000f
      if (since < 0f || since > .36f) return 0f
      val fade = 1f - since / .36f
      return .0032f * sin(2f * PI.toFloat() * 13f * since) * fade * fade
    }
  }
}
