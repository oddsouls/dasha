package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplyTrackerTest {
    @Test public void onlyIncomingTelegram() {
        assertEquals("Да", ReplyTracker.telegram("Да\nПолучено сегодня в 13:15"));
        assertEquals("OK", ReplyTracker.telegram("OK, Received December 2 at 3:02 PM"));
        assertEquals("", ReplyTracker.telegram("OK, Sent December 2 at 3:02 PM"));
        assertEquals("", ReplyTracker.telegram("Сегодня в 13:00"));
    }

    @Test public void requiresStableNewText() {
        ReplyTracker tracker = new ReplyTracker("старое","запрос");
        assertNull(tracker.observe("старое",false,0));
        assertNull(tracker.observe("запрос",false,3000));
        assertNull(tracker.observe("от",true,6000));
        assertNull(tracker.observe("ответ",false,9000));
        assertNull(tracker.observe("ответ",true,11000));
        assertNull(tracker.observe("новый ответ",false,12000));
        assertNull(tracker.observe("новый ответ",false,13999));
        assertEquals("новый ответ",tracker.observe("новый ответ",false,14000));
    }

    @Test public void identifiesGemini() {
        assertTrue(ReplyTracker.geminiLabel("Ask Gemini"));
        assertTrue(ReplyTracker.geminiLabel("Спросите Gemini"));
        assertFalse(ReplyTracker.geminiLabel("Google Search"));
        assertTrue(ReplyTracker.geminiResponse("pkg:id/response_text", ""));
        assertFalse(ReplyTracker.geminiResponse("pkg:id/query", ""));
    }
}
