package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.TextView
import androidx.core.graphics.ColorUtils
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
import kotlin.math.roundToInt

/**
 * One thing to tap on the console. Most of them stand for a button of the app's own window, which is
 * out of sight: the console shows what that button says and whether it can be used now, and a tap here
 * is a tap there. So the console can never disagree with the app about what a button does.
 *
 * @param source the button it stands for, or null for one that is the console's own.
 * @param label what it says, where that is not what the button says: the button's words were written for a wider place.
 */
internal class DockControl(val name: String, val source: View?, val at: RectF, val look: Look, val label: (() -> String)? = null,
  val act: (() -> Unit)? = null) {
  enum class Look { MODE, GO, BRIGHT, QUIET }

  /**
   * Whether the button is there to be used: itself and everything it is in, as far up as the app's own
   * content. Not further: what the system does with the frame of a window that is put away is its own affair.
   */
  val shown get() = source == null ||
    generateSequence(source) { it.parent as? View }.takeWhile { it.id != android.R.id.content }.all { it.visibility == View.VISIBLE }
  val usable get() = shown && source?.isEnabled != false
  val checked get() = (source as? Checkable)?.isChecked == true
  /** A button too narrow for its words has only an icon in the app's window, and says what it is for those who cannot see it. */
  val text get() = label?.invoke() ?: (source as? TextView)?.text?.toString()?.takeIf { it.isNotEmpty() } ?: source?.contentDescription?.toString() ?: ""
}

/**
 * The console as it is drawn: what the trainer has to say, the four drills with the one that is chosen
 * marked, Start, and under them Songs, the note guide, the other piano, the app's own window and the way
 * out. Dark where there is nothing, since on see-through glasses dark is not there: bright edges are the
 * buttons, as on the song console it shares its look with.
 */
internal class DockView(context: Context, private val controls: List<DockControl>) : ViewGroup(context) {
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val words = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val shape = Path()
  private var said = ""
  private var layout: StaticLayout? = null
  private var seen = ""
  private var tappedAt = -TAP_GAP_MS
  val targets = controls.associateWith { control ->
    HoverTarget(context, this).also {
      it.isFocusable = true
      it.setOnClickListener { tap(control) }
      addView(it)
    }
  }

  init { setWillNotDraw(false) }

  /** What the trainer has to say. Three lines are room for all but the longest of it, which ends in an ellipsis. */
  var status = ""
    set(value) {
      if (field == value) return
      field = value
      sync()
    }

  /**
   * Today's presses against the day's goal. Shown during a round, where Songs is while there is no round:
   * with the console standing in for the app's window, it is the one place the goal can be seen from the keys.
   */
  var today = 0 to 0
    set(value) {
      if (field == value) return
      field = value
      sync()
    }

  private fun tap(control: DockControl) {
    val now = SystemClock.elapsedRealtime()
    val taps = PanelTaps.of(context)
    // One tap can arrive as two. Start would then be Stop, and Menu would open and shut.
    if (now - tappedAt < TAP_GAP_MS || !control.usable || taps.stray(this)) return
    tappedAt = now
    taps.taken(this)
    DiagLog.log("studio", "console: ${control.name} tapped")
    control.act?.invoke() ?: control.source?.performClick()
    sync()
  }

