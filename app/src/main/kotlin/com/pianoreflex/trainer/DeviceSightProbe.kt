package com.pianoreflex.trainer

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.xr.runtime.Config
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.QrCodeTrackingMode
import androidx.xr.runtime.Session

/**
 * What the device gives an app to see the room with, for the diagnostic log: its cameras, and whether it
 * will follow a QR code or the flat surfaces around it. Lining the guide up from fingertips leaves it a
 * few millimetres off for the eye; finding the keyboard, or a printed mark on it, with the device's own
 * cameras is the other way, and this says whether that way is open. Nothing is recorded and no
 * permission is asked for.
 */
internal object DeviceSightProbe {
  private const val PREFS = "piano_reflex_prefs"
  private const val STARTED = "sightProbeStarted"
  private const val DONE = "sightProbeDone"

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

  /**
   * Asks the device, once for each version of the app, to follow a QR code and then flat surfaces, and
   * writes down its answers; what was asked for before is put back after each. Asking for something a
   * device does not have has closed apps on these glasses before, so that it is being tried is saved
   * first: an app that did not come back from it does not try again.
   */
  @SuppressLint("ApplySharedPref")
  fun tracking(context: Context, session: Session, log: (String) -> Unit) {
    val version = try {
      androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt()
    } catch (e: Exception) {
      0
    }
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    if (prefs.getInt(DONE, -1) == version) return
    if (prefs.getInt(STARTED, -1) == version) {
      log("sight: asking the device what it will follow did not finish last time: not asked again in this version")
      prefs.edit().putInt(DONE, version).commit()
      return
    }
    prefs.edit().putInt(STARTED, version).commit()
    val before = session.config
    fun ask(what: String, with: (Config.Builder) -> Config.Builder) {
      log("sight: asking the device to follow $what")
      val answer = try {
        session.configure(with(Config.Builder(before)).build()).javaClass.simpleName
      } catch (t: Throwable) {
        "threw $t"
      }
      val back = try {
        session.configure(before).javaClass.simpleName
      } catch (t: Throwable) {
        "threw $t"
      }
      log("sight: $what: the device answered $answer; putting back what was asked for before: $back")
    }
    ask("a QR code") { it.setQrCodeTracking(QrCodeTrackingMode.DYNAMIC) }
    ask("flat surfaces") { it.setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL) }
    prefs.edit().putInt(DONE, version).commit()
  }
}
