package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class VoiceControlTest {
    private final VoiceControl control = new VoiceControl();

    @Test public void openingDashaAgainRestartsSetupInAnyDisplayMode() {
        control.delegate();
        assertTrue(control.beginSession(false));
        control.delegate();
        assertTrue(control.beginSession(false));
        control.takeBack();
        control.delegate();
        assertTrue(control.beginSession(false));

        control.setPocket(true);
        assertTrue(control.beginSession(true));
        control.delegate();
        assertTrue(control.pocket());
        assertFalse(control.delegated());
        assertTrue(control.beginSession(true));
    }

    @Test public void manualReadsOnlyAnAlreadyVisibleVoiceSession() {
        assertEquals(VoiceControl.Check.READ, VoiceControl.check(false, true, true));
        assertEquals(VoiceControl.Check.IDLE, VoiceControl.check(false, true, false));
        assertEquals(VoiceControl.Check.IDLE, VoiceControl.check(false, false, false));
        assertEquals(VoiceControl.Check.IDLE, VoiceControl.check(false, false, true));
        assertEquals(VoiceControl.Check.READ, VoiceControl.check(true, true, true));
        assertEquals(VoiceControl.Check.RECOVER, VoiceControl.check(true, true, false));
        assertEquals(VoiceControl.Check.RECOVER, VoiceControl.check(true, false, false));
    }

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
