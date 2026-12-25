package com.pianoreflex.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is offered once a song is over, apart from the card it stands on. */
class SongOffersTest {
  private val ode = SongChart.library.single { it.title == "Ode to Joy" }
  private val buns = SongChart.library.single { it.title == "Hot Cross Buns" }
  private val full = SongPace.FULL.at(75)
  private fun practice(share: Int) = SongPace.PRACTICE.at(share)
  private fun step(share: Int) = SongPace.STEP.at(share)

  /** What is offered after a song, as "again 75, tempo 90*": what each goes on at, and a star at the best. */
  private fun after(tempo: SongTempo, stars: Int, hard: Boolean = false, chart: SongChart = ode, from: SongTempo? = null, set: Int = 75) =
    SongOffers(SongTake(chart, tempo, from), stars, chart.parts.firstOrNull().takeIf { hard }, set, SongTake(buns, tempo)).let { offers ->
      assertTrue("$offers", offers.takes.size in 2..3 && offers.best in offers.takes)
      assertEquals(SongOffer.AGAIN, offers.takes.keys.first())
      assertEquals(tempo, offers.takes.getValue(SongOffer.AGAIN).tempo)
      offers.takes.entries.joinToString { (offer, to) -> "${offer.name.lowercase()} ${told(to.tempo)}${if (offer == offers.best) "*" else ""}" }
    }
  private fun told(tempo: SongTempo) = if (tempo.pace.waits) "waits" else "${tempo.share}"

  @Test fun theTemposGoUpAndDownByThePracticeSpeeds() {
    assertEquals(listOf(step(50), practice(50), practice(60), practice(75), practice(90), full, null), generateSequence(step(50)) { it.faster }.toList() + null)
    assertEquals(listOf(full, practice(90), practice(75), practice(60), practice(50)), generateSequence(full) { it.slower }.toList())
    assertNull(step(75).slower)
    assertTrue(step(90) < practice(50) && practice(50) < practice(60) && practice(90) < full)
    assertEquals("full tempo is one tempo, whatever practice is set to", SongPace.FULL.at(50), full)
    assertEquals(9, SongTempo.ALL.size)
    assertEquals(listOf(72, 86, 96), listOf(practice(75), practice(90), full).map { it.bpm(ode) })
  }

  @Test fun threeStarsLeadUpToFullTempoAndThenToTheNextSong() {
    assertEquals("again waits, tempo 75*, next waits", after(step(75), 3))
    assertEquals("again 75, tempo 90*, next 75", after(practice(75), 3))
    assertEquals("again 90, tempo 100*, next 90", after(practice(90), 3))
    assertEquals("again 100, next 100*", after(full, 3))
  }

  @Test fun whatFellShortIsOfferedSlowerAndTheHardPartFirst() {
    // Two stars are nearly there. Only at full tempo is the way there through a slower one.
    assertEquals("again 75, part 75*, next 75", after(practice(75), 2, hard = true))
    assertEquals("again 75*, next 75", after(practice(75), 2))
    assertEquals("again 100, part 75*, tempo 90", after(full, 2, hard = true))
    assertEquals("again 100*, tempo 90, next 100", after(full, 2))
    for (stars in 0..1) {
      assertEquals("again 100, part 75*, tempo 90", after(full, stars, hard = true))
      assertEquals("again 100, tempo 90*, next 100", after(full, stars))
      assertEquals("again 75, part 75*, tempo 60", after(practice(75), stars, hard = true))
      assertEquals("nothing is slower than the slowest", "again 50*, next 50", after(practice(50), stars))
      assertEquals("again waits, part waits*, next waits", after(step(75), stars, hard = true))
    }
  }

  @Test fun theHardPartIsPlayedAtTheSpeedThatIsSetButNeverFasterThanTheSongWas() {
    assertEquals("again 100, part 60*, tempo 90", after(full, 1, hard = true, set = 60))
    assertEquals("again 90, part 75*, tempo 75", after(practice(90), 1, hard = true))
    assertEquals("again 60, part 60*, tempo 50", after(practice(60), 1, hard = true, set = 90))
    val offers = SongOffers(SongTake(ode, full), 1, ode.parts[1], 75, SongTake(buns, full))
    val part = offers.takes.getValue(SongOffer.PART)
    assertSame(ode.parts[1], part.chart)
    assertEquals("it is remembered how fast the song was played", full, part.from)
    assertEquals(72, part.bpm)
  }

  @Test fun aHardPartGoesUpToTheTempoOfItsSongAndBackIntoIt() {
    val part = ode.parts[1]
    assertEquals("again 75, tempo 90*, next 100", after(practice(75), 3, chart = part, from = full))
    assertEquals("again 90, tempo 100*, next 100", after(practice(90), 3, chart = part, from = full))
    assertEquals("again 100, next 100*", after(full, 3, chart = part, from = full))
    assertEquals("no faster than the song it goes back to", "again 75, next 75*", after(practice(75), 3, chart = part, from = practice(75)))
    assertEquals("again waits, next waits*", after(step(75), 3, chart = part, from = step(75)))
    assertEquals("again 75*, next 100", after(practice(75), 2, chart = part, from = full))
    assertEquals("again 75, tempo 60*, next 100", after(practice(75), 1, chart = part, from = full))
    val offers = SongOffers(SongTake(part, practice(75), full), 3, null, 75, SongTake(buns, practice(75)))
    assertSame("back to the song, and not on to what would come next", ode, offers.takes.getValue(SongOffer.NEXT).chart)
    assertNull(offers.takes.getValue(SongOffer.NEXT).from)
    assertEquals("faster, it is still that song's hard part", full, offers.takes.getValue(SongOffer.TEMPO).from)
  }

  @Test fun aPartChosenOnTheWheelGoesOnToTheNextOne() {
    val part = ode.parts[0]
    assertEquals("again 75, tempo 90, next 75*", after(practice(75), 3, chart = part))
    assertEquals("again 75*, next 75", after(practice(75), 2, chart = part))
    assertEquals("again 75, tempo 60*, next 75", after(practice(75), 1, chart = part))
    assertEquals("again 100, next 100*", after(full, 3, chart = part))
  }
}
