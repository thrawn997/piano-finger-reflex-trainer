package com.pianoreflex.trainer

import android.os.SystemClock
import android.view.View
import android.widget.Button
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Practice on a real MIDI piano, with everything the player needs where they are already looking:
 * down at the keys. A card above the keys carries the hand, finger and note, the result of each
 * press and the steps of lining the guide up; the key that was played lights up, green or red, with
 * a symbol blooming above it; amber pointers mark keys only when asked.
 *
 * The guide lines itself up: with the hands being followed, a few notes are enough for the keys to
 * be found from the playing (see [KeyboardLearner]), and the guide appears on them and follows them if
 * they turn up somewhere else. It can also be lined up by hand, by holding two Cs with the right index
 * finger one after the other, or, between rounds and with no button pressed, both at once with an index
 * finger each; that stands until the playing plainly says the keys are somewhere else. The alignment is kept
 * while the card is out of sight (another tab, the virtual piano, the home space) and shown again on return.
 *
 * The keys are measured in the space the hands are followed in, and the guide is drawn in the app's
 * own space. The device moves the one against the other now and then, coming back from another app or
 * finding its place in the room again after the player has walked off, so the guide is drawn afresh
 * whenever that has happened: see [spaceChecked].
 */
internal class RealPianoGuide(
  private val activity: MainActivity,
  private val session: Session,
  private val model: GltfModel,
  strikes: Map<Strike, GltfModel>,
  lights: Map<KeyLight, GltfModel>,
  private val say: (Int) -> Unit,
  private val eyes: () -> Vector3? = { null },
  private val suppressIdleCard: () -> Boolean = { false },
  private val guideAnchors: () -> GuideCue? = { null },
) {
  private val host: StudioHost = activity.studioHost()
  private val button = activity.findViewById<Button>(R.id.studioGuide)
  private val markers = mutableListOf<GltfModelEntity>()
  private val effects = PianoStrikeEffects(activity, session, strikes, lights, PianoStrikeEffects.QUIET_MS)
  private var card: PanelEntity? = null
  private var cardView: KeyboardPromptView? = null
  /** The key a run goes back to after a slip. Made as the first run is asked for, and not while one is played. */
  private var wanted: WantedKey? = null
  /** Where the card was last put while following the finger, in the tracker's space. */
  private var cardNear: Vector3? = null
  private var cardMovedAt = 0L
  private var previousPrompt: KeyboardPrompt? = null
  private var previousRoundCue: GuideCue? = null
  private var hint = false
  private var visible = false
  private var aligning = false
  private var low: GuidePoint? = null
  /**
   * Where the other index fingertip was while the first C was held, when both hands were in view. Which of
   * the two was on the key is a guess until the second C is held: the pair that measures as a keyboard is it.
   */
  private var lowOther: GuidePoint? = null
  private var pendingHigh: GuidePoint? = null
  private var pendingSpan: KeyboardSpan? = null
  private var span: KeyboardSpan? = null
  /** The line the guide is drawn by when it lined itself up from the playing; null while lined up by hand, or not at all. */
  private var learnt: KeyboardLearner.Line? = null
  /**
   * The guide is drawn where the keys were the last time the app was used, by a place the device kept in
   * the room. That is right to a centimetre or two at best, so it stands only until the playing says
   * where the keys are, and the hands are not checked against it.
   */
  private var recalled = false
  /** The white key the card floats above on a guide that lined itself up, kept so that it does not wander as the line settles. */
  private var cardWhite: Float? = null
  /** The player took the guide away. It does not come back by itself, this time or the next, until the player asks for a guide again. */
  private var dismissed = host.guideDismissed()
    set(value) {
      if (field != value) host.guideDismissed(value)
      field = value
    }
  /** Drawing the guide failed. It is not tried again with every note, only once a guide is asked for or shown anew. */
  private var gaveUp = false
  private var lastCue: GuideCue? = null
  private var capture: Job? = null
  private var timeout: Job? = null
  private var audition: GuideCue? = null
  private var restoreEndpoints: Job? = null
  private var message = R.string.guide_first
  private var tooFarNoted = false
  private var manualOffsetNoted = false
  /** Both index fingertips and wrists as last seen, left then right, and when: for single-step and two-C alignment. */
  private val index = arrayOfNulls<Vector3>(2)
  private val wrists = arrayOfNulls<Vector3>(2)
  private val indexAt = LongArray(2)
  /** The last C played outside a round and when, in case the next note is the C that goes with it. */
  private var loneC = -1
  private val held = HeldCs()
  private var loneCAt = 0L
  private var together: Job? = null
  /** Where the guide's fixed points fell in the space it is drawn in when it was last drawn there. */
  private var drawnAt: List<Vector3>? = null
  private var spaceMoves = 0
  private var watch: Job? = null
  private val originChanged = Runnable { spaceChecked("the device says its space has moved") }

  // Triads are a short MIDI-only round. A phone tap has no key-up information.
  private val triadButton = activity.findViewById<Button>(R.id.studioTriads)
  private val downKeys = mutableSetOf<Int>()
  private var triads: TriadRound? = null
  private var triadAnswer: TriadRound.Answer? = null
  private var triadDelay: Job? = null
  private var waitForLift = false

  // The picture check: a line down one white key at a time, pressed where it is seen. See [PictureCheck].
  private val pictureButton = activity.findViewById<Button>(R.id.studioPicture)
  private var picture: PictureCheck? = null
  private var pictureModel: GltfModel? = null
  private var pictureLine: GltfModelEntity? = null
  private var pictureJob: Job? = null
  private var pictureIdle: Job? = null
  /** What the card says of the last press: 0 for nothing, else a key that was not the lit one or a fingertip that could not be read. */
  private var pictureSaid = 0
  private var pictureReading = false
  /** Whether the check just finished was steady enough to draw by. */
  private var pictureMoved = false
  /** What the last finished check found, kept for as long as the keys stay lined up as they were. */
  var pictureOff: PictureCheck.Result? = null
    private set
  /**
   * How far along the keys everything at them is drawn from where they were lined up, in metres, to
   * the right being positive: what the picture checks have measured. Only what is drawn is moved by
   * it. The hands are still checked against the keys as they were lined up.
   */
  var pictureShift = 0f
    private set
  private var shiftedFrom: KeyboardSpan? = null
  private var shiftedTo: KeyboardSpan? = null

  /** The keys as they are drawn: [measured] moved by what the picture checks found. */
  private fun drawn(measured: KeyboardSpan): KeyboardSpan {
    if (pictureShift == 0f) return measured
    shiftedTo?.let { if (shiftedFrom === measured) return it }
    return measured.shifted(pictureShift).also {
      shiftedFrom = measured
      shiftedTo = it
    }
  }

  /** The keys are lined up anew: what was measured was measured against the keys as they were lined up then. */
  private fun dropPicture() {
    if (pictureShift != 0f) DiagLog.log("studio", "picture check: the keys are lined up anew, so nothing is drawn moved any more (it was %+.1f mm along the keys)".format(java.util.Locale.US, pictureShift * 1000f))
    pictureShift = 0f
    shiftedFrom = null
    shiftedTo = null
    pictureOff = null
  }

  /** Draws everything at the keys moved by what a finished check found, unless its presses were too far apart to go by. */
  private fun applyPicture(result: PictureCheck.Result): Boolean {
    if (result.alongSpreadMm > PictureCheck.STEADY_MM) {
      DiagLog.log("studio", "picture check: the presses were %.1f mm apart along the keys, too far to draw by; nothing is moved".format(java.util.Locale.US, result.alongSpreadMm))
      return false
    }
    val before = pictureShift
    pictureShift = (before + result.alongMm / 1000f).coerceIn(-PictureCheck.MOST_MM / 1000f, PictureCheck.MOST_MM / 1000f)
    shiftedFrom = null
    shiftedTo = null
    DiagLog.log("studio", "picture check: everything at the keys is now drawn %+.1f mm along them from where they were lined up (it was %+.1f mm)"
      .format(java.util.Locale.US, pictureShift * 1000f, before * 1000f))
    return true
  }

  private fun startPicture() {
    val measured = span
    when {
      !visible -> return
      host.roundRunning() -> return say(R.string.guide_between_rounds)
      !host.midiConnected() -> return say(R.string.guide_connect)
      aligning || measured == null -> return say(R.string.picture_align)
    }
    stopTriads(false)
    restoreEndpoints?.cancel()
    audition = null
    together?.cancel()
    loneC = -1
    effects.hideAll()
    hideMastery()
    if (!host.handsRunning()) host.startHands()
    val check = PictureCheck(PictureCheck.keysFor(measured))
    picture = check
    pictureSaid = 0
    pictureReading = false
    pictureButton.setText(R.string.picture_stop)
    setMessage(R.string.picture_tip)
    DiagLog.log("studio", "picture check: started on keys " + check.keys.joinToString(", ") { StudioKeys.semitoneOfWhite(it).toString() } +
      ", the keys being " + (if (recalled) "where they were last time" else if (learnt != null) "found from the playing" else "lined up by hand"))
    pictureJob = activity.lifecycleScope.launch {
      try {
        // Loaded when it is first wanted, and by itself: nothing else is being loaded between rounds.
        val model = pictureModel ?: GltfModel.create(session, java.nio.file.Paths.get("studio/key_line.glb")).also { pictureModel = it }
        if (picture !== check) return@launch
        pictureLine = pictureLine ?: GltfModelEntity.create(session, model).apply {
          setEnabled(false)
          parent = session.scene.activitySpace
        }
        DiagLog.log("studio", "picture check: the line is drawn")
        updateCue()
        pictureWaits(check)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        DiagLog.log("studio", "picture check: the line could not be drawn: $e")
        stopPicture("the line could not be drawn", R.string.picture_no_line)
      }
    }
  }

  /** Gives the check up if no key is pressed for a long while. */
  private fun pictureWaits(check: PictureCheck) {
    pictureIdle?.cancel()
    pictureIdle = activity.lifecycleScope.launch {
      delay(PictureCheck.IDLE_MS)
      if (picture === check) stopPicture("no key was pressed for a minute", R.string.picture_stopped)
    }
  }

  /** Ends the check, finished or not. Given up part of the way through, what it had measured is only in the log. */
  fun stopPicture(why: String, tell: Int = 0, redraw: Boolean = true) {
    val check = picture ?: return
    picture = null
    pictureJob?.cancel()
    pictureIdle?.cancel()
    pictureReading = false
    pictureSaid = 0
    try { pictureLine?.setEnabled(false) } catch (_: IllegalStateException) { }
    pictureButton.setText(R.string.picture_open)
    if (check.current != null) {
      DiagLog.log("studio", "picture check: abandoned after ${check.presses.size} of ${check.keys.size} keys, $why" +
        (if (check.unread > 0) ", ${check.unread} presses not read" else ""))
      host.updateLogCopy()
    }
    lastCue = null
    effects.hideAll()
    if (redraw) updateCue()
    // Said after the guide's own line, which the redrawing has just put back.
    if (tell != 0) say(tell)
  }

  /** A key played while the check is on. The check takes every note, so nothing else is made of it. */
  private fun pictureKey(check: PictureCheck, midi: Int) {
    val measured = span ?: return stopPicture("the keys were lost", R.string.picture_stopped)
    val white = check.current ?: return
    // One press is read at a time, and nothing is read until the line is there to be pressed on.
    if (pictureReading || pictureLine?.isEnabled() != true) return
    pictureWaits(check)
    val lit = StudioKeys.semitoneOfWhite(white)
    if (midi != lit) {
      pictureSaid = R.string.picture_other_key
      updateCue()
      return
    }
    pictureReading = true
    // A point is at the lit key if it is about the height of the keys and no further up or down them than a key is long.
    val onKey = { tip: Vector3 ->
      val beside = measured.aside(white, tip)
      if (kotlin.math.abs(beside[0]) > 1.5f || beside[1] !in -2f..5f) Float.NaN else measured.keysFrom(midi, tip.x, tip.z)
    }
    host.handTracker().fingertip(midi, onKey) { seen ->
      if (picture !== check) return@fingertip
      pictureReading = false
      val now = span
      val tip = seen.tip
      if (now == null) return@fingertip stopPicture("the keys were lost", R.string.picture_stopped)
      if (tip == null) {
        check.unread()
        pictureSaid = R.string.picture_unread
        DiagLog.log("studio", "picture check: key $lit pressed, fingertip not read: ${seen.why}")
        updateCue()
        return@fingertip
      }
      // Against the line as it is drawn: after an earlier check that is what is left over.
      val press = check.pressed(drawn(now), tip) ?: return@fingertip
      pictureSaid = 0
      DiagLog.log("studio", PictureCheck.line(press, seen.right, seen.finger) + (if (seen.byPlace) ", taken as the index fingertip on the key" else ""))
      host.chime(1)
      val result = check.result()
      if (result == null) {
        updateCue()
        return@fingertip
      }
      pictureOff = result
      DiagLog.log("studio", result.line())
      pictureMoved = applyPicture(result)
      host.updateLogCopy()
      pictureIdle?.cancel()
      updateCue()
      cardView?.right()
      pictureJob = activity.lifecycleScope.launch {
        delay(PictureCheck.TOLD_MS)
        if (picture === check) stopPicture("finished")
      }
    }
  }

  private fun drawPicture(check: PictureCheck, measured: KeyboardSpan) {
    val result = check.result()
    val white = check.current
    val instruction = when {
      result != null -> {
        val off = Math.round(result.alongMm)
        val within = Math.round(result.alongSpreadMm)
        if (!pictureMoved) KeyboardNotice(KeyboardNotice.Badge.RETRY, activity.getString(R.string.picture_unsteady),
          activity.getString(R.string.picture_unsteady_detail, within), KeyboardNotice.Tone.WARN)
        else KeyboardNotice(KeyboardNotice.Badge.DONE, activity.getString(if (off == 0) R.string.picture_done else R.string.picture_moved), when {
          off > 0 -> activity.getString(R.string.picture_result_right, off, within)
          off < 0 -> activity.getString(R.string.picture_result_left, -off, within)
          else -> activity.getString(R.string.picture_result_on, within)
        }, KeyboardNotice.Tone.GOOD)
      }
      pictureSaid == R.string.picture_other_key -> notice(KeyboardNotice.Badge.RETRY, R.string.picture_other_key, R.string.picture_other_key_detail, KeyboardNotice.Tone.WARN)
      pictureSaid == R.string.picture_unread -> notice(KeyboardNotice.Badge.RETRY, R.string.picture_unread, R.string.picture_unread_detail, KeyboardNotice.Tone.WARN)
      else -> notice(KeyboardNotice.Badge.PLAY, R.string.picture_card, R.string.picture_card_detail)
    }
    cardView().apply {
      offerStart(false)
      offerSkip(false)
      offerHint(false)
      display(instruction)
      progress(check.presses.size, check.keys.size)
    }
    putCard(measured.promptPose)
    drawnAt = whereDrawn()
    markers.forEach { it.setEnabled(false) }
    val line = pictureLine ?: return
    val on = white?.let { drawn(measured).lightPose(StudioKeys.semitoneOfWhite(it)) }
    if (on == null) {
      line.setEnabled(false)
      return
    }
    val scene = session.scene
    // Exactly where the light of that key is drawn: the line is the middle of what a round would show there.
    line.setPose(scene.perceptionSpace.transformPoseTo(on, scene.activitySpace))
    line.setScale(measured.keyScale)
    line.setEnabled(true)
  }

  private fun startTriads() {
    val measured = span
    when {
      !visible -> return
      host.roundRunning() -> return say(R.string.guide_between_rounds)
      !host.midiConnected() -> return say(R.string.guide_connect)
      aligning || measured == null -> return say(R.string.triads_align)
    }
    val low = measured.ends.first.midi
    val octaves = (measured.ends.second.midi - low) / 12
    if (octaves < 1) return say(R.string.triads_align)
    val base = low + 12 * ((octaves - 1) / 2)
    stopPicture("triads were begun", redraw = false)
    restoreEndpoints?.cancel()
    audition = null
    together?.cancel()
    loneC = -1
    effects.hideAll()
    hideMastery()
    triads = TriadRound(base, SystemClock.elapsedRealtime())
    waitForLift = downKeys.isNotEmpty()
    triadButton.setText(R.string.triads_stop)
    setMessage(R.string.triads_tip)
    DiagLog.log("triads", "started at MIDI $base, window ${TriadRound.WINDOW_MS} ms")
    updateCue()
    triads?.ready(SystemClock.elapsedRealtime())
  }

  fun stopTriads(redraw: Boolean = true) {
    if (triads == null) return
    triadDelay?.cancel()
    triadDelay = null
    triadAnswer = null
    triads = null
    triadButton.setText(R.string.triads_open)
    lastCue = null
    effects.hideAll()
    if (redraw) updateCue()
  }

  fun triadDisconnected() {
    downKeys.clear()
    stopTriads()
    stopPicture("the keyboard was disconnected", R.string.picture_stopped)
  }

  fun triadKey(note: Int, down: Boolean, at: Long): Boolean {
    if (down) downKeys.add(note) else downKeys.remove(note)
    val round = triads ?: return false
    if (triadAnswer != null || round.finished) return true
    if (waitForLift) {
      if (downKeys.isEmpty()) {
        waitForLift = false
        round.ready(SystemClock.elapsedRealtime())
        updateCue()
      }
      return true
    }
    val answer = round.key(note, down, at) ?: return true
    triadAnswer = answer
    val right = answer.verdict == TriadRound.Verdict.RIGHT
    if (right) for (key in round.chord.keys) strike(key, Strike.RIGHT)
    else for (key in answer.notes.filterNot { it in round.chord.keys }) strike(key, Strike.WRONG)
    DiagLog.log("triads", "target ${round.chord.keys}, ${answer.verdict}, reaction ${answer.reactionMs} ms")
    updateCue()
    triadDelay = activity.lifecycleScope.launch {
      delay(if (right) 700 else 950)
      triadAnswer = null
      round.advance(answer, SystemClock.elapsedRealtime())
      waitForLift = downKeys.isNotEmpty()
      updateCue()
      if (round.finished) {
        DiagLog.log("triads", "finished, ${round.firstTry}/6 on the first try")
        host.updateLogCopy()
        delay(3000)
        stopTriads()
      }
    }
    return true
  }

  private fun drawTriads(round: TriadRound, measured: KeyboardSpan) {
    val answer = triadAnswer
    val chord = if (round.finished) null else round.chord
    val instruction = when {
      chord == null -> KeyboardNotice(KeyboardNotice.Badge.DONE, activity.getString(R.string.triads_done),
        activity.getString(R.string.triads_result, round.firstTry), KeyboardNotice.Tone.GOOD)
      answer?.verdict == TriadRound.Verdict.RIGHT -> KeyboardNotice(KeyboardNotice.Badge.DONE, chord.spelling,
        activity.getString(R.string.triads_time, answer.reactionMs), KeyboardNotice.Tone.GOOD)
      answer != null -> notice(KeyboardNotice.Badge.RETRY, R.string.triads_retry,
        if (answer.verdict == TriadRound.Verdict.EXTRA) R.string.triads_just_three else R.string.triads_together, KeyboardNotice.Tone.WARN)
      waitForLift -> notice(KeyboardNotice.Badge.PLAY, R.string.triads_lift, 0)
      else -> {
        val hand = when (host.handFilter()) {
          1 -> R.string.triads_right
          2 -> R.string.triads_left
          else -> R.string.triads_either
        }
        KeyboardNotice(KeyboardNotice.Badge.THREE,
          activity.getString(if (chord.minor) R.string.triads_minor else R.string.triads_major, chord.rootName),
          activity.getString(hand, chord.spelling))
      }
    }
    cardView().apply {
      offerStart(false)
      offerSkip(false)
      offerHint(false)
      display(instruction)
      progress(round.done, 6)
    }
    putCard(measured.promptPose)
    drawnAt = whereDrawn()
    val keys = if (answer == null && !waitForLift && chord != null) chord.keys else emptyList()
    val scene = session.scene
    if (keys.isNotEmpty()) pointer(2)
    markers.forEachIndexed { i, marker ->
      keys.getOrNull(i)?.let { midi ->
        marker.setPose(scene.perceptionSpace.transformPoseTo(Pose(drawn(measured).markerAtMidi(midi)), scene.activitySpace))
      }
      marker.setEnabled(i < keys.size)
    }
  }

  init {
    triadButton.setOnClickListener { if (triads == null) startTriads() else stopTriads() }
    pictureButton.setOnClickListener { if (picture == null) startPicture() else stopPicture("stopped by the player", R.string.picture_stopped) }
    try {
      session.scene.activitySpace.addOriginChangedListener(androidx.core.content.ContextCompat.getMainExecutor(activity), originChanged)
    } catch (e: RuntimeException) {
      // The guide still checks for itself once a second while it is in view.
      DiagLog.log("studio", "the device will not say when its space moves: $e")
    }
    button.setOnClickListener {
      gaveUp = false
      when {
        aligning -> {
          clear()
          say(host.statusReal())
          // Not lined up by hand after all: the keys found from the playing will do, where there are any.
          keysChanged()
        }
        span != null -> {
          clear()
          // Taken away on purpose: it is not for the playing to bring it back, nor for next time to.
          dismissed = true
          DiagLog.log("studio", "real key guide removed by the player")
          say(R.string.guide_removed)
          onRemoved?.invoke()
        }
        host.roundRunning() -> say(R.string.guide_between_rounds)
        !host.midiConnected() -> say(R.string.guide_connect)
        else -> {
          aligning = true
          // A guide is wanted again, whichever way it comes to be lined up.
          dismissed = false
          index[0] = null
          index[1] = null
          wrists[0] = null
          wrists[1] = null
          step(R.string.guide_first, firstStep())
          updateButton()
          // Lining up takes a few seconds; the effects for the round that follows are built meanwhile.
          effects.prepare()
          if (!host.handsRunning()) host.startHands()
          restartTimeout()
        }
      }
    }
  }

  private fun restartTimeout() {
    timeout?.cancel()
    timeout = activity.lifecycleScope.launch {
      delay(45_000)
      clear()
      say(R.string.guide_timeout)
      keysChanged()
    }
  }

  private fun setMessage(id: Int) {
    message = id
    say(id)
  }

  // ---- The card ----

  private fun notice(badge: KeyboardNotice.Badge, title: Int, detail: Int, tone: KeyboardNotice.Tone = KeyboardNotice.Tone.CALM) =
    KeyboardNotice(badge, activity.getString(title), if (detail == 0) "" else activity.getString(detail), tone)

  private fun firstStep(tone: KeyboardNotice.Tone = KeyboardNotice.Tone.CALM) =
    notice(KeyboardNotice.Badge.ONE, R.string.guide_card_first, R.string.guide_card_first_detail, tone)

  private fun secondStep(tone: KeyboardNotice.Tone = KeyboardNotice.Tone.CALM) =
    notice(KeyboardNotice.Badge.TWO, R.string.guide_card_second, R.string.guide_card_second_detail, tone)

  private fun thirdStep(tone: KeyboardNotice.Tone = KeyboardNotice.Tone.CALM) =
    notice(KeyboardNotice.Badge.THREE, R.string.guide_card_third, R.string.guide_card_third_detail, tone)

  /** One step of lining up: the full sentence on the status line, the short form on the card and aloud. */
  private fun step(status: Int, short: KeyboardNotice, skippable: Boolean = false, why: String = "") {
    setMessage(status)
    // Every card of lining up one key at a time is in the log with what led to it: a press turned down says why.
    if (why.isNotEmpty()) DiagLog.log("studio", "lining up one key at a time: \"${short.title}\", $why")
    try {
      cardView().apply {
        offerHint(false)
        offerStart(false)
        offerSkip(skippable)
        display(short)
      }
    } catch (e: RuntimeException) {
      // The steps are still on the status line.
      DiagLog.log("studio", "no card for the alignment steps: $e")
    }
    host.speak(short.title)
  }

  /** How the last round went, and in its last line what a touch of the card begins: the same again, or whatever the console has by now. */
  private fun recap(title: String, detail: String) = KeyboardNotice(KeyboardNotice.Badge.PLAY, title,
    host.otherRound()?.let { detail.substringBeforeLast('\n') + "\n" + activity.getString(R.string.card_recap_other, it) } ?: detail, KeyboardNotice.Tone.GOOD)

  private fun cardView(): KeyboardPromptView {
    cardView?.let { return it }
    val view = KeyboardPromptView(activity).apply {
      setOnClickListener {
        if (offersStart) {
          host.startRound()
        } else if (offersSkip && aligning && pendingHigh != null) {
          finishTwoPoint()
        } else if (host.keyboardPrompt() != null) {
          hint = true
          host.onHintShown()
          updateCue()
        }
      }
      // Having a listener makes a view clickable. It is only so while a tap would do something.
      isClickable = false
      isFocusable = false
    }
    val scene = session.scene
    // Out of sight until there is somewhere to put it: beside the finger, then above the measured keys.
    card = PanelEntity.create(session, view, FloatSize2d(CARD_WIDTH, CARD_HEIGHT), "Piano hand and note", Pose()).apply {
      cornerRadius = .010f
      setEnabled(false)
      parent = scene.activitySpace
    }
    cardView = view
    return view
  }

  /** The panels lean another way now: the card at the keys with them, if it is there. */
  fun leanChanged() {
    val measured = span ?: return
    if (visible && card?.isEnabled() == true && !aligning) putCard(measured.promptPose)
  }

  private fun putCard(at: Pose) {
    val scene = session.scene
    card?.setPose(scene.perceptionSpace.transformPoseTo(at, scene.activitySpace))
    card?.setEnabled(visible)
  }

  fun show(show: Boolean) {
    if (show == visible) {
      // The studio has just written its own status line; the guide's instruction belongs there while it is in use.
      if (show && (aligning || span != null)) say(message)
      return
    }
    visible = show
    triadButton.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) stopTriads(false)
    pictureButton.visibility = if (show) View.VISIBLE else View.GONE
    if (!show) stopPicture("the guide went out of view", redraw = false)
    button.visibility = if (show) View.VISIBLE else View.GONE
    watch?.cancel()
    watch = null
    if (show) {
      watch = activity.lifecycleScope.launch {
        while (isActive) {
          delay(SPACE_CHECK_MS)
          spaceChecked("noticed while in view")
        }
      }
    }
    if (!show) {
      // Half-way through lining up there is nothing worth keeping, and a late capture must not land on a later visit.
      if (aligning) clear() else hide()
    } else if (span != null) {
      // Away from view is when the device is likeliest to have moved its space: said in the log, and drawn for it below.
      spaceChecked("on coming back into view")
      lastCue = null
      say(message)
      updateCue()
      effects.prepare()
    } else {
      gaveUp = false
      // The keys may have been found while the guide was out of sight.
      keysChanged()
      // A guide may line itself up in the middle of a round. Its effects are built now, not then.
      if (host.handTracker().learning && !dismissed) effects.prepare()
    }
  }

  /** That the keys are lined up, and by how many holds in a row, so that one knows whether to go on. */
  private fun linedUp(): KeyboardNotice {
    val count = held.count
    if (count < 2) return notice(KeyboardNotice.Badge.PLAY, R.string.guide_card_ready, R.string.guide_card_ready_detail, KeyboardNotice.Tone.GOOD)
    return KeyboardNotice(KeyboardNotice.Badge.PLAY, activity.getString(if (count < HeldCs.ENOUGH) R.string.guide_card_better else R.string.guide_card_best),
      activity.getString(R.string.guide_card_holds, count), KeyboardNotice.Tone.GOOD)
  }

  /** Puts everything out of sight but keeps the alignment. */
  private fun hide() {
    restoreEndpoints?.cancel()
    audition = null
    together?.cancel()
    loneC = -1
    try {
      card?.setEnabled(false)
      markers.forEach { it.setEnabled(false) }
      wanted?.hide()
    } catch (e: IllegalStateException) {
      DiagLog.log("studio", "guide already unavailable: $e")
    }
    effects.hideAll()
    hideMastery()
    lastCue = null
  }

  private fun updateButton() {
    button.setText(when {
      aligning -> R.string.guide_cancel
      span != null -> R.string.guide_hide
      else -> R.string.guide_align
    })
  }

  // ---- Lining up ----

  fun hand(right: Boolean, tracked: Boolean, xyz: FloatArray) {
    val side = if (right) 1 else 0
    fun joint(jointIndex: Int): Vector3? {
      val i = jointIndex * 3
      return if (tracked && xyz[i].isFinite() && xyz[i + 1].isFinite() && xyz[i + 2].isFinite()) Vector3(xyz[i], xyz[i + 1], xyz[i + 2]) else null
    }
    val seen = joint(HandTracker.TIPS[1])
    val seenWrist = joint(HandTracker.WRIST)
    val now = SystemClock.uptimeMillis()
    index[side] = seen
    wrists[side] = seenWrist
    indexAt[side] = now
    if (!aligning) return
    val finger = seen ?: return
    val other = 1 - side
    val otherFresh = index[other] != null && now - indexAt[other] <= SEEN_MS
    val preferred = when {
      !otherFresh -> side
      low == null -> if (index[0]!!.y <= index[1]!!.y + .01f) 0 else 1
      pendingHigh == null -> if (index[1]!!.y <= index[0]!!.y + .01f) 1 else 0
      else -> if (index[0]!!.y < index[1]!!.y - .01f) 0 else 1
    }
    if (side != preferred) return
    // The card keeps the active finger company so the steps can be read without looking up. It stays put
    // for small movements and catches up when the hand has gone somewhere else.
    val near = cardNear
    if (capture?.isActive == true) return
    if (near != null && (hypot(finger.x - near.x, finger.z - near.z) < CARD_FOLLOW || now - cardMovedAt < CARD_SETTLE_MS)) return
    try {
      putCard(KeyboardSpan.cardFor(finger, seenWrist))
      cardNear = finger
      cardMovedAt = now
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not move the alignment card: $e")
    }
  }

  /**
   * Picks which tracked index fingertip (0 = left, 1 = right) is holding [midi] when both hands are
   * visible and still during a manual alignment step. Allowing left index on the lower C and right
   * index on the higher C removes cross-body reach distortion that tilts the calibrated keyboard yaw.
   */
  private fun pickHold(left: Vector3?, right: Vector3?, midi: Int): Pair<Vector3, Int>? {
    if (left == null && right == null) return null
    if (left == null) return right!! to 1
    if (right == null) return left to 0
    val first = low
    val second = pendingHigh
    if (first != null && second != null) {
      val leftSpan = KeyboardSpan.measure(first, second, GuidePoint(midi, left))
      val rightSpan = KeyboardSpan.measure(first, second, GuidePoint(midi, right))
      if (leftSpan != null && rightSpan == null) return left to 0
      if (rightSpan != null && leftSpan == null) return right to 1
      val base = pendingSpan
      if (base != null) {
        val leftDist = kotlin.math.abs(base.keysFrom(midi, left.x, left.z))
        val rightDist = kotlin.math.abs(base.keysFrom(midi, right.x, right.z))
        if (kotlin.math.abs(leftDist - rightDist) > .25f) return if (leftDist < rightDist) left to 0 else right to 1
      }
      return if (left.y < right.y - .012f) left to 0 else right to 1
    }
    if (first != null) {
      val leftSpan = KeyboardSpan.measure(first, GuidePoint(midi, left))
      val rightSpan = KeyboardSpan.measure(first, GuidePoint(midi, right))
      if (leftSpan != null && rightSpan == null) return left to 0
      if (rightSpan != null && leftSpan == null) return right to 1
      if (kotlin.math.abs(left.y - right.y) > .012f) return if (left.y < right.y) left to 0 else right to 1
      return right to 1
    }
    if (kotlin.math.abs(left.y - right.y) > .012f) return if (left.y < right.y) left to 0 else right to 1
    return left to 0
  }

  fun trackingStopped(message: String) {
    index[0] = null
    index[1] = null
    wrists[0] = null
    wrists[1] = null
    if (aligning && message != activity.getString(R.string.hands_starting)) {
      clear()
      // Not lined up by hand after all: the keys found from the playing so far will do.
      keysChanged()
      say(R.string.guide_tracking_unavailable)
    }
  }

  /** Calibration consumes MIDI only while explicitly armed, or for two Cs held at once, and between rounds. */
  fun acceptMidi(midi: Int): Boolean {
    PointerWatch.key()
    picture?.let {
      pictureKey(it, midi)
      return true
    }
    if (heldTogether(midi)) return true
    if (!aligning) {
      val measured = span ?: return false
      val white = StudioKeys.whiteIndex(midi)
      val cue = when {
        white in measured.first..measured.last -> GuideCue.Single(white)
        white < 0 && midi in measured.ends.first.midi..measured.ends.second.midi -> GuideCue.SingleMidi(midi)
        else -> null
      }
      if (visible && !host.roundRunning() && cue != null) {
        audition = cue
        updateCue()
        restoreEndpoints?.cancel()
        restoreEndpoints = activity.lifecycleScope.launch {
          delay(650)
          audition = null
          updateCue()
        }
      }
      return false
    }
    val retry = KeyboardNotice.Tone.WARN
    val secondC = pendingHigh
    if (capture?.isActive == true) {
      // Two note-ons during one hold make it unclear which key the fingertip was resting on.
      capture?.cancel()
      cardView?.hold(0)
      when {
        low == null -> step(R.string.guide_retry_first, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_retry, R.string.guide_card_retry_detail, retry), why = "MIDI $midi came while the first C was being held")
        secondC == null -> step(R.string.guide_retry_second, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_retry, R.string.guide_card_retry_detail, retry), why = "MIDI $midi came while the second C was being held")
        else -> step(R.string.guide_retry_third, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_retry, R.string.guide_card_black_spacing_detail, retry), skippable = true, why = "MIDI $midi came while the black key was being held")
      }
      return true
    }
    if (secondC != null) {
      val first = low!!
      if (midi !in (first.midi + 1) until secondC.midi || !KeyShape.isBlack(midi - first.midi)) {
        step(R.string.guide_third, notice(KeyboardNotice.Badge.THREE, R.string.guide_card_not_black, R.string.guide_card_third_detail, retry), skippable = true,
          why = "MIDI $midi is not a black key between MIDI ${first.midi} and ${secondC.midi}")
        return true
      }
      val started = SystemClock.uptimeMillis()
      val holds = arrayOf(IndexHold(started), IndexHold(started))
      setMessage(R.string.guide_hold)
      cardView?.apply {
        offerSkip(false)
        display(notice(KeyboardNotice.Badge.THREE, R.string.guide_card_hold, 0))
        hold(HOLD_MS + 5 * SAMPLE_MS)
      }
      capture = activity.lifecycleScope.launch {
        delay(HOLD_MS)
        repeat(HOLD_SAMPLES) {
          for (s in 0..1) holds[s].sample(index[s], indexAt[s])
          delay(SAMPLE_MS)
        }
        cardView?.hold(0)
        val picked = pickHold(holds[0].center(), holds[1].center(), midi)
        if (picked == null) {
          step(R.string.guide_retry_third, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_retry, R.string.guide_card_black_spacing_detail, retry), skippable = true)
          return@launch
        }
        val black = GuidePoint(midi, picked.first)
        val blackOffset = KeyboardSpan.blackOffset(first, secondC, black)
        val measured = KeyboardSpan.measure(first, secondC, black)
        if (measured == null) {
          if (blackOffset != null) {
            DiagLog.log("studio", String.format(java.util.Locale.US,
              "3-point black key MIDI %d rejected: %.0f mm back, %+.0f mm up, %+.0f mm along",
              midi, blackOffset.depth * 1000f, blackOffset.rise * 1000f, blackOffset.along * 1000f))
          }
          step(R.string.guide_black_spacing, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_black_spacing, R.string.guide_card_black_spacing_detail, retry), skippable = true)
          return@launch
        }
        val base = pendingSpan
        val shift = measured.ends.first.tip - first.tip
        val depthMm = if (base != null) (shift.x * base.standBack.x + shift.z * base.standBack.z) * 1000f else 0f
        val raw = blackOffset?.let {
          String.format(java.util.Locale.US, ", black %.0f mm back %+.0f mm up %+.0f mm along",
            it.depth * 1000f, it.rise * 1000f, it.along * 1000f)
        } ?: ""
        val detail = String.format(java.util.Locale.US, " (3-point with MIDI %d%s, depth %+.0f mm, tilt %+.1f deg)", midi, raw, depthMm, measured.pitchDeg)
        aligned(measured.ends.first, measured.ends.second, measured, detail)
      }
      return true
    }
    if (midi % 12 != 0 || low?.let { midi <= it.midi } == true) {
      if (low == null) step(R.string.guide_first, notice(KeyboardNotice.Badge.ONE, R.string.guide_card_not_c, R.string.guide_card_first_detail, retry), why = "MIDI $midi is not a C")
      else step(R.string.guide_second, notice(KeyboardNotice.Badge.TWO, R.string.guide_card_not_higher, R.string.guide_card_second_detail, retry), why = "MIDI $midi is not a C above the first, MIDI ${low?.midi}")
      return true
    }
    if (low?.let { midi - it.midi > 24 } == true) {
      step(R.string.guide_too_wide, notice(KeyboardNotice.Badge.TWO, R.string.guide_card_too_wide, R.string.guide_card_too_wide_detail, retry),
        why = "MIDI $midi is more than two octaves above the first, MIDI ${low?.midi}")
      return true
    }
    val started = SystemClock.uptimeMillis()
    val holds = arrayOf(IndexHold(started), IndexHold(started))
    setMessage(R.string.guide_hold)
    cardView?.display(notice(if (low == null) KeyboardNotice.Badge.ONE else KeyboardNotice.Badge.TWO, R.string.guide_card_hold, 0))
    cardView?.hold(HOLD_MS + 5 * SAMPLE_MS)
    capture = activity.lifecycleScope.launch {
      // The tracked hand can trail the MIDI note. Sample the settled press while the player holds it.
      delay(HOLD_MS)
      repeat(HOLD_SAMPLES) {
        for (s in 0..1) holds[s].sample(index[s], indexAt[s])
        delay(SAMPLE_MS)
      }
      cardView?.hold(0)
      val left = holds[0].center()
      val right = holds[1].center()
      val picked = pickHold(left, right, midi)
      if (picked == null) {
        val unseen = "no index fingertip was seen holding still on MIDI $midi"
        if (low == null) step(R.string.guide_retry_first, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_retry, R.string.guide_card_retry_detail, retry), why = unseen)
        else step(R.string.guide_retry_second, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_retry, R.string.guide_card_retry_detail, retry), why = unseen)
        return@launch
      }
      val pickedSide = picked.second
      val first = low
      if (first == null) {
        val point = picked.first
        val played = GuidePoint(midi, point)
        low = played
        // With both hands in view, which fingertip was on the key is settled by the second C.
        lowOther = (if (pickedSide == 0) right else left)?.let { GuidePoint(midi, it) }
        heldWith = "MIDI $midi caught under the ${if (pickedSide == 0) "left" else "right"} index fingertip at " + at(point) +
          (lowOther?.let { ", the other hand's at " + at(it.tip) + " kept in case" } ?: "")
        restartTimeout()
        // The first pointer goes up at once: proof the key was caught, and where.
        try {
          pointer(0).apply {
            setPose(session.scene.perceptionSpace.transformPoseTo(Pose(KeyboardSpan.markerAbove(point)), session.scene.activitySpace))
            setEnabled(visible)
          }
          drawnAt = whereDrawn()
        } catch (e: RuntimeException) {
          DiagLog.log("studio", "could not mark the first C: $e")
        }
        host.chime(1)
        step(R.string.guide_second, secondStep(KeyboardNotice.Tone.GOOD), why = heldWith)
        if (cardNear == null) {
          // The finger was not seen on its way to the key, so the card has had nowhere to be until now.
          try {
            putCard(KeyboardSpan.cardFor(point, wrists[pickedSide]))
            cardNear = point
            cardMovedAt = SystemClock.uptimeMillis()
          } catch (e: RuntimeException) {
            DiagLog.log("studio", "could not place the alignment card: $e")
          }
        }
        cardView?.right()
        return@launch
      }
      // Either hand may hold either C, and a hand at rest in view is not taken for the one on the key.
      val firsts = listOfNotNull(first, lowOther)
      val seconds = listOfNotNull(picked.first, if (pickedSide == 0) right else left).map { GuidePoint(midi, it) }
      val pair = KeyboardSpan.pair(firsts, seconds)
      if (pair == null) {
        step(R.string.guide_spacing, notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_spacing, R.string.guide_card_spacing_detail, retry),
          why = "MIDI ${first.midi} to $midi does not measure as keys: " + KeyboardSpan.spacing(firsts, seconds))
        return@launch
      }
      val (from, played, measured) = pair
      val point = played.tip
      if (from !== first) {
        // The other hand was the one on the first C after all: its pointer goes there.
        low = from
        try {
          pointer(0).setPose(session.scene.perceptionSpace.transformPoseTo(Pose(KeyboardSpan.markerAbove(from.tip)), session.scene.activitySpace))
        } catch (e: RuntimeException) {
          DiagLog.log("studio", "could not move the mark of the first C: $e")
        }
      }
      lowOther = null
      heldWith = "MIDI $midi caught at " + at(point) + (if (from !== first) ", with the first C taken from the other hand at " + at(from.tip) else "") +
        ", keys at %.3f of full size".format(java.util.Locale.US, measured.keyScale)
      pendingHigh = played
      pendingSpan = measured
      restartTimeout()
      try {
        pointer(1).apply {
          setPose(session.scene.perceptionSpace.transformPoseTo(Pose(KeyboardSpan.markerAbove(point)), session.scene.activitySpace))
          setEnabled(visible)
        }
        drawnAt = whereDrawn()
      } catch (e: RuntimeException) {
        DiagLog.log("studio", "could not mark the second C: $e")
      }
      host.chime(1)
      step(R.string.guide_third, thirdStep(KeyboardNotice.Tone.GOOD), skippable = true, why = heldWith)
      cardView?.right()
    }
    return true
  }

  /** What the last hold caught, for the log. */
  private var heldWith = ""

  private fun at(point: Vector3) = "%.3f %.3f %.3f m".format(java.util.Locale.US, point.x, point.y, point.z)

  /** Completes manual alignment with the two Cs already captured, skipping the optional third black-key point. */
  private fun finishTwoPoint() {
    val first = low ?: return
    val second = pendingHigh ?: return
    val measured = pendingSpan ?: KeyboardSpan.measure(first, second) ?: return
    held.clear()
    capture?.cancel()
    cardView?.hold(0)
    aligned(first, second, measured, "")
  }

  /** Two Cs (and optionally a black key) have been measured on fingertips holding them down: the guide is drawn by them from here on. */
  private fun aligned(first: GuidePoint, second: GuidePoint, asHeld: KeyboardSpan, how: String) {
    try {
      // Two fingertips do not say how wide a key is to better than a few per cent: see [KeyboardSpan.fullSized].
      val measured = asHeld.fullSized()
      val sized = if (measured === asHeld) "" else ", measured at %.3f of full size and taken as full size".format(java.util.Locale.US, asHeld.keyScale)
      span = measured
      dropPicture()
      learnt = null
      recalled = false
      cardWhite = null
      dismissed = false
      tooFarNoted = false
      manualOffsetNoted = false
      low = null
      lowOther = null
      pendingHigh = null
      pendingSpan = null
      // The hands are followed in the same space the two Cs were measured in, so the hand over a key can be named.
      host.keyLine(object : HandTracker.KeyLine {
        override fun keysFrom(midi: Int, x: Float, z: Float) = measured.keysFrom(midi, x, z)
        override fun aside(white: Int, x: Float, y: Float, z: Float) = measured.aside(white, Vector3(x, y, z))
      })
      // What the playing said before is put aside: these two Cs stand until fresh playing plainly says otherwise.
      host.handTracker().learner.forget()
      // One reusable pointer per C. This is the greatest number of answers to any single prompt.
      pointer((measured.last - measured.first) / 7)
      cardView().offerSkip(false)
      // Pointers that stood by an earlier guide are put by this one.
      lastCue = null
      putCard(measured.promptPose)
      aligning = false
      cardNear = null
      timeout?.cancel()
      updateButton()
      setMessage(R.string.guide_ready)
      DiagLog.log("studio", "real key guide aligned between MIDI ${first.midi} and ${second.midi}$how, at " +
        "%.3f %.3f %.3f and %.3f %.3f %.3f m, keys at %.2f of full size".format(java.util.Locale.US,
          first.tip.x, first.tip.y, first.tip.z, second.tip.x, second.tip.y, second.tip.z, measured.keyScale) + sized + spaces())
      host.chime(2)
      host.speak(activity.getString(R.string.guide_card_ready))
      updateCue()
      cardView?.right()
      effects.prepare()
      onKeys?.invoke(measured)
      // Once this has returned: what follows may put the guide away, and with it the hold that led here.
      onAligned?.let { button.post(it) }
    } catch (e: CancellationException) {
      throw e
    } catch (e: RuntimeException) {
      failed(e)
    }
  }

  /**
   * The two Cs as they were the last time the app was used, by the place the device kept for them in the
   * room. The guide is drawn between them with nothing lined up. It is a head start: the playing moves it
   * as soon as the playing has found the keys, two Cs held together line it up by hand, and until one or
   * the other the hands are not checked against it. Returns whether the guide took them.
   *
   * @param instead the keys the guide has, where these take their place: the space those were measured in is gone.
   */
  fun remembered(first: GuidePoint, second: GuidePoint, pitchDeg: Float = 0f, instead: KeyboardSpan? = null): Boolean {
    if (span !== instead || aligning || dismissed) return false
    if (instead != null && (together?.isActive == true || triads != null || picture != null)) return false
    val measured = KeyboardSpan.measure(first, second, pitchDeg = pitchDeg) ?: return false
    try {
      if (instead != null) {
        // So is all that was seen of the hands in it: the holds of the two Cs, and the keys as the playing had them.
        host.keyLine(null)
        held.clear()
        host.handTracker().learner.forget()
      }
      span = measured
      dropPicture()
      learnt = null
      recalled = true
      cardWhite = null
      tooFarNoted = false
      manualOffsetNoted = false
      low = null
      lowOther = null
      pendingHigh = null
      pendingSpan = null
      pointer((measured.last - measured.first) / 7)
      cardView()
      lastCue = null
      putCard(measured.promptPose)
      cardNear = null
      updateButton()
      DiagLog.log("studio", "real key guide drawn where the keys were last time, between MIDI ${first.midi} and ${second.midi}, at " +
        "%.3f %.3f %.3f and %.3f %.3f %.3f m, keys at %.2f of full size".format(java.util.Locale.US,
          first.tip.x, first.tip.y, first.tip.z, second.tip.x, second.tip.y, second.tip.z, measured.keyScale) + (if (visible) "" else ", while out of view") + spaces())
      updateCue()
      // Drawing it failed and has said so: there is no guide to announce.
      if (span !== measured) return false
      // Out of sight (the virtual piano, another tab) it is there without a word, as a guide that lines itself up is.
      if (visible) {
        say(R.string.guide_remembered)
        if (!host.roundRunning()) {
          host.chime(2)
          host.speak(activity.getString(R.string.guide_card_remembered))
        }
      }
      effects.prepare()
      onAligned?.let { button.post(it) }
      return true
    } catch (e: RuntimeException) {
      failed(e)
      return false
    }
  }

  // ---- Lining up again from the keys ----

  /**
   * Two Cs an octave or two apart, played together between rounds and held: the left index finger
   * on the lower and the right on the higher. That lines the guide up in one go with no button to
   * find first, whether there was a guide or not. Nothing but the two Cs may sound, and both
   * fingertips have to be seen keeping still, so that playing between rounds does not set it off.
   * Returns whether the note was taken for this.
   */
  private fun heldTogether(midi: Int): Boolean {
    val now = SystemClock.uptimeMillis()
    val first = loneC
    val firstAt = loneCAt
    loneC = if (midi % 12 == 0) midi else -1
    loneCAt = now
    if (together?.isActive == true) {
      // A third note: this is playing, not two Cs being held.
      together?.cancel()
      loneC = -1
      cardView?.hold(0)
      notTogether(R.string.guide_together_retry, false)
      return true
    }
    if (!visible || host.roundRunning() || !host.handsRunning()) {
      loneC = -1
      return false
    }
    if (midi % 12 != 0 || first < 0 || now - firstAt > TOGETHER_MS) return false
    val apart = kotlin.math.abs(midi - first)
    if (apart != 12 && apart != 24) return false
    loneC = -1
    val lower = minOf(first, midi)
    val higher = maxOf(first, midi)
    // One C after the other was under way, or the key just played was being pointed out: this takes over.
    capture?.cancel()
    restoreEndpoints?.cancel()
    audition = null
    say(R.string.guide_hold)
    cardView?.apply {
      offerHint(false)
      offerStart(false)
      display(notice(KeyboardNotice.Badge.TWO, R.string.guide_card_hold, 0))
      hold(HOLD_MS + TOGETHER_SAMPLES * SAMPLE_MS)
    }
    together = activity.lifecycleScope.launch { measureTogether(lower, higher) }
    return true
  }

  /**
   * Songs keep playing while the two Cs are being measured. In that case [beforeAlign] only
   * gives the guide the keys once the hold has succeeded and the same song is still open.
   */
  suspend fun measureTogether(lower: Int, higher: Int, beforeAlign: (() -> Boolean)? = null) {
    val now = SystemClock.uptimeMillis()
    val holds = arrayOf(IndexHold(now), IndexHold(now))
    delay(HOLD_MS)
    repeat(TOGETHER_SAMPLES) {
      for (side in 0..1) holds[side].sample(index[side], indexAt[side])
      delay(SAMPLE_MS)
    }
    if (beforeAlign == null) cardView?.hold(0)
    val left = holds[0].center()
    val right = holds[1].center()
    if (left == null || right == null) {
      if (beforeAlign == null) notTogether(R.string.guide_together_retry, true)
      return
    }
    val asHeld = GuidePoint(lower, left) to GuidePoint(higher, right)
    val alone = KeyboardSpan.measure(asHeld.first, asHeld.second)
    if (alone == null) {
      if (beforeAlign == null) notTogether(R.string.guide_together_spacing, true)
      return
    }
    if (beforeAlign != null && !beforeAlign()) return
    val (low, high) = held.add(asHeld.first, asHeld.second, now)
    val off = maxOf((low.tip - asHeld.first.tip).length, (high.tip - asHeld.second.tip).length)
    aligned(low, high, KeyboardSpan.measure(low, high) ?: alone, ", both held at once" +
      if (held.count > 1) ", by the middle of ${held.count} holds, this one %.0f mm from it".format(java.util.Locale.US, off * 1000) else "")
  }

  /**
   * Two Cs came together but did not line the guide up. With [told] it looked meant, and the player is
   * told why; a third note right after is playing, and passes without a word. Either way the card goes
   * back to what it was showing.
   */
  private fun notTogether(why: Int, told: Boolean) {
    DiagLog.log("studio", "two Cs played together did not line the guide up: " + if (told) activity.getString(why) else "another note followed, so it was playing")
    if (told) {
      say(why)
      val card = cardView
      if (card != null && (span != null || aligning)) {
        card.display(notice(KeyboardNotice.Badge.RETRY, R.string.guide_card_retry, R.string.guide_card_together_detail, KeyboardNotice.Tone.WARN))
      } else {
        // No card at the keys to say it on.
        host.speak(activity.getString(R.string.guide_card_retry))
      }
    }
    restoreEndpoints?.cancel()
    restoreEndpoints = activity.lifecycleScope.launch {
      delay(if (told) TOLD_MS else 0L)
      if (aligning) {
        when {
          low == null -> step(R.string.guide_first, firstStep())
          pendingHigh == null -> step(R.string.guide_second, secondStep())
          else -> step(R.string.guide_third, thirdStep(), skippable = true)
        }
      } else if (span != null) {
        // The status line goes back to what the guide last had to say, and the card to the round.
        if (visible) say(message)
        updateCue()
      } else if (visible) {
        say(host.statusReal())
      }
    }
  }

  // ---- Staying on the keys ----

  /** Where the guide's fixed points fall in the space it is drawn in, as the device has the two spaces now. */
  private fun whereDrawn(): List<Vector3>? {
    val points = span?.ends?.let { listOf(it.first.tip, it.second.tip) }
      ?: listOfNotNull(low?.tip, pendingHigh?.tip).takeIf { it.isNotEmpty() }
      ?: return null
    val scene = session.scene
    return points.map { scene.perceptionSpace.transformPoseTo(Pose(it), scene.activitySpace).translation }
  }

  private fun apart(a: List<Vector3>?, b: List<Vector3>?): Float =
    if (a == null || b == null || a.size != b.size) 0f else a.indices.maxOf { (a[it] - b[it]).length }

  /** For the log: how the space the hands are followed in lies in the one the guide is drawn in. */
  private fun spaces(): String = try {
    val scene = session.scene
    val at = scene.perceptionSpace.transformPoseTo(Pose(), scene.activitySpace)
    val turned = Math.toDegrees(2.0 * kotlin.math.acos(kotlin.math.abs(at.rotation.w).coerceAtMost(1f).toDouble()))
    "; the hands' space is at %.2f %.2f %.2f m of the one it is drawn in, turned %.0f degrees".format(java.util.Locale.US,
      at.translation.x, at.translation.y, at.translation.z, turned)
  } catch (e: RuntimeException) {
    ""
  }

  /**
   * Draws the guide again where the keys are, if the space it is drawn in has moved against the one
   * they were measured in since it was drawn. The device says when it moves its space, and the guide
   * also looks for itself: once a second while in view, and on every return to view.
   */
  private fun spaceChecked(why: String) {
    // Two Cs being held are about to say where the keys are anyway, and the card is counting the hold down.
    if (!visible || together?.isActive == true) return
    try {
      val now = whereDrawn() ?: return
      val off = apart(drawnAt, now)
      if (off < SPACE_MOVED) return
      // A device that never holds its spaces still would fill the log: the first few moves, then every so many.
      if (spaceMoves++ < 12 || spaceMoves % 30 == 0) {
        DiagLog.log("studio", "the space the guide is drawn in moved against the one the keys were measured in ($why): " +
          "%.1f cm at the keys, so the guide is drawn on them again".format(java.util.Locale.US, off * 100) + spaces())
      }
      val first = low
      val second = pendingHigh
      if (span != null) {
        lastCue = null
        updateCue()
      } else if (first != null) {
        pointer(0).setPose(session.scene.perceptionSpace.transformPoseTo(Pose(KeyboardSpan.markerAbove(first.tip)), session.scene.activitySpace))
        if (second != null) {
          pointer(1).setPose(session.scene.perceptionSpace.transformPoseTo(Pose(KeyboardSpan.markerAbove(second.tip)), session.scene.activitySpace))
        }
        drawnAt = now
      }
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not check where the guide is drawn: $e")
    }
  }

  // ---- Lining itself up ----

  /**
   * What has been found out about the keys from the playing has changed. With no guide lined up, one
   * appears; one that lined itself up settles onto the latest line; one lined up by hand gives way
   * only when the playing says the keys are plainly somewhere else.
   */
  fun keysChanged() {
    if (aligning || triads != null) return
    val line = host.handTracker().learner.line
    val current = span
    val drawnBy = learnt
    when {
      // Switched off in Settings: a guide that lined itself up goes, without a word about keys being lost.
      !host.handTracker().learning -> if (drawnBy != null) {
        DiagLog.log("studio", "real key guide put away: finding the keys from the playing was switched off")
        clear()
        if (visible) say(host.statusReal())
      }
      line == null -> if (drawnBy != null) lostKeys()
      current == null -> if (visible && !dismissed && !gaveUp) lineUp(line, R.string.guide_found)
      drawnBy != null -> {
        val next = line.span(cardFor(line))
        if (next != null && (line.differsFrom(drawnBy) || next.first != current.first || next.last != current.last)) lineUp(line, 0)
      }
      // Lined up by hand, or remembered from last time, and plainly somewhere else now: the playing is believed.
      elsewhere(current, line) -> lineUp(line, R.string.guide_moved)
      // Otherwise it is nearly right, and is put right: without a word, once enough fingertips agree.
      else -> settle(line)
    }
  }

  /**
   * The same, for while a song is open: nothing appears, nothing is said and no key changes its place in
   * the song. The guide only settles onto where the playing has its keys.
   *
   * @return whether the keys were moved, for what is drawn by them to follow.
   */
  fun keysSettled(): Boolean {
    if (aligning || !host.handTracker().learning) return false
    val line = host.handTracker().learner.line ?: return false
    return settle(line)
  }

  /**
   * Moves a room-recalled or auto-found guide's two Cs onto where the playing has them, and straightens
   * any yaw skew on a guide lined up by hand while keeping its calibrated midpoint (lateral position,
   * height, front-edge depth) and key width locked. Playing fingertips carry several mm of outer-finger
   * lateral and vertical bias that must not pull a manually aligned guide off the keys.
   * Not on a few marks, not if they would make the keys a different size, and not by a whole key: that
   * is the keyboard having moved, which is said aloud and not done quietly.
   */
  private fun settle(line: KeyboardLearner.Line): Boolean {
    val current = span ?: return false
    if (line.count < SURE_MARKS) return false
    // Require the trimmed core of recent marks—not 1-2 aging edge notes from the other hand—to reach
    // near both endpoints so a single-octave melody cannot skew or stretch a two-octave alignment.
    if (current.first < line.coreLow - KeyboardLearner.REACH || current.last > line.coreHigh + KeyboardLearner.REACH) return false
    val (first, second) = current.ends
    val manual = learnt == null && !recalled
    val lowTip = line.at(current.first.toFloat())
    val highTip = line.at(current.last.toFloat())
    val moved = if (manual) {
      val curMid = (first.tip + second.tip) * .5f
      val curAcross = second.tip - first.tip
      val halfLen = hypot(curAcross.x, curAcross.z) * .5f
      val lineAcross = highTip - lowTip
      val lineLen = hypot(lineAcross.x, lineAcross.z)
      if (halfLen < .05f || lineLen < .10f) return false
      if (kotlin.math.abs(lineLen / (halfLen * 2f) - 1f) > SURE_SCALE) return false
      val ux = lineAcross.x / lineLen
      val uz = lineAcross.z / lineLen
      if ((curAcross.x * ux + curAcross.z * uz) / (halfLen * 2f) < .9f) return false
      if (!manualOffsetNoted) {
        val pitchMm = current.keyScale * KeyboardSpan.FULL_SIZE_PITCH * 1000f
        val lowAlongMm = current.keysFrom(first.midi, lowTip.x, lowTip.z) * pitchMm
        val highAlongMm = current.keysFrom(second.midi, highTip.x, highTip.z) * pitchMm
        if (maxOf(kotlin.math.abs(lowAlongMm), kotlin.math.abs(highAlongMm)) >= SETTLE_FROM * 1000f) {
          manualOffsetNoted = true
          DiagLog.log("studio",
            "real key guide kept lateral alignment where lined up by hand (playing fingertips %+.0f mm along at low C, %+.0f mm along at high C): $line"
              .format(java.util.Locale.US, lowAlongMm, highAlongMm))
        }
      }
      val halfY = curAcross.y * .5f
      val newLow = Vector3(curMid.x - ux * halfLen, curMid.y - halfY, curMid.z - uz * halfLen)
      val newHigh = Vector3(curMid.x + ux * halfLen, curMid.y + halfY, curMid.z + uz * halfLen)
      KeyboardSpan.measure(GuidePoint(first.midi, newLow), GuidePoint(second.midi, newHigh), current.cardAt, current.pitchDeg) ?: return false
    } else {
      KeyboardSpan.measure(GuidePoint(first.midi, lowTip), GuidePoint(second.midi, highTip), current.cardAt, current.pitchDeg) ?: return false
    }
    if (kotlin.math.abs(moved.keyScale / current.keyScale - 1f) > SURE_SCALE) return false
    val off = maxOf((moved.at(current.first) - current.at(current.first)).length, (moved.at(current.last) - current.at(current.last)).length)
    if (off < SETTLE_FROM || off > SETTLE_TO) return false
    try {
      span = moved
      if (learnt != null) {
        learnt = line
      } else if (!recalled) {
        // The hands are checked against the two Cs lined up by hand: against where those are now.
        host.keyLine(object : HandTracker.KeyLine {
          override fun keysFrom(midi: Int, x: Float, z: Float) = moved.keysFrom(midi, x, z)
          override fun aside(white: Int, x: Float, y: Float, z: Float) = moved.aside(white, Vector3(x, y, z))
        })
      }
      tooFarNoted = false
      lastCue = null
      DiagLog.log("studio",
        (if (manual) "real key guide straightened yaw onto the keys as they are played" else "real key guide settled onto the keys as they are played") +
        ", %.0f mm from where it was: $line, keys at %.2f of full size".format(java.util.Locale.US, off * 1000, moved.keyScale))
      updateCue()
      if (span !== moved) return false
      onKeys?.invoke(moved)
      return true
    } catch (e: RuntimeException) {
      failed(e)
      return false
    }
  }

  /**
   * Whether the playing puts the keys more than a key from where the guide lined up by hand has
   * them. The two are compared at the lowest and highest keys the playing was seen on, where what
   * was found from it is sure, and not out at the Cs if nothing was played near them.
   */
  private fun elsewhere(byHand: KeyboardSpan, line: KeyboardLearner.Line): Boolean {
    if (line.count < MOVED_MARKS) return false
    val byHandPitch = byHand.keyScale * KeyboardSpan.FULL_SIZE_PITCH
    if (!recalled && kotlin.math.abs(line.pitch / byHandPitch - 1f) > SURE_SCALE) return false
    return intArrayOf(line.low, line.high).any { white ->
      val off = line.from(white.toFloat(), byHand.at(white))
      kotlin.math.abs(off[0]) > MOVED_KEYS || kotlin.math.abs(off[1]) > MOVED_UP || kotlin.math.abs(off[2]) > MOVED_BACK
    }
  }

  /** The card stays above the key it is above unless the middle of the playing has moved well away from it. */
  private fun cardFor(line: KeyboardLearner.Line): Float {
    val middle = (line.low + line.high) / 2f
    return cardWhite?.takeIf { kotlin.math.abs(it - middle) <= CARD_STAYS } ?: middle
  }

  private fun lineUp(line: KeyboardLearner.Line, announce: Int) {
    val at = cardFor(line)
    val measured = line.span(at) ?: return
    val first = span == null
    val before = span.takeIf { recalled }
    try {
      // A guide lined up by hand that is giving way: the hands are checked against what the playing found from here on.
      // One that was only remembered never had the hands checked against it.
      if (span != null && learnt == null && !recalled) host.keyLine(null)
      span = measured
      dropPicture()
      learnt = line
      recalled = false
      cardWhite = at
      tooFarNoted = false
      manualOffsetNoted = false
      pointer((measured.last - measured.first) / 7)
      cardView()
      lastCue = null
      updateButton()
      if (announce != 0) {
        DiagLog.log("studio", (if (first) "real key guide lined itself up from the playing" else "real key guide moved to where the playing says the keys are") +
          ": $line, drawn between MIDI ${measured.ends.first.midi} and ${measured.ends.second.midi}, keys at %.2f of full size".format(java.util.Locale.US, measured.keyScale))
      } else if (before != null) {
        // How far out the device's memory of the room was, which is the one thing about it that cannot be tried anywhere else.
        val off = intArrayOf(line.low, line.high).maxOf { white -> (measured.at(white) - before.at(white)).length }
        DiagLog.log("studio", "real key guide remembered from last time settled onto the keys the playing found, %.0f mm from where they were remembered: $line"
          .format(java.util.Locale.US, off * 1000))
      }
      updateCue()
      // Drawing it failed and has said so: there is no guide to announce.
      if (span !== measured) return
      onKeys?.invoke(measured)
      if (first) effects.prepare()
      // Out of sight (the virtual piano, another tab) it moves without a word; the status line is not the guide's then.
      if (announce != 0 && visible) {
        say(announce)
        // Mid-round the card simply turns up above the keys. Between rounds it is worth a chime.
        if (!host.roundRunning()) {
          host.chime(2)
          host.speak(activity.getString(R.string.guide_card_ready))
        }
      }
    } catch (e: RuntimeException) {
      failed(e)
    }
  }

  /** The keys are no longer where the guide found them. Nothing is better than lights on the wrong keys. */
  private fun lostKeys() {
    DiagLog.log("studio", "real key guide put away: the keys are no longer where the playing found them")
    clear()
    if (visible) say(R.string.guide_lost)
  }

  /** The pointer with this number, making it and any before it on first use. */
  private fun pointer(index: Int): GltfModelEntity {
    val scene = session.scene
    while (markers.size <= index) {
      markers.add(GltfModelEntity.create(session, model).apply { setEnabled(false); parent = scene.activitySpace })
    }
    return markers[index]
  }

  /** The keys as they were lined up, wherever they are drawn. */
  val keys get() = span

  /** Snapshot the measured board before the song temporarily puts the drill card away. */
  fun songSpan(): KeyboardSpan? = if (aligning) null else span?.let(::drawn)

  /**
   * 3D pose in activity space for placing a spatialized audio cue at [midi] over the aligned keys,
   * or null if no aligned keyboard span is available right now.
   */
  fun keyAudioPose(midi: Int): Pose? {
    val measured = songSpan() ?: return null
    return try {
      val scene = session.scene
      scene.perceptionSpace.transformPoseTo(measured.audioPose(midi), scene.activitySpace)
    } catch (_: RuntimeException) {
      null
    }
  }

  /** Whether the current guide came from room memory rather than an explicit 2-C hold. */
  val isRecalled get() = recalled

  /** Whether the card is in use at the keys: for the note to play once they are lined up, or for the steps of lining them up. */
  val cardUp get() = visible && (aligning || span != null)

  /** Told each time two Cs have lined the guide up, by either way of doing it. */
  var onAligned: (() -> Unit)? = null

  /** The keys are lined up, by hand or from the playing, or have settled somewhere a little different. */
  var onKeys: ((KeyboardSpan) -> Unit)? = null

  /** The player took the guide away. */
  var onRemoved: (() -> Unit)? = null

  /**
   * Whether two Cs just played can be the index fingers holding them: both fingertips in view, and
   * as far apart as two such keys can be. Where the keys are thought to be is left out of it, since
   * two Cs are held when that is no longer right.
   */
  fun indexFingersSpan(lower: Int, higher: Int): Boolean {
    val now = SystemClock.uptimeMillis()
    val left = index[0]?.takeIf { now - indexAt[0] <= SEEN_MS } ?: return false
    val right = index[1]?.takeIf { now - indexAt[1] <= SEEN_MS } ?: return false
    return KeyboardSpan.measure(GuidePoint(lower, left), GuidePoint(higher, right)) != null
  }

  // ---- Practice ----

  private var masteryModels = emptyMap<Int, GltfModel>()
  private val masterySlabs = mutableMapOf<Int, MutableList<GltfModelEntity>>()
  private val shownMastery = mutableListOf<GltfModelEntity>()

  fun setMasteryModels(models: Map<Int, GltfModel>) {
    masteryModels = models
    for (list in masterySlabs.values) for (entity in list) try { entity.parent = null } catch (_: IllegalStateException) {}
    masterySlabs.clear()
    shownMastery.clear()
    updateMastery()
  }

  fun updateSprint(left: Int, total: Int) {
    if (visible && span != null) cardView?.sprint(left, total)
  }

  private fun hideMastery() {
    for (entity in shownMastery) try { entity.setEnabled(false) } catch (_: IllegalStateException) {}
    shownMastery.clear()
  }

  fun updateMastery() {
    hideMastery()
    val measured = span ?: return
    if (!visible || aligning || audition != null || host.roundRunning() || !host.masteryGlow()) return
    val levels = host.keyMastery()
    if (levels.size < 7 || masteryModels.isEmpty()) return
    val scene = session.scene
    val used = mutableMapOf<Int, Int>()
    for (white in measured.first..measured.last) {
      val level = levels[white % 7]
      if (level <= Progress.NEW) continue
      val model = masteryModels[level]
        ?: masteryModels[if (level == Progress.REFLEX) Progress.INSTANT else Progress.LEARNING]
        ?: continue
      val on = drawn(measured).lightPose(StudioKeys.semitoneOfWhite(white)) ?: continue
      val idx = used.getOrDefault(level, 0)
      used[level] = idx + 1
      val pool = masterySlabs.getOrPut(level) { mutableListOf() }
      val entity = pool.getOrNull(idx) ?: GltfModelEntity.create(session, model).also { pool.add(it) }
      entity.parent = scene.activitySpace
      entity.setPose(scene.perceptionSpace.transformPoseTo(on, scene.activitySpace))
      entity.setScale(measured.keyScale)
      entity.setEnabled(true)
      shownMastery.add(entity)
    }
  }

  fun updateCue() {
    if (aligning && host.roundRunning()) {
      if (pendingHigh != null) {
        finishTwoPoint()
        return
      }
      clear()
      say(host.statusReal())
      // A round has begun instead: the keys found from the playing will do for it, and draw themselves.
      keysChanged()
      return
    }
    val measured = span ?: return
    if (!visible) return
    triads?.let {
      try { drawTriads(it, measured) } catch (e: RuntimeException) { failed(e) }
      return
    }
    picture?.let {
      try { drawPicture(it, measured) } catch (e: RuntimeException) { failed(e) }
      return
    }
    val roundCue = host.guideCue()
    val prompt = host.keyboardPrompt()
    if (prompt != previousPrompt || roundCue != previousRoundCue) {
      hint = false
    }
    try {
      val between = roundCue == GuideCue.Endpoints
      val hintCue = host.hintCue()
      val guideCueNow = guideAnchors()
      val hideIdleCard = between && (suppressIdleCard() || guideCueNow != null)
      cardView?.apply {
        offerSkip(false)
        if (prompt != null) {
          held.clear()
          display(prompt)
        } else if (between) {
          // Between rounds the card is the way back in, so a round can be started without looking up.
          val summary = host.roundSummary()
          display(if (summary == null || held.count > 1) linedUp() else recap(summary[0], summary[1]))
        }
        // Otherwise leave the answered prompt steady during the brief pause before the next card.
        progress(host.roundDone(), if (between || host.roundLength() < 0) 0 else host.roundLength())
        sprint(if (between) 0 else host.sprintLeftSeconds(), if (between || host.roundLength() >= 0) 0 else -host.roundLength())
        if (between) {
          result(null, false)
          momentum(0, 0)
        }
        offerHint(prompt != null && !hint && !prompt.back && hintCue != GuideCue.Clear)
        offerStart(between && !hideIdleCard)
      }
      // The pointers are only put down when they change. If the device has moved its space since, they are put down again.
      val now = whereDrawn()
      if (apart(drawnAt, now) >= SPACE_MOVED) lastCue = null
      drawnAt = now
      if (hideIdleCard) card?.setEnabled(false) else putCard(measured.promptPose)
      if (between && previousRoundCue != roundCue) effects.hideAll()
      if (between && audition == null && guideCueNow == null) updateMastery() else hideMastery()
      previousPrompt = prompt
      previousRoundCue = roundCue
      val cue = when {
        between -> guideCueNow ?: audition ?: roundCue
        hint -> hintCue
        else -> GuideCue.Clear
      }
      val singleHintMidi = if (!between && hint && hintCue is GuideCue.Anchors && hintCue.keysMidi.size == 1) hintCue.keysMidi[0] else -1
      val lightMidi = if (singleHintMidi >= 0) singleHintMidi else host.wantedKey()
      if (wanted != null || prompt?.run != null || singleHintMidi >= 0) light(lightMidi, measured, singleHintMidi >= 0)
      val status = if (between) R.string.guide_ready else R.string.guide_active
      if (message != status) setMessage(status)
      if (cue == lastCue) return
      val scene = session.scene
      val targets = cue.midis(measured)
      if (targets.isNotEmpty()) pointer(targets.size - 1)
      markers.forEachIndexed { index, marker ->
        val midi = targets.getOrNull(index)
        if (midi != null) {
          val at = Pose(drawn(measured).markerAtMidi(midi))
          marker.setPose(scene.perceptionSpace.transformPoseTo(at, scene.activitySpace))
        }
        marker.setEnabled(midi != null)
      }
      lastCue = cue
    } catch (e: RuntimeException) {
      failed(e)
    }
  }

  /** Lights a single physical key (after a slip in a run, or when showing a Staff hint). */
  private fun light(midi: Int, measured: KeyboardSpan, isHint: Boolean = false) {
    try {
      val key = wanted ?: WantedKey(activity, session, eyes).also { wanted = it }
      if (midi < 0 || !measured.reaches(midi)) return key.hide()
      if (midi == key.midi && lastCue != null) return
      if (midi != key.midi) DiagLog.log("studio", if (isHint) "key $midi is lit: staff hint" else "key $midi is lit: the run goes back to it")
      key.show(midi, SongPlacement.physical(session, drawn(measured)))
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not light the key to go back to: $e")
    }
  }

  /** Marks the key that was just played: a light on the key itself and a symbol above it. */
  fun strike(midi: Int, kind: Strike): Long? {
    if (!visible) return null
    val measured = span ?: return null
    val above = drawn(measured).strikePose(midi)
    val on = drawn(measured).lightPose(midi)
    if (above == null || on == null) {
      if (!tooFarNoted) DiagLog.log("studio", "note $midi is too far from the two lined-up Cs to be marked")
      tooFarNoted = true
      return null
    }
    return try {
      // The light first: it needs no time to start. A milestone is shown around a check that has lit the key already.
      if (kind != Strike.MILESTONE) {
        effects.light(midi, on, measured.keyScale, KeyLight.of(!StudioKeys.isWhite(midi), kind != Strike.WRONG), kind == Strike.STEP)
      }
      effects.show(midi, above, kind)
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not show played key: $e")
      null
    }
  }

  /** Shows a brief caution banner on the card above the keys (e.g. why a staff pair missed). */
  fun caution(text: String) {
    if (visible) cardView?.wrongHand(text, false)
  }

  /** Programmatically reveals the active prompt's key hint (e.g. auto-rescue after 2 staff misses). */
  fun revealHint() {
    if (!visible || span == null || hint) return
    hint = true
    updateCue()
  }

  /**
   * The right key, played with the hand that was not asked for. The glasses see that a third of a
   * second after the note, so this takes over from the green that answered it: the key turns amber,
   * the hand that was asked for waves above it, and the card says so. With [again] the press was
   * scored as wrong and the same prompt is still up, to be played again. Without, it stood as right
   * and the card may be showing the next prompt by then, which can ask for either hand, so its words
   * are about the note just played.
   */
  fun wrongHand(midi: Int, askedRight: Boolean, again: Boolean) =
    notAsAsked(midi, if (again) R.string.guide_card_wrong_hand_again else R.string.guide_card_wrong_hand, if (askedRight) Strike.HAND_RIGHT else Strike.HAND_LEFT, again)

  /**
   * The right key with the right hand, played with a finger that was not asked for. Told the same
   * way: the key turns amber and the hand stands above it with the finger that was asked for lit and tapping.
   */
  fun wrongFinger(midi: Int, askedRight: Boolean, askedFinger: Int, again: Boolean) {
    notAsAsked(midi, if (again) R.string.guide_card_wrong_finger_again else R.string.guide_card_wrong_finger, Strike.finger(askedRight, askedFinger) ?: return, again)
  }

  private fun notAsAsked(midi: Int, words: Int, symbol: Strike, again: Boolean) {
    val measured = span ?: return
    if (!visible) return
    cardView?.wrongHand(activity.getString(words), again)
    val above = drawn(measured).strikePose(midi) ?: return
    val on = drawn(measured).lightPose(midi) ?: return
    try {
      if (StudioKeys.isWhite(midi)) effects.light(midi, on, measured.keyScale, KeyLight.WHITE_HAND)
      effects.show(midi, above, symbol)
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "could not show what was not as asked: $e")
    }
  }

  /** The card's own answer to a scored press: the time of a right one, a shake of the head for a wrong one. */
  fun answered(right: Boolean, time: String?, quick: Boolean) {
    if (span == null || !visible) return
    cardView?.apply {
      if (right) {
        result(time, quick)
        right()
      } else {
        wrong()
      }
    }
  }

  /** How the answers are going, and anything won with the last one, for the card at the keys. */
  fun coach(momentum: Int, of: Int, cheer: String?) {
    if (span == null || !visible) return
    cardView?.apply {
      momentum(momentum, of)
      if (cheer != null) cheer(cheer)
    }
  }

  private fun failed(e: RuntimeException) {
    DiagLog.log("studio", "real key guide unavailable: $e")
    clear()
    gaveUp = true
    say(R.string.guide_failed)
  }

  fun clear() {
    stopTriads(false)
    stopPicture("the guide was put away or lined up anew", redraw = false)
    dropPicture()
    aligning = false
    capture?.cancel()
    timeout?.cancel()
    restoreEndpoints?.cancel()
    together?.cancel()
    loneC = -1
    drawnAt = null
    audition = null
    low = null
    lowOther = null
    pendingHigh = null
    pendingSpan = null
    if (span != null && learnt == null && !recalled) host.keyLine(null)
    span = null
    learnt = null
    recalled = false
    manualOffsetNoted = false
    cardWhite = null
    wrists[0] = null
    wrists[1] = null
    lastCue = null
    cardNear = null
    for (marker in markers) {
      try {
        marker.parent = null
      } catch (e: IllegalStateException) {
        DiagLog.log("studio", "guide marker already unavailable: $e")
      }
    }
    markers.clear()
    // The effects are the same for any alignment, so they are kept for the next one, and so is the light.
    effects.hideAll()
    wanted?.hide()
    hideMastery()
    for (list in masterySlabs.values) for (entity in list) try { entity.parent = null } catch (_: IllegalStateException) {}
    masterySlabs.clear()
    try { card?.parent = null } catch (_: IllegalStateException) { }
    card = null
    cardView = null
    previousPrompt = null
    previousRoundCue = null
    hint = false
    updateButton()
  }

  /** Lets go of everything, when the studio itself is closing. */
  fun close() {
    watch?.cancel()
    try {
      session.scene.activitySpace.removeOriginChangedListener(originChanged)
    } catch (_: RuntimeException) {
    }
    clear()
    try { pictureLine?.parent = null } catch (_: IllegalStateException) { }
    pictureLine = null
    try { wanted?.close() } catch (e: RuntimeException) { DiagLog.log("studio", "the light on a key was already gone: $e") }
    wanted = null
    effects.clear()
  }

  companion object {
    const val CARD_WIDTH = .150f
    const val CARD_HEIGHT = CARD_WIDTH * KeyboardPromptView.H / KeyboardPromptView.W
    /** The card catches up once the finger is this far from where the card last joined it. */
    const val CARD_FOLLOW = .12f
    const val CARD_SETTLE_MS = 500L
    const val HOLD_MS = 200L
    const val SAMPLE_MS = 45L
    /** Two Cs count as played together when the second comes this soon after the first. */
    const val TOGETHER_MS = 300L
    /** Fingertips holding two Cs at once are watched for longer than one finger asked to hold a key: nobody asked for this. */
    const val TOGETHER_SAMPLES = 9
    /** How long the card says why two Cs held together did not line the guide up. */
    const val TOLD_MS = 2600L
    /** How lately a fingertip has to have been seen to say where a hand is as a key goes down. */
    private const val SEEN_MS = 500L
    /** Metres at the keys: the guide is drawn again once the device has moved its space this far. Less is its own unsteadiness. */
    const val SPACE_MOVED = .003f
    const val SPACE_CHECK_MS = 1000L
    /** In white keys: how far the middle of the playing may drift from the card before the card follows. */
    const val CARD_STAYS = 3f
    /**
     * What it takes for the playing to overrule two Cs held by hand: this many fingertips agreeing,
     * and a C more than this far from where it was held, along the keys in white keys or in height or
     * depth in metres.
     */
    const val MOVED_MARKS = 8
    /** How many times a fingertip held on its C is looked at: the one furthest from the rest is left out. */
    const val HOLD_SAMPLES = 5
    /** This many fingertips that agree say where the keys are better than two held on two Cs do. */
    const val SURE_MARKS = 12
    /** They are not believed if they would make the keys this much larger or smaller than they were measured. */
    const val SURE_SCALE = .04f
    /** Nearer than this the guide is where it should be; further than a key and a half it is not a matter of settling. */
    const val SETTLE_FROM = .003f
    const val SETTLE_TO = .035f
    const val MOVED_KEYS = 1.25f
    const val MOVED_UP = .030f
    const val MOVED_BACK = .070f
  }
}
