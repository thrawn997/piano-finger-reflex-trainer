package com.pianoreflex.trainer;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The recorded instruments, each as soon as it has been read. Until then its notes are made of sines, as they are where it
 * cannot be read at all: nobody waits for a sound. Only the band cannot play without them.
 */
final class Sounds {
  private static final Sounds SHARED = new Sounds();
  private static boolean asked, bandAsked;

  /** The piano is there twice: struck neither softly nor hard, and softly. */
  volatile Instrument piano, soft, celesta;
  volatile Instrument bass, tines, harp, strings, kit;

  static Sounds shared() { return SHARED; }

  /** What plays {@code kind}, or null where that is not a recording, or not yet. */
  Instrument of(Synth.Kind kind) {
    switch (kind) {
      case PIANO: return piano;
      case CHIME: return celesta;
      case BASS: return bass;
      case TINES: return tines;
      case HARP: return harp;
      case STRINGS: return strings;
      case KIT: return kit;
      default: return null;
    }
  }

  /** Reads the piano and the celesta, the first time this is called, on a thread of its own. */
  static synchronized void read(Context context) {
    if (asked) return;
    asked = true;
    AssetManager assets = context.getApplicationContext().getAssets();
    reading(() -> {
      SHARED.piano = open(assets, "piano");
      SHARED.celesta = open(assets, "celesta");
      SHARED.soft = open(assets, "piano-soft");
    });
  }

  /** Reads the instruments of the band, the first time there is one. */
  static synchronized void readBand(Context context) {
    if (bandAsked) return;
    bandAsked = true;
    AssetManager assets = context.getApplicationContext().getAssets();
    reading(() -> {
      SHARED.bass = open(assets, "bass");
      SHARED.tines = open(assets, "tines");
      SHARED.kit = open(assets, "kit");
      SHARED.harp = open(assets, "harp");
      SHARED.strings = open(assets, "strings");
    });
  }

  private static void reading(Runnable work) {
    Thread reading = new Thread(work, "sounds");
    reading.setDaemon(true);
    reading.setPriority(Thread.NORM_PRIORITY - 1);
    reading.start();
  }

  /** The instrument {@code name}, or null where it cannot be read. */
  static Instrument open(AssetManager assets, String name) {
    long from = SystemClock.elapsedRealtime();
    try {
      List<String> list = new ArrayList<>();
      try (BufferedReader lines = new BufferedReader(new InputStreamReader(assets.open("sound/" + name + ".txt"), StandardCharsets.UTF_8))) {
        for (String line; (line = lines.readLine()) != null;) list.add(line);
      }
      ByteArrayOutputStream packed = new ByteArrayOutputStream();
      try (InputStream in = assets.open("sound/" + name + ".bin")) {
        byte[] some = new byte[1 << 16];
        for (int got; (got = in.read(some)) > 0;) packed.write(some, 0, got);
      }
      Instrument made = Instrument.read(list, packed.toByteArray());
      DiagLog.log("audio", "the recorded " + name + " is read, in " + (SystemClock.elapsedRealtime() - from) + " ms");
      return made;
    } catch (IOException | RuntimeException e) {
      DiagLog.log("audio", "the recorded " + name + " cannot be read, and is done without: " + e);
      return null;
    }
  }
}
