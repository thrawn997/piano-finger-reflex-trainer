package com.pianoreflex.trainer

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.DisplayBlendMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.XrDevice
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.FloatSize3d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.InputEvent
import androidx.xr.scenecore.InteractableComponent
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.SpatialEnvironment
import androidx.xr.scenecore.scene
import java.util.Locale
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Full Space presentation of the existing practice round: the prompt on its panel, the numbers on
 * a second panel beside it, and a two-octave keyboard in the room. The activity owns MIDI, scoring
 * and the hand tracker; this class only shows things and passes key presses back.
 *
 * The keyboard can be played two ways. Pointing at a key and pinching works wherever it is. Once it
 * has been brought to the player's hands it can also be tapped with the fingertips, which needs the
 * hand tracker to be running.
 *
 * None of this can be tried without the device, so every step is written to the diagnostic log.
 */
class SpatialStudio(private val activity: MainActivity) : DefaultLifecycleObserver {
  private class Key(val entity: GltfModelEntity, val rest: Pose, val down: Pose, val hover: Pose, val white: Boolean) {
    var dipped: Job? = null
    /** Held down by a pinch. */
    var pinched = false
    /** Held down by a fingertip. */
    var tapped = false
    var playedAt = -REPEAT_MS
  }

  private val host: StudioHost = activity.studioHost()
  private val space = activity.findViewById<Button>(R.id.studioSpace)
  private val instrument = activity.findViewById<Button>(R.id.studioInstrument)
  private val reach = activity.findViewById<Button>(R.id.studioReach)
  private val status = activity.findViewById<TextView>(R.id.studioStatus)
  val statsHost = FrameLayout(activity)

