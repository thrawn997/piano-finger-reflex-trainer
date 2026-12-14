package com.pianoreflex.trainer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

/**
 * What the device gives an app to see the room with, for the diagnostic log: its cameras, and the
 * features it says it has. Lining the guide up from fingertips leaves it a
 * few millimetres off for the eye; finding the keyboard, or a printed mark on it, with the device's own
 * cameras is the other way, and this is the first word on whether that way is open. It only reads what
 * the system lists: nothing is recorded, no permission is asked for, and the device is not asked to
 * follow anything, since asking it from here held the app's main thread in the test runtime. Asking
 * whether the device will follow a QR code or flat surfaces is done only when requested from
 * Settings, by [DeviceTrackingProbe].
 */
internal object DeviceSightProbe {
  /** One line: each camera the system lists, and whether the app may use them. */
  fun cameras(context: Context): String {
    val held = try {
      if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) "yes" else "no"
    } catch (e: RuntimeException) {
      "could not be asked (${e.javaClass.simpleName})"
    }
    val listed = try {
      val manager = context.getSystemService(CameraManager::class.java)
      val ids = manager?.cameraIdList ?: emptyArray()
      if (ids.isEmpty()) "none listed" else ids.joinToString("; ") { id -> camera(manager!!, id) }
    } catch (e: Exception) {
      "could not be listed (${e.javaClass.simpleName})"
    }
    return "sight: cameras $listed; permission to use a camera $held"
  }

  private fun camera(manager: CameraManager, id: String): String = try {
    val facts = manager.getCameraCharacteristics(id)
    val facing = when (facts.get(CameraCharacteristics.LENS_FACING)) {
      CameraCharacteristics.LENS_FACING_BACK -> "facing the room"
      CameraCharacteristics.LENS_FACING_FRONT -> "facing the wearer"
      CameraCharacteristics.LENS_FACING_EXTERNAL -> "external"
      else -> "facing unknown"
    }
    val largest = facts.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
      ?.getOutputSizes(ImageFormat.YUV_420_888)?.maxByOrNull { it.width.toLong() * it.height }
    val lens = facts.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION) != null
    val place = facts.get(CameraCharacteristics.LENS_POSE_TRANSLATION) != null
    "$id $facing, " + (largest?.let { "${it.width}x${it.height}" } ?: "no frame size given") +
      ", lens measurements " + (if (lens) "given" else "not given") + ", place on the device " + (if (place) "given" else "not given")
  } catch (e: Exception) {
    "$id could not be read (${e.javaClass.simpleName})"
  }

  /** One line: the features the system says the device has that bear on seeing the room. */
  fun features(context: Context): String = try {
    val named = (context.packageManager.systemAvailableFeatures ?: emptyArray()).mapNotNull { it?.name }
      .filter { name -> WORDS.any { it in name } }.sorted()
    "sight: device features " + if (named.isEmpty()) "none that bear on it" else named.joinToString(", ")
  } catch (e: RuntimeException) {
    "sight: device features could not be listed (${e.javaClass.simpleName})"
  }

  private val WORDS = listOf(".xr.", "camera", "depth", "vr.")
}
