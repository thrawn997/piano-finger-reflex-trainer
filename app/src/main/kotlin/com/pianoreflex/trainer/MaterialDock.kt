package com.pianoreflex.trainer

import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.xr.compose.spatial.Orbiter
import androidx.xr.compose.spatial.OrbiterPosition
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialBox
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.draw.scale
import androidx.xr.compose.subspace.layout.MovePolicy
import androidx.xr.compose.subspace.layout.SpatialMoveEvent
import androidx.xr.compose.subspace.layout.SpatialMoveEventType
import androidx.xr.compose.subspace.layout.SpatialRoundedCornerShape
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.rotate
import androidx.xr.compose.subspace.layout.width
import androidx.xr.compose.subspace.semantics.contentDescription
import androidx.xr.compose.subspace.semantics.semantics
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene

/** One of the console's buttons as it stands now: read from the app's own button it stands for. */
internal data class DockButton(val name: String, val text: String, val look: DockControl.Look, val shown: Boolean, val usable: Boolean,
  val checked: Boolean, val stopping: Boolean)

/** Everything the Material console shows, at one moment. A new one is made only when something in it has changed. */
internal data class DockFace(val status: String, val upper: List<DockButton>, val lower: List<DockButton>, val at: Pose, val scale: Float,
  val shown: Boolean, val card: Boolean, val today: String = "", val goalMet: Boolean = false,
  val homeVersion: Int = 0, val canDock: Boolean = false, val rootPose: Pose = Pose.Identity, val rootScale: Float = 1f)

/**
 * The console, made of Material 3 components and placed by Compose for XR: anchored in activity space
 * over the keys, or under the app's window while keys are not aligned.
 *
 * It has the same buttons, standing for the same buttons of the app's own window, and stands in the
 * same places. What is different is what it is made of. The drills are filter chips and Start a filled
 * button, with the pointer, pressed and disabled states that Material components have of themselves.
 * The way to Songs, the note guide, the other piano, the app's window and the way out are an orbiter
 * under the panel, and the note to play is an orbiter above it: panels of their own that the system
 * keeps beside the main one. The corners are the panel's own shape.
 *
 * A dp is the size it is for a panel seen from a metre and three quarters. This console is seen from a
 * little over half a metre, so inside it a dp is a third of that: 640 of them across 32 cm, which is
 * what the console drawn by hand is drawn in, and makes a 48dp button 24 mm tall.
 *
 * It can be taken hold of and moved by hand, and docked back above the keys from its top bar or when
 * the keys are aligned again.
 *
 * Compose for XR takes the app's own window away the first time anything of it is put in the room, and
 * gives it back when the last of it goes. The studio decides that for itself, so [windowTaken] is called
 * each time this may have happened, for the studio to say again what it wants.
 */
