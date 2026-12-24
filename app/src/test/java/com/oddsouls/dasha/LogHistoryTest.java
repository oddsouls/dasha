package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class LogHistoryTest {
    @Test public void newestFirstAndBounded() {
        String log = "";
        for (int i = 1; i <= 350; i++) log = LogHistory.prepend(log, "error " + i);
        String[] lines = log.split("\n");
        assertEquals(200, lines.length);
        assertEquals("error 350",lines[0]);
        assertEquals("error 151",lines[199]);
    }
}
