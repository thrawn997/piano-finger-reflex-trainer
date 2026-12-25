package com.pianoreflex.trainer

import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import kotlin.math.min

/** One sound of a bar: what plays it, on which key, from which beat on and for how many, and how hard, as MIDI has it. */
internal class BandNote(val kind: Synth.Kind, val midi: Int, val at: Float, val beats: Float, val velocity: Int)

/** A bar for the band. */
internal open class BandBar(val number: Int, val beats: Int, val bpm: Int, notes: List<BandNote>) {
  /** What is played in it, in the order it begins in. */
  val notes: List<BandNote> = notes.sortedBy { it.at }
  val beatMs get() = 60_000f / bpm
  val ms get() = beats * beatMs
}

/**
 * Keeps a band in time: bar after bar, counted in the frames of the sound they are part of. What the bars are is said by someone else, one
 * ahead, who is told of each when it is heard.
 */
internal class Band(private val told: Told) {
  fun interface Told {
    /** [bar] is heard from [at] on. Told a little before that, by whoever asks for the frames. */
    fun begins(bar: BandBar, at: Long)
  }

  /** When a frame is heard that is so many after the next one. */
  fun interface Clock { fun heardAt(ahead: Int): Long }

  private val next = AtomicReference<BandBar?>()
  private val last = AtomicReference<BandBar?>()
  private var bar: BandBar? = null
  /** How many frames of the bar have gone by, and how many of its notes have begun. */
  private var gone = 0.0
  private var begun = 0

  /** After the bar that is being played comes [bar], in place of any that was to come. */
  fun next(bar: BandBar) = next.set(bar)

  /** [bar] begins with the next beat, wherever the one that is being played has got to, and none is played after it. */
  fun last(bar: BandBar) = last.set(bar)

  /** The next [count] frames, [rate] of them a second. Where there is nothing to play them, without a [synth], they only go by. */
  @Synchronized fun frames(synth: Synth?, count: Int, rate: Int, clock: Clock) {
    var from = 0.0
    // What is less than this of a frame is lost beside how far the bar has got, and waiting for it to go by would never end.
    while (count - from > 1e-6) {
      val now = bar ?: begin(from.toInt(), clock) ?: return
      val beat = 60.0 * rate / now.bpm
      val ending = last.get() != null
      val end = if (ending) min(now.beats * beat, ceil(gone / beat - 1e-6) * beat) else now.beats * beat
      val until = min(end, gone + count - from)
      while (begun < now.notes.size && now.notes[begun].at * beat < until) {
        val note = now.notes[begun++]
        synth?.noteOn(note.midi, note.kind, note.velocity, if (note.beats > 0f) (note.beats * now.beatMs).toInt().coerceAtLeast(1) else Synth.ALONE)
      }
      from += until - gone
      gone = until
      if (gone >= end) {
        bar = null
        if (ending) synth?.rest()
      }
    }
  }

  private fun begin(ahead: Int, clock: Clock): BandBar? {
    val ending = last.getAndSet(null)
    if (ending != null) next.set(null)
    val now = ending ?: next.getAndSet(null) ?: return null
    bar = now
    gone = 0.0
    begun = 0
    told.begins(now, clock.heardAt(ahead))
    return now
  }
}