  /** Reads the app's buttons again, and draws again if any of them has changed. Returns whether one had. */
  fun sync(): Boolean {
    val now = controls.joinToString("|") { "${it.shown}${it.usable}${it.checked}${it.text}" } + status + today
    if (now == seen) return false
    seen = now
    for ((control, target) in targets) {
      target.visibility = if (control.usable) VISIBLE else GONE
      target.contentDescription = control.text
    }
    contentDescription = status
    invalidate()
    return true
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) =
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val sx = (r - l) / W
    val sy = (b - t) / H
    for ((control, target) in targets) {
      val at = reach(control.at)
      target.layout((at.left * sx).roundToInt(), (at.top * sy).roundToInt(), (at.right * sx).roundToInt(), (at.bottom * sy).roundToInt())
    }
  }

  /**
   * What takes a tap is larger than what is drawn, as the design guide for these devices asks: a target
   * of 56dp for a button drawn 48dp or more. Over the piano the console is seen from a little over half
   * a metre, where 56dp is 26 mm, and its rows are drawn 24 and 22 mm tall. Each button takes the taps
   * half-way to its neighbours and out to the console's edges, which makes both rows 28 mm, and no two overlap.
   */
  private fun reach(drawn: RectF): RectF {
    val upper = drawn.centerY() < SEAM
    return RectF(if (drawn.left <= EDGE) 0f else drawn.left - 2f, if (upper) drawn.top - 4f else SEAM,
      if (drawn.right >= W - EDGE) W else drawn.right + 2f, if (upper) SEAM else H)
  }

  private fun fit(text: String, size: Float, room: Float) {
    ink.textSize = size
    while (ink.measureText(text) > room && ink.textSize > 11f) ink.textSize -= .5f
  }

  private fun edge(canvas: Canvas, at: RectF, colour: Int, fill: Int, width: Float = 2.5f, hovered: Boolean = false, pressed: Boolean = false) {
    ink.style = Paint.Style.FILL
    ink.color = when {
      pressed -> ColorUtils.blendARGB(fill, Color.WHITE, .28f)
      hovered -> ColorUtils.blendARGB(fill, colour, .20f)
      else -> fill
    }
    canvas.drawRoundRect(at, 12f, 12f, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = width + if (pressed) 2f else if (hovered) 1.5f else 0f
    ink.color = when {
      pressed -> Color.WHITE
      hovered -> ColorUtils.blendARGB(colour, Color.WHITE, .45f)
      else -> colour
    }
    canvas.drawRoundRect(at.left + 1.5f, at.top + 1.5f, at.right - 1.5f, at.bottom - 1.5f, 11f, 11f, ink)
    ink.style = Paint.Style.FILL
  }

  override fun onDraw(canvas: Canvas) {
    val bold = Ui.displayTypeface()
    canvas.save()
    canvas.scale(width / W, height / H)
    ink.style = Paint.Style.FILL
    ink.color = Color.rgb(13, 28, 34)
    canvas.drawRoundRect(0f, 0f, W, H, ROUND, ROUND, ink)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 2f
    ink.color = Color.rgb(40, 104, 124)
    canvas.drawRoundRect(1.5f, 1.5f, W - 1.5f, H - 1.5f, 19f, 19f, ink)
    ink.style = Paint.Style.FILL
    ink.color = ColorUtils.setAlphaComponent(QUIET, 178)
    canvas.drawRoundRect(W / 2 - 22f, 4f, W / 2 + 22f, 8f, 2f, 2f, ink)

    if (status != said || layout == null) {
      said = status
      words.textSize = 16.5f
      words.color = BRIGHT
      words.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      layout = StaticLayout.Builder.obtain(status, 0, status.length, words, (W - 32f).toInt())
        .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.02f).build()
    }
    layout?.let {
      canvas.save()
      // In the middle of its room, however many lines there are.
      canvas.translate(16f, 8f + (STATUS_ROOM - it.height).coerceAtLeast(0f) / 2)
      it.draw(canvas)
      canvas.restore()
    }

    for (control in controls) {
      if (!control.shown) continue
      val at = control.at
      val usable = control.usable
      val target = targets[control]
      val hovered = usable && target?.isHovered == true
      val pressed = usable && target?.isPressed == true
      val text = control.text
      val stopping = control.look == DockControl.Look.GO && control.source != null && text == context.getString(R.string.stop)
      val (colour, fill) = when {
        !usable -> DIM to Color.rgb(13, 28, 34)
        control.look == DockControl.Look.MODE && control.checked -> STAR_GOLD to Color.rgb(52, 44, 20)
        stopping -> QUIET to Color.rgb(40, 58, 66)
        control.look == DockControl.Look.GO -> GO to Color.rgb(24, 92, 78)
        control.look == DockControl.Look.BRIGHT -> BRIGHT to Color.rgb(18, 50, 62)
        else -> QUIET to Color.rgb(30, 46, 54)
      }
      edge(canvas, at, colour, fill, if (control.look == DockControl.Look.MODE && control.checked) 3.5f else 2.5f, hovered, pressed)
      var inset = 0f
      if (control.look == DockControl.Look.GO) {
        // The triangle that means play, as on the song console; a square once there is something to stop.
        inset = 22f
        ink.color = colour
        val x = at.left + 22f
        if (stopping) canvas.drawRect(x - 7f, at.centerY() - 7f, x + 7f, at.centerY() + 7f, ink) else {
          shape.rewind()
          shape.moveTo(x + 8f, at.centerY())
          shape.lineTo(x - 7f, at.centerY() - 9f)
          shape.lineTo(x - 7f, at.centerY() + 9f)
          shape.close()
          canvas.drawPath(shape, ink)
        }
      }
      ink.color = if (usable) Color.WHITE else DIM
      ink.textAlign = Paint.Align.CENTER
      ink.typeface = if (control.look == DockControl.Look.GO || control.checked) bold else Typeface.create("sans-serif-medium", Typeface.NORMAL)
      fit(text, if (control.look == DockControl.Look.GO) 23f else 19f, at.width() - 14f - inset)
      canvas.drawText(text, at.centerX() + inset / 2, at.centerY() + ink.textSize * .36f, ink)
    }
    val (done, goal) = today
    val room = controls.firstOrNull { it.name == "Songs" }
    if (room != null && !room.shown && goal > 0) {
      // No button: no edge. A count and what it is a count of, gold once the day's goal is reached.
      val at = room.at
      ink.textAlign = Paint.Align.CENTER
      ink.typeface = bold
      ink.color = if (done >= goal) STAR_GOLD else BRIGHT
      ink.textSize = 20f
      canvas.drawText("$done/$goal", at.centerX(), at.centerY() + 2f, ink)
      ink.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      ink.color = QUIET
      ink.textSize = 12.5f
      canvas.drawText(context.getString(R.string.dock_today), at.centerX(), at.centerY() + 17f, ink)
    }
    canvas.restore()
  }

  companion object {
    const val W = 640f
    const val H = 180f
    const val ROUND = 20f
    /** Where the taps for the upper row of buttons end and those for the lower begin, half-way between the two as drawn. */
    private const val SEAM = 124f
    /** The buttons at the ends are drawn this far in from the sides, and take the taps out to them. */
    private const val EDGE = 8f
    const val STATUS_ROOM = 58f
    /** A second tap this soon after one that was taken is the same tap, come twice. */
    const val TAP_GAP_MS = 400L
    private val BRIGHT = Color.rgb(104, 229, 238)
    private val QUIET = Color.rgb(160, 186, 196)
    private val DIM = Color.rgb(72, 92, 100)
    private val GO = Color.rgb(96, 232, 176)
  }
}

