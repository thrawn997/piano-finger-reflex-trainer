package com.pianoreflex.trainer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** A place in a picture, in its millimetres from the top left, or a way from its middle, in metres with up being up. */
internal data class Spot(val x: Float, val y: Float)

/** Where the stars of a melody stand in the picture of it, in millimetres: as far along as they come in it, and as high as they are written. */
internal object EchoShape {
  const val W = 560f
  const val H = 225f
  /** The bottom line of the staff, and from a line to the space over it. */
  const val BOTTOM = 148f
  const val STEP = 11f
  const val LEFT = 78f
  const val RIGHT = 528f

  fun step(midi: Int) = Staff.step(Staff.Clef.TREBLE, if (Staff.isWhite(midi)) midi else midi - 1)

  fun of(notes: List<EchoNote>): List<Spot> {
    // A long note stands further from the next than a short one, but not by as much as it lasts.
    val apart = notes.zipWithNext { a, b -> sqrt((b.at - a.at).coerceAtLeast(1L).toFloat()) }
    val all = apart.sum()
    var along = 0f
    return notes.mapIndexed { i, note ->
      val x = if (all == 0f) (LEFT + RIGHT) / 2f else LEFT + (RIGHT - LEFT) * along / all
      if (i < apart.size) along += apart[i]
      Spot(x, BOTTOM - step(note.midi) * STEP)
    }
  }
}

/**
 * A melody as a constellation, on a staff of light. A star comes up for every note that is heard, as high as it sounds, and burns once it
 * has been played back, with a line to it from the one before. Everything is in millimetres.
 */
internal class ConstellationView(context: Context) : View(context) {
  private class Star(val note: EchoNote, val at: Spot) {
    var heardAt = 0L
    var shown = false
    var rightAt = 0L
    var hue = if (note.sharp) Look.LILAC else Look.GOLD
  }

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
  private val head = StarHead(context)
  private val text = Lettering(context)
  private var stars = emptyList<Star>()
  private var title = ""
  private var now = 0L
  private var animate = true
  /** When something last happened, and how long the picture goes on changing for it. */
  private var eventAt = 0L
  /** The stars that burn go out from here on, and the letters with them. */
  private var dimAt = 0L
  private var turnAt = 0L
  private var wrong = -1
  private var wrongAt = 0L
  private var help = -1
  private var foundAt = 0L
  /** How far it is on its way to the sky, from 0 to 1: only the stars and their lines go there. */
  private var away = 0f

  /** Another melody, of which nothing is to be seen before it is heard. */
  fun melody(notes: List<EchoNote>, now: Long) {
    val at = EchoShape.of(notes)
    stars = notes.mapIndexed { i, note -> Star(note, at[i]) }
    title = ""
    dimAt = 0L
    turnAt = 0L
    wrong = -1
    foundAt = 0L
    away = 0f
    happened(now)
  }

  private fun happened(now: Long) {
    this.now = now
    eventAt = now
    contentDescription = if (title.isNotEmpty()) title else "${stars.count { it.rightAt != 0L }} / ${stars.count { it.heardAt != 0L }}"
    invalidate()
  }

  /** What was played back goes out: it is about to be heard again. */
  fun dim(now: Long) {
    if (stars.any { it.rightAt != 0L }) dimAt = now
    wrong = -1
    turnAt = 0L
    happened(now)
  }

  fun sound(index: Int, shown: Boolean, now: Long) {
    stars[index].heardAt = now
    stars[index].shown = shown
    happened(now)
  }

  /** It is the player's turn: the letters are gone, and only where the stars stand is left. */
  fun turn(now: Long) {
    for (star in stars) star.rightAt = 0L
    dimAt = 0L
    wrong = -1
    turnAt = now
    happened(now)
  }

  fun right(index: Int, now: Long) {
    stars[index].rightAt = now
    happened(now)
  }

  /** Another key than that of the star [index], which tells its name now. */
  fun wrong(index: Int, now: Long) {
    wrong = index
    wrongAt = now
    dimAt = now
    happened(now)
  }

  /** All of it burns, and it has a name. */
  fun found(title: String, now: Long) {
    this.title = title
    foundAt = now
    happened(now)
  }

  /** The next picture. [help]: the star whose key is being shown, or -1. */
  fun tell(now: Long, help: Int, away: Float, animate: Boolean) {
    val changing = help >= 0 || help != this.help || away != this.away || foundAt != 0L || now - eventAt < SETTLED_MS
    this.now = now
    this.help = help
    this.away = away
    this.animate = animate
    if (changing) invalidate()
  }

