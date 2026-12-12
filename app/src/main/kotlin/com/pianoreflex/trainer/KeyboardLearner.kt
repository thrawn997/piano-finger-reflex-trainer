package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Finds where the keys of a real piano are from the playing itself. Every time a white key sounds and
 * one finger is clearly seen going down, that fingertip marks where that key is; a handful of such
 * marks on different keys gives the line of the whole keyboard, with nothing to hold or line up.
 *
 * The marks are not all true: now and then the finger seen falling was on the other hand, on its way
 * somewhere else. So the line is the one most marks agree on, and the others are left out of it. If
 * the marks start landing somewhere else altogether, and the same way each time (the glasses lost
 * their place, the keyboard was moved or its octave switched), the line is dropped and found again
 * from the new ones. If they land only a key or so off, the line goes over to them as soon as the
 * latest few agree with each other on where the keys now are.
 *
 * The numbers come from six recordings made on XR glasses: the line was found after 8 or 9 presses
 * of a round and from then on put a played key within a quarter of a key of where the whole session
 * later said it was.
 */
internal class KeyboardLearner {
  enum class Change { NONE, FOUND, REFINED, LOST }

  /** A fingertip seen going down as a white key sounded: the key by its number among the white keys, the tip in the tracker's space. */
  internal class Mark(val white: Int, val tip: Vector3)

  /**
   * The line the fingertips were on, one white key after the other. [low] and [high] are the lowest
   * and highest white keys among the [count] marks that agree on it, and [coreLow]..[coreHigh] trim
   * isolated edge marks so a couple of aging notes from the other hand do not overstate the span.
   */
  class Line internal constructor(
    private val zero: Vector3,
    private val step: Vector3,
    val low: Int,
    val high: Int,
    val count: Int,
    val coreLow: Int = low,
    val coreHigh: Int = high,
  ) {
    /** Metres from one white key to the next, measured along the floor. */
    val pitch = hypot(step.x, step.z)

    fun at(white: Float): Vector3 = zero + step * white

    /** How far a point is from a white key: along the keys in white keys, then up and away from the player in metres. */
    internal fun from(white: Float, tip: Vector3): FloatArray {
      val d = tip - at(white)
      val along = (d.x * step.x + d.z * step.z) / (pitch * pitch)
      return floatArrayOf(along, d.y - along * step.y, (d.x * step.z - d.z * step.x) / pitch)
    }

    /** The same measure as [KeyboardSpan.keysFrom]: how far along the keyboard a point is from a key, in white keys. */
    fun keysFrom(midi: Int, x: Float, z: Float): Float {
      // A black key where it is between its white neighbours, which is not over the crack: see [KeyShape].
      val key = at(Math.floorDiv(midi, 12) * 7 + KeyShape.PIANO.front(Math.floorMod(midi, 12)))
      return ((x - key.x) * step.x + (z - key.z) * step.z) / (pitch * pitch)
    }

    /** Whether a key is near enough to the keys the line was found on for the line to say where it is. */
    fun reaches(midi: Int): Boolean {
      val white = StudioKeys.whiteIndex(midi).let { if (it >= 0) it else StudioKeys.whiteIndex(midi - 1) }
      return white in low - REACH..high + REACH
    }

    internal fun agrees(mark: Mark): Boolean {
      val off = from(mark.white.toFloat(), mark.tip)
      return abs(off[0]) <= NEAR_KEYS && abs(off[1]) <= NEAR_UP && abs(off[2]) <= NEAR_BACK
    }

    internal fun elsewhere(mark: Mark): Boolean {
      val off = from(mark.white.toFloat(), mark.tip)
      return abs(off[0]) > FAR_KEYS || abs(off[1]) > 2 * NEAR_UP || abs(off[2]) > 2 * NEAR_BACK
    }

    /**
     * The same keys as a guide lined up on two Cs, so that everything drawn for one can be drawn for
     * the other. The Cs are the pair that best covers the keys the line was found on, never more than
     * [REACH] keys beyond them. The card goes above [cardAt], a white key that need not be a whole one.
     */
    fun span(cardAt: Float = (low + high) / 2f): KeyboardSpan? {
      var best: KeyboardSpan? = null
      var bestShared = Int.MIN_VALUE
      for (octaves in 2 downTo 1) {
        for (c in 0..10 - octaves) {
          val first = c * 7
          val last = first + octaves * 7
          val before = max(0, low - first)
          val after = max(0, last - high)
          if (before > REACH || after > REACH) continue
          val shared = min(high, last) - max(low, first) - before - after
          if (shared <= bestShared) continue
          val span = KeyboardSpan.measure(GuidePoint(c * 12, at(first.toFloat())), GuidePoint((c + octaves) * 12, at(last.toFloat())), cardAt) ?: continue
          best = span
          bestShared = shared
        }
        // Two octaves are what the guide is drawn for; one only where the keys seen so far are too few for two.
        if (best != null) return best
      }
      return null
    }

    internal fun sameAs(other: Line) = zero == other.zero && step == other.step && low == other.low && high == other.high &&
      count == other.count && coreLow == other.coreLow && coreHigh == other.coreHigh

    /** Whether another line would put either end of this one's keys visibly somewhere else. */
    fun differsFrom(other: Line): Boolean {
      for (white in intArrayOf(min(low, other.low), max(high, other.high))) {
        val off = other.from(white.toFloat(), at(white.toFloat()))
        if (abs(off[0]) > SAME_KEYS || abs(off[1]) > SAME_UP || abs(off[2]) > SAME_BACK) return true
      }
      return false
    }

    override fun toString() = "%d fingertips agree between white keys %d and %d, a key every %.1f mm".format(java.util.Locale.US, count, low, high, pitch * 1000f)
  }