internal class MaterialDock(private val activity: MainActivity, private val session: Session, private val keys: () -> KeyboardSpan?,
  private val cardAtKeys: () -> Boolean, private val menuOpen: () -> Boolean, menu: () -> Unit, private val windowTaken: () -> Unit) : StudioConsole {
  private fun button(id: Int) = activity.findViewById<View>(id)
  private val nowhere = RectF()

  private val upper = run {
    val modes = listOf(R.id.modeLetters to R.string.mode_letters_short, R.id.modeFinger to R.string.mode_finger,
      R.id.modeBoth to R.string.mode_both, R.id.modeRuns to R.string.mode_runs)
    modes.map { (id, label) -> DockControl(activity.getString(label), button(id), nowhere, DockControl.Look.MODE, { activity.getString(label) }) } +
      DockControl("Start", button(R.id.btnStart), nowhere, DockControl.Look.GO)
  }
  private val lower = listOf(
    DockControl("Songs", button(R.id.studioSongs), nowhere, DockControl.Look.BRIGHT),
    DockControl("Note guide", button(R.id.studioGuide), nowhere, DockControl.Look.QUIET),
    DockControl("Piano", button(R.id.studioInstrument), nowhere, DockControl.Look.QUIET),
    DockControl("Menu", null, nowhere, DockControl.Look.QUIET, { activity.getString(if (menuOpen()) R.string.dock_menu_hide else R.string.dock_menu) }, menu),
    DockControl("Leave", button(R.id.studioSpace), nowhere, DockControl.Look.QUIET, { activity.getString(R.string.dock_leave) }))
  private val controls = (upper + lower).associateBy { it.name }

  /** The note to play, and between rounds the way into one: the same card the other console has. */
  val card = KeyboardPromptView(activity).apply {
    setOnClickListener { if (offersStart) activity.studioStartRound() }
    isClickable = false
    isFocusable = false
  }
  private var status = ""
  private var put: Pose? = null
  private var putScale = 1f
  private var atKeys = false
  private var overKeys: Pose? = null
  private var held = false
  private var byHand = false
  private var movedTo: Pose? = null
  private var movedScale = 1f
  private var homeVersion = 0
  private var rootPose = Pose.Identity
  private var rootScale = 1f
  private var boxEntity: Entity? = null
  private var stand: PanelEntity? = null
  private var prompting = false
  private var tappedAt = -DockView.TAP_GAP_MS
  private var failure: String? = null
  override var shown = false
    private set
  private var shownAt = 0L
  /**
   * It was put in the room long enough ago to have drawn all it draws. What it draws it drew when it was first
   * shown: put away since, it is no less proven.
   */
  val proven get() = shownAt != 0L && SystemClock.elapsedRealtime() - shownAt >= PROVEN_MS
  var face by mutableStateOf(read())
    private set

  private val clock = Handler(Looper.getMainLooper())
  private val watch = object : Runnable {
    override fun run() {
      if (prompting != promptWanted) cue()
      try {
        readRoot()
        stand?.let { settle(it) }
        failure = null
      } catch (e: RuntimeException) {
        if (failure != e.toString()) DiagLog.log("studio", "the Material console could not be put in its place: $e")
        failure = e.toString()
      }
      sync()
      clock.postDelayed(this, WATCH_MS)
    }
  }

  /** In the app's own window, where it takes up no room: what it makes is in the room, not there. */
  private val host = ComposeView(activity).apply {
    setContent { Room(face, { tap(it) }, { home() }, { onMove(it) }, card, session) { windowTaken() } }
  }

  init {
    try {
      activity.addContentView(host, FrameLayout.LayoutParams(1, 1))
    } catch (t: Throwable) {
      // Left in the window it would be tried again at every layout, with nothing there to catch it.
      try {
        host.disposeComposition()
        (host.parent as? android.view.ViewGroup)?.removeView(host)
      } catch (e: RuntimeException) {
        DiagLog.log("studio", "what was made of the Material console could not be taken away: $e")
      }
      throw t
    }
    DiagLog.log("studio", "the Material console is made: Compose for XR, " + face.upper.size + " buttons on the panel and " + face.lower.size + " in the orbiter under it")
  }

  private fun findBox(entity: Entity, depth: Int): Entity? {
    if (entity.contentDescription?.toString() == ROOT_TAG) return entity
    if (depth >= 8) return null
    for (child in entity.children) findBox(child, depth + 1)?.let { return it }
    return null
  }

  private fun readRoot() {
    val box = boxEntity?.takeIf { it.parent != null } ?: findBox(session.scene.activitySpace, 0)?.also { boxEntity = it } ?: return
    val parent = box.parent ?: return
    val (pose, scale) = try {
      val p = parent.getPose(Space.ACTIVITY)
      var s = 1f
      var e: Entity? = parent
      while (e != null && e !== session.scene.activitySpace) {
        s *= e.getScale(Space.PARENT)
        e = e.parent
      }
      if (e !== session.scene.activitySpace) return
      p to s
    } catch (_: RuntimeException) {
      return
    }
    if (!scale.isFinite() || scale <= .01f) return
    if ((pose.translation - rootPose.translation).length >= SAME / 2f ||
      pose.rotation.dot(rootPose.rotation).let { it * it } < .99999f ||
      kotlin.math.abs(scale - rootScale) > .001f) {
      rootPose = pose
      rootScale = scale
      DiagLog.log("studio", String.format(java.util.Locale.US,
        "Material console subspace root: %.2f %.2f %.2f m, scale %.2f",
        pose.translation.x, pose.translation.y, pose.translation.z, scale))
    }
  }

  private fun read(): DockFace {
    val stop = activity.getString(R.string.stop)
    fun of(control: DockControl) = control.text.let { text ->
      DockButton(control.name, text, control.look, control.shown, control.usable, control.checked,
        control.look == DockControl.Look.GO && control.source != null && text == stop)
    }
    // During a round, when Songs cannot be opened, the day's count against its goal: as on the other console.
    val (done, goal) = activity.studioToday()
    val today = if (activity.studioRoundRunning() && goal > 0) "$done/$goal " + activity.getString(R.string.dock_today) else ""
    return DockFace(status, upper.map(::of), lower.map(::of), put ?: Pose(), putScale, shown, prompting, today, done >= goal,
      homeVersion, byHand, rootPose, rootScale)
  }

  private fun sync() {
    val now = read()
    if (now != face) face = now
  }

  /** A tap on one of the buttons, by its name. One tap can arrive as two, here as on the other console. */
  fun tap(name: String) {
    val control = controls[name] ?: return
    val now = SystemClock.elapsedRealtime()
    val taps = PanelTaps.of(activity)
    if (now - tappedAt < DockView.TAP_GAP_MS || !control.usable || taps.stray(this)) return
    tappedAt = now
    taps.taken(this)
    DiagLog.log("studio", "Material console: ${control.name} tapped")
    control.act?.invoke() ?: control.source?.performClick()
    sync()
  }

  private fun pxToMeters(pose: Pose): Pose {
    val d = session.scene.virtualPixelDensity
    val t = pose.translation
    return Pose(Vector3(d.convertPixelsToMeters(t.x), d.convertPixelsToMeters(t.y), d.convertPixelsToMeters(t.z)), pose.rotation)
  }

  private fun onMove(event: SpatialMoveEvent) {
    when (event.type) {
      SpatialMoveEventType.Start -> held = true
      SpatialMoveEventType.Moving -> {
        held = true
        byHand = true
      }
      SpatialMoveEventType.End -> {
        held = false
        byHand = true
        val pose = pxToMeters(event.pose)
        val scale = event.scale
        movedTo = Pose(pose.translation - pose.rotation * Vector3(0f, RAISED * scale, 0f), pose.rotation)
        movedScale = scale
        DiagLog.log("studio", String.format(java.util.Locale.US, "Material console moved by hand: %.2f %.2f %.2f m, scale %.2f",
          pose.translation.x, pose.translation.y, pose.translation.z, scale))
      }
    }
    sync()
  }

  /** Snap back over the aligned keys, or under the app's window when keys are not aligned. */
  override fun home() {
    if (byHand) DiagLog.log("studio", "Material console returned to its place")
    held = false
    byHand = false
    movedTo = null
    put = null
    homeVersion++
    val s = stand
    if (s != null) settle(s) else sync()
  }

  override fun settle(stand: PanelEntity) {
    this.stand = stand
    readRoot()
    if (held || byHand) return
    val scene = session.scene
    keys()?.let { overKeys = it.standPose }
    val over = overKeys
    if (over != null && (keys() != null || atKeys)) {
      place(scene.perceptionSpace.transformPoseTo(over, scene.activitySpace), 1f, true)
    } else if (put == null || !atKeys) {
      val (at, scale) = try {
        stand.getPose(Space.ACTIVITY) to stand.getScale(Space.ACTIVITY)
      } catch (e: IllegalStateException) {
        stand.getPose() to stand.getScale()
      }
      val down = stand.size.height / 2 + SpatialDock.STAND_GAP + SpatialDock.HEIGHT / 2
      place(Pose(at.translation + at.rotation * Vector3(0f, -down * scale, SpatialDock.STAND_NEARER * scale), at.rotation), scale, false)
    }
  }

  private fun place(at: Pose, scale: Float, keys: Boolean) {
    val was = put
    if (was != null && atKeys == keys && putScale == scale && (was.translation - at.translation).length < SAME &&
      was.rotation.dot(at.rotation).let { it * it } > .9999f) return
    put = at
    putScale = scale
    if (atKeys != keys || !shown) DiagLog.log("studio", "Material console " + (if (keys) "over the back of the piano" else "where the app's window was") +
      String.format(java.util.Locale.US, ": %.2f %.2f %.2f m, scale %.2f", at.translation.x, at.translation.y, at.translation.z, scale))
    atKeys = keys
    sync()
  }

  override fun say(text: String) {
    status = text
    sync()
  }

  private val promptWanted get() = shown && !cardAtKeys() && !menuOpen()

  override fun cue() {
    val wanted = promptWanted
    if (wanted) {
      val asked = activity.studioKeyboardPrompt()
      val between = !activity.studioRoundRunning()
      card.apply {
        if (asked != null) {
          display(asked)
        } else if (between) {
          val summary = activity.studioRoundSummary()
          display(if (summary == null) KeyboardNotice(KeyboardNotice.Badge.PLAY, activity.getString(R.string.dock_card_ready),
            activity.getString(R.string.dock_card_ready_detail), KeyboardNotice.Tone.GOOD)
          else KeyboardNotice(KeyboardNotice.Badge.PLAY, summary[0], summary[1], KeyboardNotice.Tone.GOOD))
        }
        progress(activity.studioRoundDone(), if (between || activity.studioRoundLength() < 0) 0 else activity.studioRoundLength())
        sprint(if (between) 0 else activity.studioSprintLeftSeconds(), if (between || activity.studioRoundLength() >= 0) 0 else -activity.studioRoundLength())
        if (between) {
          result(null, false)
          momentum(0, 0)
        }
        offerHint(false)
        offerStart(between)
      }
    }
    prompting = wanted
    sync()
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

  override fun notAsAsked(words: String, again: Boolean) { if (prompting) card.wrongHand(words, again) }

  override fun coach(momentum: Int, of: Int, cheer: String?) {
    if (!prompting) return
    card.momentum(momentum, of)
    if (cheer != null) card.cheer(cheer)
  }

  override fun sprint(left: Int, total: Int) {
    card.sprint(left, total)
  }

  override fun show(show: Boolean) {
    if (show == shown) {
      if (show) cue()
      return
    }
    clock.removeCallbacks(watch)
    if (!show && byHand) movedTo?.let { put = it; putScale = movedScale }
    shown = show
    if (show && shownAt == 0L) shownAt = SystemClock.elapsedRealtime()
    if (show) readRoot()
    cue()
    if (show) {
      watch.run()
      host.post { readRoot(); sync() }
    }
  }

  override fun close() {
    clock.removeCallbacks(watch)
    shown = false
    prompting = false
    try {
      // Taken out of the window, what it made in the room goes with it, and Compose gives the window back.
      host.disposeComposition()
      (host.parent as? android.view.ViewGroup)?.removeView(host)
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "Material console already unavailable: $e")
    }
    windowTaken()
  }

  companion object {
    const val PROVEN_MS = 3000L
    const val ROOT_TAG = "MaterialDockFrame"
    /** The panel: what the trainer says, the drills and Start. As wide as the console drawn by hand, and as tall as its upper part. */
    const val UNITS = 640f
    const val PANEL_UNITS = 128f
    const val WIDTH = SpatialDock.WIDTH
    const val HEIGHT = WIDTH * PANEL_UNITS / UNITS
    /** It stands this much higher than the other, so that the orbiter under it is where the other's lower row is. */
    const val RAISED = (SpatialDock.HEIGHT - HEIGHT) / 2
    private const val WATCH_MS = 250L
    private const val SAME = .004f
  }
}

