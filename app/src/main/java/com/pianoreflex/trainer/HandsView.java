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
  private static final String[] NUMBERS = {"1", "2", "3", "4", "5"};
  private static final float[] FINGER_H = {34, 52, 60, 52, 40};
  private static final float[] RIGHT_DX = {-52, -25, 0, 25, 50};

  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rf = new RectF();
  private final int palm, idle, palmStroke, idleStroke, idleText, right, left, onRight, onLeft, ink, heldFill, onHeld;
  private final String rightLabel, leftLabel;
  private boolean curRight = true, both = false;
  private int curFinger = 2, secondFinger = 0, heldFinger = 0;

  public HandsView(Context c) { this(c, null); }

  public HandsView(Context c, AttributeSet a) {
    super(c, a);
    // Tints of the card colour, so the hands stay visible in both light and dark themes.
    int card = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    ink = Ui.attr(c, com.google.android.material.R.attr.colorOnSurface);
    palm = ColorUtils.blendARGB(card, ink, 0.04f);
    idle = ColorUtils.blendARGB(card, ink, 0.08f);
    palmStroke = Ui.withAlpha(ink, 0x33);
    idleStroke = Ui.withAlpha(ink, 0x45);
    idleText = Ui.attr(c, com.google.android.material.R.attr.colorOnSurfaceVariant);
    right = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    left = Ui.attr(c, com.google.android.material.R.attr.colorTertiary);
    onRight = Ui.attr(c, com.google.android.material.R.attr.colorOnPrimary);
    onLeft = Ui.attr(c, com.google.android.material.R.attr.colorOnTertiary);
    heldFill = Ui.attr(c, com.google.android.material.R.attr.colorSecondaryContainer);
    onHeld = Ui.attr(c, com.google.android.material.R.attr.colorOnSecondaryContainer);
    rightLabel = c.getString(R.string.hand_right_title);
    leftLabel = c.getString(R.string.hand_left_title);
    p.setTextAlign(Paint.Align.CENTER);
    ring.setStyle(Paint.Style.STROKE);
    ring.setStrokeCap(Paint.Cap.ROUND);
  }

  /** @param bothHands highlights the finger on both hands, for Hands together prompts. */
  public void setActive(boolean rightHand, boolean bothHands, int finger) {
    setActive(rightHand, bothHands, finger, 0, 0);
  }

  /** Highlights [finger] as the target to strike and optionally [heldFinger] as the key held down. */
  public void setActive(boolean rightHand, boolean bothHands, int finger, int heldFinger) {
    setActive(rightHand, bothHands, finger, heldFinger, 0);
  }

  /** Highlights [finger] (and optional [secondFinger] for a two-note pair) and optionally [heldFinger] held down. */
  public void setActive(boolean rightHand, boolean bothHands, int finger, int heldFinger, int secondFinger) {
    curRight = rightHand; both = bothHands; curFinger = finger; this.heldFinger = heldFinger; this.secondFinger = secondFinger;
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
    float palmTop = h - 36 * s;
    p.setColor(activeHand ? ColorUtils.blendARGB(palm, accent, .13f) : palm);
    rf.set(cx - 62 * s, palmTop, cx + 62 * s, h - s);
    c.drawRoundRect(rf, 16 * s, 16 * s, p);
    ring.setStrokeWidth(Math.max(1f, 1.2f * s));
    ring.setColor(activeHand ? Ui.withAlpha(accent, 165) : palmStroke);
    c.drawRoundRect(rf, 16 * s, 16 * s, ring);
    for (int f = 1; f <= 5; f++) {
      boolean active = activeHand && (f == curFinger || (secondFinger > 0 && f == secondFinger));
      boolean held = activeHand && !both && heldFinger > 0 && f == heldFinger && !active;
      float fx = cx + (isRight ? RIGHT_DX[f - 1] : -RIGHT_DX[f - 1]) * s;
      float top = palmTop - FINGER_H[f - 1] * s + 10 * s;
      if (active) {
        // A slight lift and a chevron identify the finger even with the colour turned down.
        top -= 4 * s;
        p.setColor(Ui.withAlpha(accent, 50));
        c.drawRoundRect(fx - 14 * s, top - 4 * s, fx + 14 * s, palmTop + 12 * s, 14 * s, 14 * s, p);
      }
      p.setColor(active ? accent : held ? heldFill : idle);
      rf.set(fx - 10 * s, top, fx + 10 * s, palmTop + 8 * s);
      c.drawRoundRect(rf, 10 * s, 10 * s, p);
      ring.setStrokeWidth(Math.max(1f, (active || held ? 2.2f : 1f) * s));
      ring.setColor(active ? ink : held ? accent : idleStroke);
      c.drawRoundRect(rf, 10 * s, 10 * s, ring);
      p.setColor(active ? onAccent : held ? onHeld : idleText);
      p.setTypeface(active || held ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
      p.setTextSize((active ? 15 : 13) * s);
      c.drawText(NUMBERS[f - 1], fx, top + 16 * s, p);
      if (active) {
        ring.setColor(onAccent);
        ring.setStrokeWidth(2 * s);
        c.drawLine(fx - 4 * s, top + 26 * s, fx, top + 22 * s, ring);
        c.drawLine(fx, top + 22 * s, fx + 4 * s, top + 26 * s, ring);
      } else if (held) {
        // A flat pin bar marks the finger held down, distinct from the active strike chevron.
        ring.setColor(onHeld);
        ring.setStrokeWidth(2.2f * s);
        c.drawLine(fx - 4.5f * s, top + 24 * s, fx + 4.5f * s, top + 24 * s, ring);
      }
    }
    String handLabel = isRight ? rightLabel : leftLabel;
    p.setColor(activeHand ? ink : idleText);
    p.setTypeface(activeHand ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    p.setTextSize(13 * s);
    c.drawText(handLabel, cx, h - 9.5f * s, p);
    if (activeHand) {
      float span = p.measureText(handLabel) / 2f + 9 * s;
      p.setColor(accent);
      c.drawCircle(cx - span, h - 14 * s, 2 * s, p);
      c.drawCircle(cx + span, h - 14 * s, 2 * s, p);
    }
  }
}
