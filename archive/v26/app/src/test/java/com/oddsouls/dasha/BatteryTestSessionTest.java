package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.oddsouls.dasha.BatteryTestSession.Source.*;

public class BatteryTestSessionTest {
    private final BatteryTestSession session = new BatteryTestSession();

    @Test public void android17HidesSelfCaller() {
        assertEquals(SELF, session.classify(37, "", session.selfMarker(), 100));
        assertEquals(DENIED, session.classify(37, "", "wrong", 101));
        assertEquals(DENIED, session.classify(37, "", null, 102));
    }

    @Test public void externalTestDoesNotMistakeSelfForChatGPT() {
        session.open(100);
        assertEquals(SELF, session.classify(37, "", session.selfMarker(), 101));
        assertEquals(HIDDEN, session.classify(37, "", null, 102));
        assertEquals(DENIED, session.classify(37, "", "wrong", 103));
        assertEquals(DENIED, session.classify(37, "unknown.package", null, 104));
        session.close();
        assertEquals(DENIED, session.classify(37, "", null, 105));
    }

    @Test public void hiddenCallExpiresAfterThreeMinutes() {
        session.open(100);
        assertEquals(HIDDEN, session.classify(37, "", null, 180099));
        assertEquals(DENIED, session.classify(37, "", null, 180100));
    }

    @Test public void android16ChecksTheReportedIdentity() {
        session.open(100);
        assertEquals(SELF, session.classify(36, "com.oddsouls.dasha", null, 101));
        assertEquals(CHATGPT, session.classify(36, "com.openai.chatgpt", null, 101));
        assertEquals(SHELL, session.classify(36, "com.android.shell", null, 101));
        assertEquals(DENIED, session.classify(36, "", null, 101));
        assertEquals(DENIED, session.classify(36, "unknown.package", session.selfMarker(), 101));
    }
}
