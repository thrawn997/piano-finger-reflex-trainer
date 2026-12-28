package com.pianoreflex.trainer;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.DecelerateInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;
import java.util.List;

/**
 * Two-octave on-screen keyboard. Every finger that lands is its own key press, so several keys can be
 * played at once. White keys report their note; black keys report their semitone above the lowest C.
 */
public class PianoView extends View {
  public interface Listener {
    void onWhiteKey(String note);
    /** @param semitone distance above the keyboard's lowest C, 1 for the first C sharp */
    void onBlackKey(int semitone);
    /** Called when a white key (index 0..13) is released on the on-screen keyboard. */
    default void onWhiteKeyUp(int keyIndex) {}
  }

  private static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
  private static final int[] BLACK_AFTER = {0, 1, 3, 4, 5};
  private static final int[] WHITE_SEMITONE = {0, 2, 4, 5, 7, 9, 11};
  /** Black keys are stored in {@link #held} as this plus their position, to tell them from white key indexes. */
  private static final int BLACK = 100;
  private static final int KEYS = 14;
  private static final int TOTAL_SEMITONES = 24;
  private static final float BLACK_H = 0.6f, BLACK_W = 0.31f;

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint keyGrad = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final Path sparkle = new Path();
  private final int white, edge, black, label, whiteDown, blackDown;
  private LinearGradient whiteShader, whiteDownShader, blackShader, blackDownShader, railShadow;
  private LinearGradient keyEdge, ebonyFace, rail, mintWash, coralWash;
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
  private final PianoTouchHelper touchHelper;

  public PianoView(Context c) { this(c, null); }

  public PianoView(Context c, AttributeSet a) {
    super(c, a);
    white = ContextCompat.getColor(c, R.color.piano_white);
    edge = ContextCompat.getColor(c, R.color.piano_white_edge);
    black = ContextCompat.getColor(c, R.color.piano_black);
    whiteDown = ColorUtils.blendARGB(white, edge, 0.75f);
    blackDown = ColorUtils.blendARGB(black, 0xFF8A8690, 0.5f);
    label = ContextCompat.getColor(c, R.color.piano_label);
    sparkle.moveTo(0f, -1f);
    sparkle.quadTo(0f, 0f, 0.8f, 0f);
    sparkle.quadTo(0f, 0f, 0f, 1f);
    sparkle.quadTo(0f, 0f, -0.8f, 0f);
    sparkle.quadTo(0f, 0f, 0f, -1f);
    sparkle.close();
    p.setTextAlign(Paint.Align.CENTER);
    p.setTypeface(Typeface.DEFAULT_BOLD);
    glyphPaint.setStrokeCap(Paint.Cap.ROUND);
    glyphPaint.setStrokeJoin(Paint.Join.ROUND);
    touchHelper = new PianoTouchHelper(this);
    ViewCompat.setAccessibilityDelegate(this, touchHelper);
    setFocusable(true);
  }

  public void setListener(Listener l) { listener = l; }

  public void setShowLabels(boolean show) { showLabels = show; invalidate(); }

  public void setShowBlackLabels(boolean show) { showBlackLabels = show; invalidate(); }

  /** Lights a white key green or red. With index -1 (a hardware keyboard press) every key of that note lights. */
  public void flash(String note, int index, boolean ok) {
    stopFlash();
    flashNote = note; flashIndex = index; flashBlackSemi = -1; flashOk = ok;
    startFlash();
  }

  /**
   * Lights a black key green or red. Pass a 2-octave semitone (0..23) for a specific on-screen key,
   * or {@code 100 + (midi % 12)} for a hardware keyboard press to light every matching black key.
   */
  public void flashBlack(int semitone, boolean ok) {
    stopFlash();
    flashNote = null; flashIndex = -1; flashBlackSemi = semitone; flashOk = ok;
    startFlash();
  }

  private void stopFlash() {
    // cancel() runs onAnimationEnd synchronously. Clear the old flash before setting the new key.
    removeCallbacks(clearFlash);
    if (flashAnim != null) flashAnim.cancel();
    flashLevel = 0f;
  }

