package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** A selected chat and a message position belong to one voice conversation. */
final class TelegramNavigator implements Runnable {
    enum Mode { OPEN, FIRST, PREVIOUS, NEXT, FIND }

    static final class Cursor {
        String title;
        String searchText;
        TelegramHistory.Entry first, read;
        final Map<String, String> dates = new HashMap<>();
        TelegramHistory.Entry previousNeighbor, nextNeighbor;

        Cursor(String title) { this.title = title; }
    }

    private static TelegramNavigator current;
    private static final long LIMIT = 13000;
    private final VoiceLaunchService service;
    private final Cursor cursor;
    private final Mode mode;
    private final String keyword;
    private final BiConsumer<String, Boolean> result;
    private final TelegramRecipient recipient;
    private final TelegramSearch navigation;
    private final long deadline = SystemClock.elapsedRealtime() + LIMIT;
    private boolean pressedMenu, pressedSearch, enteredSearch, addedViewFlag;
    private long nextBack, scrollAt;
    private int backPresses, scrolls;
    private String beforeScroll;
    private TelegramHistory.Entry chosen;
    private String issue = "Telegram не открыл выбранный чат.";

    private TelegramNavigator(VoiceLaunchService service, Cursor cursor, Mode mode, String keyword,
                              BiConsumer<String, Boolean> result) {
        this.service = service;
        this.cursor = cursor;
        this.mode = mode;
        this.keyword = keyword;
        this.result = result;
        recipient = TelegramRecipient.forChat(cursor.title);
        navigation = new TelegramSearch(recipient);
    }

    static void start(VoiceLaunchService service, Cursor cursor, Mode mode, String keyword,
                      BiConsumer<String, Boolean> result) {
        if (!VoiceLaunchService.open(service, CompanionFlow.TELEGRAM)) {
            result.accept("Приложение Telegram не открылось.", false);
            return;
        }
        current = new TelegramNavigator(service, cursor, mode, keyword, result);
        current.addedViewFlag = TelegramInbox.includeMessageViews(service);
        service.beginExternal(LIMIT + 1500);
        changed();
    }

    static void changed() {
        if (current == null) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        ChargeBridge.MAIN.post(current);
    }

    static void cancel() {
        TelegramNavigator task = current;
        if (task == null) return;
        current = null;
        ChargeBridge.MAIN.removeCallbacks(task);
        if (task.addedViewFlag) TelegramInbox.restoreViewFlag(task.service);
    }

    private void finish(String message, boolean success) {
        if (current != this) return;
        cancel();
        service.returnToChat(CompanionFlow.TELEGRAM);
        result.accept(message, success);
    }

