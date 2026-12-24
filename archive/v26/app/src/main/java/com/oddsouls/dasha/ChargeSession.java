package com.oddsouls.dasha;

/** One local request per consent. Accessed on the main thread only. */
final class ChargeSession {
    static final long TIMEOUT = 180_000;
    final ChargeMarker marker = new ChargeMarker();
    long deadline;
    final boolean accessibility;
    boolean visible = true;
    boolean treeHasText;
    String treeSummary = "";
    private long checkedAt;
    private int checks;
    private ChargeMarker.Result latest;
    private ChargeMarker.Result best;
    final boolean automatic;
    boolean frameReceived;
    String answer;
    String status = "Жду код в окне ChatGPT.";
    private Object editor;
    private boolean consumed;
    private boolean promptAttempted;

    ChargeSession(long now, boolean automatic) {
        this(now, automatic, false);
    }

    ChargeSession(long now, boolean automatic, boolean accessibility) {
        deadline = now + TIMEOUT;
        this.automatic = automatic;
        this.accessibility = accessibility;
        if (accessibility) status = "Открываю ChatGPT. Ищу поле сообщения.";
    }

    void observed(long now, ChargeMarker.Result result) {
        checks++;
        checkedAt = now;
        latest = result;
        if (best == null || best.ordinal() < result.ordinal()) best = result;
        if (result != ChargeMarker.Result.BLACK) frameReceived = true;
    }

    String summary() {
        String count = (accessibility ? "Проверок окна ChatGPT — " : "Проверено кадров — ") + checks;
        if (accessibility && !treeSummary.isEmpty()) count += ". " + treeSummary;
        return best == null ? count : count + ". " + best.description;
    }

    String details(long now) {
        if (answer != null) return summary();
        String activity = !visible ? (accessibility
                ? (checks > 0 ? "ChatGPT сейчас свёрнут." : "Откройте ChatGPT.") : "Выбранное окно скрыто.")
                : checks == 0 ? (accessibility ? "Жду окно ChatGPT." : "Кадров пока нет.")
                : "Последняя проверка " + Math.max(0, now - checkedAt) / 1000 + " с назад.";
        if (visible && accessibility && checks > 0 && !treeHasText)
            activity += " Android не показывает текст сообщений.";
        if (latest == ChargeMarker.Result.BLACK && latest != best) activity += " " + latest.description;
        return summary() + "\n" + activity;
    }

    boolean waiting(long now) {
        return !consumed && now < deadline && answer == null;
    }

    static boolean exactField(String expected, CharSequence actual, int offset,
                              int partialStart, int start, int end) {
        return actual != null && offset == 0 && partialStart < 0 && start == expected.length()
                && end == start && expected.contentEquals(actual);
    }

    boolean claimAutoPrompt(long now) {
        if (accessibility || !automatic || !frameReceived || promptAttempted || !waiting(now)) return false;
        promptAttempted = true;
        return true;
    }

    void arm(Object currentEditor) {
        promptAttempted = true;
        editor = currentEditor;
    }

    boolean recognize(long now, Integer percent) {
        if (!waiting(now)) return false;
        if (percent == null || percent < 0 || percent > 100) {
            consumed = true;
            status = "Код получен. Android не сообщил заряд.";
            return false;
        }
        answer = "Показание Даши. Заряд телефона " + percent + " %. Назови заряд вслух.";
        deadline = now + TIMEOUT;
        status = (accessibility ? "Код принят." : "Код принят, захват завершён.")
                + " Заряд готов. Вставьте его в ChatGPT или скопируйте здесь.";
        return true;
    }

    boolean ready(long now) {
        return answer != null && !consumed && now < deadline;
    }

    boolean mayAutoInsert(long now, Object activeEditor) {
        return ready(now) && automatic && editor != null && editor == activeEditor;
    }

    void consume() {
        consumed = true;
        editor = null;
        answer = null;
    }
}
