package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class TrainerViews {
  public interface KeyTapListener {
    void onWhiteKey(String note);
    void onBlackLandmark();
  }

  private static int dp(Context c, float v) {
    return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
  }

  public static int tierColor(int ms) {
    return ms < 1200 ? 0xFF34D399 : (ms <= 2500 ? 0xFFFBBF24 : 0xFFFB7185);
  }

  public static class HandsView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    public boolean curRight = true;
    public int curFinger = 2;

    public HandsView(Context c) { super(c); }

    @Override protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight();
      drawHand(c, w * 0.26f, h, false);
      drawHand(c, w * 0.74f, h, true);
    }

    private void drawHand(Canvas c, float cx, float h, boolean isRight) {
      float[] dx = isRight ? new float[]{-52, -24, 0, 24, 48} : new float[]{52, 24, 0, -24, -48};
      float[] fh = new float[]{42, 62, 70, 62, 48};
      float s = dp(getContext(), 1);
      p.setColor(isRight ? 0xFF2B2220 : 0xFF1E2638);
      rf.set(cx - 46 * s, h * 0.56f, cx + 46 * s, h * 0.94f);
      c.drawRoundRect(rf, 18 * s, 18 * s, p);
      for (int f = 1; f <= 5; f++) {
        boolean active = (isRight == curRight) && (f == curFinger);
        float fx = cx + dx[f - 1] * s;
        float top = h * 0.58f - fh[f - 1] * s;
        p.setColor(active ? (isRight ? 0xFFFB923C : 0xFF38BDF8) : 0xFF2D3748);
        rf.set(fx - 9 * s, top, fx + 9 * s, h * 0.64f);
        c.drawRoundRect(rf, 9 * s, 9 * s, p);
        p.setColor(active ? 0xFFFFFFFF : 0xFF9AA4B8);
        p.setTextSize(11 * s);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(String.valueOf(f), fx, top - 4 * s, p);
      }
      p.setColor(isRight ? 0xFFFB923C : 0xFF38BDF8);
      p.setTextSize(10.5f * s);
      c.drawText(isRight ? "RIGHT (1-5)" : "LEFT (5-1)", cx, h * 0.84f, p);
    }
  }

  public static class PianoView extends View {
    private static final String[] WHITE = {"C", "D", "E", "F", "G", "A", "B"};
    private static final int[] BLK = {0, 1, 3, 4, 5};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Handler hdl = new Handler(Looper.getMainLooper());
    private final KeyTapListener listener;
    public boolean showLabels = false;
    private String flashedNote = null;
    private boolean flashOk = true;

    public PianoView(Context c, KeyTapListener l) { super(c); this.listener = l; }

    public void flashKey(String note, boolean ok) {
      flashedNote = note; flashOk = ok; invalidate();
      hdl.postDelayed(() -> { flashedNote = null; invalidate(); }, 360L);
    }

    @Override protected void onDraw(Canvas c) {
      Context ctx = getContext();
      float w = getWidth(), h = getHeight(), kw = w / 14f;
      for (int i = 0; i < 14; i++) {
        String n = WHITE[i % 7];
        boolean hit = n.equals(flashedNote) && i >= 7;
        p.setColor(hit ? (flashOk ? 0xFF34D399 : 0xFFFB7185) : 0xFFF1F5F9);
        rf.set(i * kw + dp(ctx, 1), dp(ctx, 2), (i + 1) * kw - dp(ctx, 1), h - dp(ctx, 2));
        c.drawRoundRect(rf, dp(ctx, 6), dp(ctx, 6), p);
        if (showLabels) {
          p.setColor(0xFF1E293B);
          p.setTextSize(dp(ctx, 12));
          p.setTypeface(Typeface.DEFAULT_BOLD);
          p.setTextAlign(Paint.Align.CENTER);
          c.drawText(n, (i + 0.5f) * kw, h - dp(ctx, 12), p);
        }
      }
      p.setColor(0xFF090D16);
      for (int oct = 0; oct < 2; oct++) {
        for (int b : BLK) {
          float cx = (oct * 7 + b + 1) * kw;
          rf.set(cx - kw * 0.31f, dp(ctx, 2), cx + kw * 0.31f, h * 0.60f);
          c.drawRoundRect(rf, dp(ctx, 4), dp(ctx, 4), p);
        }
      }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        float x = e.getX(), y = e.getY(), kw = getWidth() / 14f;
        if (y < getHeight() * 0.60f) {
          for (int oct = 0; oct < 2; oct++) {
            for (int b : BLK) {
              float cx = (oct * 7 + b + 1) * kw;
              if (Math.abs(x - cx) <= kw * 0.31f) { listener.onBlackLandmark(); return true; }
            }
          }
        }
        int idx = Math.min(13, Math.max(0, (int) (x / kw)));
        listener.onWhiteKey(WHITE[idx % 7]);
        return true;
      }
      return super.onTouchEvent(e);
    }
  }

  public static class TrendView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private List<Integer> recentMs = new ArrayList<>();
    public String emptyText = "Reaction speed curve appears here as you play";

    public TrendView(Context c) { super(c); }

    public void setRecentMs(List<Integer> msList) {
      this.recentMs = msList;
      invalidate();
    }

    @Override protected void onDraw(Canvas c) {
      Context ctx = getContext();
      float w = getWidth(), h = getHeight(), padL = dp(ctx, 24), padR = dp(ctx, 10), padV = dp(ctx, 10);
      float maxS = 3.5f;
      for (int ms : recentMs) maxS = Math.max(maxS, ms / 1000f + 0.3f);

      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(dp(ctx, 1));
      p.setPathEffect(new DashPathEffect(new float[]{8, 8}, 0));
      float y12 = padV + (h - 2 * padV) * (1f - 1.2f / maxS);
      float y25 = padV + (h - 2 * padV) * (1f - 2.5f / maxS);
      p.setColor(0x5534D399); c.drawLine(padL, y12, w - padR, y12, p);
      p.setColor(0x55FB7185); c.drawLine(padL, y25, w - padR, y25, p);
      p.setPathEffect(null);

      if (recentMs.isEmpty()) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF9AA4B8);
        p.setTextSize(dp(ctx, 12));
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(emptyText, w / 2f, h / 2f, p);
        return;
      }
      path.reset();
      for (int i = 0; i < recentMs.size(); i++) {
        float x = recentMs.size() == 1 ? w / 2f : padL + (w - padL - padR) * i / (recentMs.size() - 1f);
        float y = padV + (h - 2 * padV) * (1f - Math.min(maxS, recentMs.get(i) / 1000f) / maxS);
        if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
      }
      if (recentMs.size() > 1) {
        p.setColor(0xCC818CF8);
        p.setStrokeWidth(dp(ctx, 2));
        c.drawPath(path, p);
      }
      p.setStyle(Paint.Style.FILL);
      for (int i = 0; i < recentMs.size(); i++) {
        float x = recentMs.size() == 1 ? w / 2f : padL + (w - padL - padR) * i / (recentMs.size() - 1f);
        float y = padV + (h - 2 * padV) * (1f - Math.min(maxS, recentMs.get(i) / 1000f) / maxS);
        p.setColor(tierColor(recentMs.get(i)));
        c.drawCircle(x, y, dp(ctx, 4), p);
      }
    }
  }
}
