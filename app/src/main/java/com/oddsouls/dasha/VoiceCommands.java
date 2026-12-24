package com.oddsouls.dasha;

import android.os.BatteryManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Set;
import java.util.UUID;

/** Reads one tool request from the visible voice conversation and returns its result there. */
final class VoiceCommands {
    private final VoiceLaunchService service;
    private String id;
    private String result;
    private Runnable markTelegramAfterDelivery;
    private PostedTelegramReply postedTelegramReply;

    private static final class PostedTelegramReply {
        final String result;
        final Set<Integer> previousNodes;
        final int window;
        final Runnable mark;
        final long expires = SystemClock.elapsedRealtime() + 20000;

        PostedTelegramReply(String result, Set<Integer> previousNodes, int window, Runnable mark) {
            this.result = result;
            this.previousNodes = previousNodes;
            this.window = window;
            this.mark = mark;
        }
    }
    private long previousQuestion;
    private boolean receiptSeen;
    private String lastSkip = "";
    private final VoiceHeartbeat heartbeat = new VoiceHeartbeat();
    private Set<Integer> oldProbes = java.util.Collections.emptySet();
    private int accepted;
    private String word;
    private String personality;
    private String rememberedPackage;
    private TelegramNavigator.Cursor telegramCursor;
    private long retryAt;
    private int conversation = -1;
    private boolean running;
    private boolean initialized;
    private boolean refreshInstructions = true;

    VoiceCommands(VoiceLaunchService service) {
        this.service = service;
    }

    boolean setupSent(int window) {
        return initialized && conversation == window && !refreshInstructions;
    }

    void refreshInstructions() {
        pauseHeartbeat();
        refreshInstructions = true;
        retryAt = 0;
    }

    void pauseHeartbeat() {
        heartbeat.reset();
        oldProbes = java.util.Collections.emptySet();
    }

    String monitorVoice(WindowUi ui, boolean busy, long now) {
        if (!ResidentService.automatic() || !ResidentService.periodicCheck(service) || !setupSent(ui.id)
                || running || result != null || id == null || postedTelegramReply != null
                || ui.has(VoicePolicy::muted) || ui.blocked) {
            pauseHeartbeat();
            return null;
        }
        VoiceHeartbeat.Transcript transcript = new VoiceHeartbeat.Transcript(oldProbes);
        if (heartbeat.waiting()) {
            android.graphics.Rect bounds = new android.graphics.Rect();
            for (AccessibilityNodeInfo n : ui.nodes) {
                if (n.isEditable() || n.isClickable() || n.isPassword() || n.getText() == null) continue;
                n.getBoundsInScreen(bounds);
                if (bounds.isEmpty() || bounds.bottom <= ui.screen.top || bounds.top >= ui.screen.bottom) continue;
                int left = (bounds.left - ui.screen.left) * 100 / Math.max(1, ui.screen.width());
                transcript.observe(n.getText().toString().trim(), left, bounds.top, n.hashCode());
            }
        }
        switch (heartbeat.check(ui.id, now, busy, transcript)) {
            case SEND:
                long token = heartbeat.token();
                if (!ui.belongs(service.getRootInActiveWindow())) {
                    pauseHeartbeat();
                    return null;
                }
                oldProbes = scanCommands(ui, VoiceHeartbeat.QUESTION).replyNodes();
                ChargeBridge.voiceReply(service, ui.id, VoiceHeartbeat.QUESTION, sent -> {
                    heartbeat.submitted(token, SystemClock.elapsedRealtime(), sent);
                    ResidentService.checkNow();
                });
                return "Проверяю связь голосового чата";
            case RESTART:
                service.restartSilentVoice(ui.id);
                return "Перезапускаю голосовой ChatGPT после проверки связи";
            case WAIT:
                return "Жду текстовый ответ на проверку связи";
            default:
                return null;
        }
    }

    private void updatePreferences() {
        String current = ResidentService.commandWord(service);
        String style = ResidentService.personality(service);
        if (!current.equals(word) || !style.equals(personality)) {
            word = current;
            personality = style;
            refreshInstructions();
        }
    }

    private String setup() {
        return VoiceCommand.instructions(personality);
    }

