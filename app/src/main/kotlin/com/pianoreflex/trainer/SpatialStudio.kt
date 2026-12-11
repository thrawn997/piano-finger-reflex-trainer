package com.pianoreflex.trainer

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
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
import androidx.xr.runtime.math.Quaternion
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
import java.nio.file.Paths
import java.util.Locale
import java.util.function.Consumer
import kotlin.math.cos
import kotlin.math.sin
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

  private val space = activity.findViewById<Button>(R.id.studioSpace)
  private val instrument = activity.findViewById<Button>(R.id.studioInstrument)
  private val reach = activity.findViewById<Button>(R.id.studioReach)
  private val status = activity.findViewById<TextView>(R.id.studioStatus)
  val statsHost = FrameLayout(activity)

  private var session: Session? = null
  private var statsPanel: PanelEntity? = null
  private var guide: RealPianoGuide? = null
  private var songs: SpatialSongs? = null
  /** The trainer's console in the room, which stands in for the app's own window while a real piano is played. */
  private var dock: StudioConsole? = null
  /** The console made of Material components is being tried: written down while it comes up, in case the app does not live through it. */
  /** The trial console is trusted once it has been in the room a while, not before: it draws nothing until it is shown. */
  private val consoleTrial = object : Runnable {
    override fun run() {
      val trial = dock as? MaterialDock
      if (trial != null && !trial.proven) {
        status.postDelayed(this, CONSOLE_TRIAL_MS)
        return
      }
      consoleTrusted()
    }
  }
  /** This run of the app is the one that began the trial, so the mark it left is not from a run that closed. */
  private var trialMine = false

  private fun consoleTrusted() {
    status.removeCallbacks(consoleTrial)
    activity.studioConsoleTrying(false)
    trialMine = false
  }

  private fun windowAsWanted() {
    try { session?.scene?.mainPanelEntity?.let { seen(it, !panelHidden) } } catch (t: Throwable) { log("could not say again whether the app's window is wanted: $t") }
  }

  /**
   * Shows the app's window or puts it away. Beside the console drawn by hand it is switched off. Beside the
   * one made of Material components it is left on and made clear as glass instead: twice, on the glasses,
   * the app was closed by the device within a second of its window being switched off with that console up,
   * and never with the window on.
   */
  private fun seen(stand: PanelEntity, on: Boolean) {
    if (dock is MaterialDock) {
      stand.setEnabled(true)
      stand.setAlpha(if (on) 1f else 0f)
      window?.setInteractive(on)
    } else {
      stand.setAlpha(1f)
      window?.setInteractive(true)
      stand.setEnabled(on)
    }
  }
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
  /** Where the player's own keyboard is, from one day to the next. */
  // Answered, the studio says again what it was saying before the question, and the console stands in as it does.
  /** Leans what stands at the piano toward the player's head. The console and the window look for themselves a few times a second. */
  private val headLean = HeadLean(activity, { session }, { guide?.songSpan() }, { activity.studioRoundRunning() || songs?.active == true },
    { activity.studioHeadLean() }, { activity.studioHeadLean(false) }, { refresh() }) { guide?.leanChanged() }
  private val memory = KeyboardMemory(activity, { session }, { say(it) }, { activity.studioRoundRunning() || songs?.active == true }) { refresh() }

  fun isPanelHidden() = panelHidden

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
  /** Something the app said in passing is on the console; this puts back what the trainer was saying before. */
  private val unheard = Runnable { dock?.say(brief(status.text.toString())) }
  /** A song to start as soon as the keys have been lined up: chosen before they were, or stopped to line them up again. */
  /**
   * Songs to open once the keys are lined up, at this song if one was being played or had been asked
   * for. Songs that were [open] and made way for two held Cs come back if those line nothing up.
   */
  private class SongWaiting(val song: Pair<SongChart, SongPace>?, val until: Long, val open: Boolean = false)
  private var songWaiting: SongWaiting? = null
  private var songResuming: Job? = null
  private var songC = -1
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
      activity.playStudioKey(semitone, StudioKeys.whiteIndex(semitone))
    }

    override fun onKeyUp(semitone: Int) {
      val key = keys[semitone] ?: return
      key.tapped = false
      if (!key.pinched) rise(key)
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
      activity.lifecycleScope.launch {
        space.isEnabled = false
        try {
          val current = session ?: openSession()
          if (inStudio) {
            log("leaving, asking for the home space")
            current.scene.requestHomeSpace()
          } else if (supportsStudio(current)) {
            log("entering, the app is already in a full space")
            refresh()
          } else {
            log("entering, asking for a full space")
            say(R.string.studio_status_opening)
            current.scene.requestFullSpace()
            waitForSpace(current)
          }
        } catch (e: CancellationException) {
          throw e
        } catch (t: Throwable) {
          unavailable("opening", t)
        } finally {
          if (!loading) space.isEnabled = true
        }
      }
    }
    instrument.setOnClickListener {
      songs?.stop()
      songWaiting = null
      realPiano = !realPiano
      // Asked for with a keyboard of their own connected, the studio's keyboard is the one the player would
      // rather play, and it stays whatever that connection does. Asked for with none, it says nothing of the kind.
      virtualAsked = !realPiano && activity.studioMidiConnected()
      log(if (realPiano) "virtual keyboard switched off; " + summary() else "virtual piano chosen")
      refresh()
      if (realPiano) activity.updateLogCopy()
    }
    reach.setOnClickListener { if (placed) backToStand() else bringToHands() }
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
    practiceVisible = visible
    refresh()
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
   * What the console says in place of [text]. The three ways of saying that the player's own keyboard is
   * played were written for the app's window, which has room for them and has the numbers beside it.
   */
  private fun brief(text: String): String = when (text) {
    activity.getString(R.string.studio_status_real) -> activity.getString(R.string.dock_status_real)
    activity.getString(R.string.studio_status_real_by_hand) -> activity.getString(R.string.dock_status_real_by_hand)
    activity.getString(R.string.studio_status_real_removed) -> activity.getString(R.string.dock_status_real_removed)
    else -> text
  }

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
    val console = dock
    val wanted = console != null && inStudio && practiceVisible && realPiano && activity.studioConsole() && !keepPanel &&
      activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    try {
      val stand = current.scene.mainPanelEntity
      // At a real piano the window stands over the console, on whichever page it is: asked for from there, it is read there.
      try {
        window?.stand(console != null && inStudio && realPiano && activity.studioConsole() && !keepPanel)
      } catch (t: Throwable) {
        log("the app's window could not be put in its place: $t")
      }
      if (wanted) {
        // Where it stands is looked at again four times a second: not being able to say so now is no reason to do without it.
        try { console?.settle(stand) } catch (e: RuntimeException) { log("the console could not be put in its place yet: $e") }
      }
      // Songs have a console of their own at the keys, once they are up. Until then this one says they are on their way.
      console?.show(wanted && songs?.showing != true)
      // The device's questions are answered with the app's window there, as any of its questions is.
      putAway(stand, wanted && !menuOpen && !memory.asking && !headLean.asking)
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
    log(if (away) "the app's window is put away" + (if (dock is MaterialDock) ", left on and made clear" else "") + ": the console stands in for it" else "the app's window is shown again")
  }

  /** Asks for the app's window whatever is thought to have become of it: for when something has gone wrong. */
  private fun windowBack() {
    try {
      session?.scene?.mainPanelEntity?.let {
        it.setEnabled(true)
        it.setAlpha(1f)
      }
      window?.setInteractive(true)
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

  /**
   * The console: the one drawn by hand, or, where it is asked for in Settings, the one made of Material
   * components and placed by Compose for XR. That one is a trial. If it cannot be made the other is, and
   * if the app closed while it was coming up last time it is not tried again until it is asked for again.
   */
  private fun makeConsole(current: Session): StudioConsole {
    val keys = { guide?.songSpan() }
    val cardAtKeys = { guide?.cardUp == true || songs?.active == true }
    val menu = {
      menuOpen = !menuOpen
      log(if (menuOpen) "the app's window asked for from the console" else "the app's window put away from the console")
      home()
    }
    if (activity.studioConsoleTrying() && !trialMine) {
      activity.studioConsoleTrying(false)
      activity.studioMaterialConsole(false)
      log("the app closed while the Material console was coming up last time: it is switched off. Settings switches it on again")
      status.post { say(R.string.material_console_stopped) }
    }
    if (activity.studioMaterialConsole()) {
      try {
        trialMine = true
        activity.studioConsoleTrying(true)
        status.removeCallbacks(consoleTrial)
        status.postDelayed(consoleTrial, CONSOLE_TRIAL_MS)
        return MaterialDock(activity, current, keys, cardAtKeys, { menuOpen }, menu) {
          // Compose for XR takes the app's window away and gives it back as it sees fit. It is the studio's to say,
          // now and once more when Compose has finished.
          windowAsWanted()
          status.post { windowAsWanted() }
        }
      } catch (t: Throwable) {
        // It is not tried again each time the studio opens: it is switched off, and Settings switches it on again.
        consoleTrusted()
        activity.studioMaterialConsole(false)
        windowAsWanted()
        log("the Material console could not be made: it is switched off, and the one drawn by hand is used: $t")
        status.post { say(R.string.material_console_stopped) }
      }
    }
    return SpatialDock(activity, current, keys, cardAtKeys, { menuOpen }, menu)
  }

  /** The kind of console was changed in Settings: the one there is goes, and the other is made. */
  fun consoleKindChanged() {
    val current = session ?: return
    if (dock == null) return
    try { dock?.close() } catch (t: Throwable) { log("could not put the console away: $t") }
    dock = null
    consoleTrusted()
    try {
      dock = makeConsole(current)
      dock?.say(brief(status.text.toString()))
    } catch (t: Throwable) {
      log("no console could be made: $t")
    }
    // The two kinds of console put the window away in different ways: it is put away in the new one's.
    windowAsWanted()
    home()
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
    if (was != inStudio) log(if (inStudio) "in the studio" else "out of the studio")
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
        say(if (realPiano) memory.notice ?: activity.studioStatusReal() else if (placed) R.string.studio_placed else R.string.studio_status_ready)
      }
    } else if (was) {
      // Anything said while outside the studio is a reason it did not open, and stays.
      say(null)
    }
    songs?.available(practicing && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !activity.studioRoundRunning())
    guide?.show(practicing && realPiano && songs?.active != true)
    // Where the keys were last time, once the device knows the room again.
    if (practicing && realPiano && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
      memory.open { first, second -> guide?.remembered(first, second) == true }
    }
    maybeStartHeadLean()
    activity.setStudioLayout(practicing)
    home()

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

  private var extraModelsJob: Job? = null

  private fun loadStudio(current: Session) {
    loading = true
    space.isEnabled = false
    asked?.cancel()
    extraModelsJob?.cancel()
    extraModelsJob = null
    say(R.string.studio_status_loading)
    activity.lifecycleScope.launch {
      var step = "choosing models"
      try {
        decideGlow(current)
        val began = SystemClock.uptimeMillis()
        suspend fun load(name: String): GltfModel {
          step = "loading $name"
          val at = SystemClock.uptimeMillis()
          val model = GltfModel.create(current, Paths.get("studio/$name.glb"))
          assets.add(model)
          log("loaded $name in " + (SystemClock.uptimeMillis() - at) + " ms")
          return model
        }
        suspend fun extra(name: String): GltfModel? = try {
          load(name)
        } catch (e: CancellationException) {
          throw e
        } catch (t: Throwable) {
          log("left out $name: $t")
          null
        }
        val suffix = if (glow) "_glow" else ""
        val case = load("case$suffix")
        val ivory = load("ivory$suffix")
        val ebony = load("ebony$suffix")
        val lettering = (if (glow) extra("letters_glow") else null) ?: extra("letters")
        val marker = extra("guide")
        // A device that refuses an animated effect is offered the symbol standing still, which the app then moves itself.
        val strikes = Strike.values().filter { it in CORE_STRIKES }.mapNotNull { kind ->
          (extra(kind.asset) ?: extra(kind.asset + "_still"))?.let { kind to it }
        }.toMap()
        val lights = KeyLight.values().mapNotNull { kind -> extra(kind.asset)?.let { kind to it } }.toMap()
        var loadedStrikes = strikes.size
        effectsLoaded = "$loadedStrikes of ${Strike.values().size} symbols and ${lights.size} of ${KeyLight.values().size} key lights loaded"
        flashModels = listOf("flash_white_ok", "flash_white_bad", "flash_black_ok", "flash_black_bad")
          .mapNotNull { name -> extra(name)?.let { name to it } }.toMap()
        // The baffles are dark felt and walnut: nothing but a few stray slats on see-through lenses.
        val room = if (glow) null else extra("alcove")
        log("models ready in " + (SystemClock.uptimeMillis() - began) + " ms")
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
        standPose = Pose(Vector3(0f, -stand.size.height / 2f - .04f, .48f), Quaternion.fromEulerAngles(14f, 0f, 0f))
        val board = GltfModelEntity.create(current, case, standPose)
        // Keep the instrument detached until all keys are ready for input.
        piano = board
        for (index in 0 until StudioKeys.WHITE_COUNT) {
          val semitone = StudioKeys.semitoneOfWhite(index)
          val x = StudioKeys.whiteX(index)
          addKey(current, ivory, board, Vector3(x, 0f, 0f), semitone)
          if (StudioKeys.hasBlack(index)) {
            addKey(current, ebony, board,
              Vector3(x + StudioKeys.BLACK_DX, StudioKeys.BLACK_DY, StudioKeys.BLACK_DZ), semitone + 1)
          }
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
          val sidePose = Pose(Vector3(stand.size.width / 2f + .16f, 0f, .08f), Quaternion.fromEulerAngles(0f, -18f, 0f))
          statsPanel = PanelEntity.create(current, statsHost, FloatSize2d(.25f, .31f), "Practice statistics", sidePose, stand)
          statsPanel?.addComponent(MovableComponent.createSystemMovable(current, scaleInZ = false))
        }
        if (marker != null) guide = RealPianoGuide(activity, current, marker, strikes, lights) { say(it) }
        val initialMastery = buildMap {
          lights[KeyLight.WHITE_HAND]?.let { put(Progress.LEARNING, it) }
          lights[KeyLight.WHITE_OK]?.let { put(Progress.INSTANT, it) }
        }
        guide?.setMasteryModels(initialMastery)
        guide?.onAligned = { dock?.home(); window?.home(); songAfterAligning(); maybeStartHeadLean() }
        guide?.onKeys = { memory.keep(it); maybeStartHeadLean() }
        guide?.onRemoved = { memory.forget("the player took the note guide away") }
        guide?.onNotAligned = { told -> songAfterFailedHold(told) }
        songs = SpatialSongs(activity, current, { hand, song ->
          when {
            !realPiano -> SongPlacement.virtual(board)
            !activity.studioMidiConnected() -> { say(R.string.song_connect); null }
            else -> guide?.songSpan()?.let { SongPlacement.physical(current, it, hand) }
              ?: run {
                // Asked for before the keys were lined up. Songs open by themselves once they are.
                songWaiting = SongWaiting(song, SystemClock.uptimeMillis() + SONG_WAITS_MS)
                say(R.string.song_align)
                if (!activity.handsRunning()) {
                  // Two Cs can only be measured on fingertips that are being followed. Said first:
                  // if they cannot be followed, what the tracker has to say about it stands.
                  log("songs asked for before the keys were lined up: starting the hand tracker")
                  activity.startStudioHands()
                }
                null
              }
          }
        }, { playing ->
          if (playing) songWaiting = null
          val showGuide = !playing && inStudio && practiceVisible && realPiano && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
          if (!playing) say(if (realPiano) activity.studioStatusReal() else if (placed) R.string.studio_placed else R.string.studio_status_ready)
          guide?.show(showGuide)
          if (showGuide) guide?.keysChanged()
          // The songs have a console of their own at the keys: the trainer's makes way for it, and comes back after.
          home()
        }, { say(it) })
        // At a real piano a key played in a song gets the same flourish above it as in a round: the burst for
        // one on time, the quiet tick for one that was only the right key, the cross for a wrong one.
        songs?.onMark = { midi, mark, cheered ->
          if (realPiano) {
            guide?.songStrike(midi, when (mark) {
              SongRun.Mark.PERFECT -> Strike.RIGHT
              SongRun.Mark.WRONG, SongRun.Mark.MISSED -> Strike.WRONG
              else -> Strike.STEP
            })
            if (cheered) guide?.songStrike(midi, Strike.MILESTONE)
          }
        }
        // Last, and done without: with no console the app's window simply stays where it is.
        attempt("making the app's window movable") { window = StudioWindow(current) { guide?.songSpan() } }
        attempt("making the console") {
          dock = makeConsole(current)
          dock?.say(brief(status.text.toString()))
        }
        attempt("preparing key lights") {
          for ((name, model) in flashModels) makeLight(current, model, name.startsWith("flash_white"))
        }
        step = "showing the keyboard"
        board.parent = stand
        placed = false
        log("keyboard built with " + keys.count { it != null } + " keys")
        attempt("describing the keyboard") { log("keyboard " + describe(board.getPose(Space.ACTIVITY))) }
        refresh()
        extraModelsJob = activity.lifecycleScope.launch {
          try {
            for (kind in Strike.values()) {
              if (closed || piano == null) return@launch
              if (kind in CORE_STRIKES) continue
              val loaded = extra(kind.asset) ?: extra(kind.asset + "_still")
              if (loaded != null && !closed) {
                loadedStrikes++
                guide?.addStrikeModel(kind, loaded)
              }
            }
            val quick = if (!closed && piano != null) extra("key_white_quick") else null
            val reflex = if (!closed && piano != null) extra("key_white_reflex") else null
            if (!closed && piano != null) {
              effectsLoaded = "$loadedStrikes of ${Strike.values().size} symbols and ${lights.size} of ${KeyLight.values().size} key lights loaded"
              val updated = buildMap {
                lights[KeyLight.WHITE_HAND]?.let { put(Progress.LEARNING, it) }
                quick?.let { put(Progress.QUICK, it) }
                lights[KeyLight.WHITE_OK]?.let { put(Progress.INSTANT, it) }
                reflex?.let { put(Progress.REFLEX, it) }
              }
              guide?.setMasteryModels(updated)
            }
          } catch (e: CancellationException) {
            throw e
          }
        }
      } catch (e: CancellationException) {
        throw e
      } catch (t: Throwable) {
        clearModels()
        activity.setStudioLayout(false)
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
          activity.playStudioKey(semitone, StudioKeys.whiteIndex(semitone))
        }
        InputEvent.Action.UP, InputEvent.Action.CANCEL -> {
          key.pinched = false
          if (!key.tapped) rise(key)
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

  fun midiConnectionChanged(connected: Boolean) {
    if (!connected && realPiano && songs?.active == true) {
      songs?.stop()
      say(R.string.song_connect)
    }
    val fresh = connected && !midiWas
    midiWas = connected
    // A keyboard connected is a keyboard meant to be played, unless the studio's was asked for over it.
    if (fresh && inStudio && ownPiano("a keyboard was connected")) refresh()
  }

  /**
   * With a keyboard of their own connected, the player is at that one, and the studio's own keyboard is
   * out of the way unless they ask for it. Not in the middle of a round or a song on the studio's
   * keyboard, which is theirs to finish. Returns whether the piano was changed.
   */
  private fun ownPiano(why: String): Boolean {
    if (realPiano || virtualAsked || !activity.studioMidiConnected() || activity.studioRoundRunning() || songs?.active == true) return false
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

  /** A key played while a song has the keys. Returns whether the song took it. */
  fun songPress(midi: Int, at: Long): Boolean {
    val playing = songs?.takeIf { it.active } ?: return false
    if (realPiano && twoCs(midi)) {
      // Two Cs held at once mean in Songs what they mean between rounds: what is drawn is not on the
      // keys. Songs make way for the guide to measure them, and come back where they are found: to
      // the song that was being played, from its start, or to the wheel.
      val first = songC
      val song = playing.playing()
      val what = song?.first?.title ?: "the choosing of a song"
      val lining = guide
      if (lining != null && activity.handsRunning()) {
        // A melody's own C with another C caught beside it is playing. It is only taken for the
        // hold where both index fingers are in view, as far apart as the two keys.
        if (lining.indexFingersSpan(minOf(first, midi), maxOf(first, midi))) {
          log("two Cs held during $what: lining the keys up again")
          songC = -1
          playing.stop()
          songWaiting = SongWaiting(song, SystemClock.uptimeMillis() + SONG_WAITS_MS, true)
          lining.acceptMidi(first)
          lining.acceptMidi(midi)
          // Nothing is being measured after all: Songs are not left closed for it.
          if (!lining.measuringHold) songAfterFailedHold(false)
          return true
        }
        log("two Cs during $what taken as playing: the index fingers are not both seen on two such keys")
      }
    }
    return playing.press(midi, at)
  }

  /** Whether this note and the one before it are two Cs an octave or two apart, played together. */
  private fun twoCs(midi: Int): Boolean {
    val now = SystemClock.uptimeMillis()
    val before = songC
    val beforeAt = songCAt
    songC = if (midi % 12 == 0) midi else -1
    songCAt = now
    if (midi % 12 != 0 || before < 0 || now - beforeAt > RealPianoGuide.TOGETHER_MS) return false
    val apart = kotlin.math.abs(midi - before)
    if (apart != 12 && apart != 24) return false
    songC = before
    return true
  }

  /**
   * Two Cs held at once lined nothing up. Songs that had made way for them come back, where they
   * were, so that two Cs caught in passing cost no more than a fresh start.
   */
  private fun songAfterFailedHold(told: Boolean) {
    val waiting = songWaiting?.takeIf { it.open } ?: return
    songResuming?.cancel()
    songResuming = activity.lifecycleScope.launch {
      // Long enough to read why, and to hold the two Cs again where that is what was meant.
      if (told) delay(RealPianoGuide.TOLD_MS)
      if (songWaiting !== waiting || guide?.measuringHold == true || activity.studioRoundRunning()) return@launch
      songWaiting = null
      log("the two Cs lined nothing up: back to " + (waiting.song?.first?.title ?: "the songs"))
      songsAgain(waiting)
    }
  }

  /** The keys have just been lined up. Songs that were waiting for that open. */
  private fun songAfterAligning() {
    val waiting = songWaiting ?: return
    songWaiting = null
    if (SystemClock.uptimeMillis() > waiting.until || activity.studioRoundRunning()) return
    log("keys lined up: " + (waiting.song?.let { "starting ${it.first.title}" } ?: "opening the songs"))
    songsAgain(waiting)
  }

  private fun songsAgain(waiting: SongWaiting) {
    val song = waiting.song
    if (song != null) songs?.start(song.first, song.second) else songs?.open()
  }

  fun captureGuideNote(midiNote: Int) = guide?.acceptMidi(midiNote) == true

  @JvmOverloads
  fun showGuideStrike(midi: Int, kind: Strike, eventAt: Long = -1) {
    val submittedAt = guide?.strike(midi, kind) ?: return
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
  }

  fun updateSprint(left: Int, total: Int) {
    guide?.updateSprint(left, total)
    dock?.sprint(left, total)
  }

  fun masteryGlowChanged() {
    guide?.updateMastery()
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

  fun guideRunNeedsRoom(white: Int, direction: Int) = guide?.runNeedsRoom(white, direction) == true

  fun updateCue() {
    guide?.updateCue()
    // Until there is a card at the keys, the console's own says what to play.
    dock?.cue()
  }

  /** The hand tracker has found the real piano's keys from the playing, or lost them. */
  fun onKeysChanged() {
    // In a song nothing about the guide is shown or said, but the lanes follow the keys as the playing finds them.
    if (songs?.active == true) { if (guide?.keysSettled() == true) songs?.keysMoved() } else guide?.keysChanged()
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

  private fun fresh(side: Int) = inView[side] && activity.handsRunning() && StudioKeys.canPlace(hands[side])

  private fun bringToHands() {
    if (placing?.isActive == true) return
    placing = activity.lifecycleScope.launch {
      try {
        handsMessage = null
        if (!activity.handsRunning()) {
          log("keys to my hands asked for, starting the hand tracker")
          say(R.string.studio_hands_starting)
          activity.startStudioHands()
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
        // Worked out in the tracker's space, where up is known to be up, then handed to the scene.
        val wanted = Pose(Vector3(at[0], at[1], at[2]), Quaternion(0f, sin(at[3] / 2f), 0f, cos(at[3] / 2f)))
        val scene = current.scene
        val inActivity = scene.perceptionSpace.transformPoseTo(wanted, scene.activitySpace)
        releaseVirtualKeys()
        board.parent = scene.activitySpace
        board.setScale(TOUCH_SCALE)
        board.setPose(inActivity)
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
      board.parent = current.scene.mainPanelEntity
      board.setScale(1f)
      board.setPose(standPose)
      placed = false
      mapAt = 0L
      log("keys back by the prompt")
    } catch (t: Throwable) {
      log("could not put the keys back: $t")
    }
    refresh()
  }

  // ---- Housekeeping ----

  private fun describe(pose: Pose): String {
    val at = pose.translation
    val turn = pose.rotation.eulerAngles
    return String.format(Locale.US, "at %.2f %.2f %.2f m turned %.0f %.0f %.0f", at.x, at.y, at.z, turn.x, turn.y, turn.z)
  }

  private fun trace(t: Throwable) =
    android.util.Log.getStackTraceString(t).lineSequence().take(8).joinToString(" | ") { it.trim() }

  private fun unavailable(step: String, t: Throwable) {
    log("could not open the studio while $step: " + trace(t))
    say(R.string.studio_unavailable, t.javaClass.simpleName + " while " + step)
  }

  fun roundStarted() {
    songWaiting = null
    songs?.available(false)
    roundInput = RoundInput(pointerDowns, pinches, handFrames, presses).also {
      it.used = virtualVisible
      it.placed = virtualVisible && placed
    }
  }

  fun roundEnded() {
    songs?.available(inStudio && practiceVisible && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    maybeStartHeadLean()
    val input = roundInput ?: return
    roundInput = null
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

  /** One line for the top of the diagnostic log. */
  fun summary(): String =
    (if (session == null) "not opened" else if (inStudio) "open" else "session open, not in a full space") +
      (if (piano != null) ", keyboard built" + (if (glow) " (bright models)" else " (dark models)") else "") +
      (if (placed) ", keys at the hands" else "") + (if (realPiano) ", own piano" else "") +
      (if (effectsLoaded.isEmpty()) "" else ", $effectsLoaded") + ", " + memory.summary() +
      ", head for the lean of the panels: ${headLean.state}, lean ${PanelLean.degrees.toInt()} degrees" +
      ", session totals: $pointerKeys/${keys.size} pointer keys, $pointerDowns pointer downs, $pinches played, " +
      "$handFrames tracked virtual hand updates, $presses fingertip presses"

  private fun clearModels() {
    extraModelsJob?.cancel()
    extraModelsJob = null
    songs?.close()
    songs = null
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

  override fun onStop(owner: LifecycleOwner) {
    if (panelHidden) {
      // A device that takes the app out of view because its window was put away cannot have the window put
      // away: stopped at once, or twice running a little later, that is taken to be why. Only until the
      // window has once been away for a good while with the app left running: after that the player
      // leaving the app a moment after closing the menu is only that.
      val after = stayedAway()
      // Not while the device's own questions are up: whatever it does to the app then is its doing.
      if (!awayProven && !memory.asking && !headLean.asking) {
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
    try { dock?.show(false) } catch (t: Throwable) { log("could not put the console away: $t") }
    if (panelHidden) windowBack()
    songs?.available(false)
    placing?.cancel()
    inView.fill(false)
    guide?.show(false)
    memory.pause()
    headLean.stop()
    // An app put out of view has not closed in the middle of the console coming up.
    consoleTrusted()
    if (virtualVisible) releaseVirtualKeys()
    virtualVisible = false
  }

  override fun onStart(owner: LifecycleOwner) {
    // Wherever the console was left, it is back in its own place when the app comes back: with the app's
    // window put away there is no other way to a console that is out of sight.
    dock?.home()
    window?.home()
    // A trial console that had not yet shown what it draws is still on trial when the app comes back.
    if ((dock as? MaterialDock)?.proven == false) {
      trialMine = true
      activity.studioConsoleTrying(true)
      status.removeCallbacks(consoleTrial)
      status.postDelayed(consoleTrial, CONSOLE_TRIAL_MS)
    }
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
    /** How long the Material console has to have been up for the app to have lived through it. */
    const val CONSOLE_TRIAL_MS = 8000L
    const val KEY_TRAVEL = .006f
    const val HOVER_LIFT = .002f
    const val FLASH_MS = 380L
    const val DIP_MS = 160L
    const val SPACE_WAIT_MS = 5000L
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
    /** Drawn, the white keys are 46 mm apart, twice a real piano's. Under the hands they are shown at 30 mm. */
    const val TOUCH_SCALE = .66f
    val NOTE_NAMES = arrayOf("C", "C sharp", "D", "D sharp", "E", "F", "F sharp", "G", "G sharp", "A", "A sharp", "B")
    val CORE_STRIKES = setOf(Strike.STEP, Strike.RIGHT, Strike.WRONG, Strike.MILESTONE)

    fun name(semitone: Int) = NOTE_NAMES[semitone % 12] + (4 + semitone / 12)
  }
}
