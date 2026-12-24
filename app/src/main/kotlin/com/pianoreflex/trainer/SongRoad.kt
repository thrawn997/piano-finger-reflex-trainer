package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/**
 * The road a song's notes come down, drawn as it lies on the water: a place on each key, a string from each out
 * to the far shore, and the notes on them as bright stones with the name of their key. The keys to play next are
 * lit whole, and each key played is answered where it was played.
 *
 * It is drawn with an ordinary canvas. The glasses add light to the room, so everything here is a solid bright
 * shape on a darkened bed. Things far off are drawn longer and lines thicker than near ones, by about as much as
 * the eye of a seated player sees them shortened. Lengths are metres, on the road: see [RoadPlane].
 */
internal class RoadView(context: Context) : View(context) {
  /** From the line where notes land to the far shore, and from there to the end nearest the player. */
  var reach = .79f
  var before = .045f

  private var lanes = emptyList<SongLane>()
  private val byKey = arrayOfNulls<SongLane>(KEYS)
  private var half = .185f
  /** The finger to show for each note instead of the name of its key. */
  var fingers: List<Int?> = emptyList()
  /** The corners of what shows of a key, by turns right of the middle and out from the line: null where keys are not lit. */
  var corners: (Int) -> FloatArray? = { null }
  /** The black keys drawn round, to show how well the picture lies on the keys. */
  var outlined: IntRange? = null

  private val traffic = SongTraffic()
  private var run: SongRun? = null
  private var now = 0L
  private var at = 0L
  private var animate = true
  private var count = 0
  private var countLeft = 0f
  private var next = emptyList<Int>()
  /** 0 with nothing but the places on the keys, 1 with the road all the way out to the far shore. */
  var rolled = 0f
  /** From 0 to 1: how good a run it is. */
  var heat = 0f
  /** Said across the road while the song waits to be started, and nothing moves. */
  var waitingFor: String? = null

  /** For the log: how often this was drawn, and how long that took. */
  var pictures = 0
    private set
  var drawNanos = 0L
    private set

  fun forgetPictures() {
    pictures = 0
    drawNanos = 0
  }

