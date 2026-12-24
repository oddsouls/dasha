package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChargeMarkerTest {
    private static final ChargeMarker MARKER = new ChargeMarker(0x123456);
    private static final String TOP = "🟪" + MARKER.row(0) + "🟪";
    private static final String BOTTOM = "🟪" + MARKER.row(1) + "🟪";
    @Test public void textMayArriveInSeparateNodesButNeverAcrossPasses() {
        ChargeMarker.TextScan scan = MARKER.new TextScan();
        scan.accept(MARKER.prompt());
        assertEquals(ChargeMarker.Result.EMPTY, scan.result);
        scan.accept("🟪🟦🟦🟩");
        scan.accept("Нет показаний");
        scan.accept(TOP);
        assertEquals(ChargeMarker.Result.FIRST, scan.result);
        scan.accept("\n\n");
        scan.accept(BOTTOM.substring(0, 8));
        scan.accept("\ufe0f " + BOTTOM.substring(8));
        assertEquals(ChargeMarker.Result.MATCH, scan.result);
        ChargeMarker.TextScan fresh = MARKER.new TextScan();
        fresh.accept(BOTTOM);
        assertNotEquals(ChargeMarker.Result.MATCH, fresh.result);
    }

    @Test public void textRejectsWrongChecksumAndSession() {
        ChargeMarker.TextScan scan = MARKER.new TextScan();
        scan.accept(TOP + BOTTOM.substring(0, BOTTOM.length() - 4) + "🟦🟪");
        assertNotEquals(ChargeMarker.Result.MATCH, scan.result);
        ChargeMarker.TextScan other = new ChargeMarker(0x123457).new TextScan();
        other.accept(TOP + BOTTOM);
        assertNotEquals(ChargeMarker.Result.MATCH, other.result);
    }

    @Test public void packetAndPrompt() {
        assertEquals(0x7c, ChargeMarker.checksum(0x123456));
        assertEquals(0xc0, ChargeMarker.checksum(0x313233));
        assertEquals(0x23, ChargeMarker.checksum(0xabcdef));
        assertTrue(MARKER.row(1).endsWith("🟦🟨🟨🟥"));
        assertTrue(MARKER.prompt().contains(MARKER.row(0) + "\n" + MARKER.row(1)));
        assertFalse(MARKER.prompt().contains("🟪"));
    }
}
