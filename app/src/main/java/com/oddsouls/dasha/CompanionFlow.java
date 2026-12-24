package com.oddsouls.dasha;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

/** One explicitly approved message or one read. Never retry a click with unknown outcome. */
final class CompanionFlow implements Runnable {
    static final String TELEGRAM = "org.telegram.messenger";
    static final String GEMINI = "com.google.android.apps.bard";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static CompanionFlow current;
    static String status = "";
    static String reply;
    static String source;
    private final VoiceLaunchService service;
    private Order order;
    private final boolean readOnly;
    private final java.util.function.BiConsumer<String, Boolean> voiceResult;
    private long deadline;
    private TelegramSearch search;
    private boolean openedMenu, backedOut;
    private final ChargeExchange exchange = new ChargeExchange();
    private boolean selected, clicked, copying;
    private long nextScroll;
    private ReplyTracker tracker;
    private int window = -1;
    private String pkg;

    private CompanionFlow(VoiceLaunchService service, Order order, boolean readOnly) {
        this(service, order, readOnly, null);
    }

    private CompanionFlow(VoiceLaunchService service, Order order, boolean readOnly,
                          java.util.function.BiConsumer<String, Boolean> voiceResult) {
        this.service = service;
        this.order = order;
        this.readOnly = readOnly;
        this.voiceResult = voiceResult;
        deadline = SystemClock.elapsedRealtime() + (voiceResult == null || !order.telegram ? 180_000 : 25_000);
    }

    static boolean active() { return current != null; }

    static void start(Context context, Order order, boolean readOnly) {
        VoiceLaunchService service = VoiceLaunchService.connected();
        if (service == null || !VoiceLaunchService.unlocked(context)) {
            status = "Включите Accessibility Даши и разблокируйте телефон.";
            return;
        }
        if (current != null || ChargeBridge.current != null) {
            status = "Сначала завершите текущее поручение.";
            return;
        }
        if (!(readOnly ? order.validDestination() : order.valid()) || !VoiceLaunchService.open(context, order.telegram ? TELEGRAM : GEMINI)) {
            status = "Проверьте приложение, адресата и текст.";
            return;
        }
        reply = null;
        source = order.telegram ? "Telegram · " + order.name : "Gemini";
        current = new CompanionFlow(service, order, readOnly);
        status = "Открываю " + (order.telegram ? "Telegram" : "Gemini");
        MAIN.postDelayed(current, 0);
    }

    static void startSaved(VoiceLaunchService service, String message,
                           java.util.function.BiConsumer<String, Boolean> result) {
        Order order = new Order(true, "Saved Messages", message);
        if (current != null || ChargeBridge.current != null || !order.valid()
                || !VoiceLaunchService.open(service, TELEGRAM)) {
            result.accept("Не удалось открыть Telegram для отправки в «Избранное».", false);
            return;
        }
        status = "Открываю «Избранное» Telegram";
        current = new CompanionFlow(service, order, false, result);
        MAIN.postDelayed(current, 0);
    }

    static void sendChat(VoiceLaunchService service, String chat, String text, boolean spokenRecipient,
                         java.util.function.BiConsumer<String, Boolean> result) {
        Order order = new Order(true, chat, text);
        if (CompanionPage.savedTitle(chat)) {
            startSaved(service, text, result);
            return;
        }
        if (current != null || ChargeBridge.current != null || !order.valid()
                || !VoiceLaunchService.open(service, TELEGRAM)) {
            result.accept("Не удалось начать поиск чата в Telegram.", false);
            return;
        }
        current = new CompanionFlow(service, order, false, result);
        current.search = new TelegramSearch(chat, spokenRecipient);
        status = "Ищу чат Telegram";
        MAIN.postDelayed(current, 0);
    }

    static void askGemini(VoiceLaunchService service, String message,
                          java.util.function.BiConsumer<String, Boolean> result) {
        Order order = new Order(false, "", message);
        if (current != null || ChargeBridge.current != null || !order.valid()
                || !VoiceLaunchService.open(service, GEMINI)) {
            result.accept("Не удалось открыть Gemini.", false);
            return;
        }
        status = "Открываю Gemini";
        current = new CompanionFlow(service, order, false, result);
        MAIN.postDelayed(current, 0);
    }

