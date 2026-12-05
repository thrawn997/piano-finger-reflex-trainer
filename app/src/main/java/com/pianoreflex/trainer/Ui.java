package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import androidx.core.content.ContextCompat;
import java.util.Locale;

/** Small shared helpers: theme colours, units, and the speed tiers used across the app. */
final class Ui {
  static final int FAST_MS = 1200, SLOW_MS = 2500;

  private Ui() {}

  static int attr(Context c, int attr) {
    TypedValue tv = new TypedValue();
    c.getTheme().resolveAttribute(attr, tv, true);
    return tv.resourceId != 0 ? ContextCompat.getColor(c, tv.resourceId) : tv.data;
  }

  static float dp(Context c, float v) {
    return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
  }

  static float sp(Context c, float v) {
    return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
  }

  static int withAlpha(int color, int alpha) { return (color & 0x00FFFFFF) | (alpha << 24); }

  static int tierColor(Context c, int ms) {
    return ContextCompat.getColor(c, ms < FAST_MS ? R.color.tier_fast : (ms <= SLOW_MS ? R.color.tier_ok : R.color.tier_slow));
  }

  static int tierContainer(int ms) {
    return ms < FAST_MS ? R.color.tier_fast_container : (ms <= SLOW_MS ? R.color.tier_ok_container : R.color.tier_slow_container);
  }

  static int tierLabel(int ms) {
    return ms < FAST_MS ? R.string.tier_fast : (ms <= SLOW_MS ? R.string.tier_ok : R.string.tier_slow);
  }

  static String seconds(int ms) { return String.format(Locale.getDefault(), "%.2f s", ms / 1000.0); }

  static String secondsShort(int ms) { return String.format(Locale.getDefault(), "%.1f s", ms / 1000.0); }

  /** Pixel phones ship Google Sans as a system family; other devices fall back to the default font. */
  static boolean hasGoogleSans() {
    return !Typeface.create("google-sans", Typeface.NORMAL).equals(Typeface.DEFAULT);
  }

  static Typeface displayTypeface() {
    return Typeface.create(hasGoogleSans() ? "google-sans" : "sans-serif", Typeface.BOLD);
  }
}
