package com.pianoreflex.trainer

import android.graphics.Color as AndroidColor
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withScale
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import kotlin.math.hypot

/**
 * One thing to tap on the console. Most of them stand for a button of the app's own window, which is
 * out of sight: the console shows what that button says and whether it can be used now, and a tap here
 * is a tap there.
 *
 * @param source the button it stands for, or null for one that is the console's own.
 * @param label what it says, where that is not what the button says.
 */
internal class DockControl(val name: String, val source: View?, val at: RectF, val look: Look, val label: (() -> String)? = null,
  val act: (() -> Unit)? = null) {
  enum class Look { MODE, GO, BRIGHT, QUIET }

  val shown get() = source == null ||
    generateSequence(source) { it.parent as? View }.takeWhile { it.id != android.R.id.content }.all { it.visibility == View.VISIBLE }
  val usable get() = shown && source?.isEnabled != false
  val checked get() = (source as? Checkable)?.isChecked == true
  val text get() = label?.invoke() ?: (source as? TextView)?.text?.toString()?.takeIf { it.isNotEmpty() } ?: source?.contentDescription?.toString() ?: ""
}

/** One control rendered in the spatial Material 3 dock. */
internal data class DockButton(val name: String, val text: String, val look: DockControl.Look, val shown: Boolean, val usable: Boolean,
  val checked: Boolean, val stopping: Boolean)

/** Immutable snapshot of everything the Material 3 mini dock renders at one moment. */
internal data class DockFace(
  val status: String,
  val activeMode: String,
  val modes: List<DockButton>,
  val start: DockButton,
  val songs: DockButton,
  val guide: DockButton,
  val leave: DockButton,
  val today: String = "",
  val todayFraction: Float = 0f,
  val goalMet: Boolean = false,
  val menuOpen: Boolean = false,
  val modeOpen: Boolean = false,
  val canDock: Boolean = false,
  val lengthLabel: String = "",
  val lengthUsable: Boolean = true,
  val handsLabel: String = "",
  val handsUsable: Boolean = true,
  /** The step of the path to be on: one touch goes to its drill and begins a round. Not shown while a round runs or when every step is done. */
  val path: DockButton = DockButton("Path", "", DockControl.Look.BRIGHT, false, false, false, false),
  /** Where the player is on the path and what is still needed to move on. Shown under the status whenever [path] is. */
  val journey: String = "",
  /** The step being worked on, counted from 1, of [journeySteps]; and how near it is to its mark, from 0 to 1. */
  val journeyStep: Int = 0,
  val journeySteps: Int = LessonPath.STEPS,
  val journeyNear: Float = 0f
)

internal interface StudioConsole {
  val shown: Boolean
  fun home()
  fun settle(stand: PanelEntity)
  fun say(text: String)
  fun cue()
  fun answered(right: Boolean, time: String?, quick: Boolean)
  fun notAsAsked(words: String, again: Boolean)
  fun coach(momentum: Int, of: Int, cheer: String?)
  fun sprint(left: Int, total: Int) {}
  fun show(show: Boolean)
  fun close()
}

/**
 * Spatial-first Material 3 mini dock rendered on SceneCore 3D panels over the player's piano (or under
 * the app's window until the keys are aligned).
 *
 * - Primary panel (`panel`): active drill pill + grab handle + optional **Dock** chip, concise status,
 *   and large **Start**, **Songs**, and **Align** CTAs.
 * - Floating capsule pill bar (`under`), offset slightly forward for 3D parallax: **More / Fold** (which
 *   unfurls the compact app window directly above this dock), quick round **Length** & **Hands** cyclers,
 *   and **Exit**.
 * - Expandable drill strip (`modeWing`) above the dock when tapping the drill chip.
 */
