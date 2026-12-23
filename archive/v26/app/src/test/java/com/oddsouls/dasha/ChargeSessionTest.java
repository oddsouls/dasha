package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChargeSessionTest {
    @Test public void onlyOneAutomaticInstructionAfterFirstFrame() {
        ChargeSession session = new ChargeSession(0, true);
        assertFalse(session.claimAutoPrompt(1));
        session.frameReceived = true;
        assertTrue(session.claimAutoPrompt(2));
        assertFalse(session.claimAutoPrompt(3));
        ChargeSession manual = new ChargeSession(0, false);
        manual.frameReceived = true;
        assertFalse(manual.claimAutoPrompt(3));
        ChargeSession copied = new ChargeSession(0, true);
        copied.arm(null);
        copied.frameReceived = true;
        assertFalse(copied.claimAutoPrompt(3));
    }

    @Test public void rejectDraftsSelectionsAndPartialText() {
        assertTrue(ChargeSession.exactField("", "", 0, -1, 0, 0));
        assertFalse(ChargeSession.exactField("", "draft", 0, -1, 0, 0));
        assertFalse(ChargeSession.exactField("", null, 0, -1, 0, 0));
        assertFalse(ChargeSession.exactField("", "", 1, -1, 0, 0));
        assertFalse(ChargeSession.exactField("", "", 0, 0, 0, 0));
        assertFalse(ChargeSession.exactField("a", "a", 0, -1, 0, 1));
        assertFalse(ChargeSession.exactField("a", "b", 0, -1, 1, 1));
        assertTrue(ChargeSession.exactField("a", "a", 0, -1, 1, 1));
    }

    @Test public void singleUseAndEditorConsent() {
        ChargeSession session = new ChargeSession(0, true);
        Object editor = new Object();
        session.arm(editor);
        assertFalse(session.mayAutoInsert(1, editor));
        assertTrue(session.recognize(2, 0));
        assertFalse(session.recognize(3, 95));
        assertFalse(session.mayAutoInsert(3, new Object()));
        assertTrue(session.mayAutoInsert(3, editor));
        assertFalse(session.answer.contains("🟪"));
        session.consume();
        assertFalse(session.ready(4));
        assertFalse(session.recognize(5, 95));
        assertNull(session.answer);
    }

    @Test public void diagnosticsSeparateHiddenAndBlackFramesFromSuccessfulCapture() {
        ChargeSession session = new ChargeSession(0, true);
        session.observed(1, ChargeMarker.Result.BLACK);
        assertFalse(session.claimAutoPrompt(2));
        session.observed(3, ChargeMarker.Result.FIRST);
        session.visible = false;
        assertTrue(session.details(4).contains("скрыто"));
        assertTrue(session.summary().contains(ChargeMarker.Result.FIRST.description));
        session.observed(5, ChargeMarker.Result.MATCH);
        assertTrue(session.summary().contains(ChargeMarker.Result.MATCH.description));
        ChargeSession tree = new ChargeSession(0, true, true);
        tree.observed(3, ChargeMarker.Result.MATCH);
        assertFalse(tree.claimAutoPrompt(4));
    }

    @Test public void timeoutManualAndMissingBattery() {
        Object editor = new Object();
        ChargeSession manual = new ChargeSession(0, false);
        manual.arm(editor);
        assertTrue(manual.recognize(10, 100));
        assertFalse(manual.mayAutoInsert(11, editor));
        assertTrue(manual.ready(11));
        assertTrue(manual.ready(ChargeSession.TIMEOUT));
        assertFalse(manual.ready(10 + ChargeSession.TIMEOUT));
        assertFalse(new ChargeSession(0, true).recognize(ChargeSession.TIMEOUT, 40));
        for (Integer invalid : new Integer[]{null, -1, 101}) {
            ChargeSession session = new ChargeSession(0, true);
            assertFalse(session.recognize(1, invalid));
            assertFalse(session.ready(2));
            assertFalse(session.waiting(2));
        }
    }
}
