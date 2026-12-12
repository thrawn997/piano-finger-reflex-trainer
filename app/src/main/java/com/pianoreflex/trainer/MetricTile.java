package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;
import androidx.core.graphics.ColorUtils;

/** Small emblems sit in the free space after a metric name. Text always gets first use of the row. */
public class MetricTile extends LinearLayout {
  private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path flame = new Path();
  private final int primary, gold, coral, teal;
  private final float dp;

  public MetricTile(Context context, AttributeSet attrs) {
    super(context, attrs);
    setWillNotDraw(false);
    dp = Ui.dp(context, 1);
    int surface = Ui.attr(context, com.google.android.material.R.attr.colorSurfaceBright);
    boolean night = ColorUtils.calculateLuminance(surface) < .45;
    primary = Ui.attr(context, androidx.appcompat.R.attr.colorPrimary);
    gold = night ? 0xFFFFD378 : 0xFF9C5900;
    coral = night ? 0xFFFF927F : 0xFFC73A3F;
    teal = night ? 0xFF63E6CC : 0xFF006C69;
    ink.setStrokeCap(Paint.Cap.ROUND);
    ink.setStrokeWidth(1.8f);
    flame.moveTo(9f, 1f);
    flame.cubicTo(16f, 5f, 18f, 10f, 16f, 15f);
    flame.cubicTo(14f, 20f, 6f, 20f, 4f, 15f);
    flame.quadTo(2f, 11f, 5f, 7f);
    flame.quadTo(5f, 10f, 7f, 10.5f);
    flame.quadTo(10.4f, 6f, 9f, 1f);
    flame.close();
  }

  @Override protected void onDraw(Canvas c) {
    super.onDraw(c);
    if (!(getParent() instanceof View)) return;
    int id = ((View) getParent()).getId();
    View label = findViewById(R.id.tileLabel);
    if (label == null) return;
    boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    float inset = getPaddingEnd() * .5f;
    float space = (rtl ? label.getLeft() : getWidth() - label.getRight()) - inset;
    float size = Math.min(21f * dp, Math.min(label.getHeight() + dp, space - 4f * dp));
    if (size < 15f * dp) return;
    float left = rtl ? inset : getWidth() - inset - size;
    float top = (label.getTop() + label.getBottom() - size) * .5f;
    c.save();
    c.translate(left, top);
    c.scale(size / 20f, size / 20f);
    ink.setStyle(Paint.Style.FILL);
    if (id == R.id.tileStreak || id == R.id.kpiStreak) {
      ink.setColor(coral);
      c.drawPath(flame, ink);
      ink.setColor(0xFFFFDC83);
      c.drawOval(7.5f, 11f, 12.5f, 17.5f, ink);
    } else if (id == R.id.tileToday || id == R.id.kpiToday) {
      ink.setColor(gold);
      c.drawCircle(10f, 10f, 5f, ink);
      for (int i = 0; i < 8; i++) {
        c.drawLine(10f, 1f, 10f, 2.5f, ink);
        c.rotate(45f, 10f, 10f);
      }
    } else if (id == R.id.kpiAccuracy) {
      ink.setColor(teal);
      c.drawCircle(10f, 10f, 2f, ink);
      ink.setStyle(Paint.Style.STROKE);
      c.drawCircle(10f, 10f, 5f, ink);
      c.drawCircle(10f, 10f, 8.5f, ink);
    } else if (id == R.id.kpiWeek) {
      ink.setStyle(Paint.Style.STROKE);
      ink.setColor(primary);
      c.drawRoundRect(2f, 4f, 18f, 18f, 3f, 3f, ink);
      c.drawLine(2f, 8f, 18f, 8f, ink);
      c.drawLine(6f, 2f, 6f, 5f, ink);
      c.drawLine(14f, 2f, 14f, 5f, ink);
      c.drawLine(6f, 12f, 10f, 12f, ink);
    } else if (id == R.id.kpiGap) {
      ink.setColor(primary);
      for (int i = -2; i <= 2; i++) {
        float height = i == 0 ? 8f : Math.abs(i) == 1 ? 5f : 2f;
        c.drawLine(10f + 4f * i, 10f - height, 10f + 4f * i, 10f + height, ink);
      }
    }
    c.restore();
  }
}