internal class SpatialDock(
  private val activity: MainActivity,
  private val session: Session,
  private val keys: () -> KeyboardSpan?,
  private val cardAtKeys: () -> Boolean,
  private val menuOpen: () -> Boolean,
  menu: () -> Unit,
  private val onDocked: () -> Unit = {}
) : StudioConsole {
  private val host: StudioHost = activity.studioHost()
  private fun button(id: Int) = activity.findViewById<View>(id)
  private val nowhere = RectF()

  private val modeControls = listOf(R.id.modeLetters to R.string.mode_letters_short, R.id.modeFinger to R.string.mode_finger,
    R.id.modeBoth to R.string.mode_both, R.id.modeRuns to R.string.mode_runs, R.id.modeBlack to R.string.mode_black,
    R.id.modeHold to R.string.mode_hold_short, R.id.modeStaff to R.string.mode_staff_short,
    R.id.modeMixed to R.string.mode_mixed_short)
    .map { (id, label) -> DockControl(activity.getString(label), button(id), nowhere, DockControl.Look.MODE, { activity.getString(label) }) }
  private val startControl = DockControl("Start", button(R.id.btnStart), nowhere, DockControl.Look.GO)
  private val songsControl = DockControl("Songs", button(R.id.studioSongs), nowhere, DockControl.Look.BRIGHT)
  private val guideControl = DockControl("Note guide", button(R.id.studioGuide), nowhere, DockControl.Look.QUIET)
  private val menuControl = DockControl("Menu", null, nowhere, DockControl.Look.QUIET,
    { activity.getString(if (menuOpen()) R.string.dock_fold else R.string.dock_more) }, menu)
  private val leaveControl = DockControl("Leave", button(R.id.studioSpace), nowhere, DockControl.Look.QUIET,
    { activity.getString(R.string.dock_leave) })
  private val pathControl = DockControl("Path", button(R.id.btnPath), nowhere, DockControl.Look.BRIGHT, { host.pathLabel() })
  val controls = modeControls + listOf(startControl, songsControl, guideControl, menuControl, leaveControl, pathControl)
  private val byName = controls.associateBy { it.name }

  private var status = ""
  private var journeySaid = ""
  private var modeOpen = false
  private var put: Pose? = null
  private var putScale = 1f
  private var atKeys = false
  private var overKeys: Pose? = null
  private var held = false
  private var byHand = false
  private var stand: PanelEntity? = null
  private var prompting = false
  private var tappedAt = -TAP_GAP_MS
  private var failure: String? = null
  override var shown = false
    private set

  var face by mutableStateOf(read())
    private set

  private val composeViews = mutableListOf<ComposeView>()

  private fun makeComposePanel(width: Float, height: Float, units: Float, name: String, pose: Pose, parent: Entity, cornerRadius: Float,
    content: @Composable () -> Unit): PanelEntity {
    val host = WatchedFrame(activity, "the console's panel \"$name\"").apply {
      setBackgroundColor(AndroidColor.TRANSPARENT)
      layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
    }
    val compose = ComposeView(activity).apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(activity))
      setViewTreeLifecycleOwner(activity)
      setViewTreeViewModelStoreOwner(activity)
      setViewTreeSavedStateRegistryOwner(activity)
      setContent {
        BoxWithConstraints(Modifier.fillMaxSize()) {
          val density = (constraints.maxWidth.toFloat() / units).takeIf { it > 0f } ?: LocalDensity.current.density
          CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
            MaterialTheme(colorScheme = DockPalette, content = content)
          }
        }
      }
    }
    composeViews += compose
    host.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    return PanelEntity.create(session, host, FloatSize2d(width, height), name, pose, parent).apply {
      this.cornerRadius = cornerRadius
      setEnabled(false)
    }
  }

  private val panel = makeComposePanel(WIDTH, HEIGHT, UNITS, "Piano trainer", Pose(), session.scene.activitySpace, .011f) {
    DockPanel(face, ::tap, ::toggleModes, ::dockHome)
  }

  private val under = makeComposePanel(UNDER_WIDTH, UNDER_HEIGHT, UNDER_UNITS, "Piano controls",
    Pose(Vector3(0f, -(HEIGHT / 2 + ORBITER_GAP + UNDER_HEIGHT / 2), ORBITER_FORWARD)), panel, UNDER_HEIGHT / 2f) {
    UnderPillBar(face, ::tap, ::cycleLength, ::cycleHands)
  }

  private val modeWing = makeComposePanel(WIDTH, WING_HEIGHT, UNITS, "Practice modes",
    Pose(Vector3(0f, HEIGHT / 2 + WING_GAP + WING_HEIGHT / 2, ORBITER_FORWARD)), panel, .010f) {
    ModeWingBar(face, ::chooseMode)
  }

  /** The note to play, and between rounds the way into one. */
  val card = KeyboardPromptView(activity).apply {
    setOnClickListener { if (shown && offersStart && takeTap()) host.startRound() }
    isClickable = false
    isFocusable = false
  }

  /** Above the console and part of it: where the console is taken, the card goes. */
  private val prompt = try {
    PanelEntity.create(session, card, FloatSize2d(CARD_WIDTH, CARD_HEIGHT), "Piano hand and note",
      Pose(Vector3(0f, HEIGHT / 2 + CARD_GAP + CARD_HEIGHT / 2, 0f)), panel).apply {
      cornerRadius = CARD_WIDTH * KeyboardPromptView.ROUND / KeyboardPromptView.W
      setEnabled(false)
    }
  } catch (e: RuntimeException) {
    close()
    throw e
  }

  private val clock = Handler(Looper.getMainLooper())
  private val watch = object : Runnable {
    override fun run() {
      sync()
      if (prompting != promptWanted) cue()
      try {
        stand?.let { settle(it) }
        failure = null
      } catch (e: RuntimeException) {
        if (failure != e.toString()) DiagLog.log("studio", "the console could not be put in its place: $e")
        failure = e.toString()
      }
      clock.postDelayed(this, WATCH_MS)
    }
  }

  init {
    try {
      val grip = MovableComponent.createSystemMovable(session, scaleInZ = false)
      grip.addMoveListener(object : EntityMoveListener {
        override fun onMoveStart(entity: Entity, initialInputRay: Ray, initialPose: Pose, initialScale: Float, initialParent: Entity) {
          held = true
        }

        override fun onMoveEnd(entity: Entity, finalInputRay: Ray, finalPose: Pose, finalScale: Float, updatedParent: Entity?) {
          held = false
          byHand = true
          DiagLog.log("studio", String.format(java.util.Locale.US, "console moved by hand to %.2f %.2f %.2f m: left there until docked",
            finalPose.translation.x, finalPose.translation.y, finalPose.translation.z))
          clock.post {
            try {
              val at = panel.getPose()
              val lean = KeyboardSpan.leaning(at.rotation)
              if (!held && at.rotation.dot(lean).let { it * it } < .9999f) panel.setPose(Pose(at.translation, lean))
            } catch (e: RuntimeException) {
              DiagLog.log("studio", "the console could not be leant back where it was put: $e")
            }
            sync()
          }
        }
      })
      panel.addComponent(grip)
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "the console cannot be moved by hand on this device: $e")
    }
    DiagLog.log("studio", "the Material mini dock is made: compact 3-CTA panel with floating pill bar and expandable mode wing")
  }

  private val moved get() = held || byHand || put?.let { (panel.getPose().translation - it.translation).length > MOVED } == true

  /** Current pose and scale of the mini dock so [StudioWindow] can unfold directly above it. */
  fun anchorPose(): Pair<Pose, Float>? = if (put != null) panel.getPose() to panel.getScale() else null

  private fun takeTap(): Boolean {
    val now = SystemClock.elapsedRealtime()
    val taps = PanelTaps.of(activity)
    if (now - tappedAt in 0 until TAP_GAP_MS || taps.stray(this)) return false
    tappedAt = now
    taps.taken(this)
    return true
  }

  fun tap(name: String): Boolean {
    if (!shown) return false
    val control = byName[name] ?: return false
    if (!control.usable || !takeTap()) return false
    DiagLog.log("studio", "console: ${control.name} tapped")
    host.uiTick(if (name == "Start") 4 else if (name == "Menu") 2 else 1)
    control.act?.invoke() ?: control.source?.performClick()
    if (menuOpen()) modeOpen = false
    sync()
    return true
  }

  fun chooseMode(name: String): Boolean {
    if (!modeOpen || !tap(name)) return false
    modeOpen = false
    sync()
    cue()
    return true
  }

  fun toggleModes() {
    if (!shown || host.roundRunning() || menuOpen() || !takeTap()) return
    modeOpen = !modeOpen
    host.uiTick(if (modeOpen) 3 else 0)
    sync()
    cue()
  }

  fun cycleLength() {
    if (!shown || host.roundRunning() || !takeTap()) return
    host.cycleRoundLength()
    host.uiTick(2)
    DiagLog.log("studio", "console: round length cycled to ${lengthText()}")
    sync()
  }

  fun cycleHands() {
    if (!shown || host.roundRunning() || host.bothHandsMode() || !takeTap()) return
    host.cycleHands()
    host.uiTick(1)
    DiagLog.log("studio", "console: hands cycled to ${handsText()}")
    sync()
  }

  private fun dockHome() {
    if (!shown || !byHand || !takeTap()) return
    if (keys() == null && !atKeys) {
      // Docking stands the console over the piano. With no keys lined up there is no piano to stand it
      // over, and its own place is where the app's window opened, well out of reach: it stays in hand.
      host.uiTick(1)
      DiagLog.log("studio", "Dock tapped with no keys lined up: the console stays where it was put")
      say(activity.getString(R.string.dock_needs_keys))
      return
    }
    host.uiTick(3)
    home()
    onDocked()
  }

  private fun shortGuideLabel(raw: String): String = when (raw) {
    activity.getString(R.string.guide_align) -> activity.getString(R.string.dock_align_short)
    activity.getString(R.string.guide_hide) -> activity.getString(R.string.dock_remove_short)
    activity.getString(R.string.guide_cancel) -> activity.getString(R.string.dock_cancel_short)
    else -> raw
  }

  private fun lengthText(): String = when (val len = host.roundLength()) {
    MainActivity.SPRINT_60 -> activity.getString(R.string.dock_length_sprint)
    0 -> activity.getString(R.string.dock_length_endless)
    else -> activity.getString(R.string.dock_length_keys, len)
  }

  private fun handsText(): String = if (host.bothHandsMode()) activity.getString(R.string.hands_both)
  else when (host.handFilter()) {
    1 -> activity.getString(R.string.hand_right_title)
    2 -> activity.getString(R.string.hand_left_title)
    else -> activity.getString(R.string.hands_both)
  }

  private fun read(): DockFace {
    val stop = activity.getString(R.string.stop)
    fun of(control: DockControl, display: String = control.text) = DockButton(
      control.name, display, control.look, control.shown, control.usable, control.checked,
      control.look == DockControl.Look.GO && control.source != null && control.text == stop)
    val modes = modeControls.filter { it.shown }.map { of(it) }
    val activeMode = modes.firstOrNull { it.checked }?.text ?: activity.getString(R.string.mode_finger)
    val running = host.roundRunning()
    val (done, goal) = host.today()
    val today = if (running && goal > 0) "$done/$goal " + activity.getString(R.string.dock_today) else ""
    val todayFraction = if (goal > 0) (done.toFloat() / goal).coerceIn(0f, 1f) else 0f
    val menu = menuOpen()
    if (menu || running) modeOpen = false
    val guideLabel = guideControl.text.let { raw -> shortGuideLabel(raw) }
    val journey = host.pathJourney()
    if (journey != journeySaid && pathControl.shown) {
      journeySaid = journey
      if (journey.isNotEmpty()) DiagLog.log("studio", "the console shows the path: step ${host.pathStepNumber()} of ${LessonPath.STEPS}, " +
        "${(host.pathProgress() * 100).toInt()}% of the way to its mark, \"$journey\"")
    }
    return DockFace(
      status = status,
      activeMode = activeMode,
      modes = modes,
      start = of(startControl),
      songs = of(songsControl),
      guide = of(guideControl, guideLabel),
      leave = of(leaveControl),
      today = today,
      todayFraction = todayFraction,
      goalMet = done >= goal,
      menuOpen = menu,
      modeOpen = modeOpen && !menu && !running,
      canDock = byHand,
      lengthLabel = lengthText(),
      lengthUsable = !running,
      handsLabel = handsText(),
      handsUsable = !running && !host.bothHandsMode(),
      path = of(pathControl),
      journey = journey,
      journeyStep = host.pathStepNumber(),
      journeyNear = host.pathProgress()
    )
  }

  private fun sync(): Boolean {
    val now = read()
    val changed = now != face
    if (changed) face = now
    val wantWing = shown && now.modeOpen
    if (modeWing.isEnabled(false) != wantWing) modeWing.setEnabled(wantWing)
    return changed
  }

  override fun home() {
    if (byHand || put != null && moved) DiagLog.log("studio", "console back in its own place")
    held = false
    byHand = false
    put = null
    modeOpen = false
    stand?.let { settle(it) }
    sync()
    cue()
  }

  override fun settle(stand: PanelEntity) {
    this.stand = stand
    if (put != null && moved) return
    val scene = session.scene
    keys()?.let { overKeys = it.standPose }
    val over = overKeys
    if (over != null && (keys() != null || atKeys)) {
      place(scene.perceptionSpace.transformPoseTo(over, scene.activitySpace), 1f, true)
    } else if (put == null) {
      val (at, scale) = try {
        stand.getPose(Space.ACTIVITY) to stand.getScale(Space.ACTIVITY)
      } catch (e: IllegalStateException) {
        stand.getPose() to stand.getScale()
      }
      val down = stand.size.height / 2 + STAND_GAP + HEIGHT / 2
      place(Pose(at.translation + at.rotation * Vector3(0f, -down * scale, STAND_NEARER * scale), at.rotation), scale, false)
    }
  }

  private fun place(at: Pose, scale: Float, keys: Boolean) {
    val was = put
    if (was != null && atKeys == keys && putScale == scale && (was.translation - at.translation).length < SAME &&
      was.rotation.dot(at.rotation).let { it * it } > .9999f) return
    panel.setPose(at)
    panel.setScale(scale)
    put = at
    putScale = scale
    if (atKeys != keys || !shown) DiagLog.log("studio", "console " + (if (keys) "over the back of the piano" else "where the app's window was") +
      String.format(java.util.Locale.US, ": %.2f %.2f %.2f m, scale %.2f", at.translation.x, at.translation.y, at.translation.z, scale))
    atKeys = keys
  }

  override fun say(text: String) {
    status = text
    sync()
  }

  private val promptWanted get() = shown && !cardAtKeys() && !menuOpen() && !modeOpen

  override fun cue() {
    val wanted = promptWanted
    if (wanted) {
      val asked = host.keyboardPrompt()
      val between = !host.roundRunning()
      card.apply {
        if (asked != null) {
          display(asked)
        } else if (between) {
          val summary = host.roundSummary()
          display(if (summary == null) KeyboardNotice(KeyboardNotice.Badge.PLAY, activity.getString(R.string.dock_card_ready),
            activity.getString(R.string.dock_card_ready_detail), KeyboardNotice.Tone.GOOD)
          else KeyboardNotice(KeyboardNotice.Badge.PLAY, summary[0], summary[1], KeyboardNotice.Tone.GOOD))
        }
        progress(host.roundDone(), if (between || host.roundLength() < 0) 0 else host.roundLength())
        sprint(if (between) 0 else host.sprintLeftSeconds(), if (between || host.roundLength() >= 0) 0 else -host.roundLength())
        if (between) {
          result(null, false)
          momentum(0, 0)
        }
        offerHint(false)
        offerStart(between)
      }
    }
    if (wanted == prompting) return
    prompting = wanted
    prompt.setEnabled(wanted)
  }

  override fun answered(right: Boolean, time: String?, quick: Boolean) {
    if (!prompting) return
    if (right) {
      card.result(time, quick)
      card.right()
    } else {
      card.wrong()
    }
  }

  override fun coach(momentum: Int, of: Int, cheer: String?) {
    if (!prompting) return
    card.momentum(momentum, of)
    if (cheer != null) card.cheer(cheer)
  }

  override fun sprint(left: Int, total: Int) {
    card.sprint(left, total)
  }

  override fun notAsAsked(words: String, again: Boolean) { if (prompting) card.wrongHand(words, again) }

  override fun show(show: Boolean) {
    if (show == shown) {
      if (show) {
        sync()
        cue()
      }
      return
    }
    clock.removeCallbacks(watch)
    if (!show) {
      shown = false
      modeOpen = false
      modeWing.setEnabled(false)
    }
    panel.setEnabled(show)
    under.setEnabled(show)
    shown = show
    sync()
    cue()
    if (show) watch.run()
  }

  override fun close() {
    clock.removeCallbacks(watch)
    shown = false
    prompting = false
    modeOpen = false
    for (view in composeViews) {
      try {
        view.disposeComposition()
        view.setViewTreeLifecycleOwner(null)
        view.setViewTreeViewModelStoreOwner(null)
        view.setViewTreeSavedStateRegistryOwner(null)
        (view.parent as? ViewGroup)?.let { host ->
          host.removeView(view)
          host.setViewTreeLifecycleOwner(null)
          host.setViewTreeViewModelStoreOwner(null)
          host.setViewTreeSavedStateRegistryOwner(null)
        }
      } catch (_: Throwable) { }
    }
    composeViews.clear()
    for (entity in listOf(prompt, modeWing, under, panel)) {
      try { entity.parent = null } catch (e: RuntimeException) { DiagLog.log("studio", "console already unavailable: $e") }
    }
  }

  companion object {
    const val UNITS = 720f
    const val PANEL_UNITS = 222f
    const val UNDER_UNITS = 704f
    const val UNDER_PANEL_UNITS = 88f
    const val WING_PANEL_UNITS = 88f
    const val WIDTH = .360f
    const val HEIGHT = WIDTH * PANEL_UNITS / UNITS
    const val UNDER_WIDTH = WIDTH * UNDER_UNITS / UNITS
    const val UNDER_HEIGHT = WIDTH * UNDER_PANEL_UNITS / UNITS
    const val WING_HEIGHT = WIDTH * WING_PANEL_UNITS / UNITS
    const val ORBITER_GAP = .012f
    const val ORBITER_FORWARD = .012f
    const val WING_GAP = .012f
    /** Physical millimetres represented by one Compose dp across the mini dock's panels. */
    const val MM_PER_DP = WIDTH * 1000f / UNITS
    /** Seated player's eye-to-dock distance at the piano (eyes 30 cm in front, 37 cm above keys). */
    val READING_DISTANCE_M = hypot(.30f + KeyboardSpan.STAND_BACK, .37f - KeyboardSpan.STAND_UP)
    /** Android XR angular scale: 1 dp = 0.868 mm per metre of viewing distance. */
    const val XR_MM_PER_DP_PER_M = .868f
    /** Minimum interactive target size in Android XR guidelines. */
    const val MIN_TARGET_DP = 56f
    /** Minimum physical target size in millimetres for a 56 dp XR target at [distanceM] metres. */
    fun minTargetMm(distanceM: Float = READING_DISTANCE_M): Float = MIN_TARGET_DP * XR_MM_PER_DP_PER_M * distanceM
    /** Wider than the card at the keys, which is read from half a metre: this one may be read from across the room. */
    const val CARD_WIDTH = .200f
    const val CARD_HEIGHT = CARD_WIDTH * KeyboardPromptView.H / KeyboardPromptView.W
    const val CARD_GAP = .010f
    const val TAP_GAP_MS = 350L
    private const val WATCH_MS = 250L
    private const val MOVED = .02f
    private const val SAME = .004f
    const val STAND_GAP = .012f
    const val STAND_NEARER = .040f
  }
}

