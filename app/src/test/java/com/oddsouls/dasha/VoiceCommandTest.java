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
        assertTrue(VoiceCommand.instructions("DASHA", ID).contains("DASHA POWER"));
        assertEquals(VoiceCommand.LIST, read("TOOLS").method);
        assertEquals("Местное время 08:14.", read("TIME").localTime(
                java.time.ZonedDateTime.parse("2026-12-24T08:14:00+04:00")));
        assertEquals("Результат Даши. 08:14", read("TIME").reply("08:14", true));
        assertTrue(read("TIME").reply("Ошибка", false).startsWith("Ошибка Даши."));
        assertTrue(read("TOOLS").reply("",true).contains("TYPEIN"));
        assertEquals(ID, VoiceText.setupId(VoiceCommand.instructions("DASHA", ID)));
        assertNull(VoiceCommand.read(VoiceCommand.instructions("DASHA", ID), ID));
    }

    @Test public void onlyConfiguredWordIsAccepted() {
        assertTrue(VoiceText.validWord("Тишина"));
        assertTrue(VoiceText.validWord("Dasha"));
        assertFalse(VoiceText.validWord("two words"));
        assertFalse(VoiceText.validWord(""));
        assertFalse(VoiceText.validWord("Word\nOPEN"));
        assertTrue(VoiceCommand.instructions("Тихо", ID).contains("Every line starting with Тихо"));
        assertEquals(VoiceCommand.Tool.TIME, VoiceText.read("Тихо", "ТИХО TIME", ID).tool);
        assertNull(VoiceText.read("Тихо", "DASHA TIME", ID));
        assertNull(VoiceText.read("Тихо", "Тихонько TIME", ID));
        assertNull(VoiceText.read("Тихо", "Вот Тихо TIME", ID));
        assertNull(VoiceText.read("Тихо", "Тихо TIME\nSAVE текст", ID));
        assertNull(VoiceText.read("Тихо", "Тихо SAVE текст", ID));
        assertNull(VoiceText.read("Тихо", "Тихо OPEN Telegram D00000000", ID));
        assertEquals("Telegram", VoiceText.read("Тихо", "Тихо OPEN Telegram D"+ID, ID).app);
        assertTrue(VoiceCommand.Tool.SCREENSHOT.switchesApp());
        assertTrue(VoiceCommand.Tool.SAVED.switchesApp());
        assertFalse(VoiceCommand.Tool.TIME.switchesApp());
    }

    @Test public void repeatedReadingsNeedANewUserTurn() {
        VoiceText.Scan scan = new VoiceText.Scan("DASHA", ID);
        scan.observe("DASHA BATTERY", 6, 680, 3);
        assertNull(scan.request(0));
        scan.observe("Заряд?", 64, 466, 2);
        assertEquals(VoiceCommand.Tool.BATTERY, scan.request(0).tool);
        long old = scan.question();
        assertNull(scan.request(old));
        scan.observe("Результат Даши. 40 %. " + VoiceText.LABEL + ID, 25, 800, 4);
        assertNull(scan.request(old));
        scan.observe("Заряд?", 64, 900, 2);
        assertNull(scan.request(old));
        scan.observe("DASHA BATTERY", 6, 1050, 5);
        assertEquals(VoiceCommand.Tool.BATTERY, scan.request(old).tool);
        scan.observe("DASHA OPEN Telegram D"+ID, 30, 1200, 6);
        assertNull(scan.request(old));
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
        assertFalse(VoiceCommand.unreadableRequest(VoiceCommand.instructions("DASHA", ID), ID));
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
}
