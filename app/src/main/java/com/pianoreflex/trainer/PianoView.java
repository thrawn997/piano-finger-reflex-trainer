package com.pianoreflex.trainer;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

/**
 * Two-octave on-screen keyboard. Every finger that lands is its own key press, so several keys can be
 * played at once. White keys report their note; black keys report their semitone above the lowest C.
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
  private final Paint keyGrad = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final int white, edge, black, label, good, bad, whiteDown, blackDown;
  private LinearGradient whiteShader, whiteDownShader, blackShader, blackDownShader, railShadow;
  private Listener listener;
  private boolean showLabels = false;
  private boolean showBlackLabels = false;
  private String flashNote = null;
  private int flashIndex = -1;
  private int flashBlackSemi = -1;
  private boolean flashOk = true;
  private float flashLevel = 0f;
  private ValueAnimator flashAnim;
  private final Runnable clearFlash = () -> { flashNote = null; flashBlackSemi = -1; flashLevel = 0f; invalidate(); };
  /** Which key each finger currently on the keyboard is holding down (pointer id to key). */
  private final android.util.SparseIntArray held = new android.util.SparseIntArray();

  public PianoView(Context c) { this(c, null); }

  public PianoView(Context c, AttributeSet a) {
    super(c, a);
    white = ContextCompat.getColor(c, R.color.piano_white);
    edge = ContextCompat.getColor(c, R.color.piano_white_edge);
    black = ContextCompat.getColor(c, R.color.piano_black);
    whiteDown = ColorUtils.blendARGB(white, edge, 0.75f);
    blackDown = ColorUtils.blendARGB(black, 0xFF8A8690, 0.5f);
    label = ContextCompat.getColor(c, R.color.piano_label);
    good = 0xFF6DD58C;
    bad = 0xFFFF8A80;
    p.setTextAlign(Paint.Align.CENTER);
    p.setTypeface(Typeface.DEFAULT_BOLD);
  }

  public void setListener(Listener l) { listener = l; }

  public void setShowLabels(boolean show) { showLabels = show; invalidate(); }

  public void setShowBlackLabels(boolean show) { showBlackLabels = show; invalidate(); }

  /** Lights a white key green or red. With index -1 (a hardware keyboard press) every key of that note lights. */
  public void flash(String note, int index, boolean ok) {
    flashNote = note; flashIndex = index; flashBlackSemi = -1; flashOk = ok;
    startFlash();
  }

  /**
   * Lights a black key green or red. Pass a 2-octave semitone (0..23) for a specific on-screen key,
   * or {@code 100 + (midi % 12)} for a hardware keyboard press to light every matching black key.
   */
  public void flashBlack(int semitone, boolean ok) {
    flashNote = null; flashIndex = -1; flashBlackSemi = semitone; flashOk = ok;
    startFlash();
  }

  private void startFlash() {
    flashLevel = 1f;
    removeCallbacks(clearFlash);
    if (flashAnim != null) { flashAnim.cancel(); flashAnim = null; }
    if (ValueAnimator.areAnimatorsEnabled()) {
      flashAnim = ValueAnimator.ofFloat(1f, 0f);
      flashAnim.setDuration(380L);
      flashAnim.setInterpolator(new DecelerateInterpolator(1.3f));
      flashAnim.addUpdateListener(v -> { flashLevel = (float) v.getAnimatedValue(); invalidate(); });
      flashAnim.addListener(new AnimatorListenerAdapter() {
        @Override public void onAnimationEnd(Animator a) {
          if (flashAnim == a) { flashNote = null; flashBlackSemi = -1; flashLevel = 0f; invalidate(); }
        }
      });
      flashAnim.start();
    } else {
      invalidate();
      postDelayed(clearFlash, 360L);
    }
  }

  @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
    super.onSizeChanged(w, h, ow, oh);
    if (h <= 0) return;
    int ivoryTop = ColorUtils.blendARGB(white, edge, 0.14f);
    int ivoryMid = ColorUtils.blendARGB(white, 0xFFFFFFFF, 0.25f);
    int ivoryBot = ColorUtils.blendARGB(white, edge, 0.22f);
    whiteShader = new LinearGradient(0f, 0f, 0f, h,
        new int[]{ivoryTop, ivoryMid, white, ivoryBot},
        new float[]{0f, 0.12f, 0.84f, 1f}, Shader.TileMode.CLAMP);
    whiteDownShader = new LinearGradient(0f, 0f, 0f, h,
        new int[]{ColorUtils.blendARGB(whiteDown, edge, 0.35f), whiteDown, ivoryBot},
        new float[]{0f, 0.24f, 1f}, Shader.TileMode.CLAMP);
    float bh = h * BLACK_H;
    int blackTop = ColorUtils.blendARGB(black, 0xFF474C5A, 0.42f);
    int blackDeep = ColorUtils.blendARGB(black, 0xFF000000, 0.45f);
    blackShader = new LinearGradient(0f, 0f, 0f, bh,
        new int[]{blackTop, black, blackDeep},
        new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP);
    blackDownShader = new LinearGradient(0f, 0f, 0f, bh,
        new int[]{blackDown, black, blackDeep},
        new float[]{0f, 0.65f, 1f}, Shader.TileMode.CLAMP);
    railShadow = new LinearGradient(0f, 0f, 0f, Ui.dp(getContext(), 7),
        0x36000000, 0x00000000, Shader.TileMode.CLAMP);
  }

  @Override protected void onDetachedFromWindow() {
    removeCallbacks(clearFlash);
    if (flashAnim != null) { flashAnim.cancel(); flashAnim = null; }
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    Context ctx = getContext();
    float w = getWidth(), h = getHeight(), kw = w / KEYS;
    float gap = Ui.dp(ctx, 1), r = Ui.dp(ctx, 7);
    float bevel = Ui.dp(ctx, 1.5f);
    for (int i = 0; i < KEYS; i++) {
      String n = WHITE[i % 7];
      boolean hit = flashLevel > 0.01f && n.equals(flashNote) && (flashIndex < 0 || flashIndex == i);
      rf.set(i * kw + gap, 0, (i + 1) * kw - gap, h);
      p.setColor(edge);
      c.drawRoundRect(rf, r, r, p);
      boolean down = isHeld(i);
      // A held key sinks: it loses its raised edge and darkens a little.
      rf.bottom = h - Ui.dp(ctx, down ? 1 : 3.5f);
      if (whiteShader != null) {
        keyGrad.setShader(down ? whiteDownShader : whiteShader);
        c.drawRoundRect(rf, r, r, keyGrad);
      } else {
        p.setColor(down ? whiteDown : white);
        c.drawRoundRect(rf, r, r, p);
      }
      if (hit) {
        int tint = flashOk ? good : bad;
        p.setColor(Ui.withAlpha(tint, (int) (220 * flashLevel)));
        c.drawRoundRect(rf, r, r, p);
        // Bright lip highlight at the front of the struck key.
        p.setColor(Ui.withAlpha(ColorUtils.blendARGB(tint, 0xFFFFFFFF, 0.55f), (int) (200 * flashLevel)));
        c.drawRoundRect(rf.left + bevel, rf.bottom - Ui.dp(ctx, 5), rf.right - bevel, rf.bottom - Ui.dp(ctx, 1), bevel, bevel, p);
      }
      if (showLabels) {
        p.setColor(hit && flashLevel > 0.45f ? 0xFF0A1412 : label);
        p.setTextSize(Ui.sp(ctx, 13));
        c.drawText(n, (i + 0.5f) * kw, h - Ui.dp(ctx, 14), p);
      }
    }
    if (railShadow != null) {
      keyGrad.setShader(railShadow);
      c.drawRect(0, 0, w, Ui.dp(ctx, 7), keyGrad);
    }
    float br = Ui.dp(ctx, 4.5f);
    float bInset = Ui.dp(ctx, 2.2f);
    float bLip = Ui.dp(ctx, 6);
    for (int oct = 0; oct < 2; oct++) {
      for (int bi = 0; bi < BLACK_AFTER.length; bi++) {
        int b = BLACK_AFTER[bi];
        int keySemi = oct * 12 + WHITE_SEMITONE[b] + 1;
        float cx = (oct * 7 + b + 1) * kw;
        boolean bDown = isHeld(BLACK + oct * 7 + b);
        boolean bHit = flashLevel > 0.01f && flashBlackSemi >= 0
            && (flashBlackSemi >= 100 ? (flashBlackSemi - 100) == (keySemi % 12) : flashBlackSemi == keySemi);
        rf.set(cx - kw * BLACK_W, -br, cx + kw * BLACK_W, h * BLACK_H);
        // Subtle drop shadow grounding each black key onto the ivories.
        p.setColor(0x3A000000);
        c.drawRoundRect(rf.left + Ui.dp(ctx, 1), 0f, rf.right + Ui.dp(ctx, 2), rf.bottom + Ui.dp(ctx, 2.5f), br, br, p);
        if (blackShader != null) {
          keyGrad.setShader(bDown ? blackDownShader : blackShader);
          c.drawRoundRect(rf, br, br, keyGrad);
        } else {
          p.setColor(bDown ? blackDown : black);
          c.drawRoundRect(rf, br, br, p);
        }
        // Glossy ebony specular face inset.
        p.setColor(bDown ? 0x26FFFFFF : 0x1EFFFFFF);
        c.drawRoundRect(rf.left + bInset, Ui.dp(ctx, 2), rf.right - bInset, rf.bottom - bLip, br * 0.5f, br * 0.5f, p);
        if (bHit) {
          int tint = flashOk ? good : bad;
          p.setColor(Ui.withAlpha(tint, (int) (230 * flashLevel)));
          c.drawRoundRect(rf, br, br, p);
          p.setColor(Ui.withAlpha(ColorUtils.blendARGB(tint, 0xFFFFFFFF, 0.55f), (int) (210 * flashLevel)));
          c.drawRoundRect(rf.left + bevel, rf.bottom - Ui.dp(ctx, 4.5f), rf.right - bevel, rf.bottom - Ui.dp(ctx, 1), bevel, bevel, p);
        }
        if (showLabels && showBlackLabels) {
          String sharp = StatsStore.BLACK_DISPLAY[bi * 2];
          String flat = StatsStore.BLACK_DISPLAY[bi * 2 + 1];
          float maxW = kw * BLACK_W * 1.75f;
          float ts = Ui.sp(ctx, 8.5f);
          p.setTextSize(ts);
          float wide = Math.max(p.measureText(sharp), p.measureText(flat));
          if (wide > maxW && wide > 0f) p.setTextSize(ts * maxW / wide);
          p.setColor(bHit && flashLevel > 0.45f ? 0xFF0A1412 : 0xFFE2E6EC);
          float lineH = p.getTextSize() * 1.15f;
          float bottomY = rf.bottom - Ui.dp(ctx, 7);
          c.drawText(sharp, cx, bottomY - lineH, p);
          c.drawText(flat, cx, bottomY, p);
        }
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
