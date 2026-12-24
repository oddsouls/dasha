package com.oddsouls.dasha;

import android.os.BatteryManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.UUID;

/** Reads one tool request from the visible voice conversation and returns its result there. */
final class VoiceCommands {
    private final VoiceLaunchService service;
    private String id;
    private String result;
    private String rememberedPackage;
    private long retryAt;
    private int conversation = -1;
    private boolean running;
    private boolean initialized;
    private boolean refreshInstructions = true;

    VoiceCommands(VoiceLaunchService service) {
        this.service = service;
    }

    void refreshInstructions() {
        refreshInstructions = true;
        retryAt = 0;
    }

    private static String setup(String token) {
        return VoiceCommand.instructions(token) + " For this setup only, say exactly this in Russian and wait: " + VoiceCommand.GREETING;
    }

    boolean resumeSetup(WindowUi ui) {
        if (running || ui.blocked || ui.generating || !ui.draft || result != null
                || SystemClock.elapsedRealtime() < retryAt) return false;
        String token = null;
        String draft = null;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (!node.isEditable() || !node.isEnabled()) continue;
            String value = WindowUi.contents(node);
            String prefix = VoiceCommand.TOKEN_PREFIX;
            int offset = value.indexOf(prefix);
            if (offset < 0) continue;
            int start = offset + prefix.length();
            if (value.length() < start + 8) continue;
            String candidate = value.substring(start, start + 8);
            if (!candidate.matches("[0-9a-f]{8}") || !setup(candidate).equals(value)) continue;
            if (draft != null) return false;
            draft = value;
            token = candidate;
        }
        if (draft == null || !ui.belongs(service.getRootInActiveWindow())) return false;
        String recognizedId = token;
        conversation = ui.id;
        retryAt = SystemClock.elapsedRealtime() + 30_000;
        ChargeBridge.sendInVoice(service, ui.id, draft, delivered -> {
            if (delivered) ready(recognizedId);
        }, true);
        return true;
    }

    private void ready(String token) {
        id = token;
        result = null;
        initialized = true;
        refreshInstructions = false;
        retryAt = 0;
    }

    String poll(WindowUi ui, boolean busy) {
        long now = SystemClock.elapsedRealtime();
        if (now < retryAt && ChargeBridge.current == null && !initialized)
            return "Инструкция не подтверждена · " + ChargeBridge.lastStatus.split("\n", 2)[0];
        if (running) return "Даша выполняет поручение";
        if (busy && result != null) return "Результат готов · жду свободное поле в исходном голосовом чате";
        if (busy) return "Голос включён · жду завершения ответа или освобождения поля";
        if (now < retryAt) return status();
        if (conversation >= 0 && conversation != ui.id) {
            if (result != null) return "Результат ждёт исходное окно ChatGPT";
            id = null;
        }
        conversation = ui.id;
        if (result != null || id == null || refreshInstructions) {
            String nextId = UUID.randomUUID().toString().substring(0, 8);
            String currentResult = result;
            retryAt = now + 30_000;
            String message;
            if (result == null) {
                message = setup(nextId);
            } else {
                message = result + "\n" + VoiceCommand.TOKEN_PREFIX + nextId + ". "
                        + "Use a plain action line ending in this suffix. " + VoiceCommand.SPEECH_RULE;
                if (refreshInstructions) message += "\n\n" + VoiceCommand.instructions(nextId)
                        + " On reconnection first say in Russian: " + VoiceCommand.GREETING
                        + " Then summarize the pending outcome.";
            }
            ChargeBridge.voiceReply(service, ui.id, message, delivered -> {
                if (delivered) {
                    ready(nextId);
                } else if (currentResult != null) {
                    result = currentResult;
                }
            });
            return "Голос включён · связываю Дашу с чатом";
        }
        ResidentService.commandsScanned();
        VoiceCommand command = null;
        boolean incomplete = false;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isEditable()) continue;
            VoiceCommand found = VoiceCommand.read(node.getText(), id);
            if (found == null) found = VoiceCommand.read(node.getContentDescription(), id);
            if (found == null) {
                incomplete |= VoiceCommand.unreadableRequest(node.getText(), id)
                        || VoiceCommand.unreadableRequest(node.getContentDescription(), id);
                continue;
            }
            if (command != null && !command.same(found)) {
                String conflict = "Вижу разные команды с одним номером · жду однозначный запрос";
                ResidentService.toolError(conflict);
                return conflict;
            }
            command = found;
        }
        if (command == null && incomplete) {
            String warning = "Запрос ChatGPT обрезан или имеет неверный формат. Действие не выполнялось.";
            ResidentService.toolError(warning);
            return warning;
        }
        if (command != null && ui.belongs(service.getRootInActiveWindow())) {
            id = null;
            try {
                ResidentService.toolError("");
                execute(command, ui.id);
            } catch (RuntimeException unavailable) {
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
        switch (command.tool) {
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
                java.time.ZonedDateTime now = java.time.ZonedDateTime.now();
                java.time.format.DateTimeFormatter clock = java.time.format.DateTimeFormatter.ofPattern(
                        "HH:mm", java.util.Locale.ROOT);
                complete(command, "Местное время на телефоне " + clock.format(now) + ". Часовой пояс "
                        + now.getZone().getId() + " (UTC" + now.getOffset().getId().replace("Z", "+00:00") + ").", true);
                break;
            case APPS:
                complete(command, VoiceApps.list(service), true);
                break;
            case SUGGEST:
                boolean stored = ToolSuggestionsActivity.append(service, command.text);
                complete(command, stored ? "Предложения сохранены в меню Даши."
                        : "Список переполнен или недоступен. Предложения не сохранены.", stored);
                break;
            case SAVED:
                running = true;
                CompanionFlow.startSaved(service, command.text, (report, success) -> {
                    service.returnToChat(CompanionFlow.TELEGRAM);
                    complete(command, report, success);
                });
                break;
            case OPEN:
            case SCREENSHOT:
            case TYPE:
                running = true;
                VoiceAppAction.Mode mode = command.tool == VoiceCommand.Tool.OPEN ? VoiceAppAction.Mode.OPEN
                        : command.tool == VoiceCommand.Tool.TYPE ? VoiceAppAction.Mode.TYPE : VoiceAppAction.Mode.CAPTURE;
                if (mode == VoiceAppAction.Mode.OPEN) rememberedPackage = null;
                if (command.app == null && rememberedPackage == null) {
                    complete(command, "Нет выбранного приложения. Сначала попросите открыть нужное приложение.", false);
                    break;
                }
                String pkg = command.app == null ? rememberedPackage : VoiceApps.resolve(service, command.app);
                if (pkg == null) {
                    complete(command, "Выбор приложения. Не найдено единственное совпадение. Запросите android.list_apps и уточните пакет.", false);
                    break;
                }
                VoiceAppAction.start(service, mode, pkg, command.text, window, (report, success) -> {
                    if (mode == VoiceAppAction.Mode.OPEN && success) rememberedPackage = pkg;
                    service.returnToChat(pkg);
                    complete(command, report, success);
                });
                break;
        }
    }

    private void complete(VoiceCommand command, String report, boolean success) {
        running = false;
        if (command.error != null) ResidentService.toolError("Ошибка запроса. " + command.error);
        else if (!success) ResidentService.toolError(report);
        result = command.reply(report, success);
        retryAt = 0;
        ResidentService.checkNow();
    }
}
