package com.pianoreflex.trainer

import kotlin.math.abs

/** All bounds are inclusive MIDI note numbers. Only shift a score by whole octaves. */
internal object SongKeyboard {
  val virtual = 60 until 60 + StudioKeys.KEY_COUNT
  val presets = listOf(48..72, 41..72, 48..84, 36..84, 36..96, 28..103, 21..108)

  // Even with an unusual low note, a 16-key range always holds a C through E.
  fun valid(keys: IntRange) = keys.first in 0..127 && keys.last in 0..127 && keys.last - keys.first >= 15

  /** The C nearest the preferred register for which both extremes can be played. */
  fun base(extent: IntRange, keys: IntRange, preferred: Int): Int? {
    val first = -Math.floorDiv(extent.first - keys.first, 12) * 12
    val last = Math.floorDiv(keys.last - extent.last, 12) * 12
    if (last < first) return null
    return (first..last step 12).minBy { abs(it - preferred) }
  }

  fun fits(song: SongChart, keys: IntRange): Boolean {
    // Ordinary compact charts fit any complete C-to-B pair. Keep those scores lazy.
    if (song.level == null && song.originalBase == null && base(0..23, keys, 60) != null) return true
    return base(song.extent, keys, 60) != null
  }
}
