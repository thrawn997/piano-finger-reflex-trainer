package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import android.text.TextPaint
import android.view.Choreographer
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import androidx.annotation.RequiresApi
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** The colours a key can be lit in on the water. */
internal object Glow {
  const val BLACK_KEY = 0xC79BFF
  const val RIGHT = 0x6DFFB4
  const val WRONG = 0xFF5D73
  const val GOLD = 0xFFD56B
  const val PLAIN = 0x8FEFFF
}

/**
 * What is going on on the water, apart from how it is drawn: the light from the last keys played, and how
 * lively it all is. Places are metres to the right of the middle of the water, and metres out from its near edge.
 */
internal class Water {
  val hits = FloatArray(HITS * 4)
  val hues = FloatArray(HITS * 3)
  private val midis = IntArray(HITS) { -1 }
  private val at = LongArray(HITS) { -GONE_MS }
  private val strength = FloatArray(HITS)

  /** 0 for still water and a quiet sky, 1 for the best there is; [settle] lets it follow gently. */
  var goal = CALM
  var energy = CALM
    private set

  /** A key has been played: its light runs out over the water from [x]. */
  fun play(midi: Int, x: Float, hue: Int, force: Float, now: Long) {
    var slot = 0
    for (i in 1 until HITS) if (at[i] < at[slot]) slot = i
    midis[slot] = midi
    at[slot] = now
    strength[slot] = force
    hits[slot * 4] = x
    paint(hues, slot, hue)
  }

  /** Light runs along the keys from the lowest to the highest, one place after another. */
  fun sweep(from: Float, to: Float, hue: Int, now: Long) {
    for (i in 0 until SWEEP) play(-1, from + (to - from) * i / (SWEEP - 1), hue, .9f, now + i * SWEEP_STEP_MS)
  }

  /** The key just played turns out to be right or wrong, or belongs to a hand: its light takes that colour. */
  fun judge(midi: Int, hue: Int, now: Long): Boolean {
    var slot = -1
    for (i in 0 until HITS) if (midis[i] == midi && now - at[i] < JUDGED_MS && (slot < 0 || at[i] > at[slot])) slot = i
    if (slot < 0) return false
    paint(hues, slot, hue)
    return true
  }

  /** Brings everything to [now], for the next picture. */
  fun settle(now: Long, elapsed: Float, reach: Float) {
    energy += (goal - energy) * (1f - exp(-elapsed * if (goal > energy) 2.2f else .8f))
    for (i in 0 until HITS) {
      val age = now - at[i]
      hits[i * 4 + 1] = age / 1000f
      hits[i * 4 + 2] = if (age in 0 until GONE_MS) strength[i] else 0f
      hits[i * 4 + 3] = reach
    }
  }

  /** Whether anything is moving quickly enough to want every picture the display can show. */
  fun busy(now: Long) = at.any { now - it < GONE_MS }

  private fun paint(into: FloatArray, slot: Int, rgb: Int) {
    for (part in 0..2) into[slot * 3 + part] = (rgb shr (16 - 8 * part) and 255) / 255f
  }

  companion object {
    /** As many as the shader has room for. */
    const val HITS = 12
    const val CALM = .22f
    const val SWEEP = 9
    const val SWEEP_STEP_MS = 55L
    /** The light of a key is gone after this long. */
    const val GONE_MS = 2400L
    /** A verdict may colour a key this long after it was played. */
    const val JUDGED_MS = 1200L
  }
}

