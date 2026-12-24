package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChatReturnTest {
    private final ChatReturn back = new ChatReturn();

    @Test public void everySensorEntryRequiresVoiceEvenInTheSameChat() {
        PocketState sensors = new PocketState();
        VoicePolicy policy = new VoicePolicy();
        sensors.sample(false, 1, 100, 0);
        for (long t = 0; t <= 4000; t += 2000) {
            sensors.sample(true, 0, 5, t);
            assertEquals(ChatReturn.Step.NONE, back.check(sensors.update(t + 699), false, false, false, t + 699));
            assertEquals(ChatReturn.Step.RESUME, back.check(sensors.update(t + 700), false, false, false, t + 700));
            assertEquals(VoicePolicy.Step.START, policy.decide(t + 750, true, false, false, false, true, true));
            assertEquals(VoicePolicy.Step.LISTENING, policy.decide(t + 800, true, true, false, false, true, true));
            assertEquals(ChatReturn.Step.NONE, back.check(sensors.update(t + 800), false, true, true, t + 800));
            sensors.sample(true, 5, 5, t + 1000);
            assertEquals(ChatReturn.Step.NONE, back.check(sensors.update(t + 1350), false, false, false, t + 1350));
        }
    }

    @Test public void manualNeverSwitchesAndCancelsRetry() {
        assertEquals(ChatReturn.Step.NONE, back.check(false, false, false, false, 0));
        assertEquals(ChatReturn.Step.RESUME, back.check(true, false, false, false, 100));
        assertEquals(ChatReturn.Step.NONE, back.check(false, false, false, false, 110));
        assertEquals(ChatReturn.Step.NONE, back.check(false, false, false, false, 30000));
        assertEquals(ChatReturn.Step.RESUME, back.check(true, false, false, false, 30001));
    }

    @Test public void doesNotInterruptTelegramAndChatSplashDoesNotCountAsVoice() {
        assertEquals(ChatReturn.Step.NONE, back.check(true, true, false, false, 0));
        assertEquals(ChatReturn.Step.RESUME, back.check(true, false, false, false, 1));
        assertEquals(ChatReturn.Step.NONE, back.check(true, false, true, false, 50));
        assertEquals(ChatReturn.Step.WAIT, back.check(true, false, false, false, 100));
        assertEquals(ChatReturn.Step.LINK, back.check(true, false, false, false, 1501));
        assertEquals(ChatReturn.Step.ASSIST, back.check(true, false, false, false, 4501));
        for (int i = 1; i < 100; i++)
            assertNotEquals(ChatReturn.Step.WAIT, back.check(true, false, false, false, 4501 + 12000L*i));
        assertEquals(ChatReturn.Step.NONE, back.check(true, false, true, true, 1200000));
        assertEquals(ChatReturn.Step.RESUME, back.check(true, false, false, false, 1200001));
    }
}
