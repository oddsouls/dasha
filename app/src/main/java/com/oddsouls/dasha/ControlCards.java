package com.oddsouls.dasha;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

/** Each mode card is one full-size touch and accessibility target. */
final class ControlCards {
    private final Activity host;
    private final LinearLayout root;
    private final Card dasha, user;
    private final float density;

    ControlCards(Activity host, Runnable chooseDasha, Runnable chooseUser, Runnable settings) {
        this.host = host;
        density = host.getResources().getDisplayMetrics().density;
        root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));
        root.setBackgroundColor(0xfff5f8fa);

        LinearLayout modes = new LinearLayout(host);
        boolean horizontal = host.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        modes.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.addView(modes, new LinearLayout.LayoutParams(-1, 0, 1));
        dasha = new Card("Даша", R.drawable.dasha_icon, 0xff00685f, 0xffe1f4ef, chooseDasha);
        user = new Card("Я", R.drawable.ic_person, 0xff224e79, 0xffe7eff9, chooseUser);
        LinearLayout.LayoutParams first = modeSlot(horizontal);
        if (horizontal) first.setMarginEnd(dp(12));
        else first.bottomMargin = dp(12);
        modes.addView(dasha.face, first);
        modes.addView(user.face, modeSlot(horizontal));

        Button preferences = new Button(host);
        preferences.setAllCaps(false);
        preferences.setText("Настройки");
        preferences.setTextSize(17);
        preferences.setTextColor(0xff183c54);
        preferences.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_settings, 0, 0, 0);
        preferences.setPadding(dp(18), 0, dp(18), 0);
        preferences.setBackground(surface(0xffe7edf2, 0x2400525e, 18));
        preferences.setOnClickListener(v -> settings.run());
        LinearLayout.LayoutParams footer = new LinearLayout.LayoutParams(-1, dp(54));
        footer.topMargin = dp(14);
        root.addView(preferences, footer);
        host.setContentView(root);
    }

    private static LinearLayout.LayoutParams modeSlot(boolean horizontal) {
        return new LinearLayout.LayoutParams(horizontal ? 0 : -1, horizontal ? -1 : 0, 1);
    }

    View view() { return root; }

    void select(boolean controls) {
        dasha.select(controls);
        user.select(!controls);
    }

    private int dp(int value) { return Math.round(value * density); }

    private RippleDrawable surface(int fill, int ripple, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        return new RippleDrawable(ColorStateList.valueOf(ripple), background, null);
    }

    private final class Card {
        private final FrameLayout face = new FrameLayout(host);
        private final TextView label = new TextView(host);
        private final ImageView mark = new ImageView(host);
        private final int activeColor, inactiveColor;

        Card(String name, int icon, int activeColor, int inactiveColor, Runnable click) {
            this.activeColor = activeColor;
            this.inactiveColor = inactiveColor;
            face.setFocusable(true);
            face.setOnClickListener(v -> click.run());
            face.setContentDescription(name);
            face.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View view,
                        android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(view, info);
                    info.setClassName(RadioButton.class.getName());
                    info.setCheckable(true);
                    info.setChecked(view.isSelected());
                }
            });

            LinearLayout content = new LinearLayout(host);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setGravity(Gravity.CENTER);
            content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            face.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

            ImageView portrait = new ImageView(host);
            portrait.setImageResource(icon);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(Color.WHITE);
            portrait.setBackground(circle);
            portrait.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            portrait.setClipToOutline(true);
            content.addView(portrait, dp(72), dp(72));

            label.setText(name);
            label.setTextSize(44);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nameSlot = new LinearLayout.LayoutParams(-1, -2);
            nameSlot.topMargin = dp(6);
            content.addView(label, nameSlot);

            mark.setImageResource(R.drawable.ic_mode_selected);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams checkSlot = new FrameLayout.LayoutParams(dp(26), dp(26),
                    Gravity.TOP | Gravity.END);
            checkSlot.topMargin = dp(16);
            checkSlot.setMarginEnd(dp(16));
            face.addView(mark, checkSlot);
        }

        void select(boolean active) {
            if (face.getBackground() != null && active == face.isSelected()) return;
            face.setSelected(active);
            face.setBackground(surface(active ? activeColor : inactiveColor,
                    active ? 0x40ffffff : 0x2400525e, 28));
            label.setTextColor(active ? Color.WHITE : 0xff172f44);
            mark.setVisibility(active ? View.VISIBLE : View.GONE);
        }
    }
}
