package com.pianoreflex.trainer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** How much of a reaction time was the prompt being read out, measured for the log. */
public class VoiceTimingTest {
  @Test public void aKeyAfterTheVoiceIsTimedFromWhereTheVoiceEnded() {
    VoiceTiming voice = new VoiceTiming();
    voice.prompted(10_000);
    voice.began(10_060);
    voice.finished(11_460);
    assertEquals("voice: began 60 ms after the prompt, said in 1400 ms, key pressed 990 ms after it finished", voice.pressed(12_450, true));

    // The next prompt: a wrong key, which is not counted in the round, and the prompt read out again.
    voice.prompted(13_000);
    voice.began(13_040);
    voice.finished(14_240);
    assertEquals("voice: began 40 ms after the prompt, said in 1200 ms, key pressed 300 ms after it finished", voice.pressed(14_540, false));
    voice.began(14_600);
    assertEquals("voice: began 1600 ms after the prompt, key pressed before it had finished", voice.pressed(15_000, true));

    voice.prompted(16_000);
    voice.began(16_050);
    voice.finished(17_250);
    assertEquals("voice: began 50 ms after the prompt, said in 1200 ms, key pressed 100 ms before it had finished", voice.pressed(17_150, true));

    voice.prompted(18_000);
    voice.began(18_000);
    voice.finished(19_000);
    assertEquals("voice: began 0 ms after the prompt, said in 1000 ms, key pressed 510 ms after it finished", voice.pressed(19_510, true));

    assertEquals("voice in the round: 2 right keys after it had finished, on average 1200 ms to say and 750 ms from its end to the key, 2 before it had finished",
        voice.endedLine());
    // The count starts again with the round.
    assertNull(voice.endedLine());
  }

  @Test public void nothingIsSaidOfAPromptTheVoiceWasNotHeardReading() {
    VoiceTiming voice = new VoiceTiming();
    assertNull(voice.pressed(500, true));
    voice.prompted(1_000);
    assertNull(voice.pressed(2_000, true));
    // Cut off or failed: not measured. Finishing without having begun is not a reading either.
    voice.began(2_100);
    voice.lost();
    voice.finished(2_500);
    assertNull(voice.pressed(3_000, true));
    assertNull(voice.endedLine());
  }

  @Test public void theTimeAfterTheVoiceIsWhatThePathGoesBy() {
    VoiceTiming voice = new VoiceTiming();
    assertEquals("no prompt read out: not measured", -1, voice.after(500));
    voice.prompted(1_000);
    assertEquals(-1, voice.after(1_500));
    voice.began(1_010);
    assertEquals("before the voice had finished: no wait at all", 0, voice.after(2_000));
    voice.finished(2_800);
    assertEquals(0, voice.after(2_700));
    assertEquals(1_000, voice.after(3_800));
    voice.lost();
    assertEquals(-1, voice.after(4_000));
  }
}
