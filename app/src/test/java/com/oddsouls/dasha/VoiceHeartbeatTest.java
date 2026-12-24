package com.oddsouls.dasha;

import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.oddsouls.dasha.VoiceHeartbeat.Step.*;

public class VoiceHeartbeatTest {
    private final VoiceHeartbeat monitor = new VoiceHeartbeat();
    private final VoiceHeartbeat.Transcript scan = new VoiceHeartbeat.Transcript(Collections.singleton(7));

    @Test public void acceptsAnAlternativeReplyButIgnoresProgressDots() {
        scan.observe(VoiceHeartbeat.QUESTION, 32, 300, 9);
        scan.observe("…", 7, 400, 10);
        assertFalse(scan.answered());
        scan.observe("Я тебя слышу", 7, 405, 11);
        assertTrue(scan.answered());
    }

    private void send() {
        assertEquals(NONE, monitor.check(4, 0, false, scan));
        assertEquals(NONE, monitor.check(4, 59999, false, scan));
        assertEquals(SEND, monitor.check(4, 60000, false, scan));
        assertEquals(WAIT, monitor.check(4, 60001, true, scan));
        monitor.submitted(monitor.token(), 61000, true);
    }

    @Test public void acceptsOnlyANewAnswerBelowTheProbe() {
        send();
        scan.observe(VoiceHeartbeat.QUESTION, 32, 50, 7);
        scan.observe("Здесь", 7, 100, 8);
        assertFalse(scan.answered());
        scan.observe(VoiceHeartbeat.QUESTION, 32, 300, 9);
        scan.observe("Здесь", 37, 220, 10);
        assertFalse(scan.answered());
        scan.observe("Здесь.", 7, 450, 11);
        assertTrue(scan.answered());
        assertEquals(NONE, monitor.check(4, 61500, false, scan));
        assertEquals(NONE, monitor.check(4, 119999, false, scan));
        assertEquals(SEND, monitor.check(4, 120000, false, scan));
    }

    @Test public void timeoutStartsAfterSubmissionAndDefersWhileBusy() {
        send();
        assertEquals(WAIT, monitor.check(4, 80999, false, scan));
        assertEquals(WAIT, monitor.check(4, 81000, true, scan));
        assertEquals(RESTART, monitor.check(4, 82000, false, scan));
        assertEquals(NONE, monitor.check(4, 82001, false, scan));
        assertEquals(NONE, monitor.check(4, 141999, false, scan));
    }

    @Test public void aNewUserTurnCancelsRecovery() {
        send();
        scan.observe(VoiceHeartbeat.QUESTION, 32, 340, 9);
        scan.observe("Который час?", 35, 560, 11);
        assertEquals(NONE, monitor.check(4, 81000, false, scan));
        assertFalse(monitor.waiting());
        assertEquals(NONE, monitor.check(4, 82000, false, scan));
    }

    @Test public void disabledWindowChangedAndFailedSendsCannotRestartVoice() {
        send();
        assertEquals(NONE, monitor.check(5, 93000, false, scan));
        assertEquals(NONE, monitor.check(5, 153000, true, scan));
        assertEquals(SEND, monitor.check(5, 153250, false, scan));
        long token = monitor.token();
        monitor.reset();
        monitor.submitted(token, 153400, true);
        assertFalse(monitor.waiting());
        assertEquals(NONE, monitor.check(5, 170000, false, scan));
        assertEquals(SEND, monitor.check(5, 230000, false, scan));
        monitor.submitted(monitor.token(), 230005, false);
        assertEquals(NONE, monitor.check(5, 252000, false, scan));
    }
}
