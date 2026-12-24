package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChatReturnTest {
    private final ChatReturn back = new ChatReturn();

    @Test public void initialReturnIsImmediateAndOnlyFailedReturnsWait() {
        back.schedule("Telegram");
        assertEquals(ChatReturn.Step.RESUME, back.check("Telegram", 0));
        assertEquals(ChatReturn.Step.WAIT, back.check("Telegram", 10));
        assertEquals(ChatReturn.Step.RESUME, back.check("Telegram", 1500));
        back.clear();
        assertEquals(ChatReturn.Step.NONE, back.check("Telegram", 18000));
    }

    @Test public void followUpReturnsImmediatelyOnlyFromRequestedApp() {
        back.schedule("Telegram");
        assertEquals(ChatReturn.Step.NONE, back.check("Other", 0));
        assertEquals(ChatReturn.Step.RESUME, back.check("Telegram", 0));
        back.schedule("Gemini");
        assertEquals(ChatReturn.Step.NONE, back.check("Telegram", 55));
        assertEquals(ChatReturn.Step.RESUME, back.check("Gemini", 55));
    }
}
