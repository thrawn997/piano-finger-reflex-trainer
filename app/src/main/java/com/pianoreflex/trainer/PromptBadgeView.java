package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.core.graphics.ColorUtils;

/** The prompt: a note letter on a scalloped Material "cookie" shape that turns with each new prompt. */
public class PromptBadgeView extends View {
  private static final int LOBES = 9;
  private static final float DEPTH = 0.042f;

  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private int fillColor;
  private String label = "";
  private float shapeRotation = 0f;

  public PromptBadgeView(Context c) { this(c, null); }

  public PromptBadgeView(Context c, AttributeSet a) {
    super(c, a);
    fillColor = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    fill.setColor(fillColor);
    rim.setStyle(Paint.Style.STROKE);
    rim.setStrokeWidth(Ui.dp(c, 1.5f));
    rim.setColor(0x38FFFFFF);
    text.setColor(Ui.attr(c, com.google.android.material.R.attr.colorOnPrimary));
    text.setTextAlign(Paint.Align.CENTER);
    text.setTypeface(Ui.displayTypeface());
  }

  public void setLabel(String s) { label = s == null ? "" : s; invalidate(); }

  public void setColors(int fillColor, int textColor) {
    this.fillColor = fillColor;
    fill.setColor(fillColor);
    text.setColor(textColor);
    rebuildShader(getWidth(), getHeight());
    invalidate();
  }

  public float getShapeRotation() { return shapeRotation; }

  /** Rotates only the shape, so the letter stays upright. */
  public void setShapeRotation(float degrees) { shapeRotation = degrees; invalidate(); }

  @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
    float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f - Ui.dp(getContext(), 1);
    path.reset();
    int steps = 240;
    for (int i = 0; i <= steps; i++) {
      double t = 2 * Math.PI * i / steps;
      double rad = r * (1 - DEPTH + DEPTH * Math.cos(LOBES * t));
      float x = cx + (float) (rad * Math.cos(t)), y = cy + (float) (rad * Math.sin(t));
      if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
    }
    path.close();
    text.setTextSize(Math.min(w, h) * 0.56f);
    rebuildShader(w, h);
  }

  private void rebuildShader(int w, int h) {
    float r = Math.min(w, h) / 2f;
    if (r <= 1f) { fill.setShader(null); return; }
    int hi = ColorUtils.blendARGB(fillColor, 0xFFFFFFFF, 0.14f);
    int lo = ColorUtils.blendARGB(fillColor, 0xFF000000, 0.16f);
    fill.setShader(new RadialGradient(w * 0.38f, h * 0.30f, r * 1.18f,
        new int[]{hi, fillColor, lo}, new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP));
  }

  @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    if ((getContentDescription() == null || getContentDescription().length() == 0) && !label.isEmpty()) {
      String norm = StatsStore.normalizeNote(label);
      info.setContentDescription(norm != null ? StatsStore.noteSpoken(norm) : label);
    }
  }

  @Override protected void onDraw(Canvas c) {
    float cx = getWidth() / 2f, cy = getHeight() / 2f;
    float minDim = Math.min(getWidth(), getHeight());
    c.save();
    c.rotate(shapeRotation, cx, cy);
    c.drawPath(path, fill);
    c.drawPath(path, rim);
    float r = minDim * .422f;
    rim.setColor(ColorUtils.setAlphaComponent(text.getColor(), 132));
    c.drawArc(cx - r, cy - r, cx + r, cy + r, 202f, 82f, false, rim);
    c.drawArc(cx - r, cy - r, cx + r, cy + r, 22f, 82f, false, rim);
    rim.setColor(0x38FFFFFF);
    c.restore();
    if (label.length() == 2 && (label.charAt(1) == '\u266F' || label.charAt(1) == '\u266D')) {
      String letter = label.substring(0, 1), acc = label.substring(1);
      float letterSize = minDim * 0.44f, accSize = minDim * 0.30f;
      text.setTextSize(letterSize);
      float lw = text.measureText(letter);
      text.setTextSize(accSize);
      float aw = text.measureText(acc);
      float maxPairW = minDim * 0.72f;
      if (lw + aw > maxPairW && lw + aw > 0f) {
        float scale = maxPairW / (lw + aw);
        letterSize *= scale;
        accSize *= scale;
        text.setTextSize(letterSize);
        lw = text.measureText(letter);
        text.setTextSize(accSize);
        aw = text.measureText(acc);
      }
      text.setTextSize(letterSize);
      Paint.FontMetrics lfm = text.getFontMetrics();
      text.setTextSize(accSize);
      Paint.FontMetrics afm = text.getFontMetrics();
      float total = lw + aw;
      float left = cx - total / 2f;
      text.setTextSize(letterSize);
      c.drawText(letter, left + lw / 2f, cy - (lfm.ascent + lfm.descent) / 2f, text);
      text.setTextSize(accSize);
      c.drawText(acc, left + lw + aw / 2f, cy - minDim * 0.06f - (afm.ascent + afm.descent) / 2f, text);
      return;
    }
    float baseSize = minDim * (label.length() > 1 ? 0.40f : 0.56f);
    text.setTextSize(baseSize);
    float wide = text.measureText(label);
    float maxW = minDim * 0.68f;
    if (wide > maxW && wide > 0f) text.setTextSize(baseSize * maxW / wide);
    Paint.FontMetrics fm = text.getFontMetrics();
    c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, text);
  }
}
