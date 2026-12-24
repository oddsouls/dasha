package com.oddsouls.dasha;

/** Require both actual sensor samples. Unknown and stale state must never blank the display. */
final class PocketState {
    private boolean proximityKnown;
    private boolean near;
    private float lux = Float.POSITIVE_INFINITY;
    private boolean active;
    private long changedAt;

    void sample(boolean proximity, float value, float maxRange, long now) {
        boolean before = covered();
        boolean valid = Float.isFinite(value) && value >= 0;
        if (proximity) {
            proximityKnown = valid && Float.isFinite(maxRange) && maxRange > 0;
            near = proximityKnown && value < maxRange;
        } else {
            lux = valid ? value : Float.POSITIVE_INFINITY;
        }
        if (before != covered()) changedAt = now;
    }

    private boolean covered() {
        return near && (active ? lux < 10 : lux <= 3);
    }

    long delay(long now) {
        if (active == covered()) return -1;
        return Math.max(0, changedAt + (active ? 350 : 700) - now);
    }

    boolean update(long now) {
        if (delay(now) == 0) active = covered();
        return active;
    }

    String lightStatus() {
        return Float.isFinite(lux) ? Math.round(lux) + " лк" : "нет данных";
    }

    String proximityStatus() {
        if (!proximityKnown) return "нет данных";
        return near ? "закрыт" : "открыт";
    }
}
