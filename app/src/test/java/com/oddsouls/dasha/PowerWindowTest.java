package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class PowerWindowTest {
    private final PowerWindow power = new PowerWindow();

    private void constant(long from, int microamps, int millivolts) {
        for (long t = from; t <= from + 15_000; t += 1000)
            power.sample(t, microamps, millivolts, 0);
    }

    @Test public void requiresFullIntervalAndConvertsUnitsWithoutIntOverflow() {
        for (int i = 0; i < 15; i++) power.sample(i * 1000, -1_000_000, 4150, 0);
        assertFalse(power.ready());
        assertFalse(power.failed());
        power.sample(15000, -1_000_000, 4150, 0);
        assertEquals(4.15, power.watts(), 1e-8);
        assertTrue(power.description(-1).contains("4,15 Вт"));
        assertTrue(power.description(500).contains("карманный режим"));
        assertFalse(power.description(0).contains("карманный режим"));
    }

    @Test public void elapsedTimeWeightsIrregularSamplingAndClipsOldestSegment() {
        // Current increases linearly. At one volt, the mean from 0.5 to 15.5 s is 8 W.
        for (int t = 0; t <= 15000; t += 1500) power.sample(t, -1000*t, 1000, 0);
        power.sample(15500, -15500000, 1000, 0);
        assertEquals(8, power.watts(), 1e-8);
        power.sample(15500, -15500000, 1000, 0);
        assertEquals(8, power.watts(), 1e-8);
        constant(16000, 500000, 4000);
        assertEquals(2, power.watts(), 1e-8);
    }

    @Test public void voltageAndCurrentArePairedPerMeasurement() {
        for (int i = 0; i <= 15; i++)
            power.sample(i * 1000, i % 2 == 0 ? -600000 : -800000, i % 2 == 0 ? 4000 : 3000, 0);
        assertEquals(2.4, power.watts(), 1e-8);
    }

    @Test public void powerSupplyChangeResetsMeasurement() {
        constant(0, -400000, 3900);
        power.sample(15500, 700000, 4200, 1);
        assertTrue(power.failed());
        assertFalse(power.ready());
        assertTrue(power.description(-1).contains("отключите зарядку"));
        power.sample(16000, -400000, 3900, 0);
        assertFalse(power.ready());
        assertFalse(power.failed());
        constant(17000, -400000, 3900);
        assertEquals(1.56, power.watts(), 1e-8);
    }

    @Test public void invalidReadingsAndStallsCannotProduceStalePower() {
        constant(0, -1000000, 4000);
        power.sample(20000, -1000000, 4000, 0);
        assertFalse(power.ready());
        power.sample(21000, Integer.MIN_VALUE, 4000, 0);
        assertTrue(power.failed());
        power.sample(22000, -500000, 0, 0);
        assertTrue(power.failed());
        power.sample(23000, -500000, 4000, -1);
        assertTrue(power.failed());
        constant(24000, 0, 4000);
        assertFalse(power.ready());
        assertTrue(power.failed());
    }
}
