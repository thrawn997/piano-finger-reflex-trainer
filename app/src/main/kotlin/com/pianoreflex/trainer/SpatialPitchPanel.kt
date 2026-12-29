package com.pianoreflex.trainer

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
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
 * Movable floating XR panel displaying live hummed pitch beside the piano console (on the left,
 * mirroring [DeviceQuestionPanel] on the right) or beside the main app window when the console is
 * not shown. Dragging it anywhere in the room keeps it there until [home] is called.
 */
internal class SpatialPitchPanel(
  private val activity: MainActivity,
  private val session: Session,
  private val monitor: HumPitchMonitor,
  private val onClose: () -> Unit,
) {
  private val host: StudioHost = activity.studioHost()
  private val clock = Handler(Looper.getMainLooper())
  private var panel: StudioPanel? = null
  private var held = false
  private var byHand = false
  private var tappedAt = -TAP_GAP_MS
  var shown = false
    private set

  private fun ensurePanel(): PanelEntity {
    panel?.let { return it.entity }
    val created = StudioPanel(
      activity,
      session,
      "Hum pitch monitor",
      FloatSize2d(WIDTH, HEIGHT),
      UNITS,
      Pose(),
      session.scene.activitySpace,
      CORNER_RADIUS,
    ) {
      PitchMonitorCard(monitor.snapshot, ::closeClicked, compact = false)
    }
    try {
      val grip = MovableComponent.createSystemMovable(session, scaleInZ = false)
      grip.addMoveListener(object : EntityMoveListener {
        override fun onMoveStart(entity: Entity, initialInputRay: Ray, initialPose: Pose, initialScale: Float, initialParent: Entity) {
          held = true
        }

        override fun onMoveEnd(entity: Entity, finalInputRay: Ray, finalPose: Pose, finalScale: Float, updatedParent: Entity?) {
          held = false
          byHand = true
          DiagLog.log("pitch", String.format(Locale.US, "hum pitch panel moved by hand to %.2f %.2f %.2f m",
            finalPose.translation.x, finalPose.translation.y, finalPose.translation.z))
          clock.post {
            try {
              val at = created.entity.getPose()
              val lean = KeyboardSpan.leaning(at.rotation)
              if (!held && at.rotation.dot(lean).let { it * it } < .9999f) {
                created.entity.setPose(Pose(at.translation, lean))
              }
            } catch (e: RuntimeException) {
              DiagLog.log("pitch", "hum pitch panel could not be leant back: $e")
            }
          }
        }
      })
      created.entity.addComponent(grip)
    } catch (e: RuntimeException) {
      DiagLog.log("pitch", "hum pitch panel cannot be moved by hand on this device: $e")
    }
    panel = created
    return created.entity
  }

  /** Shows and places the panel to the left of the dock or main window (unless moved by hand). */
  fun show(dockAnchor: Pair<Pose, Float>?, stand: PanelEntity) {
    val entity = ensurePanel()
    if (!held && !byHand) place(entity, dockAnchor, stand)
    try {
      entity.setEnabled(true)
    } catch (e: RuntimeException) {
      DiagLog.log("pitch", "could not show hum pitch panel: $e")
    }
    shown = true
  }

  private fun place(entity: PanelEntity, dockAnchor: Pair<Pose, Float>?, stand: PanelEntity) {
    try {
      if (dockAnchor != null) {
        val (dockPose, dockScale) = dockAnchor
        entity.setPose(poseBesideDock(dockPose, dockScale))
        entity.setScale(dockScale)
      } else {
        val (standPose, standScale) = try {
          stand.getPose(Space.ACTIVITY) to stand.getScale(Space.ACTIVITY)
        } catch (_: IllegalStateException) {
          stand.getPose() to stand.getScale()
        }
        entity.setPose(poseBesideWindow(standPose, stand.size.width, standScale))
        entity.setScale(standScale)
      }
    } catch (e: RuntimeException) {
      DiagLog.log("pitch", "could not place hum pitch panel: $e")
    }
  }

  fun home() {
    byHand = false
  }

  fun closeClicked(): Boolean {
    if (!shown) return false
    val now = SystemClock.elapsedRealtime()
    val taps = PanelTaps.of(activity)
    if (now - tappedAt in 0 until TAP_GAP_MS || taps.stray(this)) return false
    tappedAt = now
    taps.taken(this)
    host.uiTick(0)
    hide()
    onClose()
    return true
  }

  fun hide() {
    shown = false
    try {
      panel?.entity?.setEnabled(false)
    } catch (e: RuntimeException) {
      DiagLog.log("pitch", "could not hide hum pitch panel: $e")
    }
  }

  fun close() {
    shown = false
    held = false
    byHand = false
    clock.removeCallbacksAndMessages(null)
    panel?.close()
    panel = null
  }

  companion object {
    const val UNITS = 420f
    const val PANEL_UNITS = 280f
    const val WIDTH = .210f
    const val HEIGHT = WIDTH * PANEL_UNITS / UNITS
    const val SIDE_GAP = .024f
    const val TURN_IN_DEG = 14f
    const val WINDOW_TURN_IN_DEG = 18f
    const val CORNER_RADIUS = .011f
    const val TAP_GAP_MS = 350L

    /** Places the panel cleanly to the left of the console dock, mirroring [DeviceQuestionPanel]. */
    fun poseBesideDock(dockPose: Pose, dockScale: Float): Pose {
      val leftOffset = -(SpatialDock.WIDTH / 2f + SIDE_GAP + WIDTH / 2f) * dockScale
      val middle = (SpatialDock.HEIGHT - SpatialDock.STRIP_HEIGHT) / 2f
      val localOffset = Vector3(leftOffset, (middle + .012f) * dockScale, .025f * dockScale)
      val rot = dockPose.rotation * Quaternion.fromEulerAngles(0f, TURN_IN_DEG, 0f)
      return Pose(dockPose.translation + dockPose.rotation * localOffset, rot)
    }

    /** Places the panel cleanly to the left of the app window when the console dock is not shown. */
    fun poseBesideWindow(standPose: Pose, standWidth: Float, standScale: Float): Pose {
      val localOffset = Vector3(-(standWidth / 2f + SIDE_GAP + WIDTH / 2f) * standScale, 0f, .08f * standScale)
      val rot = standPose.rotation * Quaternion.fromEulerAngles(0f, WINDOW_TURN_IN_DEG, 0f)
      return Pose(standPose.translation + standPose.rotation * localOffset, rot)
    }
  }
}