  /** Where the star [index] is, in metres from the middle of the picture, up being up. */
  fun at(index: Int) = stars[index].at.let { Spot((it.x - EchoShape.W / 2f) / 1000f, (EchoShape.H / 2f - it.y) / 1000f) }

  private fun since(at: Long, ms: Float) = if (at == 0L) 1f else if (animate) ((now - at) / ms).coerceIn(0f, 1f) else 1f

  override fun onDraw(canvas: Canvas) {
    canvas.withSave {
      scale(width / EchoShape.W, height / EchoShape.H)
      val stay = 1f - min(1f, away * 4f)
      if (stay > 0f) staff(this, stay)
      for (i in 1 until stars.size) line(this, stars[i - 1], stars[i])
      for ((i, star) in stars.withIndex()) if (star.heardAt != 0L) star(this, i, star)
      if (title.isNotEmpty() && stay > .9f) {
        val pop = 1f - (1f - since(foundAt, 320f)).pow(3)
        text.write(this, title, EchoShape.W / 2f, TITLE_Y, 27f * (.7f + .3f * pop), Color.WHITE, room = EchoShape.W - 30f)
      }
    }
  }

  private fun staff(c: Canvas, strength: Float) {
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 1.5f
    ink.color = Color.WHITE
    val dim = faded(Look.EDGE, .85f * strength)
    // Its ends are lost in the night.
    ink.shader = LinearGradient(6f, 0f, EchoShape.W - 6f, 0f, intArrayOf(faded(Look.EDGE, 0f), dim, dim, faded(Look.EDGE, 0f)), floatArrayOf(0f, .06f, .92f, 1f),
      Shader.TileMode.CLAMP)
    for (line in 0..4) (EchoShape.BOTTOM - line * 2f * EchoShape.STEP).let { c.drawLine(6f, it, EchoShape.W - 6f, it, ink) }
    ink.shader = null
    Staff.sign(c, Staff.Clef.TREBLE, 38f, EchoShape.BOTTOM, 2f * EchoShape.STEP, faded(Look.SKY, strength))
    ink.color = dim
    for (star in stars) if (star.heardAt != 0L) for (ledger in Staff.ledgers(EchoShape.step(star.note.midi))) {
      val y = EchoShape.BOTTOM - ledger * EchoShape.STEP
      c.drawLine(star.at.x - 21f, y, star.at.x + 21f, y, ink)
    }
  }

  /** How brightly a star that was played back burns. */
  private fun burning(star: Star) = when {
    star.rightAt == 0L -> 0f
    dimAt > star.rightAt -> 1f - since(dimAt, DIM_MS)
    else -> 1f
  }

  private fun line(c: Canvas, a: Star, b: Star) {
    val light = min(burning(a), burning(b))
    if (light == 0f) return
    val x = b.at.x - a.at.x
    val y = b.at.y - a.at.y
    val far = hypot(x, y)
    val clear = min(17f, far * .3f) * (1f - away)
    val grown = clear + (far - 2f * clear) * since(b.rightAt, 170f)
    ink.style = Paint.Style.STROKE
    // As it goes it gets smaller, and its lines would be too thin to be seen.
    val wide = 1f + 2.4f * away
    // The tune runs along it as it is heard once more.
    val run = if (foundAt != 0L) 1f - since(b.heardAt, 520f) else 0f
    for ((w, color) in listOf(7f to faded(b.hue, .28f * light), 2.4f + 2.6f * run to faded(Night.mix(b.hue, Color.WHITE, .35f + .65f * run), light))) {
      ink.strokeWidth = w * wide
      ink.color = color
      c.drawLine(a.at.x + x / far * clear, a.at.y + y / far * clear, a.at.x + x / far * grown, a.at.y + y / far * grown, ink)
    }
  }

  private fun star(c: Canvas, index: Int, star: Star) {
    val light = burning(star)
    val heard = since(star.heardAt, 520f)
    val struck = since(star.rightAt, 420f)
    val name = FallingStar.name(star.note.midi)
    val missed = index == wrong
    val helped = index == help
    var size = R / StarHead.HEAD * (1f + 1.2f * away)
    if (star.rightAt != 0L && light > 0f) size *= 1f + .45f * (1f - struck).pow(2) else size *= 1f + .35f * (1f - heard).pow(2)
    if (foundAt != 0L && away == 0f) size *= 1f + .40f * (1f - heard).pow(2) + if (animate) .05f * sin(now % 100_000L / 260f + index * 1.7f) else 0f
    val shake = if (missed) (1f - since(wrongAt, 420f)).let { 5f * it * sin(it * 6f * PI.toFloat()) } else 0f
    ring(c, star.at, Look.SKY, heard, foundAt == 0L)
    ring(c, star.at, star.hue, struck, star.rightAt != 0L)
    if (helped) ring(c, star.at, Look.MINT, now % 900L / 900f, true)
    c.withTranslation(star.at.x + shake, star.at.y) {
      scale(size, size)
      val letters = away == 0f
      when {
        missed -> head.lit(this, name, Look.CORAL)
        light > 0f -> {
          if (light < 1f) head.hollow(this, null, Look.SKY, 1f)
          head.lit(this, name.takeIf { letters }, star.hue, strength = light)
        }
        else -> {
          val told = if (helped) name else name.takeIf { star.shown && turnAt == 0L }
          head.hollow(this, told, if (helped) Look.MINT else Look.SKY, 1f)
          if (heard < 1f && turnAt == 0L) head.lit(this, told, Look.SKY, strength = 1f - heard)
        }
      }
    }
  }

