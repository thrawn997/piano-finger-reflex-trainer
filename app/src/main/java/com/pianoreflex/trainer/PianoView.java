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

/** Two-octave on-screen keyboard. White keys report their note; black keys are landmarks only. */
public class PianoView extends View {
  public interface Listener {
    void onWhiteKey(String note);
    void onBlackKey();
  }

  private static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
  private static final int[] BLACK_AFTER = {0, 1, 3, 4, 5};
  private static final int KEYS = 14;
  private static final float BLACK_H = 0.6f, BLACK_W = 0.31f;

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final int white, edge, black, label, good, bad;
  private Listener listener;
  private boolean showLabels = false;
  private String flashNote = null;
  private int flashIndex = -1;
  private boolean flashOk = true;
  private final Runnable clearFlash = () -> { flashNote = null; invalidate(); };

  public PianoView(Context c) { this(c, null); }

  public PianoView(Context c, AttributeSet a) {
    super(c, a);
    white = ContextCompat.getColor(c, R.color.piano_white);
    edge = ContextCompat.getColor(c, R.color.piano_white_edge);
    black = ContextCompat.getColor(c, R.color.piano_black);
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
      rf.bottom = h - Ui.dp(ctx, 3);
      p.setColor(hit ? (flashOk ? good : bad) : white);
      c.drawRoundRect(rf, r, r, p);
      if (showLabels) {
        p.setColor(label);
        p.setTextSize(Ui.sp(ctx, 13));
        c.drawText(n, (i + 0.5f) * kw, h - Ui.dp(ctx, 14), p);
      }
    }
    p.setColor(black);
    float br = Ui.dp(ctx, 4);
    for (int oct = 0; oct < 2; oct++) {
      for (int b : BLACK_AFTER) {
        float cx = (oct * 7 + b + 1) * kw;
        rf.set(cx - kw * BLACK_W, -br, cx + kw * BLACK_W, h * BLACK_H);
        c.drawRoundRect(rf, br, br, p);
      }
    }
  }

  @Override public boolean onTouchEvent(MotionEvent e) {
    if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
    float x = e.getX(), kw = getWidth() / (float) KEYS;
    if (e.getY() < getHeight() * BLACK_H) {
      for (int oct = 0; oct < 2; oct++) {
        for (int b : BLACK_AFTER) {
          float cx = (oct * 7 + b + 1) * kw;
          if (Math.abs(x - cx) <= kw * BLACK_W) {
            if (listener != null) listener.onBlackKey();
            return true;
          }
        }
      }
    }
    lastTouched = Math.min(KEYS - 1, Math.max(0, (int) (x / kw)));
    performClick();
    return true;
  }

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
