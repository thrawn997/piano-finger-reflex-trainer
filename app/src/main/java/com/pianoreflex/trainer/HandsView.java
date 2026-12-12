package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** Two hands with numbered fingers; the finger to use is filled in the hand's colour with an active ring. */
public class HandsView extends View {
  private static final float[] FINGER_H = {34, 52, 60, 52, 40};
  private static final float[] RIGHT_DX = {-52, -25, 0, 25, 50};

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final int palm, idle, palmStroke, idleStroke, idleText, right, left, onRight, onLeft, ink;
  private boolean curRight = true, both = false;
  private int curFinger = 2;

  public HandsView(Context c) { this(c, null); }

  public HandsView(Context c, AttributeSet a) {
    super(c, a);
    // Tints of the card colour, so the hands stay visible in both light and dark themes.
    int card = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    ink = Ui.attr(c, com.google.android.material.R.attr.colorOnSurface);
    palm = ColorUtils.blendARGB(card, ink, 0.08f);
    idle = ColorUtils.blendARGB(card, ink, 0.14f);
    palmStroke = Ui.withAlpha(ink, 0x33);
    idleStroke = Ui.withAlpha(ink, 0x45);
    idleText = Ui.attr(c, com.google.android.material.R.attr.colorOnSurfaceVariant);
    right = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    left = Ui.attr(c, com.google.android.material.R.attr.colorTertiary);
    onRight = Ui.attr(c, com.google.android.material.R.attr.colorOnPrimary);
    onLeft = Ui.attr(c, com.google.android.material.R.attr.colorOnTertiary);
    p.setTextAlign(Paint.Align.CENTER);
    ring.setStyle(Paint.Style.STROKE);
  }

  /** @param bothHands highlights the finger on both hands, for Hands together prompts. */
  public void setActive(boolean rightHand, boolean bothHands, int finger) {
    curRight = rightHand; both = bothHands; curFinger = finger;
    invalidate();
  }

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight();
    float gap = Math.min(w * 0.25f, Ui.dp(getContext(), 92));
    float s = Math.min(h / 96f, w / 264f);
    drawHand(c, w / 2f - gap, h, s, false);
    drawHand(c, w / 2f + gap, h, s, true);
  }

  private void drawHand(Canvas c, float cx, float h, float s, boolean isRight) {
    boolean activeHand = both || isRight == curRight;
    int accent = isRight ? right : left;
    int onAccent = isRight ? onRight : onLeft;
    float palmTop = h - 34 * s;
    p.setColor(palm);
    rf.set(cx - 62 * s, palmTop, cx + 62 * s, h);
    c.drawRoundRect(rf, 16 * s, 16 * s, p);
    ring.setStrokeWidth(Math.max(1f, 1.2f * s));
    ring.setColor(palmStroke);
    c.drawRoundRect(rf, 16 * s, 16 * s, ring);
    for (int f = 1; f <= 5; f++) {
      boolean active = activeHand && f == curFinger;
      float fx = cx + (isRight ? RIGHT_DX[f - 1] : -RIGHT_DX[f - 1]) * s;
      float top = palmTop - FINGER_H[f - 1] * s + 10 * s;
      p.setColor(active ? accent : idle);
      rf.set(fx - 10 * s, top, fx + 10 * s, palmTop + 8 * s);
      c.drawRoundRect(rf, 10 * s, 10 * s, p);
      ring.setStrokeWidth(Math.max(1f, (active ? 2.2f : 1f) * s));
      ring.setColor(active ? ink : idleStroke);
      c.drawRoundRect(rf, 10 * s, 10 * s, ring);
      p.setColor(active ? onAccent : idleText);
      p.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
      p.setTextSize(12 * s);
      c.drawText(String.valueOf(f), fx, top + 16 * s, p);
    }
    String handLabel = getResources().getString(isRight ? R.string.hand_right_title : R.string.hand_left_title);
    p.setColor(activeHand ? accent : idleText);
    p.setTypeface(activeHand ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    p.setTextSize(12 * s);
    float textY = h - 9 * s;
    c.drawText(handLabel, cx, textY, p);
    if (activeHand) {
      float halfW = p.measureText(handLabel) * 0.55f;
      p.setColor(accent);
      c.drawRect(cx - halfW, h - 4.5f * s, cx + halfW, h - 2.5f * s, p);
    }
  }
}