  private val bold = Look.bold(context)
  private val semibold = Look.semibold(context)
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
  private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
  private val light = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
  private val stamp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  private val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
  private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
  private val box = RectF()
  private val path = Path()
  private val matrix = Matrix()
  private val beam = softBeam()
  private val spark = star()
  private val letters = HashMap<String, Bitmap>()
  /** Light that runs along the edges and down the notes that are held. */
  private val running = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(0, 0, Color.WHITE, 0), floatArrayOf(0f, .62f, .94f, 1f), Shader.TileMode.REPEAT)

  // What does not move, worked out again only when the lanes or the size of the picture change.
  private var laidFor = 0
  private var stone: Bitmap? = null
  /** The bed and the strings as one picture, at half the size: many long thin shapes are slow to draw, and one picture is not. */
  private var floor: Bitmap? = null
  private var far: Shader? = null
  private var round: CornerPathEffect? = null
  private val edges = Array(2) { Path() }
  private val halos = Array(2) { Path() }
  private val near = FloatArray(KEYS)
  private val held = BooleanArray(KEYS)

  init {
    isClickable = false
    isFocusable = false
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
  }

  private var per = 1f
  private fun px(x: Float) = width / 2f + x * per
  private fun py(y: Float) = height - (y + before) * per
  private fun way(y: Float) = (y / reach).coerceIn(0f, 1f)
  fun longer(y: Float) = 1f + 1.1f * way(y)
  private fun thick(y: Float, at: Float) = at * (1f + 1.4f * way(y))
  /** Things come out of the mist at the far end. */
  private fun clear(y: Float) = ((reach - y) / MIST).coerceIn(0f, 1f)

  /** @param half how far out the edges are where the notes land. */
  fun lay(lanes: List<SongLane>, half: Float) {
    this.lanes = lanes
    this.half = half
    byKey.fill(null)
    for (lane in lanes) byKey[lane.semitone] = lane
    laidFor = 0
    invalidate()
  }

  fun lane(semitone: Int): SongLane? = byKey.getOrNull(semitone)

  /** Where everything is at [now]. The run stands still at [at] while it waits to be started. */
  fun tell(run: SongRun?, now: Long, animate: Boolean, at: Long = now) {
    this.run = run
    this.now = now
    this.at = at
    this.animate = animate
    if (run == null) {
      traffic.clear()
      count = 0
      next = emptyList()
    } else {
      val group = run.upcomingGroup()
      traffic.read(run, at, reach, group)
      count = if (waitingFor != null) 0 else run.countdown(at)
      val beat = run.straightTimeFor(run.chart.beatUnits)
      countLeft = if (count > 0) (run.firstBeat - at).mod(beat).toFloat() / beat else 0f
      next = group.map { run.chart.notes[it].semitone }
    }
    invalidate()
  }

  // ---- What the keys that are played do to it ----

  private class Hit(val semitone: Int, val x: Float, val y: Float, val hue: Int, val at: Long, val good: Boolean, val fine: Boolean, val force: Float,
    val word: String?)
  private val hits = ArrayDeque<Hit>()
  private var banner = ""
  private var bannerAt = 0L
  private var sweptAt = -SWEEP_MS

  /**
   * A key has been played: [good] for one that was wanted and [fine] for one that was also on time. [force]
   * is how hard, from 0 to 1, and [word] what there is to say about it. What was said of the same key before
   * is gone: there is one verdict on a key at a time.
   */
  fun played(semitone: Int, x: Float, y: Float, hue: Int, now: Long, good: Boolean, fine: Boolean, force: Float, word: String? = null) {
    hits.removeAll { it.semitone == semitone }
    if (hits.size == HITS) hits.removeFirst()
    hits.addLast(Hit(semitone, x, y, hue, now, good, fine, force, word))
    invalidate()
  }

  /** A few words across the road, for a moment. */
  fun cheer(text: String, now: Long) {
    banner = text
    bannerAt = now
    invalidate()
  }

  /** A light that runs out over the road, from the keys to the far shore. */
  fun sweep(now: Long) {
    sweptAt = now
    invalidate()
  }

  fun quiet() {
    hits.clear()
    banner = ""
    sweptAt = -SWEEP_MS
  }

  /** Whether anything on it is still dying away at [now]. */
  fun lively(now: Long) = hits.any { now - it.at < HIT_MS } || banner.isNotEmpty() && now - bannerAt < BANNER_MS || now - sweptAt < SWEEP_MS

  // ---- The picture ----

  private fun margin(side: Float) = side * half - (if (side < 0) lanes.first() else lanes.last()).x
  /** How far right of the middle an edge of the road is, [y] out from the line: the left one for a [side] of -1. */
  fun edgeAt(side: Float, y: Float) = if (lanes.isEmpty()) side * half else (if (side < 0) lanes.first() else lanes.last()).at(y) + margin(side)
  private fun edge(side: Float, y: Float) = px(edgeAt(side, y))

  private fun layOut() {
    if (laidFor == height) return
    laidFor = height
    far = LinearGradient(0f, py(reach), 0f, py(reach - MIST), Color.BLACK, 0, Shader.TileMode.CLAMP)
    round = CornerPathEffect(.0030f * per)
    stone = softStone(per)
    letters.clear()
    for (i in 0..1) {
      val side = if (i == 0) -1f else 1f
      val lane = if (i == 0) lanes.first() else lanes.last()
      strip(edges[i], lane, EDGE_FROM, reach, margin(side)) { thick(it, .00085f) * ((it - EDGE_FROM) / .030f).coerceIn(.25f, 1f) }
      strip(halos[i], lane, EDGE_FROM, reach, margin(side)) { thick(it, .0045f) }
    }
    val baked = floor?.takeIf { it.width == (width + 1) / 2 && it.height == (height + 1) / 2 }?.apply { eraseColor(0) }
      ?: Bitmap.createBitmap((width + 1) / 2, (height + 1) / 2, Bitmap.Config.ARGB_8888).also { floor = it }
    Canvas(baked).run {
      scale(.5f, .5f)
      path.rewind()
      val steps = if (lanes.first().straight && lanes.last().straight) 1 else 40
      for (i in 0..2 * steps + 1) {
        val out = i <= steps
        val y = NEAR_END + (reach - NEAR_END) * (if (out) i else 2 * steps + 1 - i) / steps
        val x = edge(if (out) -1f else 1f, y)
        if (i == 0) path.moveTo(x, py(y)) else path.lineTo(x, py(y))
      }
      path.close()
      ink.color = Color.BLACK
      ink.shader = LinearGradient(0f, py(reach), 0f, py(NEAR_END), intArrayOf(BED and 0xFFFFFF, BED, BED, BED and 0xFFFFFF),
        floatArrayOf(0f, .10f, .93f, 1f), Shader.TileMode.CLAMP)
      drawPath(path, ink)
      ink.shader = null
      // The edges shine on the road a little way in, and out over the water.
      for (i in 0..1) for (wide in HALOS) {
        strip(path, if (i == 0) lanes.first() else lanes.last(), EDGE_FROM, reach, margin(if (i == 0) -1f else 1f)) { thick(it, wide) }
        ink.color = ColorUtils.setAlphaComponent(Look.EDGE, 15)
        drawPath(path, ink)
      }
      for (lane in lanes) {
        strip(path, lane, lane.up + PLACE_LONG, reach) { thick(it, .00050f) }
        ink.color = ColorUtils.setAlphaComponent(hue(lane), 58)
        drawPath(path, ink)
      }
    }
  }

  /** A strip along a lane, as far to each side of it as [wide] says. */
  private inline fun strip(into: Path, lane: SongLane, from: Float, to: Float, shift: Float = 0f, wide: (Float) -> Float) {
    into.rewind()
    val steps = if (lane.straight) 1 else ceil((to - from) / .02f).toInt().coerceIn(1, 48)
    for (i in 0..steps) {
      val y = from + (to - from) * i / steps
      val x = px(lane.at(y) + shift + wide(y))
      if (i == 0) into.moveTo(x, py(y)) else into.lineTo(x, py(y))
    }
    for (i in steps downTo 0) {
      val y = from + (to - from) * i / steps
      into.lineTo(px(lane.at(y) + shift - wide(y)), py(y))
    }
    into.close()
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    if (lanes.isEmpty() || width == 0) return
    val began = System.nanoTime()
    per = height / (reach + before)
    layOut()
    readKeys()
    if (rolled > 0f) canvas.withSave {
      if (rolled < 1f) clipRect(0f, py(rolled * reach), width.toFloat(), height.toFloat())
      floor?.let {
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        drawBitmap(it, null, box, stamp.apply { color = Color.WHITE })
      }
      waves(this)
      swept(this)
      edges(this)
    }
    keys(canvas)
    places(canvas)
    if (rolled > 0f) canvas.withSave {
      if (rolled < 1f) clipRect(0f, py(rolled * reach), width.toFloat(), height.toFloat())
      saying(this)
      // Those nearest the player lie on top.
      for (i in traffic.count - 1 downTo 0) note(this, traffic[i])
      // The far end is lost in the mist over the water.
      erase.shader = far
      drawRect(0f, py(reach), width.toFloat(), py(reach - MIST), erase)
    }
    if (rolled > 0f && rolled < 1f) front(canvas)
    strikes(canvas)
    pictures++
    drawNanos += System.nanoTime() - began
  }

  /** How soon the next note of each key is there, from 0 with a beat or more to go to 1 as it lands; and which keys are held. */
  private fun readKeys() {
    near.fill(0f)
    held.fill(false)
    val beat = reach / SongTraffic.BEATS
    for (i in 0 until traffic.count) {
      val note = traffic[i]
      if (note.state == SongTraffic.State.HELD) held[note.semitone] = true
      else if (note.state != SongTraffic.State.MISSED) near[note.semitone] = maxOf(near[note.semitone], (1f - note.to / beat).coerceIn(0f, 1f))
    }
  }

  private fun seconds() = (now % 3_600_000L) / 1000f
  private fun edgeHue() = ColorUtils.blendARGB(Look.EDGE, Look.GOLD, heat)

  /** The beats come in like waves, and the first of each bar is the highest. */
  private fun waves(c: Canvas) {
    val run = run ?: return
    val travel = SongTraffic.travelMs(run)
    run.beatsAhead(at, travel) { left, bar ->
      val y = left / travel.toFloat() * reach
      val from = edge(-1f, y)
      val to = edge(1f, y)
      val tall = thick(y, if (bar) .0018f else .0011f) * per
      ink.color = ColorUtils.setAlphaComponent(edgeHue(), if (bar) 205 else 84)
      c.drawRect(from, py(y) - tall / 2, to, py(y) + tall / 2, ink)
      if (bar) {
        ink.color = ColorUtils.setAlphaComponent(edgeHue(), 30)
        c.drawRect(from, py(y + .016f), to, py(y), ink)
      }
    }
  }

  private fun swept(c: Canvas) {
    val t = (now - sweptAt) / SWEEP_MS.toFloat()
    if (t !in 0f..1f || !animate) return
    val y = reach * (1f - (1f - t) * (1f - t))
    val left = 1f - t
    val from = edge(-1f, y)
    val to = edge(1f, y)
    for (i in 0 until 4) {
      ink.color = ColorUtils.setAlphaComponent(Look.GOLD, (left * (if (i == 0) 230 else 90 - 22 * i)).toInt())
      val tall = if (i == 0) thick(y, .0024f) else .034f
      val near = if (i == 0) y else y - .034f * (i - 1)
      c.drawRect(from, py(near), to, py((near - tall).coerceAtLeast(EDGE_FROM)), ink)
    }
  }

  private fun edges(c: Canvas) {
    for (i in 0..1) {
      if (heat > 0f) {
        ink.color = ColorUtils.setAlphaComponent(Look.GOLD, (66 * heat).toInt())
        c.drawPath(halos[i], ink)
      }
      ink.color = edgeHue()
      c.drawPath(edges[i], ink)
      if (!animate) continue
      ink.color = Color.WHITE
      ink.shader = lights(.42f, .30f + .7f * heat)
      c.drawPath(edges[i], ink)
      ink.shader = null
    }
  }

  /** Lights so many metres apart, that move out at so many metres a second, or towards the player for less than nothing. */
  private fun lights(every: Float, speed: Float): Shader {
    val tall = every * per
    matrix.setScale(1f, tall)
    matrix.postTranslate(0f, -(seconds() * speed * per) % tall)
    running.setLocalMatrix(matrix)
    return running
  }

  /** The keys to play next are lit whole, and so is one just played: in its own colour if it was wanted, and red if not. */
  private fun keys(c: Canvas) {
    line.pathEffect = round
    ink.pathEffect = round
    outlined?.let { range ->
      line.color = Look.LILAC
      line.strokeWidth = .0010f * per
      for (key in range) if (KeyShape.isBlack(key) && outline(key)) c.drawPath(path, line)
    }
    for (key in next) {
      val hue = lane(key)?.let(::hue) ?: continue
      if (!outline(key)) continue
      val soon = near[key]
      ink.color = ColorUtils.setAlphaComponent(hue, 62 + (70 * soon).toInt())
      c.drawPath(path, ink)
      line.color = ColorUtils.blendARGB(hue, Color.WHITE, .35f * soon)
      line.strokeWidth = (.0014f + .0006f * soon) * per
      c.drawPath(path, line)
    }
    for (hit in hits) {
      val left = 1f - (now - hit.at) / (if (hit.good) LIT_MS else WRONG_MS).toFloat()
      if (left <= 0f || left > 1f || !outline(hit.semitone)) continue
      ink.color = fade(ColorUtils.blendARGB(hit.hue, Color.WHITE, if (hit.good) .35f * left else 0f), .30f + .62f * left)
      c.drawPath(path, ink)
      line.color = fade(ColorUtils.blendARGB(hit.hue, Color.WHITE, .4f), left * 2f)
      line.strokeWidth = .0018f * per
      c.drawPath(path, line)
    }
    line.pathEffect = null
    ink.pathEffect = null
  }

  private fun outline(key: Int): Boolean {
    val at = corners(key) ?: return false
    path.rewind()
    path.moveTo(px(at[0]), py(at[1]))
    for (i in 2 until at.size step 2) path.lineTo(px(at[i]), py(at[i + 1]))
    path.close()
    return true
  }

  /** The place on each key where its notes land, with the name of the key in it. */
  private fun places(c: Canvas) {
    val breath = if (animate) .5f + .5f * sin(seconds() * 5f) else 1f
    val r = .0040f * per
    for (lane in lanes) {
      val hue = hue(lane)
      val soon = near[lane.semitone]
      val on = held[lane.semitone]
      val x = px(lane.x)
      val y = py(lane.up)
      val w = (lane.half - .0002f) * per
      val h = PLACE_LONG * per
      box.set(x - w, y - h, x + w, y + h)
      if (on) {
        shine(c, x, y, lane.half, hue, .55f + .25f * breath)
        box.set(x - w, y - h, x + w, y + h)
        ink.color = ColorUtils.blendARGB(hue, Color.WHITE, .45f)
        c.drawRoundRect(box, r, r, ink)
      } else {
        ink.color = PLACE
        c.drawRoundRect(box, r, r, ink)
        ink.color = ColorUtils.setAlphaComponent(hue, 26 + (54 * soon).toInt())
        c.drawRoundRect(box, r, r, ink)
      }
      line.color = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(hue, Color.WHITE, .4f * soon), 150 + (105 * soon).toInt())
      line.strokeWidth = (.0009f + .0005f * soon) * per
      c.drawRoundRect(box, r, r, line)
      // An outline closes on it as the note comes.
      if (soon > 0f && !on && animate) {
        val gap = .017f * (1f - soon) * per
        box.inset(-gap, -gap)
        line.color = ColorUtils.setAlphaComponent(Color.WHITE, (210 * soon).toInt())
        line.strokeWidth = .0009f * per
        c.drawRoundRect(box, r + gap, r + gap, line)
      }
      label(c, name(lane.semitone), x, y, lane.half, 1f, if (on) Look.INK else ColorUtils.setAlphaComponent(ColorUtils.blendARGB(hue, Color.WHITE, .5f), 200))
    }
  }

  /**
   * The name of a key, or a finger, as large as there is room for on a stone. Each is typeset once and stamped
   * from then on: every note is another size at every picture, and the device keeps a copy of each size of letter it is asked for.
   */
  private fun label(c: Canvas, text: String, x: Float, y: Float, half: Float, longer: Float, color: Int, lean: Float = 0f) {
    val letter = letters.getOrPut(text) { typeset(text) }
    val w = minOf(letter.width / LETTER_FINE, half * 2f * per * .86f) / 2f
    val h = w * letter.height / letter.width * 1.16f * longer
    box.set(-w, -h, w, h)
    stamp.color = color
    c.withSave {
      translate(x, y)
      if (lean != 0f) rotate(degrees(lean))
      drawBitmap(letter, null, box, stamp)
    }
  }

  private fun typeset(text: String): Bitmap {
    val size = (if (text.length > 1) .0104f else .0142f) * per * LETTER_FINE
    words.typeface = bold
    words.textSize = size
    val w = ceil(words.measureText(text)).toInt().coerceAtLeast(1) + 2
    val h = ceil(size * .80f).toInt().coerceAtLeast(1) + 2
    return mask(w, h) { ink ->
      ink.typeface = bold
      ink.textSize = size
      ink.textAlign = Paint.Align.CENTER
      drawText(text, w / 2f, h / 2f + size * .35f, ink)
    }
  }

  private fun degrees(lean: Float) = Math.toDegrees(atan2(lean, 1f).toDouble()).toFloat()

  /** Soft light round a stone. */
  private fun shine(c: Canvas, x: Float, y: Float, half: Float, hue: Int, strength: Float, longer: Float = 1f, lean: Float = 0f) {
    val soft = stone ?: return
    val w = (half + GLOW) * per
    val h = (STONE + GLOW) * per * longer
    box.set(-w, -h, w, h)
    light.color = fade(hue, strength)
    c.withSave {
      translate(x, y)
      if (lean != 0f) rotate(degrees(lean))
      drawBitmap(soft, null, box, light)
    }
  }

  private fun note(c: Canvas, note: SongTraffic.Note) {
    val lane = byKey[note.semitone] ?: return
    val state = note.state
    val y = lane.up + note.to
    // It ends short of where the next note may lie, on the same key, with a gap to be seen between them.
    val end = (lane.up + note.end).let { it - (STONE + SIDE) * longer(it) - TAIL_GAP }.coerceAtMost(reach)
    val hue = if (state == SongTraffic.State.MISSED) DULL else hue(lane)
    val strength = note.strength * if (state == SongTraffic.State.MISSED) .55f else 1f
    if (state == SongTraffic.State.HELD) {
      val from = lane.up + PLACE_LONG
      if (end > from) tail(c, lane, from, end, hue, strength, true)
      return
    }
    val longer = longer(y)
    if (end - y > STONE * longer + .003f) tail(c, lane, y, end, hue, strength, false)
    if (y > reach) return
    val x = px(lane.at(y))
    val lean = lane.lean(y)
    val coming = state == SongTraffic.State.NEXT
    val beat = if (coming && animate) .5f + .5f * sin(seconds() * 11f) else 0f
    val seen = clear(y) * strength
    shine(c, x, py(y), lane.half, hue, (.50f + .22f * beat) * seen, longer, lean)
    val w = lane.half * per
    val h = STONE * longer * per
    val r = .0038f * per
    val deep = SIDE * longer * per
    c.withSave {
      translate(x, py(y))
      if (lean != 0f) rotate(degrees(lean))
      // The side of it that faces the player, and then its top.
      box.set(-w, h - 2 * r, w, h + deep)
      ink.color = fade(ColorUtils.blendARGB(hue, Look.INK, .52f), seen)
      drawRoundRect(box, r, r, ink)
      box.set(-w, -h, w, h)
      ink.color = fade(ColorUtils.blendARGB(hue, Color.WHITE, .12f), seen)
      drawRoundRect(box, r, r, ink)
      // Lit from the far side, like everything on the water.
      box.set(-w, -h, w, -h * .10f)
      ink.color = fade(Color.WHITE, .24f * seen)
      drawRoundRect(box, r, r, ink)
      box.set(-w, -h, w, h)
      line.color = fade(Color.WHITE, (if (coming) .8f + .2f * beat else .66f) * seen)
      line.strokeWidth = thick(y, if (coming) .0013f else .0009f) * per
      drawRoundRect(box, r, r, line)
    }
    label(c, fingers.getOrNull(note.index)?.toString() ?: name(note.semitone), x, py(y), lane.half, longer, fade(Look.INK, seen), lean)
  }

  /** How long a note is to be held. The light in it runs down to the key, and faster while it is. */
  private fun tail(c: Canvas, lane: SongLane, from: Float, to: Float, hue: Int, strength: Float, on: Boolean) {
    val body = lane.half * .50f
    if (lane.straight) {
      val w = (body + .014f) * per
      box.set(px(lane.x) - w, py(to), px(lane.x) + w, py(from))
      light.color = fade(hue, (if (on) .42f else .20f) * strength)
      c.drawBitmap(beam, null, box, light)
    }
    strip(path, lane, from, to) { body }
    ink.color = fade(ColorUtils.blendARGB(0xFF050A1E.toInt(), hue, if (on) .72f else .46f), strength)
    c.drawPath(path, ink)
    if (animate) {
      ink.color = fade(ColorUtils.blendARGB(hue, Color.WHITE, .5f), (if (on) .85f else .34f) * strength)
      ink.shader = lights(.075f, if (on) -.34f else -.10f)
      c.drawPath(path, ink)
      ink.shader = null
    }
    line.color = fade(ColorUtils.blendARGB(hue, Color.WHITE, .30f), strength)
    line.strokeWidth = thick((from + to) / 2, .0008f) * per
    c.drawPath(path, line)
  }

  /** The count before the first note, what is waited for, and praise: large, and under the notes. */
  private fun saying(c: Canvas) {
    waitingFor?.let {
      across(c, it, .235f, .030f, fade(Color.WHITE, if (animate) .80f + .20f * sin(seconds() * 3f) else 1f), semibold, 1.7f)
    }
    if (count > 0) across(c, count.toString(), .250f, .105f, fade(Color.WHITE, if (animate) .25f + .75f * countLeft else 1f), bold, 1.45f)
    val t = (now - bannerAt) / BANNER_MS.toFloat()
    if (banner.isNotEmpty() && t >= 0f && t < 1f) {
      across(c, banner, .200f + if (animate) .05f * t else .02f, .042f, fade(Look.GOLD, minOf(1f, t / .10f, (1f - t) / .30f)), bold, 1.7f)
    }
  }

  private fun across(c: Canvas, text: String, y: Float, size: Float, color: Int, face: Typeface, tall: Float) {
    words.typeface = face
    words.color = color
    words.textSize = size * per
    val room = half * 1.84f * per
    val wide = words.measureText(text)
    if (wide > room) words.textSize *= room / wide
    c.withSave {
      translate(width / 2f, py(y))
      scale(1f, tall)
      drawText(text, 0f, words.textSize * .355f, words)
    }
  }

  /** The end of the road as it rolls out over the water. */
  private fun front(c: Canvas) {
    val y = rolled * reach
    val h = thick(y, .0016f) * per
    ink.color = Look.SKY
    c.drawRect(edge(-1f, y), py(y) - h, edge(1f, y), py(y) + h, ink)
    ink.color = ColorUtils.setAlphaComponent(Look.SKY, 70)
    c.drawRect(edge(-1f, y), py(y), edge(1f, y), py(y - .03f), ink)
  }

  /** What each key played leaves behind: a ring that opens, light up its string, and sparks for one on time; a cross for a wrong one. */
  private fun strikes(c: Canvas) {
    // One word at a time, about the last key it was needed for.
    val said = hits.lastOrNull { it.word != null }
    for (hit in hits) {
      if (now - hit.at !in 0 until HIT_MS) continue
      val age = (now - hit.at) / 1000f
      val x = px(hit.x)
      val y = py(hit.y)
      if (hit.good) {
        val w = .017f * per
        box.set(x - w, py(hit.y + .06f + .40f * (1f - exp(-age * 5f))), x + w, y)
        light.color = fade(hit.hue, .75f * exp(-age * 6f) * hit.force)
        c.drawBitmap(beam, null, box, light)
        shine(c, x, y, .008f, Color.WHITE, .95f * exp(-age * 9f) * hit.force)
      }
      val gap = (if (animate) .030f * (1f - exp(-age * 7f)) else .010f) * per
      val w = .0072f * per + gap
      val h = PLACE_LONG * per + gap
      val r = .0040f * per + gap
      val shake = if (hit.good || !animate) 0f else .0022f * per * sin(age * 62f) * exp(-age * 8f)
      box.set(x - w + shake, y - h, x + w + shake, y + h)
      line.color = fade(ColorUtils.blendARGB(hit.hue, Color.WHITE, .25f), exp(-age * 5f))
      line.strokeWidth = (.0021f * exp(-age * 3f) + .0006f) * per
      c.drawRoundRect(box, r, r, line)
      if (!hit.good) {
        val arm = .0056f * per
        line.color = fade(hit.hue, 1f - age / .55f)
        line.strokeWidth = .0024f * per
        c.drawLine(x - arm + shake, y - arm * 1.2f, x + arm + shake, y + arm * 1.2f, line)
        c.drawLine(x - arm + shake, y + arm * 1.2f, x + arm + shake, y - arm * 1.2f, line)
      }
      if (hit.fine && animate) sparks(c, hit, age)
      if (hit === said && hit.word != null) {
        words.typeface = bold
        words.textSize = .0115f * per
        words.color = fade(Color.WHITE, (WORD_S - age) / .16f)
        c.withSave {
          translate(x, py(hit.y + .030f + if (animate) .020f * (1f - exp(-age * 6f)) else .010f))
          scale(1f, 1.3f)
          drawText(hit.word, 0f, 0f, words)
        }
      }
    }
  }

  private fun sparks(c: Canvas, hit: Hit, age: Float) {
    val alive = 1f - age / .65f
    if (alive <= 0f) return
    val many = 5 + (6 * hit.force).toInt()
    val seed = (hit.at % 9973).toInt()
    for (i in 0 until many) {
      val angle = 2 * PI.toFloat() * (i + unit(seed + i)) / many
      val out = (.018f + .030f * unit(seed * 3 + i * 7)) * (1f - exp(-age * 5f)) * (.7f + .5f * hit.force)
      val size = (.0030f + .0034f * unit(seed + i * 13)) * per * alive
      val x = px(hit.x + cos(angle) * out)
      val y = py(hit.y + (sin(angle) * 1.25f + .30f) * out)
      box.set(x - size, y - size * 1.25f, x + size, y + size * 1.25f)
      light.color = fade(if (i % 3 == 0) Color.WHITE else ColorUtils.blendARGB(hit.hue, Color.WHITE, .4f), alive * 2f)
      c.drawBitmap(spark, null, box, light)
    }
  }

  private fun unit(n: Int): Float = (sin(n * 127.1f) * 43758.547f).let { it - floor(it) }

  override fun onTouchEvent(event: MotionEvent) = false

  override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon? =
    PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)

  companion object {
    /** Keys are counted from the C a song starts on: more than two octaves of them. */
    private const val KEYS = 36
    /** Half the length of a stone, and of the place on the key where it comes to rest. */
    const val STONE = .0092f
    const val PLACE_LONG = .0102f
    private const val GLOW = .012f
    /** How much of the near side of a stone is seen. */
    private const val SIDE = .0030f
    private const val TAIL_GAP = .0030f
    private val HALOS = floatArrayOf(.0032f, .0056f, .0082f, .0110f)
    /** Where the bed and the edges begin, a little on the player's side of the line. */
    private const val NEAR_END = -.030f
    private const val EDGE_FROM = -.012f
    /** The last of the road, over which it comes out of the mist. */
    private const val MIST = .075f
    private const val HITS = 10
    const val HIT_MS = 760L
    const val BANNER_MS = 1300L
    const val SWEEP_MS = 800L
    /** A word about a key is gone before the next note is where it was, in seconds. */
    private const val WORD_S = .52f
    /** How long a key that was played stays lit: a wrong one for longer, to be seen beside the one wanted. */
    const val LIT_MS = 260L
    const val WRONG_MS = 520L
    /** Letters are typeset this much finer than they are drawn, for those further off are drawn longer. */
    private const val LETTER_FINE = 1.5f
    /** Dark lets the room through, and darkens the water: what is on the road stands out on it. */
    private const val BED = 0xA6050A1E.toInt()
    private const val PLACE = 0x99050A1E.toInt()
    private const val DULL = 0xFF8A93B8.toInt()
    private val NAMES = arrayOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")

    fun name(semitone: Int) = NAMES[semitone.mod(12)]

    fun hue(lane: SongLane) = hue(lane.left, lane.black)
    /** The colours of the hands as the card at the keys has them, and a deeper one of each for the black keys. */
    fun hue(left: Boolean, black: Boolean) = when {
      left -> if (black) 0xFFD98BFF.toInt() else 0xFFFF94C8.toInt()
      black -> 0xFF9AA2FF.toInt()
      else -> 0xFF62DCFF.toInt()
    }

    private fun fade(color: Int, by: Float) = ColorUtils.setAlphaComponent(color, (Color.alpha(color) * by.coerceIn(0f, 1f)).toInt())

    /** Pictures of nothing but light, which take the colour they are painted in. */
    private fun mask(w: Int, h: Int, paint: Canvas.(Paint) -> Unit): Bitmap =
      Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8).also { Canvas(it).paint(Paint(Paint.ANTI_ALIAS_FLAG)) }

    private fun softStone(per: Float): Bitmap {
      val scale = minOf(per, 2400f)
      val half = .0066f
      val w = ((half + GLOW) * 2 * scale).toInt().coerceAtLeast(8)
      val h = ((STONE + GLOW) * 2 * scale).toInt().coerceAtLeast(8)
      return mask(w, h) { ink ->
        ink.maskFilter = BlurMaskFilter(GLOW * scale * .55f, BlurMaskFilter.Blur.NORMAL)
        drawRoundRect(w / 2f - half * scale, h / 2f - STONE * scale, w / 2f + half * scale, h / 2f + STONE * scale, .004f * scale, .004f * scale, ink)
      }
    }

    /** Brightest along its middle, gone at both sides, and fading towards the far end. */
    private fun softBeam(): Bitmap = mask(64, 64) { ink ->
      for (x in 0 until 64) for (y in 0 until 64) {
        val across = (x - 31.5f) / 32f
        ink.alpha = (255 * exp(-across * across * 5.5f) * (.35f + .65f * y / 63f)).toInt()
        drawPoint(x + .5f, y + .5f, ink)
      }
    }

    private fun star(): Bitmap = mask(64, 64) { ink ->
      val path = Path()
      for (i in 0 until 8) {
        val out = if (i % 2 == 0) 31f else 7f
        val angle = PI.toFloat() * i / 4
        val x = 32f + out * sin(angle)
        val y = 32f - out * cos(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
      }
      path.close()
      drawPath(path, ink)
    }
  }
}