private val BRIGHT = Color(126, 222, 255)
private val QUIET = Color(189, 196, 241)
private val GO = Color(96, 232, 176)
private val GOLD = Color(255, 201, 71)
private val DARK = Color(SongLandscape.INK)

/** On optical displays the edge has to outline the entire surface on its own. */
private val DockPalette = darkColorScheme(
  primary = GO, onPrimary = Color(0, 40, 30), primaryContainer = Color(7, 64, 52), onPrimaryContainer = Color.White,
  secondary = BRIGHT, onSecondary = Color(0, 40, 46), secondaryContainer = Color(56, 46, 20), onSecondaryContainer = Color.White,
  tertiary = GOLD, surface = DARK, onSurface = Color.White, surfaceVariant = Color(25, 30, 57), onSurfaceVariant = QUIET,
  surfaceContainer = DARK, surfaceContainerLow = DARK, surfaceContainerHigh = Color(14, 39, 65), outline = QUIET, outlineVariant = Color(90, 194, 212))


/** Small silhouettes read above a real keyboard, even when two accent colours wash out to white. */
private enum class Mark { LETTER, FINGER, RIGHT, LEFT, BOTH, RUN, BLACK, HOLD, STAFF, MIXED, LENGTH, EXIT, DOCK }

@Composable
private fun drillMark(label: String): Mark = when (label) {
  stringResource(R.string.mode_finger) -> Mark.FINGER
  stringResource(R.string.mode_both) -> Mark.BOTH
  stringResource(R.string.mode_runs) -> Mark.RUN
  stringResource(R.string.mode_black) -> Mark.BLACK
  stringResource(R.string.mode_hold_short), stringResource(R.string.mode_hold) -> Mark.HOLD
  stringResource(R.string.mode_staff_short), stringResource(R.string.mode_staff) -> Mark.STAFF
  stringResource(R.string.mode_mixed_short), stringResource(R.string.mode_mixed) -> Mark.MIXED
  else -> Mark.LETTER
}