private val BRIGHT = Color(104, 229, 238)
private val QUIET = Color(160, 186, 196)
private val GO = Color(96, 232, 176)
private val GOLD = Color(255, 201, 71)
private val DARK = Color(13, 28, 34)

/**
 * The colours, as Material roles. On see-through glasses dark is not there, so the surface is as near
 * black as the other panels are, and what is to be seen is bright on it.
 */
private val Palette = darkColorScheme(
  primary = GO, onPrimary = Color(0, 40, 30), primaryContainer = Color(24, 92, 78), onPrimaryContainer = Color.White,
  secondary = BRIGHT, onSecondary = Color(0, 40, 46), secondaryContainer = Color(52, 44, 20), onSecondaryContainer = Color.White,
  tertiary = GOLD, surface = DARK, onSurface = Color.White, surfaceVariant = Color(30, 46, 54), onSurfaceVariant = QUIET,
  surfaceContainer = DARK, surfaceContainerLow = DARK, surfaceContainerHigh = Color(18, 50, 62), outline = QUIET, outlineVariant = Color(40, 104, 124))

/** What is in the room: the panel, with its two orbiters, wherever the console stands. Nothing while it is put away. */
@Composable
private fun Room(face: DockFace, tap: (String) -> Unit, dock: () -> Unit, onMove: (SpatialMoveEvent) -> Unit,
  card: View, session: Session, taken: () -> Unit) {
  // Compose takes the app's window away when the first of this is put in the room: the studio is told, each time anything changes.
  SideEffect(taken)
  Subspace {
    val perMetre = session.scene.virtualPixelDensity
    val screen = LocalDensity.current.density
    fun metres(m: Float) = (perMetre.convertMetersToPixels(m) / screen).dp
    // Counter Compose's SubspaceRootContainer pose & scale purely inside Compose (never mutating entity.parent),
    // so the console lives in Space.ACTIVITY at scale 1.0 and drags 1:1 in metres.
    val invRot = face.rootPose.rotation.inverse
    val invPos = (invRot * (-face.rootPose.translation)) / face.rootScale
    SpatialBox(
      SubspaceModifier
        .semantics { contentDescription = MaterialDock.ROOT_TAG }
        .offset(metres(invPos.x), metres(invPos.y), metres(invPos.z))
        .rotate(invRot)
        .scale(1f / face.rootScale)
    ) {
      if (face.shown) {
        key(face.homeVersion) { Console(face, tap, dock, onMove, card, session) }
      }
    }
  }
}

