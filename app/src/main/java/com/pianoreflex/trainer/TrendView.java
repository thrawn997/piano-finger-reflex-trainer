package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Line chart of reaction times against the "instant" and "hunting" thresholds. */
public class TrendView extends View {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path line = new Path(), area = new Path();
  private final int lineColor, gridColor, textColor, surface;
  private List<Integer> values = new ArrayList<>();
  private List<String> labels = new ArrayList<>();
  private String emptyText = "";
  private final DashPathEffect dash;
  private final float[] thresholds = {Ui.FAST_MS / 1000f, Ui.SLOW_MS / 1000f};
  private int mode = StatsStore.LETTERS;
  private float[] xs = new float[0], ys = new float[0];

  public TrendView(Context c) { this(c, null); }

  public TrendView(Context c, AttributeSet a) {
    super(c, a);
    lineColor = Ui.attr(c, androidx.appcompat.R.attr.colorPrimary);
    gridColor = Ui.attr(c, com.google.android.material.R.attr.colorOutlineVariant);
    textColor = Ui.attr(c, com.google.android.material.R.attr.colorOnSurfaceVariant);
    surface = Ui.attr(c, com.google.android.material.R.attr.colorSurfaceBright);
    dash = new DashPathEffect(new float[]{Ui.dp(c, 4), Ui.dp(c, 4)}, 0);
  }

  public void setEmptyText(String s) { emptyText = s; invalidate(); }

  /** The mode sets where the two guide lines sit and how each point is coloured. */
  public void setValues(List<Integer> ms, int mode) {
    setValues(ms, new ArrayList<>(), mode);
  }

  /** Same as {@link #setValues(List, int)}, with optional X-axis labels matching each point. */
  public void setValues(List<Integer> ms, List<String> xLabels, int mode) {
    values = ms;
    labels = xLabels != null && xLabels.size() == ms.size() ? xLabels : new ArrayList<>();
    this.mode = mode;
    float slower = Progress.fingerPaced(mode) ? 1.5f : 1f;
    thresholds[0] = Ui.FAST_MS * slower / 1000f;
    thresholds[1] = Ui.SLOW_MS * slower / 1000f;
    xs = new float[ms.size()];
    ys = new float[ms.size()];
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < ms.size(); i++) {
      if (!labels.isEmpty()) sb.append(labels.get(i)).append(": ");
      sb.append(Ui.seconds(ms.get(i))).append(", ");
    }
    setContentDescription(ms.isEmpty() ? emptyText : sb.toString());
    invalidate();
  }

  @Override protected void onDraw(Canvas c) {
    Context ctx = getContext();
    float w = getWidth(), h = getHeight();
    boolean showLabels = !labels.isEmpty() && !values.isEmpty();
    float padL = Ui.dp(ctx, 38), padR = Ui.dp(ctx, 8), padT = Ui.dp(ctx, 10);
    float padB = Ui.dp(ctx, showLabels ? 24 : 10);
    float plotH = h - padT - padB, plotW = w - padL - padR;
    float maxS = thresholds[1] + 0.7f;
    for (int ms : values) maxS = Math.max(maxS, ms / 1000f + 0.3f);

    p.setTextSize(Ui.sp(ctx, 11));
    for (float t : thresholds) {
      float y = padT + plotH * (1f - t / maxS);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(Ui.dp(ctx, 1));
      p.setPathEffect(dash);
      p.setColor(gridColor);
      c.drawLine(padL, y, w - padR, y, p);
      p.setPathEffect(null);
      p.setStyle(Paint.Style.FILL);
      p.setColor(textColor);
      p.setTextAlign(Paint.Align.LEFT);
      c.drawText(String.format(Locale.getDefault(), "%.1f s", t), 0, y + Ui.dp(ctx, 4), p);
    }

    if (values.isEmpty()) {
      p.setColor(textColor);
      p.setTextSize(Ui.sp(ctx, 13));
      p.setTextAlign(Paint.Align.CENTER);
      c.drawText(emptyText, padL + plotW / 2f, padT + plotH * 0.5f - Ui.dp(ctx, 12), p);
      return;
    }

    int n = values.size();
    line.reset(); area.reset();
    for (int i = 0; i < n; i++) {
      xs[i] = n == 1 ? padL + plotW / 2f : padL + plotW * i / (n - 1f);
      ys[i] = padT + plotH * (1f - Math.min(maxS, values.get(i) / 1000f) / maxS);
      if (i == 0) line.moveTo(xs[i], ys[i]); else line.lineTo(xs[i], ys[i]);
    }
    if (n > 1) {
      area.addPath(line);
      area.lineTo(xs[n - 1], h - padB);
      area.lineTo(xs[0], h - padB);
      area.close();
      p.setStyle(Paint.Style.FILL);
      p.setColor(Ui.withAlpha(lineColor, 0x1F));
      c.drawPath(area, p);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(Ui.dp(ctx, 2.5f));
      p.setStrokeJoin(Paint.Join.ROUND);
      p.setStrokeCap(Paint.Cap.ROUND);
      p.setColor(lineColor);
      c.drawPath(line, p);
    }
    p.setStyle(Paint.Style.FILL);
    for (int i = 0; i < n; i++) {
      boolean lastPoint = i == n - 1;
      float r = Ui.dp(ctx, lastPoint ? 6 : 4);
      p.setColor(surface);
      c.drawCircle(xs[i], ys[i], r + Ui.dp(ctx, 1.5f), p);
      p.setColor(Ui.tierColor(ctx, Progress.paced(values.get(i), mode)));
      c.drawCircle(xs[i], ys[i], r, p);
    }
    if (showLabels) {
      p.setTextSize(Ui.sp(ctx, 10.5f));
      p.setColor(textColor);
      float widest = 0f;
      for (String s : labels) widest = Math.max(widest, p.measureText(s));
      float minGap = widest + Ui.dp(ctx, 10);
      float baseline = h - Ui.dp(ctx, 4);
      if (n == 1) {
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(labels.get(0), xs[0], baseline, p);
      } else {
        int maxLabels = Math.max(2, (int) (plotW / Math.max(1f, minGap)) + 1);
        int step = Math.max(1, (n - 1 + maxLabels - 2) / (maxLabels - 1));
        float lastX = -Float.MAX_VALUE;
        for (int i = 0; i < n; i += step) {
          boolean first = i == 0;
          boolean last = i == n - 1;
          if (!first && !last && xs[n - 1] - xs[i] < minGap) continue;
          if (!first && xs[i] - lastX < minGap) continue;
          p.setTextAlign(first ? Paint.Align.LEFT : last ? Paint.Align.RIGHT : Paint.Align.CENTER);
          c.drawText(labels.get(i), xs[i], baseline, p);
          lastX = xs[i];
        }
        if ((n - 1) % step != 0 && xs[n - 1] - lastX >= minGap * 0.75f) {
          p.setTextAlign(Paint.Align.RIGHT);
          c.drawText(labels.get(n - 1), xs[n - 1], baseline, p);
        }
      }
    }
  }
}
