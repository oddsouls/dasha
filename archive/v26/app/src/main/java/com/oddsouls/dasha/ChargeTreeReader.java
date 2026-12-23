package com.oddsouls.dasha;

import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;
import androidx.annotation.RequiresApi;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;

import static com.oddsouls.dasha.ChargeCaptureService.MAIN;

/** A user-started, two-message exchange. No nodes or chat text survive a pass. */
@RequiresApi(34)
final class ChargeTreeReader implements Runnable {
    private static final String CHAT = "com.openai.chatgpt";
    private final VoiceLaunchService service;
    private final ChargeSession session;
    private final ChargeExchange exchange = new ChargeExchange();
    private boolean scheduled;
    private boolean warned;
    private boolean waitingForGeneration;

    ChargeTreeReader(VoiceLaunchService service, ChargeSession session) {
        this.service = service;
        this.session = session;
    }

    void changed() {
        if (scheduled || ChargeCaptureService.tree != this) return;
        MAIN.removeCallbacks(this);
        scheduled = true;
        MAIN.postDelayed(this, session, 180);
    }

    @Override public void run() {
        scheduled = false;
        if (ChargeCaptureService.tree != this || SystemClock.elapsedRealtime() >= session.deadline) return;
        if (!ChargeCaptureService.unlocked(service)) {
            ChargeCaptureService.finishTest(service, "Экран заблокирован. Чтение остановлено.");
            return;
        }
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            session.visible = belongs(root);
            if (session.visible) inspect(root);
        } catch (RuntimeException unavailable) {
            stop("Android не разрешил действие в ChatGPT. Проверьте чат.");
        }
        // Some live transcripts change without a content-change event.
        if (ChargeCaptureService.tree == this && !scheduled)
            MAIN.postDelayed(this, session, exchange.pending() ? 250 : 1200);
    }

    private void inspect(AccessibilityNodeInfo root) {
        Page page = new Page();
        page.read(root);
        session.treeHasText = page.foundText;
        session.treeSummary = "Элементов — " + page.visited + ", полей — " + page.fields.size();
        long now = SystemClock.elapsedRealtime();
        if (page.blocked != null) {
            session.observed(now, ChargeMarker.Result.EMPTY);
            session.status = page.blocked;
            return;
        }
        boolean matched = page.scan.result == ChargeMarker.Result.MATCH;
        if (session.answer == null) ChargeCaptureService.observed(service, session, page.scan.result);
        else session.observed(now, page.scan.result);
        if (ChargeCaptureService.tree != this) return;
        boolean reply = session.answer != null;
        String expected = reply ? session.answer : session.marker.prompt();
        page.selectEditor(expected, matched);
        if (exchange.waitForGeneration(now, page.generating)) {
            waitingForGeneration = true;
            session.status = "ChatGPT ещё отвечает. Жду окончания ответа.";
            return;
        }
        if (waitingForGeneration) {
            waitingForGeneration = false;
            session.status = reply ? "Код принят. Жду поле сообщения."
                    : exchange.started() ? "Ответ завершён. Жду код в сообщении." : "Ищу поле сообщения.";
        }
        boolean composer = page.editor != null;
        if (!composer && !page.fields.isEmpty() && !exchange.pending()) {
            session.status = page.fields.size() > 1
                    ? "Несколько полей без однозначной метки. Коснитесь поля сообщения."
                    : "Поле найдено, но Android не подтвердил, что это поле сообщения.";
            return;
        }
        if (page.editor == null && page.voice && page.placeholder != null
                && !page.multiplePlaceholders && valid(page.placeholder)
                && ChargeExchange.chatHint(page.placeholder.getContentDescription())
                && exchange.openComposer(root.getWindowId(), reply, matched)) {
            page.placeholder.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            changed();
            return;
        }
        if (!composer && !exchange.started()) {
            session.status = "Откройте чат и коснитесь пустого поля сообщения.";
        }
        now = SystemClock.elapsedRealtime();
        if (now >= session.deadline) return;
        switch (exchange.next(root.getWindowId(), now, reply, matched, composer,
                composer ? contents(page.editor) : null, expected, page.send != null && !page.multipleSend)) {
            case WRITE:
                if (!valid(page.editor) || !page.editor.isEditable() || !empty(contents(page.editor))) {
                    stop("Поле изменилось. Ввод отменён.");
                    return;
                }
                if (!page.editor.isFocused()) {
                    page.editor.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                    if (!valid(page.editor) || !page.editor.isEditable() || !empty(contents(page.editor))) {
                        stop("После фокусировки поле изменилось. Ввод отменён.");
                        return;
                    }
                }
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, expected);
                if (!page.editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    stop("ChatGPT не принял вставку. Проверьте поле сообщения.");
                    return;
                }
                session.status = "Проверяю текст и кнопку отправки.";
                changed();
                break;
            case SEND:
                boolean clicked = valid(page.send) && page.send.isClickable()
                        && valid(page.label) && (ChargeExchange.sendLabel(page.label.getContentDescription())
                            || ChargeExchange.sendLabel(page.label.getText()))
                        && page.send.equals(page.buttonFor(page.label))
                        && valid(page.editor) && page.editor.isEditable()
                        && expected.contentEquals(contents(page.editor))
                        && page.send.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                if (reply) {
                    ChargeCaptureService.finishTest(service, clicked
                            ? "Запрошена отправка заряда. Проверьте чат."
                            : "Отправка заряда не подтверждена. Проверьте поле в ChatGPT.");
                } else {
                    session.status = clicked ? "Запрошена отправка инструкции. Жду ответ ChatGPT."
                            : "Проверьте отправку инструкции. Повтора не будет.";
                    if (!clicked) inform(session.status);
                }
                break;
            case MANUAL:
                if (reply) ChargeCaptureService.finishTest(service, "Проверьте заряд в поле ChatGPT и отправьте вручную.");
                else session.status = "Кнопка не найдена. Отправьте инструкцию в ChatGPT вручную.";
                inform("Проверьте поле ChatGPT и нажмите отправку вручную.");
                break;
            case STOP:
                stop("Окно ChatGPT изменилось. Автоввод остановлен.");
                break;
            case DRAFT:
                stop("Поле содержит другой текст. Черновик сохранён, автоввод остановлен.");
                break;
            case WAIT:
                if (exchange.pending()) {
                    session.status = page.multipleSend ? "Вижу несколько кнопок отправки. Жду."
                            : page.send == null ? "Текст введён. Жду кнопку отправки."
                            : "Проверяю текст в поле сообщения.";
                }
                if (reply && !exchange.pending() && !warned) {
                    warned = true;
                    inform("Код принят. Откройте пустое поле под ответом или скопируйте заряд в Даше.");
                }
                break;
        }
    }

    private void stop(String reason) {
        ChargeCaptureService.tree = null;
        if (session.answer == null) ChargeCaptureService.finishTest(service, reason);
        else session.status = reason + " Заряд можно скопировать.";
        inform(reason);
    }

    private void inform(String message) {
        Toast.makeText(service, message, Toast.LENGTH_LONG).show();
    }

    private static boolean empty(CharSequence text) { return text == null || text.length() == 0; }

    private static CharSequence contents(AccessibilityNodeInfo node) {
        CharSequence value = node.getText();
        return node.isShowingHintText() || value == null ? "" : value;
    }

    private static boolean belongs(AccessibilityNodeInfo node) {
        return node != null && CHAT.equals(String.valueOf(node.getPackageName()));
    }

    private boolean valid(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo active = service.getRootInActiveWindow();
        return belongs(active) && node != null && node.refresh() && belongs(node)
                && active.getWindowId() == node.getWindowId() && node.isVisibleToUser()
                && node.isEnabled() && !node.isPassword() && ChargeCaptureService.unlocked(service)
                && SystemClock.elapsedRealtime() < session.deadline;
    }

    private final class Page {
        final ChargeMarker.TextScan scan = session.marker.new TextScan();
        final ArrayList<AccessibilityNodeInfo> fields = new ArrayList<>();
        final ArrayList<Rect> hints = new ArrayList<>();
        int visited;
        String blocked;
        boolean foundText, multipleSend, voice, multiplePlaceholders, generating;
        AccessibilityNodeInfo editor, send, label, placeholder;

        void read(AccessibilityNodeInfo root) {
            // Compose can expose deep wrappers and repeat a node. Walk each node at most once.
            ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
            HashSet<AccessibilityNodeInfo> seen = new HashSet<>();
            stack.push(root);
            while (!stack.isEmpty()) {
                AccessibilityNodeInfo node = stack.pop();
                if (!seen.add(node)) continue;
                if (++visited > 2048) {
                    blocked = "В окне больше 2048 элементов. Откройте более короткий чат.";
                    return;
                }
                if (node.getPackageName() != null && !belongs(node)) continue;
                if (node.isVisibleToUser() && node.isPassword()) {
                    blocked = "В окне есть поле пароля. Ввод приостановлен.";
                    return;
                }
                if (node.isEditable()) {
                    if (node.isVisibleToUser() && node.isEnabled() && belongs(node)) fields.add(node);
                    continue;
                }
                if (node.isVisibleToUser()) readLabel(node);
                for (int i = node.getChildCount() - 1; i >= 0; i--) {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) stack.push(child);
                }
            }
        }

        void selectEditor(String expected, boolean matched) {
            ChargeExchange.Editors<AccessibilityNodeInfo> candidates = new ChargeExchange.Editors<>();
            for (AccessibilityNodeInfo field : fields) {
                // A filled field loses its hint. Only our exact pending text can identify it then.
                boolean named = exchange.pending() ? expected.contentEquals(contents(field))
                        : isMessageField(field);
                candidates.add(field, named);
            }
            boolean unlabelled = fields.size() == 1 && empty(fields.get(0).getContentDescription())
                    && empty(fields.get(0).getHintText()) && !fields.get(0).isShowingHintText();
            editor = candidates.select(exchange.pending() || unlabelled && (voice || matched));
        }

        private boolean isMessageField(AccessibilityNodeInfo field) {
            if (ChargeExchange.chatHint(field.getHintText()) || ChargeExchange.chatHint(field.getContentDescription())
                    || (field.isShowingHintText() && ChargeExchange.chatHint(field.getText()))
                    || voice && ChargeExchange.messageLabel(field.getContentDescription())) return true;
            Rect bounds = new Rect();
            field.getBoundsInScreen(bounds);
            for (Rect hint : hints) {
                if (ChargeExchange.coversHint(bounds.left, bounds.top, bounds.right, bounds.bottom,
                        hint.centerX(), hint.centerY())) return true;
            }
            // On Vivo, Message is a child label of the EditText. Never scan drafts as replies.
            for (int i = 0; i < field.getChildCount(); i++) {
                AccessibilityNodeInfo child = field.getChild(i);
                if (child == null || !child.isVisibleToUser() || child.isPassword()) continue;
                CharSequence desc = child.getContentDescription();
                if (ChargeExchange.chatHint(desc) || voice && ChargeExchange.messageLabel(desc)) return true;
            }
            return false;
        }

        private AccessibilityNodeInfo buttonFor(AccessibilityNodeInfo node) {
            for (int depth = 0; depth < 3 && belongs(node); depth++, node = node.getParent()) {
                if (!node.isVisibleToUser() || node.isEditable() || node.isPassword()) return null;
                if (node.isClickable()) return node.isEnabled() ? node : null;
            }
            return null;
        }

        private void readLabel(AccessibilityNodeInfo node) {
            CharSequence text = node.getText();
            CharSequence desc = node.getContentDescription();
            foundText |= !empty(text);
            scan.accept(text);
            if (empty(text) || (desc != null && desc.toString().contains("🟪"))) scan.accept(desc);
            voice |= ChargeExchange.chatControl(desc);
            if (ChargeExchange.chatHint(text) || ChargeExchange.chatHint(desc)) {
                Rect bounds = new Rect();
                node.getBoundsInScreen(bounds);
                if (!bounds.isEmpty()) hints.add(bounds);
                if (node.isEnabled() && node.isClickable() && ChargeExchange.chatHint(desc)) {
                    if (placeholder != null) multiplePlaceholders = true;
                    placeholder = node;
                }
            }
            if (ChargeExchange.stopLabel(desc) || (node.isClickable() && ChargeExchange.stopLabel(text)))
                generating |= buttonFor(node) != null;
            if (node.isEnabled() && (ChargeExchange.sendLabel(desc)
                    || (node.isClickable() && ChargeExchange.sendLabel(text)))) {
                AccessibilityNodeInfo button = buttonFor(node);
                if (button != null) {
                    if (send != null && !send.equals(button)) multipleSend = true;
                    send = button;
                    label = node;
                }
            }
        }
    }
}
