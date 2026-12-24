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
        assertTrue(VoiceCommand.instructions(ID).contains("POWER D" + ID));
        assertTrue(read("TOOLS").reply("",true).contains("POWER"));
        assertEquals(VoiceCommand.LIST, read("TOOLS").method);
        assertTrue(read("TIME").reply("08:14", true).contains("OK D" + ID));
        assertTrue(read("TIME").reply("Ошибка", false).contains("ERROR D" + ID));
        assertTrue(read("TOOLS").reply("",true).contains("TYPEIN"));
        assertTrue(VoiceCommand.instructions(ID).contains("TIME D" + ID));
        assertNull(VoiceCommand.read(VoiceCommand.instructions(ID), ID));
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
        assertFalse(VoiceCommand.unreadableRequest(VoiceCommand.instructions(ID), ID));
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