    static void readGemini(VoiceLaunchService service, java.util.function.BiConsumer<String, Boolean> result) {
        if (current != null || ChargeBridge.current != null || !VoiceLaunchService.open(service, GEMINI)) {
            result.accept("Не удалось открыть Gemini.", false);
            return;
        }
        current = new CompanionFlow(service, new Order(false, "", ""), true, result);
        status = "Читаю последний ответ Gemini";
        MAIN.postDelayed(current, 0);
    }

    static void changed(CharSequence pkg) {
        if (current == null || pkg == null) return;
        if (!TELEGRAM.contentEquals(pkg) && !GEMINI.contentEquals(pkg)
                && !"com.google.android.googlequicksearchbox".contentEquals(pkg)) return;
        MAIN.removeCallbacks(current);
        MAIN.postDelayed(current, 0);
    }

    static void cancel(String reason) {
        if (current == null) return;
        MAIN.removeCallbacks(current);
        current = null;
        status = reason;
    }

    private void end(String reason) { end(reason, false); }

    private void end(String reason, boolean success) {
        cancel(reason == null ? "" : reason);
        if (voiceResult == null) {
            Toast.makeText(service, reason, Toast.LENGTH_LONG).show();
        } else {
            voiceResult.accept(reason, success);
        }
    }

