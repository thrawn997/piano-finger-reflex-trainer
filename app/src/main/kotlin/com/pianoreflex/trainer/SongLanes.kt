package com.pianoreflex.trainer

import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.tan

/** How the notes of a song come over the water to their keys. */
internal enum class SongWay(val label: Int) {
  /** Straight down the line of the key, from the far shore. */
  AHEAD(R.string.song_way_ahead),
  /** Straight to the key as well, but from places spread out along the far shore. */
  FAN(R.string.song_way_fan),
  /** From far out on the side of the hand that plays them, curving in to run down the line of the key at the end. */
  SWOOP(R.string.song_way_swoop);

  fun next() = entries[(ordinal + 1) % entries.size]
}

/**
 * What shows of a key, as it is seen on the plane its light lies in: its corners, by turns right of the middle and out from the line, and where
 * its name goes: where there is most room, or [past] a hand that lies on the keys.
 */
internal class KeyFace(val corners: FloatArray, val name: Place, val past: Place = name) {
  /** The middle and the width of a part of it. */
  class Place(val x: Float, val y: Float, val wide: Float)
}

/**
 * The flat of the road, on the stage: it goes through the keys at the line where notes land and rises over
 * the water from there. A place on it is said as metres to the right of its middle, and metres out from
 * the line.
 *
 * @param middle where the middle of the road is, to the right of the origin of the stage.
 * @param line how far behind the origin the line is, and [up] how far above it.
 * @param rise how much higher the keys were measured for each metre to the right.
 */
internal class RoadPlane(middle: Float, line: Float, up: Float, rise: Float) {
  /** Of a panel that lies in it, with its top away from the player. */
  val turn: Quaternion = Quaternion.fromAxisAngle(Vector3.Backward, Math.toDegrees(atan(rise).toDouble()).toFloat()) *
    Quaternion.fromAxisAngle(Vector3.Right, WaterLevel.DEGREES - 90f)
  private val origin = Vector3(middle, up + rise * middle, -line)
  private val right = turn * Vector3.Right
  private val out = turn * Vector3.Up
  private val normal = turn * Vector3.Backward

  fun point(x: Float, y: Float) = origin + right * x + out * y

  fun pose(x: Float, y: Float) = Pose(point(x, y), turn)

  /**
   * Where on the road to draw what is to be seen at [at], for an eye at [eye]. The black keys stand more than
   * a centimetre out of it, and drawn straight below their tops their light would lie beside them.
   */
  fun seen(at: Vector3, eye: Vector3): Pair<Float, Float> {
    val look = at - eye
    val across = look.dot(normal)
    // An eye level with the road sees nothing of it.
    val met = if (across > -.001f) at else eye + look * ((origin - eye).dot(normal) / across)
    val from = met - origin
    return from.dot(right) to from.dot(out)
  }

  /**
   * The corners of what is lit of a key, by turns right of the middle and out from the line, for an eye at [eye]: the front of a white key, or
   * the top of a black one from where it begins to [blackEnd]. Null where there is no such key, or nothing of it to light.
   */
  fun outline(at: SongPlacement, midi: Int, eye: Vector3, blackEnd: Float = BLACK_END): FloatArray? {
    if (midi !in at.midiRange) return null
    val black = KeyShape.isBlack(midi - at.base)
    val across = at.shape.front(midi - at.base)
    val half = half(black)
    val near = if (black) BLACK_FRONT else WHITE_FRONT
    val far = if (black) minOf(BLACK_END, blackEnd) else WHITE_BACK
    if (far - near < .010f) return null
    return corners(at, midi, eye, across - half, near, across + half, near, across + half, far, across - half, far)
  }

  /** All that shows of a key, for an eye at [eye]: the front of a white one with its tail between the black ones, or the top of a black one. */
  fun face(at: SongPlacement, midi: Int, eye: Vector3): KeyFace {
    val key = midi - at.base
    val black = KeyShape.isBlack(key)
    val across = at.shape.front(key)
    val half = half(black)
    val left = across - half
    val right = across + half
    fun place(from: Float, to: Float, up: Float): KeyFace.Place {
      val (x, y) = seen(at.top(midi, (from + to) / 2f, up), eye)
      return KeyFace.Place(x, y, (to - from) * KeyboardSpan.FULL_SIZE_PITCH * at.scale)
    }
    if (black) return KeyFace(corners(at, midi, eye, left, BLACK_FRONT, right, BLACK_FRONT, right, BLACK_END, left, BLACK_END),
      place(left, right, BLACK_NAME), place(left, right, PAST_HAND))
    val side = at.shape.tailWidth(key) / 2f - BESIDE_BLACK / KeyboardSpan.FULL_SIZE_PITCH
    val tail = at.shape.tail(key)
    val from = maxOf(left, tail - side)
    val to = minOf(right, tail + side)
    val shows = corners(at, midi, eye, left, WHITE_FRONT, right, WHITE_FRONT, right, WHITE_BACK, to, WHITE_BACK, to, BLACK_END, from, BLACK_END, from, WHITE_BACK, left, WHITE_BACK)
    return KeyFace(shows, place(left, right, (WHITE_FRONT + WHITE_BACK) / 2f), place(from, to, PAST_HAND))
  }