/**
 * The road where it belongs: over the water behind the keys, with its near end on them. It rolls out when a
 * song begins and up again when it is over; until then only the places on the keys are to be seen.
 *
 * @param eyes where the player's head is, in the space the keys were measured in, or null while that is not known.
 */
internal class SongRoad(context: Context, private val session: Session, stage: Entity, private val eyes: () -> Vector3?) {
  val view = RoadView(context)
  private var size = FloatSize2d(WIDTHS.first(), VIRTUAL_LENGTH)
  private val panel = picturePanel(session, view, size, PIXELS, "Song road", stage) { DiagLog.log("song", it) }
  private lateinit var placement: SongPlacement
  private lateinit var plane: RoadPlane
  private var chart: SongChart? = null
  private var way = SongWay.AHEAD
  /** Where the player's eyes are, on the stage. */
  var eye = Vector3.Zero
    private set
  private var lookedAt = 0L
  private val corners = HashMap<Int, FloatArray?>()

  private var out = false
  private var rolledAt = 0L
  private var rolledFrom = 0f
  private var drawnAt = 0L
  private var late = 0

  /** Nothing of any song is there. */
  fun clear() {
    chart = null
    panel.setEnabled(false)
    out = false
    view.rolled = 0f
    view.waitingFor = null
    view.quiet()
  }

