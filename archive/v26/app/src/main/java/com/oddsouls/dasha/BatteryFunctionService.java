package com.oddsouls.dasha;

import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionService;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appsearch.GenericDocument;
import android.content.Context;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.SystemClock;
import android.provider.Settings;
import androidx.annotation.RequiresApi;
import java.util.concurrent.ThreadLocalRandom;

/** Bound only by Android. No microphone, network or accessibility service is involved. */
@RequiresApi(36)
public final class BatteryFunctionService extends AppFunctionService {
    static final String FUNCTION = "com.oddsouls.dasha.BatteryFunctionService#getBatteryLevel";
    static final String CHATGPT = "com.openai.chatgpt";
    static final String PREFS = "battery_function";
    static final BatteryTestSession SESSION = new BatteryTestSession();

    static String accessibilityState(Context context) {
        try {
            int active = Settings.Secure.getInt(context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, -1);
            if (active == 0) return "Accessibility отключён";
            String enabled = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (active == 1 && enabled != null) {
                for (String service : enabled.split(":")) {
                    if (service.startsWith(context.getPackageName() + "/"))
                        return "Accessibility Даши включён";
                }
                return "Служба Даши отключена, другие службы Accessibility включены";
            }
        } catch (SecurityException ignored) {
            // Access to service settings can be restricted by the device.
        }
        return "Состояние Accessibility неизвестно";
    }

    @Override public void onExecuteFunction(ExecuteAppFunctionRequest request, String caller,
            SigningInfo signingInfo, CancellationSignal cancellation,
            OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        if (!FUNCTION.equals(request.getFunctionIdentifier())) {
            callback.onError(new AppFunctionException(AppFunctionException.ERROR_FUNCTION_NOT_FOUND,
                    "Unknown function"));
            return;
        }
        BatteryTestSession.Source source = SESSION.classify(Build.VERSION.SDK_INT, caller,
                request.getExtras().getString(BatteryTestSession.EXTRA), SystemClock.elapsedRealtime());
        if (source == BatteryTestSession.Source.DENIED) {
            callback.onError(new AppFunctionException(AppFunctionException.ERROR_DENIED,
                    "Даша не разрешила вызов. Для скрытого источника начните голосовой тест."));
            return;
        }
        if (!request.getParameters().getPropertyNames().isEmpty()) {
            callback.onError(new AppFunctionException(AppFunctionException.ERROR_INVALID_ARGUMENT,
                    "No parameters expected"));
            return;
        }
        Integer level = DeviceStatus.batteryPercent(this);
        if (cancellation.isCanceled()) {
            callback.onError(new AppFunctionException(AppFunctionException.ERROR_CANCELLED, "Cancelled"));
            return;
        }
        if (level == null) {
            callback.onError(new AppFunctionException(AppFunctionException.ERROR_APP_UNKNOWN_ERROR,
                    "Battery percentage unavailable"));
            return;
        }
        int number = ThreadLocalRandom.current().nextInt(1000, 10000);
        String result = "Заряд " + level + "%. Контрольный номер " + number + ".";
        GenericDocument document = new GenericDocument.Builder<>("", "", "")
                .setPropertyString(ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE, result).build();
        if (source == BatteryTestSession.Source.CHATGPT || source == BatteryTestSession.Source.HIDDEN) {
            SESSION.close();
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean("identifiedChatGPT", source == BatteryTestSession.Source.CHATGPT)
                    .putLong("time", System.currentTimeMillis())
                    .putString("response", result)
                    .putString("accessibility", accessibilityState(this)).apply();
        }
        callback.onResult(new ExecuteAppFunctionResponse(document));
    }
}
