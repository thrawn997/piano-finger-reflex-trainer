package com.pianoreflex.trainer

/** How fast a song is played: at its full tempo, or step by step or in practice at a [share] of it, in hundredths. Made by [at]. */
internal data class SongTempo(val pace: SongPace, val share: Int) : Comparable<SongTempo> {
  fun bpm(chart: SongChart) = pace.bpm(chart, share)

  override fun compareTo(other: SongTempo) = compareValuesBy(this, other, { it.pace }, { it.share })

  /** The next one up, or null at full tempo. What comes after step by step is as fast, but does not wait. */
  val faster: SongTempo? get() = when {
    pace.full -> null
    pace.waits -> SongPace.PRACTICE.at(share)
    else -> SongPace.PRACTICE_SPEEDS.firstOrNull { it > share }?.let(pace::at) ?: SongPace.FULL.at(share)
  }

  /** The next one down, or null where there is none. A song that waits is already as slow as its player. */
  val slower: SongTempo? get() =
    if (pace.waits) null else SongPace.PRACTICE_SPEEDS.lastOrNull { it < share }?.let(SongPace.PRACTICE::at)

  companion object {
    /** Every tempo stars are kept for. */
    val ALL = SongPace.entries.flatMap { pace -> SongPace.PRACTICE_SPEEDS.map(pace::at) }.distinct()
  }
}

/** This pace where practice goes at so many hundredths of the song's tempo. */
internal fun SongPace.at(practice: Int) = SongTempo(this, if (full) 100 else practice)

/**
 * A song or a part of one, and how fast it is played. [from] is set for a part that was gone into because it went worst in the song it is a
 * part of: the tempo that song was played at, and is to go back to.
 */
internal class SongTake(val chart: SongChart, val tempo: SongTempo, val from: SongTempo? = null) {
  val bpm get() = tempo.bpm(chart)
}

/** What there is to tap on the card when a song is over, and what the log calls it. */
internal enum class SongOffer(val told: String) { AGAIN("Again"), PART("Hard part"), TEMPO("Another tempo"), NEXT("Next"), SONGS("Songs") }

/**
 * What is worth playing after [take], in the order it stands on the card, and the [best] of it. There are never more than three, and Songs:
 * four in a row is as many as can be pointed at.
 *
 * @param stars how it went. A part is given none, but is worth as many all the same.
 * @param hard the part of it that went worst, if there is one.
 * @param practice the practice speed that is set, in hundredths.
 * @param next what is played after it, unless it goes back to the song it was taken from.
 */
internal class SongOffers(take: SongTake, stars: Int, hard: SongChart?, practice: Int, next: SongTake) {
  val takes: Map<SongOffer, SongTake>
  val best: SongOffer

  init {
    val tempo = take.tempo
    val well = stars >= 3
    val poor = stars <= 1
    val other = when {
      // A part is not taken faster than the song it is to go back into.
      well -> tempo.faster?.takeIf { take.from == null || it <= take.from }
      poor || tempo.pace.full -> tempo.slower
      else -> null
    }
    takes = buildMap {
      put(SongOffer.AGAIN, take)
      // Help at the keys goes on waiting for a learner who chose step by step, and is never faster than the song just was.
      if (hard != null) put(SongOffer.PART, SongTake(hard, minOf(tempo, (if (tempo.pace.waits) tempo.pace else SongPace.PRACTICE).at(practice)), tempo))
      if (other != null) put(SongOffer.TEMPO, SongTake(take.chart, other, take.from))
      if (hard == null || other == null) put(SongOffer.NEXT, take.from?.let { from -> take.chart.whole?.let { SongTake(it, from) } } ?: next)
    }
    best = when {
      hard != null -> SongOffer.PART
      other != null && poor -> SongOffer.TEMPO
      // Whoever goes through a song part by part goes on to the next one first, and faster later.
      other != null && well && (take.chart.whole == null || take.from != null) -> SongOffer.TEMPO
      well -> SongOffer.NEXT
      else -> SongOffer.AGAIN
    }
  }
}
