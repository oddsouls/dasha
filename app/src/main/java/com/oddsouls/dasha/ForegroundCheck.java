package com.oddsouls.dasha;

/** A launch intent is insufficient. Verify the actual foreground window. */
final class ForegroundCheck {
    private final String expected;
    private String last;

    ForegroundCheck(String expected) { this.expected = expected; }

    boolean observe(String pkg, int window, boolean visible) {
        last = pkg;
        return expected.equals(pkg) && window >= 0 && visible;
    }

    String timeout() {
        String observed = last == null ? "Android не показал активное окно."
                : expected.equals(last) ? "Окно приложения не стало видимым."
                : "На переднем плане осталось другое приложение (" + last + ").";
        return "Приложение не появилось на экране за 10 секунд. " + observed
                + " Проверьте запуск приложения вручную и разрешение Даши открывать приложения в фоне.";
    }
}
