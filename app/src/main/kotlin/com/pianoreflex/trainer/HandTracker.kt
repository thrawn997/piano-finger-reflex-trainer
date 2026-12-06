package com.pianoreflex.trainer

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.Hand
import androidx.xr.arcore.HandJointType
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.Config
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.runtime.SessionCreateSuccess
import java.io.File
import java.io.FileWriter
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking

/**
 * Experimental, for Android XR glasses and headsets. Follows both hands and, at every key press on a
 * MIDI keyboard, works out which finger pressed it. It also saves where each hand joint was just
 * before and after, with the finger the prompt asked for, so the working-out can be checked and improved.
 *
 * Must be created in onCreate, before the activity starts, because it registers a permission request.
 */
class HandTracker(private val activity: ComponentActivity, private val onStatus: Consumer<String>) {
  private class Sample(val at: Long, val right: Boolean, val tracked: Boolean, val xyz: FloatArray)

  private val samples = ArrayDeque<Sample>()
  private val file = File(activity.filesDir, FILE_NAME)
  // Accessed on the main thread. Each job collects the short window after a MIDI press.
  private val pendingPresses = mutableSetOf<Job>()
  private var recordingGeneration = 0
  private var session: Session? = null
  private var job: Job? = null
  private var updatesLeft = 0
  private var updatesRight = 0
  private var leftTracked = false
  private var rightTracked = false
  private var saved = 0
  private var seconds = 0
  private var everLeft = false
  private var everRight = false

  /** Given every update of either hand as it arrives, on the main thread: all joints as x, y, z, NaN where unseen. */
  /** Where the keys of a lined-up piano are, in the same space as the hand joints. */
  fun interface KeyLine {
    /** How far along the keyboard a point is from a key, in white keys. */
    fun keysFrom(midi: Int, x: Float, z: Float): Float
  }

  fun interface HandListener {
    fun onHand(right: Boolean, tracked: Boolean, xyz: FloatArray)
  }

  var handListener: HandListener? = null

  /** Set while a real piano's keys are lined up, so the hand over a played key can be named by where it is. */
  var keyLine: KeyLine? = null

