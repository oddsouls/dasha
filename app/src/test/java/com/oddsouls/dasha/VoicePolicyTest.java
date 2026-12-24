package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class VoicePolicyTest {
    private final VoicePolicy policy = new VoicePolicy();
    private VoicePolicy.Step ready(long now) {
        return policy.decide(now, true, false, false, false, true, true);
    }

    @Test public void ongoingVoiceAndManualMuteArePreserved() {
        assertTrue(VoicePolicy.active("Turn microphone off"));
        assertTrue(VoicePolicy.muted("Включить микрофон"));
        assertTrue(VoicePolicy.start("Start a voice conversation"));
        assertFalse(VoicePolicy.start("Dictate"));
        assertFalse(VoicePolicy.start("End voice conversation"));
        assertEquals(VoicePolicy.Step.LISTENING, policy.decide(0,true,true,false,false,true,true));
        assertEquals(VoicePolicy.Step.MUTED, policy.decide(2000,true,true,true,false,true,true));
        assertEquals(VoicePolicy.Step.START, ready(4000));
        assertEquals(VoicePolicy.Step.WAIT, ready(4001));
    }

    @Test public void repeatedFailuresBackOffThenRetry() {
        assertEquals(VoicePolicy.Step.START, ready(0));
        assertEquals(VoicePolicy.Step.WAIT, ready(1999));
        assertEquals(VoicePolicy.Step.ASSIST, ready(2000));
        assertEquals(VoicePolicy.Step.START, ready(4000));
        assertEquals(VoicePolicy.Step.LINK, ready(9000));
        for (long t = 14000; t < 1800000; t += 12000) {
            assertNotEquals(VoicePolicy.Step.WAIT, ready(t));
            assertEquals(VoicePolicy.Step.WAIT, ready(t + 20));
        }
    }

    @Test public void lateButtonHasPriorityAndDictationIsNeverVoice() {
        assertFalse(VoicePolicy.start("Dictation"));
        assertEquals(VoicePolicy.Step.WAIT, policy.decide(0,true,false,false,false,false,true));
        assertEquals(VoicePolicy.Step.ASSIST, policy.decide(2000,true,false,false,false,false,true));
        assertEquals(VoicePolicy.Step.START, ready(2001));
        assertEquals(VoicePolicy.Step.LISTENING, policy.decide(2002,true,true,false,false,true,true));
    }

    @Test public void noActionsInOtherAppsOrBusyChat() {
        ready(0);
        assertEquals(VoicePolicy.Step.AWAY, policy.decide(5000,false,false,false,false,true,true));
        assertEquals(VoicePolicy.Step.WAIT, policy.decide(7000,true,false,false,true,true,true));
        assertEquals(VoicePolicy.Step.WAIT, policy.decide(8000,true,false,false,false,false,false));
        assertEquals(VoicePolicy.Step.WAIT, policy.decide(9000,true,false,false,false,false,true));
        assertEquals(VoicePolicy.Step.WAIT, policy.decide(10999,true,false,false,false,false,true));
        assertEquals(VoicePolicy.Step.LINK, policy.decide(11000,true,false,false,false,false,true));
    }

    @Test public void fileChipBlocksAutomaticChatMessages() {
        assertTrue(VoicePolicy.attachment("Remove 000-Dasha-Test-6703"));
        assertTrue(VoicePolicy.attachment("Remove"));
        assertTrue(VoicePolicy.attachment("Удалить файл"));
        assertFalse(VoicePolicy.attachment("Attachment"));
    }
}