  /** Puts it on the keys, with whatever was on it. */
  fun place(where: SongPlacement) {
    placement = where
    chart?.let { lay(it, way) }
  }

  /** The lanes of a song. */
  fun lay(song: SongChart, way: SongWay) {
    chart = song
    this.way = way
    val at = placement
    val across = song.lanes.map { at.top(at.base + it).x }
    val line = at.gate * at.scale
    // Over measured keys it lies just clear of the water. The studio's own keys are drawn, and would hide what is lower than their tops.
    val up = if (at.adjustable) WaterLevel.at(line) + CLEAR - SongPlacement.PHYSICAL_ORIGIN_UP * at.scale else at.blackUp * at.scale + CLEAR
    plane = RoadPlane((across.min() + across.max()) / 2f, line, up, at.risePerKey / KeyboardSpan.FULL_SIZE_PITCH)
    view.reach = WaterLevel.DEPTH + (WaterLevel.BEHIND_KEYS - line) / cos(WaterLevel.DEGREES * PI.toFloat() / 180f)
    // The keys are lit in the same picture where they are the player's own. Over the studio's it would keep the pointer off them.
    view.before = if (at.adjustable) line + LIP else VIRTUAL_BEFORE
    val keys = (across.max() - across.min()) / 2f
    val wide = 2f * when (way) {
      SongWay.AHEAD -> keys + BESIDE
      SongWay.FAN -> maxOf(keys, SongLane.FAN_HALF) + EDGE + GLOW_ROOM
      SongWay.SWOOP -> maxOf(keys, SongLane.SWOOP_FAR) + EDGE + GLOW_ROOM
    }
    resize(FloatSize2d(WIDTHS.firstOrNull { it >= wide } ?: wide, view.reach + view.before))
    panel.setPose(plane.pose(0f, (view.reach - view.before) / 2f))
    look(eyeOnStage())
    panel.setEnabled(true)
  }