  private val marks = ArrayDeque<Mark>()
  /** How far from the line each of the latest marks in a row that were somewhere else was. */
  private val away = ArrayDeque<FloatArray>()
  /** How many marks in a row have not agreed with the line. */
  private var strays = 0

  /** Where the keys are, once enough fingertips agree. */
  var line: Line? = null
    private set

  /**
   * True while the latest fingertips leave it open whether the keys are still where [line] has them:
   * the last one was somewhere else altogether, or more than one in a row has not agreed with it.
   * Until one agrees again, or the line is dropped or moved, it is no ground for telling a player
   * anything. On the recordings that is after one mark in seven.
   */
  val doubted get() = line != null && (strays >= DOUBT_AFTER || away.isNotEmpty())

  /** A fingertip seen going down as a white key sounded. Says what that did to the line. */
  fun saw(white: Int, tip: Vector3): Change {
    if (white < 0 || !tip.x.isFinite() || !tip.y.isFinite() || !tip.z.isFinite()) return Change.NONE
    val mark = Mark(white, tip)
    val before = line
    var lost = false
    if (before != null) {
      if (before.agrees(mark)) {
        strays = 0
        away.clear()
      } else {
        strays++
        if (before.elsewhere(mark)) away.addLast(before.from(white.toFloat(), tip)) else away.clear()
        if (gone()) {
          // The keys are no longer where they were. Only the marks that said so are worth keeping.
          while (marks.size > LOST_AFTER - 1) marks.removeFirst()
          line = null
          strays = 0
          away.clear()
          lost = true
        }
      }
    }
    marks.addLast(mark)
    while (marks.size > KEEP) marks.removeFirst()
    var found = solve(marks.toList())
    val whole = found ?: before
    if (!lost && whole != null && marks.size > RECENT) {
      // The latest marks on their own. While the keys stay put they say what all the marks say. Once
      // most of them agree with each other on keys the others do not, the keys have moved a little,
      // too little to be somewhere else altogether, and waiting for the old marks to be outnumbered
      // would leave everything drawn a key off for a round or more.
      val latest = marks.toList().takeLast(RECENT)
      val recent = solve(latest)
      if (recent != null && latest.count { recent.agrees(it) && whole.agrees(it) } * 2 < recent.count) {
        while (marks.size > RECENT) marks.removeFirst()
        found = recent
        strays = 0
        away.clear()
      }
    }
    if (found != null) line = found
    return when {
      found != null && (before == null || lost) -> Change.FOUND
      // A mark the line leaves out leaves the line as it was.
      found != null -> if (found.sameAs(before!!)) Change.NONE else Change.REFINED
      lost -> Change.LOST
      else -> Change.NONE
    }
  }