/**
 * A see-through surface painted by the shader called [picture], in assets/stage. Nothing on it can be
 * pressed, and the device's pointer stays off it.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal abstract class PaintedView(context: Context, val picture: String, private val metres: FloatSize2d) : View(context) {
  private val shader = RuntimeShader(context.assets.open("stage/$picture.agsl").bufferedReader().use { it.readText() })
  private val ink = Paint().also { it.shader = shader }
  /** What the shader is told, written down as well while someone wants to know. */
  private var told: MutableMap<String, FloatArray>? = null
  var seconds = 0f
  var reveal = 0f
  var scene = Night.LAKE

  init {
    isClickable = false
    isFocusable = false
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
  }

  /** Hands the shader what has changed since the last picture. */
  protected open fun feed() {
    tell("size", width.toFloat(), height.toFloat())
    tell("metres", metres.width, metres.height)
    tell("time", seconds)
    tell("reveal", reveal)
  }

  protected fun tell(name: String, vararg values: Float) = tellAll(name, values)

  protected fun tellAll(name: String, values: FloatArray) {
    shader.setFloatUniform(name, values)
    told?.put(name, values.copyOf())
  }

  protected fun tellColour(name: String, rgb: Int) =
    tell(name, Color.red(rgb) / 255f, Color.green(rgb) / 255f, Color.blue(rgb) / 255f)

  /** Everything the shader would be told for a picture now: enough to draw the same one somewhere else. */
  fun facts(): Map<String, FloatArray> {
    val facts = mutableMapOf<String, FloatArray>()
    told = facts
    feed()
    told = null
    return facts
  }

  override fun onDraw(canvas: Canvas) {
    // A canvas in memory cannot run a shader. Nothing is lost: it is only a picture.
    if (!canvas.isHardwareAccelerated) return
    feed()
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ink)
  }

  override fun onTouchEvent(event: MotionEvent) = false

  override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon? =
    PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class LakeView(context: Context, metres: FloatSize2d, private val water: Water, private val fireworks: Fireworks) :
  PaintedView(context, "lake", metres) {
  override fun feed() {
    super.feed()
    tell("energy", water.energy)
    tell("moon", LakeStage.MOON)
    tell("shore", LakeStage.EYE_UP, LakeStage.EYE_BACK)
    tellColour("cool", 0x7FE9FF)
    tellColour("warm", scene.warm)
    tellColour("ridge", scene.ridge)
    tellAll("hits", water.hits)
    tellAll("hues", water.hues)
    tellAll("air", scene.air)
    tellAll("bursts", fireworks.bursts)
    tellAll("fires", fireworks.hues)
  }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class SkyView(context: Context, metres: FloatSize2d, private val water: Water, private val climb: Climb, private val fireworks: Fireworks) :
  PaintedView(context, "sky", metres) {
  override fun feed() {
    super.feed()
    tell("energy", water.energy)
    tell("moon", LakeStage.MOON)
    tellColour("night", scene.night)
    tellColour("ridge", scene.ridge)
    tellColour("dusk", scene.dusk)
    tellColour("pale", scene.light)
    tellAll("air", scene.air)
    tellAll("steps", Climb.STARS)
    tell("path", climb.shown)
    tell("climb", climb.at)
    tell("near", climb.near)
    tell("flash", climb.flash)
    tellAll("marks", climb.marks)
    tellAll("bursts", fireworks.bursts)
    tellAll("fires", fireworks.hues)
  }
}

/** The name of the step the player is on, by its star. */
internal class StepNameView(context: Context) : View(context) {
  private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Look.semibold(context)
    color = Look.SKY
    textAlign = Paint.Align.CENTER
    letterSpacing = .08f
  }
  private val large = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Look.semibold(context)
    color = Color.WHITE
    textAlign = Paint.Align.CENTER
  }
  private val field = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99071026.toInt() }
  private var step = ""
  private var name = ""

  fun tell(step: String, name: String) {
    if (this.step == step && this.name == name) return
    this.step = step
    this.name = name
    contentDescription = "$step. $name"
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    val h = height.toFloat()
    small.textSize = h * .27f
    large.textSize = h * .44f
    val most = width * .94f
    large.measureText(name).let { if (it > most) large.textSize *= most / it }
    val half = maxOf(small.measureText(step), large.measureText(name)) / 2 + h * .22f
    val middle = width / 2f
    canvas.drawRoundRect(middle - half, 0f, middle + half, h, h * .34f, h * .34f, field)
    canvas.drawText(step, middle, h * .36f, small)
    canvas.drawText(name, middle, h * .80f, large)
  }
}