  private void startFlash() {
    flashLevel = 1f;
    if (!ValueAnimator.areAnimatorsEnabled()) {
      invalidate();
      postDelayed(clearFlash, 360L);
      return;
    }
    if (flashAnim == null) {
      flashAnim = ValueAnimator.ofFloat(1f, 0f);
      flashAnim.setDuration(380L);
      flashAnim.setInterpolator(new DecelerateInterpolator(1.3f));
      flashAnim.addUpdateListener(v -> { flashLevel = (float) v.getAnimatedValue(); invalidate(); });
      flashAnim.addListener(new AnimatorListenerAdapter() {
        @Override public void onAnimationEnd(Animator a) { clearFlash.run(); }
      });
    }
    flashAnim.start();
  }

  @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
    super.onSizeChanged(w, h, ow, oh);
    touchHelper.invalidateRoot();
    if (h <= 0 || w <= 0) return;
    int ivoryTop = ColorUtils.blendARGB(white, edge, 0.80f);
    int ivoryMid = ColorUtils.blendARGB(white, 0xFFFFFFFF, 0.25f);
    int ivoryBot = ColorUtils.blendARGB(white, edge, 0.50f);
    whiteShader = new LinearGradient(0f, 0f, 0f, h,
        new int[]{ivoryTop, ivoryMid, ColorUtils.blendARGB(white, 0xFFA4BAE5, 0.12f), ivoryMid, ivoryBot},
        new float[]{0f, 0.23f, 0.58f, 0.82f, 1f}, Shader.TileMode.CLAMP);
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
    // Tile the cross-key bevel over both octaves. Ebony keys straddle each tile boundary.
    float kw = w / (float) KEYS;
    keyEdge = new LinearGradient(0, 0, kw, 0,
        new int[]{0x80FFFFFF, 0x00FFFFFF, 0x002F3558, 0x432F3558},
        new float[]{0f, 0.18f, 0.82f, 1f}, Shader.TileMode.REPEAT);
    ebonyFace = new LinearGradient(-kw * BLACK_W, 0, kw * (1f - BLACK_W), 0,
        new int[]{0x20354377, 0x6AC5D8FF, 0x323B5594, 0x1526386A, 0x52566991, 0x00131C38},
        new float[]{0f, 0.12f, 0.19f, 0.46f, 0.54f, 0.62f}, Shader.TileMode.REPEAT);
    rail = new LinearGradient(0, 0, w, 0,
        new int[]{0xFF6E2847, 0xFFE96C88, 0xFF7E2F5F}, null, Shader.TileMode.CLAMP);
    railShadow = new LinearGradient(0, 0, 0, Ui.dp(getContext(), 10),
        0x990C1027, 0x000C1027, Shader.TileMode.CLAMP);
    mintWash = new LinearGradient(0, 0, 0, h, 0xFFA6FFEA, 0xFF47E5B5, Shader.TileMode.CLAMP);
    coralWash = new LinearGradient(0, 0, 0, h, 0xFFFFBC90, 0xFFFF867D, Shader.TileMode.CLAMP);
  }

  @Override protected void onDetachedFromWindow() {
    stopFlash();
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    Context ctx = getContext();
    float w = getWidth(), h = getHeight(), kw = w / KEYS;
    float gap = Ui.dp(ctx, 0.5f), r = Math.min(kw * 0.17f, Ui.dp(ctx, 4));
    float bevel = Ui.dp(ctx, 1);
    p.setColor(0xFF475271);
    c.drawRoundRect(0, 0, w, h, r, r, p);
    for (int i = 0; i < KEYS; i++) {
      String n = WHITE[i % 7];
      boolean hit = flashLevel > 0.01f && n.equals(flashNote) && (flashIndex < 0 || flashIndex == i);
      rf.set(i * kw + gap, 0, (i + 1) * kw - gap, h);
      p.setColor(edge);
      c.drawRoundRect(rf, r, r, p);
      boolean down = isHeld(i);
      // A held key sinks: it loses its raised edge and darkens a little.
      rf.bottom = h - Ui.dp(ctx, down ? 1 : 4);
      keyGrad.setShader(down ? whiteDownShader : whiteShader);
      c.drawRoundRect(rf, r, r, keyGrad);
      keyGrad.setShader(keyEdge);
      c.drawRoundRect(rf, r, r, keyGrad);
      p.setColor(down ? 0x40788BB4 : 0xDDFFFFFF);
      c.drawRoundRect(rf.left + r, rf.bottom - bevel, rf.right - r, rf.bottom, bevel, bevel, p);
      if (hit) {
        float markY = h * (showLabels ? 0.69f : 0.79f);
        float markSize = Math.min(kw * 0.25f, Math.min(Ui.dp(ctx, 6), h * (showLabels ? 0.051f : 0.09f)));
        drawFlash(c, r, markY, markSize);
        if (flashOk) {
          // Glints stay between the neighbouring black keys, above the label and check mark.
          float lift = h * 0.15f * (1f - flashLevel);
          p.setColor(Ui.withAlpha(0xFF116956, (int) (210 * flashLevel)));
          glint(c, rf.centerX(), h * 0.52f - lift, markSize * 0.72f);
          glint(c, rf.centerX() - kw * 0.06f, h * 0.39f - lift, markSize * 0.42f);
        }
      }
      if (showLabels) {
        p.setColor(hit && flashLevel > 0.45f ? 0xFF0A1412 : label);
        float whiteTs = Math.min(Ui.sp(ctx, 13), Math.min(kw * 0.72f, h * 0.17f));
        p.setTextSize(whiteTs);
        c.drawText(n, (i + 0.5f) * kw, h * 0.91f, p);
      }
    }
    float br = Math.min(kw * 0.14f, Ui.dp(ctx, 3.5f));
    float bInset = Math.min(kw * 0.06f, Ui.dp(ctx, 1.5f));
    for (int oct = 0; oct < 2; oct++) {
      for (int bi = 0; bi < BLACK_AFTER.length; bi++) {
        int b = BLACK_AFTER[bi];
        int keySemi = oct * 12 + WHITE_SEMITONE[b] + 1;
        float cx = (oct * 7 + b + 1) * kw;
        boolean bDown = isHeld(BLACK + oct * 7 + b);
        boolean bHit = flashLevel > 0.01f && flashBlackSemi >= 0
            && (flashBlackSemi >= 100 ? (flashBlackSemi - 100) == (keySemi % 12) : flashBlackSemi == keySemi);
        rf.set(cx - kw * BLACK_W, -br, cx + kw * BLACK_W, h * BLACK_H);
        float depth = Ui.dp(ctx, bDown ? 1 : 2.5f);
        p.setColor(0x39202953);
        c.drawRoundRect(rf.left - depth * 0.4f, 0, rf.right + depth, rf.bottom + depth, br, br, p);
        keyGrad.setShader(bDown ? blackDownShader : blackShader);
        c.drawRoundRect(rf, br, br, keyGrad);
        float front = rf.bottom - Ui.dp(ctx, bDown ? 2 : 5);
        keyGrad.setShader(ebonyFace);
        c.drawRoundRect(rf.left, 0, rf.right, front, br, br, keyGrad);
        p.setColor(bDown ? 0x509BADFF : 0x9C8B9CCA);
        c.drawRoundRect(rf.left + bInset, front - bevel, rf.right - bInset, front, bevel, bevel, p);
        if (bHit) {
          float markY = rf.bottom * (showLabels && showBlackLabels ? 0.26f : 0.64f);
          drawFlash(c, br, markY, Math.min(kw * BLACK_W * 0.52f, Ui.dp(ctx, 5)));
        }
        if (showLabels && showBlackLabels) {
          String sharp = StatsStore.BLACK_DISPLAY[bi * 2];
          String flat = StatsStore.BLACK_DISPLAY[bi * 2 + 1];
          float maxW = kw * BLACK_W * 1.75f;
          float availH = Math.max(Ui.dp(ctx, 6), rf.bottom * 0.51f);
          float ts = Math.min(Ui.sp(ctx, 8.5f), availH / 2.4f);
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
    keyGrad.setShader(railShadow);
    c.drawRect(0, 0, w, Ui.dp(ctx, 10), keyGrad);
    keyGrad.setShader(rail);
    c.drawRect(0, 0, w, Ui.dp(ctx, 2), keyGrad);
  }

  private void glint(Canvas c, float x, float y, float radius) {
    c.save();
    c.translate(x, y);
    c.scale(radius, radius);
    c.drawPath(sparkle, p);
    c.restore();
  }

  /** The same colour wash and high-contrast mark on both key types. */
  private void drawFlash(Canvas c, float corner, float markY, float size) {
    keyGrad.setShader(flashOk ? mintWash : coralWash);
    keyGrad.setAlpha((int) (245 * flashLevel));
    c.drawRoundRect(rf, corner, corner, keyGrad);
    keyGrad.setAlpha(255);
    float rim = Ui.dp(getContext(), 1.5f);
    glyphPaint.setStyle(Paint.Style.STROKE);
    glyphPaint.setStrokeWidth(rim);
    glyphPaint.setColor(Ui.withAlpha(flashOk ? 0xFF00735E : 0xFF971E30, (int) (245 * flashLevel)));
    c.drawRoundRect(rf, corner, corner, glyphPaint);
    float x = rf.centerX();
    float strength = (float) Math.sqrt(flashLevel);
    p.setColor(Ui.withAlpha(0xFFFFFFFF, (int) (214 * strength)));
    c.drawCircle(x, markY, size * 1.28f, p);
    drawHitGlyph(c, x, markY, size, flashOk, strength);
  }

  private void drawHitGlyph(Canvas c, float cx, float cy, float s, boolean ok, float level) {
    glyphPaint.setStyle(Paint.Style.STROKE);
    glyphPaint.setStrokeWidth(Ui.dp(getContext(), 2));
    glyphPaint.setColor(Ui.withAlpha(0xFF0A1412, (int) (235 * level)));
    if (ok) {
      c.drawLine(cx - s * 0.8f, cy + s * 0.05f, cx - s * 0.2f, cy + s * 0.65f, glyphPaint);
      c.drawLine(cx - s * 0.2f, cy + s * 0.65f, cx + s * 0.85f, cy - s * 0.55f, glyphPaint);
    } else {
      c.drawLine(cx - s * 0.65f, cy - s * 0.65f, cx + s * 0.65f, cy + s * 0.65f, glyphPaint);
      c.drawLine(cx + s * 0.65f, cy - s * 0.65f, cx - s * 0.65f, cy + s * 0.65f, glyphPaint);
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
        if (press(e.getPointerId(i), e.getX(i), e.getY(i))) {
          performClick();
        }
        break;
      }
      case MotionEvent.ACTION_POINTER_UP: {
        int pid = e.getPointerId(e.getActionIndex());
        int upKey = held.get(pid, -1);
        held.delete(pid);
        if (upKey >= 0 && upKey < KEYS && !isHeld(upKey) && listener != null) listener.onWhiteKeyUp(upKey);
        invalidate();
        break;
      }
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        if (listener != null) {
          for (int idx = 0; idx < held.size(); idx++) {
            int upKey = held.valueAt(idx);
            if (upKey >= 0 && upKey < KEYS) listener.onWhiteKeyUp(upKey);
          }
        }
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

  private boolean press(int pointer, float x, float y) {
    float kw = getWidth() / (float) KEYS;
    if (y < getHeight() * BLACK_H) {
      for (int oct = 0; oct < 2; oct++) {
        for (int b : BLACK_AFTER) {
          float cx = (oct * 7 + b + 1) * kw;
          if (Math.abs(x - cx) <= kw * BLACK_W) {
            held.put(pointer, BLACK + oct * 7 + b);
            invalidate();
            if (listener != null) listener.onBlackKey(oct * 12 + WHITE_SEMITONE[b] + 1);
            return false;
          }
        }
      }
    }
    lastTouched = Math.min(KEYS - 1, Math.max(0, (int) (x / kw)));
    held.put(pointer, lastTouched);
    invalidate();
    return true;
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

  @Override protected boolean dispatchHoverEvent(MotionEvent event) {
    return touchHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
  }

  @Override public boolean dispatchKeyEvent(KeyEvent event) {
    return touchHelper.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
  }

  @Override protected void onFocusChanged(boolean gainFocus, int direction, @Nullable Rect previouslyFocusedRect) {
    super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
    touchHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
  }

  private final class PianoTouchHelper extends ExploreByTouchHelper {
    PianoTouchHelper(@NonNull View host) {
      super(host);
    }

    @Override protected int getVirtualViewAt(float x, float y) {
      int w = getWidth(), h = getHeight();
      if (w <= 0 || h <= 0) return INVALID_ID;
      float kw = w / (float) KEYS;
      if (y < h * BLACK_H) {
        for (int oct = 0; oct < 2; oct++) {
          for (int b : BLACK_AFTER) {
            float cx = (oct * 7 + b + 1) * kw;
            if (Math.abs(x - cx) <= kw * BLACK_W) {
              return oct * 12 + WHITE_SEMITONE[b] + 1;
            }
          }
        }
      }
      int wi = Math.min(KEYS - 1, Math.max(0, (int) (x / kw)));
      return (wi / 7) * 12 + WHITE_SEMITONE[wi % 7];
    }

    @Override protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {
      if (getWidth() <= 0 || getHeight() <= 0) return;
      for (int s = 0; s < TOTAL_SEMITONES; s++) {
        virtualViewIds.add(s);
      }
    }

    @Override protected void onPopulateNodeForVirtualView(int virtualViewId, @NonNull AccessibilityNodeInfoCompat node) {
      node.setContentDescription(describeKey(virtualViewId));
      node.setClassName("android.widget.Button");
      node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
      node.setClickable(true);
      node.setBoundsInParent(keyBounds(virtualViewId));
    }

    @Override protected boolean onPerformActionForVirtualView(int virtualViewId, int action, @Nullable Bundle arguments) {
      if (action != AccessibilityNodeInfoCompat.ACTION_CLICK || virtualViewId < 0 || virtualViewId >= TOTAL_SEMITONES) {
        return false;
      }
      touchedAt = 0;
      int blackIdx = blackIndexForSemitone(virtualViewId);
      if (blackIdx >= 0) {
        if (listener != null) listener.onBlackKey(virtualViewId);
      } else {
        int whiteIdx = whiteIndexForSemitone(virtualViewId);
        if (whiteIdx >= 0) {
          lastTouched = whiteIdx;
          if (listener != null) {
            listener.onWhiteKey(WHITE[whiteIdx % 7]);
            // An accessibility click has no separate pointer-up event.
            listener.onWhiteKeyUp(whiteIdx);
          }
        }
      }
      sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED);
      return true;
    }

    private String describeKey(int semitone) {
      Context ctx = getContext();
      int octRes = semitone < 12 ? R.string.piano_key_lower : R.string.piano_key_upper;
      int bi = blackIndexForSemitone(semitone);
      if (bi >= 0) {
        String sharp = StatsStore.noteSpoken(StatsStore.BLACK_NOTES[bi * 2]);
        String flat = StatsStore.noteSpoken(StatsStore.BLACK_NOTES[bi * 2 + 1]);
        String pair = ctx.getString(R.string.piano_key_black_pair, sharp, flat);
        return ctx.getString(octRes, pair);
      }
      int wi = whiteIndexForSemitone(semitone);
      String note = wi >= 0 ? WHITE[wi % 7] : WHITE[0];
      return ctx.getString(octRes, note);
    }

    private Rect keyBounds(int semitone) {
      int w = getWidth(), h = getHeight();
      if (w <= 0 || h <= 0) return new Rect(0, 0, 1, 1);
      float kw = w / (float) KEYS;
      int bi = blackIndexForSemitone(semitone);
      if (bi >= 0) {
        int oct = semitone / 12;
        int after = BLACK_AFTER[bi];
        float cx = (oct * 7 + after + 1) * kw;
        int l = Math.max(0, Math.round(cx - kw * BLACK_W));
        int r = Math.min(w, Math.max(l + 1, Math.round(cx + kw * BLACK_W)));
        int b = Math.max(1, Math.round(h * BLACK_H));
        return new Rect(l, 0, r, b);
      }
      int wi = Math.max(0, whiteIndexForSemitone(semitone));
      int l = Math.max(0, Math.round(wi * kw));
      int r = Math.min(w, Math.max(l + 1, Math.round((wi + 1) * kw)));
      return new Rect(l, 0, r, h);
    }

    private int blackIndexForSemitone(int semitone) {
      int inOct = Math.floorMod(semitone, 12);
      for (int bi = 0; bi < BLACK_AFTER.length; bi++) {
        if (WHITE_SEMITONE[BLACK_AFTER[bi]] + 1 == inOct) return bi;
      }
      return -1;
    }

    private int whiteIndexForSemitone(int semitone) {
      int oct = semitone / 12;
      int inOct = Math.floorMod(semitone, 12);
      for (int i = 0; i < WHITE_SEMITONE.length; i++) {
        if (WHITE_SEMITONE[i] == inOct) return oct * 7 + i;
      }
      return -1;
    }
  }
}
