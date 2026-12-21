package com.oddsouls.dasha;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final String CHATGPT = "com.openai.chatgpt";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        // Do not hard-code ChatGPT's private AssistantActivity: its name is not stable.
        if (launch(new Intent(Intent.ACTION_ASSIST).setPackage(CHATGPT))) return;
        if (launch(new Intent(Intent.ACTION_VOICE_COMMAND).setPackage(CHATGPT))) return;
        // Experimental fallback: the website may redirect to the app or browser.
        if (launch(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://chatgpt.com/voice")))) return;
        Toast.makeText(this, "No supported voice entry point found",
                Toast.LENGTH_LONG).show();
        finish();
    }

    private boolean launch(Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            finish();
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
