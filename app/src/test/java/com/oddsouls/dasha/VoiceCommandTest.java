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
        assertTrue(VoiceCommand.instructions(ID).contains("green for average power"));
        assertEquals(VoiceCommand.LIST, read("TOOLS").method);
        assertEquals("Местное время 08:14.", read("TIME").localTime(
                java.time.ZonedDateTime.parse("2026-12-24T08:14:00+04:00")));
        assertEquals("Результат Даши. 08:14", read("TIME").reply("08:14", true));
        assertTrue(read("TIME").reply("Ошибка", false).startsWith("Ошибка Даши."));
        assertTrue(read("TOOLS").reply("",true).contains("TYPEIN"));
        assertFalse(VoiceCommand.instructions(ID).contains(ID));
        assertNull(VoiceCommand.read(VoiceCommand.instructions(ID), ID));
    }

    @Test public void silentReadingsRequireBothEdgesAndExactKey() {
        for (String id : new String[]{ID, "00000000", "ffffffff", "11111111", "abcdef90"}) {
            String key = VoiceSignal.key(id);
            VoiceSignal reader = new VoiceSignal(id);
            assertEquals(id, VoiceSignal.setupId(VoiceCommand.instructions(id)));
            assertNull(reader.read(VoiceCommand.instructions(id)));
            assertNull(reader.read(key));
            assertEquals(VoiceCommand.Tool.BATTERY, reader.read("🟪" + key + "🟪").tool);
            assertEquals(VoiceCommand.Tool.TIME, reader.read("🟦 " + key + "\n🟦").tool);
            assertEquals(VoiceCommand.Tool.POWER, reader.read("🟩" + key + "🟩").tool);
            assertNull(reader.read("🟪" + key + "🟩"));
            assertNull(reader.read("🟦" + VoiceSignal.key("11111112") + "🟦"));
            assertNull(reader.read("🟩" + key.substring(0, key.offsetByCodePoints(0, 11)) + "🟪🟩"));
            assertNull(reader.read("🟦"));
            assertNull(reader.read(key));
            assertEquals(VoiceCommand.Tool.TIME, reader.read("🟦").tool);
            assertNull(reader.read("🟦" + key));
            assertNull(new VoiceSignal(id).read("🟦"));
        }
    }

    @Test public void actionsKeepPayloadAndRejectOldKeys() {
        String key = VoiceSignal.key(ID);
        VoiceSignal reader = new VoiceSignal(ID);
        assertEquals("Telegram", reader.read("OPEN Telegram " + key).app);
        assertEquals("Привет 🟥", reader.read("SAVE Привет 🟥 " + key).text);
        assertNull(reader.read("SAVE Привет " + key + " " + key));
        assertNull(reader.read("SAVE Привет " + VoiceSignal.key("11111111")));
        assertNull(reader.read("SAVE Привет " + key.substring(0, key.length() - 2)));
        assertNull(reader.read("SAVE Привет" + key));
        assertNull(reader.read("SAVE Привет 🟪" + key + "🟪"));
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
