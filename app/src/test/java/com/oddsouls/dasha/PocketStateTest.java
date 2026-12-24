package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class PocketStateTest {
    @Test public void bothSensorsAndContinuousDarknessRequired() {
        PocketState p = new PocketState();
        p.sample(true, 0, 5, 0);
        assertFalse(p.update(4000));
        p.sample(false, 20, 500, 4000);
        assertFalse(p.update(8000));
        p.sample(false, 2, 500, 8000);
        assertFalse(p.update(8699));
        p.sample(false, 4, 500, 8699);
        assertFalse(p.update(12000));
        p.sample(false, 3, 500, 12000);
        p.sample(true, 0, 5, 12600);
        assertTrue(p.update(12700));
        assertTrue(p.update(1800000));
        p.sample(false, 9, 500, 1800000);
        assertTrue(p.update(1801000));
        p.sample(false, 10, 500, 1801000);
        assertTrue(p.update(1801349));
        assertFalse(p.update(1801350));
    }

    @Test public void darkRoomAndShortGesturesAreSafe() {
        PocketState p = new PocketState();
        p.sample(false, 0, 20, 0);
        p.sample(true, 1, 1, 1);
        assertFalse(p.update(2000));
        p.sample(true, 0, 1, 2000);
        p.sample(true, 1, 1, 2300);
        assertFalse(p.update(3000));
        p.sample(true, 0, 1, 3000);
        assertTrue(p.update(3700));
        p.sample(true, 1, 1, 4100);
        assertFalse(p.update(4450));
        p.sample(false, Float.NaN, 20, 5000);
        p.sample(true, 0, 1, 5000);
        assertFalse(p.update(10000));
    }

    @Test public void darknessAndProximityMustOverlapForTheEntireEntryDelay() {
        PocketState p = new PocketState();
        p.sample(false, 0, 1000, 0);
        assertEquals(-1, p.delay(5000));
        p.sample(true, 0, 5, 5000);
        p.sample(false, 4, 1000, 5699);
        assertFalse(p.update(5700));
        p.sample(false, 2, 1000, 6000);
        p.sample(true, 5, 5, 6699);
        assertFalse(p.update(6700));
        p.sample(true, 0, 5, 7000);
        for (long t = 7100; t <= 7700; t += 100) {
            p.sample(false, 2, 1000, t);
            assertEquals(7700 - t, p.delay(t));
        }
        assertTrue(p.update(7700));
        assertEquals(-1, p.delay(8000));
    }

    @Test public void respectSensorRangeAndReleaseOnLostReading() {
        PocketState p = new PocketState();
        p.sample(true, 7, 10, 0);
        assertFalse(p.update(800));
        p.sample(false, 1, 1000, 900);
        assertTrue(p.update(1600));
        p.sample(true, 10, 10, 1700);
        p.sample(true, 7, 10, 1800);
        assertTrue(p.update(2500));
        p.sample(true, Float.NaN, 10, 2600);
        assertFalse(p.update(2950));
        assertEquals("нет данных", p.proximityStatus());
        p.sample(true, 0, 0, 3000);
        assertFalse(p.update(4000));
        p.sample(true, 0, 5, 4100);
        assertTrue(p.update(4800));
        p.sample(false, -1, 1000, 5000);
        assertFalse(p.update(5350));
        assertEquals("нет данных", p.lightStatus());
    }
}