@Composable
private fun DockMark(mark: Mark, ink: Color, edge: Int = 22) {
  Canvas(Modifier.size(edge.dp)) {
    scale(size.width / 24f, pivot = Offset.Zero) {
      fun line(x: Float, y: Float, ex: Float, ey: Float, width: Float = 2.4f) {
        drawLine(ink, Offset(x, y), Offset(ex, ey), width, StrokeCap.Round)
      }
      fun hand(x: Float, direction: Float, s: Float) {
        val height = if (s < 1f) .7f else 1f
        fun finger(u: Float, top: Float) = line(x + u * s * direction, 18f - top * height,
          x + u * s * direction, 16f, 2.9f * s)
        finger(-4f, 14f)
        finger(0f, 16f)
        finger(4f, 14f)
        finger(8f, 11f)
        line(x - 5f * direction * s, 18f, x - 10f * direction * s, 18f - 7f * height, 3.2f * s)
        drawRoundRect(ink, Offset(x + (direction * 2 - 7.5f) * s, 18f - 6f * height),
          Size(15f * s, 10f * height), CornerRadius(4f * s))
      }
      when (mark) {
        Mark.LETTER -> {
          line(4f, 20f, 11.5f, 4f, 3f)
          line(12.5f, 4f, 20f, 20f, 3f)
          line(7f, 14f, 17f, 14f, 3f)
        }
        // A fingertip tapping a key describes the drill without suggesting a particular hand.
        Mark.FINGER -> {
          drawCircle(ink, 5.8f, Offset(12f, 7f), style = Stroke(1.8f))
          line(12f, 7f, 12f, 15f, 5.6f)
          line(4f, 20f, 20f, 20f, 3.4f)
        }
        Mark.RIGHT -> hand(12f, 1f, 1f)
        Mark.LEFT -> hand(12f, -1f, 1f)
        Mark.BOTH -> {
          hand(5f, -1f, .5f)
          hand(19f, 1f, .5f)
        }
        Mark.RUN -> for (i in 0..3) {
          val x = 4.5f + 5f * i
          val y = 17f - 4f * i
          line(x, y, x, 20f, 3f)
        }
        Mark.BLACK -> {
          drawRoundRect(ink, Offset(1.5f, 3f), Size(21f, 18f), CornerRadius(2.5f))
          for (x in 8..16 step 8) {
            drawLine(DARK, Offset(x.toFloat(), 3f), Offset(x.toFloat(), 13f), 4f)
            drawLine(DARK, Offset(x.toFloat(), 13f), Offset(x.toFloat(), 21f), 1.5f)
          }
        }
        Mark.HOLD -> {
          // One finger pinned down on the key beside a second finger striking.
          drawCircle(ink, 3.4f, Offset(7f, 13.5f))
          line(7f, 5f, 7f, 13.5f, 3.2f)
          drawCircle(ink, 4.6f, Offset(17f, 7f), style = Stroke(1.8f))
          line(17f, 7f, 17f, 14.5f, 3.2f)
          line(3f, 20f, 21f, 20f, 3.2f)
        }
        Mark.STAFF -> {
          // Three lines of a staff with a note sitting on the middle one.
          line(2f, 6f, 22f, 6f, 1.6f)
          line(2f, 12f, 22f, 12f, 1.6f)
          line(2f, 18f, 22f, 18f, 1.6f)
          drawCircle(ink, 3.6f, Offset(13f, 12f))
        }
        Mark.MIXED -> {
          // Interleaved crossing arrows representing mixed review across learned drills.
          line(3f, 7f, 8f, 7f, 2.3f)
          line(8f, 7f, 16f, 17f, 2.3f)
          line(16f, 17f, 21f, 17f, 2.3f)
          line(17.5f, 13.5f, 21f, 17f, 2.2f)
          line(17.5f, 20.5f, 21f, 17f, 2.2f)
          line(3f, 17f, 8f, 17f, 2.3f)
          line(8f, 17f, 16f, 7f, 2.3f)
          line(16f, 7f, 21f, 7f, 2.3f)
          line(17.5f, 3.5f, 21f, 7f, 2.2f)
          line(17.5f, 10.5f, 21f, 7f, 2.2f)
        }
        Mark.LENGTH -> {
          drawCircle(ink, 8f, Offset(12f, 14f), style = Stroke(2.3f))
          line(10f, 2f, 14f, 2f)
          line(12f, 14f, 15f, 11f)
          line(18f, 8f, 20f, 6f)
        }
        Mark.EXIT -> {
          line(10f, 3f, 3f, 3f)
          line(3f, 3f, 3f, 21f)
          line(3f, 21f, 10f, 21f)
          line(10f, 12f, 21f, 12f)
          line(16f, 7f, 21f, 12f)
          line(16f, 17f, 21f, 12f)
        }
        Mark.DOCK -> {
          line(3f, 16f, 3f, 21f)
          line(3f, 21f, 21f, 21f)
          line(21f, 16f, 21f, 21f)
          line(12f, 3f, 12f, 15f)
          line(7f, 10f, 12f, 15f)
          line(17f, 10f, 12f, 15f)
        }
      }
    }
  }
}

