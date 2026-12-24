package com.pianoreflex.trainer

import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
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
internal class DockControl(val name: String, val source: View?, val label: (() -> String)? = null, val act: (() -> Unit)? = null) {
  val shown get() = source == null ||
    generateSequence(source) { it.parent as? View }.takeWhile { it.id != android.R.id.content }.all { it.visibility == View.VISIBLE }
  val usable get() = shown && source?.isEnabled != false
  val checked get() = (source as? Checkable)?.isChecked == true
  val text get() = label?.invoke() ?: (source as? TextView)?.text?.toString()?.takeIf { it.isNotEmpty() } ?: source?.contentDescription?.toString() ?: ""
}

/**
 * The console over the player's piano, or under the app's window until the keys are found: a strip that is
 * always there, and over it a card that says where the player is on the path and has one thing to press.
 *
 * - The strip ([panel]) holds what is seldom wanted: the app's own window, lining the keys up, the day's
 *   count, and the way out. During a round it holds Stop and how far the round has come, and nothing else.
 * - The card ([cardPanel]) makes way for the note to play when there is no card at the keys to show it on, and
 *   for the app's own window, which opens where the card stands.
 */
internal class SpatialDock(
  private val activity: MainActivity,
  private val session: Session,
  private val keys: () -> KeyboardSpan?,
  private val cardAtKeys: () -> Boolean,
  private val menuOpen: () -> Boolean,
  menu: () -> Unit,
  private val onDocked: () -> Unit = {}
) {
  private val host: StudioHost = activity.studioHost()
  private fun button(id: Int) = activity.findViewById<View>(id)

  private val drillControls = listOf(R.id.modeLetters to R.string.mode_letters_short, R.id.modeFinger to R.string.mode_finger,
    R.id.modeBoth to R.string.mode_both, R.id.modeRuns to R.string.mode_runs, R.id.modeBlack to R.string.mode_black,
    R.id.modeHold to R.string.mode_hold_short, R.id.modeStaff to R.string.mode_staff_short,
    R.id.modeMixed to R.string.mode_mixed_short)
    .map { (id, label) -> DockControl(activity.getString(label), button(id), { activity.getString(label) }) }
  private val startControl = DockControl("Start", button(R.id.btnStart))
  private val pathControl = DockControl("Path", button(R.id.btnPath))
  private val songsControl = DockControl("Songs", button(R.id.studioSongs))
  private val guideControl = DockControl("Note guide", button(R.id.studioGuide))
  private val menuControl = DockControl("Menu", null, act = menu)
  private val leaveControl = DockControl("Leave", button(R.id.studioSpace), { activity.getString(R.string.dock_leave) })
  val controls = drillControls + listOf(startControl, pathControl, songsControl, guideControl, menuControl, leaveControl)
  private val byName = controls.associateBy { it.name }

  private var notice = ""
  private var journeySaid = ""
  private var page = Page.HOME
  /** The card offers the step of the path to be on, until a drill is picked by hand. */
  private var byPath = true
  /** The last round's result, once the player has gone on to something else and it is no longer news. */
  private var seen: RoundResult? = null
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
  var shown = false
    private set

  var face by mutableStateOf(read())
    private set

  private val composeViews = mutableListOf<ComposeView>()

  private fun makePanel(height: Float, name: String, pose: Pose, parent: Entity, content: @Composable () -> Unit): PanelEntity {
    val host = FrameLayout(activity).apply {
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
          val density = (constraints.maxWidth / UNITS).takeIf { it > 0f } ?: LocalDensity.current.density
          CompositionLocalProvider(LocalDensity provides Density(density, 1f)) { StudioTheme(content) }
        }
      }
    }
    composeViews += compose
    host.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    return PanelEntity.create(session, host, FloatSize2d(WIDTH, height), name, pose, parent).apply {
      cornerRadius = 0f
      setEnabled(false)
    }
  }

  private val actions = ConsoleActions(::tap, ::open, ::chooseDrill, ::backToPath, ::cycleLength, ::cycleHands, ::dockHome)

  private val panel = makePanel(STRIP_HEIGHT, "Piano controls", Pose(), session.scene.activitySpace) { ConsoleStrip(face, actions) }

  private val cardPanel = makePanel(CARD_HEIGHT, "Piano trainer", Pose(Vector3(0f, CARD_UP, CARD_FORWARD)), panel) { HomeCard(face, actions) }

  /** The note to play, where the card was, for as long as there is no card at the keys to show it on. */
  val card = KeyboardPromptView(activity).apply {
    isClickable = false
    isFocusable = false
  }

  private val prompt = try {
    PanelEntity.create(session, card, FloatSize2d(PROMPT_WIDTH, PROMPT_HEIGHT), "Piano hand and note",
      Pose(Vector3(0f, STRIP_HEIGHT / 2 + GAP + PROMPT_HEIGHT / 2, CARD_FORWARD)), panel).apply {
      cornerRadius = PROMPT_WIDTH * KeyboardPromptView.ROUND / KeyboardPromptView.W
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
      cue()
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
  /** The card has folded away. Its panel goes after it, so that nothing unseen is in the way of the pointer. */
  private val putCardAway = Runnable { if (!cardWanted) cardPanel.setEnabled(false) }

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
    DiagLog.log("studio", "the console is made: a card with the step to be on, over a strip")
  }

  private val moved get() = held || byHand || put?.let { (panel.getPose().translation - it.translation).length > MOVED } == true

  /** Where the strip is and at what scale, so that [StudioWindow] can unfold directly above it. */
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
    host.uiTick(if (name == "Start" || name == "Path") 4 else if (name == "Menu") 2 else 1)
    if (name == "Start" || name == "Path") page = Page.HOME
    control.act?.invoke() ?: control.source?.performClick()
    sync()
    cue()
    return true
  }

  fun open(to: Page) {
    if (!shown || !face.cardUp || page == to || !takeTap()) return
    page = to
    seen = host.roundResult()
    host.uiTick(if (to == Page.HOME) 0 else 3)
    sync()
  }

  /** Puts a drill on the card. The step of the path is a drill too: picking that one is going back to the path. */
  fun chooseDrill(name: String): Boolean {
    if (page != Page.DRILLS || !tap(name)) return false
    byPath = pathControl.usable && byName[name]?.source?.id == host.pathButton()
    page = Page.HOME
    seen = host.roundResult()
    sync()
    return true
  }

  fun backToPath() {
    if (!shown || !takeTap()) return
    byPath = true
    seen = host.roundResult()
    host.uiTick(1)
    DiagLog.log("studio", "console: back to the path")
    sync()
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
    fun of(control: DockControl, display: String = control.text) =
      DockButton(control.name, display, control.shown, control.usable, control.checked)
    val running = host.roundRunning()
    val menu = menuOpen()
    if (menu || running) page = Page.HOME
    val step = host.pathStepNumber()
    // While a round runs the way to the path is not offered, but that does not take the player off it.
    val onPath = byPath && step > 0 && (running || pathControl.usable)
    val journey = host.pathJourney()
    if (journey != journeySaid && !running) {
      journeySaid = journey
      if (journey.isNotEmpty()) DiagLog.log("studio", "the console shows the path: step $step of ${LessonPath.STEPS}, " +
        "${(host.pathProgress() * 100).toInt()}% of the way to its mark, \"$journey\"")
    }
    val result = host.roundResult().takeIf { it !== seen }
    val said = result?.let { roundWords(activity.resources, it, host.pathName()) }
    val length = host.roundLength()
    val (today, goal) = host.today()
    return DockFace(
      page = page,
      running = running,
      menuOpen = menu,
      canDock = byHand,
      notice = notice.ifEmpty {
        when {
          running -> ""
          !host.midiConnected() -> activity.getString(R.string.say_connect)
          keys() == null && !host.guideDismissed() -> activity.getString(R.string.say_find_keys)
          else -> ""
        }
      },
      kicker = said?.first ?: if (onPath) activity.getString(R.string.home_step, host.pathLesson(), step, LessonPath.STEPS)
        else activity.getString(R.string.home_free),
      title = said?.second ?: if (onPath) host.pathName() else host.drillName(),
      line = said?.third ?: if (onPath) journey else activity.getString(R.string.home_free_line, lengthText(), activity.getString(when {
          host.bothHandsMode() || host.handFilter() == 0 -> R.string.home_hands_both
          host.handFilter() == 1 -> R.string.home_hand_right
          else -> R.string.home_hand_left
        })),
      won = result != null && (result.reached > 0 || result.best),
      step = step,
      near = host.pathProgress(),
      byPath = onPath,
      play = DockButton(if (onPath) "Path" else "Start", activity.getString(when {
        result == null -> R.string.home_play
        result.reached > 0 && onPath -> R.string.home_next_step
        else -> R.string.home_again
      }), usable = if (onPath) pathControl.usable else startControl.usable),
      again = result != null && result.reached == 0,
      songs = of(songsControl),
      guide = of(guideControl, shortGuideLabel(guideControl.text)),
      leave = of(leaveControl),
      back = if (!onPath && step > 0) activity.getString(R.string.home_back_to_step, step) else "",
      mark = markOf(host.drillMode()),
      drills = drillControls.filter { it.shown }.map { control ->
        val mode = drillControls.indexOf(control).let { if (it < StatsStore.MODES) it else MIXED_DRILL }
        DrillTile(of(control), markOf(mode), step > 0 && control.source?.id == host.pathButton())
      },
      lengthLabel = lengthText(),
      handsLabel = handsText(),
      handsUsable = !host.bothHandsMode(),
      done = host.roundDone(),
      length = length.coerceAtLeast(0),
      clock = if (running && length < 0) host.sprintLeftSeconds() else -1,
      today = today,
      goal = goal
    )
  }

  private val cardWanted get() = shown && face.cardUp

  private fun sync() {
    val now = read()
    if (now != face) face = now
    showCard()
  }

  private fun showCard() {
    val wanted = cardWanted
    if (wanted == cardPanel.isEnabled(false)) {
      if (wanted) clock.removeCallbacks(putCardAway)
      return
    }
    clock.removeCallbacks(putCardAway)
    if (wanted) cardPanel.setEnabled(true) else clock.postDelayed(putCardAway, FOLD_MS)
  }

  fun home() {
    if (byHand || put != null && moved) DiagLog.log("studio", "console back in its own place")
    held = false
    byHand = false
    put = null
    stand?.let { settle(it) }
    sync()
    cue()
  }

  fun settle(stand: PanelEntity) {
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

  /** Puts the middle of the whole console at [middle]. The strip carries the rest, and is below that. */
  private fun place(middle: Pose, scale: Float, keys: Boolean) {
    val at = Pose(middle.translation + middle.rotation * Vector3(0f, (STRIP_HEIGHT - HEIGHT) / 2 * scale, 0f), middle.rotation)
    val was = put
    if (was != null && atKeys == keys && putScale == scale && (was.translation - at.translation).length < SAME &&
      was.rotation.dot(at.rotation).let { it * it } > .9999f) return
    panel.setPose(at)
    panel.setScale(scale)
    put = at
    putScale = scale
    if (atKeys != keys || !shown) DiagLog.log("studio", "console " + (if (keys) "over the back of the piano" else "where the app's window was") +
      String.format(java.util.Locale.US, ": %.2f %.2f %.2f m, scale %.2f", middle.translation.x, middle.translation.y, middle.translation.z, scale))
    atKeys = keys
  }

  /** Something to do or to know now, in a few words; nothing at all takes the last such thing away. */
  fun say(text: String) {
    notice = text
    sync()
  }

  private val promptWanted get() = shown && host.roundRunning() && !cardAtKeys() && !menuOpen()

  fun cue() {
    val wanted = promptWanted
    if (wanted) {
      card.apply {
        host.keyboardPrompt()?.let { display(it) }
        progress(host.roundDone(), host.roundLength().coerceAtLeast(0))
        sprint(host.sprintLeftSeconds(), (-host.roundLength()).coerceAtLeast(0))
        offerHint(false)
        offerStart(false)
        if (!prompting) {
          result(null, false)
          momentum(0, 0)
        }
      }
    }
    if (wanted == prompting) return
    prompting = wanted
    prompt.setEnabled(wanted)
  }

  fun answered(right: Boolean, time: String?, quick: Boolean) {
    if (!prompting) return
    if (right) {
      card.result(time, quick)
      card.right()
    } else {
      card.wrong()
    }
  }

  fun coach(momentum: Int, of: Int, cheer: String?) {
    if (!prompting) return
    card.momentum(momentum, of)
    if (cheer != null) card.cheer(cheer)
  }

  fun sprint(left: Int, total: Int) {
    card.sprint(left, total)
  }

  fun notAsAsked(words: String, again: Boolean) { if (prompting) card.wrongHand(words, again) }

  fun show(show: Boolean) {
    if (show == shown) {
      if (show) {
        sync()
        cue()
      }
      return
    }
    clock.removeCallbacks(watch)
    panel.setEnabled(show)
    shown = show
    if (!show) {
      page = Page.HOME
      clock.removeCallbacks(putCardAway)
      cardPanel.setEnabled(false)
    }
    sync()
    cue()
    if (show) watch.run()
  }

  fun close() {
    clock.removeCallbacks(watch)
    clock.removeCallbacks(putCardAway)
    shown = false
    prompting = false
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
    for (entity in listOf(prompt, cardPanel, panel)) {
      try { entity.parent = null } catch (e: RuntimeException) { DiagLog.log("studio", "console already unavailable: $e") }
    }
  }

  companion object {
    /** Units a panel is laid out in across its width. At the distance it is read from, one is a dp of Android XR. */
    const val UNITS = 680f
    const val WIDTH = .340f
    const val STRIP_HEIGHT = .037f
    const val CARD_HEIGHT = .120f
    const val GAP = .009f
    /** The whole of it, from the foot of the strip to the top of the card. */
    const val HEIGHT = STRIP_HEIGHT + GAP + CARD_HEIGHT
    const val CARD_UP = STRIP_HEIGHT / 2 + GAP + CARD_HEIGHT / 2
    const val CARD_FORWARD = .008f
    /** Physical millimetres represented by one Compose dp across the console's panels. */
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
    const val PROMPT_WIDTH = .200f
    const val PROMPT_HEIGHT = PROMPT_WIDTH * KeyboardPromptView.H / KeyboardPromptView.W
    const val TAP_GAP_MS = 350L
    /** How long the card takes to fold away. */
    private const val FOLD_MS = 220L
    private const val WATCH_MS = 250L
    private const val MOVED = .02f
    private const val SAME = .004f
    const val STAND_GAP = .012f
    const val STAND_NEARER = .040f
  }
}
