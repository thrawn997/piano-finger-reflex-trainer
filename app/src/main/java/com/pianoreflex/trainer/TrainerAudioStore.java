package com.pianoreflex.trainer;

import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.util.ArrayList;
import java.util.List;

public class TrainerAudioStore {
  public static class Rep {
    public final long ts;
    public final boolean rightHand, correct;
    /** 1-5, or 0 for a Letters Only rep where no finger was prompted. */
    public final int finger;
    public final int ms;
    public final String note;
    public Rep(long ts, boolean rh, int f, String n, int ms, boolean ok) {
      this.ts = ts; rightHand = rh; finger = f; note = n; this.ms = ms; correct = ok;
    }
  }

  /** Reads the pre-1.1 history (last 150 reps, no timestamps) so it can be moved into the history file. */
  public static List<Rep> loadLegacy(SharedPreferences prefs) {
    List<Rep> list = new ArrayList<>();
    String raw = prefs.getString("reps", "");
    if (raw == null || raw.isEmpty()) return list;
    String[] items = raw.split(";");
    long base = System.currentTimeMillis() - items.length * 1000L;
    for (int i = 0; i < items.length; i++) {
      String[] p = items[i].split(",");
      if (p.length == 5) {
        try { list.add(new Rep(base + i * 1000L, "R".equals(p[0]), Integer.parseInt(p[1]), p[2], Integer.parseInt(p[3]), "1".equals(p[4]))); }
        catch (Exception ignored) {}
      }
    }
    return list;
  }

  public static int avgNote(List<Rep> history, String n) {
    long s = 0; int c = 0;
    for (Rep r : history) if (r.correct && r.note.equals(n)) { s += r.ms; c++; }
    return c == 0 ? 0 : (int) (s / c);
  }

  public static int avgFinger(List<Rep> history, int f) {
    long s = 0; int c = 0;
    for (Rep r : history) if (r.correct && r.finger == f) { s += r.ms; c++; }
    return c == 0 ? 0 : (int) (s / c);
  }

  public static void playTone(int midiNote, boolean isErr) {
    new Thread(() -> {
      try {
        int sr = 22050, durMs = isErr ? 240 : 520, samples = sr * durMs / 1000;
        short[] pcm = new short[samples];
        double freq = 440.0 * Math.pow(2.0, (midiNote - 69) / 12.0);
        for (int i = 0; i < samples; i++) {
          double t = i / (double) sr, env = Math.exp(-t * (isErr ? 9.0 : 4.2));
          double w = isErr ? Math.signum(Math.sin(2 * Math.PI * freq * t)) * 0.25
              : (Math.sin(2 * Math.PI * freq * t) * 0.65 + Math.sin(4 * Math.PI * freq * t) * 0.2);
          pcm[i] = (short) (w * env * 14000);
        }
        AudioTrack at = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.length * 2).setTransferMode(AudioTrack.MODE_STATIC).build();
        at.write(pcm, 0, pcm.length); at.play();
        Thread.sleep(durMs + 40L); at.release();
      } catch (Exception ignored) {}
    }).start();
  }
}