  /** Half the width of what is lit of a key at its front, in white keys. */
  private fun half(black: Boolean) = (if (black) .0047f else .0098f) / KeyboardSpan.FULL_SIZE_PITCH

  /** Where places on the top of a key are [seen], each given as how far across the keys and how far up them it is. */
  private fun corners(at: SongPlacement, midi: Int, eye: Vector3, vararg places: Float) = FloatArray(places.size).also { out ->
    for (i in places.indices step 2) {
      val (x, y) = seen(at.top(midi, places[i], places[i + 1]), eye)
      out[i] = x
      out[i + 1] = y
    }
  }

  companion object {
    /** From where to where the front of a white key is lit, and a black key up to just short of where it ends. */
    private const val WHITE_FRONT = -.008f
    private const val WHITE_BACK = .036f
    private const val BLACK_FRONT = .041f
    private const val BLACK_END = .110f
    /** Where the middle of a black key's name is, and how far from the black keys the light on the tail of a white one stays. */
    private const val BLACK_NAME = .056f
    private const val BESIDE_BLACK = .001f
    /**
     * So far up the keys the fingertips no longer hide them, also while they are lifted over the next ones. And the further up, the nearer it is
     * to what stands over the keys, for eyes that see both at once.
     */
    private const val PAST_HAND = .094f

    /** The road at the keys of [at], with its middle so far along them. */
    fun at(at: SongPlacement, middle: Float): RoadPlane {
      val line = at.gate * at.scale
      // Over measured keys it lies just clear of the water. The studio's own keys are drawn, and would hide what is lower than their tops.
      val up = if (at.adjustable) WaterLevel.at(line) + SongRoad.CLEAR - SongPlacement.PHYSICAL_ORIGIN_UP * at.scale
        else at.blackUp * at.scale + SongRoad.CLEAR
      return RoadPlane(middle, line, up, at.risePerKey / KeyboardSpan.FULL_SIZE_PITCH)
    }
  }
}

/** Where the water lies, which the road a song comes down is laid over: metres from the line the keys were measured on. */
internal object WaterLevel {
  /** The far end is higher, so that more of it is seen from over the keys. */
  const val DEGREES = 6f
  const val DEPTH = .72f
  const val BEHIND_KEYS = .150f
  /**
   * Level with the keys, or nearly: the road is laid over the water and ends on them. The back of the piano stands
   * higher, and the water is seen through it.
   */
  private const val ABOVE_KEYS = .0064f

  /** How far above the line the keys were measured on it is, [back] metres behind it. */
  fun at(back: Float) = ABOVE_KEYS + (back - BEHIND_KEYS) * tan(DEGREES * PI.toFloat() / 180f)
}

/**
 * The way of one key's notes, seen from above: metres to the right of the middle of the road, for metres
 * out from the line where the notes of white keys land.
 *
 * @param x where the notes land, and [up] how far beyond the line: black keys have a row of their own.
 * @param half half the width of a note, which is as wide as what shows of the key there.
 * @param out how much further to the right than its key it sets out.
 */
internal class SongLane(val semitone: Int, val x: Float, val up: Float, val half: Float, val black: Boolean, val left: Boolean,
  private val out: Float, private val way: SongWay, private val reach: Float) {
  val straight get() = out == 0f

  /** How far right of the middle a note is when it is [y] out from the line. */
  fun at(y: Float): Float {
    if (out == 0f) return x
    val t = ((y - up) / (reach - up)).coerceIn(0f, 1f)
    if (way == SongWay.FAN) return x + out * t
    val turn = ((t - STRAIGHT) / (1f - STRAIGHT)).coerceIn(0f, 1f)
    return x + out * turn * turn * (3f - 2f * turn)
  }

  /** Which way a note is headed there: how far right the lane goes for each metre out. */
  fun lean(y: Float) = if (out == 0f) 0f else (at(y + .004f) - at(y - .004f)) / .008f

  companion object {
    /** The last of its way, over which a note from the side has straightened out. */
    const val STRAIGHT = .26f
    /** How far out the outermost keys' notes set out, whatever the width of the song. */
    const val FAN_HALF = .300f
    const val SWOOP_NEAR = .120f
    const val SWOOP_FAR = .290f

    /** @param place where on the road the notes of a key land, and [half] how wide they may be. */
    fun of(chart: SongChart, way: SongWay, reach: Float, place: (Int) -> Pair<Float, Float>, half: (Int) -> Float): List<SongLane> {
      val keys = chart.lanes
      if (keys.isEmpty()) return emptyList()
      val at = keys.map { place(it).first }
      val middle = (at.min() + at.max()) / 2f
      val widest = ((at.max() - at.min()) / 2f).coerceAtLeast(.001f)
      val lefts = keys.map { chart.laneHand(it) == NoteHand.LEFT }
      // A song for both hands comes from both sides, a hand to each. One for a single hand parts in the middle.
      val sides = keys.indices.map { i -> if (chart.twoHands) (if (lefts[i]) -1f else 1f) else (at[i] - middle).let { if (it < -.001f) -1f else if (it > .001f) 1f else 0f } }
      return keys.mapIndexed { i, key ->
        val side = sides[i]
        val from = when (way) {
          SongWay.AHEAD -> at[i]
          SongWay.FAN -> middle + (at[i] - middle) * maxOf(1f, FAN_HALF / widest)
          SongWay.SWOOP -> if (side == 0f) at[i] else {
            // Of the keys on one side, the one furthest out sets out furthest out.
            val mine = at.indices.filter { sides[it] == side }.map { at[it] * side }.sorted()
            middle + side * (SWOOP_NEAR + (SWOOP_FAR - SWOOP_NEAR) * if (mine.size < 2) .5f else mine.indexOf(at[i] * side) / (mine.size - 1f))
          }
        }
        SongLane(key, at[i], place(key).second, half(key), KeyShape.isBlack(key), lefts[i], from - at[i], way, reach)
      }
    }
  }
}