  private var session: Session? = null
  private var statsPanel: PanelEntity? = null
  private var guide: RealPianoGuide? = null
  private var songs: SpatialSongs? = null
  private var games: SpatialGames? = null
  private var drills: SpatialDrills? = null
  /** The drill of a step has the keys, on a stage of its own there. */
  val drilling: Boolean @JvmName("drilling") get() = drills?.active == true
  /** A song, a game or such a drill has the keys. */
  private val keysTaken get() = songs?.active == true || games?.active == true || drilling
  /** Songs or a game have something of their own up at the keys, and the trainer's console makes way for it. */
  private val ownConsole get() = songs?.showing == true || games?.showing == true
  /** The lake behind the keys, or null where it is switched off, not up yet, or cannot be shown. */
  private var stage: LakeStage? = null
  /** Bundled device questions for this release, shown one at a time after a round ends. */
  internal var questions = DeviceQuestions(activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE), DeviceQuestions.fromAssets(activity))
  private var questionPanel: DeviceQuestionPanel? = null
  /** Movable floating hum pitch monitor panel shown to the left of the console or app window when enabled. */
  private var pitchPanel: SpatialPitchPanel? = null
  private val askingMic get() = host.humPitch()?.askingPermission == true
  /** The trainer's console in the room, which stands in for the app's own window while a real piano is played. */
  private var dock: SpatialDock? = null
  /** Shows the app's window or puts it away. */
  private fun seen(stand: PanelEntity, on: Boolean) = stand.setEnabled(on)
  /** The player asked for the app's own window beside the console, or something had to be shown in it. */
  private var menuOpen = false
  /** The app's own window is put away, and since when. */
  private var panelHidden = false
  private var window: StudioWindow? = null
  private var hiddenAt = 0L
  /** Putting the window away did not go well on this device: it stays, and there is no console to double it. */
  private var keepPanel = false
  /** How many times running the app has been stopped soon after its window was put away. */
  private var stoppedHidden = 0
  /** The window has been away for a good while with the app left running: this device does not mind, and is not watched for it any more. */
  private var awayProven = false
  private var leftByHand = false
  /** Where the player's own keyboard is, from one day to the next. */
  // Answered, the studio says again what it was saying before the question, and the console stands in as it does.
  /** Leans what stands at the piano toward the player's head. The console and the window look for themselves a few times a second. */
  private val headLean = HeadLean(activity, { session }, { guide?.songSpan() }, { host.roundRunning() || keysTaken },
    { host.headLean() }, { host.headLean(false) }, { refresh() }) { guide?.leanChanged() }
  private val memory = KeyboardMemory(activity, { session }, { say(it) }, { host.roundRunning() || keysTaken }) { refresh() }

  fun headLeanChanged(on: Boolean) {
    headLean.changed(on)
    refresh()
  }

  private fun maybeStartHeadLean() {
    if (inStudio && practiceVisible && realPiano && guide?.songSpan() != null &&
        !memory.asking && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
      headLean.start()
    }
  }
  /** The player asked for the studio's own keyboard with theirs connected: it stays, whatever the connection does, until they ask for their own. */
  private var virtualAsked = false
  private var midiWas = false
  /** Whether the studio has stayed open long enough this launch to be thought safely open. */
  private var stayedOpen = false
  private var spatialAudioRowBound = false
  private val spatialPrefs = activity.getSharedPreferences("piano_reflex_prefs", Context.MODE_PRIVATE)
  private var spatialAudioEnabled = spatialPrefs.getBoolean(SpatialKeyAudio.PREF_KEY, false)
  private var lastCueMidi = -1
  /** Opt-in SceneCore PointSourceParams audio path for Full Space key cues, with silent fallback to stereo SynthEngine. */
  internal var spatialAudio = SpatialKeyAudio(activity, { if (inStudio && !closed) session else null }, { spatialAudioPose(it) })

  private val settled = Runnable {
    if (!closed && inStudio) {
      log("the studio stayed open")
      host.unsettled(false)
      stayedOpen = true
    }
  }
  /** Something the app said in passing is on the console; this puts back what the trainer was saying before. */
  private val unheard = Runnable { dock?.say(brief(status.text.toString())) }
  /**
   * Songs to open once the keys are lined up, at this song if one was being played or had been asked
   * for, or the [game], or the drill of a [step].
   */
  private class SongWaiting(val song: SongTake?, val until: Long, val game: Boolean = false, val step: Int = 0) {
    val what get() = if (step > 0) "step $step" else if (game) "the games" else "the songs"
  }
  private var songWaiting: SongWaiting? = null
  private var songHold: Job? = null
  private var songC = -1
  private var otherSongC = -1
  private var songCAt = 0L
  private var piano: GltfModelEntity? = null
  private var alcove: GltfModelEntity? = null
  private var letters: GltfModelEntity? = null
  private val keys = arrayOfNulls<Key>(StudioKeys.KEY_COUNT)
  private val assets = mutableListOf<GltfModel>()
  private class VirtualKeyLight(val model: GltfModel, val entity: GltfModelEntity) {
    var key: Key? = null
    var timeout: Job? = null
    fun hide() {
      timeout?.cancel()
      entity.setEnabled(false)
      key = null
    }
  }
  private val lights = mutableListOf<VirtualKeyLight>()
  private var flashModels: Map<String, GltfModel> = emptyMap()
  /** For the diagnostic log: how many of the models that mark a played key the device accepted. */
  private var effectsLoaded = ""
  private var standPose = Pose()

  private var practiceVisible = false
  private var realPiano = false
  private var labelsVisible = false
  private var inStudio = false
  private var closed = false
  private var loading = false
  /** Lighter, glowing models, for lenses that cannot show dark colours. */
  private var glow = true
  private var lastCaps = ""
  private var asked: Job? = null
  private var askedOpacity: Int? = null
  /** When entering a full space was requested (uptime ms), or -1 when no entry is pending. */
  private var spaceRequestedAt = -1L
  /** When full-space capability was first observed for the pending entry, or -1 while waiting. */
  private var fullSpaceGrantedAt = -1L
  /** Duration of the most recent model-loading pass in ms. */
  private var modelsLoadMs = 0L
  /** Whether the pending studio entry is showing models freshly loaded in this pass. */
  private var freshModelLoad = false
  /** Most recent measured studio start-up time in ms, surfaced in [summary]. */
  private var lastStartUpMs: Long? = null

  // Fingertip play.
  private val touch = StudioKeys()
  private val hands = arrayOf(FloatArray(18) { Float.NaN }, FloatArray(18) { Float.NaN })
  private val inView = BooleanArray(2)
  private val tips = FloatArray(15)
  private var placed = false
  private var placing: Job? = null
  private var handsMessage: String? = null
  private var mapAt = 0L
  private var mapPose = Pose()
  /** Board units to one real metre, or 0 while the board's place among the hands is not known. */
  private var mapScale = 0f
  private var mapNotes = 0
  private var presses = 0
  private var pinches = 0
  private var virtualVisible = false
  private var pointerKeys = 0
  private var pointerDowns = 0
  private var handFrames = 0
  private var roundInput: RoundInput? = null
  private class RoundInput(val downs: Int, val pinches: Int, val hands: Int, val taps: Int) {
    var used = false
    var placed = false
    var timedStrikes = 0
    var totalSubmitMs = 0L
    var worstSubmitMs = 0L
  }
  private var heightNotes = 0
  private var heightNoteAt = 0L

  private val capabilitiesChanged = Consumer<Set<SpatialCapability>> {
    if (closed) return@Consumer
    note("the device changed what the app may do in space")
    refresh()
  }

  private val touched = object : StudioKeys.Listener {
    override fun onKeyDown(semitone: Int, right: Boolean, finger: Int) {
      val key = keys[semitone] ?: return
      key.tapped = true
      if (key.pinched || !fresh(key)) return
      presses++
      if (presses <= 30 || presses % 25 == 0) {
        log(name(semitone) + " tapped by " + (if (right) "right" else "left") + " finger " + finger +
          ", fingertip press number " + presses)
      }
      sink(key)
      host.playKey(semitone, StudioKeys.whiteIndex(semitone))
    }

    override fun onKeyUp(semitone: Int) {
      val key = keys[semitone] ?: return
      val wasTapped = key.tapped
      key.tapped = false
      if (!key.pinched) rise(key)
      if (wasTapped) host.releaseKey(semitone, StudioKeys.whiteIndex(semitone))
    }
  }

  /** A device may report a fingertip on a key as a pointer press too; one touch must not sound twice. */
  private fun fresh(key: Key): Boolean {
    val now = SystemClock.uptimeMillis()
    if (now - key.playedAt < REPEAT_MS) return false
    key.playedAt = now
    return true
  }

  private fun log(line: String) = DiagLog.log("studio", line)

  fun connect() {
    activity.findViewById<View>(R.id.studioActions).visibility = View.VISIBLE
    log("this device offers spatial apps, studio buttons shown")
    space.setOnClickListener {
      if (inStudio) {
        leftByHand = true
        leaveStudio()
      } else {
        leftByHand = false
        enterStudio()
      }
    }
    instrument.setOnClickListener {
      songs?.stop()
      games?.stop()
      songWaiting = null
      menuOpen = false
      realPiano = !realPiano
      // Asked for with a keyboard of their own connected, the studio's keyboard is the one the player would
      // rather play, and it stays whatever that connection does. Asked for with none, it says nothing of the kind.
      virtualAsked = !realPiano && host.midiConnected()
      log(if (realPiano) "virtual keyboard switched off; " + summary() else "virtual piano chosen")
      refresh()
      if (realPiano) host.updateLogCopy()
    }
    reach.setOnClickListener { if (placed) backToStand() else bringToHands() }
    if (host.autoEnter() && host.unsettled()) {
      // The studio was opened last time and the app did not live to see it settle. Opening it again by itself
      // would close the app again before anything could be done about it, the log included.
      log("the studio did not stay open last time: not opened on launch")
      say(R.string.studio_not_reopened)
      host.updateLogCopy()
    } else if (host.autoEnter()) {
      Handler(Looper.getMainLooper()).post {
        if (!closed && !inStudio && !loading && !leftByHand && practiceVisible) {
          log("opening the spatial studio on launch")
          enterStudio()
        }
      }
    }
  }

  private fun enterStudio() {
    if (loading || inStudio) return
    // Written down before anything spatial is asked for: if the app dies of it, the next launch knows.
    host.unsettled(true)
    activity.lifecycleScope.launch {
      space.isEnabled = false
      try {
        val current = session ?: openSession()
        if (supportsStudio(current)) {
          spaceRequestedAt = SystemClock.uptimeMillis()
          fullSpaceGrantedAt = spaceRequestedAt
          log("entering, the app is already in a full space")
          refresh()
        } else {
          spaceRequestedAt = SystemClock.uptimeMillis()
          fullSpaceGrantedAt = -1L
          log("entering, asking for a full space")
          say(R.string.studio_status_opening)
          current.scene.requestFullSpace()
          waitForSpace(current)
        }
      } catch (e: CancellationException) {
        clearStartUpTiming()
        throw e
      } catch (t: Throwable) {
        clearStartUpTiming()
        unavailable("opening", t)
      } finally {
        if (!loading) space.isEnabled = true
      }
    }
  }

  private fun leaveStudio() {
    clearStartUpTiming()
    activity.lifecycleScope.launch {
      space.isEnabled = false
      try {
        val current = session ?: return@launch
        log("leaving, asking for the home space")
        current.scene.requestHomeSpace()
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        unavailable("leaving", t)
      } finally {
        if (!loading) space.isEnabled = true
      }
    }
  }

  private suspend fun openSession(): Session {
    val began = SystemClock.uptimeMillis()
    // The runtime keeps one session per activity, so this is the one the hand tracker uses too.
    val result = Session.create(activity as Context)
    log("session answer " + result.javaClass.simpleName + " after " + (SystemClock.uptimeMillis() - began) + " ms")
    check(result is SessionCreateSuccess) { result.javaClass.simpleName }
    val current = result.session
    current.scene.addSpatialCapabilitiesChangedListener(capabilitiesChanged)
    session = current
    // Registered after the session, so our scene resources are released first on destroy.
    activity.lifecycle.addObserver(this)
    note("session open")
    return current
  }

  /** Writes down what the device allows right now, once per change. */
  private fun note(why: String) {
    val current = session ?: return
    val caps = try {
      current.scene.spatialCapabilities.joinToString(" ") { it.toString() }.ifEmpty { "nothing" }
    } catch (t: Throwable) {
      "unreadable (" + t.javaClass.simpleName + ")"
    }
    if (caps == lastCaps) return
    lastCaps = caps
    log("$why, allowed now: $caps")
  }

  /** The device may refuse or ignore the request for a full space; say so rather than sit there. */
  private fun waitForSpace(current: Session) {
    asked?.cancel()
    asked = activity.lifecycleScope.launch {
      delay(SPACE_WAIT_MS)
      if (closed || supportsStudio(current)) return@launch
      lastCaps = ""
      note("no full space after " + SPACE_WAIT_MS / 1000 + " s")
      say(R.string.studio_no_space)
    }
  }

  private fun supportsStudio(current: Session): Boolean {
    val caps = current.scene.spatialCapabilities
    return SpatialCapability.SPATIAL_UI in caps && SpatialCapability.SPATIAL_3D_CONTENT in caps
  }

  fun setPracticeVisible(visible: Boolean) {
    bindSpatialAudioSetting()
    if (visible != practiceVisible && (inStudio || loading)) {
      log(if (visible) "the Practice page is in view again" else "the Practice page went out of view with the studio " + (if (inStudio) "open" else "opening"))
    }
    practiceVisible = visible
    if (!visible) questionPanel?.hide()
    if (!visible && !inStudio && !loading) clearStartUpTiming()
    refresh()
  }

  fun deviceQuestionsChanged(on: Boolean) {
    if (!on) questionPanel?.hide()
  }

  /** Adds the opt-in 3D key audio cues switch under Settings → Sound and feel on XR devices. */
  private fun bindSpatialAudioSetting() {
    if (spatialAudioRowBound) return
    val group = activity.findViewById<LinearLayout>(R.id.groupFeedback) ?: return
    spatialAudioRowBound = true
    SettingsRows.addSwitch(
      LayoutInflater.from(activity),
      group,
      R.string.pref_spatial_audio,
      R.string.pref_spatial_audio_summary,
      spatialAudioEnabled,
    ) { on ->
      setSpatialKeyAudioEnabled(on)
    }
    SettingsRows.shapeGroup(group)
  }

  /** Enables or disables opt-in 3D spatialized key cues and persists the choice. */
  fun setSpatialKeyAudioEnabled(on: Boolean) {
    if (spatialAudioEnabled == on) return
    spatialAudioEnabled = on
    spatialPrefs.edit().putBoolean(SpatialKeyAudio.PREF_KEY, on).apply()
    DiagLog.log("audio", "spatial key audio switched " + if (on) "on" else "off")
    if (on) spatialAudio.reset() else spatialAudio.stop()
  }

  fun isSpatialKeyAudioEnabled(): Boolean = spatialAudioEnabled

  /**
   * 3D pose in `activitySpace` where a spatial cue for [anchorMidi] should sound: at the aligned
   * physical key when using a real piano, or at the matching virtual key in Full Space.
   */
  internal fun spatialAudioPose(anchorMidi: Int): Pose? {
    if (!inStudio || closed) return null
    val target = if (anchorMidi >= 0) anchorMidi else lastCueMidi
    if (realPiano) return guide?.keyAudioPose(target)
    if (!virtualVisible) return null
    return try {
      if (target >= 0) {
        keys.getOrNull(Math.floorMod(target - 60, StudioKeys.KEY_COUNT))?.entity?.getPose(Space.ACTIVITY)
      } else {
        piano?.getPose(Space.ACTIVITY)
      }
    } catch (_: RuntimeException) {
      null
    }
  }

  /**
   * Attempts to play an audio cue spatially at [anchorMidi]'s 3D key pose in Full Space.
   * Returns false when disabled, not in Full Space, keys not aligned, or spatial audio is unavailable,
   * so callers fall back cleanly to the regular stereo [SynthEngine].
   */
  @JvmOverloads
  fun playSpatialCue(anchorMidi: Int, pitch: Int, cue: SpatialKeyAudio.Cue = SpatialKeyAudio.Cue.CHIME,
    velocity: Int = Synth.DEFAULT_VELOCITY, ms: Int = Synth.ALONE): Boolean {
    if (!spatialAudioEnabled || !inStudio || closed) return false
    return spatialAudio.play(anchorMidi, pitch, cue, velocity, ms)
  }

  fun setLabelsVisible(visible: Boolean) {
    labelsVisible = visible
    letters?.setEnabled(visible)
  }

  private fun say(text: Int, vararg args: Any) = say(activity.getString(text, *args))

  private fun say(text: String?) {
    status.text = text ?: ""
    status.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    status.removeCallbacks(unheard)
    dock?.say(brief(text ?: ""))
  }

  /**
   * What the console says in place of [text]. What was written for the app's window is there to be read; the
   * console is seen over a keyboard, in the middle of something. What is empty here goes without saying: the
   * console shows it, or the card at the keys does.
   */
  private val short: Map<String, String> by lazy {
    mapOf(
      R.string.studio_status_real to 0, R.string.studio_status_real_by_hand to 0, R.string.studio_status_real_removed to 0,
      R.string.guide_ready to 0, R.string.guide_active to 0, R.string.guide_found to 0, R.string.guide_remembered to 0,
      R.string.guide_moved to 0, R.string.guide_removed to 0,
      R.string.guide_connect to R.string.say_connect, R.string.song_connect to R.string.say_connect,
      R.string.guide_first to R.string.say_first_c, R.string.guide_second to R.string.say_second_c, R.string.guide_third to R.string.say_black_key,
      R.string.guide_hold to R.string.say_hold, R.string.guide_retry_first to R.string.say_hold_again,
      R.string.guide_retry_second to R.string.say_hold_again, R.string.guide_retry_third to R.string.say_hold_again,
      R.string.guide_too_wide to R.string.say_nearer_c, R.string.guide_spacing to R.string.say_spacing,
      R.string.guide_black_spacing to R.string.say_black_spacing, R.string.guide_together_retry to R.string.say_both_still,
      R.string.guide_together_spacing to R.string.say_not_octave, R.string.guide_tracking_unavailable to R.string.say_hands,
      R.string.guide_timeout to R.string.say_timeout, R.string.guide_between_rounds to R.string.say_stop_first,
      R.string.guide_lost to R.string.say_lost, R.string.guide_failed to R.string.say_no_markers,
      R.string.song_align to R.string.say_song_align, R.string.game_align to R.string.say_song_align, R.string.song_hands to R.string.say_song_hands,
      R.string.keys_memory_ask to R.string.say_room, R.string.keys_memory_denied to R.string.say_room_no,
      R.string.keys_memory_blocked to R.string.say_room_no
    ).entries.associate { (long, brief) -> activity.getString(long) to if (brief == 0) "" else activity.getString(brief) }
  }

  private fun brief(text: String): String = short[text] ?: text

  /**
   * The console stands in for the app's own window while a real piano is played: the window is put away,
   * and the room holds only what belongs at the piano. While a song is open the songs have their own
   * console at the keys, and this one makes way for it. The window comes back whenever it is asked for,
   * whenever the console cannot be shown, and whenever the player is on any page but practice. A device
   * that will not have the window put away keeps it as it was, without a console that would only say the
   * same things twice.
   */
  private fun home() {
    val current = session ?: return
    val started = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    val studioDockEligible = inStudio && (practiceVisible || menuOpen) && realPiano && host.console() && !keepPanel && started
    if (dock == null && studioDockEligible) {
      attempt("making the console") {
        dock = makeConsole(current)
        dock?.say(brief(status.text.toString()))
      }
    }
    val console = dock
    val wanted = console != null && studioDockEligible
    val hideWindow = wanted && !menuOpen && !memory.asking && !headLean.asking && !askingMic
    val dockWindow = wanted && !hideWindow && (menuOpen || guide?.songSpan() != null)
    try {
      val stand = current.scene.mainPanelEntity
      if (hideWindow) {
        // Hide the window BEFORE releasing StudioWindow so the full-size background screen never flashes on Fold,
        // and never pre-position StudioWindow while mainPanelEntity is disabled.
        putAway(stand, true)
        try { window?.stand(false) } catch (t: Throwable) { log("the app's window could not be released: $t") }
        if (wanted) {
          try { console?.settle(stand) } catch (e: RuntimeException) { log("the console could not be put in its place yet: $e") }
        }
        // Songs have a console of their own at the keys, once they are up. Until then this one says they are on their way.
        console?.show(wanted && !ownConsole)
      } else {
        // Place the mini dock first so StudioWindow measures its live pose/scale, then enable mainPanelEntity
        // BEFORE unfurling it (SceneCore may ignore or reset pose changes applied while the entity is disabled).
        if (wanted) {
          try { console?.settle(stand) } catch (e: RuntimeException) { log("the console could not be put in its place yet: $e") }
        }
        console?.show(wanted && !ownConsole)
        putAway(stand, false)
        try { window?.stand(dockWindow) } catch (t: Throwable) { log("the app's window could not be put in its place: $t") }
      }
      guide?.updateCue()
      repositionQuestion()
      updatePitchPanel()
    } catch (t: Throwable) {
      log("the console could not stand in for the app's window: $t")
      keepPanel = true
      // The window first, and by itself: whatever becomes of the console, the app is not left without one or the other.
      windowBack()
      try { console?.show(false) } catch (again: Throwable) { log("nor could the console be put away: $again") }
    }
  }

  private fun putAway(stand: PanelEntity, away: Boolean) {
    if (away == panelHidden) return
    if (!away) stayedAway()
    seen(stand, !away)
    panelHidden = away
    hiddenAt = if (away) SystemClock.uptimeMillis() else 0L
    try { statsPanel?.setEnabled(inStudio && practiceVisible && !away) } catch (_: Throwable) {}
    log(if (away) "the app's window is put away: the console stands in for it" else "the app's window is shown again")
  }

  /** Asks for the app's window whatever is thought to have become of it: for when something has gone wrong. */
  private fun windowBack() {
    try {
      session?.scene?.mainPanelEntity?.setEnabled(true)
      statsPanel?.setEnabled(inStudio && practiceVisible)
      if (panelHidden) log("the app's window is shown again")
    } catch (t: Throwable) {
      log("could not show the app's window again: $t")
    }
    panelHidden = false
    hiddenAt = 0L
  }

  /** The window is coming back, or the app is being stopped: whether it had been away long enough to say this device does not mind. */
  private fun stayedAway(): Long {
    val after = SystemClock.uptimeMillis() - hiddenAt
    if (panelHidden && after >= PUT_AWAY_WATCH_MS && !awayProven) {
      awayProven = true
      stoppedHidden = 0
      log("the app's window has been away ${after / 1000} s with the app left running: this device does not mind")
    }
    return after
  }

  /** Something is about to be shown in the app's own window, which has to be there to show it. */
  fun showPanel(why: String) {
    if (!panelHidden) return
    log("the app's window is wanted: $why")
    menuOpen = true
    home()
  }

  /** The compact Material mini dock that stands in for the app's window at a real piano. */
  private fun makeConsole(current: Session): SpatialDock {
    val keys = { guide?.songSpan() }
    val cardAtKeys = { guide?.cardUp == true || keysTaken }
    val menu = {
      menuOpen = !menuOpen
      window?.home()
      log(if (menuOpen) "the app's window asked for from the console" else "the app's window put away from the console")
      if (!menuOpen && !practiceVisible) host.returnToPractice()
      home()
    }
    return SpatialDock(activity, current, keys, cardAtKeys, { menuOpen }, { drills?.step ?: 0 }, { drills?.stop() }, menu, ::turned) { window?.home() }
  }

  /** The console while its card is up. Where the app's own window is open in its place, that has a drill and a Start button of its own. */
  private val offering get() = dock?.takeIf { it.shown && it.face.cardUp }

  /** What is on the console's card, by name, or null while the card is not up. */
  fun offered(): String? = offering?.offered()

  /** Begins what is on the console's card. Returns false while the card is not up. */
  fun play(): Boolean {
    val console = offering ?: return false
    console.play()
    return true
  }

  /** Something else is on the console's card, or another lesson is looked at: the sky shows it, and the card at the keys says what a touch begins. */
  private fun turned() {
    showJourney()
    guide?.updateCue()
  }

  /** The setting for the console was changed. Asked for again, it is tried again, whatever came of it before. */
  fun consoleChanged() {
    menuOpen = false
    if (keepPanel) log("the console is asked for again: it is tried again")
    keepPanel = false
    stoppedHidden = 0
    home()
  }

  /** Something the app said in passing in its own window, which is not there to say it in: the console says it, for as long. */
  fun heard(text: String) {
    if (!panelHidden) return
    dock?.say(text)
    status.removeCallbacks(unheard)
    status.postDelayed(unheard, HEARD_MS)
  }

  private fun refresh() {
    val current = session ?: return
    val fullSpace = try {
      supportsStudio(current)
    } catch (t: Throwable) {
      log("could not read what the device allows: $t")
      false
    }
    if (fullSpace && spaceRequestedAt >= 0L && fullSpaceGrantedAt < 0L) {
      fullSpaceGrantedAt = SystemClock.uptimeMillis()
    }
    if (fullSpace && practiceVisible && piano == null && !loading) {
      loadStudio(current)
      return
    }
    val was = inStudio
    inStudio = fullSpace && piano != null
    if (inStudio && !was) ownPiano("on coming into the studio")
    val practicing = inStudio && practiceVisible
    val virtual = practicing && !realPiano && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    if (virtual) roundInput?.let { it.used = true; if (placed) it.placed = true }
    if (was != inStudio) {
      log(if (inStudio) "in the studio" else "out of the studio")
      if (inStudio) headLean.quietUntil = SystemClock.uptimeMillis() + PianoStrikeEffects.QUIET_MS
      status.removeCallbacks(settled)
      // Left with the app still running, the studio did not close it. In it, that is known a little later.
      if (inStudio) status.postDelayed(settled, SETTLE_MS) else host.unsettled(false)
      status.removeCallbacks(raising)
      if (inStudio) status.postDelayed(raising, STAGE_AFTER_MS)
    }
    try {
      statsPanel?.setEnabled(practicing && !panelHidden)
      piano?.setEnabled(virtual)
      alcove?.setEnabled(virtual)
    } catch (t: Throwable) {
      log("could not show or hide the studio: $t")
    }
    if (!virtual) {
      placing?.cancel()
      if (virtualVisible) releaseVirtualKeys()
    }
    virtualVisible = virtual
    space.setText(if (inStudio) R.string.studio_leave else R.string.studio_enter)
    instrument.visibility = if (inStudio) View.VISIBLE else View.GONE
    instrument.setText(if (realPiano) R.string.studio_virtual_piano else R.string.studio_real_piano)
    reach.visibility = if (virtual) View.VISIBLE else View.GONE
    reach.setText(if (placed) R.string.studio_reach_back else R.string.studio_reach)
    if (inStudio) {
      if (placing?.isActive != true) {
        // The question about the room stays up for as long as the device's own is, and what came of it for long enough to read.
        say(if (realPiano) memory.notice ?: host.statusReal() else if (placed) R.string.studio_placed else R.string.studio_status_ready)
      }
    } else if (was) {
      // Anything said while outside the studio is a reason it did not open, and stays.
      say(null)
    }
    offer(practicing && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !host.roundRunning())
    guide?.show(practicing && realPiano && !keysTaken)
    // Where the keys were last time, once the device knows the room again.
    if (practicing && realPiano && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
      memory.open({ guide?.keys }) { first, second, pitchDeg, instead ->
        val taken = guide?.remembered(first, second, pitchDeg, instead) == true
        if (taken && keysTaken) stagesMoved()
        taken
      }
    }
    maybeStartHeadLean()
    showStage()
    host.setLayout(practicing)
    home()
    if (practicing && spaceRequestedAt >= 0L) logStartUp()

    // A headset that shows the room through cameras can hide it behind the studio, or show it for a
    // real keyboard. Glasses the room is seen through have no such control and are left alone.
    try {
      val env = current.scene.spatialEnvironment
      if (!practicing || SpatialCapability.PASSTHROUGH_CONTROL in current.scene.spatialCapabilities) {
        val opacity = if (!practicing) SpatialEnvironment.NO_PASSTHROUGH_OPACITY_PREFERENCE else if (realPiano || glow) 1f else 0f
        // Compared as bits because "no preference" may be a not-a-number, which never equals itself.
        if (askedOpacity != opacity.toRawBits()) {
          askedOpacity = opacity.toRawBits()
          log(if (practicing) "asking for the room to show at $opacity" else "no longer asking how much of the room shows")
          env.preferredPassthroughOpacity = opacity
        }
      }
    } catch (t: Throwable) {
      log("could not set how much of the room shows: $t")
    }
  }

  private fun clearStartUpTiming() {
    spaceRequestedAt = -1L
    fullSpaceGrantedAt = -1L
    freshModelLoad = false
  }

  private fun logStartUp() {
    val askedAt = spaceRequestedAt
    if (askedAt < 0L) return
    val now = SystemClock.uptimeMillis()
    val totalMs = (now - askedAt).coerceAtLeast(0L)
    val spaceMs = if (fullSpaceGrantedAt >= 0L) (fullSpaceGrantedAt - askedAt).coerceAtLeast(0L) else 0L
    lastStartUpMs = totalMs
    if (freshModelLoad) {
      val sceneMs = (totalMs - spaceMs - modelsLoadMs).coerceAtLeast(0L)
      log("studio start-up: $totalMs ms from full-space request to first model shown " +
        "(full space $spaceMs ms, models $modelsLoadMs ms, scene $sceneMs ms)")
    } else {
      log("studio start-up: $totalMs ms from full-space request to studio shown (models already loaded)")
    }
    clearStartUpTiming()
  }

  /** Whether dark colours would vanish on this device, as far as it will say. */
  private fun decideGlow(current: Session) {
    val blend = try {
      XrDevice.getCurrentDevice(activity).getPreferredDisplayBlendMode()
    } catch (t: Throwable) {
      log("the device would not say how its display blends: " + t.javaClass.simpleName)
      null
    }
    val control = SpatialCapability.PASSTHROUGH_CONTROL in current.scene.spatialCapabilities
    // Bright models look fine on an opaque display; dark ones vanish on a see-through one. So the
    // dark set is used only where the device plainly says it is opaque.
    glow = blend != DisplayBlendMode.ALPHA_BLEND || !control ||
      (Build.MANUFACTURER + " " + Build.MODEL).contains("xreal", ignoreCase = true)
    log("display blend " + (blend?.toString() ?: "unknown") + ", control over the room view " + (if (control) "yes" else "no") +
      ", so " + (if (glow) "bright see-through models" else "dark opaque-display models"))
  }

  private fun loadStudio(current: Session) {
    loading = true
    if (spaceRequestedAt < 0L) {
      spaceRequestedAt = SystemClock.uptimeMillis()
      fullSpaceGrantedAt = spaceRequestedAt
    } else if (fullSpaceGrantedAt < 0L) {
      fullSpaceGrantedAt = SystemClock.uptimeMillis()
    }
    freshModelLoad = true
    space.isEnabled = false
    asked?.cancel()
    say(R.string.studio_status_loading)
    activity.lifecycleScope.launch {
      var step = "choosing models"
      try {
        decideGlow(current)
        val began = SystemClock.uptimeMillis()
        val models = StudioModels.load(current, glow, assets, { log(it) }, { step = it }) { effectsLoaded = it }
        flashModels = models.flash
        val lettering = models.lettering
        val marker = models.marker
        val strikes = models.strikes
        val lights = models.lights
        val quick = models.quick
        val reflex = models.reflex
        val room = models.room
        modelsLoadMs = (SystemClock.uptimeMillis() - began).coerceAtLeast(0L)
        log("models ready in $modelsLoadMs ms")
        if (closed) return@launch
        if (!practiceVisible || !supportsStudio(current)) {
          log("no longer wanted, models put away")
          clearModels()
          return@launch
        }

        step = "building the keyboard"
        val stand = current.scene.mainPanelEntity
        attempt("describing the prompt panel") {
          log("prompt panel " + describe(stand.getPose(Space.ACTIVITY)) + String.format(Locale.US, ", %.2f by %.2f m, scale %.2f",
            stand.size.width, stand.size.height, stand.getScale(Space.ACTIVITY)))
        }
        standPose = StudioPlacement.standPose(stand.size.height)
        val board = GltfModelEntity.create(current, models.case, standPose)
        // Keep the instrument detached until all keys are ready for input.
        piano = board
        for (slot in StudioPlacement.keySlots()) {
          addKey(current, if (slot.white) models.ivory else models.ebony, board, slot.at, slot.semitone)
        }
        if (lettering != null) attempt("adding the key labels") {
          letters = GltfModelEntity.create(current, lettering, parent = board)
          letters?.setEnabled(labelsVisible)
        }
        attempt("making the keyboard movable") {
          val move = MovableComponent.createSystemMovable(current, scaleInZ = false)
          move.size = FloatSize3d(.70f, .08f, .25f)
          board.addComponent(move)
        }
        if (room != null) attempt("adding the room") { alcove = GltfModelEntity.create(current, room, parent = stand) }
        attempt("adding the numbers panel") {
          val sidePose = StudioPlacement.statsPose(stand.size.width)
          statsPanel = PanelEntity.create(current, statsHost, FloatSize2d(.25f, .31f), "Practice statistics", sidePose, stand)
          statsPanel?.addComponent(MovableComponent.createSystemMovable(current, scaleInZ = false))
        }
        if (marker != null) guide = RealPianoGuide(
          activity, current, marker, strikes, lights, { say(it) }, { headLean.eyes },
          suppressIdleCard = { menuOpen || dock?.guideOpen == true },
          guideAnchors = { dock?.guideAnchorCue() },
        )
        val initialMastery = buildMap {
          lights[KeyLight.WHITE_HAND]?.let { put(Progress.LEARNING, it) }
          quick?.let { put(Progress.QUICK, it) }
          lights[KeyLight.WHITE_OK]?.let { put(Progress.INSTANT, it) }
          reflex?.let { put(Progress.REFLEX, it) }
        }
        guide?.setMasteryModels(initialMastery)
        guide?.onAligned = { if (guide?.isRecalled != true) songs?.resetAdjustment(); dock?.home(); window?.home(); songAfterAligning(); maybeStartHeadLean() }
        guide?.onKeys = { memory.keep(it); maybeStartHeadLean() }
        guide?.onRemoved = { songs?.resetAdjustment(); memory.forget("the player took the note guide away") }
        songs = SpatialSongs(activity, current, { headLean.eyes }, { hand, song, twoHands ->
          keysFor(current, board, SongWaiting(song, SystemClock.uptimeMillis() + SONG_WAITS_MS), hand, twoHands)
        }, ::changeover, { say(it) }, ::songKeys)
        games = SpatialGames(activity, current, { headLean.eyes }, {
          keysFor(current, board, SongWaiting(null, SystemClock.uptimeMillis() + SONG_WAITS_MS, game = true))
        }, ::changeover, gameWorld())
        drills = SpatialDrills(activity, current, { headLean.eyes }, { step ->
          keysFor(current, board, SongWaiting(null, SystemClock.uptimeMillis() + SONG_WAITS_MS, step = step))
        }, ::drillTurn, gameWorld())
        // The road answers every key itself. At a real piano the water does too, and at every tenth in a row gold runs across it.
        songs?.onMark = { midi, hue, cheered ->
          if (realPiano && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            stage?.judge(midi, hue)
            if (cheered) stage?.sweep(Glow.GOLD)
          }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          songs?.onSong = { stage?.liven(0f); showNight() }
          songs?.onStreak = { stage?.liven(it / STREAK_BRIGHTEST) }
          songs?.onFinishStars = { stage?.celebrate(it) }
        }
        // Last, and done without: with no console the app's window simply stays where it is.
        attempt("making the app's window movable") { window = StudioWindow(current, { guide?.songSpan() }) { dock?.anchorPose() } }
        attempt("preparing key lights") {
          for ((name, model) in flashModels) makeLight(current, model, name.startsWith("flash_white"))
        }
        step = "showing the keyboard"
        board.parent = stand
        placed = false
        log("keyboard built with " + keys.count { it != null } + " keys")
        attempt("describing the keyboard") { log("keyboard " + describe(board.getPose(Space.ACTIVITY))) }
        refresh()
      } catch (e: CancellationException) {
        clearStartUpTiming()
        throw e
      } catch (t: Throwable) {
        clearModels()
        host.setLayout(false)
        inStudio = false
        unavailable(step, t)
        try {
          if (supportsStudio(current)) current.scene.requestHomeSpace()
        } catch (ignored: Throwable) {
        }
      } finally {
        loading = false
        space.isEnabled = true
      }
    }
  }

  /** The lake, as the games see it. */
  private fun gameWorld(): GameWorld = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) object : GameWorld {} else object : GameWorld {
    override fun mark(midi: Int, hue: Int) { stage?.judge(midi, hue) }
    override fun heat(of: Float) { stage?.liven(of) }
    override fun night(of: Night?) { stage?.night(of ?: Night.LAKE) }
    override fun splash(x: Float, hue: Int) { stage?.splash(x, hue) }
    override fun cleared() { stage?.sweep(Glow.GOLD) }
    override fun best() { stage?.celebrate(3) }
  }

  /** A part the studio can do without: its failure is written down and the rest carries on. */
  private inline fun attempt(what: String, block: () -> Unit) {
    try {
      block()
    } catch (t: Throwable) {
      log("$what failed, carrying on without it: $t")
    }
  }

  private fun addKey(current: Session, model: GltfModel, board: GltfModelEntity, at: Vector3, semitone: Int) {
    val entity = GltfModelEntity.create(current, model, Pose(at), board)
    val key = Key(entity, Pose(at), Pose(at + Vector3(0f, -KEY_TRAVEL, 0f)), Pose(at + Vector3(0f, HOVER_LIFT, 0f)),
      StudioKeys.isWhite(semitone))
    keys[semitone] = key
    entity.contentDescription = name(semitone)
    val attached = entity.addComponent(InteractableComponent.create(current, ContextCompat.getMainExecutor(activity)) { event ->
      if (closed || !virtualVisible) return@create
      when (event.action) {
        InputEvent.Action.DOWN -> {
          pointerDowns++
          if (key.tapped || !fresh(key)) return@create
          pinches++
          if (pinches <= 20 || pinches % 25 == 0) log(name(semitone) + " pinched from " + event.source + ", pinch number " + pinches)
          key.pinched = true
          sink(key)
          host.playKey(semitone, StudioKeys.whiteIndex(semitone))
        }
        InputEvent.Action.UP, InputEvent.Action.CANCEL -> {
          val wasPinched = key.pinched
          key.pinched = false
          if (!key.tapped) rise(key)
          if (wasPinched) host.releaseKey(semitone, StudioKeys.whiteIndex(semitone))
        }
        // A small lift shows which key the pointer is on before the pinch.
        InputEvent.Action.HOVER_ENTER -> if (idle(key)) pose(key, key.hover)
        InputEvent.Action.HOVER_EXIT -> if (idle(key)) pose(key, key.rest)
      }
    })
    if (attached) pointerKeys++ else log(name(semitone) + " would not take pointer input")
  }

  // A hidden or moved entity may never receive the UP for the pinch that held it.
  private fun releaseVirtualKeys() {
    for (light in lights) if (light.key != null) light.hide()
    touch.releaseAll(touched)
    for (key in keys.filterNotNull()) {
      key.pinched = false
      key.playedAt = -REPEAT_MS
      rise(key)
    }
  }

  private fun idle(key: Key) = !key.pinched && !key.tapped && key.dipped?.isActive != true

  private fun pose(key: Key, to: Pose) {
    try {
      key.entity.setPose(to)
    } catch (t: Throwable) {
      // A key that will not move still plays.
    }
  }

  private fun sink(key: Key) {
    key.dipped?.cancel()
    pose(key, key.down)
  }

  private fun rise(key: Key) {
    key.dipped?.cancel()
    pose(key, key.rest)
  }

  private fun makeLight(current: Session, model: GltfModel, white: Boolean): VirtualKeyLight {
    val top = if (white) StudioKeys.WHITE_TOP else StudioKeys.BLACK_TOP - StudioKeys.BLACK_DY
    val entity = GltfModelEntity.create(current, model, Pose(Vector3(0f, top + .0004f, 0f)))
    entity.setEnabled(false)
    return VirtualKeyLight(model, entity).also(lights::add)
  }

  fun flash(whiteIndex: Int, ok: Boolean) {
    if (whiteIndex in 0 until StudioKeys.WHITE_COUNT) flashSemitone(StudioKeys.semitoneOfWhite(whiteIndex), ok)
  }

  fun flashSemitone(semitone: Int, ok: Boolean) {
    val current = session ?: return
    if (!virtualVisible) return
    val key = keys.getOrNull(semitone) ?: return
    val model = flashModels["flash_" + (if (key.white) "white" else "black") + (if (ok) "_ok" else "_bad")] ?: return
    try {
      val previous = lights.firstOrNull { it.key === key }
      if (previous != null && previous.model !== model) previous.hide()
      val light = lights.firstOrNull { it.key === key }
        ?: lights.firstOrNull { it.key == null && it.model === model }
        ?: makeLight(current, model, key.white)
      light.timeout?.cancel()
      if (light.key !== key) {
        light.entity.parent = key.entity
        light.entity.setEnabled(true)
        light.key = key
      }
      light.timeout = activity.lifecycleScope.launch {
        delay(FLASH_MS)
        light.entity.setEnabled(false)
        light.key = null
      }
    } catch (e: RuntimeException) {
      log("could not flash a key: $e")
    }
  }

  fun hasStatsPanel() = statsPanel != null

  /** Two alignment points measure key spacing. A saved keyboard profile supplies the physical limits. */
  private fun songKeys(): IntRange? {
    if (!realPiano) return SongKeyboard.virtual
    activity.keyboardRange?.keys?.let { return it }
    val (low, high) = guide?.songSpan()?.ends ?: return null
    return (low.midi..high.midi).takeIf { high.midi - low.midi >= 24 }
  }

  fun songKeyboardChanged() {
    if (realPiano) {
      songWaiting = null
      songs?.stop()
    }
  }

  fun midiConnectionChanged(connected: Boolean) {
    if (!connected) guide?.triadDisconnected()
    if (!connected && realPiano && keysTaken) {
      songs?.stop()
      games?.stop()
      drills?.stop()
      say(R.string.song_connect)
    }
    val fresh = connected && !midiWas
    midiWas = connected
    // A keyboard connected is a keyboard meant to be played, unless the studio's was asked for over it.
    if (fresh && inStudio && ownPiano("a keyboard was connected")) refresh()
  }

  /**
   * With a keyboard of their own connected, the player is at that one, and the studio's own keyboard is
   * out of the way unless they ask for it. Not in the middle of a round, a song or a game on the studio's
   * keyboard, which is theirs to finish. Returns whether the piano was changed.
   */
  private fun ownPiano(why: String): Boolean {
    if (realPiano || virtualAsked || !host.midiConnected() || host.roundRunning() || keysTaken) return false
    realPiano = true
    songWaiting = null
    log("own piano chosen without being asked, $why: the virtual keyboard is put away. Use virtual piano brings it back")
    return true
  }

  /** The setting for remembering the keyboard was changed. */
  fun rememberKeysChanged(on: Boolean) {
    memory.changed(on)
    refresh()
  }

  /** The studio synthesizes its own strikes. Hardware monitoring stays on the MIDI path. */
  fun virtualPress(midi: Int, at: Long): Boolean {
    songs?.takeIf { it.active }?.let { return it.press(midi, at, virtual = true) }
    if (!songPress(midi, at)) return false
    host.songTone(midi)
    return true
  }

  /** A key played while a song, a game or a drill of its own has the keys. Returns whether it was taken. */
  @JvmOverloads fun songPress(midi: Int, at: Long, velocity: Int = 0): Boolean {
    if (games?.press(midi) == true || drills?.press(midi, velocity, at) == true) return true
    val playing = songs?.takeIf { it.active } ?: return false
    if (realPiano) watchSongCs(playing, midi, at)
    return playing.press(midi, at, velocity)
  }

  /** Keep scoring while a possible hold is measured. A release or another key means it was music. */
  private fun watchSongCs(playing: SpatialSongs, midi: Int, at: Long) {
    if (songHold != null) cancelSongHold()
    val before = songC
    val beforeAt = songCAt
    songC = if (midi % 12 == 0) midi else -1
    songCAt = at
    if (songC < 0 || before < 0 || at - beforeAt !in 0L..RealPianoGuide.TOGETHER_MS) return
    val lower = minOf(before, midi)
    val higher = maxOf(before, midi)
    if (higher - lower != 12 && higher - lower != 24) return
    val lining = guide ?: return
    if (!host.handsRunning() || !playing.canAlign(lower, higher)) return
    val song = playing.playing()
    val what = song?.chart?.title ?: "the choosing of a song"
    if (!lining.indexFingersSpan(lower, higher)) {
      log("two Cs during $what taken as playing: the index fingers are not both seen on two such keys")
      return
    }
    otherSongC = before
    songHold = activity.lifecycleScope.launch {
      lining.measureTogether(lower, higher) {
        if (!host.handsRunning() || playing.playing() !== song || !playing.canAlign(lower, higher)) return@measureTogether false
        log("two Cs held during $what: lining the keys up again")
        songHold = null
        playing.stop()
        songWaiting = SongWaiting(song, SystemClock.uptimeMillis() + SONG_WAITS_MS)
        true
      }
    }
  }

  fun songRelease(midi: Int) {
    if (midi == songC || midi == otherSongC) cancelSongHold()
  }

  private fun cancelSongHold() {
    songHold?.cancel()
    songHold = null
    songC = -1
    otherSongC = -1
  }

  /** Songs and games can be opened, or cannot, and then what is open of them closes. */
  private fun offer(on: Boolean) {
    songs?.available(on)
    games?.available(on)
    if (!on) drills?.stop()
  }

  /**
   * Opens the drill of a [step] on the stage at the keys, or as soon as there are any. Returns false where that has to be the app's own window
   * instead: without the console there would be nothing to stop it with.
   */
  fun openDrill(step: Int): Boolean {
    val drills = drills
    if (drills?.has(step) != true) return false
    if (!inStudio || !practiceVisible || !realPiano || dock?.shown != true) {
      log("step $step is not played at the keys: " + if (!inStudio) "the studio is not open" else if (!realPiano) "they are not the player's own" else "the console is not there")
      return false
    }
    drills.open(step)
    return true
  }

  /** The drill of a step takes the keys, or gives them back. The console stays: to stop it with, and to say how it went. */
  private fun drillTurn(taken: Boolean) {
    changeover(taken)
    if (taken) dock?.begun(drills?.step ?: 0) else if (host.roundResult() != null) maybeOfferQuestion()
  }

  /**
   * The keys to play a song, a game or a drill at, or null, having said why. Where they have yet to be lined up, what
   * was asked for is [waiting], and opens by itself once they are.
   */
  private fun keysFor(current: Session, board: Entity, waiting: SongWaiting, hand: SongHand = SongHand.NONE, twoHands: Boolean = false): SongPlacement? {
    if (!realPiano) return SongPlacement.virtual(board)
    if (!host.midiConnected()) {
      say(R.string.song_connect)
      return null
    }
    guide?.songSpan()?.let { return SongPlacement.physical(current, it, hand, twoHands) }
    songWaiting = waiting
    say(if (waiting.game || waiting.step > 0) R.string.game_align else R.string.song_align)
    if (!host.handsRunning()) {
      // Two Cs can only be measured on fingertips that are being followed. Said first:
      // if they cannot be followed, what the tracker has to say about it stands.
      log("${waiting.what} asked for before the keys were lined up: starting the hand tracker")
      host.startHands()
    }
    return null
  }

  /** A song or a game takes the keys, or gives them back. */
  private fun changeover(taken: Boolean) {
    cancelSongHold()
    if (taken) {
      if (songs?.active == true || games?.active == true) drills?.stop()
      songWaiting = null
      menuOpen = false
      questionPanel?.hide()
    }
    val showGuide = !taken && inStudio && practiceVisible && realPiano && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    if (!taken) say(if (realPiano) host.statusReal() else if (placed) R.string.studio_placed else R.string.studio_status_ready)
    guide?.show(showGuide)
    if (showGuide) guide?.keysChanged()
    // They have a console of their own at the keys: the trainer's makes way for it, and comes back after.
    home()
    showJourney()
  }

  /** The keys have just been lined up. Songs, or a game, that were waiting for that open. */
  private fun songAfterAligning() {
    val waiting = songWaiting ?: return
    songWaiting = null
    if (SystemClock.uptimeMillis() > waiting.until || host.roundRunning()) return
    log("keys lined up: " + (waiting.song?.let { "starting ${it.chart.title}" } ?: "opening ${waiting.what}"))
    songsAgain(waiting)
  }

  private fun songsAgain(waiting: SongWaiting) {
    val song = waiting.song
    if (waiting.step > 0) drills?.open(waiting.step) else if (waiting.game) games?.open() else if (song != null) songs?.start(song) else songs?.open()
  }

  // ---- The lake behind the keys ----

  private val raising = Runnable { raiseStage() }
  private val risen = Runnable { if (stage != null) spatialPrefs.edit().putBoolean(STAGE_RISING, false).apply() }

  /**
   * Builds the lake, a moment after the rest stands. It is a picture and not a part of the trainer, so
   * nothing depends on it. Should the app close while it is coming up, it stays off from then on.
   */
  private fun raiseStage() {
    val current = session ?: return
    if (stage != null || closed || !inStudio || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !host.lake()) return
    if (spatialPrefs.getBoolean(STAGE_RISING, false)) {
      spatialPrefs.edit().putBoolean(STAGE_RISING, false).apply()
      host.lake(false)
      log("the app closed while the lake was coming up: it stays off until it is switched on again in Settings")
      return
    }
    attempt("raising the lake") {
      // On disk before anything is drawn: if the app closes now there is no later.
      spatialPrefs.edit().putBoolean(STAGE_RISING, true).commit()
      stage = LakeStage(activity, current, { guide?.songSpan() }, ::log)
    }
    status.removeCallbacks(risen)
    status.postDelayed(risen, STAGE_RISEN_MS)
    showStage()
  }

  private fun showStage() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    stage?.show(inStudio && realPiano && !closed && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    showJourney()
  }

  /**
   * The sky over the lake shows how far along the path the player has come: plainly between rounds, faintly
   * in one, and not at all over a song or a game, which is what the sky is for then. Called when any of that changes.
   */
  fun showJourney() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val sky = stage ?: return
    val step = host.pathStepNumber()
    val all = LessonPath.STEPS
    val early = (step + 1..all).filter { step > 0 && host.stepDone(it) }.map { it - 1 }
    if (step == 0) sky.path(all, 1f, activity.getString(R.string.sky_all_done, all), activity.getString(R.string.sky_all_done_name))
    else sky.path(step - 1, host.stepNear(step), activity.getString(R.string.sky_step, step, all), host.stepName(step), early)
    sky.look(dock?.face?.looked)
    val aside = keysTaken || ownConsole
    sky.showPath(if (aside) 0f else if (host.roundRunning()) .35f else 1f)
    sky.aside = aside
    if (games?.active != true) showNight()
  }

  /** In Songs the lake lies in the night of the song that is on its card, and otherwise in its own. */
  private fun showNight() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) stage?.night(songs?.song?.let { Night.of(it.id) } ?: Night.LAKE)
  }

  private fun lowerStage() {
    status.removeCallbacks(raising)
    status.removeCallbacks(risen)
    val was = stage ?: return
    stage = null
    // Taken down in good order, it did not close the app.
    spatialPrefs.edit().putBoolean(STAGE_RISING, false).apply()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) attempt("taking the lake down") { was.close() }
  }

  /** The lake was switched on or off in Settings. */
  fun lakeChanged() {
    if (host.lake()) {
      spatialPrefs.edit().putBoolean(STAGE_RISING, false).apply()
      raiseStage()
    } else {
      lowerStage()
    }
  }

  /** Any key of the real piano, whatever is going on: it lights the water and mirrors onto an open interactive guide. */
  fun played(midi: Int, velocity: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) stage?.play(midi, velocity)
    if (dock?.guideNotePlayed(midi) == true) {
      guide?.strike(midi, Strike.STEP)
    }
  }

  private fun lit(midi: Int, kind: Strike) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    stage?.judge(midi, when (kind) {
      Strike.RIGHT, Strike.STEP -> Glow.RIGHT
      Strike.MILESTONE -> Glow.GOLD
      else -> Glow.WRONG
    })
  }

  fun triadKey(note: Int, down: Boolean, at: Long) = guide?.triadKey(note, down, at) == true

  fun captureGuideNote(midiNote: Int) = guide?.acceptMidi(midiNote) == true

  @JvmOverloads
  fun showGuideStrike(midi: Int, kind: Strike, eventAt: Long = -1) {
    lastCueMidi = midi
    val submittedAt = guide?.strike(midi, kind) ?: return
    lit(midi, kind)
    val round = roundInput ?: return
    if (eventAt < 0) return
    val ms = (submittedAt - eventAt).coerceAtLeast(0)
    round.timedStrikes++
    round.totalSubmitMs += ms
    round.worstSubmitMs = maxOf(round.worstSubmitMs, ms)
  }

  /** A scored press on a real piano, for the card above its keys. */
  fun guideAnswered(right: Boolean, time: String?, quick: Boolean) {
    guide?.answered(right, time, quick)
    dock?.answered(right, time, quick)
  }

  /** How the answers are going and anything won with the last one, for the card the note to play is on. */
  fun guideCoach(momentum: Int, of: Int, cheer: String?) {
    guide?.coach(momentum, of, cheer)
    dock?.coach(momentum, of, cheer)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) stage?.liven(momentum.toFloat() / of)
  }

  fun updateSprint(left: Int, total: Int) {
    guide?.updateSprint(left, total)
    dock?.sprint(left, total)
  }

  fun masteryGlowChanged() {
    guide?.updateMastery()
  }

  /** Brief caution on the card at the keys (e.g. why a staff pair missed). */
  fun guideCaution(text: String) {
    guide?.caution(text)
    dock?.notAsAsked(text, false)
  }

  /** Reveals the active prompt's key hint on the aligned keyboard (e.g. after 2 misses in Staff notes). */
  fun revealHint() {
    guide?.revealHint()
  }

  /** The right key was played with the hand that was not asked for. */
  fun guideWrongHand(midi: Int, askedRight: Boolean, again: Boolean) {
    guide?.wrongHand(midi, askedRight, again)
    dock?.notAsAsked(activity.getString(if (again) R.string.guide_card_wrong_hand_again else R.string.guide_card_wrong_hand), again)
  }

  /** The right key with the right hand but not the finger that was asked for, seen by the finger check a moment after it was played. */
  fun guideWrongFinger(midi: Int, askedRight: Boolean, askedFinger: Int, again: Boolean) {
    guide?.wrongFinger(midi, askedRight, askedFinger, again)
    dock?.notAsAsked(activity.getString(if (again) R.string.guide_card_wrong_finger_again else R.string.guide_card_wrong_finger), again)
  }

  fun updateCue() {
    guide?.updateCue()
    // Until there is a card at the keys, the console's own says what to play.
    dock?.cue()
  }

  /** The hand tracker has found the real piano's keys from the playing, or lost them. */
  fun onKeysChanged() {
    // In a song nothing about the guide is shown or said, but the lanes follow the keys as the playing finds them.
    if (!keysTaken) guide?.keysChanged()
    else if (guide?.keysSettled() == true) stagesMoved()
  }

  /** What is being played at the keys goes where they are. */
  private fun stagesMoved() {
    songs?.keysMoved()
    games?.keysMoved()
    drills?.keysMoved()
  }

  /** Dips the matching virtual key when a real keyboard plays a note, so the two can be compared. */
  fun mirror(midiNote: Int) {
    if (!inStudio || realPiano || !practiceVisible) return
    val key = keys[Math.floorMod(midiNote - 60, StudioKeys.KEY_COUNT)] ?: return
    if (key.pinched || key.tapped) return
    sink(key)
    key.dipped = activity.lifecycleScope.launch {
      delay(DIP_MS)
      pose(key, key.rest)
    }
  }

  // ---- Fingertip play ----

  /** What the hand tracker says about itself, shown while the player is waiting on it. */
  fun onHandsStatus(message: String, running: Boolean) {
    if (running) return
    handsMessage = message
    guide?.trackingStopped(message)
    if (songWaiting != null && message != activity.getString(R.string.hands_starting)) {
      // A song was waiting for two Cs to be held, and there are no fingertips to measure them on.
      songWaiting = null
      log("the song waiting for the keys to be lined up is let go: hand tracking is not running")
      say(R.string.song_hands)
    }
    // Tracking stopped with fingers on the keys: nothing will say they lifted, so let go now.
    inView.fill(false)
    touch.releaseAll(touched)
  }

  /**
   * One hand from the tracker: every joint as x, y, z in the tracker's own space, NaN where unseen.
   * Called on the main thread about 45 times a second for each hand.
   */
  fun onHand(right: Boolean, tracked: Boolean, xyz: FloatArray) {
    val now = SystemClock.uptimeMillis()
    val side = if (right) 1 else 0
    if (tracked) {
      val hand = hands[side]
      System.arraycopy(xyz, HandTracker.WRIST * 3, hand, 0, 3)
      for (f in 0 until 5) System.arraycopy(xyz, HandTracker.TIPS[f] * 3, hand, 3 + f * 3, 3)
    }
    // A hand held perfectly still sends nothing new, so being in view is what counts, not how lately.
    inView[side] = tracked
    guide?.hand(right, tracked, xyz)
    val board = piano ?: return
    val current = session ?: return
    if (!virtualVisible || closed) return
    if (tracked) handFrames++
    if (!placed || placing?.isActive == true) return
    try {
      if (now - mapAt > MAP_MS) {
        // Where the tracker's origin and one metre along its x axis fall in the board's own frame
        // gives the whole conversion, and is worth asking for only a few times a second.
        mapAt = now
        val from = current.scene.perceptionSpace
        val origin = from.transformPoseTo(Pose(), board)
        val along = from.transformPositionTo(Vector3(1f, 0f, 0f), board)
        val unit = (along - origin.translation).length
        mapPose = origin
        val before = mapScale
        mapScale = if (unit.isFinite() && unit > .01f && unit < 100f) unit else 0f
        if (before == 0f && mapNotes++ < 6) {
          log(if (mapScale == 0f) "the device gave no usable position for the keyboard among the hands (unit $unit)"
            else String.format(Locale.US, "keyboard found among the hands, shown at %.2f of drawn size in the real room", 1f / mapScale))
        }
      }
      if (mapScale == 0f) { touch.releaseAll(touched); return }
      if (tracked) {
        for (f in 0 until 5) {
          val i = HandTracker.TIPS[f] * 3
          if (xyz[i].isNaN()) {
            tips[f * 3] = Float.NaN
            continue
          }
          val at = mapPose.transformPoint(Vector3(xyz[i] * mapScale, xyz[i + 1] * mapScale, xyz[i + 2] * mapScale))
          // StudioKeys works in real metres, so a tap is the same few millimetres at any board size.
          tips[f * 3] = at.x / mapScale
          tips[f * 3 + 1] = at.y / mapScale
          tips[f * 3 + 2] = at.z / mapScale
        }
      }
      touch.setScale(1f / mapScale)
      touch.hand(right, tracked, tips, touched)
      if (placed && tracked && heightNotes < 12 && now - heightNoteAt > 5000) {
        // Where the fingertips really are against the key tops is what any tuning will go on.
        heightNoteAt = now
        heightNotes++
        val top = StudioKeys.WHITE_TOP / mapScale
        log((if (right) "right" else "left") + " fingertips above the white key tops, thumb first, mm: " +
          (0 until 5).joinToString(" ") { f -> if (tips[f * 3].isNaN()) "?" else Math.round((tips[f * 3 + 1] - top) * 1000).toString() } +
          String.format(Locale.US, "; index fingertip %.0f mm right of centre, %.0f mm towards the player", tips[3] * 1000, tips[5] * 1000))
      }
    } catch (t: Throwable) {
      mapScale = 0f
      touch.releaseAll(touched)
      if (heightNotes < 20) {
        heightNotes++
        log("could not place the hands against the keyboard: $t")
      }
    }
  }

  private fun fresh(side: Int) = inView[side] && host.handsRunning() && StudioKeys.canPlace(hands[side])

  private fun bringToHands() {
    if (placing?.isActive == true) return
    placing = activity.lifecycleScope.launch {
      try {
        handsMessage = null
        if (!host.handsRunning()) {
          log("keys to my hands asked for, starting the hand tracker")
          say(R.string.studio_hands_starting)
          host.startHands()
        } else {
          log("keys to my hands asked for, hand tracker already running")
        }
        var waited = 0L
        while (!fresh(0) && !fresh(1) && waited < HANDS_WAIT_MS) {
          if (waited >= 1500) say(handsMessage ?: activity.getString(R.string.studio_show_hands))
          delay(100)
          waited += 100
        }
        if (!fresh(0) && !fresh(1)) {
          log("no hands seen in " + HANDS_WAIT_MS / 1000 + " s" + (handsMessage?.let { ", tracker says: $it" } ?: ""))
          say(handsMessage ?: activity.getString(R.string.studio_no_hands))
          return@launch
        }
        for (n in 3 downTo 1) {
          say(R.string.studio_hold, n)
          delay(1000)
        }
        val left = if (fresh(0)) hands[0].copyOf() else null
        val right = if (fresh(1)) hands[1].copyOf() else null
        val at = StudioKeys.place(left, right, TOUCH_SCALE)
        val board = piano
        val current = session
        if (at == null || board == null || current == null) {
          log("hands went out of view at the moment of placing")
          say(R.string.studio_no_hands)
          return@launch
        }
        val scene = current.scene
        val inActivity = StudioPlacement.handsPoseInActivity(scene, at)
        releaseVirtualKeys()
        StudioPlacement.toHands(board, scene, inActivity)
        placed = true
        mapAt = 0L
        heightNotes = 0
        heightNoteAt = SystemClock.uptimeMillis() - 4000
        log("keys placed under " + (if (left != null && right != null) "both hands" else if (right != null) "the right hand" else "the left hand") +
          String.format(Locale.US, ", lowest fingertip at height %.3f m, turned %.0f degrees, ", at[1] - .008f + StudioKeys.WHITE_TOP * TOUCH_SCALE,
            Math.toDegrees(at[3].toDouble())) + describe(inActivity))
        refresh()
        say(R.string.studio_placed)
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        log("could not bring the keys to the hands: " + trace(t))
        say(R.string.studio_reach_failed, t.javaClass.simpleName)
      }
    }
  }

  private fun backToStand() {
    val board = piano ?: return
    val current = session ?: return
    placing?.cancel()
    try {
      releaseVirtualKeys()
      StudioPlacement.toStand(board, current.scene.mainPanelEntity, standPose)
      placed = false
      mapAt = 0L
      log("keys back by the prompt")
    } catch (t: Throwable) {
      log("could not put the keys back: $t")
    }
    refresh()
  }

  // ---- Housekeeping ----

  private fun describe(pose: Pose) = StudioPlacement.describe(pose)

  private fun trace(t: Throwable) =
    android.util.Log.getStackTraceString(t).lineSequence().take(8).joinToString(" | ") { it.trim() }

  private fun unavailable(step: String, t: Throwable) {
    // A failure the app handled is not one that closes it: the studio may be tried again next launch.
    host.unsettled(false)
    log("could not open the studio while $step: " + trace(t))
    say(R.string.studio_unavailable, t.javaClass.simpleName + " while " + step)
  }

  fun roundStarted() {
    guide?.stopTriads()
    guide?.stopPicture("a round was begun")
    songWaiting = null
    questionPanel?.hide()
    offer(false)
    dock?.begun()
    roundInput = RoundInput(pointerDowns, pinches, handFrames, presses).also {
      it.used = virtualVisible
      it.placed = virtualVisible && placed
    }
    showJourney()
  }

  @JvmOverloads
  fun roundEnded(completed: Boolean = true) {
    offer(inStudio && practiceVisible && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    maybeStartHeadLean()
    val input = roundInput
    roundInput = null
    if (input != null) {
      if (input.timedStrikes > 0) {
        log("MIDI event to XR strike submitted: ${input.timedStrikes} notes, " +
          "mean ${input.totalSubmitMs / input.timedStrikes} ms, max ${input.worstSubmitMs} ms")
      }
      if (input.used) {
        log("virtual keyboard this round: $pointerKeys/${keys.size} keys accept pointer input, " +
          "${pointerDowns - input.downs} pointer downs, ${pinches - input.pinches} played; " +
          "placed at hands=${input.placed}, ${handFrames - input.hands} tracked hand updates, ${presses - input.taps} fingertip presses")
      }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) stage?.let {
      it.liven(0f)
      if (completed) it.sweep(Glow.GOLD)
    }
    showJourney()
    if (completed) maybeOfferQuestion()
  }

  private fun questionAnchor(): Pair<Pose, Float>? =
    dock?.takeIf { it.shown }?.anchorPose()

  private fun maybeOfferQuestion() {
    val current = session ?: return
    if (!inStudio || !practiceVisible || host.roundRunning() || keysTaken ||
        !host.deviceQuestions() || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
    val next = questions.next() ?: return
    val panel = questionPanel ?: DeviceQuestionPanel(activity, current) { question, answer ->
      questions.record(question, answer)
      host.updateLogCopy()
    }.also { questionPanel = it }
    panel.show(next, questions.remainingCount, questionAnchor(), current.scene.mainPanelEntity, statsPanel?.isEnabled() == true)
  }

  private fun repositionQuestion() {
    val current = session ?: return
    val panel = questionPanel ?: return
    if (!panel.shown) return
    if (!inStudio || !practiceVisible || host.roundRunning() || keysTaken ||
        !host.deviceQuestions() || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
      panel.hide()
      return
    }
    panel.reposition(questionAnchor(), current.scene.mainPanelEntity, statsPanel?.isEnabled() == true)
  }

  /** Shows or hides the movable hum pitch monitor panel in Full Space. */
  fun humPitchChanged() {
    if (host.humPitch()?.enabled == true) pitchPanel?.home()
    updatePitchPanel()
  }

  /** Keeps the main window visible while the OS microphone permission dialog is open. */
  fun humPitchPermissionChanged() {
    home()
  }

  private fun updatePitchPanel() {
    val current = session ?: run { pitchPanel?.hide(); return }
    val monitor = host.humPitch() ?: run { pitchPanel?.hide(); return }
    if (!monitor.enabled || !inStudio || (!practiceVisible && !menuOpen) ||
        !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
      pitchPanel?.hide()
      return
    }
    val panel = pitchPanel ?: SpatialPitchPanel(activity, current, monitor) {
      monitor.setEnabled(false)
    }.also { pitchPanel = it }
    panel.show(questionAnchor(), current.scene.mainPanelEntity)
  }

  /** One line for the top of the diagnostic log. */
  fun summary(): String =
    (if (session == null) "not opened" else if (inStudio) "open" else "session open, not in a full space") +
      (if (piano != null) ", keyboard built" + (if (glow) " (bright models)" else " (dark models)") else "") +
      (if (placed) ", keys at the hands" else "") + (if (realPiano) ", own piano" else "") +
      (lastStartUpMs?.let { ", start-up $it ms" } ?: "") + (if (stayedOpen) ", stayed open" else ", not yet known to stay open") +
      (if (effectsLoaded.isEmpty()) "" else ", $effectsLoaded") + ", " + memory.summary() +
      ", head for the lean of the panels: ${headLean.state}, lean ${PanelLean.degrees.toInt()} degrees" +
      ", session totals: $pointerKeys/${keys.size} pointer keys, $pointerDowns pointer downs, $pinches played, " +
      "$handFrames tracked virtual hand updates, $presses fingertip presses"

  private fun clearModels() {
    clearStartUpTiming()
    lowerStage()
    questionPanel?.close()
    questionPanel = null
    pitchPanel?.close()
    pitchPanel = null
    songs?.close()
    songs = null
    games?.close()
    games = null
    drills?.close()
    drills = null
    dock?.close()
    dock = null
    try { window?.close() } catch (t: Throwable) { log("could not put the app's window back: $t") }
    window = null
    memory.close()
    headLean.stop()
    menuOpen = false
    if (panelHidden) {
      // Whatever becomes of the studio, the app is not left without its window.
      panelHidden = false
      try {
        session?.scene?.mainPanelEntity?.let {
          it.setEnabled(true)
          it.setAlpha(1f)
        }
      } catch (t: Throwable) { log("could not show the app's window again: $t") }
    }
    // Detaching lets SceneCore reclaim the entities. The session is shared with the hand recorder.
    spatialAudio.stop()
    placing?.cancel()
    try {
      statsPanel?.parent = null
      piano?.parent = null
      alcove?.parent = null
    } catch (t: Throwable) {
      log("could not detach the studio: $t")
    }
    guide?.close()
    guide?.show(false)
    guide = null
    statsPanel = null
    piano = null
    alcove = null
    letters = null
    keys.fill(null)
    pointerKeys = 0
    virtualVisible = false
    placed = false
    mapScale = 0f
    for (light in lights) {
      light.timeout?.cancel()
      try { light.entity.parent = null } catch (ignored: IllegalStateException) { }
    }
    lights.clear()
    flashModels = emptyMap()
    assets.forEach {
      try {
        it.close()
      } catch (ignored: Throwable) {
      }
    }
    assets.clear()
  }

  /**
   * The player is closing the app. What is noted while the studio opens, so that an app that dies of it knows
   * the next time, is not to be taken for that.
   */
  fun closing() {
    status.removeCallbacks(raising)
    spatialPrefs.edit { putBoolean(STAGE_RISING, false) }
    host.unsettled(false)
  }

  override fun onStop(owner: LifecycleOwner) {
    if (panelHidden) {
      // A device that takes the app out of view because its window was put away cannot have the window put
      // away: stopped at once, or twice running a little later, that is taken to be why. Only until the
      // window has once been away for a good while with the app left running: after that the player
      // leaving the app a moment after closing the menu is only that.
      val after = stayedAway()
      // Not while the device's own questions are up: whatever it does to the app then is its doing.
      if (!awayProven && !memory.asking && !headLean.asking && !askingMic && !host.closing()) {
        stoppedHidden = if (after < PUT_AWAY_WATCH_MS) stoppedHidden + 1 else 0
        if (after < PUT_AWAY_TRIAL_MS || stoppedHidden >= 2) {
          keepPanel = true
          log("the app was stopped $after ms after its window was put away: on this device the window stays, and the console is not used. " +
            "Turning the console off and on again in Settings tries it again")
        }
      }
    }
    // Nothing of the console is kept going while the app is out of view, and the app is not left without
    // its window. Each by itself, so that whatever becomes of the one the other is asked for.
    spatialAudio.stop()
    questionPanel?.hide()
    pitchPanel?.hide()
    try { dock?.show(false) } catch (t: Throwable) { log("could not put the console away: $t") }
    if (panelHidden && !host.closing()) windowBack()
    offer(false)
    placing?.cancel()
    inView.fill(false)
    guide?.show(false)
    showStage()
    memory.pause()
    headLean.stop()
    if (virtualVisible) releaseVirtualKeys()
    virtualVisible = false
  }

  override fun onStart(owner: LifecycleOwner) {
    // Wherever the console was left, it is back in its own place when the app comes back: with the app's
    // window put away there is no other way to a console that is out of sight.
    dock?.home()
    window?.home()
    pitchPanel?.home()
    if (inStudio) refresh()
  }

  override fun onDestroy(owner: LifecycleOwner) {
    closed = true
    val current = session ?: return
    try {
      current.scene.removeSpatialCapabilitiesChangedListener(capabilitiesChanged)
    } catch (ignored: Throwable) {
    }
    clearModels()
  }

  private companion object {
    const val KEY_TRAVEL = .006f
    const val HOVER_LIFT = .002f
    const val FLASH_MS = 380L
    const val DIP_MS = 160L
    const val SPACE_WAIT_MS = 5000L
    /** In the studio this long with the app still running, the studio is taken to have opened safely. */
    const val SETTLE_MS = 8000L
    /** The lake is begun this long after the rest of the studio, and taken to be safely up this long after that. */
    const val STAGE_AFTER_MS = 1200L
    const val STAGE_RISEN_MS = 6000L
    /** So many right keys in a row in a song, and the aurora is as bright as it gets. */
    const val STREAK_BRIGHTEST = 20f
    const val STAGE_RISING = "lakeRising"
    /** An app stopped within this long of its window being put away was stopped by that. */
    const val PUT_AWAY_TRIAL_MS = 1500L
    /** Stopped twice running within this long of it, the same. */
    const val PUT_AWAY_WATCH_MS = 10_000L
    /** How long the console says something the app said in passing: as long as the app's window would have. */
    const val HEARD_MS = 4000L
    const val HANDS_WAIT_MS = 20000L
    const val MAP_MS = 200L
    const val REPEAT_MS = 120L
    /** How long a song chosen before the keys were lined up stays ready to start once they are. */
    const val SONG_WAITS_MS = 120_000L
    const val TOUCH_SCALE = StudioPlacement.TOUCH_SCALE
    val NOTE_NAMES = arrayOf("C", "C sharp", "D", "D sharp", "E", "F", "F sharp", "G", "G sharp", "A", "A sharp", "B")

    fun name(semitone: Int) = NOTE_NAMES[semitone % 12] + (4 + semitone / 12)
  }
}
