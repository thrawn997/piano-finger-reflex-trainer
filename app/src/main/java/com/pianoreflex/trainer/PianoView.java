package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.core.content.ContextCompat;

/**
 * Two-octave on-screen keyboard. Every finger that lands is its own key press, so several keys can be
 * played at once. White keys report their note; black keys sound but are never part of a prompt.
 */
public class PianoView extends View {
  public interface Listener {
    void onWhiteKey(String note);
    /** @param semitone distance above the keyboard's lowest C, 1 for the first C sharp */
    void onBlackKey(int semitone);
  }

  private static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
  private static final int[] BLACK_AFTER = {0, 1, 3, 4, 5};
  private static final int[] WHITE_SEMITONE = {0, 2, 4, 5, 7, 9, 11};
  /** Black keys are stored in {@link #held} as this plus their position, to tell them from white key indexes. */
  private static final int BLACK = 100;
  private static final int KEYS = 14;
  private static final float BLACK_H = 0.6f, BLACK_W = 0.31f;

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final int white, edge, black, label, good, bad, whiteDown, blackDown;
  private Listener listener;
  private boolean showLabels = false;
  private String flashNote = null;
  private int flashIndex = -1;
  private boolean flashOk = true;
  private final Runnable clearFlash = () -> { flashNote = null; invalidate(); };
  /** Which key each finger currently on the keyboard is holding down (pointer id to key). */
  private final android.util.SparseIntArray held = new android.util.SparseIntArray();

  public PianoView(Context c) { this(c, null); }

  public PianoView(Context c, AttributeSet a) {
    super(c, a);
    white = ContextCompat.getColor(c, R.color.piano_white);
    edge = ContextCompat.getColor(c, R.color.piano_white_edge);
    black = ContextCompat.getColor(c, R.color.piano_black);
    whiteDown = androidx.core.graphics.ColorUtils.blendARGB(white, edge, 0.75f);
    blackDown = androidx.core.graphics.ColorUtils.blendARGB(black, 0xFF8A8690, 0.5f);
    label = ContextCompat.getColor(c, R.color.piano_label);
    good = 0xFF6DD58C;
    bad = 0xFFFF8A80;
    p.setTextAlign(Paint.Align.CENTER);
    p.setTypeface(Typeface.DEFAULT_BOLD);
  }

  public void setListener(Listener l) { listener = l; }

  public void setShowLabels(boolean show) { showLabels = show; invalidate(); }

  /** Lights a key green or red. With index -1 (a hardware keyboard press) every key of that note lights. */
  public void flash(String note, int index, boolean ok) {
    flashNote = note; flashIndex = index; flashOk = ok;
    invalidate();
    removeCallbacks(clearFlash);
    postDelayed(clearFlash, 360L);
  }

  @Override protected void onDetachedFromWindow() {
    removeCallbacks(clearFlash);
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    Context ctx = getContext();
    float w = getWidth(), h = getHeight(), kw = w / KEYS;
    float gap = Ui.dp(ctx, 1), r = Ui.dp(ctx, 7);
    for (int i = 0; i < KEYS; i++) {
      String n = WHITE[i % 7];
      boolean hit = n.equals(flashNote) && (flashIndex < 0 || flashIndex == i);
      rf.set(i * kw + gap, 0, (i + 1) * kw - gap, h);
      p.setColor(edge);
      c.drawRoundRect(rf, r, r, p);
      boolean down = isHeld(i);
      // A held key sinks: it loses its raised edge and darkens a little.
      rf.bottom = h - Ui.dp(ctx, down ? 1 : 3);
      p.setColor(hit ? (flashOk ? good : bad) : down ? whiteDown : white);
      c.drawRoundRect(rf, r, r, p);
      if (showLabels) {
        p.setColor(label);
        p.setTextSize(Ui.sp(ctx, 13));
        c.drawText(n, (i + 0.5f) * kw, h - Ui.dp(ctx, 14), p);
      }
    }
    float br = Ui.dp(ctx, 4);
    for (int oct = 0; oct < 2; oct++) {
      for (int b : BLACK_AFTER) {
        float cx = (oct * 7 + b + 1) * kw;
        p.setColor(isHeld(BLACK + oct * 7 + b) ? blackDown : black);
        rf.set(cx - kw * BLACK_W, -br, cx + kw * BLACK_W, h * BLACK_H);
        c.drawRoundRect(rf, br, br, p);
      }
    }
  }

  private long touchedAt;

  private boolean isHeld(int key) { return held.indexOfValue(key) >= 0; }

  @Override public boolean onTouchEvent(MotionEvent e) {
    // The screen noticed the finger a little before the app was told. Touch times run on a clock that stops in sleep.
    long ago = Math.max(0L, Math.min(250L, android.os.SystemClock.uptimeMillis() - e.getEventTime()));
    touchedAt = android.os.SystemClock.elapsedRealtime() - ago;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        // Fingers on the keys are playing, not scrolling: stop the page taking the gesture over part way through.
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        // fall through
      case MotionEvent.ACTION_POINTER_DOWN: {
        // Each extra finger arrives as its own "pointer down" while the others are still held.
        int i = e.getActionIndex();
        press(e.getPointerId(i), e.getX(i), e.getY(i));
        break;
      }
      case MotionEvent.ACTION_POINTER_UP:
        held.delete(e.getPointerId(e.getActionIndex()));
        invalidate();
        break;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        held.clear();
        invalidate();
        break;
      default:
        break;
    }
    // A click that does not come from a touch (an accessibility service) happens when it is handled.
    touchedAt = 0;
    return true;
  }

  private void press(int pointer, float x, float y) {
    float kw = getWidth() / (float) KEYS;
    if (y < getHeight() * BLACK_H) {
      for (int oct = 0; oct < 2; oct++) {
        for (int b : BLACK_AFTER) {
          float cx = (oct * 7 + b + 1) * kw;
          if (Math.abs(x - cx) <= kw * BLACK_W) {
            held.put(pointer, BLACK + oct * 7 + b);
            invalidate();
            if (listener != null) listener.onBlackKey(oct * 12 + WHITE_SEMITONE[b] + 1);
            return;
          }
        }
      }
    }
    lastTouched = Math.min(KEYS - 1, Math.max(0, (int) (x / kw)));
    held.put(pointer, lastTouched);
    invalidate();
    performClick();
  }

  /** When the screen felt the latest touch, on the {@link android.os.SystemClock#elapsedRealtime} clock. */
  public long touchedAt() { return touchedAt > 0 ? touchedAt : android.os.SystemClock.elapsedRealtime(); }

  @Override public boolean performClick() {
    super.performClick();
    // An accessibility click has no position, so it plays middle C (the first key).
    if (lastTouched < 0) lastTouched = 0;
    if (listener != null) listener.onWhiteKey(WHITE[lastTouched % 7]);
    return true;
  }

  private int lastTouched = -1;

  /** Index of the key last tapped on screen, so the flash can land on that exact key. */
  public int consumeLastTouched() { int i = lastTouched; lastTouched = -1; return i; }
}
