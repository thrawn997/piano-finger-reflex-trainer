package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.text.TextPaint
import android.view.View
import androidx.core.graphics.withTranslation
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Keys lit whole, with their names on them: one that sounds, one that was played, and one to be played next; and under these the keys that fit,
 * for as long as they do. In metres: to the right of the middle of the picture, and out from the line that is [before] over its lower edge.
 */
internal class KeyLightsView(context: Context) : View(context) {
  private class Light(val midi: Int, val hue: Int, val at: Long, val until: Long)

  /** The width of the picture, and how much of it is before the line. */
  var wide = 1f
  var before = 0f
  /** How much longer a name is drawn than it is, for being seen from the front of what it lies on. */
  var longer = 1f
  /** The names stand where they are seen past a hand that lies on the keys, and not where there is most room for them. */
  var past = false
  /** What shows of a key: null where there is none to be lit. */
  var face: (Int) -> KeyFace? = { null }
    set(value) {
      field = value
      invalidate()
    }

  /** What a key is called. */
  private var called: (Int) -> String = FallingStar::name

  private val lights = ArrayList<Light>()
  /** The key to be played next, or -1. */
  var asked = -1
    private set
  private var askedIn = Look.MINT
  /** The keys that fit, and those that fit best, and since when these do. */
  var fitting: Collection<Int> = emptyList()
    private set
  var best: Set<Int> = emptySet()
    private set
  private var bestAt = 0L
  /** The keys that are lit because they sound or were played, the last one last. */
  val lit get() = lights.map { it.midi }
  val burning get() = asked >= 0 || lights.isNotEmpty()

