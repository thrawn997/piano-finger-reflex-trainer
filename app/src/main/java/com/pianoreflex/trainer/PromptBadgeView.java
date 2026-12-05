package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** The prompt: a note letter on a scalloped Material "cookie" shape that turns with each new prompt. */
public class PromptBadgeView extends View {
  private static final int LOBES = 9;
  private static final float DEPTH = 0.065f;

  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private String label = "";
  private float shapeRotation = 0f;

  public PromptBadgeView(Context c) { this(c, null); }

  public PromptBadgeView(Context c, AttributeSet a) {
    super(c, a);
    fill.setColor(Ui.attr(c, androidx.appcompat.R.attr.colorPrimary));
    text.setColor(Ui.attr(c, com.google.android.material.R.attr.colorOnPrimary));
    text.setTextAlign(Paint.Align.CENTER);
    text.setTypeface(Ui.displayTypeface());
  }

  public void setLabel(String s) { label = s == null ? "" : s; invalidate(); }

  public void setColors(int fillColor, int textColor) { fill.setColor(fillColor); text.setColor(textColor); invalidate(); }

  public float getShapeRotation() { return shapeRotation; }

  /** Rotates only the shape, so the letter stays upright. */
  public void setShapeRotation(float degrees) { shapeRotation = degrees; invalidate(); }

  @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
    float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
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
  }

  @Override protected void onDraw(Canvas c) {
    float cx = getWidth() / 2f, cy = getHeight() / 2f;
    c.save();
    c.rotate(shapeRotation, cx, cy);
    c.drawPath(path, fill);
    c.restore();
    Paint.FontMetrics fm = text.getFontMetrics();
    c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, text);
  }
}
