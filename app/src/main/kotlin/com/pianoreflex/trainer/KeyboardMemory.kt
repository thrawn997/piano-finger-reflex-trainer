package com.pianoreflex.trainer

import android.annotation.SuppressLint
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
import java.text.SimpleDateFormat
import java.util.Date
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
 * closed in the middle of asking the device, or while the device was at what it was asked, does not ask
 * it again until the player says so in Settings.
 */
internal class KeyboardMemory(private val activity: MainActivity, private val session: () -> Session?, private val say: (Int) -> Unit,
  private val busy: () -> Boolean, private val answered: () -> Unit) {
  private val host: StudioHost = activity.studioHost()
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
  /** The keys waiting to be written down, and the ones a place is being made for. */
  private var pending: KeyboardSpan? = null
  private var inHand: KeyboardSpan? = null
  private var noted: Pair<Vector3, Vector3>? = null
  private var keys: () -> KeyboardSpan? = { null }
  private var found: ((GuidePoint, GuidePoint, Float, KeyboardSpan?) -> Boolean)? = null
  /** Where the place was when the guide's keys were measured, in the space they were measured in. */
  private var was: Pose? = null
  /** The app is back in view: whether that space is still the one the device goes by is looked at, and yet to be seen. */
  private var looking: Job? = null
  private var unsure = false
  /** The guide brought back from the device's memory this session, and the last correction seen for it. */
  private var recalledSpan: KeyboardSpan? = null
  private var lastCorrectedSpan: KeyboardSpan? = null
  private var activeSessionAt: Long? = null
  /** Places the device kept that the trainer has lost track of have been given up, once for each time the app is open. */
  private var tidied = false
  /** The app was out of view, and what was waiting on the device was put off until it is back. */
  private var paused = false
  /** Remembering was switched off because the app closed in the middle of it. The player is told once. */
  private var stopped = false
  private var askedAt = 0L
  private var told = 0
  private var toldUntil = 0L
  /** The device's own question about the room is up. What it does to the app meanwhile is not the app's doing. */
  var asking = false
    private set
  /**
   * What there is to say to the player about their keyboard being remembered, while it is worth saying:
   * the question for as long as the device's own is up, and what came of it for a while after. The
   * studio says it in place of what it would say of the piano, so that it is not gone before it is read.
   */
  val notice: Int?
    get() = if (asking) R.string.keys_memory_ask else told.takeIf { it != 0 && SystemClock.uptimeMillis() < toldUntil }

  private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    // Answered sooner than anyone could: the device did not ask. It was refused before, or is not the device's to give.
    val unasked = !granted && SystemClock.uptimeMillis() - askedAt < NO_QUESTION_MS
    asking = false
    log("permission to know the room again " + if (granted) "given" else if (unasked) "refused without the device asking" else "refused")
    // The setting says what is so. Switched on again in Settings, the question is asked again.
    if (!granted) host.rememberKeys(false)
    if (!granted) tell(if (unasked) R.string.keys_memory_blocked else R.string.keys_memory_denied)
    answered()
    if (granted) begin()
  }

  init {
    // Something was asked of the device, or the device was at it, and the app never heard: it was closed by it, or meanwhile.
    (prefs.getString(TRYING, null) ?: prefs.getString(WAITING, null))?.let { what ->
      prefs.edit().remove(TRYING).remove(WAITING).remove(DROP).apply()
      host.rememberKeys(false)
      stopped = true
      log("the app closed while $what last time: remembering the keyboard is switched off. Settings switches it on again")
    }
    publishReport()
  }

  private fun log(line: String) = DiagLog.log("keys", line)

  private fun tell(text: Int) {
    told = text
    toldUntil = SystemClock.uptimeMillis() + NOTICE_MS
    say(text)
  }

  private val granted get() = ContextCompat.checkSelfPermission(activity, PERMISSION) == PackageManager.PERMISSION_GRANTED
  private val wanted get() = host.rememberKeys() && failed == null
  /** Whether the device has been told to keep places. Told once, it stays told for as long as the app is open. */
  private val keeping get() = try { session()?.config?.anchorPersistence == AnchorPersistenceMode.LOCAL } catch (t: Throwable) { false }

  private fun fail(why: String) {
    failed = why
    log("nothing is kept of the keys for now: $why")
  }

  /** Something asked of the device that it may not survive: written down first, so that next time it is not asked again. */
  @SuppressLint("ApplySharedPref")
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

  /** The device is at something it was asked for, and the app waits to hear. Written down for as long as it does. */
  @SuppressLint("ApplySharedPref")
  private fun waiting(what: String) {
    prefs.edit().putString(WAITING, what).commit()
  }

  private fun settled() {
    if (prefs.contains(WAITING)) prefs.edit().remove(WAITING).apply()
  }

  private fun giveUp(current: Session, id: UUID, what: String) {
    try { Anchor.unpersist(current, id) } catch (t: Throwable) { log("$what could not be given up: $t") }
  }

  private fun letGo(place: Anchor?) {
    try { place?.detach() } catch (ignored: Throwable) { }
  }

  /** [rise] is how far the higher C stood above the lower when the keys were kept, in metres; NaN where that was not written down. */
  private data class StoredSpan(val id: UUID, val low: GuidePoint, val high: GuidePoint, val pitchDeg: Float, val rise: Float = Float.NaN)

  private fun stored(): StoredSpan? {
    val id = try { prefs.getString(ANCHOR, null)?.let(UUID::fromString) } catch (e: IllegalArgumentException) { null } ?: return null
    val parts = prefs.getString(SPAN, null)?.split(',')?.map { it.toFloatOrNull() ?: return null } ?: return null
    if (parts.size !in 8..10 || parts.any { !it.isFinite() }) return null
    val pitch = if (parts.size >= 9) parts[8] else 0f
    return StoredSpan(id, GuidePoint(parts[0].toInt(), Vector3(parts[1], parts[2], parts[3])),
      GuidePoint(parts[4].toInt(), Vector3(parts[5], parts[6], parts[7])), pitch, if (parts.size == 10) parts[9] else Float.NaN)
  }

  /**
   * The player is at their own piano in the studio. Asks, the first time, to be let know the room again;
   * and where keys were kept before, looks for them.
   *
   * @param keys the keys as the guide has them.
   * @param found the two Cs and optional plane tilt, where they are now, and the keys of the guide they are
   * to take the place of, if any. Returns whether the guide took them.
   */
  fun open(keys: () -> KeyboardSpan?, found: (GuidePoint, GuidePoint, Float, KeyboardSpan?) -> Boolean) {
    this.keys = keys
    this.found = found
    if (stopped) {
      stopped = false
      tell(R.string.keys_memory_stopped)
    }
    dropLeft()
    if (paused) {
      paused = false
      if (pending != null) again(SAVE_AFTER_MS)
      lookAgain()
    }
    if (opened || !wanted) return
    if (granted) {
      opened = true
      begin()
    } else if (!prefs.getBoolean(ASKED, false) && !host.roundRunning()) {
      // Once. A player who said no is not asked again until they ask for it in Settings.
      opened = true
      prefs.edit().putBoolean(ASKED, true).apply()
      log("asking for permission to know the room again")
      try {
        asking = true
        askedAt = SystemClock.uptimeMillis()
        say(R.string.keys_memory_ask)
        permission.launch(PERMISSION)
      } catch (e: RuntimeException) {
        asking = false
        fail("could not ask for permission: $e")
      }
    }
  }

  /**
   * A place given up while there was no asking the device to give it up (the setting switched off
   * outside the studio) is given up now. Tried once: whatever comes of it, it is not tried again.
   */
  private fun dropLeft() {
    val left = prefs.getString(DROP, null) ?: return
    val current = session() ?: return
    prefs.edit().remove(DROP).apply()
    val id = try { UUID.fromString(left) } catch (e: IllegalArgumentException) { return }
    if (granted && keeps(current)) giveUp(current, id, "the place kept before the keys were given up")
  }

  /** Tells the device to keep places, if it has not been told. Returns whether it is keeping them. */
  private fun keeps(current: Session): Boolean {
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
    return keeping
  }

  private fun ready(): Boolean {
    val current = session() ?: return false
    return wanted && granted && keeps(current) && failed == null
  }

  private fun begin() {
    if (!ready() || finding?.isActive == true || anchor != null) return
    val current = session() ?: return
    val kept = stored()
    val there = guarded("asking the device which places it keeps") {
      val all = Anchor.getPersistedAnchorUuids(current)
      // A place whose name never reached the trainer, or that could not be given up when its keys were: the device keeps only so many.
      if (!tidied && saving?.isActive != true) {
        tidied = true
        val strays = all.filter { it != kept?.id }
        for (stray in strays) giveUp(current, stray, "a place the trainer no longer uses")
        if (strays.isNotEmpty()) log("the device kept ${strays.size} more than the trainer uses: given up")
      }
      kept != null && kept.id in all
    } ?: return
    if (kept == null) {
      log("no keys kept from before")
      return
    }
    if (!there) {
      log("the device no longer has the place kept for the keys: they are lined up afresh")
      prefs.edit().remove(ANCHOR).remove(SPAN).remove(AT).apply()
      recordSession("gone")
      return
    }
    val (id, low, high, pitchDeg, keptRise) = kept
    finding = activity.lifecycleScope.launch {
      try {
        val place = guarded("asking the device for the place kept for the keys") {
          when (val answer = Anchor.load(current, id)) {
            is AnchorCreateSuccess -> answer.anchor
            else -> {
              log("the device answered " + answer.javaClass.simpleName + " when asked for the place kept for the keys")
              null
            }
          }
        }
        if (place == null) {
          recordSession("load_failed")
          return@launch
        }
        anchor = place
        anchorId = id
        waiting("the device was looking for the place kept for the keys")
        val began = SystemClock.uptimeMillis()
        val pose = tracked(place, FIND_MS)
        settled()
        if (pose == null) {
          log("the place kept for the keys was not found in ${FIND_MS / 1000} s: the keys are lined up afresh")
          recordSession("not_found")
          return@launch
        }
        val came = GuidePoint(low.midi, pose.transformPoint(low.tip)) to GuidePoint(high.midi, pose.transformPoint(high.tip))
        // The device brings a place back turned a little, and a turn that is not about the upright tips the keys.
        // Which way is up it does know: the keys go back to rising as they did when they were kept.
        val (first, second) = levelled(came.first, came.second, keptRise)
        if (sound(first.tip) && sound(second.tip) && first.tip != came.first.tip) {
          log(String.format(Locale.US, "the place kept for the keys brought them back rising %+.0f mm from one C to the other, where %s: levelled about their middle",
            (came.second.tip.y - came.first.tip.y) * 1000, if (keptRise.isNaN()) "keys lie level" else String.format(Locale.US, "they were kept rising %+.0f mm", keptRise * 1000)))
        }
        if (!sound(first.tip) || !sound(second.tip)) {
          log("the place kept for the keys was found after ${SystemClock.uptimeMillis() - began} ms, but where it puts them makes no sense: the keys are lined up afresh")
          recordSession("bad_pose")
          return@launch
        }
        was = pose
        val taken = found?.invoke(first, second, pitchDeg, null) == true
        if (taken) {
          recalled(first, second, pitchDeg)
        } else {
          recalledSpan = null
          lastCorrectedSpan = null
          activeSessionAt = null
          recordSession("not_used")
        }
        log(String.format(Locale.US, "the place kept for the keys found after %d ms: MIDI %d at %.3f %.3f %.3f and MIDI %d at %.3f %.3f %.3f m, %s",
          SystemClock.uptimeMillis() - began, first.midi, first.tip.x, first.tip.y, first.tip.z, second.midi, second.tip.x, second.tip.y, second.tip.z,
          if (taken) "and the guide is drawn there" else "but the guide did not want them"))
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        if (activeSessionAt == null) recordSession("error")
        fail("looking for the keys kept from before: $t")
      } finally {
        settled()
      }
    }
  }

  /** The guide is drawn where the device says the keys are: how far out that was is told by where they turn out to be. */
  private fun recalled(first: GuidePoint, second: GuidePoint, pitchDeg: Float) {
    recalledSpan = KeyboardSpan.measure(first, second, pitchDeg = pitchDeg)
    lastCorrectedSpan = null
    activeSessionAt = recordSession("recalled")
  }

  private fun sound(at: Vector3) = at.x.isFinite() && at.y.isFinite() && at.z.isFinite()

  /** Where a place is, while the device is following it. */
  private fun seen(kept: Anchor): Pose? = try {
    kept.state.value.takeIf { it.trackingState == TrackingState.TRACKING }?.pose?.takeIf { sound(it.translation) }
  } catch (t: Throwable) {
    null
  }

  /**
   * The app is back in view. If the glasses have been off meanwhile, the space the hands are followed in may have begun
   * afresh, and the keys are somewhere else in it than where the guide has them. The place kept for them says so, as it
   * is somewhere else as well: what became of it became of the keys. The device may take a while to see the place again,
   * and may tell of it as it was before until then, or have it wrong at first. So this goes on until the place has been
   * the same for a good while, or the keys are lined up anew.
   */
  private fun lookAgain() {
    val place = anchor ?: return
    if (was == null) return
    unsure = true
    looking?.cancel()
    looking = activity.lifecycleScope.launch {
      val back = SystemClock.uptimeMillis()
      var last: Pair<Vector3, Vector3>? = null
      var same = 0L
      var off = 0f
      while (same < SAME_MS) {
        delay(LOOK_MS)
        val from = was?.inverse ?: return@launch
        val now = seen(place)
        val old = keys()
        if (now == null || old == null) {
          last = null
          continue
        }
        val (low, high) = old.ends
        val (first, second) = levelled(GuidePoint(low.midi, now.transformPoint(from.transformPoint(low.tip))),
          GuidePoint(high.midi, now.transformPoint(from.transformPoint(high.tip))), high.tip.y - low.tip.y)
        if (!sound(first.tip) || !sound(second.tip)) continue
        val still = last?.let { maxOf((it.first - first.tip).length, (it.second - second.tip).length) < STILL_M } == true
        last = first.tip to second.tip
        if (!still) continue
        off = maxOf((first.tip - low.tip).length, (second.tip - high.tip).length)
        if (off < AFRESH_M) {
          same += LOOK_MS
          continue
        }
        same = 0L
        // Not taken now: the player is at something else at the keys, or lining them up.
        if (found?.invoke(first, second, old.pitchDeg, old) != true) continue
        was = now
        unsure = false
        recalled(first, second, old.pitchDeg)
        // What was yet to be written down is the same keys, where they are now.
        if (pending != null) pending = recalledSpan
        log(String.format(Locale.US, "back in view, and the space the keys were measured in has begun afresh: by the place kept for them, seen after %d ms, they are %.0f cm from where they were in it, turned %+.0f degrees",
          SystemClock.uptimeMillis() - back, off * 100, turn(low.tip, high.tip, first.tip, second.tip)))
      }
      log(String.format(Locale.US, if (unsure) "back in view, and the space the keys were measured in is still the same: the place kept for them is within %.0f mm"
        else "the place kept for the keys has stayed where it was seen, within %.0f mm", off * 1000))
      unsure = false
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
    if (unsure) {
      // Where they were remembered may have been in a space that is gone. How far out that was cannot be told.
      recalledSpan = null
      lastCorrectedSpan = null
      activeSessionAt = null
    }
    measured(anchor?.let { seen(it) })
    if (!wanted || !granted) return
    noteCorrection(span)
    pending = span
    again(SAVE_AFTER_MS)
  }

  /** The guide's keys are where they are now, whatever they were before, or there are none. */
  private fun measured(place: Pose?) {
    looking?.cancel()
    unsure = false
    was = place
  }

  private fun noteCorrection(span: KeyboardSpan) {
    val recalled = recalledSpan ?: return
    val previous = lastCorrectedSpan
    if (previous != null) {
      val delta = drift(previous, span)
      if (delta != null && delta.totalMm < 1) return
    }
    val off = drift(recalled, span) ?: return
    val how = when {
      host.handTracker().learner.line != null -> "playing"
      host.handTracker().keyLine != null -> "hand"
      else -> "corrected"
    }
    val howPhrase = when (how) {
      "playing" -> "by playing"
      "hand" -> "by hand"
      else -> ""
    }
    val byPart = if (howPhrase.isEmpty()) "" else " $howPhrase"
    val (wasLow, wasHigh) = recalled.ends
    val (nowLow, nowHigh) = span.ends
    log(String.format(Locale.US,
      "the remembered keys were %d mm out when corrected%s (along %+d mm, up %+d mm, back %+d mm at centre), turned %+.1f degrees from where they are now; " +
        "they rose %+.0f mm from one C to the other and now rise %+.0f mm",
      off.totalMm, byPart, off.alongMm, off.upMm, off.backMm, turn(wasLow.tip, wasHigh.tip, nowLow.tip, nowHigh.tip),
      (wasHigh.tip.y - wasLow.tip.y) * 1000, (nowHigh.tip.y - nowLow.tip.y) * 1000))
    lastCorrectedSpan = span
    activeSessionAt?.let { updateSessionCorrection(it, off.totalMm, how) }
  }

  private fun again(after: Long) {
    clock.removeCallbacks(save)
    clock.postDelayed(save, after)
  }

  private val save = Runnable {
    val span = pending ?: return@Runnable
    if (!ready()) {
      pending = null
      return@Runnable
    }
    // One at a time: a place is asked for once, however often the keys settle while the device makes up its mind.
    // And a new place is not asked of the device in the middle of a round or a song, where a moment's wait would be felt.
    // Nor are keys written down from a place that may be in another space than they are.
    if (saving?.isActive == true || unsure || (place(span) == null && busy())) {
      again(BUSY_MS)
      return@Runnable
    }
    pending = null
    inHand = span
    saving = activity.lifecycleScope.launch {
      try {
        store(span)
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        fail("keeping the place of the keys: $t")
      } finally {
        if (inHand === span) inHand = null
      }
    }
  }

  /** Where the place kept is, if the device is following it and it is one these keys can be written down from. */
  private fun place(span: KeyboardSpan): Pose? {
    if (anchorId == null) return null
    val pose = anchor?.let { seen(it) } ?: return null
    val (low, high) = span.ends
    // A place is good for what is near it. A keyboard across the room from where it was has a place of its own.
    return pose.takeIf { (it.translation - (low.tip + high.tip) * .5f).length <= NEAR_M }
  }

  private suspend fun store(span: KeyboardSpan) {
    val current = session() ?: return
    val (low, high) = span.ends
    val pose = place(span) ?: make(current, (low.tip + high.tip) * .5f) ?: return
    write(span, pose)
  }

  /**
   * A new place at the middle of the keys, kept by the device. Returns where the device says it is, or
   * null where it would not make one, would not keep it, or has it somewhere other than where it was
   * asked for: keys written down from a place the device is not sure of would come back somewhere else.
   */
  private suspend fun make(current: Session, middle: Vector3): Pose? {
    val made = guarded("asking the device for a place at the keys") {
      when (val answer = Anchor.create(current, Pose(middle))) {
        is AnchorCreateSuccess -> answer.anchor
        else -> {
          log("the device answered " + answer.javaClass.simpleName + " when asked for a place at the keys")
          null
        }
      }
    } ?: return null
    var named: UUID? = null
    var taken = false
    try {
      waiting("the device was keeping a place at the keys")
      val began = SystemClock.uptimeMillis()
      named = withTimeoutOrNull(PERSIST_MS) { made.persist() }
      if (named == null) {
        log("the device did not keep the place at the keys within ${PERSIST_MS / 1000} s: nothing is kept of them this time")
        return null
      }
      val pose = tracked(made, MADE_MS)
      if (pose == null) {
        log("the device kept a place at the keys but was not following it ${MADE_MS / 1000} s later: nothing is kept of them this time")
        return null
      }
      val off = (pose.translation - middle).length
      if (!(off <= MADE_M)) {
        log(String.format(Locale.US, "the device has the place it kept %.0f cm from the keys it was asked for at: nothing is kept of them this time", off * 100))
        return null
      }
      log("the device keeps a place at the keys, after ${SystemClock.uptimeMillis() - began} ms")
      // The place before it is of no more use, whether or not it was found this time, and the device keeps only so many.
      val old = anchorId ?: stored()?.id
      val before = anchor
      finding?.cancel()
      anchor = made
      anchorId = named
      taken = true
      noted = null
      if (old != null && old != named) giveUp(current, old, "the place kept before")
      if (before !== made) letGo(before)
      return pose
    } finally {
      settled()
      if (!taken) {
        named?.let { giveUp(current, it, "the place that was not used") }
        letGo(made)
      }
    }
  }

  private fun write(span: KeyboardSpan, pose: Pose) {
    val id = anchorId ?: return
    val (low, high) = span.ends
    val from = pose.inverse
    val a = from.transformPoint(low.tip)
    val b = from.transformPoint(high.tip)
    if (!sound(a) || !sound(b)) return
    was = pose
    val values = mutableListOf(low.midi.toFloat(), a.x, a.y, a.z, high.midi.toFloat(), b.x, b.y, b.z)
    // How the keys rise from one C to the other is known whichever way the device later turns the place.
    values.add(span.pitchDeg)
    values.add(high.tip.y - low.tip.y)
    prefs.edit().putString(ANCHOR, id.toString())
      .putString(SPAN, values.joinToString(",") { it.toString() })
      .putLong(AT, System.currentTimeMillis()).apply()
    // Said when they are first kept and when they have plainly moved, not each time a guide settles by a millimetre.
    val last = noted
    if (last == null || (last.first - low.tip).length > NOTE_M || (last.second - high.tip).length > NOTE_M) {
      noted = low.tip to high.tip
      log(String.format(Locale.US, "the keys are kept for next time: MIDI %d and %d, %.0f cm apart, %.0f cm from the place the device keeps",
        low.midi, high.midi, (high.tip - low.tip).length * 100, (pose.translation - (low.tip + high.tip) * .5f).length * 100))
    }
  }

  /**
   * The app is out of view, and the device stops looking at the room: nothing is left waiting on it,
   * and an app closed while it is away has not closed in the middle of anything. What was waiting is
   * taken up again when the app is back.
   */
  fun pause() {
    clock.removeCallbacks(save)
    looking?.cancel()
    val unsaved = pending ?: inHand.takeIf { saving?.isActive == true }
    saving?.cancel()
    pending = null
    if (unsaved != null) {
      // Keys that only want writing down, from a place already kept, are written down now. Others wait.
      val pose = if (wanted && granted && !unsure) place(unsaved) else null
      if (pose != null) write(unsaved, pose) else pending = unsaved
    }
    if (finding?.isActive == true) {
      finding?.cancel()
      letGo(anchor)
      anchor = null
      anchorId = null
      opened = false
    }
    settled()
    paused = true
  }

  /** The player does not want the keys kept, or has taken the guide away: what was kept is given up. */
  fun forget(why: String) {
    clock.removeCallbacks(save)
    pending = null
    measured(null)
    finding?.cancel()
    saving?.cancel()
    settled()
    val id = anchorId ?: stored()?.id
    prefs.edit().remove(ANCHOR).remove(SPAN).remove(AT).apply()
    if (id != null) {
      log("the keys kept for next time are given up: $why")
      val current = session()
      if (current != null && granted && keeps(current)) {
        giveUp(current, id, "the place kept for the keys")
      } else {
        // The device cannot be asked now. It is asked the next time the player is at their piano in the studio.
        prefs.edit().putString(DROP, id.toString()).apply()
      }
    }
    letGo(anchor)
    anchor = null
    anchorId = null
    noted = null
    recalledSpan = null
    lastCorrectedSpan = null
    activeSessionAt = null
  }

  /** The setting was changed. Switched on, it is tried from the start, whatever came of it before. */
  fun changed(on: Boolean) {
    log("remembering the keyboard switched " + if (on) "on" else "off")
    if (on) {
      failed = null
      opened = false
      stopped = false
      told = 0
      prefs.edit().remove(ASKED).apply()
    } else {
      forget("switched off in Settings")
    }
  }

  /** The studio is closing. What is kept stays kept; what was being asked of the device is let go. */
  fun close() {
    clock.removeCallbacks(save)
    pending = null
    measured(null)
    finding?.cancel()
    saving?.cancel()
    settled()
    letGo(anchor)
    anchor = null
    anchorId = null
    opened = false
    found = null
    recalledSpan = null
    lastCorrectedSpan = null
    activeSessionAt = null
  }

  /** One line summarising the last several sessions of room memory, or null when nothing has been recalled yet. */
  fun reportLine(): String? = formatReport(parseSessions(prefs.getString(SESSIONS, null)))

  private fun publishReport() = DiagnosticReport.setRoomMemorySummary(reportLine())

  private fun recordSession(status: String): Long {
    val list = parseSessions(prefs.getString(SESSIONS, null))
    val now = maxOf(System.currentTimeMillis(), (list.lastOrNull()?.atMs ?: 0L) + 1L)
    list.add(SessionRecord(now, status))
    prefs.edit().putString(SESSIONS, serializeSessions(list)).apply()
    publishReport()
    return now
  }

  private fun updateSessionCorrection(atMs: Long, movedMm: Int, how: String) {
    val list = parseSessions(prefs.getString(SESSIONS, null))
    val idx = list.indexOfFirst { it.atMs == atMs }
    if (idx < 0) return
    list[idx] = list[idx].copy(movedMm = movedMm, how = how)
    prefs.edit().putString(SESSIONS, serializeSessions(list)).apply()
    publishReport()
  }

  /** For the top of the diagnostic log. */
  fun summary(): String = when {
    !host.rememberKeys() -> "keys not remembered (switched off)"
    failed != null -> "keys not remembered ($failed)"
    !granted -> "keys not remembered (no permission to know the room again)"
    prefs.contains(SPAN) -> "keys kept " + ((System.currentTimeMillis() - prefs.getLong(AT, 0L)) / 3_600_000L).coerceAtLeast(0) + " h ago"
    else -> "no keys kept yet"
  }

  internal data class Drift(val totalMm: Int, val alongMm: Int, val upMm: Int, val backMm: Int)

  internal data class SessionRecord(val atMs: Long, val status: String, val movedMm: Int = -1, val how: String = "")

  companion object {
    const val PERMISSION = "android.permission.SCENE_UNDERSTANDING_COARSE"
    /** How many recent room-memory recall sessions are kept for the diagnostic summary. */
    const val MAX_SESSIONS = 8
    /** How long after the keys settle they are written down. */
    const val SAVE_AFTER_MS = 3000L
    /** How long a place that has to be made waits for a round or a song before it looks again. */
    const val BUSY_MS = 1000L
    /** How long the device is given to know the room again, and to keep a new place in it. */
    const val FIND_MS = 60_000L
    const val PERSIST_MS = 20_000L
    /** How long the device is given to say where a place it has just kept is, and how near the keys it has to be. */
    const val MADE_MS = 5000L
    const val MADE_M = .10f
    /** A place is used for keys within this far of it. */
    const val NEAR_M = 1.5f
    /** Back in view, how often the place is looked at, and for how long it has to be where it was for the space to be the same. */
    const val LOOK_MS = 250L
    const val SAME_MS = 20_000L
    /** The place has settled once it puts the keys within this of where it did the time before. */
    const val STILL_M = .01f
    /**
     * Keys this far from where they were are in a space that has begun afresh. In the same one the device has a place
     * within two centimetres of where it had it before, which is no reason to move keys that were lined up by hand.
     */
    const val AFRESH_M = .04f
    /** An answer to the question about the room that comes sooner than this was not the player's. */
    const val NO_QUESTION_MS = 400L
    /** How long what came of the question, or of the app closing in the middle of it, is said for. */
    const val NOTICE_MS = 20_000L
    private const val NOTE_M = .02f
    private const val ANCHOR = "anchor"
    private const val SPAN = "span"
    private const val AT = "at"
    private const val ASKED = "asked"
    private const val TRYING = "trying"
    private const val WAITING = "waiting"
    private const val DROP = "drop"
    private const val SESSIONS = "sessions"

    /**
     * Two Cs brought back by the device, put back to rising [rise] metres from the lower to the higher,
     * about their middle and no further apart than they were. Where [rise] was never written down they
     * are laid level if they slope more than a keyboard on a stand does, and otherwise left alone.
     */
    internal fun levelled(low: GuidePoint, high: GuidePoint, rise: Float): Pair<GuidePoint, GuidePoint> {
      val line = high.tip - low.tip
      val want = if (rise.isFinite()) rise else if (kotlin.math.abs(line.y) > line.length * MAX_SLOPE) 0f else return low to high
      val flat = kotlin.math.hypot(line.x, line.z)
      if (kotlin.math.abs(line.y - want) < LEVEL_M || flat < 1e-4f || kotlin.math.abs(want) >= line.length) return low to high
      val run = kotlin.math.sqrt(line.length * line.length - want * want) / flat
      val half = Vector3(line.x * run, want, line.z * run) * .5f
      val middle = (low.tip + high.tip) * .5f
      return GuidePoint(low.midi, middle - half) to GuidePoint(high.midi, middle + half)
    }

    /** How far the line from [wasLow] to [wasHigh] is turned about the upright from the one from [nowLow] to [nowHigh], in degrees. */
    internal fun turn(wasLow: Vector3, wasHigh: Vector3, nowLow: Vector3, nowHigh: Vector3): Float {
      val was = kotlin.math.atan2(wasHigh.z - wasLow.z, wasHigh.x - wasLow.x)
      val now = kotlin.math.atan2(nowHigh.z - nowLow.z, nowHigh.x - nowLow.x)
      var by = Math.toDegrees((was - now).toDouble()).toFloat()
      while (by > 180f) by -= 360f
      while (by < -180f) by += 360f
      return by
    }

    /** Keys kept before their rise was written down are levelled only when they slope more than this: about three degrees. */
    internal const val MAX_SLOPE = .05f
    /** A rise is not put right for less than this. */
    internal const val LEVEL_M = .003f

    internal fun drift(recalled: KeyboardSpan, corrected: KeyboardSpan): Drift? {
      val overlapLow = maxOf(recalled.first, corrected.first)
      val overlapHigh = minOf(recalled.last, corrected.last)
      val lowWhite = if (overlapLow <= overlapHigh) overlapLow else recalled.first
      val highWhite = if (overlapLow <= overlapHigh) overlapHigh else recalled.last
      val dLow = corrected.at(lowWhite) - recalled.at(lowWhite)
      val dHigh = corrected.at(highWhite) - recalled.at(highWhite)
      if (!dLow.x.isFinite() || !dLow.y.isFinite() || !dLow.z.isFinite() ||
        !dHigh.x.isFinite() || !dHigh.y.isFinite() || !dHigh.z.isFinite()) return null
      val totalMm = kotlin.math.round(maxOf(dLow.length, dHigh.length) * 1000f).toInt()
      val mid = (dLow + dHigh) * .5f
      val spanVec = recalled.at(recalled.last) - recalled.at(recalled.first)
      val spanLen = spanVec.length
      val alongDir = if (spanLen > 1e-4f) spanVec / spanLen else Vector3(1f, 0f, 0f)
      val alongMm = kotlin.math.round(mid.dot(alongDir) * 1000f).toInt()
      val upMm = kotlin.math.round(mid.dot(recalled.surfaceUp) * 1000f).toInt()
      val backMm = kotlin.math.round(mid.dot(recalled.standBack) * 1000f).toInt()
      return Drift(totalMm, alongMm, upMm, backMm)
    }

    internal fun parseSessions(raw: String?): MutableList<SessionRecord> {
      val list = mutableListOf<SessionRecord>()
      if (raw.isNullOrBlank()) return list
      for (line in raw.split('\n')) {
        if (line.isBlank()) continue
        val parts = line.split('|')
        if (parts.size < 2) continue
        val at = parts[0].toLongOrNull() ?: continue
        val status = parts[1].ifEmpty { continue }
        val moved = parts.getOrNull(2)?.toIntOrNull() ?: -1
        val how = parts.getOrNull(3) ?: ""
        list.add(SessionRecord(at, status, moved, how))
      }
      return list
    }

    internal fun serializeSessions(list: List<SessionRecord>): String =
      list.takeLast(MAX_SESSIONS).joinToString("\n") { r -> "${r.atMs}|${r.status}|${r.movedMm}|${r.how}" }

    internal fun formatReport(list: List<SessionRecord>): String? {
      if (list.isEmpty()) return null
      val fmt = SimpleDateFormat("MM-dd", Locale.US)
      val recalled = list.count { it.status == "recalled" }
      val prefix = if (list.size == 1) "Room memory (1 session, $recalled recalled): "
      else "Room memory (last ${list.size} sessions, $recalled recalled): "
      val items = list.joinToString("; ") { r ->
        val date = fmt.format(Date(r.atMs))
        when (r.status) {
          "recalled" -> if (r.movedMm >= 0) {
            val by = when (r.how) {
              "playing" -> " by playing"
              "hand" -> " by hand"
              else -> ""
            }
            "$date recalled, moved ${r.movedMm} mm$by"
          } else {
            "$date recalled, not moved"
          }
          "gone" -> "$date not recalled (anchor gone)"
          "not_found" -> "$date not recalled (not found)"
          "load_failed" -> "$date not recalled (load failed)"
          "bad_pose" -> "$date not recalled (bad pose)"
          "not_used" -> "$date not recalled (not used)"
          else -> "$date not recalled"
        }
      }
      return prefix + items
    }
  }
}
