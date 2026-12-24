package com.oddsouls.dasha;

import java.nio.ByteBuffer;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChargeMarkerTest {
    private static final ChargeMarker MARKER = new ChargeMarker(0x123456);
    private static final String TOP = "🟪" + MARKER.row(0) + "🟪";
    private static final String BOTTOM = "🟪" + MARKER.row(1) + "🟪";
    private static final int[] RGBA = {0xf44336ff, 0x1976d2ff, 0x7cb342ff, 0xffcc32ff, 0xab47bcff};
    private static final String COLORS = "🟥🟦🟩🟨🟪";

    private static boolean scan(ChargeMarker marker, String top, String bottom, int size, boolean dark) {
        int w = 800, h = 400, stride = w * 4 + 128;
        ByteBuffer pixels = ByteBuffer.allocate(h * stride);
        if (!dark) java.util.Arrays.fill(pixels.array(), (byte) 255);
        int line = 0;
        for (String row : new String[]{top, bottom}) {
            int left = 43;
            for (int i = 0; i < row.length(); i += 2) {
                int color = RGBA[COLORS.indexOf(row.substring(i, i + 2)) / 2];
                for (int y = 0; y < size; y++)
                    for (int x = 0; x < size; x++)
                        pixels.putInt((line + 53 + y) * stride + 4 * (left + x), color);
                left += size + size / 8;
            }
            line += size + size / 2;
        }
        return marker.scan(pixels, w, h, stride) == ChargeMarker.Result.MATCH;
    }

    @Test public void vivoChatLayoutWithEarlierPartialResponse() {
        ChargeMarker marker = new ChargeMarker(0x5b2cb6);
        assertEquals("🟦🟦🟩🟨🟥🟩🟨🟥", marker.row(0));
        assertEquals("🟩🟨🟦🟩🟩🟦🟥🟦", marker.row(1));
        int stride = 608 * 4;
        ByteBuffer pixels = ByteBuffer.allocateDirect(1280 * stride);
        String[] rows = {marker.row(0), marker.row(1), "🟪🟦🟦🟩",
                "🟪" + marker.row(0) + "🟪", "🟪" + marker.row(1) + "🟪"};
        int[] left = {181, 181, 36, 36, 36};
        int[] top = {281, 317, 416, 662, 734};
        for (int line = 0; line < rows.length; line++) {
            for (int i = 0; i < rows[line].length(); i += 2) {
                int color = RGBA[COLORS.indexOf(rows[line].substring(i, i + 2)) / 2];
                int x0 = left[line] + (line < 3 ? 15 * i : 16 * i);
                for (int y = top[line]; y < top[line] + 28; y++)
                    for (int x = x0; x < x0 + 28; x++) pixels.putInt(y * stride + x * 4, color);
            }
            ChargeMarker.Result[] expected = {ChargeMarker.Result.EMPTY, ChargeMarker.Result.EMPTY,
                    ChargeMarker.Result.EDGE, ChargeMarker.Result.FIRST, ChargeMarker.Result.MATCH};
            assertEquals(expected[line], marker.scan(pixels, 590, 1280, stride));
        }
    }

    @Test public void toleratesSingleGlarePixelInsideSquare() {
        int stride = 800 * 4;
        ByteBuffer pixels = ByteBuffer.allocate(stride * 200);
        int y = 16;
        for (String line : new String[]{TOP, BOTTOM}) {
            for (int i = 0; i < line.length(); i += 2) {
                int color = RGBA[COLORS.indexOf(line.substring(i, i + 2)) / 2];
                int x0 = 20 + i * 18;
                for (int dy = 0; dy < 32; dy++)
                    for (int dx = 0; dx < 32; dx++)
                        pixels.putInt((y + dy) * stride + (x0 + dx) * 4,
                                i == 4 && dx == 9 && dy % 4 == 0 ? 0xffffffff : color);
            }
            y += 72;
        }
        assertEquals(ChargeMarker.Result.MATCH, MARKER.scan(pixels, 800, 200, stride));
    }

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

    @Test public void acceptsBothThemesAtDifferentScales() {
        for (int size : new int[]{12, 19, 27, 38, 48, 62})
            for (boolean dark : new boolean[]{true, false})
                assertTrue(scan(MARKER, TOP, BOTTOM, size, dark));
    }

    @Test public void refusesEchoWrongSessionReorderingAndDamage() {
        assertFalse(scan(MARKER, MARKER.row(0), MARKER.row(1), 32, true));
        assertFalse(scan(MARKER, TOP, "", 32, true));
        assertFalse(scan(MARKER, BOTTOM, TOP, 32, true));
        assertFalse(scan(new ChargeMarker(0x123457), TOP, BOTTOM, 32, false));
        assertFalse(scan(new ChargeMarker(0x023456), TOP, BOTTOM, 32, false));
        for (int i = 0; i < BOTTOM.length(); i += 2) {
            String replacement = BOTTOM.startsWith("🟦", i) ? "🟨" : "🟦";
            String damaged = BOTTOM.substring(0, i) + replacement + BOTTOM.substring(i + 2);
            assertFalse(scan(MARKER, TOP, damaged, 32, false));
        }
    }
}