@Composable
private fun Console(face: DockFace, tap: (String) -> Unit, dock: () -> Unit, onMove: (SpatialMoveEvent) -> Unit, card: View, session: Session) {
  val perMetre = session.scene.virtualPixelDensity
  val screen = LocalDensity.current.density
  fun metres(m: Float) = (perMetre.convertMetersToPixels(m) / screen).dp
  // Inside the console a dp is 1/640 of its width, whatever size it stands at.
  val inside = Density(perMetre.convertMetersToPixels(MaterialDock.WIDTH * face.scale) / MaterialDock.UNITS, 1f)
  val at = face.at.translation + face.at.rotation * Vector3(0f, MaterialDock.RAISED * face.scale, 0f)
  SpatialPanel(
    SubspaceModifier.offset(metres(at.x), metres(at.y), metres(at.z)).rotate(face.at.rotation)
      .movable(enabled = true, movePolicy = MovePolicy.system(scaleWithDistance = false, onMove = onMove))
      .width(metres(MaterialDock.WIDTH * face.scale)).height(metres(MaterialDock.HEIGHT * face.scale)),
    shape = SpatialRoundedCornerShape(CornerSize(16))) {
    Inside(inside) { Panel(face, tap, dock) }
    Orbiter(OrbiterPosition.BottomCenter(), shape = SpatialRoundedCornerShape(CornerSize(50))) {
      Inside(inside) { Under(face, tap) }
    }
    if (face.card) {
      Orbiter(OrbiterPosition.TopCenter(), shape = SpatialRoundedCornerShape(CornerSize(14))) {
        Inside(inside) {
          // The card is drawn by hand, as it is at the keys: 400 by 144, at the size it has above the other console.
          AndroidView({ (card.parent as? android.view.ViewGroup)?.removeView(card); card },
            Modifier.size((SpatialDock.CARD_WIDTH / MaterialDock.WIDTH * MaterialDock.UNITS).dp,
              (SpatialDock.CARD_HEIGHT / MaterialDock.WIDTH * MaterialDock.UNITS).dp))
        }
      }
    }
  }
}

