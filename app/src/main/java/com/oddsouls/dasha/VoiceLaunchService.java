package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.view.WindowManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.Consumer;

public final class VoiceLaunchService extends AccessibilityService {
    static final String CHAT = "com.openai.chatgpt";
    private static final Uri VOICE_URI = Uri.parse("https://chatgpt.com/voice");
    private static VoiceLaunchService instance;
    private View pocketMask;
    private boolean voiceWasVisible;
    private VoicePolicy.Transcript transcript = new VoicePolicy.Transcript();
    private boolean external;
    private Runnable exitCheck;
    private final Runnable externalTimeout = () -> {
        if (!external || instance != this) return;
        String reason = "Приложение не вернуло результат. Возобновляю голос без повтора действия.";
        ResidentService.toolError(reason);
        cancelTasks();
        ResidentService.checkNow();
    };
    private boolean launchPending;
    private int checks, clicks;
    private String pendingMethod;

    private void retrying(String nextMethod) {
        if (pendingMethod != null)
            ErrorLog.write(this, "Голосовой экран не появился · " + pendingMethod + ". Следующая попытка · " + nextMethod);
        pendingMethod = nextMethod;
    }
    private String lastCheck = "Окно ChatGPT ещё не проверено";

    String diagnostics() {
        return "\nПроверок окна — " + checks + " · нажатий голоса — " + clicks + "\n" + lastCheck;
    }
    private static String launchStatus = "Голос ещё не запрошен";
    private final ChatReturn back = new ChatReturn();
    private VoicePolicy policy = new VoicePolicy();
    private VoiceCommands commands = new VoiceCommands(this);

    static VoiceLaunchService connected() { return instance; }
    static boolean available() { return instance != null; }

    static boolean unlocked(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return context.getSystemService(PowerManager.class).isInteractive()
                && !keyguard.isKeyguardLocked() && !keyguard.isDeviceLocked();
    }

