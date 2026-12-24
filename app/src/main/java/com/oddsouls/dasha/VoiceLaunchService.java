package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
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
import android.view.View;
import android.view.WindowManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public final class VoiceLaunchService extends AccessibilityService {
    static final String CHAT = "com.openai.chatgpt";
    private static final Uri VOICE_URI = Uri.parse("https://chatgpt.com/voice");
    private static VoiceLaunchService instance;
    private View pocketMask;
    private long homeSince = -1;
    private long retryHome;
    private boolean voiceWasVisible;
    private boolean launchPending;
    private int checks, clicks, homeAttempts;
    private String pendingMethod;

    private void retrying(String nextMethod) {
        if (pendingMethod != null)
            ErrorLog.write(this, "Голос не подтверждён · " + pendingMethod + ". Следующая попытка · " + nextMethod);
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

    void returnToChat(String pkg) {
        if (CHAT.equals(pkg) || instance != this || !ResidentService.running()) return;
        back.schedule(pkg);
        try {
            resumeChat(getRootInActiveWindow(), SystemClock.elapsedRealtime());
        } catch (RuntimeException unavailable) {
            launchStatus = "Не удалось проверить возврат в ChatGPT · повторю попытку";
            ErrorLog.write(this, launchStatus);
        }
    }

    private String resumeChat(AccessibilityNodeInfo root, long now) {
        if (root == null) return null;
        switch (back.check(String.valueOf(root.getPackageName()), now)) {
            case RESUME:
                String error = requestOpen(this, CHAT);
                launchStatus = error == null ? "Возвращаюсь в голосовой чат"
                        : "Возврат в ChatGPT. " + error + " Повторю попытку.";
                if (error != null) ErrorLog.write(this, launchStatus);
                return launchStatus;
            case WAIT: return launchStatus;
            default: return null;
        }
    }

    void reset() {
        back.clear();
        policy = new VoicePolicy();
        commands = new VoiceCommands(this);
        homeSince = -1;
        retryHome = 0;
        voiceWasVisible = false;
        launchPending = false;
        launchStatus = "Голос ещё не запрошен";
    }

    static boolean launchConversation(Context context) {
        if (available()) return openVoice(context) || openAssistant(context) || open(context, CHAT);
        return openAssistant(context) || openVoice(context) || open(context, CHAT);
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
        checks = clicks = homeAttempts = 0;
        pendingMethod = "открытие голосового режима";
        lastCheck = "Жду окно ChatGPT";
        policy = new VoicePolicy();
        voiceWasVisible = false;
        commands.refreshInstructions();
        launchPending = true;
        retryHome = SystemClock.elapsedRealtime() + 5_000;
    }

    private boolean homeScreen(AccessibilityNodeInfo root) {
        android.content.pm.ResolveInfo home = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return root != null && home != null && home.activityInfo != null
                && home.activityInfo.packageName.equals(String.valueOf(root.getPackageName()));
    }

    String checkVoice() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        long now = SystemClock.elapsedRealtime();
        if (root == null || !CHAT.equals(String.valueOf(root.getPackageName()))) {
            policy.decide(now, false, false, false, false, false, false);
            String returning = resumeChat(root, now);
            if (returning != null) return returning;
            boolean atLauncher = homeScreen(root);
            if (atLauncher) {
                if (homeSince < 0) homeSince = now;
                if (now - homeSince >= 2000 && now >= retryHome) {
                    retryHome = now + (homeAttempts < 2 ? 3000 : 12000);
                    launchPending = true;
                    commands.refreshInstructions();
                    boolean assist = homeAttempts++ % 2 == 0;
                    retrying(assist ? "системный ассистент" : "голосовая ссылка");
                    if (assist) {
                        if (!openAssistant(this)) launchConversation(this);
                    } else launchConversation(this);
                }
                return launchStatus + " · повторю запуск";
            }
            homeSince = -1;
            if (root == null) return "Android пока не показывает активное окно";
            if (getPackageName().equals(String.valueOf(root.getPackageName()))) return launchStatus;
            return "Жду возвращения в ChatGPT";
        }
        homeSince = -1;
        back.clear();
        checks++;
        WindowUi ui = new WindowUi(root);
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
        if (!unavailable && commands.resumeSetup(ui)) return "Отправляю инструкцию Даши";
        boolean busy = ui.draft || unavailable;
        boolean live = ui.has(VoicePolicy::active);
        boolean muted = ui.has(VoicePolicy::muted);
        if (!live && !muted && (composer || start != null) && voiceWasVisible) {
            ErrorLog.write(this, "Пропали признаки голосового режима. Проверяю повторный запуск.");
            commands.refreshInstructions();
            launchPending = true;
            voiceWasVisible = false;
        }
        if (live || muted) {
            pendingMethod = null;
            homeAttempts = 0;
            retryHome = 0;
            ResidentService.voiceSeen();
            voiceWasVisible = true;
            launchPending = false;
            launchStatus = "Голосовой режим подтверждён";
        }
        String state = evaluate(ui, start, live, muted, busy, composer, now);
        if (!state.equals(lastCheck) && !live && !muted && (ui.blocked || ui.draft || ui.has(VoicePolicy::attachment)))
            ErrorLog.write(this, ui.blocked ? ui.blockReason : state);
        lastCheck = state;
        return state;
    }

    private String evaluate(WindowUi ui, AccessibilityNodeInfo start, boolean live, boolean muted,
                            boolean busy, boolean composer, long now) {
        switch (policy.decide(now, true, live, muted,
                busy, start != null, composer || launchPending || voiceWasVisible)) {
            case LISTENING: return commands.poll(ui, busy);
            case MUTED: return commands.poll(ui, busy) + " · микрофон выключен";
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
                if (start != null) return launchStatus + " · голос пока не подтверждён";
                return "Кнопку голоса не видно · " + launchStatus;
        }
    }

    @Override protected void onServiceConnected() {
        instance = this;
        if (ResidentService.running()) {
            requestVoiceLaunch();
            ResidentService.chatChanged();
        }
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        VoiceAppAction.changed(event.getPackageName());
        CompanionFlow.changed(event.getPackageName());
        if (CHAT.equals(String.valueOf(event.getPackageName()))) {
            if (android.os.Build.VERSION.SDK_INT >= 34) WindowShot.chatChanged();
            if (ChargeBridge.tree != null) ChargeBridge.tree.changed();
            if (back.pending()) ResidentService.checkNow();
            else ResidentService.chatChanged();
        }
    }

    @Override public void onInterrupt() {
        ErrorLog.write(this, "Android прервал работу Accessibility Даши.");
        cancelTasks();
    }
    private void cancelTasks() {
        ChargeBridge.finishTest(this, "Служба Accessibility остановлена.");
        CompanionFlow.cancel("Служба Accessibility остановлена.");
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
