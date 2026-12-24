package com.oddsouls.dasha;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class TelegramUnreadTest {
    @Test public void preservesGroupAndSenderInUnreadPreview() {
        TelegramUnread entry = TelegramUnread.preview(
                "Group. Тестовый чат. Notifications muted. 3 new messages. Received today at 7:56 AM. Аня. Как дела?");
        assertNotNull(entry);
        assertEquals("Тестовый чат", entry.chat);
        assertEquals("Аня", entry.sender);
        assertEquals("Как дела?", entry.text);
        assertEquals(3, entry.count);
    }

    @Test public void readsRussianPreviewAndIgnoresReadRows() {
        TelegramUnread entry = TelegramUnread.preview("Группа. Команда. 2 новых сообщения. Получено сегодня в 13:15. Вера. Привет.");
        assertNotNull(entry);
        assertEquals("Команда", entry.chat);
        assertEquals("Вера", entry.sender);
        assertEquals("Привет.", entry.text);
        assertNull(TelegramUnread.preview("Олег. Получено сегодня в 13:15. Уже прочитано."));
        assertNull(TelegramUnread.preview("Работа 4 unread chats"));
    }

    @Test public void skipsOutgoingTextEvenWhenUnreadCounterIsPresent() {
        TelegramUnread entry = TelegramUnread.preview("Олег. 1 new message. Sent yesterday at 11:10 AM. My text.");
        assertNotNull(entry);
        assertTrue(entry.sender.isEmpty());
        assertTrue(entry.text.isEmpty());
    }

    @Test public void reportKeepsNewestNotificationsAndSkipsDuplicatedPreviews() {
        TelegramUnread old = new TelegramUnread("Тест", "Аня", "Вчера", 1, 1);
        TelegramUnread latest = new TelegramUnread("Тест", "Вера", "Сегодня\nДетали", 2, 1);
        TelegramUnread muted = new TelegramUnread("Мьют", "Саша", "Новость", 0, 3);
        String report = TelegramUnread.report(Arrays.asList(old, latest, latest), Arrays.asList(latest, muted), true);
        assertTrue(report.indexOf("Сегодня Детали") < report.indexOf("Вчера"));
        assertEquals(report.indexOf("Сегодня Детали"), report.lastIndexOf("Сегодня Детали"));
        assertTrue(report.contains("Отправитель «Саша»"));
        assertTrue(report.contains("Новых сообщений — 3"));
    }
}
