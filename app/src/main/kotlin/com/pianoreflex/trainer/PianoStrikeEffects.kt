package com.pianoreflex.trainer

import android.os.SystemClock
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.ExperimentalGltfAnimationApi
import androidx.xr.scenecore.GltfAnimation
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
  private class Glyph(val entity: GltfModelEntity, val kind: Strike, val clip: GltfAnimation?) {
    var midi = -1
    var showing: Job? = null
  }

  // Oldest first, so a fast passage takes over the effect that has been up the longest.
  private val glyphs = mutableListOf<Glyph>()
  private var noted = false
  private var preparing: Job? = null

  private fun makeGlyph(model: GltfModel, kind: Strike): Glyph {
    val entity = create(model)
    entity.setEnabled(false)
    entity.parent = session.scene.activitySpace
    val clip = try {
      entity.getAnimations().firstOrNull()
    } catch (e: RuntimeException) {
      null
    } catch (e: LinkageError) {
      null
    }
    return Glyph(entity, kind, clip)
  }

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
            glyphs.add(0, makeGlyph(model, kind))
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

  fun show(midi: Int, at: Pose, kind: Strike): Long? {
    val model = models[kind] ?: return null
    val scene = session.scene
    if (kind != Strike.MILESTONE) {
      // An older cross and a fresh check on the same key would read as one muddled symbol.
      for (old in glyphs) if (old.midi == midi && old.kind != Strike.MILESTONE && old.showing?.isActive == true) hide(old)
    }
    val glyph = glyphs.lastOrNull { it.kind == kind && it.showing?.isActive != true }
      ?: if (glyphs.count { it.kind == kind } < kind.atOnce) makeGlyph(model, kind)
         else glyphs.first { it.kind == kind }
    if (glyph.showing?.isActive == true) hide(glyph)
    glyphs.remove(glyph)
    glyphs.add(glyph)
    glyph.midi = midi

    val base = scene.perceptionSpace.transformPoseTo(at, scene.activitySpace)
    val entity = glyph.entity
    entity.setPose(base)
    entity.setScale(1f)
    val clip = try {
      glyph.clip?.also { it.start(PLAY_ONCE) }
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "strike animation would not start: $e")
      null
    } catch (e: LinkageError) {
      null
    }
    // Frame zero is the authored bind pose. Submit the mark in the same call as the scored note.
    entity.setEnabled(true)
    val submittedAt = SystemClock.elapsedRealtime()
    if (!noted) {
      noted = true
      DiagLog.log("studio", if (clip != null) "strike effects play their own animation, ${clip.duration.toMillis()} ms for ${kind.asset}"
        else "strike effects are moved by hand, the models offer no animation here")
    }
    glyph.showing = activity.lifecycleScope.launch {
      try {
        if (clip != null) {
          delay((clip.duration.toMillis().takeIf { it > 0 } ?: kind.millis) - TAIL_MS)
        } else {
          fun offset(v: Vector3) = scene.perceptionSpace.transformPoseTo(at.copy(translation = at.translation + v), scene.activitySpace).translation - base.translation
          val up = if (kind == Strike.WRONG) Vector3.Zero else offset(Vector3.Up)
          val along = if (kind == Strike.WRONG) offset(at.rotation * Vector3.Right) else Vector3.Zero
          val began = SystemClock.uptimeMillis()
          val length = kind.millis - TAIL_MS
          while (true) {
            val ms = SystemClock.uptimeMillis() - began
            if (ms >= length) break
            entity.setScale(landing(ms, length))
            val shake = if (kind == Strike.WRONG) shake(ms) else 0f
            val lift = if (kind == Strike.WRONG) 0f else LIFT * easeOut(ms / length.toFloat())
            entity.setPose(base.copy(translation = base.translation + up * lift + along * shake))
            delay(FALLBACK_FRAME_MS)
          }
        }
        park(glyph)
      } catch (e: CancellationException) {
        // Replaced by a newer note or put away: not a failure.
        throw e
      } catch (e: IllegalStateException) {
        DiagLog.log("studio", "strike effect unavailable: $e")
      }
    }
    return submittedAt
  }

  private fun hide(glyph: Glyph) {
    glyph.showing?.cancel()
    park(glyph)
  }

  private fun park(glyph: Glyph) {
    try { glyph.entity.setEnabled(false) } catch (ignored: IllegalStateException) { }
    // Rewind under cover, including when the pool steals an effect midway through a fast passage.
    try { glyph.clip?.stop() } catch (ignored: RuntimeException) { } catch (ignored: LinkageError) { }
  }

  /** Puts away whatever is showing, keeping the effects ready for the next note. */
  fun hideAll() = glyphs.forEach(::hide)

  fun clear() {
    preparing?.cancel()
    for (glyph in glyphs) {
      hide(glyph)
      try { glyph.entity.parent = null } catch (ignored: IllegalStateException) { }
    }
    glyphs.clear()
  }

  internal companion object {
    /** How long before its end an effect is put away. The models are empty for this long at least. */
    const val TAIL_MS = 60L
    private val PLAY_ONCE = GltfAnimationStartOptions(shouldLoop = false)
    private const val FALLBACK_FRAME_MS = 16L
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
        ms < 90 -> .96f + .19f * easeOut(ms / 90f)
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