/** Which notes are on the road at a moment, and where on their way. How they look is not decided here. */
internal class SongTraffic {
  enum class State { COMING, NEXT, HELD, MISSED }

  class Note {
    var hand = NoteHand.NONE
    var index = 0
    var semitone = 0
    /** Out from where it lands; a little under nothing once its time has gone by. */
    var to = 0f
    /** Where the end of it is, counted the same way: how long it is held. */
    var end = 0f
    var state = State.COMING
    /** From 1 down to 0 as a missed note fades. */
    var strength = 1f
  }

  private val all = Array(MOST) { Note() }
  var count = 0
    private set
  operator fun get(i: Int) = all[i]
  fun clear() { count = 0 }

  /** Reads them off a run, those nearest the keys first. [group] is what is to be played next. */
  fun read(run: SongRun, now: Long, reach: Float, group: List<Int> = run.upcomingGroup()) {
    count = 0
    val travel = travelMs(run).toFloat()
    val next = group.firstOrNull()?.let { run.chart.notes[it].eighth } ?: -1
    // Notes that were played or went by a moment ago are behind the cursor and are still to be seen.
    for (i in (run.nextExpired - BEHIND).coerceAtLeast(0) until run.due.size) {
      if (count == MOST) return
      val left = run.due[i] - now
      if (left > travel) return
      val note = run.chart.notes[i]
      val end = (run.ribbonEnd(i) - now) / travel * reach
      val hit = run.hit(i)
      if (hit && (end <= 0f || note.length < run.chart.beatUnits)) continue
      val gone = now - run.due[i]
      val missed = !hit && i < run.nextExpired
      if (missed && gone > run.reach + FADE_MS) continue
      all[count++].apply {
        index = i
        hand = note.hand
        semitone = note.semitone
        to = when {
          hit -> 0f
          left >= 0 -> left / travel * reach
          // Once its time has passed it slides on a little way towards the player, where it can still be caught.
          else -> -SLIDE * (1f - exp(-gone / SLIDE_MS))
        }
        this.end = end
        state = when {
          hit -> State.HELD
          missed -> State.MISSED
          note.eighth == next -> State.NEXT
          else -> State.COMING
        }
        strength = if (missed) (1f - (gone - run.reach) / FADE_MS).coerceIn(0f, 1f) else 1f
      }
    }
  }

  companion object {
    const val MOST = 64
    private const val BEHIND = 24
    /** Notes are seen this many beats before they are due. */
    const val BEATS = 6
    const val SLIDE = .030f
    private const val SLIDE_MS = 260f
    const val FADE_MS = 260f

    /** How long a note is on its way from the far shore. */
    fun travelMs(run: SongRun) = run.straightTimeFor(BEATS * run.chart.beatUnits)
  }
}

/** The beats and bars that fall within [ahead] milliseconds of [now], as how long each has to go and whether it begins a bar. */
internal inline fun SongRun.beatsAhead(now: Long, ahead: Long, draw: (Long, Boolean) -> Unit) {
  // A song that waits moves its end by exactly as much as every note still to come, even after an early
  // key. Its first note stops moving once it has been played.
  val origin = end - straightTimeFor(chart.eighths)
  val spacing = chart.beatUnits
  val position = ((now - origin).coerceAtLeast(0L) * bpm * spacing / 60_000).toInt()
  val first = position - (position - chart.pickup).mod(spacing)
  for (e in first..chart.eighths step spacing) {
    if (e < 0) continue
    val left = origin + straightTimeFor(e) - now
    if (left > ahead) break
    if (left >= 0) draw(left, (e - chart.pickup).mod(chart.barUnits) == 0)
  }
}
