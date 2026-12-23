package com.oddsouls.dasha;

import java.io.BufferedReader;
import java.io.StringReader;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServiceStatusTest {
    private static final String VOICE = "  * ServiceRecord{abc u0 com.openai.chatgpt/com.openai.voice.VoiceModeForegroundService}\n";
    private static final String ACTIVE = "    isForeground=true foregroundId=80\n";

    private boolean voice(String dump) throws Exception {
        return ServiceStatus.foreground(new BufferedReader(new StringReader(dump)), "com.openai.chatgpt", "Voice");
    }

    @Test public void activeVoice() throws Exception {
        assertTrue(voice(VOICE + ACTIVE));
    }

    @Test public void otherServiceCannotConfirmVoice() throws Exception {
        assertFalse(voice(VOICE + "    isForeground=false\n  * ServiceRecord{abc u0 com.openai.chatgpt/.Upload}\n" + ACTIVE));
        assertFalse(voice(VOICE.replace("com.openai.chatgpt", "other.com.openai.chatgpt") + ACTIVE));
    }

    @Test public void missingStatus() throws Exception {
        assertFalse(voice(""));
        assertFalse(voice(VOICE + "   notification=Notification(isForeground=true)\n"));
    }

    @Test public void activeServer() throws Exception {
        String pkg = "com.danielealbano.androidremotecontrolmcp";
        String dump = "  * ServiceRecord{abc u0 " + pkg + "/.services.mcp.McpServerService}\n" + ACTIVE;
        assertTrue(ServiceStatus.foreground(new BufferedReader(new StringReader(dump)), pkg, "McpServerService"));
    }
}