  /**
   * Whether the latest marks say the keys have gone somewhere else. Three in a row do when they lie
   * the same way from the line, as they would with the whole keyboard moved or its octave switched.
   * A finger of the other hand seen falling lies a different way each time, by the key that was
   * played, so it takes more of those in a row to be believed.
   */
  private fun gone(): Boolean {
    if (away.size >= LOST_SURELY) return true
    if (away.size < LOST_AFTER) return false
    val latest = away.toList().takeLast(LOST_AFTER)
    for (i in latest.indices) {
      for (j in i + 1 until latest.size) {
        if (abs(latest[i][0] - latest[j][0]) > TOGETHER_KEYS || abs(latest[i][1] - latest[j][1]) > NEAR_UP || abs(latest[i][2] - latest[j][2]) > NEAR_BACK) return false
      }
    }
    return true
  }

  fun forget() {
    marks.clear()
    line = null
    strays = 0
    away.clear()
  }

  /** The line most of some marks agree on, or null while too few do. */
  private fun solve(all: List<Mark>): Line? {
    var agreeing: List<Mark>? = null
    for (i in all.indices) {
      for (j in i + 1 until all.size) {
        if (abs(all[i].white - all[j].white) < PAIR_APART) continue
        val candidate = fit(listOf(all[i], all[j]), settled = false) ?: continue
        val with = all.filter { candidate.agrees(it) }
        if (agreeing == null || with.size > agreeing.size) agreeing = with
      }
    }
    var kept = agreeing ?: return null
    // Twice round: the line through those that agreed, then through those that agree with that.
    repeat(2) {
      val through = fit(kept, settled = true) ?: return null
      kept = all.filter { through.agrees(it) }
    }
    return fit(kept, settled = true)
  }

  /**
   * The straight line that best fits some marks. A [settled] one has to rest on enough of them, on
   * different keys far enough apart, to be worth drawing anything by.
   */
  private fun fit(points: List<Mark>, settled: Boolean): Line? {
    // Two marks far apart in height agree with no line, not even the one through themselves.
    if (points.size < 2) return null
    val low = points.minOf { it.white }
    val high = points.maxOf { it.white }
    if (settled && (points.size < MIN_MARKS || high - low < MIN_SPREAD || points.map { it.white }.distinct().size < MIN_KEYS)) return null
    val n = points.size.toDouble()
    val meanWhite = points.sumOf { it.white.toDouble() } / n
    val spread = points.sumOf { (it.white - meanWhite) * (it.white - meanWhite) }
    if (spread <= 0.0) return null
    val sortedWhites = points.map { it.white }.sorted()
    val trim = if (sortedWhites.size >= CORE_TRIM_MIN) (sortedWhites.size / 10).coerceAtMost(CORE_TRIM_MAX) else 0
    val coreLow = sortedWhites[trim]
    val coreHigh = sortedWhites[sortedWhites.lastIndex - trim]
    fun slope(of: (Vector3) -> Float): Double {
      val mean = points.sumOf { of(it.tip).toDouble() } / n
      return points.sumOf { (it.white - meanWhite) * (of(it.tip) - mean) } / spread
    }
    fun mean(of: (Vector3) -> Float) = points.sumOf { of(it.tip).toDouble() } / n
    var stepX = slope { it.x }
    var stepZ = slope { it.z }
    var pitch = hypot(stepX, stepZ)
    // Mini keys to full-sized ones, as for a guide lined up by hand.
    if (pitch < .014 || pitch > .031) return null
    if (settled) {
      // A few fingertips on keys close together say little about how wide a key is: each is some
      // millimetres out, and five of them over five keys once made the keys a twelfth too wide, which
      // is a key and more out two octaves on. Within a single octave (~7 keys), per-finger reach and
      // posture bias does not average out with more presses either, so narrow spans carry extra width
      // uncertainty toward full size while spans of 12+ keys keep full empirical freedom.
      val coreSpan = max(1, coreHigh - coreLow).toDouble()
      val narrow = ((FULL_SPAN_KEYS - coreSpan) / (FULL_SPAN_KEYS - ONE_OCTAVE_KEYS)).coerceIn(0.0, 1.0)
      val unsure = hypot(
        hypot(MARK_OUT / kotlin.math.sqrt(spread), SAMPLE_OUT / points.size),
        narrow * NARROW_BIAS / coreSpan,
      )
      if (abs(pitch - FULL_SIZE) <= max(OTHER_SIZE * unsure, FULL_SIZE_BAND)) {
        val own = 1 / (unsure * unsure)
        val usual = 1 / (FULL_SIZE_WITHIN * FULL_SIZE_WITHIN)
        val weighed = (pitch * own + FULL_SIZE * usual) / (own + usual)
        stepX *= weighed / pitch
        stepZ *= weighed / pitch
        pitch = weighed
      }
    }
    // A keyboard lies level. Fingertips are followed at slightly different heights from finger to
    // finger and hand to hand, so only a little of the rise they suggest is believed, and the line
    // sits at their middle height.
    val stepY = slope { it.y }.coerceIn(-MAX_RISE * pitch, MAX_RISE * pitch)
    val heights = points.map { it.tip.y - it.white * stepY }.sorted()
    val height = if (heights.size % 2 == 1) heights[heights.size / 2] else (heights[heights.size / 2 - 1] + heights[heights.size / 2]) / 2
    val zero = Vector3((mean { it.x } - meanWhite * stepX).toFloat(), height.toFloat(), (mean { it.z } - meanWhite * stepZ).toFloat())
    return Line(zero, Vector3(stepX.toFloat(), stepY.toFloat(), stepZ.toFloat()), low, high, points.size, coreLow, coreHigh)
  }

