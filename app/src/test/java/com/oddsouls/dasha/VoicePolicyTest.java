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

    @Test public void emptyVivoTranscriptRecoversInPlaceWithoutRepeatedTaps() {
        for (boolean auto : new boolean[] {false, true}) {
            VoicePolicy.Transcript t = new VoicePolicy.Transcript();
            assertFalse(t.toggle(1, 0, auto, false, false, false, false, true));
            assertFalse(t.toggle(1, 500, auto, false, true, false, false, true));
            assertTrue(t.toggle(1, 1000, auto, false, true, false, false, true));
            t.clicked(false, 1000);
            assertFalse(t.toggle(1, 1100, auto, false, true, false, false, true));
            assertTrue(t.toggle(1, 1250, auto, false, true, false, true, false));
            t.clicked(true, 1250);
            assertFalse(t.toggle(1, 1400, auto, false, true, false, true, false));
            assertFalse(t.toggle(1, 1550, auto, false, true, true, false, true));
            assertFalse(t.toggle(1, 9500, auto, false, true, true, false, true));
        }
    }

    @Test public void respectManualFocusAndNeverToggleOverDraftOrVisibleHistory() {
        VoicePolicy.Transcript t = new VoicePolicy.Transcript();
        assertFalse(t.toggle(1, 500, false, false, true, false, true, false));
        assertFalse(t.toggle(1, 600, true, true, true, false, true, false));
        assertTrue(t.toggle(1, 700, true, false, true, false, true, false));
        assertFalse(t.toggle(1, 800, true, false, true, false, false, true));
        assertFalse(t.toggle(1, 1300, true, true, true, false, false, true));
        assertFalse(t.toggle(1, 1900, true, false, true, true, false, true));
        assertFalse(t.toggle(1, 2400, true, false, true, false, false, true));
        assertFalse(t.toggle(2, 3000, true, false, true, false, false, true));
        t.clicked(false, 3000);
        assertFalse(t.toggle(3, 3400, false, false, true, false, true, false));
    }

    @Test public void fileChipBlocksAutomaticChatMessages() {
        assertTrue(VoicePolicy.attachment("Remove 000-Dasha-Test-6703"));
        assertTrue(VoicePolicy.attachment("Remove"));
        assertTrue(VoicePolicy.attachment("Удалить файл"));
        assertFalse(VoicePolicy.attachment("Attachment"));
    }

    @Test public void exitSelectsTheVoiceEndLabel() {
        assertTrue(VoicePolicy.end("End"));
        assertTrue(VoicePolicy.end("Завершить голосовой разговор"));
        assertFalse(VoicePolicy.end("Stop generating"));
        assertFalse(VoicePolicy.end("Start a voice conversation"));
        assertFalse(VoicePolicy.end("Turn microphone off"));
    }
}
