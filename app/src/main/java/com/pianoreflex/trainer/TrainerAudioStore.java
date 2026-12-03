package com.pianoreflex.trainer;

import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import java.util.ArrayList;
import java.util.List;

public class TrainerAudioStore {
  public static class Rep {
    public final boolean rightHand, correct;
    public final int finger, ms;
    public final String note;
    public Rep(boolean rh, int f, String n, int ms, boolean ok) {
      rightHand = rh; finger = f; note = n; this.ms = ms; correct = ok;
    }
  }

  public static void save(SharedPreferences prefs, List<Rep> history) {
    StringBuilder sb = new StringBuilder();
    for (int i = Math.max(0, history.size() - 150); i < history.size(); i++) {
      Rep r = history.get(i);
      if (sb.length() > 0) sb.append(';');
      sb.append(r.rightHand ? 'R' : 'L').append(',').append(r.finger).append(',')
        .append(r.note).append(',').append(r.ms).append(',').append(r.correct ? '1' : '0');
    }
    prefs.edit().putString("reps", sb.toString()).apply();
  }

  public static List<Rep> load(SharedPreferences prefs) {
    List<Rep> list = new ArrayList<>();
    String raw = prefs.getString("reps", "");
    if (raw == null || raw.isEmpty()) return list;
    for (String item : raw.split(";")) {
      String[] p = item.split(",");
      if (p.length == 5) {
        try { list.add(new Rep("R".equals(p[0]), Integer.parseInt(p[1]), p[2], Integer.parseInt(p[3]), "1".equals(p[4]))); }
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
