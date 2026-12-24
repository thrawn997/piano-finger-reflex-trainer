package com.pianoreflex.trainer

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.animation.DecelerateInterpolator
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import java.util.Locale

/**
 * Where the app's own window stands in the room. The device puts it wherever the player was looking when
 * the app was opened, at the size of something seen from across a room: neither has anything to do with
 * the piano. Once the player taps More on the console (or a dialog needs the window over the piano),
 * the window unfurls compactly from the top edge of the console's strip, where its card was, hinged gently
 * outward toward the player's eyes so it reads as an attached folio rather than a standalone background screen. It can still be grabbed
 * and moved by hand, and returns to its normal size and place away from the piano.
 *
 * @param keys where the lined-up keys are, in the space they were measured in.
 */
internal class StudioWindow(
  private val session: Session,
  private val keys: () -> KeyboardSpan?,
  private val dockAnchor: () -> Pair<Pose, Float>? = { null }
) {
  private val stand get() = session.scene.mainPanelEntity
  /** Where the device had the window, and how large, before it was first put at the piano. */
  private var own: Pair<Pose, Float>? = null
  private var put: Pose? = null
  private var putScale = 0f
  private var overKeys: Pose? = null
  private var held = false
  private var byHand = false
  private var wanted = false
  private var failure: String? = null
  private var grip: MovableComponent? = null
  private var unfurlAnim: ValueAnimator? = null
  private val clock = Handler(Looper.getMainLooper())
  private val watch = object : Runnable {
    override fun run() {
      settle(animateUnfurl = false)
      clock.postDelayed(this, WATCH_MS)
    }
  }
  private val postCheck = Runnable {
    if (wanted && !moved && unfurlAnim == null) settle(animateUnfurl = false)
  }

  /** At the piano right now, and not where the device had it. */
  val atKeys get() = own != null

  init {
    try {
      val move = MovableComponent.createSystemMovable(session, scaleInZ = false)
      move.addMoveListener(object : EntityMoveListener {
        override fun onMoveStart(entity: Entity, initialInputRay: Ray, initialPose: Pose, initialScale: Float, initialParent: Entity) {
          cancelUnfurl(restoreAlpha = true)
          held = true
        }

        override fun onMoveEnd(entity: Entity, finalInputRay: Ray, finalPose: Pose, finalScale: Float, updatedParent: Entity?) {
          held = false
          byHand = true
          DiagLog.log("studio", String.format(Locale.US, "the app's window moved by hand to %.2f %.2f %.2f m: it is left there until the app comes back into view",
            finalPose.translation.x, finalPose.translation.y, finalPose.translation.z))
          if (!atKeys) return
          // The device stands what it moves upright. It is read from above here: leant back again, where it was put.
          clock.post {
            try {
              val at = now()
              val lean = KeyboardSpan.leaning(at.rotation)
              if (!held && at.rotation.dot(lean).let { it * it } < .9999f) move(Pose(at.translation, lean), currentScale())
            } catch (e: RuntimeException) {
              DiagLog.log("studio", "the app's window could not be leant back where it was put: $e")
            }
          }
        }
      })
      if (stand.addComponent(move)) grip = move else DiagLog.log("studio", "the app's window cannot be moved by hand on this device")
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "the app's window cannot be moved by hand on this device: $e")
    }
  }

  /** Only genuine user drags via [EntityMoveListener] lock auto-anchoring; compositor resets after re-enable do not. */
  private val moved get() = held || byHand

  private fun now() = try { stand.getPose(Space.ACTIVITY) } catch (e: IllegalStateException) { stand.getPose() }

  private fun currentScale() = try { stand.getScale(Space.ACTIVITY) } catch (e: IllegalStateException) { stand.getScale() }

  private fun setAlphaSafe(alpha: Float) {
    try { stand.setAlpha(alpha) } catch (_: RuntimeException) {}
  }

  /** A window that is not in the activity's space is taken at its word about where it is, and put there the same way. */
  private fun move(to: Pose, scale: Float) {
    try {
      stand.setPose(to, Space.ACTIVITY)
      stand.setScale(scale, Space.ACTIVITY)
    } catch (e: IllegalStateException) {
      stand.setPose(to)
      stand.setScale(scale)
    }
  }

  private fun cancelUnfurl(restoreAlpha: Boolean) {
    val anim = unfurlAnim ?: return
    unfurlAnim = null
    anim.cancel()
    if (restoreAlpha) setAlphaSafe(1f)
  }

  /** Forgets where the player put the window: the next time it is settled it is back in its own place. */
  fun home() {
    if (byHand) DiagLog.log("studio", "the app's window back in its own place")
    cancelUnfurl(restoreAlpha = true)
    held = false
    byHand = false
    put = null
    putScale = 0f
    if (wanted) settle(animateUnfurl = false)
  }

  /** Whether the window belongs at the piano now. Where it does not, it goes back to where the device had it. */
  fun stand(atPiano: Boolean) {
    clock.removeCallbacks(watch)
    clock.removeCallbacks(postCheck)
    wanted = atPiano
    if (atPiano) {
      settle(animateUnfurl = own == null)
      clock.postDelayed(watch, WATCH_MS)
    } else {
      release()
    }
  }

  private fun anchor(): Pair<Pose, Float>? {
    val scene = session.scene
    return dockAnchor() ?: overKeys?.let { scene.perceptionSpace.transformPoseTo(it, scene.activitySpace) to 1f }
  }

  /** The pose above the strip at [console], tilted gently outward by [tiltDeg] about the strip's top edge. */
  private fun hingedPose(console: Pose, dockScale: Float, height: Float, scale: Float, tiltDeg: Float): Pose {
    val hinge = console.translation + console.rotation * Vector3(0f, (SpatialDock.STRIP_HEIGHT / 2 + GAP) * dockScale, 0f)
    val rot = console.rotation * Quaternion.fromAxisAngle(Vector3.Right, tiltDeg)
    return Pose(hinge + rot * Vector3(0f, height * scale / 2f, 0f), rot)
  }

  private fun settle(animateUnfurl: Boolean) {
    try {
      if (unfurlAnim != null) return
      keys()?.let { overKeys = it.standPose }
      if (put != null && moved) return
      val window = stand
      val (console, dockScale) = anchor() ?: return
      val scale = (WIDTH * dockScale / window.size.width).coerceIn(.3f, 3f)
      val at = hingedPose(console, dockScale, window.size.height, scale, UNFURL_TILT_DEG)
      val actualPose = now()
      val actualScale = currentScale()
      val was = put
      if (was != null && (was.translation - at.translation).length < SAME &&
        was.rotation.dot(at.rotation).let { it * it } > .9999f &&
        kotlin.math.abs(putScale - scale) < .002f &&
        (actualPose.translation - at.translation).length < SAME &&
        actualPose.rotation.dot(at.rotation).let { it * it } > .9999f &&
        kotlin.math.abs(actualScale - scale) < .005f) return
      val opening = own == null
      if (opening) {
        own = actualPose to actualScale
        DiagLog.log("studio", String.format(Locale.US, "the app's window unfurling over the console at the piano: %.2f %.2f %.2f m, %.2f by %.2f m",
          at.translation.x, at.translation.y, at.translation.z, window.size.width * scale, window.size.height * scale))
      }
      if (opening && animateUnfurl && ValueAnimator.areAnimatorsEnabled()) {
        playUnfurl(console, dockScale, window.size.height, scale, at)
      } else {
        move(at, scale)
        setAlphaSafe(1f)
        put = at
        putScale = scale
        if (opening) {
          clock.removeCallbacks(postCheck)
          clock.postDelayed(postCheck, POST_CHECK_MS)
        }
      }
      failure = null
    } catch (e: RuntimeException) {
      if (failure != e.toString()) DiagLog.log("studio", "the app's window could not be put at the piano: $e")
      failure = e.toString()
    }
  }

  private fun playUnfurl(initialConsole: Pose, initialDockScale: Float, height: Float, targetScale: Float, targetPose: Pose) {
    cancelUnfurl(restoreAlpha = false)
    fun frame(t: Float) {
      val (liveConsole, liveDockScale) = anchor() ?: (initialConsole to initialDockScale)
      val finalScale = (WIDTH * liveDockScale / stand.size.width).coerceIn(.3f, 3f)
      val curScale = finalScale * (UNFURL_START_SCALE + (1f - UNFURL_START_SCALE) * t)
      val curTilt = UNFURL_TILT_DEG - UNFURL_SWEEP_DEG * (1f - t)
      move(hingedPose(liveConsole, liveDockScale, height, curScale, curTilt), curScale)
      setAlphaSafe(UNFURL_START_ALPHA + (1f - UNFURL_START_ALPHA) * t)
    }
    // Pin immediately at the dock hinge on frame 0 so the full-size background window never flashes.
    frame(0f)
    put = targetPose
    putScale = targetScale
    val anim = ValueAnimator.ofFloat(0f, 1f).apply {
      duration = UNFURL_MS
      interpolator = DecelerateInterpolator(1.8f)
      addUpdateListener {
        if (unfurlAnim !== this || !wanted || moved) return@addUpdateListener
        try { frame(it.animatedValue as Float) } catch (_: RuntimeException) {}
      }
      addListener(object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
          if (unfurlAnim !== animation) return
          unfurlAnim = null
          if (!wanted || moved) {
            setAlphaSafe(1f)
            return
          }
          try {
            val (liveConsole, liveDockScale) = anchor() ?: (initialConsole to initialDockScale)
            val finalScale = (WIDTH * liveDockScale / stand.size.width).coerceIn(.3f, 3f)
            val finalPose = hingedPose(liveConsole, liveDockScale, height, finalScale, UNFURL_TILT_DEG)
            move(finalPose, finalScale)
            setAlphaSafe(1f)
            put = finalPose
            putScale = finalScale
            clock.removeCallbacks(postCheck)
            clock.postDelayed(postCheck, POST_CHECK_MS)
          } catch (_: RuntimeException) {
            setAlphaSafe(1f)
          }
        }
      })
    }
    unfurlAnim = anim
    anim.start()
  }

  private fun release() {
    cancelUnfurl(restoreAlpha = true)
    clock.removeCallbacks(postCheck)
    val (pose, scale) = own ?: return
    own = null
    put = null
    putScale = 0f
    held = false
    byHand = false
    try {
      move(pose, scale)
      setAlphaSafe(1f)
      DiagLog.log("studio", "the app's window back where the device had it")
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "the app's window could not be put back where the device had it: $e")
    }
  }

  fun close() {
    clock.removeCallbacks(watch)
    clock.removeCallbacks(postCheck)
    wanted = false
    release()
    try {
      grip?.let { stand.removeComponent(it) }
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "the app's window could not be let go of: $e")
    }
    grip = null
  }

  companion object {
    /** How wide the unfolded menu folio is at the piano: snugger than a standalone window, paired to the mini dock. */
    const val WIDTH = .38f
    /** Tight seam between the top rim of the mini dock and the hinge of the unfolded menu. */
    const val GAP = .012f
    /** Gentle outward tilt (degrees around local +X) so the unfolded folio angles ergonomically toward eye level. */
    const val UNFURL_TILT_DEG = 10f
    /** Degrees swept open from behind the dock hinge during the unfurl animation. */
    const val UNFURL_SWEEP_DEG = 24f
    const val UNFURL_MS = 220L
    private const val UNFURL_START_SCALE = .45f
    private const val UNFURL_START_ALPHA = .18f
    private const val POST_CHECK_MS = 100L
    private const val WATCH_MS = 500L
    private const val SAME = .004f
  }
}
