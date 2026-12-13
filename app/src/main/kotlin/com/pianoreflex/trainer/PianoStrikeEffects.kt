package com.pianoreflex.trainer

import android.animation.ValueAnimator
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
  STEP("strike_tick", 440, 4),
  /** The prompt answered. */
  RIGHT("strike_ok", 1000, 4),
  WRONG("strike_miss", 900, 2),
  /** The right key played with the hand that was not asked for: the hand that was, waving. */
  HAND_LEFT("strike_hand_left", 900, 1),
  HAND_RIGHT("strike_hand_right", 900, 1),
  /** The right key played with a finger that was not asked for: the hand held still, the finger that was asked for lit and tapping. */
  FINGER_LEFT_1("strike_finger_left_1", 900, 1),
  FINGER_LEFT_2("strike_finger_left_2", 900, 1),
  FINGER_LEFT_3("strike_finger_left_3", 900, 1),
  FINGER_LEFT_4("strike_finger_left_4", 900, 1),
  FINGER_LEFT_5("strike_finger_left_5", 900, 1),
  FINGER_RIGHT_1("strike_finger_right_1", 900, 1),
  FINGER_RIGHT_2("strike_finger_right_2", 900, 1),
  FINGER_RIGHT_3("strike_finger_right_3", 900, 1),
  FINGER_RIGHT_4("strike_finger_right_4", 900, 1),
  FINGER_RIGHT_5("strike_finger_right_5", 900, 1),
  /** A milestone, shown around the check: a level gained, a personal best, the daily goal. */
  MILESTONE("strike_star", 1300, 2);

  companion object {
    /** The symbol for a finger, 1 for the thumb to 5 for the little finger, or null for a number that is no finger. */
    fun finger(right: Boolean, finger: Int): Strike? =
      if (finger in 1..5) values()[(if (right) FINGER_RIGHT_1 else FINGER_LEFT_1).ordinal + finger - 1] else null
  }
}

/**
 * What lies on the played key itself: a slab of light the shape of the key top, one model each in
 * assets/studio. They are drawn for full-sized keys and scaled to the keys that were measured; the
 * ones for black keys are drawn a step back from the measured line and higher, where a black key is.
 */
enum class KeyLight(val asset: String) {
  WHITE_OK("key_white_ok"), WHITE_BAD("key_white_bad"), BLACK_OK("key_black_ok"), BLACK_BAD("key_black_bad"),
  /** The right key with the wrong hand, in amber. A black key is never the right one, so there is no such light for it. */
  WHITE_HAND("key_white_hand");

  val wrong get() = this == WHITE_BAD || this == BLACK_BAD
  /** How many of this light can be up together: one answer at a time is judged for its hand. */
  val atOnce get() = if (this == WHITE_HAND) 1 else PianoStrikeEffects.LIGHTS_AT_ONCE

  companion object {
    fun of(black: Boolean, right: Boolean) = if (black) (if (right) BLACK_OK else BLACK_BAD) else if (right) WHITE_OK else WHITE_BAD
  }
}

/**
 * Marks the key that was played: a light on the key itself, and a symbol blooming above it. The
 * symbols carry their own animation, made by tools/make_strike_effects.py. Where a device will not
 * play it, or will only take the symbol standing still, the whole symbol is moved by hand instead:
 * it lands, lifts and shrinks away, and a wrong note shakes.
 */
