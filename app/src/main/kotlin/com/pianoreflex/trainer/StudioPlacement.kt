package com.pianoreflex.trainer

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.Scene
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Where the virtual piano and what stands beside it go: by the prompt panel, or under the player's hands. */
internal object StudioPlacement {
  /** Drawn, the white keys are 46 mm apart, twice a real piano's. Under the hands they are shown at 30 mm. */
  const val TOUCH_SCALE = .66f

  /** One key of the virtual keyboard: which note it is and where it sits on the case. */
  class KeySlot(val semitone: Int, val at: Vector3, val white: Boolean)

  /** The keys in the order they are built: each white key, followed by the black key to its right where there is one. */
  fun keySlots(): List<KeySlot> = buildList {
    for (index in 0 until StudioKeys.WHITE_COUNT) {
      val semitone = StudioKeys.semitoneOfWhite(index)
      val x = StudioKeys.whiteX(index)
      add(KeySlot(semitone, Vector3(x, 0f, 0f), true))
      if (StudioKeys.hasBlack(index)) {
        add(KeySlot(semitone + 1, Vector3(x + StudioKeys.BLACK_DX, StudioKeys.BLACK_DY, StudioKeys.BLACK_DZ), false))
      }
    }
  }

  /** The keyboard's place below the prompt panel, tilted towards the player. [panelHeight] is the panel's, in metres. */
  fun standPose(panelHeight: Float) =
    Pose(Vector3(0f, -panelHeight / 2f - .04f, .48f), Quaternion.fromEulerAngles(14f, 0f, 0f))

  /** The numbers panel's place to the right of the prompt panel, turned in. [panelWidth] is the prompt panel's. */
  fun statsPose(panelWidth: Float) =
    Pose(Vector3(panelWidth / 2f + .16f, 0f, .08f), Quaternion.fromEulerAngles(0f, -18f, 0f))

  /** The pose for [at] from [StudioKeys.place]: x, y, z and a turn about the upright axis, in the tracker's space. */
  fun handsPose(at: FloatArray) =
    Pose(Vector3(at[0], at[1], at[2]), Quaternion(0f, sin(at[3] / 2f), 0f, cos(at[3] / 2f)))

  /** Where [at] is in the activity's space. It is worked out in the tracker's space, where up is known to be up, then handed to the scene. */
  fun handsPoseInActivity(scene: Scene, at: FloatArray): Pose =
    scene.perceptionSpace.transformPoseTo(handsPose(at), scene.activitySpace)

  /** Puts the keyboard under the hands, at the size it is played at there. */
  fun toHands(board: GltfModelEntity, scene: Scene, inActivity: Pose) {
    board.parent = scene.activitySpace
    board.setScale(TOUCH_SCALE)
    board.setPose(inActivity)
  }

  /** Puts the keyboard back below the prompt panel at full size. */
  fun toStand(board: GltfModelEntity, stand: Entity, standPose: Pose) {
    board.parent = stand
    board.setScale(1f)
    board.setPose(standPose)
  }

  fun describe(pose: Pose): String {
    val at = pose.translation
    val turn = pose.rotation.eulerAngles
    return String.format(Locale.US, "at %.2f %.2f %.2f m turned %.0f %.0f %.0f", at.x, at.y, at.z, turn.x, turn.y, turn.z)
  }
}