  /** Lays the lanes on the tops of the keys, as they are seen from [from]. */
  private fun look(from: Vector3) {
    val song = chart ?: return
    val at = placement
    eye = from
    corners.clear()
    view.corners = { key -> if (at.adjustable) corners.getOrPut(key) { outline(key) } else null }
    val pitch = KeyboardSpan.FULL_SIZE_PITCH * at.scale
    val lanes = SongLane.of(song, way, view.reach, { plane.seen(at.top(at.base + it), eye) }) {
      if (KeyShape.isBlack(it)) BLACK_HALF * at.scale else at.shape.tailWidth(it) * pitch / 2f - .0005f
    }
    view.lay(lanes, (lanes.last().x - lanes.first().x) / 2f + EDGE)
  }

  private fun eyeOnStage(): Vector3 {
    val at = placement
    val seated = Vector3(at.wheel.x, EYE_UP, EYE_BACK)
    if (!at.adjustable) return seated
    val head = eyes() ?: return seated
    val from = at.origin.rotation.inverse * (head - at.origin.translation)
    // What cannot be the head of someone at the keys is not gone by.
    return if (from.y in .15f..1.2f && from.z in -.05f..1.2f && abs(from.x) < 1.2f) from else seated
  }

  /** The front of a white key, or the top of a black one as far as the place its notes land on. */
  private fun outline(key: Int): FloatArray? {
    val at = placement
    val midi = at.base + key
    if (midi !in at.midiRange) return null
    val black = KeyShape.isBlack(key)
    val across = at.shape.front(key)
    val half = (if (black) .0047f else .0098f) / KeyboardSpan.FULL_SIZE_PITCH
    val near = if (black) .041f else -.008f
    val far = if (black) minOf(.110f, at.up(midi) - .013f) else .036f
    if (far - near < .010f) return null
    val out = FloatArray(8)
    for ((i, corner) in listOf(-half to near, half to near, half to far, -half to far).withIndex()) {
      val (x, y) = plane.seen(at.top(midi, across + corner.first, corner.second), eye)
      out[2 * i] = x
      out[2 * i + 1] = y
    }
    return out
  }

