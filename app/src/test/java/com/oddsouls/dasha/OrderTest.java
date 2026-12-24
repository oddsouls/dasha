package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class OrderTest {
    @Test public void exactDraftAndChatName() {
        Order o = Order.parse("🟪abc|TG|Иван|Как дела?🟩","abc");
        assertNotNull(o);
        assertTrue(o.telegram);
        assertTrue(o.title("Иван"));
        assertFalse(o.title("Иван Петров"));
        assertTrue(o.listItem("Иван, 2 новых сообщения"));
        assertFalse(o.listItem("Иванов, 2 новых сообщения"));
        assertEquals("Как дела?", o.message);
        Order g = Order.parse("🟪abc|GEMINI|Погода?🟩","abc");
        assertFalse(g.telegram);
        assertEquals("Погода?",g.message);
    }

    @Test public void rejectsWrongSessionExtraOrIncompleteText() {
        assertNull(Order.parse("🟪def|TG|Имя|да🟩","abc"));
        assertNull(Order.parse("🟪abc|TG||да🟩","abc"));
        assertNull(Order.parse("🟪abc|TG|Иван| 🟩","abc"));
        assertNull(Order.parse("🟪abc|GEMINI|да","abc"));
        assertNull(Order.parse("🟪abc|GEMINI|да🟩\n🟪abc|GEMINI|нет🟩","abc"));
        assertNull(Order.parse("Ответ 🟪abc|TG|Иван|да🟩","abc"));
    }
}
