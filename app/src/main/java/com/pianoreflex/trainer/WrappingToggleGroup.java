package com.pianoreflex.trainer;

import android.content.Context;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import java.util.ArrayList;
import java.util.List;

/**
 * A {@link MaterialButtonToggleGroup} that flows segmented buttons across proportional or
 * wrapped rows when large fonts or long labels would clip inside equal-width narrow slots.
 */
public class WrappingToggleGroup extends MaterialButtonToggleGroup {
  private final int hGapPx;
  private final int vGapPx;
  private final int minTouchHeightPx;
  private boolean wrapping = false;
  // Flat preallocated layout buffers to avoid allocations inside onMeasure.
  private final List<View> visible = new ArrayList<>(8);
  private final int[] natW = new int[32];
  private final int[] colWidths = new int[32];
  private final int[] rowHeights = new int[32];
  private final int[] rowStarts = new int[32];
  private final int[] rowCounts = new int[32];
  private int rowCount = 0;

  public WrappingToggleGroup(Context context) {
    this(context, null);
  }

  public WrappingToggleGroup(Context context, AttributeSet attrs) {
    super(context, attrs);
    hGapPx = Math.round(Ui.dp(context, 4));
    vGapPx = Math.round(Ui.dp(context, 4));
    minTouchHeightPx = Math.round(Ui.dp(context, 48));
  }

  public WrappingToggleGroup(Context context, AttributeSet attrs, int defStyleAttr) {
    super(context, attrs, defStyleAttr);
    hGapPx = Math.round(Ui.dp(context, 4));
    vGapPx = Math.round(Ui.dp(context, 4));
    minTouchHeightPx = Math.round(Ui.dp(context, 48));
  }

  @Override public void addView(View child, int index, ViewGroup.LayoutParams params) {
    super.addView(child, index, params);
    if (child instanceof MaterialButton) {
      MaterialButton b = (MaterialButton) child;
      b.setEllipsize(null);
      b.setMaxLines(Integer.MAX_VALUE);
    }
  }

  @Override protected void onFinishInflate() {
    super.onFinishInflate();
    for (int i = 0; i < getChildCount(); i++) {
      View child = getChildAt(i);
      if (child instanceof MaterialButton) {
        MaterialButton b = (MaterialButton) child;
        b.setEllipsize(null);
        b.setMaxLines(Integer.MAX_VALUE);
      }
    }
  }

  @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
    wrapping = false;
    visible.clear();
    rowCount = 0;

    if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED || getOrientation() != HORIZONTAL) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      return;
    }

    int availW = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
    for (int i = 0; i < getChildCount(); i++) {
      View c = getChildAt(i);
      if (c.getVisibility() != GONE && visible.size() < natW.length) visible.add(c);
    }
    int count = visible.size();
    if (count <= 1 || availW <= 0) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      return;
    }

    int maxNatW = 0;
    for (int i = 0; i < count; i++) {
      natW[i] = measureNaturalButtonWidth(visible.get(i));
      maxNatW = Math.max(maxNatW, natW[i]);
    }

    int equalSlotW = (availW - Math.max(0, count - 1) * Math.max(0, getSpacing())) / count;
    if (maxNatW <= equalSlotW) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      return;
    }

    // Keep MaterialButtonGroup shape initialization happy, then apply wrapped/proportional geometry.
    super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    wrapping = true;

    int curRow = 0;
    int curW = 0;
    rowStarts[0] = 0;
    rowCounts[0] = 0;
    for (int i = 0; i < count; i++) {
      int itemW = Math.min(availW, Math.max(1, natW[i]));
      int extra = rowCounts[curRow] == 0 ? itemW : hGapPx + itemW;
      if (rowCounts[curRow] > 0 && curW + extra > availW) {
        curRow++;
        rowStarts[curRow] = i;
        rowCounts[curRow] = 0;
        curW = itemW;
      } else {
        curW += extra;
      }
      rowCounts[curRow]++;
    }
    rowCount = curRow + 1;

    int totalH = getPaddingTop() + getPaddingBottom();
    for (int r = 0; r < rowCount; r++) {
      int start = rowStarts[r];
      int nInRow = rowCounts[r];
      int sumNat = 0;
      for (int i = start; i < start + nInRow; i++) sumNat += Math.min(availW, Math.max(1, natW[i]));
      int gaps = Math.max(0, nInRow - 1) * hGapPx;
      int leftover = Math.max(0, availW - gaps - sumNat);
      int perButtonBonus = leftover / nInRow;
      int remainder = leftover % nInRow;

      int maxH = minTouchHeightPx;
      for (int j = 0; j < nInRow; j++) {
        int i = start + j;
        View child = visible.get(i);
        int colW = Math.min(availW, Math.max(1, natW[i]) + perButtonBonus + (j < remainder ? 1 : 0));
        child.measure(
            MeasureSpec.makeMeasureSpec(colW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        colWidths[i] = colW;
        maxH = Math.max(maxH, child.getMeasuredHeight());
      }
      for (int i = start; i < start + nInRow; i++) {
        visible.get(i).measure(
            MeasureSpec.makeMeasureSpec(colWidths[i], MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.EXACTLY));
      }
      rowHeights[r] = maxH;
      totalH += maxH;
      if (r > 0) totalH += vGapPx;
    }

    int measuredW = MeasureSpec.getSize(widthMeasureSpec);
    int measuredH = resolveSize(totalH, heightMeasureSpec);
    setMeasuredDimension(measuredW, measuredH);
  }

  @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
    if (!wrapping) {
      super.onLayout(changed, l, t, r, b);
      return;
    }
    boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    int width = r - l;
    int y = getPaddingTop();
    for (int ri = 0; ri < rowCount; ri++) {
      int start = rowStarts[ri];
      int nInRow = rowCounts[ri];
      int rowH = rowHeights[ri];
      int cursor = rtl ? width - getPaddingRight() : getPaddingLeft();
      for (int i = start; i < start + nInRow; i++) {
        View child = visible.get(i);
        int cw = colWidths[i];
        int left = rtl ? cursor - cw : cursor;
        child.layout(left, y, left + cw, y + rowH);
        if (rtl) cursor -= cw + hGapPx;
        else cursor += cw + hGapPx;
      }
      y += rowH + vGapPx;
    }
  }

  private int measureNaturalButtonWidth(View v) {
    if (v instanceof MaterialButton) {
      MaterialButton b = (MaterialButton) v;
      b.setEllipsize(null);
      b.setMaxLines(Integer.MAX_VALUE);
    }
    v.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    int w = v.getMeasuredWidth();
    if (v instanceof MaterialButton) {
      MaterialButton b = (MaterialButton) v;
      CharSequence text = b.getText();
      if (text != null && text.length() > 0) {
        Paint paint = b.getPaint();
        if (paint != null) {
          float textPx = paint.measureText(text, 0, text.length());
          int needed = (int) Math.ceil(textPx)
              + b.getPaddingLeft() + b.getPaddingRight()
              + b.getInsetLeft() + b.getInsetRight();
          if (b.getIcon() != null) {
            int iconW = b.getIconSize() > 0 ? b.getIconSize() : b.getIcon().getIntrinsicWidth();
            needed += Math.max(0, iconW) + b.getIconPadding();
          }
          w = Math.max(w, needed);
        }
      }
    }
    return w;
  }
}