  private fun resize(to: FloatSize2d) {
    if (to.width == size.width && to.height == size.height) return
    size = to
    panel.resizePicture(to, PIXELS) { DiagLog.log("song", "the road keeps its size: $it") }
  }

  /** Rolls it out over the water, or up. */
  fun roll(out: Boolean, now: Long) {
    if (this.out == out) return
    this.out = out
    rolledAt = now
    rolledFrom = view.rolled
  }

  /** A picture for [now], of the run as it is at [at] if there is one, and otherwise of what is left dying away. */
  fun draw(run: SongRun?, now: Long, animate: Boolean, at: Long = now) {
    if (chart == null) return
    val to = if (out) 1f else 0f
    if (view.rolled != to) {
      val t = ((now - rolledAt) / (if (out) OUT_MS else UP_MS)).coerceIn(0f, 1f)
      view.rolled = if (!animate || t >= 1f) to else rolledFrom + (to - rolledFrom) * (1f - (1f - t) * (1f - t) * (1f - t))
    }
    val hot = if (run != null && run.streak >= SpatialSongs.CHEER_EVERY) 1f else 0f
    view.heat = if (!animate || abs(view.heat - hot) < .01f) hot else view.heat + (hot - view.heat) * .08f
    if (now - lookedAt >= LOOK_MS) {
      lookedAt = now
      val from = eyeOnStage()
      if ((from - eye).length > LEANED) look(from)
    }
    val changing = view.rolled != to || view.heat != hot || view.lively(now)
    if (run != null || changing) {
      // While it waits to be started only a few lights move on it, and for those fewer pictures do.
      if (at != now && !changing && now - drawnAt < CALM_MS) return
      if (drawnAt != 0L && now - drawnAt > LATE_MS && at == now) late++
      drawnAt = now
      view.tell(run, now, animate, at)
    } else if (drawnAt != 0L) {
      // The last of it has died away: one more picture, without it.
      drawnAt = 0L
      view.tell(null, now, animate)
    }
  }

