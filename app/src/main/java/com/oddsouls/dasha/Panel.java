package com.oddsouls.dasha;

import android.app.Activity;
import android.graphics.Color;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class Panel extends LinearLayout {
    Panel(Activity host, String title) {
        super(host);
        ScrollView scroll = new ScrollView(host);
        scroll.setFitsSystemWindows(true);
        setOrientation(VERTICAL);
        int p = Math.round(18 * getResources().getDisplayMetrics().density);
        setPadding(p, p, p, p);
        scroll.addView(this);
        host.setContentView(scroll);
        text(title).setTextSize(24);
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
