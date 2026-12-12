package com.pianoreflex.trainer

/** From input event time to submitting the scene update. Display scan-out and audio are separate. */
internal class SongStrikeTimes {
  private val bins = IntArray(251)
  private var count = 0
  private var slowest = 0L

  fun reset() {
    bins.fill(0)
    count = 0
    slowest = 0
  }

  fun record(ms: Long) {
    if (ms < 0) return
    bins[minOf(ms, bins.lastIndex.toLong()).toInt()]++
    slowest = maxOf(slowest, ms)
    count++
  }

  private fun percentile(percent: Int): String {
    var remaining = (count * percent + 99) / 100
    for (i in bins.indices) {
      remaining -= bins[i]
      if (remaining <= 0) return if (i == bins.lastIndex) "$i+" else i.toString()
    }
    return "?"
  }

  override fun toString() = if (count == 0) "no timed strikes" else
    "input to scene ($count strikes) median ${percentile(50)} ms, p95 ${percentile(95)} ms, max $slowest ms"
}