@OptIn(ExperimentalGltfAnimationApi::class)
internal class PianoStrikeEffects(
  private val activity: MainActivity,
  private val session: Session,
  initialModels: Map<Strike, GltfModel>,
  private val lights: Map<KeyLight, GltfModel> = emptyMap(),
  /** How long after these are set up, which is as the studio opens, before any is built ahead of time. */
  quietMs: Long = 0L,
  private val create: (GltfModel) -> GltfModelEntity = { GltfModelEntity.create(session, it) },
) {
  private val models = initialModels.toMutableMap()
  /**
   * On the glasses, building these in the first second or two after the studio opened closed the app
   * with a crash in native code, every time; built later they never have. So none is built before this.
   */
  private val quietUntil = SystemClock.uptimeMillis() + quietMs

  fun addModel(kind: Strike, model: GltfModel) {
    models[kind] = model
  }

  private class Glyph(val entity: GltfModelEntity, val kind: Strike, val clip: GltfAnimation?) {
    var midi = -1
    var showing: Job? = null
  }

  private class Slab(val entity: GltfModelEntity, val kind: KeyLight) {
    var midi = -1
    var showing: Job? = null
  }

  // Oldest first, so a fast passage takes over the effect that has been up the longest.
  private val glyphs = mutableListOf<Glyph>()
  private val slabs = mutableListOf<Slab>()
  // What has been said in the diagnostic log already: each once, so a round does not fill it.
  private val noted = mutableSetOf<Any>()
  private var preparing: Job? = null

  private fun makeSlab(model: GltfModel, kind: KeyLight): Slab {
    val entity = create(model)
    entity.setEnabled(false)
    entity.parent = session.scene.activitySpace
    return Slab(entity, kind)
  }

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
      val wait = quietUntil - SystemClock.uptimeMillis()
      if (wait > 0) {
        DiagLog.log("studio", "strike effects: not made for another $wait ms, while the studio settles")
        delay(wait)
      }
      try {
        // Said before the first is made: a log that ends here ended in the making.
        DiagLog.log("studio", "strike effects: making them ahead of time, ${glyphs.size} symbols and ${slabs.size} key lights so far")
        // One of each first, so every kind of answer is ready early; then the spares for fast passages.
        for (round in 1..maxOf(LIGHTS_AT_ONCE, Strike.values().maxOf { it.atOnce })) {
          for (kind in KeyLight.values()) {
            val model = lights[kind] ?: continue
            if (slabs.count { it.kind == kind } >= minOf(round, kind.atOnce)) continue
            DiagLog.log("studio", "strike effects: making key light ${kind.asset}")
            slabs.add(0, makeSlab(model, kind))
            delay(PREPARE_GAP_MS)
          }
          for (kind in Strike.values()) {
            val model = models[kind] ?: continue
            if (glyphs.count { it.kind == kind } >= minOf(round, kind.atOnce)) continue
            DiagLog.log("studio", "strike effects: making symbol ${kind.asset}")
            glyphs.add(0, makeGlyph(model, kind))
            delay(PREPARE_GAP_MS)
          }
        }
        DiagLog.log("studio", "strike effects ready ahead of time, ${glyphs.size} symbols and ${slabs.size} key lights")
      } catch (e: CancellationException) {
        throw e
      } catch (e: RuntimeException) {
        // They are still made as they are needed.
        DiagLog.log("studio", "strike effects could not be made ahead of time: $e")
      }
    }
  }

  /**
   * Lights the key itself, at once: steadily for a right note, in a double blink for a wrong one,
   * and steadily for longer in amber when the note was right but the hand was not.
   * @param scale the size of the measured keys beside the full-sized ones the lights are drawn for
   * @param brief a step on the way to an answer, which the next step follows quickly
   */
  fun light(midi: Int, at: Pose, scale: Float, kind: KeyLight, brief: Boolean = false) {
    val model = lights[kind]
    if (model == null) {
      if (noted.add(kind)) DiagLog.log("studio", "no key light to show: ${kind.asset} was left out")
      return
    }
    val scene = session.scene
    // A key shows one verdict at a time.
    for (old in slabs) if (old.midi == midi && old.showing?.isActive == true) hide(old)
    val same = slabs.filter { it.kind == kind }
    val slab = same.lastOrNull { it.showing?.isActive != true }
      ?: if (same.size < kind.atOnce) makeSlab(model, kind) else same.first()
    slabs.remove(slab)
    slabs.add(slab)
    slab.midi = midi
    slab.showing?.cancel()
    val entity = slab.entity
    if (entity.parent != scene.activitySpace) entity.parent = scene.activitySpace
    entity.setPose(scene.perceptionSpace.transformPoseTo(at, scene.activitySpace))
    entity.setScale(scale)
    // Nothing in it moves, so there is nothing to wait for: it is up in the frame that scored the note.
    entity.setEnabled(true)
    if (noted.add(kind)) DiagLog.log("studio", "key light ${kind.asset} shown on note $midi, keys at %.2f of full size".format(scale))
    slab.showing = activity.lifecycleScope.launch {
      try {
        if (kind.wrong && ValueAnimator.areAnimatorsEnabled()) {
          delay(BLINK_MS)
          entity.setEnabled(false)
          delay(BLINK_GAP_MS)
          entity.setEnabled(true)
          delay(WRONG_LIGHT_MS - BLINK_MS - BLINK_GAP_MS)
        } else {
          delay(when {
            kind.wrong -> WRONG_LIGHT_MS
            kind == KeyLight.WHITE_HAND -> HAND_LIGHT_MS
            brief -> STEP_LIGHT_MS
            else -> RIGHT_LIGHT_MS
          })
        }
        entity.setEnabled(false)
      } catch (e: CancellationException) {
        throw e
      } catch (e: IllegalStateException) {
        DiagLog.log("studio", "key light unavailable: $e")
      }
    }
  }

  fun show(midi: Int, at: Pose, kind: Strike): Long? {
    val model = models[kind]
    if (model == null) {
      if (noted.add(kind)) DiagLog.log("studio", "no symbol to show: ${kind.asset} was left out")
      return null
    }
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
    entity.setScale(SCALE)
    val animate = ValueAnimator.areAnimatorsEnabled()
    val clip = if (!animate) null else try {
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
    if (noted.add(kind)) {
      val effect = when {
        !animate -> "steady symbol"
        clip != null -> "model animation, ${clip.duration.toMillis()} ms"
        else -> "fallback animation"
      }
      DiagLog.log("studio", "${kind.asset} shown on note $midi, $effect")
    }
    glyph.showing = activity.lifecycleScope.launch {
      try {
        if (!animate) {
          delay(kind.millis - TAIL_MS)
        } else if (clip != null) {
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
            entity.setScale(SCALE * landing(ms, length))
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

  private fun hide(slab: Slab) {
    slab.showing?.cancel()
    try { slab.entity.setEnabled(false) } catch (ignored: IllegalStateException) { }
  }

  /** Puts away whatever is showing, keeping the effects ready for the next note. */
  fun hideAll() {
    glyphs.forEach(::hide)
    slabs.forEach(::hide)
  }

  fun clear() {
    preparing?.cancel()
    for (glyph in glyphs) {
      hide(glyph)
      try { glyph.entity.parent = null } catch (ignored: IllegalStateException) { }
    }
    for (slab in slabs) {
      slab.showing?.cancel()
      try { slab.entity.parent = null } catch (ignored: IllegalStateException) { }
    }
    glyphs.clear()
    slabs.clear()
  }

  internal companion object {
    /** How long before its end an effect is put away. The models are empty for this long at least. */
    const val TAIL_MS = 60L
    private val PLAY_ONCE = GltfAnimationStartOptions(shouldLoop = false)
    private const val FALLBACK_FRAME_MS = 16L
    /** How long a key stays lit for a right note, for a step on the way to one, and for a wrong note in all. */
    const val RIGHT_LIGHT_MS = 480L
    const val STEP_LIGHT_MS = 240L
    const val WRONG_LIGHT_MS = 720L
    /** The amber of a wrong hand takes over from the green of the right note, and stays long enough to be told from it. */
    const val HAND_LIGHT_MS = 860L
    /** A wrong note's light comes on, goes out for a moment and comes back: the blink of something refused. */
    const val BLINK_MS = 130L
    const val BLINK_GAP_MS = 70L
    /** Lights of one kind up at the same time: the notes of a run follow each other this closely. */
    const val LIGHTS_AT_ONCE = 3
    const val PREPARE_AFTER_MS = 250L
    /** Shorter than the studio takes to be thought safely open, so a crash in the building is still laid at its door. */
    const val QUIET_MS = 5000L
    const val PREPARE_GAP_MS = 34L
    const val LIFT = .012f
    /**
     * How much larger than drawn the symbols are shown. They were drawn to be read at the fingertip; they
     * are shown up the key now, past the hand, and are to be seen without being looked for.
     */
    const val SCALE = 1.5f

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
      if (since < 0f || since > .50f) return 0f
      val fade = 1f - since / .50f
      return .0056f * sin(2f * PI.toFloat() * 12f * since) * fade * fade
    }
  }
}