/** The trainer's console in the room, as the studio uses it: the one drawn by hand, or the one made of Material components. */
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
 * The trainer's home in the room when it is played on a real piano: a small console in place of the
 * app's own window, which in a full space is a sheet of ordinary Android screen hanging in the air. The
 * console has what is wanted there and no more: what the trainer has to say, the drills, Start, Songs,
 * the note guide and the way out. Everything else is in the app's window, one tap away under Menu.
 *
 * The note to play is on a card above it, the same card that stands at the keys once they are lined
 * up: until then there is nowhere at the keys to put one, and the app's window, where the note would
 * have been read, is away.
 *
 * It starts under where the app's window was. Once the keys are lined up it stands over the back of the
 * piano, where a music stand would be and where Songs then opens, unless the player has moved it: it can
 * be taken hold of and put anywhere. It goes back to its own place when the app comes back into view, so
 * that a console left somewhere out of sight is never lost for good: without the app's window there
 * would be no other way to it.
 *
 * @param keys where the piano's keys are, once they have been lined up.
 * @param cardAtKeys whether the note to play is shown on a card at the keys, or that card is busy with the steps of lining up.
 * @param menuOpen whether the app's own window is showing beside the console.
 * @param menu the player asks for that window, or to have it put away again.
 */
internal class SpatialDock(private val activity: MainActivity, private val session: Session, private val keys: () -> KeyboardSpan?,
  private val cardAtKeys: () -> Boolean, private val menuOpen: () -> Boolean, menu: () -> Unit) : StudioConsole {
  private fun button(id: Int) = activity.findViewById<View>(id)

  private val controls = run {
    val modes = listOf(R.id.modeLetters to R.string.mode_letters_short, R.id.modeFinger to R.string.mode_finger,
      R.id.modeBoth to R.string.mode_both, R.id.modeRuns to R.string.mode_runs)
    modes.mapIndexed { i, (id, label) ->
      DockControl(activity.getString(label), button(id), RectF(8f + i * 121f, ROW_A, 125f + i * 121f, ROW_A + 48f), DockControl.Look.MODE,
        { activity.getString(label) })
    } + listOf(
      DockControl("Start", button(R.id.btnStart), RectF(496f, ROW_A, 632f, ROW_A + 48f), DockControl.Look.GO),
      DockControl("Songs", button(R.id.studioSongs), RectF(8f, ROW_B, 118f, ROW_B + 44f), DockControl.Look.BRIGHT),
      DockControl("Note guide", button(R.id.studioGuide), RectF(124f, ROW_B, 306f, ROW_B + 44f), DockControl.Look.QUIET),
      DockControl("Piano", button(R.id.studioInstrument), RectF(312f, ROW_B, 474f, ROW_B + 44f), DockControl.Look.QUIET),
      DockControl("Menu", null, RectF(480f, ROW_B, 562f, ROW_B + 44f), DockControl.Look.QUIET,
        { activity.getString(if (menuOpen()) R.string.dock_menu_hide else R.string.dock_menu) }, menu),
      DockControl("Leave", button(R.id.studioSpace), RectF(568f, ROW_B, 632f, ROW_B + 44f), DockControl.Look.QUIET,
        { activity.getString(R.string.dock_leave) }))
  }
  val view = DockView(activity, controls)
  private val panel = PanelEntity.create(session, view, FloatSize2d(WIDTH, HEIGHT), "Piano trainer", Pose()).apply {
    cornerRadius = .010f
    setEnabled(false)
    parent = session.scene.activitySpace
  }
  /** The note to play, and between rounds the way into one. */
  val card = KeyboardPromptView(activity).apply {
    setOnClickListener { if (offersStart) activity.studioStartRound() }
    // Having a listener makes a view clickable. It is only so while a tap would do something.
    isClickable = false
    isFocusable = false
  }
  /** Above the console and part of it: where the console is taken, the card goes. */
  private val prompt = try {
    PanelEntity.create(session, card, FloatSize2d(CARD_WIDTH, CARD_HEIGHT), "Piano hand and note",
      Pose(Vector3(0f, HEIGHT / 2 + CARD_GAP + CARD_HEIGHT / 2, 0f)), panel).apply {
      // As the card is drawn. It is drawn larger here than at the keys, and its corners with it.
      cornerRadius = CARD_WIDTH * KeyboardPromptView.ROUND / KeyboardPromptView.W
      setEnabled(false)
    }
  } catch (e: RuntimeException) {
    // No console without its card: and none of it left behind in the room.
    try { panel.parent = null } catch (ignored: RuntimeException) { }
    throw e
  }
  private var prompting = false
  private val clock = Handler(Looper.getMainLooper())
  private val watch = object : Runnable {
    override fun run() {
      view.today = activity.studioToday()
      view.sync()
      // The card at the keys comes and goes with the note guide, which lines itself up when it can.
      if (prompting != promptWanted) cue()
      // The keys may have been lined up since, or the space they are drawn in moved.
      try {
        stand?.let { settle(it) }
        failure = null
      } catch (e: RuntimeException) {
        // Four times a second: said once for each thing that goes wrong, not each time it does.
        if (failure != e.toString()) DiagLog.log("studio", "the console could not be put in its place: $e")
        failure = e.toString()
      }
      clock.postDelayed(this, WATCH_MS)
    }
  }
  private var failure: String? = null
  /** Where the console was last put by the app, at what size, and whether that was at the keys. */
  private var put: Pose? = null
  private var putScale = 1f
  private var atKeys = false
  /** Where the console stands over the piano, in the space the keys were measured in: kept once the keys themselves are forgotten. */
  private var overKeys: Pose? = null
  /** The player has hold of the console, or has put it somewhere of their own. */
  private var held = false
  private var byHand = false
  private var stand: PanelEntity? = null
  override var shown = false
    private set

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
          DiagLog.log("studio", String.format(java.util.Locale.US, "console moved by hand to %.2f %.2f %.2f m: it is left there until the app comes back into view",
            finalPose.translation.x, finalPose.translation.y, finalPose.translation.z))
          // The device stands what it moves upright. It is read from above here: leant back again, where it was put.
          clock.post {
            try {
              val at = panel.getPose()
              val lean = KeyboardSpan.leaning(at.rotation)
              if (!held && at.rotation.dot(lean).let { it * it } < .9999f) panel.setPose(Pose(at.translation, lean))
            } catch (e: RuntimeException) {
              DiagLog.log("studio", "the console could not be leant back where it was put: $e")
            }
          }
        }
      })
      panel.addComponent(grip)
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "the console cannot be moved by hand on this device: $e")
    }
  }

  /**
   * Whether the player has taken the console somewhere of their own. It is left there. The device says
   * so when it will; where it does not, the console turning up somewhere the app did not put it says the same.
   */
  private val moved get() = held || byHand || put?.let { (panel.getPose().translation - it.translation).length > MOVED } == true

  /** Forgets where the player put the console: the next time it is settled it is back in its own place. */
  override fun home() {
    if (byHand || put != null && moved) DiagLog.log("studio", "console back in its own place")
    held = false
    byHand = false
    put = null
  }

  /**
   * Puts the console where it belongs now: over the keys once they are lined up, and until then where the
   * app's window is. Not if the player has put it somewhere themselves.
   *
   * @param stand the app's own window.
   */
  override fun settle(stand: PanelEntity) {
    this.stand = stand
    if (put != null && moved) return
    val scene = session.scene
    // Kept in the space the keys were measured in: the device moves that against the space things are
    // drawn in now and then, and the piano has not moved.
    keys()?.let { overKeys = it.standPose }
    val over = overKeys
    if (over != null && (keys() != null || atKeys)) {
      // Over the back of the piano, facing the player, at its own size: what is at the keys is seen from half a metre.
      place(scene.perceptionSpace.transformPoseTo(over, scene.activitySpace), 1f, true)
    } else if (put == null || !atKeys) {
      // Under the app's window and a little nearer, so that the two can be seen together when the window is
      // asked for, and as much larger than drawn as that window is: it is as far away.
      val (at, scale) = try {
        stand.getPose(Space.ACTIVITY) to stand.getScale(Space.ACTIVITY)
      } catch (e: IllegalStateException) {
        // A window that is not in the activity's space is taken at its word about where it is.
        stand.getPose() to stand.getScale()
      }
      val down = stand.size.height / 2 + STAND_GAP + HEIGHT / 2
      place(Pose(at.translation + at.rotation * Vector3(0f, -down * scale, STAND_NEARER * scale), at.rotation), scale, false)
    }
  }

  private fun place(at: Pose, scale: Float, keys: Boolean) {
    // Worked out afresh each time, the same place comes out a hair different: that is not a reason to move.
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

  override fun say(text: String) { view.status = text }

  /** With the app's window showing, the note to play is read there. */
  private val promptWanted get() = shown && !cardAtKeys() && !menuOpen()

  /** The prompt has changed, a round has begun or ended, or the card at the keys has come or gone. */
  override fun cue() {
    val wanted = promptWanted
    if (wanted) {
      val asked = activity.studioKeyboardPrompt()
      val between = !activity.studioRoundRunning()
      card.apply {
        if (asked != null) {
          display(asked)
        } else if (between) {
          // Between rounds the card is the way back in, as it is at the keys.
          val summary = activity.studioRoundSummary()
          display(if (summary == null) KeyboardNotice(KeyboardNotice.Badge.PLAY, activity.getString(R.string.dock_card_ready),
            activity.getString(R.string.dock_card_ready_detail), KeyboardNotice.Tone.GOOD)
          else KeyboardNotice(KeyboardNotice.Badge.PLAY, summary[0], summary[1], KeyboardNotice.Tone.GOOD))
        }
        // Otherwise the answered prompt stays for the brief pause before the next.
        progress(activity.studioRoundDone(), if (between || activity.studioRoundLength() < 0) 0 else activity.studioRoundLength())
        sprint(if (between) 0 else activity.studioSprintLeftSeconds(), if (between || activity.studioRoundLength() >= 0) 0 else -activity.studioRoundLength())
        if (between) {
          result(null, false)
          momentum(0, 0)
        }
        // Where the note is cannot be shown until the keys are known.
        offerHint(false)
        offerStart(between)
      }
    }
    if (wanted == prompting) return
    prompting = wanted
    prompt.setEnabled(wanted)
  }

  /** A scored press: the time of a right one, a shake of the head for a wrong one. */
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

  /** The right key, with a hand or a finger that was not asked for. */
  override fun notAsAsked(words: String, again: Boolean) { if (prompting) card.wrongHand(words, again) }

  override fun show(show: Boolean) {
    if (show == shown) {
      if (show) {
        view.sync()
        // The app's window may have come or gone beside it, and with it the note to play.
        cue()
      }
      return
    }
    clock.removeCallbacks(watch)
    // Put away, it is no longer kept up, whatever the device makes of being asked.
    if (!show) shown = false
    panel.setEnabled(show)
    shown = show
    cue()
    // The app's buttons change under their own steam: a round ends, a guide lines itself up.
    if (show) watch.run()
  }

  override fun close() {
    clock.removeCallbacks(watch)
    shown = false
    prompting = false
    try {
      prompt.parent = null
      panel.parent = null
    } catch (e: RuntimeException) {
      DiagLog.log("studio", "console already unavailable: $e")
    }
  }

  companion object {
    const val WIDTH = .320f
    const val HEIGHT = WIDTH * DockView.H / DockView.W
    /** Wider than the card at the keys, which is read from half a metre: this one may be read from across the room. */
    const val CARD_WIDTH = .200f
    const val CARD_HEIGHT = CARD_WIDTH * KeyboardPromptView.H / KeyboardPromptView.W
    const val CARD_GAP = .010f
    private const val ROW_A = 72f
    private const val ROW_B = 128f
    private const val WATCH_MS = 250L
    private const val MOVED = .02f
    private const val SAME = .004f
    /** Between the app's window and the console under it, and how much nearer the console is, in that window's own metres. */
    const val STAND_GAP = .012f
    const val STAND_NEARER = .040f
  }
}
