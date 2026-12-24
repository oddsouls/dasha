package com.oddsouls.dasha;

import android.app.Activity;
import android.graphics.Color;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class Panel extends LinearLayout {
    Panel(Activity host, String title) { this(host, title, null); }

    Panel(Activity host, String title, String version) {
        super(host);
        ScrollView scroll = new ScrollView(host);
        scroll.setFitsSystemWindows(true);
        setOrientation(VERTICAL);
        int p = Math.round(18 * getResources().getDisplayMetrics().density);
        setPadding(p, p, p, p);
        scroll.addView(this);
        host.setContentView(scroll);
        if (version == null) {
            text(title).setTextSize(24);
            return;
        }
        LinearLayout row = new LinearLayout(host);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, p / 3, 0, p * 2 / 3);
        TextView heading = new TextView(host);
        heading.setText(title);
        heading.setTextColor(Color.rgb(26, 47, 67));
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heading.setMaxLines(1);
        heading.setAutoSizeTextTypeUniformWithConfiguration(12, 24, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        heading.setPadding(0, 0, p / 3, 0);
        row.addView(heading, new LinearLayout.LayoutParams(0, p * 2, 1f));
        TextView badge = new TextView(host);
        badge.setText(version);
        badge.setTextSize(13);
        badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        badge.setTextColor(0xff00685f);
        badge.setPadding(p / 2, p / 4, p / 2, p / 4);
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setColor(0xffd8f4ee);
        pill.setCornerRadius(p);
        badge.setBackground(pill);
        row.addView(badge);
        addView(row);
    }

    TextView text(String value) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(16);
        view.setTextColor(Color.rgb(26, 47, 67));
        view.setPadding(0, 14, 0, 16);
        addView(view);
        return view;
    }

    Button button(String label, Runnable action) {
        Button view = new Button(getContext());
        view.setText(label);
        view.setAllCaps(false);
        view.setOnClickListener(v -> action.run());
        addView(view);
        return view;
    }
}
