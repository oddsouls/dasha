package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.oddsouls.dasha.ChargeExchange.Step.*;

public class ChargeExchangeTest {
    @Test public void composeAddsOnlyOneTrailingSpaceOnVivo() {
        String setup = "Dasha phone bridge. " + "Выход ".repeat(600);
        assertTrue(ChargeExchange.sameDraft(setup, setup));
        assertTrue(ChargeExchange.sameDraft(setup, setup + " "));
        assertFalse(ChargeExchange.sameDraft(setup, setup + "  "));
        assertFalse(ChargeExchange.sameDraft(setup, setup + " конец"));
        assertFalse(ChargeExchange.sameDraft(setup, " " + setup));
        assertFalse(ChargeExchange.sameDraft(setup, setup.substring(0, setup.length()-1)));
    }

    @Test public void vivoPlaceholderAndVoiceComposerShareBounds() {
        // The Ask ChatGPT hint is a sibling, Message is a child.
        int hintX = (245 + 726) / 2, hintY = (2350 + 2426) / 2;
        ChargeExchange.Editors<String> fields = new ChargeExchange.Editors<>();
        fields.add("search", ChargeExchange.coversHint(0, 100, 1216, 250, hintX, hintY));
        fields.add("message", ChargeExchange.coversHint(245, 2304, 726, 2472, hintX, hintY));
        assertEquals("message", fields.select(true));
        assertEquals("message", fields.select(false));
        fields.add("duplicate", true);
        assertNull(fields.select(true));
        assertTrue(ChargeExchange.messageLabel("Message"));
        assertTrue(ChargeExchange.messageLabel("Сообщение"));
        assertFalse(ChargeExchange.messageLabel("Search"));
    }

    @Test public void noGuessWhenSeveralEditorsLackHints() {
        ChargeExchange.Editors<String> fields = new ChargeExchange.Editors<>();
        fields.add("first", false);
        assertNull(fields.select(false));
        assertEquals("first", fields.select(true));
        fields.add("second", false);
        assertNull(fields.select(true));
    }

    @Test public void generationDelaysSendingAndDoesNotConsumeButtonTimeout() {
        ChargeExchange flow = new ChargeExchange();
        assertTrue(ChargeExchange.stopLabel("Stop"));
        assertTrue(ChargeExchange.stopLabel("Остановить генерацию"));
        assertFalse(ChargeExchange.stopLabel("End"));
        assertFalse(ChargeExchange.stopLabel("Turn microphone off"));
        assertFalse(ChargeExchange.sendLabel("Stop"));
        assertTrue(flow.waitForGeneration(0, true));
        assertTrue(flow.waitForGeneration(31000, true));
        assertTrue(flow.waitForGeneration(31200, false));
        assertFalse(flow.waitForGeneration(31500, false));
        assertEquals(WRITE, flow.next(5, 31500, false, false, true, "", "prompt", false));
        assertTrue(flow.waitForGeneration(32000, true));
        assertTrue(flow.waitForGeneration(55000, true));
        assertFalse(flow.waitForGeneration(55600, false));
        assertEquals(WAIT, flow.next(5, 55700, false, false, true, "prompt", "prompt", false));
        assertEquals(SEND, flow.next(5, 56000, false, false, true, "prompt", "prompt", true));
        assertEquals(WAIT, flow.next(5, 56100, false, false, true, "prompt", "prompt", true));
    }

    @Test public void reopensCollapsedComposerOnceForEachMessage() {
        ChargeExchange flow = new ChargeExchange();
        assertTrue(flow.openComposer(3, false, false));
        assertFalse(flow.openComposer(3, false, false));
        assertEquals(WRITE, flow.next(3, 0, false, false, true, "", "prompt", false));
        assertFalse(flow.openComposer(3, true, true));
        assertEquals(SEND, flow.next(3, 1, false, false, true, "prompt", "prompt", true));
        assertFalse(flow.openComposer(3, true, false));
        assertFalse(flow.openComposer(4, true, true));
        assertTrue(flow.openComposer(3, true, true));
        assertFalse(flow.openComposer(3, true, true));
    }

    @Test public void twoMessagesOnceInOneWindow() {
        ChargeExchange flow = new ChargeExchange();
        assertEquals(WAIT, flow.next(5, 0, false, false, false, "", "prompt", false));
        assertEquals(WRITE, flow.next(5, 1, false, false, true, "", "prompt", false));
        assertEquals(WAIT, flow.next(5, 2, false, false, true, "prompt", "prompt", false));
        assertEquals(SEND, flow.next(5, 3, false, false, true, "prompt", "prompt", true));
        assertEquals(WAIT, flow.next(5, 4, false, false, true, "prompt", "prompt", true));
        assertEquals(WAIT, flow.next(5, 5, true, false, true, "", "battery", true));
        assertEquals(WRITE, flow.next(5, 6, true, true, true, "", "battery", true));
        assertEquals(SEND, flow.next(5, 7, true, true, true, "battery", "battery", true));
        assertEquals(WAIT, flow.next(5, 8, true, true, true, "battery", "battery", true));
    }

    @Test public void rejectsDraftChangedWindowAndEditedMessage() {
        ChargeExchange flow = new ChargeExchange();
        assertEquals(DRAFT, flow.next(5, 0, false, false, true, "draft", "prompt", true));
        assertEquals(WRITE, flow.next(5, 1, false, false, true, null, "prompt", false));
        assertEquals(STOP, flow.next(6, 2, false, false, true, "prompt", "prompt", true));
        assertEquals(DRAFT, flow.next(5, 3, false, false, true, "edited", "prompt", true));
        assertEquals(WAIT, flow.next(5, 4, false, false, true, "prompt", "prompt", true));
    }

    @Test public void ambiguousButtonFallsBackWithoutRetry() {
        ChargeExchange flow = new ChargeExchange();
        assertEquals(WRITE, flow.next(1, 0, false, false, true, "", "request", false));
        assertEquals(MANUAL, flow.next(1, 10100, false, false, true, "request", "request", false));
        assertEquals(WAIT, flow.next(1, 10200, false, false, true, "request", "request", true));
        assertTrue(ChargeExchange.sendLabel("Send message"));
        assertTrue(ChargeExchange.sendLabel("Отправить"));
        assertFalse(ChargeExchange.sendLabel("Send feedback"));
        assertFalse(ChargeExchange.sendLabel("Start voice mode"));
        assertTrue(ChargeExchange.chatHint("Ask ChatGPT"));
        assertFalse(ChargeExchange.chatHint("Search chats"));
    }
}