  private var now = 0L
  private var animate = true
  private var perMetre = 1f
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeJoin = Paint.Join.ROUND
  }
  private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Look.bold(context)
    textAlign = Paint.Align.CENTER
    strokeJoin = Paint.Join.ROUND
  }
  private val path = Path()

  /** Lights a key in the colour [hue] for [ms], and lets it fade after that. */
  fun strike(midi: Int, hue: Int, now: Long, ms: Long) {
    lights.removeAll { it.midi == midi }
    if (lights.size == MOST) lights.removeAt(0)
    lights += Light(midi, hue, now, now + ms)
    changed(now)
  }

  /** The key to be played next pulses in the colour [hue] until it is another, or -1. */
  fun ask(midi: Int, hue: Int, now: Long) {
    if (midi == asked && hue == askedIn) return
    asked = midi
    askedIn = hue
    changed(now)
  }

  /** The keys that fit stay lit from here on, each called by its [name], and none of them is one that fits best yet. */
  fun fit(keys: Collection<Int>, name: (Int) -> String) {
    fitting = keys
    called = name
    best = emptySet()
    invalidate()
  }

  /** The keys that fit best just now: they are brighter, flare as they come, and have their names on them. */
  fun best(keys: Set<Int>, now: Long) {
    if (keys == best) return
    best = keys
    bestAt = now
    invalidate()
  }

  /** All of it goes out at once. */
  fun out() {
    called = FallingStar::name
    if (!burning && fitting.isEmpty() && best.isEmpty()) return
    lights.clear()
    asked = -1
    fit(emptyList(), FallingStar::name)
    changed(now)
  }

  private fun changed(now: Long) {
    this.now = now
    contentDescription = (lit + listOf(asked).filter { it >= 0 }).joinToString(" ") { FallingStar.name(it) }
    invalidate()
  }

  fun frame(now: Long, animate: Boolean) {
    // What is lit all the while is drawn again only as long as it flares.
    if (!burning && (best.isEmpty() || this.now - bestAt > FLARE_MS)) return
    this.now = now
    this.animate = animate
    if (lights.removeAll { now >= it.until + if (animate) FADE_MS else 0L }) changed(now) else invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    if (width == 0) return
    perMetre = width / wide
    CornerPathEffect(ROUND * perMetre).let { line.pathEffect = it; fill.pathEffect = it }
    for (midi in fitting) if (midi !in best) key(canvas, midi, Look.EDGE, .06f, 0f, .0010f, .7f, named = false)
    if (best.isNotEmpty()) {
      val flare = if (animate) (1f - ((now - bestAt) / FLARE_MS.toFloat()).coerceIn(0f, 1f)).let { it * it } else 0f
      for (midi in best) if (midi != asked) key(canvas, midi, Look.SKY, .20f + .45f * flare, .5f * flare, .0016f + .0010f * flare, 1f)
    }
    if (asked >= 0 && asked !in lit) {
      val beat = if (animate) .5f + .5f * sin(now % 100_000L / 1000f * 2f * PI.toFloat() * BEATS) else 1f
      key(canvas, asked, askedIn, .22f + .38f * beat, .20f * beat, .0018f + .0008f * beat, 1f)
    }
    for (light in lights) {
      // It flares as it is struck, burns for as long as it sounds, and fades.
      val struck = if (animate) 1f - ((now - light.at) / STRUCK_MS).coerceIn(0f, 1f) else 0f
      val left = 1f - if (animate) ((now - light.until) / FADE_MS.toFloat()).coerceIn(0f, 1f) else 0f
      key(canvas, light.midi, light.hue, (.56f + .36f * struck) * left, .60f * struck, .0020f + .0010f * struck, left)
    }
  }

  private fun key(c: Canvas, midi: Int, hue: Int, light: Float, white: Float, wide: Float, left: Float, named: Boolean = true) {
    val face = face(midi) ?: return
    path.rewind()
    for (i in face.corners.indices step 2) {
      val x = x(face.corners[i])
      val y = y(face.corners[i + 1])
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    fill.color = faded(Night.mix(hue, Color.WHITE, white), light)
    c.drawPath(path, fill)
    line.color = faded(Night.mix(hue, Color.WHITE, .35f + .5f * white), left)
    line.strokeWidth = wide * perMetre
    c.drawPath(path, line)
    if (named) name(c, called(midi), if (past) face.past else face.name, left)
  }

  private fun x(right: Float) = width / 2f + right * perMetre
  private fun y(out: Float) = height - (out + before) * perMetre

  /** As large as there is room for. A dark edge keeps the light of the key off it. */
  private fun name(c: Canvas, name: String, place: KeyFace.Place, left: Float) {
    val sharp = name.length > 1
    words.textSize = 100f
    // Between the black keys a figure can be longer than it is wide, but a broad letter has to fit in as well.
    val size = place.wide * perMetre * if (sharp) .84f else if (past) minOf(1.32f, 80f / words.measureText(name)) else .80f
    val aside = if (sharp) -size * .19f else 0f
    words.textSize = size
    c.withTranslation(x(place.x), y(place.y)) {
      scale(1f, longer)
      for (edge in listOf(true, false)) {
        words.color = faded(if (edge) Look.INK else Color.WHITE, left)
        words.style = if (edge) Paint.Style.STROKE else Paint.Style.FILL
        words.strokeWidth = size * if (past) .24f else .17f
        // Capitals are seven tenths of the type's size.
        drawText(name, 0, 1, aside, size * .35f, words)
        if (sharp && !edge) sign(words, name, aside + size * .53f, -size * .16f, size * .46f)
      }
    }
  }

  companion object {
    /** So many can be lit at a time. */
    private const val MOST = 12
    const val FADE_MS = 280L
    private const val STRUCK_MS = 240f
    private const val FLARE_MS = 700L
    /** How often the key to be played next pulses, in a second. */
    private const val BEATS = 1.5f
    /** How round the corners of a key are, in metres. */
    private const val ROUND = .0030f
  }
}

/**
 * The keys of a stage, lit where they lie. Over the studio's own keys a picture would keep the pointer off them: their lights stand in a row
 * behind them.
 */
