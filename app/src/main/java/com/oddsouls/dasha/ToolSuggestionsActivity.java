package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONException;

public final class ToolSuggestionsActivity extends Activity {
    private static final String STORE = "tool_suggestions";
    private static final String KEY = "entries";
    private static final int MAX_CHARS = 100_000;

    static boolean append(Context context, String text) {
        SharedPreferences store = context.getSharedPreferences(STORE, MODE_PRIVATE);
        try {
            JSONArray entries = new JSONArray(store.getString(KEY, "[]"));
            String proposal = text.trim();
            for (int i = 0; i < entries.length(); i++)
                if (proposal.equals(entries.optString(i))) return true;
            String updated = entries.put(proposal).toString();
            return updated.length() <= MAX_CHARS && store.edit().putString(KEY, updated).commit();
        } catch (JSONException unreadable) {
            return false;
        }
    }

    private String proposals() {
        SharedPreferences store = getSharedPreferences(STORE, MODE_PRIVATE);
        try {
            JSONArray entries = new JSONArray(store.getString(KEY, "[]"));
            StringBuilder list = new StringBuilder();
            for (int i = 0; i < entries.length(); i++) {
                if (i > 0) list.append("\n\n");
                list.append(entries.getString(i));
            }
            return list.toString();
        } catch (JSONException unreadable) {
            Toast.makeText(this, "Не удалось прочитать список предложений.", Toast.LENGTH_SHORT).show();
            return "";
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Panel panel = new Panel(this, "Предложения инструментов");
        String list = proposals();
        if (list.isEmpty()) {
            panel.text("Пока предложений нет.");
            return;
        }
        panel.button("Скопировать список", () -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText("Предложения инструментов Даши", list));
            Toast.makeText(this, "Список скопирован.", Toast.LENGTH_SHORT).show();
        });
        panel.text(list).setTextIsSelectable(true);
    }
}
