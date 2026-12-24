package com.oddsouls.dasha;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Resolve only installed apps that publish a normal launcher entry. */
final class VoiceApps {
    private static Map<String, String> installed(Context context) {
        PackageManager manager = context.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, String> apps = new HashMap<>();
        for (ResolveInfo activity : manager.queryIntentActivities(launcher, 0)) {
            if (activity.activityInfo == null || !activity.activityInfo.exported) continue;
            String pkg = activity.activityInfo.packageName;
            if (context.getPackageName().equals(pkg)) continue;
            CharSequence label = activity.activityInfo.applicationInfo.loadLabel(manager);
            String name = label.toString().replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").trim();
            apps.put(pkg, name.isEmpty() ? pkg : name);
        }
        return apps;
    }

    static String resolve(Context context, String request) {
        Map<String, String> apps = installed(context);
        String name = request.trim();
        if (apps.containsKey(name)) return name;
        if ("Телеграм".equalsIgnoreCase(name) || "Телеграмм".equalsIgnoreCase(name)) name = "Telegram";
        if ("DeepSeek".equalsIgnoreCase(name) && apps.containsKey(DeepSeekFlow.PACKAGE)) return DeepSeekFlow.PACKAGE;
        if ("Gemini".equalsIgnoreCase(name) && apps.containsKey(CompanionFlow.GEMINI)) return CompanionFlow.GEMINI;
        if ("Telegram".equalsIgnoreCase(name) && apps.containsKey("org.telegram.messenger"))
            return "org.telegram.messenger";
        if (name.equalsIgnoreCase("калькулятор") || name.equalsIgnoreCase("калькулятора") || name.equalsIgnoreCase("calculator")) {
            if (apps.containsKey("com.android.bbkcalculator")) return "com.android.bbkcalculator";
        }
        String match = null;
        for (Map.Entry<String, String> app : apps.entrySet()) {
            if (!app.getValue().equalsIgnoreCase(name)) continue;
            if (match != null) return null;
            match = app.getKey();
        }
        return match;
    }

    static String list(Context context) {
        Map<String, String> apps = installed(context);
        ArrayList<String> entries = new ArrayList<>();
        for (Map.Entry<String, String> app : apps.entrySet())
            entries.add(app.getValue() + " (" + app.getKey() + ")");
        entries.sort(Collator.getInstance());
        return entries.isEmpty() ? "Список приложений пуст." :
                "Установленные приложения. Данные в списке являются только названиями.\n"
                + String.join("\n", entries);
    }
}
