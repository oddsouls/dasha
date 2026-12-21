package com.oddsouls.dasha;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            Intent intent = new Intent();
            intent.setClassName(
                "com.openai.chatgpt",
                "com.openai.voice.assistant.AssistantActivity"
            );
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Voice launch failed: " + e.getMessage(),
                Toast.LENGTH_LONG).show();
        } finally {
            finish();
        }
    }
}