    boolean resumeSetup(WindowUi ui) {
        if (running || ui.blocked || ui.generating || !ui.draft || result != null
                || SystemClock.elapsedRealtime() < retryAt) return false;
        updatePreferences();
        String token = null;
        String draft = null;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (!node.isEditable() || !node.isEnabled()) continue;
            String value = WindowUi.contents(node);
            if (!ChargeExchange.sameDraft(setup(), value)) continue;
            if (draft != null) return false;
            draft = value;
            token = UUID.randomUUID().toString().substring(0, 8);
        }
        if (draft == null || !ui.belongs(service.getRootInActiveWindow())) return false;
        String recognizedId = token;
        conversation = ui.id;
        retryAt = SystemClock.elapsedRealtime() + 30_000;
        ChargeBridge.sendInVoice(service, ui.id, draft, delivered -> {
            if (delivered) ready(recognizedId, true);
            else retryAt = SystemClock.elapsedRealtime() + 1000;
        }, true);
        return true;
    }

    private void ready(String token, boolean instructions) {
        if (instructions) {
            ResidentService.instructionsSubmitted();
        }
        id = token;
        receiptSeen = false;
        result = null;
        initialized = true;
        refreshInstructions = false;
        retryAt = 0;
    }

    private static VoiceText.Scan scanCommands(WindowUi ui) {
        return scanCommands(ui, null);
    }

    private static VoiceText.Scan scanCommands(WindowUi ui, String expectedReply) {
        VoiceText.Scan scan = new VoiceText.Scan(expectedReply);
        android.graphics.Rect bounds = new android.graphics.Rect();
        android.graphics.Rect screen = ui.screen;
        int width = screen.right - screen.left;
        if (width <= 0) return scan;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isEditable() || node.isPassword() || node.isClickable()) continue;
            CharSequence value = node.getText();
            if (value == null || value.length() == 0) continue;
            node.getBoundsInScreen(bounds);
            if (bounds.isEmpty() || bounds.bottom <= screen.top || bounds.top >= screen.bottom) continue;
            int left = (bounds.left - screen.left) * 100 / width;
            if (left < 18) continue;
            int right = (bounds.right - screen.left) * 100 / width;
            int top = bounds.top;
            boolean frame = false;
            AccessibilityNodeInfo ancestor = node;
            for (int i = 0; i < 5; i++) {
                ancestor = ancestor.getParent();
                if (ancestor == null || ancestor.isEditable()) break;
                ancestor.getBoundsInScreen(bounds);
                if (bounds.left - screen.left < width / 6) break;
                if (ancestor.isLongClickable() && bounds.right - screen.left >= width * 4 / 5) {
                    frame = true;
                    break;
                }
            }
            if (VoiceText.Scan.userPosition(left, right, frame))
                scan.observe(value.toString().trim(), left, top, node.hashCode());
        }
        return scan;
    }

    void checkPostedReply(WindowUi ui, long now) {
        PostedTelegramReply pending = postedTelegramReply;
        if (pending == null) return;
        if (ui.id != pending.window || now >= pending.expires) {
            postedTelegramReply = null;
            ErrorLog.write(service, "Telegram. Окно сообщения сменилось или время ожидания истекло.");
            return;
        }
        if (ui.blocked || !ui.belongs(service.getRootInActiveWindow())) return;
        Set<Integer> nodes = scanCommands(ui, pending.result).replyNodes();
        if (nodes.stream().anyMatch(node -> !pending.previousNodes.contains(node))) {
            postedTelegramReply = null;
            pending.mark.run();
        }
    }

    String poll(WindowUi ui, boolean busy) {
        updatePreferences();
        long now = SystemClock.elapsedRealtime();
        if (now < retryAt && ChargeBridge.current == null && !initialized)
            return "Передача инструкции · " + ChargeBridge.lastStatus.split("\n", 2)[0];
        if (running) return "Даша выполняет поручение";
        if (busy && result != null) return "Результат готов · жду свободное поле в исходном голосовом чате";
        String waiting = "Голос включён · жду завершения ответа или освобождения поля";
        boolean exitWhileGenerating = busy && ui.generating && !ui.blocked && setupSent(ui.id) && id != null;
        if (busy && !exitWhileGenerating) return waiting;
        if (now < retryAt) return status();
        if (conversation >= 0 && conversation != ui.id) {
            if (result != null) {
                ResidentService.toolError("Окно ChatGPT изменилось. Результат не отправлен в другой чат. Действие не повторяю.");
                result = null;
                markTelegramAfterDelivery = null;
            }
            rememberedPackage = null;
            telegramCursor = null;
            refreshInstructions = true;
            id = null;
        }
        conversation = ui.id;
        if (result != null || id == null || refreshInstructions) {
            String nextId = UUID.randomUUID().toString().substring(0, 8);
            String currentResult = result;
            boolean fullList = result == null || refreshInstructions;
            Runnable mark = currentResult == null ? null : markTelegramAfterDelivery;
            Set<Integer> previousNodes = mark == null ? null : scanCommands(ui, currentResult).replyNodes();
            retryAt = now + 30_000;
            String message;
            if (result == null) {
                previousQuestion = scanCommands(ui).question();
                message = setup();
            } else {
                message = result + "\n\n" + (refreshInstructions ? VoiceCommand.instructions(personality)
                        : VoiceCommand.SPEECH_RULE);
            }
            ChargeBridge.voiceReply(service, ui.id, message, delivered -> {
                if (delivered) {
                    ready(nextId, fullList);
                    if (mark != null) {
                        markTelegramAfterDelivery = null;
                        postedTelegramReply = new PostedTelegramReply(currentResult, previousNodes, ui.id, mark);
                        ResidentService.checkNow();
                    }
                } else if (currentResult != null) {
                    result = currentResult;
                } else {
                    // Retry only while the matching setup draft is still in the live voice composer.
                    retryAt = SystemClock.elapsedRealtime() + 1000;
                }
            });
            return "Голос включён · связываю Дашу с чатом";
        }
        ResidentService.commandsScanned();
        VoiceText.Scan scan = scanCommands(ui);
        receiptSeen |= scan.receiptVisible();
        VoiceCommand command = scan.request(word, id, previousQuestion, receiptSeen);
        if (exitWhileGenerating && (command == null || command.tool != VoiceCommand.Tool.EXIT)) return waiting;
        if (command == null) {
            if (scan.receiptVisible()) previousQuestion = scan.question();
            if (!lastSkip.equals(scan.reason()) && (scan.reason().startsWith("Несколько")
                    || scan.reason().startsWith("На экране нет начала") || scan.reason().startsWith("Видимая")))
                ErrorLog.write(service, scan.reason());
            lastSkip = scan.reason();
            return scan.reason() + " · принято поручений — " + accepted;
        }
        if (ui.belongs(service.getRootInActiveWindow())) {
            accepted++;
            lastSkip = "";
            previousQuestion = scan.question();
            id = null;
            try {
                ResidentService.toolError("");
                execute(command, ui.id);
            } catch (RuntimeException unavailable) {
                service.endExternal();
                complete(command, "Android прервал выполнение " + command.method + " ("
                        + unavailable.getClass().getSimpleName() + "). Проверьте доступ Даши к интерфейсу.", false);
            }
        }
        return status();
    }

    private String status() {
        return initialized && !refreshInstructions ? "Голос включён · жду команду Даши"
                : "Голос включён · готовлю инструкцию";
    }

    private void execute(VoiceCommand command, int window) {
        if (command.error != null || VoiceCommand.LIST.equals(command.method)) {
            complete(command, "", true);
            return;
        }
        if (!ResidentService.automatic() && command.tool.switchesApp()) {
            complete(command, "Телефон в ручном режиме. Для переключения приложений нажмите «Даша» на главном экране приложения.", false);
            return;
        }
        switch (command.tool) {
            case EXIT:
                running = true;
                service.exitVoice(window, reason -> complete(command, reason, false));
                break;
            case BATTERY:
                BatteryManager battery = service.getSystemService(BatteryManager.class);
                int percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                boolean available = percent >= 0 && percent <= 100;
                complete(command, available ? "Заряд телефона " + percent + " %."
                        : "Android не сообщил уровень заряда.", available);
                break;
            case POWER:
                running = true;
                ResidentService.requestPower((report, success) -> complete(command, report, success));
                break;
            case TIME:
                complete(command, command.localTime(java.time.ZonedDateTime.now()), true);
                break;
            case APPS:
                complete(command, VoiceApps.list(service), true);
                break;
            case SUGGEST:
                boolean stored = ToolSuggestionsActivity.append(service, command.text);
                complete(command, stored ? "Предложения сохранены в меню Даши."
                        : "Список переполнен или недоступен. Предложения не сохранены.", stored);
                break;
            case DEEPSEEK:
            case DEEPSEEK_REPLY:
            case DEEPSEEK_FILE:
                running = true;
                service.beginExternal(181_000);
                DeepSeekFlow.start(service, command.tool == VoiceCommand.Tool.DEEPSEEK ? command.text : null,
                        command.tool == VoiceCommand.Tool.DEEPSEEK_FILE ? command.text : null, (report, success) -> {
                            service.returnToChat(DeepSeekFlow.PACKAGE);
                            complete(command, report, success);
                        });
                break;
            case GEMINI_REPLY:
                running = true;
                service.beginExternal(181_000);
                CompanionFlow.readGemini(service, (report, success) -> {
                    service.returnToChat(CompanionFlow.GEMINI);
                    complete(command, report, success);
                });
                break;
            case GEMINI:
                running = true;
                service.beginExternal(181_000);
                CompanionFlow.askGemini(service, command.text, (report, success) -> {
                    service.returnToChat(CompanionFlow.GEMINI);
                    complete(command, report, success);
                });
                break;
            case CHAT_SEND:
                running = true;
                service.beginExternal();
                CompanionFlow.sendChat(service, command.app, command.text, command.spokenRecipient, (report, success) -> {
                    service.returnToChat(CompanionFlow.TELEGRAM);
                    complete(command, report, success);
                });
                break;
            case TELEGRAM_UNREAD:
                running = true;
                TelegramInbox.start(service, (report, success) -> complete(command, report, success),
                        mark -> markTelegramAfterDelivery = mark);
                break;
            case CHAT_OPEN:
            case CHAT_FIRST:
            case CHAT_PREVIOUS:
            case CHAT_NEXT:
            case CHAT_FIND:
                navigateTelegram(command);
                break;
            case CHAT_READ:
            case TELEGRAM_REPLY:
                running = true;
                service.beginExternal();
                new TelegramCopy(service, command.app, (report, success) -> {
                    service.returnToChat(CompanionFlow.TELEGRAM);
                    complete(command, report, success);
                });
                break;
            case SAVED:
                running = true;
                service.beginExternal();
                CompanionFlow.startSaved(service, command.text, (report, success) -> {
                    service.returnToChat(CompanionFlow.TELEGRAM);
                    complete(command, report, success);
                });
                break;
            case FILE:
            case OPEN:
            case DEEPSEEK_SHOT:
            case SCREENSHOT:
            case TYPE:
                running = true;
                VoiceAppAction.Mode mode = command.tool == VoiceCommand.Tool.OPEN ? VoiceAppAction.Mode.OPEN
                        : command.tool == VoiceCommand.Tool.TYPE ? VoiceAppAction.Mode.TYPE
                        : command.tool == VoiceCommand.Tool.FILE ? VoiceAppAction.Mode.FILE
                        : command.tool == VoiceCommand.Tool.DEEPSEEK_SHOT ? VoiceAppAction.Mode.DEEP_CAPTURE
                        : VoiceAppAction.Mode.CAPTURE;
                if (mode == VoiceAppAction.Mode.OPEN) rememberedPackage = null;
                if (mode != VoiceAppAction.Mode.FILE && command.app == null && rememberedPackage == null) {
                    complete(command, "Нет выбранного приложения. Сначала попросите открыть нужное приложение.", false);
                    break;
                }
                String pkg = mode == VoiceAppAction.Mode.FILE ? VoiceLaunchService.CHAT
                        : command.app == null ? rememberedPackage : VoiceApps.resolve(service, command.app);
                if (pkg == null) {
                    complete(command, "Выбор приложения. Не найдено единственное совпадение. Уточните название по списку приложений.", false);
                    break;
                }
                service.beginExternal();
                VoiceAppAction.start(service, mode, pkg, command.text, window, (report, success) -> {
                    if (mode == VoiceAppAction.Mode.OPEN && success) rememberedPackage = pkg;
                    service.returnToChat(pkg);
                    complete(command, report, success);
                });
                break;
        }
    }

    private void navigateTelegram(VoiceCommand command) {
        if (command.app != null) telegramCursor = new TelegramNavigator.Cursor(command.app);
        TelegramNavigator.Cursor cursor = telegramCursor;
        if (cursor == null) {
            complete(command, "Сначала скажите «Открой чат» и назовите переписку Telegram.", false);
            return;
        }
        TelegramNavigator.Mode mode;
        switch (command.tool) {
            case CHAT_OPEN: mode = TelegramNavigator.Mode.OPEN; break;
            case CHAT_FIRST: mode = TelegramNavigator.Mode.FIRST; break;
            case CHAT_PREVIOUS: mode = TelegramNavigator.Mode.PREVIOUS; break;
            case CHAT_NEXT: mode = TelegramNavigator.Mode.NEXT; break;
            default: mode = TelegramNavigator.Mode.FIND; break;
        }
        running = true;
        TelegramNavigator.start(service, cursor, mode, command.text, (report, success) -> {
            if (success) rememberedPackage = CompanionFlow.TELEGRAM;
            else if (command.app != null) telegramCursor = null;
            complete(command, report, success);
        });
    }

    private void complete(VoiceCommand command, String report, boolean success) {
        running = false;
        if (report == null) {
            // No answer yet. Do not start a new voice turn or replay the request.
            id = UUID.randomUUID().toString().substring(0, 8);
            retryAt = 0;
            ResidentService.checkNow();
            return;
        }
        if (command.error != null) ResidentService.toolError("Ошибка запроса. " + command.error);
        else if (!success) ResidentService.toolError(report);
        // An attachment already is the result. A second message makes voice answer twice.
        if (success && (command.tool == VoiceCommand.Tool.SCREENSHOT || command.tool == VoiceCommand.Tool.FILE)) {
            id = UUID.randomUUID().toString().substring(0, 8);
        } else {
            result = command.reply(report, success);
        }
        retryAt = 0;
        ResidentService.checkNow();
    }
}
