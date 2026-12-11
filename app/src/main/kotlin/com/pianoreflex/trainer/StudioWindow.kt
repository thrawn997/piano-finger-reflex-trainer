package com.pianoreflex.trainer

import android.os.Handler
import android.os.Looper
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import java.util.Locale

/**
 * Where the app's own window stands in the room. The device puts it wherever the player was looking when
 * the app was opened, at the size of something seen from across a room: neither has anything to do with
 * the piano. Once the keys are lined up and a real piano is played, the window stands just over the
 * console at the back of the piano instead, facing the player and at a size for half a metre away. It can
 * be taken hold of and put somewhere else, and is then left there until the app comes back into view.
 * Away from the piano it is back where the device had it.
 *
 * @param keys where the lined-up keys are, in the space they were measured in.
 */
internal class StudioWindow(private val session: Session, private val keys: () -> KeyboardSpan?) {
  private val stand get() = session.scene.mainPanelEntity
  /** Where the device had the window, and how large, before it was first put at the piano. */
  private var own: Pair<Pose, Float>? = null
  private var put: Pose? = null
  private var overKeys: Pose? = null
  private var held = false
  private var byHand = false
  private var wanted = false
  private var interactive = true
  private var failure: String? = null
  private var grip: MovableComponent? = null
  private val clock = Handler(Looper.getMainLooper())
  private val watch = object : Runnable {
    override fun run() {
      settle()
      clock.postDelayed(this, WATCH_MS)
    }
  }

  /** At the piano right now, and not where the device had it. */
  val atKeys get() = own != null

  /** Disables or restores moving the window by hand when kept enabled transparently behind the Material console. */
  fun setInteractive(on: Boolean) {
    if (on == interactive) return
    interactive = on
    val move = grip ?: return
    try {
      if (on) stand.addComponent(move) else stand.removeComponent(move)
    } catch (_: RuntimeException) {
    }
  }

  init {
    try {
      val move = MovableComponent.createSystemMovable(session, scaleInZ = false)
      move.addMoveListener(object : EntityMoveListener {
        override fun onMoveStart(entity: Entity, initialInputRay: Ray, initialPose: Pose, initialScale: Float, initialParent: Entity) {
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
              if (!held && at.rotation.dot(lean).let { it * it } < .9999f) move(Pose(at.translation, lean), try { stand.getScale(Space.ACTIVITY) } catch (e: IllegalStateException) { stand.getScale() })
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

  private val moved get() = held || byHand || put?.let { (now().translation - it.translation).length > MOVED } == true

  private fun now() = try { stand.getPose(Space.ACTIVITY) } catch (e: IllegalStateException) { stand.getPose() }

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

  /** Forgets where the player put the window: the next time it is settled it is back in its own place. */
  fun home() {
    if (byHand || put != null && moved) DiagLog.log("studio", "the app's window back in its own place")
    held = false
    byHand = false
    put = null
    if (wanted) settle()
  }

  /** Whether the window belongs at the piano now. Where it does not, it goes back to where the device had it. */
  fun stand(atPiano: Boolean) {
    clock.removeCallbacks(watch)
    wanted = atPiano
    if (atPiano) watch.run() else release()
  }

  private fun settle() {
    try {
      keys()?.let { overKeys = it.standPose }
      val over = overKeys ?: return
      if (put != null && moved) return
      val window = stand
      val scene = session.scene
      val scale = (WIDTH / window.size.width).coerceIn(.3f, 3f)
      val console = scene.perceptionSpace.transformPoseTo(over, scene.activitySpace)
      // Over the console, in the same plane and with the same lean: read together, as one thing.
      val up = SpatialDock.HEIGHT / 2 + GAP + window.size.height * scale / 2
      val at = Pose(console.translation + console.rotation * Vector3(0f, up, 0f), console.rotation)
      val was = put
      if (was != null && (was.translation - at.translation).length < SAME && was.rotation.dot(at.rotation).let { it * it } > .9999f) return
      if (own == null) {
        own = now() to try { window.getScale(Space.ACTIVITY) } catch (e: IllegalStateException) { window.getScale() }
        DiagLog.log("studio", String.format(Locale.US, "the app's window over the console at the piano: %.2f %.2f %.2f m, %.2f by %.2f m",
          at.translation.x, at.translation.y, at.translation.z, window.size.width * scale, window.size.height * scale))
      }
      move(at, scale)
      put = at
      failure = null
    } catch (e: RuntimeException) {
      if (failure != e.toString()) DiagLog.log("studio", "the app's window could not be put at the piano: $e")
      failure = e.toString()
    }
  }

  private fun release() {
    val (pose, scale) = own ?: return
    own = null
    put = null
    held = false
    byHand = false
    try {
      move(pose, scale)
      DiagLog.log("studio", "the app's window back where the device had it")
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "the app's window could not be put back where the device had it: $e")
    }
  }

  fun close() {
    clock.removeCallbacks(watch)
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
    /** How wide the window is at the piano: a little wider than the console under it. */
    const val WIDTH = .42f
    const val GAP = .02f
    private const val WATCH_MS = 500L
    private const val MOVED = .02f
    private const val SAME = .004f
  }
}
