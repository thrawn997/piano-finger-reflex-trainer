package com.pianoreflex.trainer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.xr.arcore.Anchor
import androidx.xr.arcore.AnchorCreateSuccess
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.AnchorPersistenceMode
import androidx.xr.runtime.Config
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where the player's own keyboard is, kept from one day to the next.
 *
 * The two Cs the note guide is drawn between are measured in the space the glasses follow the hands in,
 * and that space starts afresh wherever the glasses are when they are put on. So the device is asked to
 * keep a place in the room, which it knows again by the look of the room, and the two Cs are written
 * down by where they are from that place. Next time, once the device has found the place, the Cs are
 * where they were, and the guide is drawn with nothing lined up.
 *
 * It is a head start and no more. The device finds a place again to within a centimetre or two at best,
 * and a key is 23 mm wide: so the guide that comes back gives way to what the playing says as soon as
 * the playing says anything, and two Cs held together line it up by hand as they always did.
 *
 * Not every pair of glasses keeps places, and this cannot be tried here. Whatever the device answers is
 * written in the log, anything it refuses leaves the trainer as it was before, and an app that was
 * closed in the middle of asking the device does not ask it again until the player says so in Settings.
 */
internal class KeyboardMemory(private val activity: MainActivity, private val session: () -> Session?, private val say: (Int) -> Unit,
  private val answered: () -> Unit) {
  private val prefs = activity.getSharedPreferences("keys", Context.MODE_PRIVATE)
  private val clock = Handler(Looper.getMainLooper())
  /** The place in the room the keys are written down from, once it has been made or found this time. */
  private var anchor: Anchor? = null
  private var anchorId: UUID? = null
  /** Why nothing is kept for the rest of this visit, where something went wrong. */
  private var failed: String? = null
  private var opened = false
  private var finding: Job? = null
  private var saving: Job? = null
  private var pending: KeyboardSpan? = null
  private var noted: Pair<Vector3, Vector3>? = null
  private var found: ((GuidePoint, GuidePoint) -> Boolean)? = null
  /** The device's own question about the room is up. What it does to the app meanwhile is not the app's doing. */
  var asking = false
    private set

  private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    asking = false
    log("permission to know the room again " + if (granted) "given" else "refused")
    answered()
    if (granted) begin() else say(R.string.keys_memory_denied)
  }

  init {
    // Asking the device was begun and never came back: the app was closed by it, or while it was at it.
    prefs.getString(TRYING, null)?.let { what ->
      prefs.edit().remove(TRYING).apply()
      activity.studioRememberKeys(false)
      log("the app closed while $what last time: remembering the keyboard is switched off. Settings switches it on again")
    }
  }

  private fun log(line: String) = DiagLog.log("keys", line)

  private val granted get() = ContextCompat.checkSelfPermission(activity, PERMISSION) == PackageManager.PERMISSION_GRANTED
  private val wanted get() = activity.studioRememberKeys() && failed == null
  /** Whether the device has been told to keep places. Told once, it stays told for as long as the app is open. */
  private val keeping get() = try { session()?.config?.anchorPersistence == AnchorPersistenceMode.LOCAL } catch (e: RuntimeException) { false }

  private fun fail(why: String) {
    failed = why
    log("nothing is kept of the keys for now: $why")
  }

  /** Something asked of the device that it may not survive: written down first, so that next time it is not asked again. */
  private fun <T> guarded(what: String, ask: () -> T): T? {
    prefs.edit().putString(TRYING, what).commit()
    return try {
      ask()
    } catch (t: Throwable) {
      fail("$what: $t")
      null
    } finally {
      prefs.edit().remove(TRYING).commit()
    }
  }

  private fun stored(): Triple<UUID, GuidePoint, GuidePoint>? {
    val id = try { prefs.getString(ANCHOR, null)?.let(UUID::fromString) } catch (e: IllegalArgumentException) { null } ?: return null
    val parts = prefs.getString(SPAN, null)?.split(',')?.map { it.toFloatOrNull() ?: return null } ?: return null
    if (parts.size != 8 || parts.any { !it.isFinite() }) return null
    return Triple(id, GuidePoint(parts[0].toInt(), Vector3(parts[1], parts[2], parts[3])), GuidePoint(parts[4].toInt(), Vector3(parts[5], parts[6], parts[7])))
  }

  /**
   * The player is at their own piano in the studio. Asks, the first time, to be let know the room again;
   * and where keys were kept before, looks for them.
   *
   * @param found the two Cs, where they are now. Returns whether the guide took them.
   */
  fun open(found: (GuidePoint, GuidePoint) -> Boolean) {
    this.found = found
    if (opened || !wanted) return
    if (granted) {
      opened = true
      begin()
    } else if (!prefs.getBoolean(ASKED, false) && !activity.studioRoundRunning()) {
      // Once. A player who said no is not asked again until they ask for it in Settings.
      opened = true
      prefs.edit().putBoolean(ASKED, true).apply()
      log("asking for permission to know the room again")
      try {
        asking = true
        say(R.string.keys_memory_ask)
        permission.launch(PERMISSION)
      } catch (e: RuntimeException) {
        asking = false
        fail("could not ask for permission: $e")
      }
    }
  }

  private fun ready(): Boolean {
    val current = session() ?: return false
    if (!wanted || !granted) return false
    if (keeping) return true
    guarded("asking the device to keep places") {
      // Added to whatever else the device has been asked for, the hands among it: nothing else is changed.
      val answer = current.configure(Config.Builder(current.config).setAnchorPersistence(AnchorPersistenceMode.LOCAL).build())
      if (answer is SessionConfigureSuccess) {
        log("the device says it keeps places from one day to the next")
      } else {
        fail("the device answered " + answer.javaClass.simpleName + " when asked to keep places")
      }
    }
    return failed == null && keeping
  }

  private fun begin() {
    if (!ready() || finding?.isActive == true || anchor != null) return
    val (id, low, high) = stored() ?: run {
      log("no keys kept from before")
      return
    }
    val current = session() ?: return
    finding = activity.lifecycleScope.launch {
      try {
        val kept = guarded("looking for the place kept for the keys") {
          if (id !in Anchor.getPersistedAnchorUuids(current)) {
            log("the device no longer has the place kept for the keys: they are lined up afresh")
            prefs.edit().remove(ANCHOR).remove(SPAN).apply()
            null
          } else when (val answer = Anchor.load(current, id)) {
            is AnchorCreateSuccess -> answer.anchor
            else -> {
              log("the device answered " + answer.javaClass.simpleName + " when asked for the place kept for the keys")
              null
            }
          }
        } ?: return@launch
        anchor = kept
        anchorId = id
        val began = SystemClock.uptimeMillis()
        val pose = tracked(kept, FIND_MS)
        if (pose == null) {
          log("the place kept for the keys was not found in ${FIND_MS / 1000} s: the keys are lined up afresh")
          return@launch
        }
        val first = GuidePoint(low.midi, pose.transformPoint(low.tip))
        val second = GuidePoint(high.midi, pose.transformPoint(high.tip))
        val taken = found?.invoke(first, second) == true
        log(String.format(Locale.US, "the place kept for the keys found after %d ms: MIDI %d at %.3f %.3f %.3f and MIDI %d at %.3f %.3f %.3f m, %s",
          SystemClock.uptimeMillis() - began, first.midi, first.tip.x, first.tip.y, first.tip.z, second.midi, second.tip.x, second.tip.y, second.tip.z,
          if (taken) "and the guide is drawn there" else "but the guide did not want them"))
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        fail("looking for the keys kept from before: $t")
      }
    }
  }

  /** Where the place is, once the device is following it. It may take a look round the room first. */
  private suspend fun tracked(kept: Anchor, within: Long): Pose? {
    val until = SystemClock.uptimeMillis() + within
    while (true) {
      val state = kept.state.value
      if (state.trackingState == TrackingState.TRACKING) return state.pose
      if (SystemClock.uptimeMillis() >= until) return null
      delay(250)
    }
  }

  /**
   * The keys are lined up, or have settled somewhere a little different. Written down a few seconds
   * later, by which time a guide that is still settling has settled.
   */
  fun keep(span: KeyboardSpan) {
    if (!wanted || !granted) return
    pending = span
    clock.removeCallbacks(save)
    clock.postDelayed(save, SAVE_AFTER_MS)
  }

  private val save = Runnable {
    val span = pending ?: return@Runnable
    pending = null
    if (!ready()) return@Runnable
    // One at a time: a place is asked for once, however often the keys settle while the device makes up its mind.
    if (saving?.isActive == true) {
      keep(span)
      return@Runnable
    }
    saving = activity.lifecycleScope.launch {
      try {
        store(span)
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        fail("keeping the place of the keys: $t")
      }
    }
  }

  private suspend fun store(span: KeyboardSpan) {
    val current = session() ?: return
    val (low, high) = span.ends
    val middle = (low.tip + high.tip) * .5f
    var kept = anchor
    var id = anchorId
    var pose = kept?.state?.value?.takeIf { it.trackingState == TrackingState.TRACKING }?.pose
    // A place is good for what is near it. A keyboard across the room from where it was has a place of its own.
    if (pose != null && (pose.translation - middle).length > NEAR_M) pose = null
    if (kept == null || id == null || pose == null) {
      val made = guarded("asking the device for a place at the keys") {
        when (val answer = Anchor.create(current, Pose(middle))) {
          is AnchorCreateSuccess -> answer.anchor
          else -> {
            log("the device answered " + answer.javaClass.simpleName + " when asked for a place at the keys")
            null
          }
        }
      } ?: return
      val began = SystemClock.uptimeMillis()
      val named = withTimeoutOrNull(PERSIST_MS) { made.persist() }
      if (named == null) {
        log("the device did not keep the place at the keys within ${PERSIST_MS / 1000} s: nothing is kept of them this time")
        try { made.detach() } catch (ignored: RuntimeException) { }
        return
      }
      log("the device keeps a place at the keys, after ${SystemClock.uptimeMillis() - began} ms")
      val old = id
      val before = kept
      kept = made
      id = named
      anchor = made
      anchorId = named
      if (old != null && old != named) {
        // The place before it is of no more use, and the device keeps only so many.
        try { Anchor.unpersist(current, old) } catch (e: RuntimeException) { log("the place kept before could not be given up: $e") }
      }
      if (before != null && before !== made) try { before.detach() } catch (ignored: RuntimeException) { }
      pose = made.state.value.pose
      noted = null
    }
    val from = pose.inverse
    val a = from.transformPoint(low.tip)
    val b = from.transformPoint(high.tip)
    prefs.edit().putString(ANCHOR, id.toString())
      .putString(SPAN, listOf(low.midi.toFloat(), a.x, a.y, a.z, high.midi.toFloat(), b.x, b.y, b.z).joinToString(",") { it.toString() })
      .putLong(AT, System.currentTimeMillis()).apply()
    // Said when they are first kept and when they have plainly moved, not each time a guide settles by a millimetre.
    val last = noted
    if (last == null || (last.first - low.tip).length > NOTE_M || (last.second - high.tip).length > NOTE_M) {
      noted = low.tip to high.tip
      log(String.format(Locale.US, "the keys are kept for next time: MIDI %d and %d, %.0f cm apart, %.0f cm from the place the device keeps",
        low.midi, high.midi, (high.tip - low.tip).length * 100, (pose.translation - middle).length * 100))
    }
  }

  /** The player does not want the keys kept, or has taken the guide away: what was kept is given up. */
  fun forget(why: String) {
    clock.removeCallbacks(save)
    pending = null
    finding?.cancel()
    saving?.cancel()
    val id = anchorId ?: stored()?.first
    if (id != null) log("the keys kept for next time are given up: $why")
    prefs.edit().remove(ANCHOR).remove(SPAN).remove(AT).apply()
    val current = session()
    if (id != null && current != null && keeping) {
      try { Anchor.unpersist(current, id) } catch (e: RuntimeException) { log("the place kept for the keys could not be given up: $e") }
    }
    try { anchor?.detach() } catch (ignored: RuntimeException) { }
    anchor = null
    anchorId = null
    noted = null
  }

  /** The setting was changed. Switched on, it is tried from the start, whatever came of it before. */
  fun changed(on: Boolean) {
    log("remembering the keyboard switched " + if (on) "on" else "off")
    if (on) {
      failed = null
      opened = false
      prefs.edit().remove(ASKED).apply()
    } else {
      forget("switched off in Settings")
    }
  }

  /** The studio is closing. What is kept stays kept; what was being asked of the device is let go. */
  fun close() {
    clock.removeCallbacks(save)
    pending = null
    finding?.cancel()
    saving?.cancel()
    try { anchor?.detach() } catch (ignored: RuntimeException) { }
    anchor = null
    anchorId = null
    opened = false
    found = null
  }

  /** For the top of the diagnostic log. */
  fun summary(): String = when {
    !activity.studioRememberKeys() -> "keys not remembered (switched off)"
    failed != null -> "keys not remembered ($failed)"
    !granted -> "keys not remembered (no permission to know the room again)"
    prefs.contains(SPAN) -> "keys kept " + ((System.currentTimeMillis() - prefs.getLong(AT, 0L)) / 3_600_000L).coerceAtLeast(0) + " h ago"
    else -> "no keys kept yet"
  }

  companion object {
    const val PERMISSION = "android.permission.SCENE_UNDERSTANDING_COARSE"
    /** How long after the keys settle they are written down. */
    const val SAVE_AFTER_MS = 3000L
    /** How long the device is given to know the room again, and to keep a new place in it. */
    const val FIND_MS = 60_000L
    const val PERSIST_MS = 20_000L
    /** A place is used for keys within this far of it. */
    const val NEAR_M = 1.5f
    private const val NOTE_M = .02f
    private const val ANCHOR = "anchor"
    private const val SPAN = "span"
    private const val AT = "at"
    private const val ASKED = "asked"
    private const val TRYING = "trying"
  }
}
