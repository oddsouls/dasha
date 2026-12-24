package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChargeSessionTest {
    @Test public void batteryIsSingleUseAndExpires() {
        ChargeSession session = new ChargeSession(0, ChargeSession.Kind.BATTERY, null);
        assertEquals(session.marker.prompt(), session.prompt);
        assertFalse(session.recognize(1, -1));
        assertFalse(session.recognize(2, 101));
        assertTrue(session.recognize(3, 0));
        assertFalse(session.recognize(4, 95));
        assertTrue(session.answer.contains(" 0 %"));
        session = new ChargeSession(10, ChargeSession.Kind.BATTERY, null);
        assertFalse(session.recognize(session.deadline, 100));
    }

    @Test public void instructionsAreSeparate() {
        ChargeSession order = new ChargeSession(0, ChargeSession.Kind.ORDER, null);
        assertTrue(order.prompt.contains(order.token));
        assertNull(Order.parse(order.prompt, order.token));
        assertFalse(order.recognize(10, 87));
        ChargeSession relay = new ChargeSession(0, ChargeSession.Kind.RELAY, "цитата");
        assertEquals("цитата", relay.prompt);
        assertFalse(relay.recognize(10, 87));
    }
}