/**
 * The world behind the keys: a lake at night that starts where the piano ends. The water is what is being
 * played now, and sends light and rings out from every key; the sky over its far shore is how it is going.
 *
 * Both are ordinary see-through panels, as the cards are, with a shader for a picture: models with
 * see-through parts have never been shown on the glasses, and panels always have. They stand in the space
 * the keys were measured in and are moved when the device moves that, as everything at the piano is.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class LakeStage(
  context: Context,
  private val session: Session,
  /** The keys as they are drawn now, or null while they are not known. */
  private val keys: () -> KeyboardSpan?,
  private val log: (String) -> Unit,
) {
  val water = Water()
  val climb = Climb()
  private val fireworks = Fireworks()
  private val lakeSize = FloatSize2d(WIDTH, WaterLevel.DEPTH)
  private val skySize = FloatSize2d(SKY_WIDTH, SKY_HEIGHT)
  private val lakeView = LakeView(context, lakeSize, water, fireworks)
  private val skyView = SkyView(context, skySize, water, climb, fireworks)
  private val nameView = StepNameView(context)
  private var name: PanelEntity? = null
  private var nameShown = false
  private var step = 0
  private var lake: PanelEntity? = null
  private var sky: PanelEntity? = null
  private var middle = Vector3.Zero
  private var across = Vector3.Right
  private var known: KeyboardSpan? = null
  private var placedAt = 0L
  private var put: Pose? = null
  private var above: Pose? = null

  /** Something else is being watched, and drawn many times a second: the water makes do with fewer pictures. */
  var aside = false

  private var night = Night.LAKE
  private var before = Night.LAKE
  /** How far the sky has turned from the night it had [before] to the one it is to have, from 0 to 1. */
  private var turned = 1f

  private var wanted = false
  private var shown = false
  private var ticking = false
  private var openedAt = 0L
  private var lastTick = 0L
  private var lakeAt = 0L
  private var skyAt = 0L

  // How it runs on the device, for the log: how many pictures, and how many of them came late.
  private var wasBusy = false
  private var pictures = 0
  private var late = 0
  private var saidAt = 0L
  /** The same for the fireworks by themselves, which are the most there is to draw at once: -1 when there are none. */
  private var festivePictures = -1
  private var festiveLate = 0

  private val beat = object : Choreographer.FrameCallback {
    override fun doFrame(frameTimeNanos: Long) {
      if (!ticking) return
      // Asked for ahead of time and not at once: no beat passes without a picture, and the app can come to rest between them.
      Choreographer.getInstance().postFrameCallbackDelayed(this, tick(SystemClock.uptimeMillis()))
    }
  }

  /** Whether it is to be there. It comes up from the keys the first time, and is simply there after that. */
  fun show(on: Boolean) {
    if (wanted == on) return
    wanted = on
    if (on) start() else stop()
  }

  private fun start() {
    if (ticking) return
    ticking = true
    lastTick = SystemClock.uptimeMillis()
    placedAt = 0L
    Choreographer.getInstance().postFrameCallback(beat)
  }

  /** Something has happened that is to be seen in the very next picture. */
  private fun wake() {
    if (!ticking) return
    Choreographer.getInstance().removeFrameCallback(beat)
    Choreographer.getInstance().postFrameCallback(beat)
  }

  private fun stop() {
    ticking = false
    Choreographer.getInstance().removeFrameCallback(beat)
    enable(false)
  }

  private fun enable(on: Boolean) {
    if (shown == on) return
    shown = on
    lake?.setEnabled(on)
    sky?.setEnabled(on)
    if (!on) nameTheStep(false)
  }

  /** One beat, and how long the next may wait. */
  private fun tick(now: Long): Long {
    val elapsed = ((now - lastTick) / 1000f).coerceIn(0f, .25f)
    lastTick = now
    if (now - placedAt >= PLACE_MS || placedAt == 0L) {
      placedAt = now
      val span = keys()
      if (span == null) { enable(false); return PLACE_MS }
      place(span)
      enable(true)
      if (openedAt == 0L) openedAt = now
    }
    if (!shown) return PLACE_MS
    water.settle(now, elapsed, WaterLevel.DEPTH)
    fireworks.settle(now)
    val seconds = (now - openedAt) / 1000f
    val reveal = (seconds / REVEAL_S).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    if (reveal > .8f && climb.settle(elapsed)) fireworks.show(3, now)
    nameTheStep(climb.settled && climb.shown > .9f)
    if (turned < 1f) {
      turned = (turned + elapsed / TURN_S).coerceAtMost(1f)
      val at = if (turned == 1f) night else before.towards(night, turned * turned * (3f - 2f * turned))
      lakeView.scene = at
      skyView.scene = at
    }
    val festive = fireworks.busy(now)
    val busy = reveal < 1f || festive || water.busy(now)
    if (busy && wasBusy) {
      pictures++
      if (!aside && now - lakeAt > LATE_MS) late++
    }
    wasBusy = busy
    if (festive) {
      festivePictures++
      if (festivePictures > 0 && now - lakeAt > LATE_MS) festiveLate++
    } else if (festivePictures >= 0) {
      log("the fireworks are over: $festivePictures pictures, $festiveLate of them late")
      festivePictures = -1
      festiveLate = 0
    }
    lakeAt = now
    lakeView.seconds = seconds % WRAP_S
    lakeView.reveal = reveal
    lakeView.invalidate()
    if (reveal < 1f || climb.moving || festive || now - skyAt >= SKY_MS) {
      skyAt = now
      skyView.seconds = seconds % WRAP_S
      skyView.reveal = reveal
      skyView.invalidate()
    }
    if (saidAt == 0L) saidAt = now
    if (now - saidAt > SAY_MS && pictures > 0) {
      saidAt = now
      log("the water: $pictures pictures while it moved, $late of them late")
      pictures = 0
      late = 0
    }
    return if (!busy && !climb.moving) CALM_WAIT_MS else if (aside && !festive) ASIDE_WAIT_MS else BUSY_WAIT_MS
  }

  /** Puts both where [span], which is in the space the keys were measured in, says they belong. */
  private fun place(span: KeyboardSpan) {
    known = span
    val low = span.at(span.first)
    val high = span.at(span.last)
    val flat = Vector3(high.x - low.x, 0f, high.z - low.z)
    across = flat / flat.length
    val back = span.standBack.let { Vector3(it.x, 0f, it.z) }.let { it / it.length }
    val level = KeyboardSpan.level(across)
    middle = (low + high) * .5f
    val near = middle + back * WaterLevel.BEHIND_KEYS + Vector3.Up * WaterLevel.at(WaterLevel.BEHIND_KEYS)
    // Lying down with its far end a little higher, so that more of it is seen from over the keys.
    val slope = WaterLevel.DEGREES * PI.toFloat() / 180f
    val out = back * cos(slope) + Vector3.Up * sin(slope)
    val scene = session.scene
    fun drawn(at: Pose) = scene.perceptionSpace.transformPoseTo(at, scene.activitySpace)
    val water = drawn(Pose(near + out * (WaterLevel.DEPTH / 2f), level * Quaternion.fromAxisAngle(Vector3.Right, WaterLevel.DEGREES - 90f)))
    val above = drawn(Pose(near + out * WaterLevel.DEPTH + back * .01f + Vector3.Up * (SKY_HEIGHT / 2f), level))
    val was = put
    if (was != null && (was.translation - water.translation).length < MOVED_M &&
      was.rotation.dot(water.rotation).let { it * it } > STEADY) return
    put = water
    this.above = above
    if (lake == null) {
      sky = picturePanel(session, skyView, skySize, SKY_PIXELS, "Night sky", scene.activitySpace, above, log)
      lake = picturePanel(session, lakeView, lakeSize, LAKE_PIXELS, "Night lake", scene.activitySpace, water, log)
      name = picturePanel(session, nameView, FloatSize2d(NAME_WIDTH, NAME_HEIGHT), NAME_PIXELS, "Your step", scene.activitySpace, above, log)
    } else {
      sky?.setPose(above)
      lake?.setPose(water)
    }
    putName()
  }

  /** Where the player is on the path: the steps done, how near the next is to its mark, what it is called, and the steps after it that were reached [early], counted from 0. */
  fun path(done: Int, near: Float, step: String, name: String, early: List<Int> = emptyList()) {
    climb.tell(done, near, early)
    this.step = done
    nameView.tell(step, name)
    putName()
  }

  /** The steps the player looks at on the console, counted from 1, that are not their own. */
  fun look(steps: IntRange?) {
    climb.look(steps?.let { it.first - 1..it.last - 1 })
    wake()
  }

  /** How much of the path is seen: all of it between rounds, a little in one, and none in a song, which has a sky of its own. */
  fun showPath(strength: Float) { climb.goal = strength }

  private fun nameTheStep(on: Boolean) {
    if (on == nameShown) return
    nameShown = on
    name?.setEnabled(on)
  }

  /** Over the star, and a little to its left: the way on climbs to the right. */
  private fun putName() {
    val star = 2 * step.coerceIn(0, LessonPath.STEPS - 1)
    val x = (Climb.STARS[star] - .050f).coerceIn(NAME_WIDTH / 2 - .68f, .5f)
    val y = Climb.STARS[star + 1] + .042f + NAME_HEIGHT / 2 - SKY_HEIGHT / 2
    val sky = above ?: return
    name?.setPose(Pose(sky.translation + sky.rotation * Vector3(x, y, .02f), sky.rotation))
  }

  /** How far right of the middle of the water a point is, in the space the keys were measured in. */
  fun along(point: Vector3) = (point.x - middle.x) * across.x + (point.z - middle.z) * across.z

  /** A key was played, in a round or out of one: its light runs out over the water. */
  fun play(midi: Int, velocity: Int, now: Long = SystemClock.uptimeMillis()) {
    if (!shown) return
    val x = keyX(midi) ?: return
    val hue = if (StudioKeys.whiteIndex(midi) >= 0) Glow.PLAIN else Glow.BLACK_KEY
    water.play(midi, x, hue, force(velocity), now)
    wake()
  }

  /** What the app made of a key that was just played, in the colour that says so. */
  fun judge(midi: Int, hue: Int, now: Long = SystemClock.uptimeMillis()) {
    if (!shown) return
    if (!water.judge(midi, hue, now)) water.play(midi, keyX(midi) ?: return, hue, 1f, now)
    wake()
  }

  /** Light runs along all the keys: they have been found, a round has been finished, or ten in a row played in a song. */
  fun sweep(hue: Int, now: Long = SystemClock.uptimeMillis()) {
    val span = known ?: return
    if (!shown) return
    water.sweep(along(span.at(span.first)), along(span.at(span.last)), hue, now)
    wake()
  }

  /** Something has fallen into the water near the keys, [x] to the right of its middle. */
  fun splash(x: Float, hue: Int, now: Long = SystemClock.uptimeMillis()) {
    if (!shown) return
    water.play(-1, x, hue, 1.1f, now)
    wake()
  }

  /** The night over the lake turns slowly into [to]: every song has its own. */
  fun night(to: Night) {
    if (to === night) return
    before = skyView.scene
    night = to
    turned = 0f
    to.weather?.let { log("the weather over the lake: ${it.name.lowercase()}") }
  }

  /** Fireworks over the far shore, one for each of the [stars] that were earned. */
  fun celebrate(stars: Int, now: Long = SystemClock.uptimeMillis()) {
    if (!shown) return
    fireworks.show(stars, now)
    wake()
  }

  /** How it is going, from 0 to 1. */
  fun liven(to: Float) {
    water.goal = Water.CALM + (1f - Water.CALM) * to.coerceIn(0f, 1f)
  }

  // Where the keys were when last looked, a moment ago: a key that is played waits for nothing.
  private fun keyX(midi: Int): Float? = known?.lightPose(midi)?.let { along(it.translation) }

  fun close() {
    wanted = false
    stop()
    for (panel in listOfNotNull(name, lake, sky)) panel.parent = null
    name = null
    lake = null
    sky = null
  }

  companion object {
    /** Metres, in the room: the water starts behind the keys and reaches out over the back of the piano, as [WaterLevel] says. */
    const val WIDTH = 1.15f
    const val SKY_WIDTH = 1.7f
    const val SKY_HEIGHT = .55f
    const val MOON = .20f
    /** Where the eye of someone seated is, from the near edge of the water: what its rows are spaced for. */
    const val EYE_UP = .39f
    const val EYE_BACK = .47f
    /** The step's name is read from a metre and a quarter. */
    const val NAME_WIDTH = .300f
    const val NAME_HEIGHT = .068f
    private const val LAKE_PIXELS = 1000f
    private const val SKY_PIXELS = 900f
    private const val NAME_PIXELS = 2200f

    private const val PLACE_MS = 250L
    /** Moved or turned by less than this, everything is left where it is. */
    private const val MOVED_M = .0015f
    private const val STEADY = .99999f
    private const val REVEAL_S = 3.2f
    private const val TURN_S = 1.8f
    /** The shader's time starts again after this long, so that it never runs out of digits. */
    private const val WRAP_S = 1800f
    /** How long a beat waits before it asks for the next: a little less than two pictures of a display that makes 120 a second. */
    private const val BUSY_WAIT_MS = 10L
    private const val CALM_WAIT_MS = 30L
    private const val ASIDE_WAIT_MS = 22L
    private const val SKY_MS = 30L
    private const val LATE_MS = 34L
    private const val SAY_MS = 60_000L

    fun force(velocity: Int) = .55f + .65f * (velocity.coerceIn(1, 127) / 127f)
  }
}
