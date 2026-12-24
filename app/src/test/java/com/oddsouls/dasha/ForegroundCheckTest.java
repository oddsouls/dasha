package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class ForegroundCheckTest {
    private final ForegroundCheck check = new ForegroundCheck("telegram");

    @Test public void intentDoesNotProveLaunch() {
        assertFalse(check.observe("chatgpt", 1, true));
        assertTrue(check.timeout().contains("chatgpt"));
        assertFalse(check.observe(null, -1, false));
        assertTrue(check.timeout().contains("активное окно"));
    }

    @Test public void firstVisibleWindowConfirmsImmediately() {
        assertTrue(check.observe("telegram", 2, true));
    }

    @Test public void rejectInvisibleAndUnknownWindows() {
        assertFalse(check.observe("telegram", 2, false));
        assertFalse(check.observe("telegram", -1, true));
        assertFalse(check.observe("chatgpt", 3, true));
        assertTrue(check.observe("telegram", 2, true));
    }
}
