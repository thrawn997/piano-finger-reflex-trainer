package com.pianoreflex.trainer

import android.content.Context
import android.os.SystemClock
import java.util.WeakHashMap

/**
 * One tap in the room can arrive as two, a moment apart. Each panel looks after the second half of a
 * tap that lands on itself. This is for the second half that lands on another panel, because the first
 * half changed what is there: a song chosen from the list puts the list away, and the console that was
 * behind it is what the second half finds; Songs on the result card puts the wheel's console where the
 * card was; Close on that console brings the trainer's own back.
 *
 * So a tap taken by one of the app's panels keeps every other one of them from taking a tap for a
 * third of a second. Nobody points at one panel and then another that quickly on purpose.
 */
internal class PanelTaps private constructor() {
  private var at = 0L
  private var on = 0

  /** Whether a tap on [panel] is the second half of one that another panel has just taken. */
  fun stray(panel: Any): Boolean {
    if (on == 0 || on == System.identityHashCode(panel)) return false
    val since = SystemClock.elapsedRealtime() - at
    if (since !in 0 until GAP_MS) return false
    if (told++ < 8) DiagLog.log("studio", "a tap $since ms after one on another panel: taken for the same tap come twice, and ignored")
    return true
  }

  /** A tap on [panel] was taken. */
  fun taken(panel: Any) {
    at = SystemClock.elapsedRealtime()
    on = System.identityHashCode(panel)
  }

  private var told = 0

  companion object {
    const val GAP_MS = 350L
    // One for each activity, and gone with it: nothing here holds on to the activity.
    private val all = WeakHashMap<Context, PanelTaps>()

    fun of(context: Context): PanelTaps = all.getOrPut(context) { PanelTaps() }
  }
}
