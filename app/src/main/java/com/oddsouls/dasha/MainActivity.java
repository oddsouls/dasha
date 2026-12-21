package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final String CHATGPT = "com.openai.chatgpt";
    private static final Uri VOICE_URI = Uri.parse("https://chatgpt.com/voice");

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, VOICE_URI).setPackage(CHATGPT));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            // Compatibility fallback for versions exposing the assistant activity.
            try {
                startActivity(new Intent(Intent.ACTION_ASSIST).setClassName(
                    CHATGPT, "com.openai.voice.assistant.AssistantActivity"));
            } catch (ActivityNotFoundException | SecurityException unsupported) {
                Toast.makeText(this, "Не удалось запустить голосовой режим ChatGPT",
                    Toast.LENGTH_LONG).show();
            }
        } finally {
            finish();
        }
    }
}
