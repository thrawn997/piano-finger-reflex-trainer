package com.pianoreflex.trainer

import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.scene
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Two simultaneous notes can bloom independently. Reuse the oldest glyph during fast passages. */
internal class PianoStrikeEffects(
  private val activity: MainActivity,
  private val session: Session,
  private val correct: GltfModel?,
  private val miss: GltfModel?,
) {
  private class Glyph(val entity: GltfModelEntity, val model: GltfModel) {
    var midi = -1
    var animation: Job? = null
  }
  private val glyphs = mutableListOf<Glyph>()

  fun show(midi: Int, at: Pose, ok: Boolean) {
    val model = (if (ok) correct else miss) ?: return
    val scene = session.scene
    // An older cross and a fresh check on the same key would read as one ambiguous symbol.
    for (old in glyphs.filter { it.midi == midi && it.animation?.isActive == true }) {
      old.animation?.cancel()
      old.entity.setEnabled(false)
    }
    val matches = glyphs.filter { it.model === model }
    val glyph = matches.firstOrNull { it.animation?.isActive != true } ?: if (matches.size < 2) {
      Glyph(GltfModelEntity.create(session, model), model)
    } else matches.first()
    glyphs.remove(glyph)
    glyphs.add(glyph)
    glyph.midi = midi
    glyph.animation?.cancel()
    val base = scene.perceptionSpace.transformPoseTo(at, scene.activitySpace)
    val end = scene.perceptionSpace.transformPoseTo(at.copy(translation = at.translation + Vector3.Up * .012f), scene.activitySpace)
    glyph.entity.setPose(base)
    glyph.entity.setScale(.8f)
    glyph.entity.parent = scene.activitySpace
    glyph.entity.setEnabled(true)
    glyph.animation = activity.lifecycleScope.launch {
      try {
        for (frame in 1..14) {
          delay(30)
          val t = frame / 14f
          glyph.entity.setPose(base.copy(translation = base.translation + (end.translation - base.translation) * t))
          val scale = when (frame) {
            in 1..3 -> .8f + frame * .12f
            in 4..10 -> 1.12f
            else -> 1.12f - (frame - 10) * .22f
          }
          glyph.entity.setScale(scale)
        }
        glyph.entity.setEnabled(false)
      } catch (e: IllegalStateException) {
        DiagLog.log("studio", "strike animation unavailable: $e")
      }
    }
  }

  fun clear() {
    for (glyph in glyphs) {
      glyph.animation?.cancel()
      try { glyph.entity.parent = null } catch (_: IllegalStateException) { }
    }
    glyphs.clear()
  }
}
