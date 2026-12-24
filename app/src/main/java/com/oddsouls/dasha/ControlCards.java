package com.oddsouls.dasha;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

/** Each entire row is a single touch and accessibility target. */
final class ControlCards {
    private final Activity host;
    private final Card dasha, user;
    private final float density;

    ControlCards(Activity host, Panel panel, Runnable chooseDasha, Runnable chooseUser) {
        this.host = host;
        density = host.getResources().getDisplayMetrics().density;
        dasha = new Card(panel, "Даша", R.drawable.dasha_icon, 0xff00685f, chooseDasha);
        user = new Card(panel, "Пользователь", R.drawable.ic_person, 0xff224e79, chooseUser);
    }

    void select(boolean controls) {
        dasha.select(controls);
        user.select(!controls);
    }

    private int dp(int value) { return Math.round(value * density); }

    private final class Card {
        private final LinearLayout row = new LinearLayout(host);
        private final TextView label = new TextView(host);
        private final TextView name = new TextView(host);
        private final ImageView mark = new ImageView(host);
        private final int accent;

        Card(Panel parent, String who, int icon, int accent, Runnable click) {
            this.accent = accent;
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(14), dp(14), dp(14));
            row.setMinimumHeight(dp(100));
            row.setFocusable(true);
            row.setOnClickListener(v -> click.run());
            row.setContentDescription("Телефоном управляет " + who);
            row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View view,
                        android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(view, info);
                    info.setClassName(RadioButton.class.getName());
                    info.setCheckable(true);
                    info.setChecked(view.isSelected());
                }
            });
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(-1, -2);
            slot.bottomMargin = dp(12);
            parent.addView(row, slot);

            ImageView portrait = new ImageView(host);
            portrait.setImageResource(icon);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(Color.WHITE);
            portrait.setBackground(circle);
            portrait.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            portrait.setClipToOutline(true);
            row.addView(portrait, dp(48), dp(48));

            LinearLayout words = new LinearLayout(host);
            words.setOrientation(LinearLayout.VERTICAL);
            words.setPadding(dp(12), 0, dp(6), 0);
            words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            label.setText("Телефоном управляет");
            label.setTextSize(14);
            name.setText(who);
            name.setTextSize(21);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            words.addView(label);
            words.addView(name);
            row.addView(mark, dp(26), dp(26));
        }

        void select(boolean active) {
            if (row.getBackground() != null && active == row.isSelected()) return;
            row.setSelected(active);
            GradientDrawable face = new GradientDrawable();
            face.setCornerRadius(dp(22));
            face.setColor(active ? accent : 0xfff0f5f8);
            if (!active) face.setStroke(dp(1), 0xffc7d7e1);
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(
                    active ? 0x40ffffff : 0x2400525e), face, null));
            label.setTextColor(active ? 0xffe1f4f4 : 0xff486172);
            name.setTextColor(active ? Color.WHITE : 0xff152f42);
            if (active) mark.setImageResource(R.drawable.ic_mode_selected);
            else {
                GradientDrawable outline = new GradientDrawable();
                outline.setShape(GradientDrawable.OVAL);
                outline.setStroke(dp(2), 0xff829aaa);
                mark.setImageDrawable(outline);
            }
        }
    }
}
