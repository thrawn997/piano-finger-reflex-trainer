package com.pianoreflex.trainer

import android.view.View
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.SpatialPointerComponent
import androidx.xr.scenecore.SpatialPointerIcon

/**
 * A panel for something that is only looked at: with no corners and no pointer on it, not up yet, and with as
 * many pixels as the picture is worth. Left to itself the device gives it more, and they all have to be drawn.
 *
 * @param size in metres, and [perMetre] how many pixels each of those gets.
 */
internal fun picturePanel(session: Session, view: View, size: FloatSize2d, perMetre: Float, name: String, parent: Entity,
  pose: Pose = Pose.Identity, log: (String) -> Unit): PanelEntity =
  PanelEntity.create(session, view, size, name, pose, parent).apply {
    setEnabled(false)
    val before = sizeInPixels
    resizePicture(size, perMetre) { log("the $name panel keeps its own pixels: $it") }
    rounded(0f)
    try {
      // Said once it belongs to the panel: on joining one it goes back to the device's own.
      SpatialPointerComponent.create(session).let { if (addComponent(it)) it.spatialPointerIcon = SpatialPointerIcon.NONE }
    } catch (e: RuntimeException) {
      log("the $name panel keeps the device's pointer: $e")
    }
    log("the $name panel is up: ${sizeInPixels.width} by ${sizeInPixels.height} pixels, ${before.width} by ${before.height} left to the device")
  }

/** Makes it [size] metres with [perMetre] pixels in each. */
internal fun PanelEntity.resizePicture(size: FloatSize2d, perMetre: Float, failed: (RuntimeException) -> Unit) {
  try {
    sizeInPixels = IntSize2d((size.width * perMetre).toInt(), (size.height * perMetre).toInt())
    setScale(size.width / this.size.width)
  } catch (e: RuntimeException) {
    failed(e)
  }
}