  /** How drawing it went since this was last asked, for the log. */
  fun told(): String {
    val said = String.format(java.util.Locale.US, "the road: %d pictures, %d of them late, %.1f ms to draw each", view.pictures, late,
      view.drawNanos / 1e6 / view.pictures.coerceAtLeast(1))
    view.forgetPictures()
    late = 0
    return said
  }

  /** A key was played, whether the song uses it or not. Returns the colour it is answered in. */
  fun played(midi: Int, good: Boolean, now: Long, mark: SongRun.Mark?, force: Float): Int? {
    if (chart == null || midi !in placement.midiRange) return null
    val key = midi - placement.base
    val lane = view.lane(key)
    val (x, y) = lane?.let { it.x to it.up } ?: plane.seen(placement.top(midi), eye)
    val hue = if (!good) Look.CORAL else lane?.let { RoadView.hue(it) } ?: Look.SKY
    val word = when (mark) {
      SongRun.Mark.EARLY, SongRun.Mark.AHEAD -> R.string.song_word_early
      SongRun.Mark.LATE, SongRun.Mark.BEHIND -> R.string.song_word_late
      else -> null
    }
    view.played(key, x, y, hue, now, good, mark == SongRun.Mark.PERFECT, force, word?.let { view.context.getString(it) })
    return hue
  }

