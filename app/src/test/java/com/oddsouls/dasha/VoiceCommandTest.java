package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class VoiceCommandTest {
    private static final String ID = "f593c99a";
    private VoiceCommand read(String body) { return VoiceCommand.read(body + " D" + ID, ID); }

    @Test public void acceptsShortRequestsAndNaturalPreambleForReadOnlyTools() {
        assertEquals(VoiceCommand.Tool.TIME, read("Сейчас посмотрю.\n\nTIME").tool);
        assertEquals(VoiceCommand.Tool.BATTERY, read("battery").tool);
        assertEquals(VoiceCommand.Tool.APPS, read("APPS").tool);
        assertEquals(VoiceCommand.Tool.POWER, read("power").tool);
        assertEquals(VoiceCommand.Tool.POWER, read("Сейчас посмотрю.\nPOWER").tool);
        assertNotNull(read("POWER 30").error);
        assertEquals(VoiceCommand.Tool.POWER, VoiceCommand.Tool.find("android.get_power_consumption"));
        assertFalse(VoiceCommand.instructions().contains("DASHA POWER"));
        assertEquals(VoiceCommand.LIST, read("TOOLS").method);
        assertEquals("Местное время 08:14.", read("TIME").localTime(
                java.time.ZonedDateTime.parse("2026-12-24T08:14:00+04:00")));
        assertEquals("Результат Даши. 08:14", read("TIME").reply("08:14", true));
        assertTrue(read("TIME").reply("Ошибка", false).startsWith("Ошибка Даши."));
        assertTrue(read("TOOLS").reply("",true).contains("ввод текста"));
        assertFalse(VoiceCommand.instructions().contains(ID));
        assertNull(VoiceCommand.read(VoiceCommand.instructions(), ID));
    }

    private VoiceCommand spoken(String s) { return VoiceText.read("Даша", s, ID); }

    @Test public void userTranscriptRequiresNoServiceLine() {
        assertEquals(VoiceCommand.Tool.TIME, spoken("Который час на телефоне?").tool);
        assertEquals(VoiceCommand.Tool.TIME, spoken("Даша, сколько сейчас времени?").tool);
        assertEquals(VoiceCommand.Tool.BATTERY, spoken("Какой сейчас заряд телефона?").tool);
        assertEquals(VoiceCommand.Tool.POWER, spoken("Какая средняя мощность телефона за 15 секунд?").tool);
        assertEquals(VoiceCommand.Tool.APPS, spoken("Покажи список приложений").tool);
        assertEquals("Telegram", spoken("Открой Телеграмм.").app);
        assertEquals("Gemini", spoken("Сделай снимок экрана Джемини").app);
        assertEquals(VoiceCommand.Tool.SCREENSHOT, spoken("Сделай скриншот").tool);
        assertEquals("Привет", spoken("Введи в Телеграм: Привет").text);
        assertEquals("Тест Даши 40", spoken("Через Дашу отправь в Избранное Telegram ровно этот текст: Тест Даши 40").text);
        assertEquals("Тест", spoken("Отправь в Избранное: Тест").text);
        assertEquals(VoiceCommand.Tool.GEMINI, spoken("Спроси у Gemini: Сколько будет два плюс два?").tool);
        assertEquals("новое действие", spoken("Предложи инструмент: новое действие").text);
        assertNull(spoken("DASHA TIME"));
        assertNull(spoken("Отправь Анне сообщение"));
        assertNull(spoken("Не отправляй в Избранное Telegram: текст"));
        assertNull(spoken("Он сказал: открой Telegram"));
        assertNull(spoken("Отправь в Избранное: привет\nЧто дальше"));
    }

    @Test public void assistantRepliesAndOldUserTurnsAreIgnored() {
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe("Открой Telegram", 6, 680, 3);
        assertNull(scan.request("Даша", ID, 0, false));
        scan.observe("Заряд?", 64, 466, 2);
        assertEquals(VoiceCommand.Tool.BATTERY, scan.request("Даша", ID, 0, false).tool);
        long old = scan.question();
        assertNull(scan.request("Даша", ID, old, false));
        scan.observe("Результат Даши. 40 %.", 25, 800, 4);
        assertNull(scan.request("Даша", ID, old, false));
        scan.observe("Спроси у Gemini: Привет", 25, 900, 5);
        assertEquals(VoiceCommand.Tool.GEMINI, scan.request("Даша", ID, old, false).tool);
        VoiceText.Scan stale = new VoiceText.Scan();
        stale.observe("Отправь в Избранное: проба", 30, 1200, 6);
        assertNull(stale.request("Даша", ID, 0, false));
    }

    @Test public void keepsEvidenceOfSetupWhenItHasScrolledAway() {
        assertTrue(VoiceText.Scan.userPosition(30, 89, false));
        assertTrue(VoiceText.Scan.userPosition(62, 89, false));
        assertFalse(VoiceText.Scan.userPosition(6, 94, true));
        assertFalse(VoiceText.Scan.userPosition(19, 62, false));
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe("Открой Telegram", 30, 483, 23);
        assertNull(scan.request("Даша", ID, 0, false));
        assertEquals(VoiceCommand.Tool.OPEN, scan.request("Даша", ID, 0, true).tool);
        assertNull(scan.request("Даша", ID, scan.question(), true));
    }

    @Test public void preservePayloadAndOptionalTarget() {
        assertEquals("Telegram", read("OPEN Telegram").app);
        assertNull(read("SHOT").app);
        assertEquals("Some App", read("SHOT Some App").app);
        assertEquals("Встреча в 15:00",read("TYPE Встреча в 15:00").text);
        VoiceCommand type = read("TYPEIN Some App | Привет, \"Андрей\"! | +1");
        assertEquals("Some App", type.app);
        assertEquals("Привет, \"Андрей\"! | +1", type.text);
        assertEquals(VoiceCommand.Tool.SUGGEST, read("SUGGEST New tool").tool);
        assertEquals("Привет  ещё раз!", read("SAVE Привет  ещё раз!").text);
    }

    @Test public void recognizesTruncatedLegacyRequestWithoutExecutingIt() {
        String broken = "{\"jsonrpc\":\"2.0\",\"id\":\"f593c99a\",\"method\":\"tools/call\",\"params\":{\"name\":\"android.get";
        assertTrue(VoiceCommand.unreadableRequest(broken, ID));
        assertFalse(VoiceCommand.unreadableRequest(broken, "aaaaaaaa"));
        assertFalse(VoiceCommand.unreadableRequest(VoiceCommand.instructions(), ID));
    }

    @Test public void incompleteOrStaleCommandsCannotRun() {
        for (String action : new String[]{"TIME","BATTERY","POWER","OPEN Telegram","SHOT","SAVE Привет","TYPE Что-то"}) {
            String cmd = action + " D" + ID;
            for (int n = 0; n < cmd.length(); n++)
                assertNull(VoiceCommand.read(cmd.substring(0,n), ID));
            assertNull(VoiceCommand.read(cmd, "aaaaaaaa"));
        }
        assertNull(read("Сейчас сделаю.\nSAVE Секрет"));
        assertNull(read("TIME D" + ID + "\nBATTERY"));
        assertNull(read("SHELL command"));
        assertNotNull(read("TYPEIN Telegram").error);
        assertNotNull(read("SAVE").error);
        assertNotNull(read("OPEN").error);
        assertNotNull(read("TIME junk").error);
    }

    @Test public void exactTelegramDestinationAndPayload() {
        VoiceCommand c = spoken("Отправь в чат Семья текст Скоро буду");
        assertEquals(VoiceCommand.Tool.CHAT_SEND, c.tool);
        assertEquals("Семья", c.app);
        assertEquals("Скоро буду", c.text);
        c = spoken("Отправь в Telegram в чат «Тест семьи»: Привет, как дела?");
        assertEquals("Тест семьи", c.app);
        assertEquals("Привет, как дела?", c.text);
        assertEquals("Семья", spoken("Прочитай последнее сообщение в чате Семья в Телеграмме.").app);
        assertEquals(VoiceCommand.Tool.CHAT_READ, spoken("Прочитай последнее сообщение из чата Семья.").tool);
        assertEquals(VoiceCommand.Tool.GEMINI_REPLY, spoken("Прочитай последний ответ Gemini").tool);
        assertNull(spoken("Не отправь в чат Семья текст Стоп"));
        assertNull(spoken("Отправь в чат Семья"));
        assertFalse(Order.searchTitle("Семья","Семья друзей"));
        assertTrue(Order.searchTitle("Семья","Семья, 3 участника"));
        assertTrue(Order.otherResults("Global search"));
        assertTrue(Order.otherResults("Сообщения"));
    }
}
