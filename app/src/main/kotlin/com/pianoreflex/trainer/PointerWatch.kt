package com.pianoreflex.trainer

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Which of the app's surfaces the device's own pointer is on while the keys of a real piano are played.
 * The pointer's white dots land on whatever surface of the app lies along a hand, shown or not, and at
 * the piano that is a distraction under the fingers. Nothing but the log can say which surface it was,
 * so each one says when the pointer comes over it and the log names it, a few times a minute at most.
 */
internal object PointerWatch {
  private var over = ""
  private var overAt = 0L
  private var keyAt = 0L
  private var saidAt = 0L
  private var said = false
  private val counts = LinkedHashMap<String, Int>()
  private val hidden = HashSet<String>()

  /** The pointer is on the surface called [what]. */
  @JvmStatic @JvmOverloads fun over(what: String, now: Long = SystemClock.uptimeMillis()) {
    over = what
    overAt = now
    check(now, true)
  }

  /** The pointer is on the surface called [what], if this is a pointer hovering there. */
  @JvmStatic fun over(what: String, event: MotionEvent) {
    when (event.actionMasked) {
      MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> over(what)
    }
  }

  /** A key of the real piano has been played. */
  @JvmStatic @JvmOverloads fun key(now: Long = SystemClock.uptimeMillis()) {
    keyAt = now
    check(now, false)
  }

  /** Whether the keys are being played: one was within the last [PLAYING_MS]. */
  @JvmStatic @JvmOverloads fun playing(now: Long = SystemClock.uptimeMillis()) = keyAt != 0L && now - keyAt in 0..PLAYING_MS

  /**
   * The pointer a surface that is only read while playing should ask for: none while the keys are played,
   * and the device's own (null) otherwise. The log says so the first time each surface asks for none.
   */
  fun iconWhilePlaying(context: Context, what: String, now: Long = SystemClock.uptimeMillis()): android.view.PointerIcon? {
    if (!playing(now)) return null
    if (hidden.add(what)) DiagLog.log("studio", "$what asks for no pointer while the keys are played")
    return android.view.PointerIcon.getSystemIcon(context, android.view.PointerIcon.TYPE_NULL)
  }

  private fun check(now: Long, moved: Boolean) {
    if (over.isEmpty() || keyAt == 0L || kotlin.math.abs(overAt - keyAt) > NEAR_MS) return
    // A pointer that stays on a surface is counted once for each key played, and once on coming to it.
    if (moved && counts.containsKey(over) && now - saidAt < NEAR_MS) return
    counts[over] = (counts[over] ?: 0) + 1
    if (said && now - saidAt < GAP_MS) return
    said = true
    saidAt = now
    DiagLog.log("studio", "the device's pointer is on " + over + " while the keys are played; so far " +
      counts.entries.joinToString(", ") { it.key + " " + it.value })
  }

  /** For tests: as if nothing had been seen yet. */
  fun reset() {
    over = ""
    overAt = 0L
    keyAt = 0L
    saidAt = 0L
    said = false
    counts.clear()
    hidden.clear()
  }

  /** The pointer and a key are of one moment when no further apart than this. */
  const val NEAR_MS = 1500L
  /** The log is told no more often than this. */
  const val GAP_MS = 10_000L
  /** The keys count as being played for this long after one. */
  const val PLAYING_MS = 4000L
}

/** The root of a panel made of other views, which says when the device's pointer is on it. */
internal class WatchedFrame(context: Context) : FrameLayout(context) {
  /** What the log calls this panel. */
  var what = "a panel"

  constructor(context: Context, what: String) : this(context) {
    this.what = what
  }

  override fun dispatchHoverEvent(event: MotionEvent): Boolean {
    PointerWatch.over(what, event)
    return super.dispatchHoverEvent(event)
  }
}