    boolean showPocketMask() {
        if (pocketMask != null) return true;
        if (!ResidentService.running() || !unlocked(this)) return false;
        WindowManager manager = getSystemService(WindowManager.class);
        if (manager == null) return false;
        View mask = new View(this);
        mask.setBackgroundColor(Color.BLACK);
        mask.setClickable(true);
        mask.setContentDescription("Карманный режим. Долгое нажатие завершает контроль Даши.");
        mask.setOnLongClickListener(view -> {
            ResidentService.stop(this);
            return true;
        });
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE);
        params.screenBrightness = 0.01f;
        params.setTitle("Dasha pocket mask");
        try {
            manager.addView(mask, params);
            pocketMask = mask;
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    void hidePocketMask() {
        if (pocketMask == null) return;
        try {
            getSystemService(WindowManager.class).removeViewImmediate(pocketMask);
        } catch (IllegalArgumentException alreadyRemoved) {
            // Android can detach the accessibility window when the service disconnects.
        } finally {
            pocketMask = null;
        }
    }

    static boolean requestDisable() {
        if (instance == null) return false;
        try { instance.disableSelf(); return true; }
        catch (RuntimeException denied) { return false; }
    }

    static boolean open(Context context, String pkg) {
        return requestOpen(context, pkg) == null;
    }

    // A null error means only that Android accepted the intent. Check the foreground separately.
    static String requestOpen(Context context, String pkg) {
        try {
            if (!unlocked(context)) return "Экран выключен или телефон заблокирован. Разблокируйте телефон.";
            Intent i = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return "Android не нашёл доступного экрана запуска. Проверьте, включено ли приложение.";
            context.startActivity(i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return null;
        } catch (SecurityException denied) {
            return "Android запретил запуск. Проверьте разрешения запуска приложений для Даши.";
        } catch (RuntimeException unavailable) {
            return "Ошибка запуска Android (" + unavailable.getClass().getSimpleName() + "). Попробуйте открыть приложение вручную.";
        }
    }

    static boolean openVoice(Context context) {
        if (!unlocked(context)) return false;
        try {
            Intent voice = new Intent(Intent.ACTION_VIEW, VOICE_URI).setPackage(CHAT);
            ResolveInfo resolved = context.getPackageManager().resolveActivity(
                    voice, PackageManager.MATCH_DEFAULT_ONLY);
            ActivityInfo handler = resolved == null ? null : resolved.activityInfo;
            if (handler == null || !handler.enabled || !handler.exported
                    || !CHAT.equals(handler.packageName)) {
                launchStatus = "Android не нашёл обработчик голосового режима ChatGPT";
                ErrorLog.write(context, launchStatus);
                return false;
            }
            voice.setComponent(new ComponentName(handler.packageName, handler.name));
            context.startActivity(voice.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            launchStatus = "Запрос передан ChatGPT · жду кнопки микрофона";
            return true;
        } catch (RuntimeException unavailable) {
            launchStatus = "Android отклонил запуск голоса · " + unavailable.getClass().getSimpleName();
            ErrorLog.write(context, launchStatus);
            return false;
        }
    }

    void beginExternal() { beginExternal(26_000); }

    void beginExternal(long timeout) {
        commands.pauseHeartbeat();
        external = true;
        back.clear();
        ChargeBridge.MAIN.removeCallbacks(externalTimeout);
        // Fallback only for a lost callback. Normal actions return immediately.
        ChargeBridge.MAIN.postDelayed(externalTimeout, timeout);
    }

    void endExternal() {
        external = false;
        ChargeBridge.MAIN.removeCallbacks(externalTimeout);
    }

    void returnToChat(String pkg) {
        endExternal();
        if (CHAT.equals(pkg) || instance != this || !ResidentService.automatic() || !unlocked(this)) return;
        policy = new VoicePolicy();
        launchPending = true;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || !CHAT.equals(String.valueOf(root.getPackageName())))
                resumeChat(SystemClock.elapsedRealtime());
        } catch (RuntimeException unavailable) {
            ErrorLog.write(this, "Не удалось проверить возврат в ChatGPT · повторю попытку");
        }
        ResidentService.checkNow();
    }

    private String resumeChat(long now) {
        launchPending = true;
        switch (back.check(ResidentService.automatic(), external, false, false, now)) {
            case RESUME:
                retrying("возврат в ChatGPT");
                String error = requestOpen(this, CHAT);
                launchStatus = error == null ? "Возвращаюсь в голосовой чат"
                        : "Возврат в ChatGPT. " + error + " Повторю попытку.";
                if (error != null) ErrorLog.write(this, launchStatus);
                break;
            case LINK:
                retrying("голосовая ссылка");
                commands.refreshInstructions();
                openVoice(this);
                break;
            case ASSIST:
                retrying("системный ассистент");
                commands.refreshInstructions();
                openAssistant(this);
                break;
            default: break;
        }
        return launchStatus;
    }

    void reset() {
        if (exitCheck != null) {
            ChargeBridge.MAIN.removeCallbacks(exitCheck);
            exitCheck = null;
        }
        endExternal();
        pendingMethod = null;
        back.clear();
        policy = new VoicePolicy();
        commands = new VoiceCommands(this);
        transcript = new VoicePolicy.Transcript();
        voiceWasVisible = false;
        launchPending = false;
        launchStatus = "Голос ещё не запрошен";
    }

    void exitVoice(int window, Consumer<String> failure) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            failure.accept("Для перехода в сон по команде выхода нужен Android 9 или новее.");
            return;
        }
        endVoice(window, this::finishExit, failure);
    }

    void restartSilentVoice(int window) {
        if (!ResidentService.automatic() || !ResidentService.periodicCheck(this) || !unlocked(this)) return;
        endVoice(window, () -> {
            exitCheck = null;
            endExternal();
            if (ResidentService.automatic() && unlocked(this)) {
                commands.refreshInstructions();
                requestVoiceLaunch();
                ResidentService.checkNow();
            }
        }, error -> ResidentService.toolError("Проверка связи. " + error));
    }

    private void endVoice(int window, Runnable finished, Consumer<String> failure) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getWindowId() != window || !CHAT.contentEquals(WindowUi.text(root.getPackageName()))) {
            failure.accept("Окно голосового ChatGPT сменилось. Произнесите команду ещё раз в голосовом чате.");
            return;
        }
        WindowUi ui = new WindowUi(root);
        AccessibilityNodeInfo end = ui.button(VoicePolicy::end);
        if ((!ui.has(VoicePolicy::active) && !ui.has(VoicePolicy::muted)) || !ui.valid(this, end)) {
            failure.accept("На экране голосового ChatGPT нет доступной кнопки завершения.");
            return;
        }
        // Suspend recovery before pressing End, including when Dasha owns the screen.
        beginExternal();
        if (!end.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            endExternal();
            failure.accept("ChatGPT отклонил нажатие кнопки завершения разговора.");
            return;
        }
        long deadline = SystemClock.elapsedRealtime() + 4000;
        exitCheck = new Runnable() {
            @Override public void run() {
                if (exitCheck != this) return;
                boolean ended = false;
                try {
                    AccessibilityNodeInfo current = getRootInActiveWindow();
                    if (ui.belongs(current)) {
                        WindowUi next = new WindowUi(current);
                        ended = !next.blocked && next.voiceStart() != null
                                && !next.has(VoicePolicy::active) && !next.has(VoicePolicy::muted)
                                && !next.has(VoicePolicy::end);
                    }
                } catch (RuntimeException unavailable) {
                    fail("Android прервал чтение окна ChatGPT при выходе.");
                    return;
                }
                if (ended) finished.run();
                else if (SystemClock.elapsedRealtime() < deadline) ChargeBridge.MAIN.postDelayed(this, 100);
                else fail("После нажатия кнопки завершения ChatGPT не показал обычное окно чата.");
            }

            private void fail(String reason) {
                exitCheck = null;
                endExternal();
                failure.accept(reason);
            }
        };
        ChargeBridge.MAIN.post(exitCheck);
    }

    private void finishExit() {
        ResidentService.stop(this);
        try {
            ActivityManager activities = getSystemService(ActivityManager.class);
            for (ActivityManager.AppTask task : activities.getAppTasks()) task.finishAndRemoveTask();
        } catch (RuntimeException unavailable) {
            ErrorLog.write(this, "Android отклонил закрытие окна Даши.");
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN))
                ErrorLog.write(this, "Android отклонил переход в спящий режим.");
        } catch (RuntimeException unavailable) {
            ErrorLog.write(this, "Android прервал переход в спящий режим.");
        }
    }

    private static boolean openAssistant(Context context) {
        try {
            if (!unlocked(context)) return false;
            context.startActivity(new Intent(Intent.ACTION_ASSIST).setPackage(CHAT)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            launchStatus = "Вызван ассистент ChatGPT · проверяю голос";
            return true;
        } catch (RuntimeException unavailable) {
            launchStatus = "Android отклонил запуск ассистента · " + unavailable.getClass().getSimpleName();
            ErrorLog.write(context, launchStatus);
            return false;
        }
    }

    void requestVoiceLaunch() {
        back.clear();
        checks = clicks = 0;
        pendingMethod = null;
        lastCheck = "Жду окно ChatGPT";
        policy = new VoicePolicy();
        voiceWasVisible = false;
        commands.refreshInstructions();
        launchPending = true;
    }

    void manualControl() {
        commands.pauseHeartbeat();
        if (external) {
            cancelTasks();
            return;
        }
        // Keep the live chat and its current command set when leaving the pocket.
        pendingMethod = null;
        back.clear();
        launchPending = false;
        policy = new VoicePolicy();
    }

    boolean recovering() { return ResidentService.automatic() && launchPending && !external; }

    String checkVoice() {
        if (!ResidentService.running() || !unlocked(this)) return "Контроль приостановлен";
        boolean automatic = ResidentService.automatic();
        if (external) return "Даша выполняет поручение";
        AccessibilityNodeInfo root = getRootInActiveWindow();
        long now = SystemClock.elapsedRealtime();
        if (ResidentService.delegated() && root != null && "com.android.systemui".equals(String.valueOf(root.getPackageName())))
            return "Управление доступно в уведомлении Даши";
        if (root == null || !CHAT.equals(String.valueOf(root.getPackageName()))
                || (!automatic && !root.isVisibleToUser()))
            return automatic ? resumeChat(now) : "Ручной режим · жду голосовой ChatGPT на экране";
        checks++;
        WindowUi ui = new WindowUi(root);
        commands.checkPostedReply(ui, now);
        boolean composer = false;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (ChargeExchange.chatHint(node.getContentDescription())
                    || ChargeExchange.chatHint(node.getHintText())
                    || ((!node.isEditable() || node.isShowingHintText())
                        && ChargeExchange.chatHint(node.getText()))) composer = true;
        }
        AccessibilityNodeInfo start = ui.voiceStart();
        boolean unavailable = ui.has(VoicePolicy::attachment) || ui.generating || ui.blocked
                || ChargeBridge.current != null || CompanionFlow.active();
        boolean busy = ui.draft || unavailable;
        boolean live = ui.has(VoicePolicy::active);
        boolean muted = ui.has(VoicePolicy::muted);
        // The Vivo voice composer hides both microphone controls while a draft is present.
        if (!live && !muted && ui.draft && !unavailable && ui.has(VoicePolicy::voiceOverlay)
                && commands.resumeSetup(ui)) return "Отправляю инструкцию Даши";
        VoiceControl.Check check = VoiceControl.check(automatic, true, live || muted);
        if (check == VoiceControl.Check.IDLE) {
            if (voiceWasVisible && !busy && start != null) {
                commands.refreshInstructions();
                voiceWasVisible = false;
            }
            lastCheck = "Ручной режим · голосовой чат не виден";
            return lastCheck;
        }
        back.check(automatic, false, true, live || muted, now);
        if (!live && !muted && !busy && (composer || start != null) && voiceWasVisible) {
            ErrorLog.write(this, "Пропали признаки голосового режима. Проверяю повторный запуск.");
            commands.refreshInstructions();
            launchPending = true;
            voiceWasVisible = false;
        }
        if (check == VoiceControl.Check.READ) {
            pendingMethod = null;
            ResidentService.voiceSeen();
            voiceWasVisible = true;
            launchPending = false;
            launchStatus = "Голосовой режим подтверждён";
            if (restoreTranscript(ui, automatic, busy, now))
                return lastCheck = "Восстанавливаю расшифровку голосового разговора";
            if (!unavailable && commands.resumeSetup(ui)) return "Отправляю инструкцию Даши";
            if (!automatic) {
                lastCheck = "Ручной режим · " + commands.poll(ui, busy) + (muted ? " · микрофон выключен" : "");
                return lastCheck;
            }
        }
        String state = evaluate(ui, start, live, muted, busy, composer, now);
        if (!state.equals(lastCheck) && !live && !muted && (ui.blocked || ui.draft || ui.has(VoicePolicy::attachment)))
            ErrorLog.write(this, ui.blocked ? ui.blockReason : state);
        lastCheck = state;
        return state;
    }

    private boolean restoreTranscript(WindowUi ui, boolean automatic, boolean busy, long now) {
        AccessibilityNodeInfo focus = ui.button(VoicePolicy::voiceOverlay);
        android.graphics.Rect area = new android.graphics.Rect();
        if (focus != null) focus.getBoundsInScreen(area);
        int y = area.centerY() - ui.screen.top;
        boolean large = area.width() * 2 > ui.screen.width() && y < ui.screen.height() * 2 / 3;
        boolean small = !area.isEmpty() && area.width() * 2 < ui.screen.width() && y > ui.screen.height() * 2 / 3;
        boolean history = false;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isScrollable() && !node.isEditable()
                    || "android.widget.TextView".contentEquals(WindowUi.text(node.getClassName()))
                    && !WindowUi.text(node.getText()).isEmpty() && !ChargeExchange.chatHint(node.getText())) {
                history = true;
                break;
            }
        }
        if (!transcript.toggle(ui.id, now, automatic, busy, commands.setupSent(ui.id), history, large, small)
                || !ui.valid(this, focus) || !focus.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return false;
        transcript.clicked(large, now);
        if (small) ErrorLog.write(this, "В голосовом ChatGPT исчез текст. Восстанавливаю расшифровку.");
        return true;
    }

    private String evaluate(WindowUi ui, AccessibilityNodeInfo start, boolean live, boolean muted,
                            boolean busy, boolean composer, long now) {
        switch (policy.decide(now, true, live, muted,
                busy, start != null, composer || launchPending || voiceWasVisible)) {
            case LISTENING: case MUTED:
                String status = commands.poll(ui, busy);
                String probe = commands.monitorVoice(ui, busy, now);
                return (probe == null ? status : probe) + (muted ? " · микрофон выключен" : "");
            case START:
                retrying("кнопка голосового разговора");
                launchPending = true;
                if (ui.valid(this, start) && start.isClickable()
                        && start.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    clicks++;
                    commands.refreshInstructions();
                    launchStatus = "Кнопка голоса нажата · жду кнопки микрофона";
                } else {
                    launchStatus = "Кнопка запуска голоса недоступна · повторю попытку";
                    ErrorLog.write(this, launchStatus);
                }
                return launchStatus;
            case LINK:
                retrying("голосовая ссылка");
                launchPending = true;
                if (ui.belongs(getRootInActiveWindow()) && openVoice(this)) commands.refreshInstructions();
                return launchStatus;
            case ASSIST:
                retrying("системный ассистент");
                launchPending = true;
                if (ui.belongs(getRootInActiveWindow()) && (openAssistant(this) || openVoice(this)))
                    commands.refreshInstructions();
                return launchStatus;
            default:
                if (ui.draft) return "Поле ChatGPT занято черновиком";
                if (ui.generating) return "ChatGPT ещё отвечает · жду окончания";
                if (ui.blocked) return "Android ограничил чтение окна ChatGPT";
                if (ui.has(VoicePolicy::attachment)) return "Поле ChatGPT занято вложением";
                if (start != null) return launchStatus + " · открывается голосовой режим";
                return "Кнопку голоса не видно · " + launchStatus;
        }
    }

    @Override protected void onServiceConnected() {
        instance = this;
        if (ResidentService.running()) {
            ResidentService.checkNow();
        }
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        VoiceAppAction.changed(event.getPackageName());
        CompanionFlow.changed(event.getPackageName());
        DeepSeekFlow.changed(event.getPackageName());
        if (CompanionFlow.TELEGRAM.equals(String.valueOf(event.getPackageName()))) {
            TelegramCopy.changed();
            TelegramNavigator.changed();
            TelegramInbox.changed();
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) WindowShot.chatChanged();
        if (CHAT.equals(String.valueOf(event.getPackageName()))) {
            if (exitCheck != null) {
                ChargeBridge.MAIN.removeCallbacks(exitCheck);
                ChargeBridge.MAIN.post(exitCheck);
                return;
            }
            if (ChargeBridge.tree != null) ChargeBridge.tree.changed();
            if (recovering()) ResidentService.checkNow();
            else ResidentService.chatChanged();
        }
    }

    @Override public void onInterrupt() {
        ErrorLog.write(this, "Android прервал работу Accessibility Даши.");
        cancelTasks();
        ResidentService.checkNow();
    }
    void cancelTasks() {
        VoiceAppAction.cancel();
        DeepSeekFlow.cancel();
        TelegramCopy.cancel();
        TelegramNavigator.cancel();
        TelegramInbox.cancel();
        ReplyClipboardActivity.cancel();
        if (android.os.Build.VERSION.SDK_INT >= 34) WindowShot.cancel();
        ShotProvider.discard();
        ChargeBridge.finishTest(this, "Управление приложениями остановлено.");
        CompanionFlow.cancel("Управление приложениями остановлено.");
        reset();
        if (ResidentService.automatic() && instance == this) requestVoiceLaunch();
    }
    @Override public void onDestroy() {
        hidePocketMask();
        if (instance == this) {
            instance = null;
            cancelTasks();
            ResidentService.accessibilityDisconnected();
        }
        super.onDestroy();
    }
}
