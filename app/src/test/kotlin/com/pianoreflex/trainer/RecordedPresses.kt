package com.pianoreflex.trainer

import androidx.xr.runtime.math.Vector3

/**
 * Key presses recorded on XR glasses with a real piano, reduced to the fingertips of both hands
 * around each press. The files under src/test/resources name their columns in a header line.
 */
internal class RecordedPress(val askedRight: Boolean, val askedFinger: Int, val midi: Int, val rightKey: Boolean) {
  /** A moment: milliseconds from the note, which hand, then x y z of the five fingertips, thumb first. */
  class Moment(val dt: Int, val right: Boolean, val xyz: FloatArray) {
    fun tip(finger: Int) = Vector3(xyz[finger * 3], xyz[finger * 3 + 1], xyz[finger * 3 + 2])
  }

  val moments = mutableListOf<Moment>()

  /** What the finger check makes of this press, with the keys where [line] says they are, if it says. */
  fun judge(line: HandTracker.KeyLine? = null): FingerJudge.Verdict? = FingerJudge.judge(moments.map { m ->
    FingerJudge.Sample(m.dt, m.right, FloatArray(5) { m.xyz[it * 3 + 1] },
      line?.let { keys -> FloatArray(5) { keys.keysFrom(midi, m.xyz[it * 3], m.xyz[it * 3 + 2]) } })
  })

  /**
   * As the app judges it with keys found from the playing: the way along the keys, and for a white key
   * the height and depth of each fingertip against where it is played as well, as HandTracker does.
   */
  fun judgeAsApp(found: KeyboardLearner.Line): FingerJudge.Verdict? {
    val white = StudioKeys.whiteIndex(midi)
    return FingerJudge.judge(moments.map { m ->
      val aside = if (white < 0) null else Array(5) { found.from(white.toFloat(), m.tip(it)).let { off -> floatArrayOf(off[1] / found.pitch, off[2] / found.pitch) } }
      FingerJudge.Sample(m.dt, m.right, FloatArray(5) { m.xyz[it * 3 + 1] }, FloatArray(5) { found.keysFrom(midi, m.xyz[it * 3], m.xyz[it * 3 + 2]) },
        aside?.let { a -> FloatArray(5) { a[it][0] } }, aside?.let { a -> FloatArray(5) { a[it][1] } })
    })
  }

  /** Where a fingertip was as the key went down: its mean place over the same moments the hand check looks at. */
  fun tipAtPress(right: Boolean, finger: Int): Vector3? {
    val during = moments.filter { it.right == right && it.dt in FingerJudge.AT_FROM_MS..FingerJudge.AT_TO_MS }
    if (during.size < 3) return null
    return during.map { it.tip(finger - 1) }.reduce { a, b -> a + b } / during.size.toFloat()
  }

  /** The mark this press leaves for [KeyboardLearner], by the same rule as the app: a finger other than the thumb, plainly seen falling on a white key. */
  fun mark(): Pair<Int, Vector3>? {
    val verdict = judge() ?: return null
    val white = StudioKeys.whiteIndex(midi)
    if (!verdict.fallSure || verdict.fallFinger < 2 || white < 0) return null
    return tipAtPress(verdict.fallRight, verdict.fallFinger)?.let { white to it }
  }

  companion object {
    fun read(resource: String): List<RecordedPress> {
      val all = sortedMapOf<Int, RecordedPress>()
      var columns: Map<String, Int>? = null
      RecordedPress::class.java.getResourceAsStream(resource)!!.bufferedReader().useLines { lines ->
        for (line in lines) {
          if (line.startsWith("#")) continue
          val p = line.split(",")
          val named = columns
          if (named == null) {
            columns = p.withIndex().associate { it.value to it.index }
            continue
          }
          val first = named.getValue("thumb_x")
          all.getOrPut(p[named.getValue("press")].toInt()) {
            RecordedPress(p[named.getValue("asked_hand")] == "R", named["asked_finger"]?.let { p[it].toInt() } ?: 0,
              p[named.getValue("midi_note")].toInt(), p[named.getValue("right_key")] == "1")
          }.moments.add(Moment(p[named.getValue("dt_ms")].toInt(), p[named.getValue("side")] == "R", FloatArray(15) { p[first + it].toFloat() }))
        }
      }
      return all.values.toList()
    }
  }
}
