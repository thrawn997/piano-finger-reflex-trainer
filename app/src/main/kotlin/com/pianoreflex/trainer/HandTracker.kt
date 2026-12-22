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
import androidx.xr.runtime.math.Vector3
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

    /**
     * How far above a white key a point is, the key being down, and how far behind where it is
     * played, both in white keys. Null from a line that only says where a key is along the keyboard.
     */
    fun aside(white: Int, x: Float, y: Float, z: Float): FloatArray? = null
  }

  fun interface HandListener {
    fun onHand(right: Boolean, tracked: Boolean, xyz: FloatArray)
  }

  var handListener: HandListener? = null

  /** Set while a real piano's keys are lined up by hand, so the hand over a played key can be named by where it is. */
  var keyLine: KeyLine? = null

  /**
   * Finds the keys of a real piano from the playing itself, for as long as the hands are followed.
   * Where nothing has been lined up by hand, the hand over a played key is named from what it finds.
   */
  internal val learner = KeyboardLearner()
  /** How many black keys have been written down in the log this run: enough to measure by, not a line for every one. */
  private var blackLogged = 0

  /** Run on the main thread whenever what [learner] knows of the keys has changed. */
  var onKeysChanged: Runnable? = null

  /**
   * Whether the keys are looked for in the playing at all. Switched off in Settings, nothing is
   * learnt and nothing learnt is used: the keys are only where they were lined up by hand.
   */
  var learning = true
    set(value) {
      if (field == value) return
      field = value
      learner.forget()
      keysLogged = null
      onKeysChanged?.run()
    }

  /** When the latest notes arrived. Only a note played on its own says which key a falling finger was on. */
  private val noteTimes = ArrayDeque<Long>()
  private var keysLogged: KeyboardLearner.Line? = null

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
    noteAt(at)
    val byHand = keyLine
    // The keys as they were known when the note sounded: this press is judged by them before it adds
    // to them. Keys found from the playing only say where a key is near the ones they were found on.
    val known = if (learning) learner.line?.takeIf { it.reaches(midiNote) } else null
    val learnt = if (byHand == null) known else null
    val doubted = learnt != null && learner.doubted
    val line = byHand ?: learnt?.let { found -> KeyLine { note, x, z -> found.keysFrom(note, x, z) } }
    val row = row(byHand, known)
    val capture = activity.lifecycleScope.launch {
      try {
        // The glasses report the finger going down a little after the keyboard reports the note.
        delay(JUDGE_MS)
        val seen = judge(midiNote, at, line, row)
        // A finger held in front of the keys swings down as its neighbour plays. Where the neighbour is
        // the one named, what swung beside the row of keys says nothing of where the keys are, and is
        // no ground for doubting them.
        val mark = if (seen?.fellBeside == true) null else mark(midiNote, at, seen)
        // A fingertip plainly seen going down somewhere else than the key that sounded: it was the
        // other hand's, or the keys are no longer where they were found. One press cannot say which,
        // and while it cannot, or the presses before it could not, the player is told nothing by it.
        val open = doubted || (learnt != null && mark != null && learnt.elsewhere(mark))
        val verdict = if (open) seen?.unsure() else seen
        DiagLog.key("hands", "finger check for $key (asked " + (if (hand == "B") "both hands" else if (hand == "R") "right hand" else "left hand") +
          (if (finger > 0) " finger $finger" else "") + "), " +
          if (verdict == null) "hands not in view" else String.format(Locale.US, "saw %s finger %d, fell %.1f mm, next %.1f mm, %s",
            if (verdict.right) "right" else "left", verdict.finger, verdict.fellMm, verdict.nextMm,
            if (verdict.byPlace) "sure, being the one over the key" else if (verdict.sure) "sure" else "not sure") +
            atKey(verdict, byHand != null, learnt != null, open, row != null))
        // The keys first: a guide that has just found them can then show what the check has to say.
        learn(mark)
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
              DiagLog.key("hands", "press of $key (note $midiNote, finger $finger) saved with ${window.size} hand positions")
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
  private fun atKey(verdict: FingerJudge.Verdict, byHand: Boolean, learnt: Boolean, open: Boolean, rowFromPlaying: Boolean): String {
    if (!byHand && !learnt) return "; keys not known here yet, hand by the finger that fell"
    fun off(keys: Float) = if (keys.isNaN()) "not seen" else String.format(Locale.US, "%.1f keys off", keys)
    return "; at the key (" + (if (!byHand) "found from the playing" else if (rowFromPlaying) "lined up by hand, height and depth from the playing" else "lined up by hand") + "): left " + off(verdict.leftKeys) +
      ", right " + off(verdict.rightKeys) + (if (verdict.offKeys.isNaN()) "" else String.format(Locale.US, ", that finger %+.1f", verdict.offKeys)) +
      (verdict.farKeys?.let { far -> ", fingertips from the key " + far.joinToString(" ") { String.format(Locale.US, "%.1f", it) } } ?: "") + ", hand " +
      (if (open) "not said, the fingertips seen lately do not agree with where the keys were found"
      else if (verdict.placed) "by where it was" else if (verdict.handSure) "by the finger that fell" else "not sure")
  }

  /**
   * The keys found from the playing, where they are to say how high and how far back a white key is
   * played: always for a press judged by them, and under keys lined up by hand too once the playing
   * since has found the same keys and nothing seen lately speaks against where. They were found on
   * many playing fingertips; the keys lined up by hand were measured on two, which serve until then.
   */
  private fun row(byHand: KeyLine?, known: KeyboardLearner.Line?): KeyboardLearner.Line? =
    if (byHand == null) known else known?.takeIf { !learner.doubted }

  /**
   * Each fingertip is measured from the played key along the keyboard by [line], and for a white key
   * also in height and depth: by [row] where that is given, else by what [line] itself says of them.
   */
  private fun judge(midiNote: Int, at: Long, line: KeyLine?, row: KeyboardLearner.Line? = null): FingerJudge.Verdict? {
    val white = StudioKeys.whiteIndex(midiNote)
    return FingerJudge.judge(
      samples.filter { it.tracked }.map { s ->
        val aside: Array<FloatArray?>? = if (line == null || white < 0) null else Array(5) {
          val tip = TIPS[it] * 3
          if (row == null) line.aside(white, s.xyz[tip], s.xyz[tip + 1], s.xyz[tip + 2])
          else row.from(white.toFloat(), Vector3(s.xyz[tip], s.xyz[tip + 1], s.xyz[tip + 2])).let { off -> floatArrayOf(off[1] / row.pitch, off[2] / row.pitch) }
        }
        val whole = aside?.takeIf { all -> all.all { it != null } }
        FingerJudge.Sample((s.at - at).toInt(), s.right, FloatArray(5) { s.xyz[TIPS[it] * 3 + 1] },
          line?.let { keys -> FloatArray(5) { keys.keysFrom(midiNote, s.xyz[TIPS[it] * 3], s.xyz[TIPS[it] * 3 + 2]) } },
          whole?.let { off -> FloatArray(5) { off[it]!![0] } }, whole?.let { off -> FloatArray(5) { off[it]!![1] } })
      }
    )
  }

  private fun noteAt(at: Long) {
    noteTimes.addLast(at)
    while (noteTimes.size > 8) noteTimes.removeFirst()
  }

  /**
   * A note played outside a round. Nothing is checked or recorded, but the keys can be found from it
   * just the same, so a few notes played before the first round are enough to have them by then.
   */
  fun heard(midiNote: Int) {
    if (!running) return
    val at = SystemClock.uptimeMillis()
    noteAt(at)
    if (StudioKeys.whiteIndex(midiNote) < 0) {
      blackHeard(midiNote, at)
      return
    }
    // Judged by the keys as far as they are known, only to tell a finger that swung down beside them.
    val byHand = keyLine
    val known = if (learning) learner.line?.takeIf { it.reaches(midiNote) } else null
    val line = byHand ?: known?.let { keys -> KeyLine { note, x, z -> keys.keysFrom(note, x, z) } }
    val row = row(byHand, known)
    activity.lifecycleScope.launch {
      delay(JUDGE_MS)
      val seen = judge(midiNote, at, line, row)
      if (seen?.fellBeside != true) learn(mark(midiNote, at, seen))
    }
  }

  /**
   * What was seen of the finger that played a note: where its tip was while the key was down, or why
   * that cannot be said. [byPlace] is set where the fall did not name one finger and the index
   * fingertip resting on the key was taken instead.
   */
  internal class Fingertip(val tip: Vector3?, val right: Boolean, val finger: Int, val why: String, val byPlace: Boolean = false)

  /**
   * Where the fingertip that played [midiNote] just now was while the key was down, told a moment
   * later on the main thread. It is the finger seen going down, by its fall alone: where the keys are
   * thought to be has no say in that, since this is what measures where they are seen to be.
   *
   * A key pressed slowly, with the fingertip already resting on it, takes the whole hand down with it,
   * and then no one finger falls ahead of the rest, or the thumb seems to. For that, [onKey] says how
   * far along the keys a point is from the key, in white keys, or NaN for a point that is not at the
   * keys at all. Where the fall names no finger, the index fingertip nearest the key is taken if it is
   * within [ON_KEY] of it: an index fingertip is what was asked for. Without [onKey] only the fall counts.
   */
  internal fun fingertip(midiNote: Int, onKey: ((Vector3) -> Float)? = null, told: (Fingertip) -> Unit) {
    val at = SystemClock.uptimeMillis()
    noteAt(at)
    activity.lifecycleScope.launch {
      delay(JUDGE_MS)
      val seen = judge(midiNote, at, null)
      val alone = noteTimes.count { kotlin.math.abs(it - at) <= JUDGE_MS } <= 1
      val fallen = if (seen != null && seen.fallSure && seen.fallFinger >= 2 && alone) tipSeen(at, seen.fallRight, seen.fallFinger) else null
      // A finger of the other hand can plainly go down somewhere else at the same moment: that is not the press.
      if (fallen != null && onKey != null && !(kotlin.math.abs(onKey(fallen)) <= AT_KEY)) {
        val far = onKey(fallen)
        told(Fingertip(null, seen!!.fallRight, seen.fallFinger, "the finger seen going down was not at the key" +
          (if (far.isNaN()) "" else String.format(Locale.US, " (%+.1f keys along)", far))))
        return@launch
      }
      val fell = fallen
      if (fell != null || !alone || onKey == null) {
        told(Fingertip(fell, seen?.fallRight == true, seen?.fallFinger ?: 0, when {
          fell != null -> ""
          seen == null -> "hands not in view"
          !alone -> "another note was played with it"
          !seen.fallSure -> String.format(Locale.US, "no one finger plainly seen going down (%.1f mm, the next %.1f mm)", seen.fellMm, seen.nextMm)
          seen.fallFinger < 2 -> "played with a thumb"
          else -> "the fingertip was not seen while the key was down"
        }))
        return@launch
      }
      val resting = listOf(false, true).mapNotNull { right -> tipSeen(at, right, 2)?.let { tip -> Triple(right, tip, kotlin.math.abs(onKey(tip))) } }
        .filter { it.third <= ON_KEY }.minByOrNull { it.third }
      told(if (resting != null) Fingertip(resting.second, resting.first, 2, "", byPlace = true)
        else Fingertip(null, seen?.fallRight == true, seen?.fallFinger ?: 0, when {
          seen == null -> "hands not in view"
          !seen.fallSure -> String.format(Locale.US, "no one finger plainly seen going down (%.1f mm, the next %.1f mm), and no index fingertip on the key", seen.fellMm, seen.nextMm)
          seen.fallFinger < 2 -> "played with a thumb, and no index fingertip on the key"
          else -> "the fingertip was not seen while the key was down"
        }))
    }
  }

  /**
   * A black key played outside a round. The keys are not found from it yet, but where its fingertip was
   * against the keys that are known is written down: black keys are played in a much narrower place from
   * front to back than white ones, which is what would say how far up the keys everything belongs.
   *
   * Keys lined up by hand are measured against first, as everything else is, and keys found from the
   * playing otherwise. The two are not the same place: two Cs are held at the front of their keys, and
   * playing lands further up them. So each line says which it was measured against.
   */
  private fun blackHeard(midiNote: Int, at: Long) {
    if (blackLogged >= BLACK_LOG_MOST) return
    val byHand = keyLine
    val known = (if (learning) learner.line else null)?.takeIf { it.reaches(midiNote) }
    val line = byHand ?: known?.let { keys -> KeyLine { note, x, z -> keys.keysFrom(note, x, z) } } ?: return
    activity.lifecycleScope.launch {
      delay(JUDGE_MS)
      val seen = judge(midiNote, at, line) ?: return@launch
      if (!seen.fallSure || noteTimes.count { kotlin.math.abs(it - at) <= JUDGE_MS } > 1) return@launch
      val tip = tipSeen(at, seen) ?: return@launch
      val off = (byHand?.let { blackOffByHand(it, midiNote, tip) }?.let { it to "lined up by hand" }
        ?: known?.let { keys ->
          val where = Math.floorDiv(midiNote, 12) * 7 + KeyShape.PIANO.tail(Math.floorMod(midiNote, 12))
          keys.from(where, tip).let { floatArrayOf(it[0] * keys.pitch * 1000, it[1] * 1000, it[2] * 1000) } to "found from the playing"
        }) ?: return@launch
      if (blackLogged >= BLACK_LOG_MOST) return@launch
      blackLogged++
      val (mm, against) = off
      log("black key %d played with finger %d, against keys %s: its fingertip %.0f mm along from the key, %.0f mm above the white keys as played and %.0f mm further up them"
        .format(java.util.Locale.US, midiNote, seen.fallFinger, against, mm[0], mm[1], mm[2]))
    }
  }

  /**
   * Where a fingertip on a black key is against keys lined up by hand, in millimetres: along from the
   * key, above the white keys held down, and further up them than where the two Cs were held. Null
   * from a line that cannot say how high or how far up a point is.
   */
  private fun blackOffByHand(line: KeyLine, midiNote: Int, tip: Vector3): FloatArray? {
    // The white key just below: a black key always has one. Height and depth are the same all along the keys.
    val white = Math.floorDiv(midiNote - 1, 12) * 7 + KeyShape.PIANO.front(Math.floorMod(midiNote - 1, 12)).toInt()
    val aside = line.aside(white, tip.x, tip.y, tip.z) ?: return null
    // How far along a point is rises by one for every white key, so a metre along the floor says how wide a key is.
    val here = line.keysFrom(midiNote, tip.x, tip.z)
    val perMetre = kotlin.math.hypot(line.keysFrom(midiNote, tip.x + 1f, tip.z) - here, line.keysFrom(midiNote, tip.x, tip.z + 1f) - here)
    if (!perMetre.isFinite() || perMetre <= 0f) return null
    val pitchMm = 1000f / perMetre
    return floatArrayOf(here * pitchMm, aside[0] * pitchMm, aside[1] * pitchMm)
  }

  /**
   * What a press has to say of where its key is: the fingertip seen going down as a white key was
   * played on its own, where one finger plainly went down by its fall alone. Thumbs are left out:
   * their tips are followed too loosely, the left one's most of all, to say where a key is.
   */
  private fun mark(midiNote: Int, at: Long, verdict: FingerJudge.Verdict?): KeyboardLearner.Mark? {
    val white = StudioKeys.whiteIndex(midiNote)
    if (!learning || verdict == null || !verdict.fallSure || verdict.fallFinger < 2 || white < 0) return null
    // If FingerJudge already identified another finger of the same hand over the key, the falling
    // finger was a sympathetic neighbour and must not be recorded as this key's location.
    if (verdict.sure && verdict.right == verdict.fallRight && verdict.finger != verdict.fallFinger) return null
    // Any other note about then, this one's own time aside: two notes can arrive in the same millisecond.
    if (noteTimes.count { kotlin.math.abs(it - at) <= JUDGE_MS } > 1) return null
    return tipSeen(at, verdict)?.let { KeyboardLearner.Mark(white, it) }
  }

  /** Where the fingertip that fell was while it was down, in the middle of the frames it was seen in. */
  private fun tipSeen(at: Long, verdict: FingerJudge.Verdict): Vector3? = tipSeen(at, verdict.fallRight, verdict.fallFinger)

  /** Where one fingertip (1 to 5, thumb first) of one hand was while a key played at [at] was down. */
  private fun tipSeen(at: Long, right: Boolean, finger: Int): Vector3? {
    val tip = TIPS[finger - 1] * 3
    var x = 0.0
    var y = 0.0
    var z = 0.0
    var count = 0
    for (s in samples) {
      if (!s.tracked || s.right != right || s.at - at !in FingerJudge.AT_FROM_MS..FingerJudge.AT_TO_MS) continue
      if (!s.xyz[tip].isFinite() || !s.xyz[tip + 1].isFinite() || !s.xyz[tip + 2].isFinite()) continue
      x += s.xyz[tip]
      y += s.xyz[tip + 1]
      z += s.xyz[tip + 2]
      count++
    }
    return if (count < 3) null else Vector3((x / count).toFloat(), (y / count).toFloat(), (z / count).toFloat())
  }

  /** Offers a press's mark to [learner], and tells whoever draws by the keys when that changed them. */
  private fun learn(mark: KeyboardLearner.Mark?) {
    if (mark == null || !learning) return
    val change = try {
      learner.saw(mark.white, mark.tip)
    } catch (e: RuntimeException) {
      // Finding the keys is a help, never a reason for the app to stop: start over from nothing.
      log("finding the keys from the playing failed, starting again: $e")
      val had = learner.line != null
      learner.forget()
      if (had) KeyboardLearner.Change.LOST else KeyboardLearner.Change.NONE
    }
    val found = learner.line
    // Small refinements come with nearly every press; only one that moves the keys is worth a line in the log.
    val moved = found != null && keysLogged?.let { found.differsFrom(it) } != false
    when (change) {
      KeyboardLearner.Change.NONE -> return
      KeyboardLearner.Change.LOST -> log("the keys are no longer where they were found from the playing, looking for them again")
      KeyboardLearner.Change.FOUND -> log("keys found from the playing: $found")
      KeyboardLearner.Change.REFINED -> if (moved) log("keys found from the playing, now: $found")
    }
    if (change != KeyboardLearner.Change.REFINED || moved) keysLogged = found
    onKeysChanged?.run()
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
    private const val BLACK_LOG_MOST = 40
    /** In white keys: an index fingertip this near a key along the keyboard is resting on it. */
    const val ON_KEY = .6f
    /** In white keys: a fingertip seen going down further than this from a key along the keyboard did not play it. */
    const val AT_KEY = 1f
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