  companion object {
    /** A white key of a full-sized keyboard, in metres, and how far keyboards called full-sized are from it. */
    private const val FULL_SIZE = .0235
    private const val FULL_SIZE_WITHIN = .0005
    /** How far along the keys one fingertip seen playing is from the middle of its key, on the recordings. */
    private const val MARK_OUT = .006
    private const val SAMPLE_OUT = .006
    private const val NARROW_BIAS = .009
    private const val ONE_OCTAVE_KEYS = 7.0
    private const val FULL_SPAN_KEYS = 12.0
    private const val CORE_TRIM_MIN = 12
    private const val CORE_TRIM_MAX = 2
    private const val FULL_SIZE_BAND = .0025
    /** Marks that put the key width this many times their own uncertainty from full size are believed: the keys are another size. */
    private const val OTHER_SIZE = 3.0
    /** How many of the latest marks are kept. */
    private const val KEEP = 32
    /** A line is drawn through no fewer marks than this, on no fewer different keys, with at least this many white keys between the outermost. */
    private const val MIN_MARKS = 5
    private const val MIN_KEYS = 3
    private const val MIN_SPREAD = 5
    /** Two marks this many white keys apart are enough to try a line through. */
    private const val PAIR_APART = 3
    /** A mark agrees with a line when its fingertip is this near its key: along the keys in white keys, in height and front to back in metres. */
    private const val NEAR_KEYS = .6f
    private const val NEAR_UP = .020f
    private const val NEAR_BACK = .050f
    /** A mark this far along from its key, or twice as far out in height or depth as an agreeing one may be, is somewhere else altogether. */
    private const val FAR_KEYS = 1.5f
    /**
     * After this many marks in a row somewhere else, each within [TOGETHER_KEYS] of the others along
     * the keys and as near in height and depth as agreeing marks are, the keys are taken to have
     * moved; after [LOST_SURELY] in a row however they lie.
     */
    private const val LOST_AFTER = 3
    private const val LOST_SURELY = 6
    private const val TOGETHER_KEYS = .8f
    /** The latest marks that are also looked at on their own, for keys that have moved only a little. */
    private const val RECENT = 8
    /** After this many marks in a row that do not agree with the line, or one that is somewhere else, it is in doubt. */
    private const val DOUBT_AFTER = 2
    /** How much of the pitch the line may rise from one key to the next. */
    private const val MAX_RISE = .0125
    /** How far beyond the keys it was found on a line is trusted to say where a key is. */
    const val REACH = 4
    /** Two lines are the same for drawing by when their ends are no further apart than this. */
    private const val SAME_KEYS = .15f
    private const val SAME_UP = .004f
    private const val SAME_BACK = .008f
  }
}