/** A meter has no outline to tap. Its text stays on a dark field as the day's count grows. */
@Composable
private fun DailyMeter(face: DockFace, modifier: Modifier) {
  val tint = if (face.goalMet) GOLD else GO
  Column(modifier.padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center) {
    Text(face.today, color = if (face.goalMet) GOLD else Color.White, fontSize = 16.sp,
      fontWeight = FontWeight.Bold, maxLines = 1)
    Spacer(Modifier.height(5.dp))
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
      val r = size.height * .5f
      val start = Offset(r, r)
      val end = Offset(size.width - r, r)
      drawLine(QUIET.copy(alpha = .42f), start, end, r, StrokeCap.Round)
      if (face.todayFraction > 0f) {
        val head = Offset(r + (size.width - 2 * r) * face.todayFraction.coerceIn(0f, 1f), r)
        drawLine(tint, start, head, r, StrokeCap.Round)
        drawCircle(tint, r, head)
        drawCircle(Color.White, r * .5f, head)
      }
    }
  }
}

@Composable
internal fun DockPanel(face: DockFace, tap: (String) -> Unit, toggleModes: () -> Unit, dockHome: () -> Unit) {
  Surface(
    Modifier.fillMaxSize().semantics { contentDescription = face.status },
    color = Color.Transparent,
    border = BorderStroke(2.dp, BRIGHT),
    shape = RoundedCornerShape(22.dp)
  ) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DARK, DARK, Color(19, 34, 65))))) {
      Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 9.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.fillMaxWidth().height(60.dp)) {
          Surface(
            onClick = toggleModes,
            enabled = face.lengthUsable,
            modifier = Modifier.align(Alignment.CenterStart).height(60.dp).widthIn(min = 128.dp).testTag("dock_mode_toggle"),
            color = if (face.modeOpen) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(2.5.dp, (if (face.modeOpen) BRIGHT else GOLD).copy(alpha = if (face.lengthUsable) 1f else .4f)),
            shape = RoundedCornerShape(30.dp)
          ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
              DockMark(drillMark(face.activeMode), if (face.start.stopping) GO else GOLD, 21)
              Spacer(Modifier.width(8.dp))
              Text(face.activeMode, color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
              Spacer(Modifier.width(4.dp))
              Icon(
                if (face.modeOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = BRIGHT.copy(alpha = if (face.lengthUsable) 1f else .4f)
              )
            }
          }
          // Keep the handle in the same place during play, free of extra scenery.
          val pathShown = face.path.shown && face.path.text.isNotEmpty()
          // The step to be on takes the room the scenery had: the handle stays, between the two.
          Box(Modifier.align(Alignment.Center).width(if (pathShown) 56.dp else 300.dp).height(60.dp), contentAlignment = Alignment.Center) {
            if (!face.start.stopping && !pathShown) {
              Box(Modifier.fillMaxSize().drawWithCache {
                val vista = MountainVista(DARK.toArgb(), night = true, dock = true)
                onDrawBehind {
                  drawIntoCanvas {
                    val canvas = it.nativeCanvas
                    canvas.withScale(size.width / 360f, size.height / 180f) { vista.draw(this) }
                  }
                }
              })
            }
            Box(Modifier.align(if (face.start.stopping) Alignment.Center else Alignment.BottomCenter)
              .width(56.dp).height(5.dp).background(BRIGHT, CircleShape))
          }
          if (pathShown) {
            Surface(
              onClick = { tap(face.path.name) },
              enabled = face.path.usable,
              modifier = Modifier.align(Alignment.CenterEnd).padding(end = if (face.canDock) 132.dp else 0.dp).height(60.dp)
                .widthIn(min = 128.dp, max = if (face.canDock) 176.dp else 300.dp).testTag("dock_path"),
              color = MaterialTheme.colorScheme.primaryContainer,
              border = BorderStroke(2.5.dp, GO.copy(alpha = if (face.path.usable) 1f else .4f)),
              shape = RoundedCornerShape(30.dp)
            ) {
              Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(22.dp), tint = GO)
                Spacer(Modifier.width(4.dp))
                // The lesson over the drill: which lesson this is has to be readable without opening anything.
                Column(horizontalAlignment = Alignment.Start) {
                  val lines = face.path.text.split('\n')
                  if (lines.size > 1) {
                    Text(lines[0], color = GO, fontSize = 12.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                  }
                  Text(lines.last(), color = Color.White, fontSize = 15.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    softWrap = false, overflow = TextOverflow.Ellipsis)
                }
              }
            }
          }
          if (face.canDock) {
            Surface(
              onClick = dockHome,
              modifier = Modifier.align(Alignment.CenterEnd).height(60.dp).widthIn(min = 104.dp).testTag("dock_home"),
              color = MaterialTheme.colorScheme.surfaceVariant,
              border = BorderStroke(2.dp, BRIGHT),
              shape = RoundedCornerShape(30.dp)
            ) {
              Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                DockMark(Mark.DOCK, BRIGHT, 20)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.dock_back_to_keys), color = BRIGHT, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
              }
            }
          }
        }
        // Under the status, where the player is on the path and what is still needed: there whenever the step is offered.
        val journey = if (face.path.shown && face.path.text.isNotEmpty() && face.journeyStep > 0) face.journey else ""
        val said = stringResource(R.string.path_journey_description, face.journeyStep.toString(), face.journeySteps.toString(), journey)
        Column(Modifier.fillMaxWidth().height(62.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
          if (face.status.isNotEmpty()) Text(
            face.status,
            color = Color(228, 237, 255),
            fontSize = 16.5.sp,
            lineHeight = 19.5.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = if (journey.isEmpty()) 3 else 1,
            overflow = TextOverflow.Ellipsis
          )
          // A game is being played: the path is marks to glance at, not a sentence. One mark for each step,
          // the one being worked on a bar that fills as it nears its mark, and the two numbers beside it.
          if (journey.isNotEmpty()) Row(Modifier.padding(top = 5.dp).semantics(mergeDescendants = true) { contentDescription = said },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (step in 1..face.journeySteps) {
              when {
                step < face.journeyStep -> Box(Modifier.size(13.dp).background(GO, CircleShape))
                step == face.journeyStep -> Box(Modifier.width(96.dp).height(15.dp).border(2.dp, GO, CircleShape).padding(3.dp)) {
                  Box(Modifier.fillMaxHeight().fillMaxWidth(face.journeyNear.coerceIn(.04f, 1f)).background(GOLD, CircleShape))
                }
                else -> Box(Modifier.size(13.dp).border(2.dp, BRIGHT.copy(alpha = .75f), CircleShape))
              }
            }
            Spacer(Modifier.width(7.dp))
            Text(journey, color = Color.White, fontSize = 16.5.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.Bold, maxLines = 1,
              softWrap = false, overflow = TextOverflow.Ellipsis)
          }
        }
        Row(Modifier.fillMaxWidth().height(62.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
          if (face.start.shown) {
            if (face.start.stopping) {
              FilledTonalButton(
                onClick = { tap(face.start.name) },
                modifier = Modifier.weight(1.25f).height(62.dp).testTag("dock_start"),
                shape = RoundedCornerShape(19.dp),
                enabled = face.start.usable,
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(36, 56, 66), contentColor = Color.White),
                border = BorderStroke(2.5.dp, QUIET)
              ) {
                Box(Modifier.size(30.dp).background(QUIET.copy(alpha = .23f), CircleShape), contentAlignment = Alignment.Center) {
                  Box(Modifier.size(13.dp).background(Color.White, RoundedCornerShape(2.dp)))
                }
                Spacer(Modifier.width(9.dp))
                Text(face.start.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
              }
            } else {
              Button(
                onClick = { tap(face.start.name) },
                modifier = Modifier.weight(1.25f).height(62.dp).testTag("dock_start"),
                shape = RoundedCornerShape(19.dp),
                enabled = face.start.usable,
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Color.White),
                border = BorderStroke(2.5.dp, if (face.start.usable) GO else QUIET.copy(alpha = .4f))
              ) {
                Box(Modifier.size(32.dp).background(GO.copy(alpha = .22f), CircleShape), contentAlignment = Alignment.Center) {
                  Icon(Icons.Filled.PlayArrow, null, Modifier.size(26.dp), tint = if (face.start.usable) GO else QUIET)
                }
                Spacer(Modifier.width(9.dp))
                Text(face.start.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
              }
            }
          }
          if (face.songs.shown) {
            OutlinedButton(
              onClick = { tap(face.songs.name) },
              modifier = Modifier.weight(1f).height(62.dp).testTag("dock_songs"),
              shape = RoundedCornerShape(19.dp),
              enabled = face.songs.usable,
              contentPadding = PaddingValues(horizontal = 12.dp),
              colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = Color.White),
              border = BorderStroke(2.5.dp, BRIGHT.copy(alpha = if (face.songs.usable) 1f else .4f))
            ) {
              Icon(painterResource(R.drawable.ic_melody), null, Modifier.size(24.dp), tint = if (face.songs.usable) BRIGHT else QUIET.copy(alpha = .4f))
              Spacer(Modifier.width(8.dp))
              Text(face.songs.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
          } else if (face.today.isNotEmpty()) {
            DailyMeter(face, Modifier.weight(1f).height(62.dp))
          }
          if (face.guide.shown) {
            OutlinedButton(
              onClick = { tap(face.guide.name) },
              modifier = Modifier.weight(1.05f).height(62.dp).testTag("dock_guide"),
              shape = RoundedCornerShape(19.dp),
              enabled = face.guide.usable,
              contentPadding = PaddingValues(horizontal = 12.dp),
              colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = Color.White, disabledContentColor = QUIET.copy(alpha = .7f)),
              border = BorderStroke(2.5.dp, QUIET.copy(alpha = if (face.guide.usable) 1f else .4f))
            ) {
              Icon(painterResource(R.drawable.ic_piano), null, Modifier.size(24.dp), tint = if (face.guide.usable) QUIET else QUIET.copy(alpha = .4f))
              Spacer(Modifier.width(8.dp))
              Text(face.guide.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PillGroupDivider() {
  Box(Modifier.width(32.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
    Box(Modifier.width(2.dp).height(34.dp).background(BRIGHT.copy(alpha = .45f), CircleShape))
  }
}

@Composable
internal fun UnderPillBar(face: DockFace, tap: (String) -> Unit, cycleLength: () -> Unit, cycleHands: () -> Unit) {
  Surface(
    Modifier.fillMaxSize(),
    color = Color.Transparent,
    border = BorderStroke(2.dp, BRIGHT),
    shape = RoundedCornerShape(44.dp)
  ) {
    Box(Modifier.fillMaxSize().background(DARK, RoundedCornerShape(44.dp))) {
      Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
          onClick = { tap("Menu") },
          modifier = Modifier.weight(1.10f).height(64.dp).testTag("dock_menu"),
          contentPadding = PaddingValues(horizontal = 12.dp),
          colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (face.menuOpen) MaterialTheme.colorScheme.secondaryContainer else Color(12, 38, 48),
            contentColor = Color.White),
          border = BorderStroke(if (face.menuOpen) 3.dp else 2.5.dp, if (face.menuOpen) GOLD else BRIGHT)
        ) {
          Icon(Icons.Filled.Menu, null, Modifier.size(20.dp), tint = if (face.menuOpen) GOLD else Color.White)
          Spacer(Modifier.width(6.dp))
          Text(if (face.menuOpen) stringResource(R.string.dock_fold) else stringResource(R.string.dock_more),
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
          Spacer(Modifier.width(3.dp))
          Icon(if (face.menuOpen) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
            null, Modifier.size(18.dp), tint = if (face.menuOpen) GOLD else BRIGHT)
        }
        PillGroupDivider()
        OutlinedButton(
          onClick = cycleLength,
          modifier = Modifier.weight(1.00f).height(64.dp).testTag("dock_length"),
          enabled = face.lengthUsable,
          contentPadding = PaddingValues(horizontal = 10.dp),
          colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = Color.White, disabledContentColor = QUIET.copy(alpha = .72f)),
          border = BorderStroke(2.dp, QUIET.copy(alpha = if (face.lengthUsable) 1f else .4f))
        ) {
          DockMark(Mark.LENGTH, if (face.lengthUsable) BRIGHT else QUIET.copy(alpha = .6f))
          Spacer(Modifier.width(7.dp))
          Text(face.lengthLabel, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        Spacer(Modifier.width(28.dp))
        OutlinedButton(
          onClick = cycleHands,
          modifier = Modifier.weight(1.05f).height(64.dp).testTag("dock_hands"),
          enabled = face.handsUsable,
          contentPadding = PaddingValues(horizontal = 10.dp),
          colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = Color.White, disabledContentColor = QUIET.copy(alpha = .72f)),
          border = BorderStroke(2.dp, QUIET.copy(alpha = if (face.handsUsable) 1f else .4f))
        ) {
          val hand = when (face.handsLabel) {
            stringResource(R.string.hand_left_title) -> Mark.LEFT
            stringResource(R.string.hand_right_title) -> Mark.RIGHT
            else -> Mark.BOTH
          }
          DockMark(hand, if (face.handsUsable) BRIGHT else QUIET.copy(alpha = .6f), 25)
          Spacer(Modifier.width(7.dp))
          Text(face.handsLabel, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PillGroupDivider()
        OutlinedButton(
          onClick = { tap("Leave") },
          modifier = Modifier.weight(.85f).height(64.dp).testTag("dock_leave"),
          enabled = face.leave.usable,
          contentPadding = PaddingValues(horizontal = 10.dp),
          colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = Color.White, disabledContentColor = QUIET.copy(alpha = .72f)),
          border = BorderStroke(2.dp, QUIET.copy(alpha = if (face.leave.usable) 1f else .4f))
        ) {
          DockMark(Mark.EXIT, if (face.leave.usable) QUIET else QUIET.copy(alpha = .6f), 21)
          Spacer(Modifier.width(7.dp))
          Text(face.leave.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
      }
    }
  }
}

@Composable
internal fun ModeWingBar(face: DockFace, choose: (String) -> Unit) {
  Surface(
    Modifier.fillMaxSize(),
    color = Color.Transparent,
    border = BorderStroke(2.dp, BRIGHT),
    shape = RoundedCornerShape(20.dp)
  ) {
    Box(Modifier.fillMaxSize().background(DARK, RoundedCornerShape(20.dp))) {
      Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        for (button in face.modes) {
          if (!button.shown) continue
          FilterChip(
            selected = button.checked,
            onClick = { choose(button.name) },
            label = {
              Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                DockMark(drillMark(button.text), if (button.checked) GOLD else BRIGHT, 23)
                Spacer(Modifier.height(2.dp))
                Text(button.text, fontSize = 14.sp, maxLines = 1, softWrap = false,
                  overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                  fontWeight = if (button.checked) FontWeight.Bold else FontWeight.Medium)
              }
            },
            shape = RoundedCornerShape(if (button.checked) 24.dp else 14.dp),
            modifier = Modifier.weight(1f).height(64.dp).testTag("dock_mode_${button.name}"),
            enabled = button.usable,
            colors = FilterChipDefaults.filterChipColors(
              containerColor = MaterialTheme.colorScheme.surfaceVariant,
              labelColor = Color.White,
              selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
              selectedLabelColor = Color.White),
            border = FilterChipDefaults.filterChipBorder(
              enabled = button.usable,
              selected = button.checked,
              borderColor = QUIET,
              selectedBorderColor = GOLD,
              borderWidth = 2.dp,
              selectedBorderWidth = 3.dp)
          )
        }
      }
    }
  }
}