    @Override public void run() {
        if (current != this) return;
        if (!VoiceLaunchService.unlocked(service)) {
            cancel("Телефон заблокирован.");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now >= deadline) {
            if (voiceResult != null && !order.telegram) {
                if (clicked || readOnly) end(null, false);
                else end("Не удалось ввести вопрос в Gemini.");
            }
            else if (voiceResult != null) {
                if (clicked) {
                    ErrorLog.write(service, "Telegram. Нажата кнопка «Отправить». Повтора не будет.");
                    end(null, false);
                } else end(search != null ? "В Telegram не найден один местный чат с таким заголовком. Отправки не было."
                        : "Не удалось открыть «Избранное» через меню Telegram и отправить текст.");
            } else end(clicked ? "Новый ответ за три минуты не найден. Повтора отправки не будет."
                    : "Время истекло. Проверьте открытый чат.");
            return;
        }
        if (copying) {
            MAIN.postDelayed(this, 250);
            return;
        }
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root != null) {
                String actual = String.valueOf(root.getPackageName());
                boolean target = order.telegram ? TELEGRAM.equals(actual) :
                        GEMINI.equals(actual) || "com.google.android.googlequicksearchbox".equals(actual);
                if (target) inspect(new WindowUi(root), now);
                else if (window >= 0 && !clicked) end("Приложение изменилось. Проверьте черновик.");
            }
        } catch (RuntimeException error) { end("Окно изменилось. Проверьте чат. Повтора не будет."); }
        if (current == this) MAIN.postDelayed(this, search != null && window < 0 ? 120 : nextScroll != 0 ? 240 : exchange.pending() ? 350 : 1000);
    }

    private void selectSaved(WindowUi ui, CompanionPage page) {
        if (selected) return;
        boolean menu = (page.editor == null || !AppEditor.messageField(ui, page.editor))
                && ui.hasLabel(s -> "New group".equalsIgnoreCase(s) || "Создать группу".equalsIgnoreCase(s))
                && ui.hasLabel(s -> "Contacts".equalsIgnoreCase(s) || "Контакты".equalsIgnoreCase(s));
        if (menu && !page.ambiguous && page.row != null && ui.valid(service, page.row)) {
            selected = page.row.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            return;
        }
        if (openedMenu) return;
        if (page.editor != null && AppEditor.messageField(ui, page.editor)) {
            if (!backedOut) {
                AccessibilityNodeInfo back = ui.button(s -> "Go back".equalsIgnoreCase(s)
                        || "Назад".equalsIgnoreCase(s) || "Back".equalsIgnoreCase(s));
                if (ui.valid(service, back)) backedOut = back.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            return;
        }
        if (!ui.hasLabel(s -> "Chats".equalsIgnoreCase(s) || "Чаты".equalsIgnoreCase(s)
                || "Telegram".equalsIgnoreCase(s)) && page.editor != null) return;
        AccessibilityNodeInfo button = ui.button(s -> "Open navigation menu".equalsIgnoreCase(s)
                || "Open menu".equalsIgnoreCase(s) || "Открыть меню".equalsIgnoreCase(s)
                || "Menu".equalsIgnoreCase(s) || "Меню".equalsIgnoreCase(s)
                || "More options".equalsIgnoreCase(s) || "Другие параметры".equalsIgnoreCase(s)
                || "Ещё".equalsIgnoreCase(s));
        if (ui.valid(service, button)) {
            openedMenu = button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
    }

    private void inspect(WindowUi ui, long now) {
        if (ui.blocked || (window >= 0 && (ui.id != window || !ui.pkg.equals(pkg)))) {
            end("Другое или защищённое окно. Поручение остановлено.");
            return;
        }
        if (!order.telegram && voiceResult != null && !AppEditor.geminiWindow(ui)) return;
        if (search != null && window < 0 && search.matchedTitle() != null
                && !order.name.equals(search.matchedTitle())) {
            // Validate the composer against the exact title that was selected in local search.
            order = new Order(true, search.matchedTitle(), order.message);
        }
        CompanionPage page = voiceResult == null || !order.telegram || search != null ? new CompanionPage(ui, order, window >= 0 && exchange.pending())
                : new CompanionPage(ui, order, window >= 0 && exchange.pending(), true, selected);
        if (search != null && window < 0 && !search.ready(service, ui, page)) {
            if (search.failure != null) end(search.failure);
            return;
        }
        if (!page.destination) {
            if (clicked && voiceResult != null && order.telegram) return;
            if (window >= 0) {
                if (order.telegram || exchange.pending())
                    end("Заголовок открытого чата отличается от ожидаемого. Проверьте адресата.");
                return;
            }
            if (voiceResult != null && order.telegram) {
                selectSaved(ui, page);
                return;
            }
            if (order.telegram && !selected && !page.ambiguous && page.row != null && page.editor == null
                    && ui.valid(service, page.row)) {
                selected = true;
                page.row.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            status = order.telegram ? "Откройте нужный чат Telegram. Проверяю заголовок."
                    : "Откройте поле запроса Gemini.";
            return;
        }
        if (window < 0) {
            window = ui.id;
            pkg = ui.pkg;
            tracker = new ReplyTracker(readOnly ? "" : page.response, readOnly ? "" : order.message);
        }
        if (voiceResult != null && order.telegram && clicked) {
            if (page.editor != null && AppEditor.contents(ui, page.editor).isEmpty()
                    && ui.hasLabel(label -> label.equals(order.message) || order.message.equals(ReplyTracker.message(label, true))
                            || label.startsWith(order.message + "\n") || label.startsWith(order.message + ",")))
                end(search == null ? "Текст появился в «Избранном» Telegram." : "Сообщение появилось в указанном чате Telegram.", true);
            return;
        }
        if (clicked || readOnly) {
            boolean generating = ui.generating || !order.telegram && ui.has(ReplyTracker::geminiBusy);
            if (voiceResult != null && !order.telegram && generating && deadline - now < 60_000) {
                // Keep both watchdogs alive while the same Gemini window is still generating.
                deadline = now + 180_000;
                service.beginExternal(181_000);
            }
            String result = tracker.observe(page.response, generating, now);
            if (result == null) {
                status = "Жду видимый ответ. Оставьте чат открытым.";
                return;
            }
            if (voiceResult != null) {
                AccessibilityNodeInfo copy = page.copyButton();
                if (!ui.valid(service, copy)) {
                    status = "Ищу кнопку копирования под новым ответом Gemini.";
                    if (now >= nextScroll) {
                        AccessibilityNodeInfo bottom = ui.button(s -> "Прокрутить вниз до конца чата".equalsIgnoreCase(s)
                                || "Scroll to bottom".equalsIgnoreCase(s));
                        if (ui.valid(service, bottom) && bottom.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            nextScroll = now + 250;
                            return;
                        }
                        for (AccessibilityNodeInfo list : ui.nodes) {
                            if (!WindowUi.text(list.getViewIdResourceName()).endsWith("/assistant_robin_chat_history_list")
                                    || !ui.valid(service, list)) continue;
                            nextScroll = now + 240;
                            list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                            break;
                        }
                    }
                    return;
                }
                boolean verifiedText = page.fullGeminiText(copy) && ui.valid(service, copy);
                long since = System.currentTimeMillis();
                if (!copy.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    end("Gemini отклонил нажатие «Скопировать».");
                    return;
                }
                copying = true;
                status = "Проверяю ответ Gemini в буфере обмена.";
                ReplyClipboardActivity.read(service, since, false, result, value -> {
                    if (current != this) return;
                    if (value != null) end("Ответ Gemini. " + value, true);
                    else if (verifiedText) end("Ответ Gemini. " + result, true);
                    else end("Gemini. Содержимое буфера отличается от текста выбранного ответа.");
                });
                return;
            }
            reply = result;
            cancel("Ответ получен. Проверьте его перед передачей в ChatGPT.");
            String received = reply;
            MAIN.postDelayed(() -> { if (reply == received) reply = null; }, 300000);
            CompanionActivity.show(service);
            return;
        }
        if (exchange.waitForGeneration(now, ui.generating)) return;
        AccessibilityNodeInfo editor = page.editor;
        if (editor == null) {
            status = "Коснитесь поля сообщения.";
            return;
        }
        String existing = AppEditor.contents(ui, editor);
        boolean replace = voiceResult != null && !exchange.pending() && AppEditor.canReplace(ui, editor);
        AccessibilityNodeInfo send = page.sendButton();
        ChargeExchange.Step step = exchange.next(ui.id, now, false, false, true,
                replace ? "" : existing, order.message, send != null || WindowUi.imeSend(editor));
        switch (step) {
            case WRITE:
                if (!page.stillSelected(service) || !ui.valid(service, editor) || !existing.equals(AppEditor.contents(ui, editor))
                        || (replace && !AppEditor.canReplace(ui, editor))) {
                    end("Ввод отменён. Проверьте поле сообщения.");
                    return;
                }
                if (!order.telegram && !editor.isFocused()) {
                    editor.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                    if (!ui.valid(service, editor) || !AppEditor.geminiField(editor)
                            || !existing.equals(AppEditor.contents(ui, editor))) {
                        end("Gemini сменил поле ввода при фокусировке.");
                        return;
                    }
                }
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, order.message);
                if (!editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    end("Приложение не приняло текст.");
                    return;
                }
                status = "Проверяю адресата и введённый текст.";
                break;
            case SEND:
                if (!page.stillSelected(service) || !ui.valid(service, editor)
                        || !order.message.equals(WindowUi.contents(editor))) {
                    end("Изменилось поле отправки. Проверьте черновик.");
                    return;
                }
                boolean ime = WindowUi.imeSend(editor);
                if (!ime && (!ui.valid(service, send) || !send.isClickable() || !send.equals(page.sendButton()))) {
                    end("В окне изменилось действие отправки. Проверьте черновик.");
                    return;
                }
                if (!page.response.isEmpty()) tracker = new ReplyTracker(page.response, order.message);
                clicked = true;
                if (!(ime ? editor.performAction(android.R.id.accessibilityActionImeEnter)
                        : send.performAction(AccessibilityNodeInfo.ACTION_CLICK)))
                    end("Android отклонил нажатие «Отправить». Проверьте чат.");
                else status = "Запрошена отправка. Жду ответ.";
                break;
            case MANUAL:
                end("Кнопка не найдена. Проверьте черновик и отправьте вручную.");
                break;
            case DRAFT: case STOP:
                end("Содержимое поля или окно изменилось. Отправки не было.");
                break;
            default: break;
        }
    }
}