@Composable
internal fun Inside(density: Density, content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalDensity provides density) { MaterialTheme(colorScheme = Palette, content = content) }
}

/** The panel: grab bar, what the trainer has to say, the four drills with the one chosen marked, and Start. */
@Composable
internal fun Panel(face: DockFace, tap: (String) -> Unit, dock: () -> Unit = {}) {
  Surface(Modifier.fillMaxSize().semantics { contentDescription = face.status }, color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant), shape = RoundedCornerShape(20.dp)) {
    Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
      Box(Modifier.fillMaxWidth().height(14.dp)) {
        Box(Modifier.align(Alignment.Center).width(44.dp).height(4.dp)
          .background(QUIET.copy(alpha = .7f), CircleShape))
        if (face.canDock) {
          Box(Modifier.align(Alignment.CenterEnd).height(14.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(7.dp))
            .clickable { dock() }.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.dock_back_to_keys), color = BRIGHT,
              fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
          }
        }
      }
      Box(Modifier.fillMaxWidth().height(54.dp), contentAlignment = Alignment.Center) {
        Text(face.status, color = MaterialTheme.colorScheme.secondary, fontSize = 16.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium,
          textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
      }
      Row(Modifier.fillMaxWidth().height(50.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (button in face.upper) {
          if (!button.shown) continue
          if (button.look == DockControl.Look.MODE) {
            FilterChip(button.checked, { tap(button.name) }, { Text(button.text, Modifier.fillMaxWidth(), fontSize = 14.5.sp, maxLines = 1, softWrap = false,
              textAlign = TextAlign.Center, fontWeight = if (button.checked) FontWeight.Bold else FontWeight.Medium) },
              Modifier.weight(1f).height(48.dp), enabled = button.usable,
              colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, labelColor = Color.White,
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer, selectedLabelColor = Color.White),
              border = FilterChipDefaults.filterChipBorder(button.usable, button.checked, borderColor = QUIET, selectedBorderColor = GOLD,
                borderWidth = 2.dp, selectedBorderWidth = 3.dp))
          } else if (button.stopping) {
            FilledTonalButton({ tap(button.name) }, Modifier.weight(1.15f).height(48.dp), enabled = button.usable, contentPadding = PaddingValues(6.dp),
              colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(40, 58, 66), contentColor = Color.White), border = BorderStroke(2.5.dp, QUIET)) {
              Text(button.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
          } else {
            Button({ tap(button.name) }, Modifier.weight(1.15f).height(48.dp), enabled = button.usable, contentPadding = PaddingValues(6.dp),
              colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Color.White),
              border = BorderStroke(2.5.dp, if (button.usable) GO else QUIET.copy(alpha = .4f))) {
              Icon(Icons.Filled.PlayArrow, null, Modifier.size(22.dp), tint = GO)
              Spacer(Modifier.width(4.dp))
              Text(button.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
          }
        }
      }
    }
  }
}

/** The orbiter under the panel: the ways to everything else. */
@Composable
internal fun Under(face: DockFace, tap: (String) -> Unit) {
  Surface(color = MaterialTheme.colorScheme.surface, border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant), shape = RoundedCornerShape(28.dp)) {
    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
      for (button in face.lower) {
        if (!button.shown) {
          if (button.name == "Songs" && face.today.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant,
              border = BorderStroke(2.dp, if (face.goalMet) GOLD else QUIET), shape = RoundedCornerShape(24.dp)) {
              Text(face.today, Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                color = if (face.goalMet) GOLD else MaterialTheme.colorScheme.onSurface, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
          }
          continue
        }
        val bright = button.look == DockControl.Look.BRIGHT
        OutlinedButton({ tap(button.name) }, Modifier.height(48.dp), enabled = button.usable, contentPadding = PaddingValues(horizontal = 14.dp),
          colors = ButtonDefaults.outlinedButtonColors(containerColor = if (bright) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = Color.White),
          border = BorderStroke(2.5.dp, (if (bright) BRIGHT else QUIET).copy(alpha = if (button.usable) 1f else .4f))) {
          Text(button.text, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
      }
    }
  }
}