  private val permission =
    activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      log("permission to follow hands " + if (granted) "given" else "refused")
      if (granted) begin() else onStatus.accept(activity.getString(R.string.hands_denied))
    }

  val running: Boolean
    get() = job?.isActive == true

  /** The saved recording, or null if there is nothing in it yet. */
  fun recording(): File? = if (file.length() > 0) file else null

  /** Capture the presses in flight now. Call the returned reader on an export worker. */
  fun recordingForExport(): Callable<ByteArray> {
    val pending = pendingPresses.toList()
    return Callable {
      runBlocking { pending.joinAll() }
      // Appends, rotation, deletion and snapshot reads share one queue across activity recreation.
      io.submit<ByteArray> { if (file.exists()) file.readBytes() else byteArrayOf() }.get()
    }
  }

  private fun log(line: String) = DiagLog.log("hands", line)

  fun start() {
    if (running) return
    if (ContextCompat.checkSelfPermission(activity, PERMISSION) == PackageManager.PERMISSION_GRANTED) {
      log("start asked for, permission already given")
      begin()
      return
    }
    try {
      log("start asked for, asking for permission")
      permission.launch(PERMISSION)
    } catch (e: RuntimeException) {
      fail(e.javaClass.simpleName)
    }
  }

  fun stop() {
    log("stopped, $saved presses saved")
    job?.cancel()
    job = null
    if (pendingPresses.isEmpty()) samples.clear()
    // Leave the session itself alone (the activity owns its lifetime) but stop it following the hands.
    try {
      session?.let { it.configure(Config.Builder(it.config).setHandTracking(HandTrackingMode.DISABLED).build()) }
    } catch (ignored: Throwable) {
    }
    onStatus.accept(activity.getString(R.string.hands_stopped, saved))
  }

  fun clear() {
    recordingGeneration++
    io.execute { file.delete() }
    saved = 0
  }

  private fun begin() {
    onStatus.accept(activity.getString(R.string.hands_starting))
    updatesLeft = 0
    updatesRight = 0
    job =
      activity.lifecycleScope.launch {
        try {
          val current = session ?: create() ?: return@launch
          session = current
          val configured =
            current.configure(Config.Builder(current.config).setHandTracking(HandTrackingMode.BOTH).build())
          log("asked to follow both hands, answer " + configured.javaClass.simpleName)
          if (configured !is SessionConfigureSuccess) {
            fail(configured.javaClass.simpleName)
            return@launch
          }
          seconds = 0
          everLeft = false
          everRight = false
          launch { Hand.left(current).state.collect { record(false, it) } }
          launch { Hand.right(current).state.collect { record(true, it) } }
          while (isActive) {
            delay(1000)
            report()
          }
        } catch (e: CancellationException) {
          throw e
        } catch (t: Throwable) {
          // Anything else means this device can't do it; say exactly what it said.
          log("stopped by " + android.util.Log.getStackTraceString(t).lineSequence().take(12).joinToString(" | ") { it.trim() })
          fail(t.javaClass.simpleName + (t.message?.let { ": $it" } ?: ""))
        }
      }
  }

  private suspend fun create(): Session? {
    // Asked for as a plain Context so the suspending form is used, which does its slow work off the main thread.
    log("asking the device for a session")
    val began = SystemClock.uptimeMillis()
    // On a spatial device this is the call that has been seen to work on real glasses, and it gives
    // the same session the studio uses. Elsewhere a non-Activity context asks for hand tracking alone.
    val created =
      if (activity.packageManager.hasSystemFeature(FEATURE_SPATIAL)) Session.create(activity as Context)
      else Session.create(activity.applicationContext, lifecycleOwner = activity)
    log("session answer " + created.javaClass.simpleName + " after " + (SystemClock.uptimeMillis() - began) + " ms")
    if (created is SessionCreateSuccess) return created.session
    fail(created.javaClass.simpleName)
    return null
  }

  /** Reports why it did not start, with what the device says about itself, so the cause can be read off the screen. */
  private fun fail(why: String) {
    job?.cancel()
    job = null
    val has = { feature: String -> activity.getString(if (activity.packageManager.hasSystemFeature(feature)) R.string.yes else R.string.no) }
    log("could not start, $why")
    onStatus.accept(
      activity.getString(R.string.hands_unavailable, why) + " " +
        activity.getString(R.string.hands_device, has(FEATURE_OPENXR), has(FEATURE_SPATIAL), has(FEATURE_HANDS))
    )
  }

  private fun record(right: Boolean, state: Hand.State) {
    val tracked = state.trackingState == TrackingState.TRACKING
    if (right) rightTracked = tracked else leftTracked = tracked
    if (tracked && !(if (right) everRight else everLeft)) {
      if (right) everRight = true else everLeft = true
      val wrist = state.handJoints[HandJointType.WRIST]?.translation
      log((if (right) "right" else "left") + " hand first seen, " + state.handJoints.size + " joints" +
        (wrist?.let { String.format(Locale.US, ", wrist at %.2f %.2f %.2f m", it.x, it.y, it.z) } ?: ""))
    }
    if (right) updatesRight++ else updatesLeft++
    val xyz = FloatArray(JOINTS.size * 3) { Float.NaN }
    if (tracked) {
      val joints = state.handJoints
      for ((i, joint) in JOINTS.withIndex()) {
        val at = joints[joint]?.translation ?: continue
        xyz[i * 3] = at.x
        xyz[i * 3 + 1] = at.y
        xyz[i * 3 + 2] = at.z
      }
    }
    acceptFrame(right, tracked, xyz)
  }

  /** Accept a decoded XR frame, on the main thread. Missing joint coordinates are NaN. */
  internal fun acceptFrame(right: Boolean, tracked: Boolean, xyz: FloatArray) {
    val now = SystemClock.uptimeMillis()
    handListener?.onHand(right, tracked, xyz)
    samples.addLast(Sample(now, right, tracked, xyz))
    while (samples.isNotEmpty() && samples.first.at < now - KEEP_MS) samples.removeFirst()
  }

  private fun report() {
    val seen = { tracked: Boolean -> activity.getString(if (tracked) R.string.hands_seen else R.string.hands_unseen) }
    // Each hand reports separately, and one that has not been seen yet does not report at all.
    val updates = maxOf(updatesLeft, updatesRight)
    onStatus.accept(activity.getString(R.string.hands_status, seen(leftTracked), seen(rightTracked), updates, saved))
    // Every second for the first few, then every half minute: enough to see it settle without filling the record.
    if (seconds < 5 || seconds % 30 == 0) {
      log("left " + (if (leftTracked) "seen" else "not seen") + ", right " + (if (rightTracked) "seen" else "not seen") +
        ", updates a second left " + updatesLeft + " right " + updatesRight + ", " + saved + " presses saved")
    }
    seconds++
    updatesLeft = 0
    updatesRight = 0
  }

  /**
   * Notes a key press. A moment later, once the hand has finished the movement, every hand position
   * from just before the press to half a second after it (the glasses report the movement late) is added to the recording.
   */
  fun press(
    mode: String, hand: String, finger: Int, key: String, midiNote: Int, correct: Boolean,
    judged: Consumer<FingerJudge.Verdict?>?,
  ) {
    if (!running) return
    val at = SystemClock.uptimeMillis()
    val wallClock = System.currentTimeMillis()
    val generation = recordingGeneration
    val prefix = "$wallClock,$mode,$hand,$finger,$key,$midiNote,${if (correct) 1 else 0}"
    val line = keyLine
    val capture = activity.lifecycleScope.launch {
      try {
        // The glasses report the finger going down a little after the keyboard reports the note.
        delay(JUDGE_MS)
        val verdict = FingerJudge.judge(
          samples.filter { it.tracked }.map { s ->
            FingerJudge.Sample((s.at - at).toInt(), s.right, FloatArray(5) { s.xyz[TIPS[it] * 3 + 1] },
              line?.let { keys -> FloatArray(5) { keys.keysFrom(midiNote, s.xyz[TIPS[it] * 3], s.xyz[TIPS[it] * 3 + 2]) } })
          }
        )
        log("finger check for $key (asked " + (if (hand == "B") "both hands" else if (hand == "R") "right hand" else "left hand") +
          (if (finger > 0) " finger $finger" else "") + "), " +
          if (verdict == null) "hands not in view" else String.format(Locale.US, "saw %s finger %d, fell %.1f mm, next %.1f mm, %s",
            if (verdict.right) "right" else "left", verdict.finger, verdict.fellMm, verdict.nextMm, if (verdict.sure) "sure" else "not sure") +
            atKey(verdict, line != null))
        judged?.accept(verdict)
        delay(AFTER_MS + 40 - JUDGE_MS)
      } finally {
        // Destruction can shorten the last window. Keep the samples that actually arrived.
        if (generation == recordingGeneration) {
          val window = samples.filter { it.at in (at - BEFORE_MS)..(at + AFTER_MS) }
          if (window.isEmpty()) log("press of $key (note $midiNote) not saved, no hand positions around it")
          else io.execute {
            try {
              appendRecording(at, prefix, window)
              log("press of $key (note $midiNote, finger $finger) saved with ${window.size} hand positions")
              activity.runOnUiThread { if (generation == recordingGeneration) saved++ }
            } catch (e: java.io.IOException) {
              log("could not save hand recording (${e.javaClass.simpleName})")
            }
          }
        }
      }
    }
    pendingPresses.add(capture)
    capture.invokeOnCompletion {
      pendingPresses.remove(capture)
      if (pendingPresses.isEmpty() && !running) samples.clear()
    }
  }

  /** For the log: how far each hand was from the key, and what named the hand. */
  private fun atKey(verdict: FingerJudge.Verdict, linedUp: Boolean): String {
    if (!linedUp) return "; keys not lined up, hand by the finger that fell"
    fun off(keys: Float) = if (keys.isNaN()) "not seen" else String.format(Locale.US, "%.1f keys off", keys)
    return "; at the key: left " + off(verdict.leftKeys) + ", right " + off(verdict.rightKeys) + ", hand " +
      (if (verdict.placed) "by where it was" else if (verdict.handSure) "by the finger that fell" else "not sure")
  }

  private fun appendRecording(at: Long, prefix: String, window: List<Sample>) {
    val fresh = file.length() == 0L || file.length() > MAX_BYTES
    FileWriter(file, !fresh).buffered().use { writer ->
      if (fresh) writer.write(header())
      for (sample in window) {
        writer.write("$prefix,${sample.at - at},${if (sample.right) "R" else "L"},${if (sample.tracked) 1 else 0}")
        for (v in sample.xyz) {
          writer.write(",")
          if (!v.isNaN()) writer.write(String.format(Locale.US, "%.4f", v))
        }
        writer.newLine()
      }
    }
  }

  companion object {
    private val io = Executors.newSingleThreadExecutor()
    const val PERMISSION = "android.permission.HAND_TRACKING"
    const val FILE_NAME = "hands.csv"
    private const val FEATURE_OPENXR = "android.software.xr.api.openxr"
    private const val FEATURE_SPATIAL = "android.software.xr.api.spatial"
    private const val FEATURE_HANDS = "android.hardware.xr.input.hand_tracking"
    private const val KEEP_MS = 2000L
    private const val BEFORE_MS = 300L
    private const val AFTER_MS = 500L
    private const val JUDGE_MS = FingerJudge.TO_MS + 30L
    private const val MAX_BYTES = 6L * 1024 * 1024
    private val JOINTS = HandJointType.values()
    /** Where the wrist and the five fingertips, thumb first, sit among the joints a listener is given. */
    val WRIST = JOINTS.indexOf(HandJointType.WRIST)
    val TIPS = intArrayOf(
      JOINTS.indexOf(HandJointType.THUMB_TIP), JOINTS.indexOf(HandJointType.INDEX_TIP), JOINTS.indexOf(HandJointType.MIDDLE_TIP),
      JOINTS.indexOf(HandJointType.RING_TIP), JOINTS.indexOf(HandJointType.LITTLE_TIP),
    )

    /** Column names: the press, then one hand at one moment, with every joint in metres. */
    fun header(): String {
      val sb = StringBuilder("press_epoch_ms,mode,hand,finger,key,midi_note,correct,dt_ms,side,tracked")
      for (j in JOINTS) {
        val name = j.name.lowercase(Locale.US)
        sb.append(',').append(name).append("_x,").append(name).append("_y,").append(name).append("_z")
      }
      return sb.append('\n').toString()
    }
  }
}
