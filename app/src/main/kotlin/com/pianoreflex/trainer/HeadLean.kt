package com.pianoreflex.trainer

import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.Config
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How far the panels at the piano lean back from upright. 45 degrees suits a head in the usual place over
 * the keys; a high stool, a low keyboard or a player who stands wants another, and [HeadLean] finds it.
 */
internal object PanelLean {
  @Volatile var degrees = KeyboardSpan.LEAN
  /** How much more, or less, than the usual lean. */
  val offset get() = degrees - KeyboardSpan.LEAN
  const val LEAST = 25f
  const val MOST = 68f

  /**
   * The lean that turns a panel at [panel] to face eyes at [eyes]: as far back from upright as the eyes are
   * above the level of the panel, seen from it. When [back] (the unit vector pointing behind the piano away
   * from the player) is supplied, returns null if the eyes are behind the panel rather than in front of it,
   * as well as for eyes level with it, below it, or right on top of it.
   */
  fun toFace(eyes: Vector3, panel: Vector3, back: Vector3? = null): Float? {
    val up = eyes.y - panel.y
    val away = hypot(eyes.x - panel.x, eyes.z - panel.z)
    if (!up.isFinite() || !away.isFinite() || up < .08f || away < .05f) return null
    if (back != null) {
      val inFront = (panel.x - eyes.x) * back.x + (panel.z - eyes.z) * back.z
      if (!inFront.isFinite() || inFront < .05f) return null
    }
    return Math.toDegrees(atan2(up, away).toDouble()).toFloat().coerceIn(LEAST, MOST)
  }
}

/**
 * Follows where the player's head is, and leans the panels at the piano to face it. The device is asked for
 * the head only with the player's leave, which is asked for once unless switched back on in Settings; without
 * it, or on a device that will not say, the panels keep the usual lean and nothing else changes.
 *
 * The lean is not moved for every nod. The head is averaged over a couple of seconds, and the panels are turned
 * only when that is [STEP] degrees from where they are, and never in a round or a song: something read at
 * a glance must not shift while it is being read.
 *
 * @param keys where the keys are, in the space the head is given in, once they are lined up.
 * @param busy a round or a song is being played.
 * @param enabled whether leaning to the head is turned on in Settings.
 * @param disable switches the setting off when the player refuses permission.
 * @param answered called once a system permission dialog has finished so studio visibility can settle.
 * @param changed the lean is another now, and what stands at the piano is to be put there again.
 */
