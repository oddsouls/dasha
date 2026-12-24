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
            String candidate = VoiceSignal.setupId(value);
            if (candidate == null || !setup(candidate).equals(value)) continue;
            if (draft != null) return false;
            draft = value;
            token = candidate;
        }
        if (draft == null || !ui.belongs(service.getRootInActiveWindow())) return false;
        String recognizedId = token;
        conversation = ui.id;
        retryAt = SystemClock.elapsedRealtime() + 30_000;
        ChargeBridge.sendInVoice(service, ui.id, draft, delivered -> {
            if (delivered) ready(recognizedId, true);
        }, true);
        return true;
    }

    private void ready(String token, boolean instructions) {
        if (instructions) ResidentService.instructionsSubmitted();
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
            if (result != null) {
                ResidentService.toolError("Окно ChatGPT изменилось. Результат не отправлен в другой чат. Действие не повторяю.");
                result = null;
            }
            rememberedPackage = null;
            refreshInstructions = true;
            id = null;
        }
        conversation = ui.id;
        if (result != null || id == null || refreshInstructions) {
            String nextId = UUID.randomUUID().toString().substring(0, 8);
            String currentResult = result;
            boolean fullList = result == null || refreshInstructions;
            retryAt = now + 30_000;
            String message;
            if (result == null) {
                message = setup(nextId);
            } else {
                message = result + "\n\n" + (refreshInstructions ? VoiceCommand.instructions(nextId)
                        : VoiceCommand.signals(nextId)) + " " + VoiceCommand.SPEECH_RULE;
            }
            ChargeBridge.voiceReply(service, ui.id, message, delivered -> {
                if (delivered) {
                    ready(nextId, fullList);
                } else if (currentResult != null) {
                    result = currentResult;
                }
            });
            return "Голос включён · связываю Дашу с чатом";
        }
        ResidentService.commandsScanned();
        VoiceCommand command = null;
        VoiceSignal signal = new VoiceSignal(id);
        boolean incomplete = false;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isEditable()) continue;
            VoiceCommand found = signal.read(node.getText());
            CharSequence desc = node.getContentDescription();
            if (found == null && desc != null && !desc.toString().contentEquals(node.getText() == null ? "" : node.getText()))
                found = signal.read(desc);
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
            case SAVED:
                running = true;
                service.beginExternal();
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
                service.beginExternal();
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
