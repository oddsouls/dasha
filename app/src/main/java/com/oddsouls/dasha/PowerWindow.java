package com.oddsouls.dasha;

import java.util.ArrayDeque;
import java.util.Locale;

/** Time-weighted battery discharge power over one complete trailing interval. */
final class PowerWindow {
    static final long DURATION_MS = 15_000;
    private static final long MAX_GAP_MS = 2500;
    private static final class Sample {
        final long time;
        final double watts;

        Sample(long time, double watts) {
            this.time = time;
            this.watts = watts;
        }
    }

    private final ArrayDeque<Sample> samples = new ArrayDeque<>();
    private String error;
    private double average = Double.NaN;

    void invalidate(String reason) {
        samples.clear();
        average = Double.NaN;
        error = reason;
    }

    void sample(long time, int currentMicroamps, int voltageMillivolts, int plugged) {
        if (plugged != 0) {
            invalidate(plugged < 0 ? "Android не сообщил, подключена ли зарядка."
                    : "Телефон подключён к питанию. Для измерения расхода отключите зарядку.");
            return;
        }
        if (voltageMillivolts <= 0) {
            invalidate("Android не сообщил напряжение аккумулятора.");
            return;
        }
        if (currentMicroamps == Integer.MIN_VALUE) {
            invalidate("Android не отдаёт текущий ток аккумулятора. Оценить мощность не удалось.");
            return;
        }
        // Some devices invert the sign. Only use magnitude on confirmed battery power.
        double watts = Math.abs((double) currentMicroamps) * voltageMillivolts / 1_000_000_000.0;
        if (!samples.isEmpty()) {
            long gap = time - samples.getLast().time;
            if (gap > MAX_GAP_MS || gap < 0) samples.clear();
            else if (gap == 0) samples.removeLast();
        }
        samples.addLast(new Sample(time, watts));
        error = null;
        average = Double.NaN;
        long start = time - DURATION_MS;
        if (samples.getFirst().time > start) return;

        // Keep the sample just before the boundary for linear interpolation.
        Sample left = samples.removeFirst();
        while (samples.getFirst().time <= start) left = samples.removeFirst();
        samples.addFirst(left);
        double wattMillis = 0;
        for (Sample right : samples) {
            if (right == left) continue;
            long from = Math.max(start, left.time);
            double fraction = (double) (from - left.time) / (right.time - left.time);
            double firstWatts = left.watts + fraction * (right.watts - left.watts);
            wattMillis += (firstWatts + right.watts) * 0.5 * (right.time - from);
            left = right;
        }
        if (wattMillis == 0) {
            error = "За 15 секунд Android передал только нулевой ток. Расход определить не удалось.";
            return;
        }
        average = wattMillis / DURATION_MS;
    }

    boolean ready() { return Double.isFinite(average); }
    boolean failed() { return error != null; }
    double watts() { return average; }

    String description(long lastModeChange) {
        if (error != null) return error;
        if (!ready()) {
            long elapsed = samples.isEmpty() ? 0 : samples.getLast().time - samples.getFirst().time;
            return "Измеряю мощность · " + elapsed / 1000 + " из 15 с";
        }
        boolean mixed = lastModeChange >= 0 && lastModeChange > samples.getLast().time - DURATION_MS;
        return String.format(Locale.forLanguageTag("ru"), "Средняя мощность телефона за 15 секунд — около %.2f Вт.", average)
                + (mixed ? " За это время карманный режим менялся." : "");
    }
}