    @Override public void run() {
        if (current != this) return;
        if (!ResidentService.automatic() || !VoiceLaunchService.unlocked(service)) {
            finish(null, false);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now >= deadline) {
            finish(issue, false);
            return;
        }
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root != null && CompanionFlow.TELEGRAM.equals(WindowUi.text(root.getPackageName()))) {
                WindowUi ui = new WindowUi(root);
                if (ui.blocked) finish(ui.blockReason, false);
                else inspect(ui, now);
            }
        } catch (RuntimeException error) {
            finish("Android прервал навигацию в Telegram.", false);
        }
        if (current == this) {
            ChargeBridge.MAIN.removeCallbacks(this);
            ChargeBridge.MAIN.postDelayed(this, 110);
        }
    }

    private String windowTitle(WindowUi ui) {
        for (AccessibilityWindowInfo w : service.getWindows())
            if (w.getId() == ui.id) return WindowUi.text(w.getTitle()).trim();
        return "";
    }

    private static boolean localSearch(String label) {
        return label.matches("(?iu)search chats|поиск чатов|поиск по чатам");
    }

    private boolean onDialogList(WindowUi ui) {
        return ui.hasLabel(TelegramNavigator::localSearch)
                || ui.nodes.stream().anyMatch(n -> TelegramPreview.openAction(n) != null);
    }

    private String currentChat(WindowUi ui) {
        if (onDialogList(ui) || TelegramPreview.shown(ui)) return "";
        String actual = windowTitle(ui);
        if (!actual.isEmpty() && recipient.matches(actual)) return actual;
        Rect bounds = new Rect();
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (n.isEditable()) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.isEmpty() || bounds.centerY() >= ui.screen.top + ui.screen.height() / 6) continue;
            String value = WindowUi.text(n.getText()).trim();
            if (!value.isEmpty() && recipient.matches(value)) return value;
        }
        return "";
    }

    private void openRequested(WindowUi ui, TelegramHistory history, long now) {
        if (TelegramPreview.shown(ui)) {
            goBack(ui, now);
            return;
        }
        if (!onDialogList(ui) && history != null && !history.messages.isEmpty()) {
            goBack(ui, now);
            return;
        }
        Order order = new Order(true, cursor.title, "");
        navigation.ready(service, ui, new CompanionPage(ui, order, false));
        if (navigation.failure != null) finish(navigation.failure, false);
    }

    private void goBack(WindowUi ui, long now) {
        if (backPresses >= 2 || now < nextBack || !ui.belongs(service.getRootInActiveWindow())) return;
        if (service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
            backPresses++;
            nextBack = now + 350;
        }
    }

    private void inspect(WindowUi ui, long now) {
        String title = currentChat(ui);
        if (title.isEmpty()) {
            openRequested(ui, TelegramHistory.read(ui, new HashMap<>(), LocalDate.now()), now);
            return;
        }
        cursor.title = title;
        TelegramHistory history = TelegramHistory.read(ui, cursor.dates, LocalDate.now());
        if (history == null) {
            issue = "В выбранном чате Telegram пока не показал историю сообщений.";
            return;
        }
        if (cursor.first == null && cursor.read == null) cursor.first = history.firstUnread();
        if (mode == Mode.OPEN) {
            finish("Открыт чат «" + title + "» в Telegram.", true);
            return;
        }
        if (mode == Mode.FIND && chosen == null) {
            if (!search(ui)) return;
            if (history.messages.isEmpty()) {
                issue = "Telegram пока не показал результаты поиска в этом чате.";
                return;
            }
            String word = normalize(keyword);
            for (TelegramHistory.Entry entry : history.messages) {
                if (normalize(entry.text).contains(word)) chosen = entry;
            }
            if (chosen == null) {
                issue = "В выбранном чате в результатах Telegram пока нет сообщения с этим словом.";
                if (ui.hasLabel(s -> s.matches("(?iu)no results|no messages found|ничего не найдено|нет результатов")))
                    finish("В этом чате Telegram нет сообщений с этим словом.", false);
                return;
            }
        } else if (chosen == null && mode == Mode.FIRST) {
            if (cursor.first == null && history.messages.isEmpty()) {
                issue = "Telegram пока не показал непрочитанные сообщения в чате.";
                return;
            }
            if (cursor.first == null) {
                finish("Telegram не показывает границу непрочитанных сообщений в открытой части этого чата.", false);
                return;
            }
            chosen = cursor.first;
        } else if (chosen == null) {
            if (cursor.read == null) {
                finish("Сначала прочитай сообщение или найди его по слову, чтобы выбрать позицию в чате.", false);
                return;
            }
            int position = history.index(cursor.read);
            boolean older = mode == Mode.PREVIOUS;
            if (position < 0) {
                if (history.messages.isEmpty()) return;
                chosen = older ? cursor.previousNeighbor : cursor.nextNeighbor;
                if (chosen == null) {
                    finish("Последнее прочитанное сообщение ушло из видимой части чата. Найдите его по слову.", false);
                    return;
                }
            } else {
                int adjacent = position + (older ? -1 : 1);
                if (adjacent < 0 || adjacent >= history.messages.size()) {
                    scroll(ui, history, older, now,
                            older ? "Telegram не показал более раннее сообщение в этой части чата."
                                    : "После этого сообщения Telegram пока не показывает новых записей.");
                    return;
                }
                chosen = history.messages.get(adjacent);
            }
        }
        readWithDate(ui, history, now);
    }

    private void readWithDate(WindowUi ui, TelegramHistory history, long now) {
        int position = history.index(chosen);
        if (position >= 0) {
            TelegramHistory.Entry visible = history.messages.get(position);
            if (visible.date != null) chosen.date = visible.date;
        }
        if (chosen.date == null) chosen.date = cursor.dates.get(chosen.identity());
        if (chosen.date == null) {
            scroll(ui, history, true, now, "Telegram показывает время сообщения, но в этой части истории нет числа и месяца.");
            return;
        }
        cursor.read = chosen;
        cursor.previousNeighbor = position > 0 ? history.messages.get(position - 1) : null;
        cursor.nextNeighbor = position >= 0 && position + 1 < history.messages.size()
                ? history.messages.get(position + 1) : null;
        finish(chosen.report(), true);
    }

    private static boolean findLabel(String label) {
        return label.matches("(?iu)search|поиск|найти");
    }

    private static AccessibilityNodeInfo supportedButton(WindowUi ui, Predicate<String> label) {
        AccessibilityNodeInfo button = ui.button(label);
        if (button != null) return button;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (n.isEditable() || !label.test(WindowUi.text(n.getText()))) continue;
            for (AccessibilityNodeInfo p = n.getParent(); p != null && ui.belongs(p); p = p.getParent())
                if (p.isClickable()) return p;
        }
        return null;
    }

    private boolean search(WindowUi ui) {
        Rect bounds = new Rect();
        AccessibilityNodeInfo field = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!n.isEditable()) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.centerY() >= ui.screen.top + ui.screen.height() / 5) continue;
            String contents = WindowUi.contents(n);
            if (!findLabel(contents) && !findLabel(WindowUi.text(n.getHintText()))
                    && !findLabel(WindowUi.text(n.getContentDescription())) && !pressedSearch
                    && !keyword.equals(contents) && !contents.equals(cursor.searchText)) continue;
            if (field != null) {
                finish("В Telegram открыто несколько полей поиска.", false);
                return false;
            }
            field = n;
        }
        if (field == null) {
            issue = "В открытом чате Telegram не появилась строка поиска сообщений.";
            AccessibilityNodeInfo button = supportedButton(ui, TelegramNavigator::findLabel);
            if (!pressedSearch && ui.valid(service, button)) {
                pressedSearch = button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            } else if (!pressedMenu) {
                AccessibilityNodeInfo more = ui.button(s -> s.matches("(?iu)more options|menu|ещё|еще|меню|другие параметры"));
                if (ui.valid(service, more)) pressedMenu = more.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            return false;
        }
        String text = WindowUi.contents(field);
        if (!text.isEmpty() && !findLabel(text) && !keyword.equals(text) && !text.equals(cursor.searchText)) {
            finish("В поле поиска Telegram уже есть другой текст. Очистите его перед новым поиском.", false);
            return false;
        }
        if (keyword.equals(text)) {
            cursor.searchText = keyword;
            return ui.hasLabel(s -> s.matches("(?iu)next search result|previous search result|"
                    + "следующий результат поиска|предыдущий результат поиска|no results|no messages found|ничего не найдено|нет результатов"));
        }
        if (enteredSearch || !ui.valid(service, field)) return false;
        Bundle value = new Bundle();
        value.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, keyword);
        enteredSearch = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value);
        if (!enteredSearch) finish("Telegram отклонил текст поиска.", false);
        return false;
    }

    private boolean scroll(WindowUi ui, TelegramHistory history, boolean older, long now, String onEdge) {
        issue = onEdge;
        if (history.messages.isEmpty()) return false;
        String signature = history.messages.get(0).identity() + "\n"
                + history.messages.get(history.messages.size() - 1).identity();
        if (scrollAt != 0 && signature.equals(beforeScroll) && now < scrollAt + 650) return false;
        if (scrolls >= 5 || scrollAt != 0 && signature.equals(beforeScroll) || !ui.valid(service, history.list)) {
            finish(onEdge, false);
            return false;
        }
        Rect bounds = history.viewport;
        int top = Math.max(bounds.top, ui.screen.top + ui.screen.height() / 5);
        int bottom = Math.min(bounds.bottom, ui.screen.bottom - ui.screen.height() / 6);
        for (AccessibilityWindowInfo w : service.getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
            Rect keyboard = new Rect();
            w.getBoundsInScreen(keyboard);
            bottom = Math.min(bottom, keyboard.top);
        }
        if (bottom - top < 180) {
            finish("Клавиатура закрывает область истории Telegram.", false);
            return false;
        }
        int action = older ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        if (history.list.isScrollable() && history.list.performAction(action)) {
            beforeScroll = signature;
            scrollAt = now;
            scrolls++;
            return true;
        }
        int x = bounds.centerX();
        Path drag = new Path();
        int start = top + (bottom - top) / 4;
        int end = bottom - (bottom - top) / 4;
        drag.moveTo(x, older ? start : end);
        drag.lineTo(x, older ? end : start);
        boolean moved = service.dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(drag, 0, 245)).build(), null, null);
        if (!moved) finish("Android отклонил прокрутку истории Telegram.", false);
        else {
            beforeScroll = signature;
            scrollAt = now;
            scrolls++;
        }
        return moved;
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }
}