  /**
   * A place on the stage beside the road: [gap] from its right edge, and [out] from the line. Something that stands
   * up there is seen in front of the road beyond it, so the edge is taken as far out as it is there.
   */
  fun beside(gap: Float, out: Float) = plane.point(maxOf(view.edgeAt(1f, out), view.edgeAt(1f, out + BEYOND)) + gap, out)

  companion object {
    /** It lies this far above the water. */
    const val CLEAR = .004f
    /** From the outermost lanes to the edges of the road, and to the end of the picture: as far as a wrong key beside them is still answered. */
    private const val EDGE = .024f
    private const val BESIDE = .075f
    private const val GLOW_ROOM = .020f
    /** The fronts of the keys go this far past where they were measured. */
    private const val LIP = .014f
    private const val BLACK_HALF = .0056f
    /** Over the studio's own keys the picture ends short of where they are played, which it would keep the pointer off. */
    private const val VIRTUAL_BEFORE = .045f
    private const val VIRTUAL_LENGTH = .84f
    private val WIDTHS = floatArrayOf(.32f, .46f, .72f)
    /** Pixels to the metre: about what the glasses show of its near end. */
    private const val PIXELS = 2200f
    /** Where the eyes of someone seated are, from the front of the keys. */
    const val EYE_UP = .41f
    const val EYE_BACK = .33f
    /** How often the head is looked for, and how far it has to have moved for the lanes to be laid again: enough to be a millimetre on the black keys. */
    private const val LOOK_MS = 100L
    private const val LEANED = .040f
    private const val BEYOND = .140f
    private const val OUT_MS = 750f
    private const val UP_MS = 350f
    /** A picture this long after the one before it is a late one. */
    const val LATE_MS = 34L
    private const val CALM_MS = 30L
  }
}
