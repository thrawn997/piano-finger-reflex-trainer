package com.pianoreflex.trainer

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Checkable
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
  /** The step whose drill is played on a stage of its own at the keys, or 0, and what ends that. */
  private val drill: () -> Int,
  private val stopDrill: () -> Unit,
  menu: () -> Unit,
  /** Something else is on the card now, or the player looks at other steps than before. */
  private val onTurned: () -> Unit = {},
  private val onDocked: () -> Unit = {}
) {
  private val host: StudioHost = activity.studioHost()
  private fun button(id: Int) = activity.findViewById<View>(id)

  /** The drills that are no step of the path. */
  private val extras = listOf(DockControl(activity.getString(R.string.mode_black), button(R.id.modeBlack), { activity.getString(R.string.mode_black) }) to Mark.BLACK,
    DockControl(activity.getString(R.string.mode_hold_short), button(R.id.modeHold), { activity.getString(R.string.mode_hold_short) }) to Mark.HOLD,
    DockControl(activity.getString(R.string.mode_mixed_short), button(R.id.modeMixed), { activity.getString(R.string.mode_mixed_short) }) to Mark.MIXED)
  private val startControl = DockControl("Start", button(R.id.btnStart))
  /** Begins the step that is on the card. */
  private val stepControl = DockControl("Step", null, act = ::play)
  private val songsControl = DockControl("Songs", button(R.id.studioSongs))
  private val gamesControl = DockControl("Games", button(R.id.studioGames))
  private val guideControl = DockControl("Note guide", button(R.id.studioGuide))
  private val menuControl = DockControl("Menu", null, act = menu)
  /** A full space has no frame with a close button on it, so there is one here. */
  private val closeControl = DockControl("Close", null, { activity.getString(if (host.closing()) R.string.dock_closing else R.string.dock_close) }) { host.closeApp() }
  val controls = extras.map { it.first } + listOf(startControl, stepControl, songsControl, gamesControl, guideControl, menuControl, closeControl)
  private val byName = controls.associateBy { it.name }

  private var notice = ""
  private var journeySaid = ""
  private var page = Page.HOME
  /** Interactive multi-slide Lesson Guide state when [page] is [Page.GUIDE]. */
  private var guideState = GuideState()
  /** The lesson that is open among the lessons, or 0 for the extras. */
  private var lesson = 1
  /** What the player has put on the card: a step of the path, counted from 1, [EXTRA], or [OWN], which is the step they are on and goes on with them. */
  private var picked = OWN
  /** The step that is on the card by that, or 0 for a drill that is none. */
  private val on get() = if (picked == OWN) host.pathStepNumber() else if (picked == EXTRA) 0 else picked
  /** The drill that is chosen in the app, as last seen: another one chosen there goes on the card. */
  private var chosen = host.drillMode()
  private var beginning = false
  /** The steps that are looked at and what is on the card, as last told to [onTurned]. */
  private var told: Pair<IntRange?, String>? = null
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

  private fun makePanel(height: Float, name: String, pose: Pose, parent: Entity, content: @Composable () -> Unit) =
    StudioPanel(activity, session, name, FloatSize2d(WIDTH, height), UNITS, pose, parent, content = content)

  private val actions = ConsoleActions(
    ::tap, ::open, ::openLesson, ::pickStep, ::pickDrill, ::backToPath, ::cycleLength, ::cycleHands, ::cycleVoice, ::dockHome,
    { openGuide(on, fromLessons = false) }, ::openLessonGuide, ::guidePrev, ::guideNext, ::guideReplay, ::guideStart,
  )

  private val strip = makePanel(STRIP_HEIGHT, "Piano controls", Pose(), session.scene.activitySpace) { ConsoleStrip(face, actions) }
  private val panel = strip.entity

  private val home = makePanel(CARD_HEIGHT, "Piano trainer", Pose(Vector3(0f, CARD_UP, CARD_FORWARD)), panel) { HomeCard(face, actions) }
  private val cardPanel = home.entity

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
    host.uiTick(if (control === startControl || control === stepControl) 4 else if (control === menuControl) 2 else 1)
    if (control === startControl && drill() > 0) stopDrill() else control.act?.invoke() ?: control.source?.performClick()
    sync()
    cue()
    return true
  }

  /** What is on the card, by name. */
  fun offered(): String {
    follow()
    return on.let { if (it > 0) host.stepName(it) else host.drillName() }
  }

  /** Begins what is on the card, for a touch somewhere else than on the console. */
  fun play() {
    follow()
    // On the way to a step the app may choose one drill after another.
    beginning = true
    on.let { if (it > 0) host.playStep(it) else startControl.source?.performClick() }
    beginning = false
  }

  fun open(to: Page) {
    if (!shown || !face.cardUp || page == to || !takeTap()) return
    page = to
    // The lessons open at the one that is on the card.
    lesson = if (picked == EXTRA) 0 else on.let { if (it > 0) LessonPath.LESSON[it - 1] else LessonPath.LESSON.last() }
    seen = host.roundResult()
    host.uiTick(if (to == Page.HOME) 0 else 3)
    sync()
    onTurned()
  }

  /** Opens the interactive step-by-step tutorial for 1-based [step] (defaulting to the step on the card). */
  fun openGuide(step: Int = on, fromLessons: Boolean = false) {
    if (!shown || !face.cardUp || !takeTap()) return
    val target = step.takeIf { it in 1..LessonPath.STEPS } ?: host.pathStepNumber().coerceIn(1, LessonPath.STEPS)
    val own = host.pathStepNumber()
    picked = if (target == own) OWN else target
    guideState = GuideState(step = target, slide = 0, liveMidi = -1, hitAnchors = emptySet(), fromLessons = fromLessons)
    page = Page.GUIDE
    seen = host.roundResult()
    host.uiTick(3)
    DiagLog.log("studio", "console: opened lesson guide for step $target (slide 1)")
    sync()
    onTurned()
  }

  /** Opens the Lesson Guide directly from a Lesson tab (Lessons 1–4). */
  fun openLessonGuide(lessonNumber: Int) {
    val target = LessonGuide.defaultStepForLesson(lessonNumber, host.pathStepNumber()) { host.stepDone(it) }
    openGuide(target, fromLessons = true)
  }

  fun guidePrev() {
    if (!shown || page != Page.GUIDE || !takeTap()) return
    host.uiTick(1)
    if (guideState.slide > 0) {
      guideState = guideState.copy(slide = guideState.slide - 1, liveMidi = -1)
    } else {
      page = if (guideState.fromLessons) Page.LESSONS else Page.HOME
    }
    sync()
    onTurned()
  }

  fun guideNext() {
    if (!shown || page != Page.GUIDE || !takeTap()) return
    val slides = LessonGuide.slidesFor(activity.resources, guideState.step)
    host.uiTick(2)
    if (guideState.slide + 1 < slides.size) {
      val next = guideState.slide + 1
      guideState = guideState.copy(slide = next, liveMidi = -1)
      if (next == slides.lastIndex) host.markGuideSeen(guideState.step)
    } else {
      host.markGuideSeen(guideState.step)
      page = Page.HOME
    }
    sync()
    onTurned()
  }

  fun guideReplay() {
    if (!shown || page != Page.GUIDE || !takeTap()) return
    host.uiTick(1)
    guideState = guideState.copy(slide = 0, liveMidi = -1, hitAnchors = emptySet())
    sync()
    onTurned()
  }

  fun guideStart() {
    if (!shown || page != Page.GUIDE || !takeTap()) return
    val target = guideState.step
    host.markGuideSeen(target)
    val own = host.pathStepNumber()
    picked = if (target == own) OWN else target
    page = Page.HOME
    host.uiTick(4)
    DiagLog.log("studio", "console: starting practice for step $target from lesson guide")
    sync()
    onTurned()
    play()
  }

  /** Live piano-to-staff mirroring when an interactive staff guide slide is open. Returns true when handled. */
  fun guideNotePlayed(midi: Int): Boolean {
    if (!shown || !face.cardUp || page != Page.GUIDE) return false
    val slides = LessonGuide.slidesFor(activity.resources, guideState.step)
    val slide = slides.getOrNull(guideState.slide) ?: return false
    if (!slide.interactiveStaff) return false
    val wasHit = midi in guideState.hitAnchors
    val isAnchor = slide.anchors.any { it.midi == midi }
    val hits = if (isAnchor) guideState.hitAnchors + midi else guideState.hitAnchors
    guideState = guideState.copy(liveMidi = midi, hitAnchors = hits)
    if (isAnchor && !wasHit) host.chime(hits.size - 1)
    sync()
    return true
  }

  /** Physical anchor keys to gently point out on the aligned piano while viewing an interactive staff guide slide. */
  fun guideAnchorCue(): GuideCue? {
    if (!shown || !face.cardUp || page != Page.GUIDE) return null
    val slides = LessonGuide.slidesFor(activity.resources, guideState.step)
    val anchors = slides.getOrNull(guideState.slide)?.pianoAnchors().orEmpty()
    return if (anchors.isEmpty()) null else GuideCue.Anchors(anchors)
  }

  val guideOpen get() = shown && face.cardUp && page == Page.GUIDE

  fun openLesson(number: Int) {
    if (!shown || page != Page.LESSONS || lesson == number || !takeTap()) return
    lesson = number
    host.uiTick(1)
    sync()
  }

  /** Puts a step on the card, the player's own or any other. */
  fun pickStep(step: Int): Boolean {
    if (!shown || page != Page.LESSONS || !takeTap()) return false
    host.uiTick(1)
    turnTo(step)
    return true
  }

  /** Puts a drill on the card that is no step of the path. */
  fun pickDrill(name: String): Boolean {
    if (page != Page.LESSONS || !tap(name)) return false
    turnTo(EXTRA)
    return true
  }

  fun backToPath() {
    if (!shown || !takeTap()) return
    host.uiTick(1)
    turnTo(OWN)
  }

  /**
   * A round has begun, or the drill of a [step] at the keys, from here or from the app's own window: the card has what is played on it, so that
   * what it says of it afterwards is said of that.
   */
  fun begun(step: Int = stepOf(host.drillMode())) {
    chosen = host.drillMode()
    turnTo(step)
  }

  /** A drill chosen in the app's own window goes on the card too, so that there is only ever one to begin. */
  private fun follow() {
    val now = host.drillMode()
    if (now == chosen || beginning) return
    chosen = now
    if (!host.roundRunning()) turnTo(stepOf(now))
  }

  private fun stepOf(drill: Int) = (LessonPath.MODE.indexOf(drill) + 1).takeIf { it > 0 } ?: EXTRA

  private fun turnTo(what: Int) {
    val was = picked
    val own = host.pathStepNumber()
    picked = if (what == own) OWN else what
    page = Page.HOME
    seen = host.roundResult()
    if (picked != was) DiagLog.log("studio", "console: " + when {
      picked == OWN -> "back to step $own"
      picked == EXTRA -> "${host.drillName()} is on the card, which is no step, and the player is on step $own"
      host.stepDone(picked) -> "step $picked is on the card, done before, and the player is on step $own"
      else -> "looking ahead to step $picked (lesson ${LessonPath.LESSON[picked - 1]}) from step $own"
    })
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

  fun cycleVoice() {
    if (!shown || host.roundRunning() || !takeTap()) return
    host.cycleVoice()
    host.uiTick(1)
    DiagLog.log("studio", "console: voice cycled to ${voiceText()}")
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

  private fun voiceText(): String = activity.resources.getStringArray(R.array.voice_options_short)[host.voiceWhen()]

  private fun read(): DockFace {
    fun of(control: DockControl, display: String = control.text) =
      DockButton(control.name, display, control.shown, control.usable, control.checked)
    val drill = drill()
    val running = host.roundRunning() || drill > 0
    val menu = menuOpen()
    if (menu || running) page = Page.HOME
    val own = host.pathStepNumber()
    if (picked == own) picked = OWN
    val on = on
    val place = when {
      on == 0 -> Place.EXTRA
      on == own -> Place.OWN
      host.stepDone(on) -> Place.DONE
      else -> Place.AHEAD
    }
    val journey = if (own > 0) host.stepLacks(own) else ""
    val ownChecks = if (own > 0) host.stepChecks(own) else emptyList()
    if (journey != journeySaid && !running) {
      journeySaid = journey
      if (journey.isNotEmpty()) {
        val checksLog = if (ownChecks.isEmpty()) "" else " [" + ownChecks.joinToString(" | ") { (if (it.met) "✓ " else "") + it.text } + "]"
        DiagLog.log("studio", "the console shows the path: step $own of ${LessonPath.STEPS}, " +
          "${(host.stepNear(own) * 100).toInt()}% done, \"$journey\"$checksLog")
      }
    }
    val result = host.roundResult().takeIf { it !== seen }
    val said = result?.let { roundWords(activity.resources, it, if (own > 0) host.stepName(own) else "") }
    val length = host.roundLength()
    fun text(id: Int, vararg with: Any) = activity.getString(id, *with)
    val lessonOn = if (on > 0) LessonPath.LESSON[on - 1] else 0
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
      // How a round went is said of what was played, which is not the player's own step then.
      kicker = said?.first?.let { if (place == Place.OWN || own == 0 || result.reached > 0) it
          else text(R.string.home_round_of, it, if (on > 0) text(R.string.home_place, on) else host.drillName()) } ?: when (place) {
        Place.OWN -> text(R.string.home_step, lessonOn, on, LessonPath.STEPS)
        Place.AHEAD -> text(R.string.home_ahead, lessonOn)
        Place.DONE -> text(R.string.home_before, lessonOn)
        Place.EXTRA -> if (own == 0) text(R.string.home_all_done) else text(R.string.home_extra)
      },
      title = said?.second ?: if (on > 0) host.stepName(on) else host.drillName(),
      line = said?.third ?: when (place) {
        Place.OWN -> journey
        Place.AHEAD -> text(R.string.home_ahead_line, on, host.stepLacks(on))
        Place.DONE -> text(R.string.home_before_line, on)
        Place.EXTRA -> text(R.string.home_extra_line, lengthText(), text(when {
          host.bothHandsMode() || host.handFilter() == 0 -> R.string.home_hands_both
          host.handFilter() == 1 -> R.string.home_hand_right
          else -> R.string.home_hand_left
        }))
      },
      won = result != null && (result.reached > 0 || result.best),
      step = own,
      on = on,
      place = place,
      path = (1..LessonPath.STEPS).map {
        val stepDone = host.stepDone(it)
        PathStep(it, host.stepName(it), stepDone, host.stepNear(it),
          if (stepDone) "" else host.stepLacks(it),
          if (stepDone) emptyList() else host.stepChecks(it))
      },
      checks = if (on > 0 && place != Place.DONE && !(result != null && result.reached > 0)) host.stepChecks(on) else emptyList(),
      stageLabel = if (on > 0 && place != Place.DONE) host.staffStageLabel(on) else "",
      guideUnseen = on > 0 && place != Place.DONE && !host.guideSeen(on),
      guideState = guideState,
      unseenLessons = (1..LessonPath.STEPS)
        .filter { !host.stepDone(it) && !host.guideSeen(it) }
        .map { LessonPath.LESSON[it - 1] }
        .toSet(),
      nextGoal = if (result != null && result.reached == 0 && on > 0 && place != Place.DONE) host.stepLacks(on) else "",
      play = if (on > 0) DockButton(stepControl.name, text(when {
        result == null -> R.string.home_play
        result.reached > 0 && place == Place.OWN -> R.string.home_next_step
        else -> R.string.home_again
      })) else DockButton(startControl.name, text(if (result == null) R.string.home_play else R.string.home_again), usable = startControl.usable),
      news = result != null,
      again = result != null && (result.reached == 0 || place != Place.OWN),
      songs = of(songsControl),
      games = of(gamesControl),
      guide = of(guideControl, shortGuideLabel(guideControl.text)),
      close = of(closeControl),
      mark = markOf(host.drillMode()),
      lesson = lesson,
      extras = extras.filter { (control, _) -> control.shown }.map { (control, mark) -> DrillTile(of(control).let { it.copy(checked = it.checked && picked == EXTRA) }, mark) },
      lengthLabel = lengthText(),
      handsLabel = handsText(),
      handsUsable = !host.bothHandsMode(),
      voiceLabel = voiceText(),
      voiceMark = when (host.voiceWhen()) {
        MainActivity.VOICE_NOW -> Mark.VOICE
        MainActivity.VOICE_LATE -> Mark.VOICE_LATE
        else -> Mark.VOICE_OFF
      },
      done = host.roundDone(),
      length = length.coerceAtLeast(0),
      clock = if (running && length < 0) host.sprintLeftSeconds() else -1,
      need = if (drill > 0) host.stepStripNeed(drill) else "",
      nearer = if (drill > 0) host.stepNear(drill) else 0f,
      today = today,
      goal = goal
    )
  }

  private val cardWanted get() = shown && face.cardUp

  private fun sync() {
    follow()
    val now = read()
    if (now != face) face = now
    showCard()
    val was = told
    told = now.looked.takeIf { shown } to offered()
    if (was != null && was != told) onTurned()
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
    chosen = host.drillMode()
    if (!show) {
      // The player has gone somewhere else. When they are back it is their own step that is asked about, and no old news.
      turnTo(OWN)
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
    try { prompt.parent = null } catch (e: RuntimeException) { DiagLog.log("studio", "the console was already gone: $e") }
    home.close()
    strip.close()
  }

  companion object {
    /** What can be on the card besides a step that was picked by its number. */
    private const val OWN = 0
    private const val EXTRA = -1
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