internal class KeyLights(private val stage: KeyStage) {
  private val view = KeyLightsView(stage.context)
  private val picture = stage.picture(view, WIDE, LONG, PER_METRE, "Key lights")
  private var size: FloatSize2d? = null
  /** The key to be played next, or -1. */
  val asked get() = view.asked
  /** Whether the names of the keys are where a hand that lies on them does not hide them. */
  var past by view::past

  /** Puts them on the keys the stage is at. */
  fun lay() {
    val at = stage.placement
    if (at.adjustable) {
      view.wide = WIDE * at.scale
      view.before = at.gate * at.scale + SongRoad.LIP
      view.longer = LYING
      resize(FloatSize2d(view.wide, LONG * at.scale))
      picture.lie(RoadPlane.at(at, stage.middle).pose(0f, LONG * at.scale / 2f - view.before))
    } else {
      val across = at.across(at.midiRange.last) - at.across(at.midiRange.first) + 1f
      view.wide = (across * KeyboardSpan.FULL_SIZE_PITCH + .020f) * at.scale
      view.before = 0f
      view.longer = 1f
      resize(FloatSize2d(view.wide, ROW))
      val behind = Vector3(stage.middle, at.blackUp * at.scale + ROW / 2f, -(at.gate + SongPlacement.BLACK_BACK) * at.scale - ROW_BACK)
      picture.lie(Pose(behind, stage.facing(behind)))
    }
    look()
  }

  private fun resize(to: FloatSize2d) {
    if (to == size) return
    size = to
    picture.resize(to, PER_METRE)
    DiagLog.log("game", "the keys are lit in a picture of ${(to.width * 1000).roundToInt()} by ${(to.height * 1000).roundToInt()} mm")
  }

  /** Draws them where the tops of the keys are seen from where the player's eyes are now. */
  fun look() {
    val at = stage.placement
    val plane = RoadPlane.at(at, stage.middle)
    val eye = stage.eye
    val known = HashMap<Int, KeyFace?>()
    view.face = { midi -> known.getOrPut(midi) { if (at.adjustable) plane.face(at, midi, eye) else inRow(at, midi) } }
  }

  /** The light of a key in the row behind the studio's own. */
  private fun inRow(at: SongPlacement, midi: Int): KeyFace? {
    if (midi !in at.midiRange) return null
    val pitch = KeyboardSpan.FULL_SIZE_PITCH * at.scale
    val x = at.across(midi) * pitch - stage.middle
    val half = at.shape.tailWidth(midi - at.base) * pitch / 2f - .001f
    return KeyFace(floatArrayOf(x - half, EDGE, x + half, EDGE, x + half, ROW - EDGE, x - half, ROW - EDGE), KeyFace.Place(x, ROW / 2f, 2f * half))
  }

  /** Lights a key for [ms] in the colour [hue]. */
  fun strike(midi: Int, hue: Int, now: Long, ms: Long) {
    view.strike(midi, hue, now, ms)
    picture.show(true)
  }

  /** The key to be played next pulses until it is another, or null. */
  fun ask(midi: Int?, hue: Int, now: Long) {
    view.ask(midi ?: -1, hue, now)
    if (midi != null) picture.show(true)
  }

  /** The keys that fit are lit from here on, each called by its [name]. */
  fun fit(keys: Collection<Int>, name: (Int) -> String) {
    view.fit(keys, name)
    picture.show(true)
  }

  /** The keys among them that fit best just now. */
  fun best(keys: Set<Int>, now: Long) = view.best(keys, now)

  fun frame(now: Long, animate: Boolean) = view.frame(now, animate)

  fun out() {
    view.out()
    picture.show(false)
  }

  companion object {
    /** Room for the five octaves of a piano, and from before the fronts of its keys to behind the black ones. */
    private const val WIDE = .900f
    private const val LONG = .150f
    private const val PER_METRE = 2200f
    /** So much longer than it is a letter has to be that lies on the keys. */
    private const val LYING = 1.25f
    /** The row behind the studio's own keys: how high it is, and how far behind the place where the notes of black keys land. */
    private const val ROW = .017f
    private const val ROW_BACK = .026f
    private const val EDGE = .002f
  }
}
