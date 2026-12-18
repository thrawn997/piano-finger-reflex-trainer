package com.pianoreflex.trainer

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/**
 * Inspects active Android audio output routes so the app can warn about high-latency Bluetooth
 * audio outputs and record the output route in the diagnostic log.
 */
object AudioRoute {
  // Explicit AudioDeviceInfo type codes so pure-JVM tests and minSdk 26 avoid InlinedApi lint issues.
  private const val TYPE_BUILTIN_EARPIECE = AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
  private const val TYPE_BUILTIN_SPEAKER = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
  private const val TYPE_WIRED_HEADSET = AudioDeviceInfo.TYPE_WIRED_HEADSET
  private const val TYPE_WIRED_HEADPHONES = AudioDeviceInfo.TYPE_WIRED_HEADPHONES
  private const val TYPE_BLUETOOTH_SCO = AudioDeviceInfo.TYPE_BLUETOOTH_SCO
  private const val TYPE_BLUETOOTH_A2DP = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
  private const val TYPE_USB_DEVICE = AudioDeviceInfo.TYPE_USB_DEVICE
  private const val TYPE_USB_HEADSET = AudioDeviceInfo.TYPE_USB_HEADSET
  private const val TYPE_HEARING_AID = 23
  private const val TYPE_BLE_HEADSET = 26
  private const val TYPE_BLE_SPEAKER = 27
  private const val TYPE_BLE_BROADCAST = 30

  data class Snapshot(
    val bluetoothActive: Boolean,
    val bluetoothNames: List<String>,
    val summary: String
  ) {
    /** Comma-separated Bluetooth output device names, or empty when unnamed or inactive. */
    val bluetoothLabel: String get() = bluetoothNames.joinToString(", ")
  }

  @JvmStatic
  fun isBluetoothOutputType(type: Int): Boolean =
    type == TYPE_BLUETOOTH_A2DP ||
      type == TYPE_BLUETOOTH_SCO ||
      type == TYPE_HEARING_AID ||
      type == TYPE_BLE_HEADSET ||
      type == TYPE_BLE_SPEAKER ||
      type == TYPE_BLE_BROADCAST

  @JvmStatic
  fun typeLabel(type: Int): String = when (type) {
    TYPE_BUILTIN_SPEAKER -> "built-in speaker"
    TYPE_BUILTIN_EARPIECE -> "earpiece"
    TYPE_WIRED_HEADSET -> "wired headset"
    TYPE_WIRED_HEADPHONES -> "wired headphones"
    TYPE_USB_HEADSET, TYPE_USB_DEVICE -> "USB audio"
    TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
    TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
    TYPE_HEARING_AID -> "Bluetooth hearing aid"
    TYPE_BLE_HEADSET -> "LE Audio headset"
    TYPE_BLE_SPEAKER -> "LE Audio speaker"
    TYPE_BLE_BROADCAST -> "LE Audio broadcast"
    else -> "output($type)"
  }

  /** Pure classification helper for unit tests and [inspect]. */
  @JvmStatic
  fun classify(devices: List<Pair<Int, String>>): Snapshot {
    if (devices.isEmpty()) return Snapshot(false, emptyList(), "audio outputs: none reported")
    val btNames = LinkedHashSet<String>()
    val parts = LinkedHashSet<String>()
    var bt = false
    for ((type, rawName) in devices) {
      val name = rawName.trim()
      val label = typeLabel(type)
      if (isBluetoothOutputType(type)) {
        bt = true
        if (name.isNotEmpty()) btNames += name
        parts += if (name.isNotEmpty()) "$label ($name)" else label
      } else {
        parts += label
      }
    }
    val tail = if (bt) " — Bluetooth audio active" else ""
    return Snapshot(bt, btNames.toList(), "audio outputs: ${parts.joinToString(", ")}$tail")
  }

  /** Queries [AudioManager] for active output devices; never throws. */
  @JvmStatic
  fun inspect(context: Context): Snapshot = try {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val list = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { d ->
      d.type to (d.productName?.toString().orEmpty())
    }.orEmpty()
    classify(list)
  } catch (_: RuntimeException) {
    Snapshot(false, emptyList(), "audio outputs: unavailable")
  }
}