  private fun ring(c: Canvas, at: Spot, hue: Int, t: Float, on: Boolean) {
    if (!on || t >= 1f) return
    val spread = 1f - (1f - t).pow(3)
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = .6f + 3f * (1f - spread)
    ink.color = faded(hue, 1f - spread)
    c.drawCircle(at.x, at.y, R + 17f * spread, ink)
  }

  companion object {
    /** From the middle of a star to a point. */
    private const val R = 14.5f
    private const val TITLE_Y = 214f
    private const val DIM_MS = 380f
    private const val SETTLED_MS = 1000L
  }
}

/** Whose turn it is, and how much of the melody there is to play, just behind the keys. In millimetres. */
internal class EchoTurnView(context: Context) : View(context) {
  enum class Turn { NONE, LISTEN, PLAY, AGAIN }

  private val text = Lettering(context)
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }
  private val ring = RectF()
  private val words = listOf("", context.getString(R.string.echo_listen), context.getString(R.string.echo_your_turn), context.getString(R.string.echo_again))
  private var turn = Turn.NONE
  private var done = 0
  private var notes = 0
  /** How far the last change is behind it, from 1 at the moment of it down to 0. */
  private var fresh = 0f

  fun tell(turn: Turn, done: Int, notes: Int, fresh: Float) {
    if (turn == this.turn && done == this.done && notes == this.notes && fresh == this.fresh) return
    this.turn = turn
    this.done = done
    this.notes = notes
    this.fresh = fresh
    contentDescription = "${words[turn.ordinal]} $done / $notes".trim()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    if (turn == Turn.NONE) return
    val hue = when (turn) { Turn.PLAY -> Look.GOLD; Turn.AGAIN -> Look.CORAL; else -> Look.SKY }
    canvas.withSave {
      scale(width / W, height / H)
      text.write(this, words[turn.ordinal], WORD_X, 36f, 32f * (1f + .12f * fresh), hue, room = 190f)
      val y = H / 2f
      ring.set(RING_X - RING, y - RING, RING_X + RING, y + RING)
      ink.strokeWidth = 7f
      ink.color = Lettering.NIGHT
      drawCircle(RING_X, y, RING, ink)
      // One stretch of the ring for each note.
      val each = 360f / notes.coerceAtLeast(1)
      val gap = if (notes > 1) 5.5f * 57.3f / RING else 0f
      ink.strokeWidth = 3.8f
      for (i in 0 until notes) {
        ink.color = if (i < done) hue else faded(Look.EDGE, .75f)
        drawArc(ring, -90f + each * i + gap / 2f, (each - gap).coerceAtLeast(2f), false, ink)
      }
      text.write(this, "$notes", RING_X, y + 7f, 20f, Color.WHITE)
    }
  }

  companion object {
    const val W = 300f
    const val H = 50f
    private const val WORD_X = W / 2f
    private const val RING_X = W - 28f
    private const val RING = 20f
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f
  }
}

/**
 * The constellations that have been found, over the mountains, each with as many stars as notes of its song were played back. The first
 * of them stand low in the middle, where they are seen from the keys, and from there the sky fills to both sides and up. In millimetres.
 */
internal class AtlasView(context: Context, private val songs: List<SongChart>) : View(context) {
  private class Place(val x: Float, val y: Float, val turned: Float)
  private class Shape(val place: Place, val stars: List<Spot>, val long: List<Boolean>)

  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
  private val places = placesFor(songs.size)
  private var found = emptyMap<String, Int>()
  private var shapes = emptyMap<String, Shape>()
  private var fresh: String? = null
  private var freshAt = 0L
  private var now = 0L
  private var animate = true

  /** [found]: how many notes of each song, in the order they were found in. */
  fun tell(found: Map<String, Int>) {
    keep(found)
    fresh = null
    contentDescription = "${found.size}"
    invalidate()
  }