internal class HeadLean(
  private val activity: MainActivity,
  private val session: () -> Session?,
  private val keys: () -> KeyboardSpan?,
  private val busy: () -> Boolean,
  private val enabled: () -> Boolean = { true },
  private val disable: () -> Unit = {},
  private val answered: () -> Unit = {},
  private val changed: () -> Unit,
) {
  private val prefs = activity.getSharedPreferences("piano_reflex_prefs", 0)
  private var job: Job? = null
  private var average = Float.NaN
  private var lastSeenMs = 0L
  private var settledMs = 0L
  private var said = false
  private var askedAt = 0L
  /** True while the system permission prompt for head tracking is up so lifecycle guards know why we paused. */
  var asking = false
    private set
  /**
   * The device is not asked to follow the head before this, by the clock since start-up. Coming into the
   * studio the console, the guide and the place kept for the keys all arrive within a second, and the
   * app has closed with a native abort in that second. Asking the device for one more thing can wait.
   */
  var quietUntil = 0L
  var state = "not asked for"
    private set
  /** Where the head is, as last heard, in the space the keys were measured in. Null while nobody is asking or the device does not say. */
  var eyes: Vector3? = null
    private set

  private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    val unasked = !granted && SystemClock.uptimeMillis() - askedAt < NO_QUESTION_MS
    asking = false
    log("permission to know where the head is " + if (granted) "given" else if (unasked) "refused without asking" else "refused")
    if (!granted) disable()
    answered()
    if (granted && enabled()) begin() else if (!granted) state = if (unasked) "refused without asking" else "permission refused"
  }

  private fun log(line: String) = DiagLog.log("studio", line)

  /** At the piano with the keys in the room: finds the head, asking for leave the first time. */
  fun start() {
    if (!enabled() || job?.isActive == true || asking) return
    if (ContextCompat.checkSelfPermission(activity, PERMISSION) == PackageManager.PERMISSION_GRANTED) {
      begin()
    } else if (!prefs.getBoolean(ASKED, false) && !busy()) {
      // Once. A player who said no is not asked again unless switched back on in Settings.
      prefs.edit().putBoolean(ASKED, true).apply()
      askedAt = SystemClock.uptimeMillis()
      asking = true
      answered()
      try {
        log("asking for permission to know where the head is, to lean the panels toward it")
        permission.launch(PERMISSION)
      } catch (e: RuntimeException) {
        asking = false
        answered()
        state = "could not ask: " + e.javaClass.simpleName
        log("could not ask for the head: $e")
      }
    } else if (busy()) {
      state = "waiting until between rounds"
    } else {
      state = "permission not given"
    }
  }

  /** Called when the player switches head-leaning on or off in Settings. */
  fun changed(on: Boolean) {
    if (on) {
      if (ContextCompat.checkSelfPermission(activity, PERMISSION) != PackageManager.PERMISSION_GRANTED) {
        prefs.edit().remove(ASKED).apply()
      }
      start()
    } else {
      stop()
      state = "off"
      if (PanelLean.degrees != KeyboardSpan.LEAN) {
        PanelLean.degrees = KeyboardSpan.LEAN
        changed()
      }
    }
  }

  fun stop() {
    job?.cancel()
    job = null
    eyes = null
    average = Float.NaN
    lastSeenMs = 0L
    settledMs = 0L
  }

  private fun begin() {
    val current = session() ?: return
    job = activity.lifecycleScope.launch {
      try {
        val wait = quietUntil - SystemClock.uptimeMillis()
        if (wait > 0) {
          state = "waiting while the studio settles"
          log("the head: not asked for for another $wait ms, while the studio settles")
          delay(wait)
        }
        // Added to whatever else the device has been asked for: the hands and the places it keeps stay as they are.
        if (current.config.deviceTracking != DeviceTrackingMode.SPATIAL) {
          // Said before it is asked: a log that ends here ended in the asking.
          log("the head: asking the device to say where it is")
          val answer = current.configure(Config.Builder(current.config).setDeviceTracking(DeviceTrackingMode.SPATIAL).build())
          if (answer !is SessionConfigureSuccess) {
            state = "the device answered " + answer.javaClass.simpleName
            log("the head is not followed: $state")
            return@launch
          }
        }
        state = "following"
        log("following the head, to lean the panels toward it")
        ArDevice.getInstance(current).state.collect { now ->
          if (now.trackingState == TrackingState.TRACKING) head(now.devicePose.translation)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        // A device that cannot say where the head is leaves the panels as they always were.
        state = "stopped by " + t.javaClass.simpleName
        log("the head is not followed: $t")
      }
    }
  }

  /** The head is at [eyes] at [nowMs], in the space the keys were measured in. */
  internal fun head(eyes: Vector3, nowMs: Long = SystemClock.uptimeMillis()) {
    this.eyes = eyes
    val span = keys() ?: return
    val stand = span.standPose.translation
    val wanted = PanelLean.toFace(eyes, stand, span.standBack) ?: return
    if (average.isNaN()) {
      average = wanted
      lastSeenMs = nowMs
      settledMs = 0L
    } else {
      val dt = (nowMs - lastSeenMs).coerceIn(1L, 250L)
      lastSeenMs = nowMs
      val alpha = 1f - exp((-dt / TAU_MS).toDouble()).toFloat()
      average += (wanted - average) * alpha
      settledMs += dt
    }
    if (settledMs < SETTLED_MS || busy() || abs(average - PanelLean.degrees) < STEP) return
    val was = PanelLean.degrees
    PanelLean.degrees = Math.round(average).toFloat()
    if (!said || abs(PanelLean.degrees - was) >= 2 * STEP) {
      log(String.format(java.util.Locale.US, "panels lean %.0f degrees back for a head %.2f m above the keys, where it was %.0f",
        PanelLean.degrees, eyes.y - stand.y + KeyboardSpan.STAND_UP, was))
    }
    said = true
    changed()
  }

  companion object {
    const val PERMISSION = "android.permission.HEAD_TRACKING"
    private const val ASKED = "headAsked"
    /** Degrees the head's place must differ from the lean before the panels are turned. */
    const val STEP = 4f
    /** Time constant in ms for smoothing head sightings regardless of device refresh rate. */
    private const val TAU_MS = 2500f
    /** Elapsed tracking time before the average is trusted. */
    const val SETTLED_MS = 2000L
    /** Sooner than this without grant means the OS dismissed without asking. */
    private const val NO_QUESTION_MS = 400L
  }
}
