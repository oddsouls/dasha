package com.oddsouls.dasha;

import java.util.UUID;
import java.util.function.Consumer;

final class ChargeSession {
    enum Kind { BATTERY, ORDER, RELAY }
    static final long TIMEOUT = 180_000;
    final Kind kind;
    final String token = UUID.randomUUID().toString().substring(0, 8);
    final ChargeMarker marker = new ChargeMarker();
    final long deadline;
    final String prompt;
    final int voiceWindow;
    final Consumer<Boolean> delivery;
    String answer;
    String status = "Открываю ChatGPT…";
    String treeSummary = "";
    boolean treeHasText, visible;
    private int checks;
    private ChargeMarker.Result best = ChargeMarker.Result.EMPTY;

    ChargeSession(long now, Kind kind, String text) {
        this(now, kind, text, -1, null);
    }

    ChargeSession(long now, Kind kind, String text, int voiceWindow, Consumer<Boolean> delivery) {
        this.kind = kind;
        this.voiceWindow = voiceWindow;
        this.delivery = delivery;
        deadline = now + (delivery == null ? TIMEOUT : 20_000);
        prompt = kind == Kind.BATTERY ? marker.prompt()
                : kind == Kind.ORDER ? Order.instruction(token) : text;
    }

    void observed(long now, ChargeMarker.Result result) {
        checks++;
        if (best.ordinal() < result.ordinal()) best = result;
    }

    String summary() {
        String progress = "Проверок — " + checks + ". " + treeSummary;
        if (kind == Kind.BATTERY && checks > 0) progress += "\n" + best.description;
        return progress;
    }

    boolean recognize(long now, int percent) {
        if (answer != null || kind != Kind.BATTERY || now >= deadline) return false;
        if (percent < 0 || percent > 100) {
            status = "Android не сообщил заряд.";
            return false;
        }
        answer = "Показание Даши. Заряд телефона " + percent + " %. Назови заряд вслух.";
        status = "Код принят. Передаю заряд.";
        return true;
    }
}
