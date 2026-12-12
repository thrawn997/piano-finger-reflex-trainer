package com.pianoreflex.trainer;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;

/** The rows a Settings group is made of: a choice between a few values, a switch, and the group's segmented look. */
final class SettingsRows {
  private SettingsRows() {}

  interface Toggle { void set(boolean on); }

  interface Choice { void pick(int index); }

  /** A settings row with a connected button group; the buttons are tagged with their index. */
  static MaterialButtonToggleGroup addChoice(LayoutInflater inf, LinearLayout group, int title, int summary, String[] labels, int selected, Choice onPick) {
    Context context = group.getContext();
    View row = inf.inflate(R.layout.row_choice, group, false);
    ((TextView) row.findViewById(R.id.rowTitle)).setText(title);
    ((TextView) row.findViewById(R.id.rowSummary)).setText(summary);
    MaterialButtonToggleGroup choices = row.findViewById(R.id.rowChoices);
    choices.setContentDescription(context.getString(title));
    for (int i = 0; i < labels.length; i++) {
      MaterialButton b = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonTonalStyle);
      b.setId(View.generateViewId());
      b.setText(labels[i]);
      b.setTag(i);
      b.setMinWidth(0);
      b.setMinimumWidth(0);
      int hPad = Math.round(Ui.dp(context, 8));
      b.setPaddingRelative(hPad, b.getPaddingTop(), hPad, b.getPaddingBottom());
      b.setEllipsize(null);
      b.setMaxLines(Integer.MAX_VALUE);
      b.setContentDescription(context.getString(R.string.setting_choice_description, labels[i], context.getString(title)));
      // Ids are generated, so restoring saved state by id could tick the wrong button.
      b.setSaveEnabled(false);
      choices.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
      if (i == selected) choices.check(b.getId());
    }
    choices.addOnButtonCheckedListener((g, id, checked) -> {
      if (checked) onPick.pick((Integer) g.findViewById(id).getTag());
    });
    group.addView(row);
    return choices;
  }

  static MaterialSwitch addSwitch(LayoutInflater inf, LinearLayout group, int title, int summary, boolean checked, Toggle onChange) {
    View row = inf.inflate(R.layout.row_switch, group, false);
    ((TextView) row.findViewById(R.id.rowTitle)).setText(title);
    ((TextView) row.findViewById(R.id.rowSummary)).setText(summary);
    MaterialSwitch sw = row.findViewById(R.id.rowSwitch);
    sw.setChecked(checked);
    row.setClickable(true);
    row.setFocusable(true);
    row.setOnClickListener(v -> { sw.toggle(); onChange.set(sw.isChecked()); });
    // The whole row is the control, so it reports itself to TalkBack as the switch.
    row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
      @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(host, info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(sw.isChecked());
      }
    });
    group.addView(row);
    return sw;
  }

  /** Gives a settings group the segmented look: large outer corners, small inner ones, hairline gaps. */
  static void shapeGroup(LinearLayout group) {
    Context context = group.getContext();
    float outer = context.getResources().getDimension(R.dimen.group_corner_outer), inner = context.getResources().getDimension(R.dimen.group_corner_inner);
    int gap = context.getResources().getDimensionPixelSize(R.dimen.group_gap);
    int fill = Ui.attr(context, com.google.android.material.R.attr.colorSurfaceBright);
    ColorStateList ripple = ColorStateList.valueOf(Ui.withAlpha(Ui.attr(context, com.google.android.material.R.attr.colorOnSurface), 0x1F));
    int n = group.getChildCount();
    for (int i = 0; i < n; i++) {
      View row = group.getChildAt(i);
      float top = i == 0 ? outer : inner, bottom = i == n - 1 ? outer : inner;
      float[] radii = {top, top, top, top, bottom, bottom, bottom, bottom};
      GradientDrawable shape = new GradientDrawable();
      shape.setColor(fill);
      shape.setCornerRadii(radii);
      GradientDrawable mask = new GradientDrawable();
      mask.setColor(0xFFFFFFFF);
      mask.setCornerRadii(radii);
      row.setBackground(new RippleDrawable(ripple, shape, mask));
      if (i > 0) ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin = gap;
    }
  }
}
