package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class VoiceControlTest {
    private final VoiceControl control = new VoiceControl();

    @Test public void buttonDelegatesImmediatelyWithoutTouchingDisplay() {
        assertFalse(control.enabled(true));
        control.delegate();
        assertFalse(control.pocket());
        assertTrue(control.enabled(false));
        assertTrue(control.beginSession(false));
        assertFalse(control.beginSession(false));
        control.takeBack();
        assertFalse(control.enabled(false));
        assertFalse(control.beginSession(false));
    }

    @Test public void pocketTakesOverAndAlwaysReturnsControlToUser() {
        control.delegate();
        assertTrue(control.beginSession(false));
        for (int i = 0; i < 3; i++) {
            control.setPocket(true);
            assertFalse(control.delegated());
            assertFalse(control.enabled(false));
            assertFalse(control.beginSession(false));
            assertTrue(control.beginSession(true));
            control.setPocket(true);
            assertFalse(control.beginSession(true));
            control.setPocket(false);
            assertFalse(control.enabled(true));
            assertFalse(control.enabled(false));
            assertFalse(control.beginSession(false));
        }
    }

    @Test public void reconnectRefreshesOnlyActiveSessions() {
        control.disconnected();
        assertFalse(control.beginSession(true));
        control.setPocket(true);
        assertTrue(control.beginSession(true));
        control.disconnected();
        assertTrue(control.beginSession(true));
        assertFalse(control.beginSession(true));
        control.setPocket(false);
        control.delegate();
        control.disconnected();
        control.takeBack();
        assertFalse(control.beginSession(false));
    }
}