  /** The constellation of [id] has come to its place, with so many stars. */
  fun arrived(id: String, notes: Int, now: Long) {
    keep(found + (id to maxOf(notes, found[id] ?: 0)))
    fresh = id
    freshAt = now
    this.now = now
    contentDescription = "${found.size}"
    invalidate()
  }

  fun tell(now: Long, animate: Boolean) {
    val shining = fresh != null && now - freshAt < SHINE_MS
    if (!shining && this.now - freshAt >= SHINE_MS) return
    this.now = now
    this.animate = animate
    invalidate()
  }

  private fun keep(found: Map<String, Int>) {
    this.found = found.toMap()
    shapes = found.entries.withIndex().mapNotNull { (i, entry) ->
      val song = songs.firstOrNull { it.id == entry.key } ?: return@mapNotNull null
      val tune = (song.parts.firstOrNull() ?: song).notes.take(entry.value)
      val usual = tune.map { it.length }.average()
      val stars = EchoShape.of(tune.map { EchoNote(60 + it.semitone, it.eighth.toLong(), it.length.toLong()) })
      song.id to Shape(places[i % places.size], stars, tune.map { it.length > usual })
    }.toMap()
  }

  /** Where the constellation of a song stands, or will, in metres from the middle of the picture, up being up. */
  fun place(id: String): Spot {
    val number = found.keys.indexOf(id).let { if (it >= 0) it else found.size }
    return places[number % places.size].let { Spot((it.x - W / 2f) / 1000f, (H / 2f - it.y) / 1000f) }
  }

  override fun onDraw(canvas: Canvas) {
    canvas.withSave {
      scale(width / W, height / H)
      for ((id, shape) in shapes) {
        val shine = if (id == fresh && animate) 1f - ((now - freshAt) / SHINE_MS.toFloat()).coerceIn(0f, 1f) else 0f
        withTranslation(shape.place.x, shape.place.y) { withRotation(shape.place.turned * (1f - shine)) { draw(this, shape, shine) } }
      }
    }
  }

  private fun draw(c: Canvas, shape: Shape, shine: Float) {
    fun x(at: Spot) = (at.x - (EchoShape.LEFT + EchoShape.RIGHT) / 2f) * SMALL
    fun y(at: Spot) = (at.y - MIDDLE_Y) * SMALL
    ink.style = Paint.Style.STROKE
    ink.strokeWidth = 1.1f + 1.4f * shine
    ink.color = faded(Night.mix(Look.SKY, Look.GOLD, shine), .62f + .38f * shine)
    for ((a, b) in shape.stars.zipWithNext()) c.drawLine(x(a), y(a), x(b), y(b), ink)
    ink.style = Paint.Style.FILL
    for ((i, at) in shape.stars.withIndex()) {
      val r = (if (shape.long[i]) 3.3f else 2.3f) * (1f + .9f * shine)
      ink.color = faded(Look.GOLD, .40f)
      c.drawCircle(x(at), y(at), r * 1.9f, ink)
      ink.color = Night.mix(Look.GOLD, Color.WHITE, .7f)
      c.drawCircle(x(at), y(at), r, ink)
    }
    if (shine > 0f) {
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 4f * shine
      ink.color = faded(Look.GOLD, shine)
      val spread = 1f - shine
      c.drawOval(-58f - 26f * spread, -24f - 18f * spread, 58f + 26f * spread, 24f + 18f * spread, ink)
    }
  }

  companion object {
    const val W = 1480f
    const val H = 320f
    /** Under the lowest row there is room for the light a new one comes with. */
    private const val ROWS = 290f
    private const val ACROSS = 11

    private fun placesFor(count: Int): List<Place> {
      val random = Random(ACROSS)
      val down = ceil(count / ACROSS.toFloat()).toInt().coerceAtLeast(1)
      return (0 until down * ACROSS).map { i ->
        val row = i / ACROSS
        // Every other row begins half a place on, and none of them is quite straight.
        val x = (i % ACROSS + (if (row % 2 == 0) .30f else .70f) + .16f * (random.nextFloat() - .5f)) * W / ACROSS
        Place(x, (row + .5f + .22f * (random.nextFloat() - .5f)) * ROWS / down, 14f * (random.nextFloat() - .5f))
      }.sortedBy { hypot(it.x - W / 2f, (H - it.y) * 1.6f) }
    }
    /** A constellation here to one on the staff. */
    const val SMALL = .22f
    /** The middle of a melody's stars, as high as most of them go. */
    const val MIDDLE_Y = 130f
    const val WIDTH = W / 1000f
    const val HEIGHT = H / 1000f
    private const val SHINE_MS = 1500L
  }
}
