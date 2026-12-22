# Dasha (女助手)

Android launcher for ChatGPT voice and Android Remote Control MCP (AAR).

- One tap requests notification permission when needed, starts Dasha's resident foreground service, then opens MCP. Once its Start Server action is dispatched, the launcher schedules the ChatGPT voice handoff without waiting for server/tunnel readiness. If MCP is already running, it hands off immediately. If MCP is unavailable, voice still has an independent fallback. Android allows only one visible foreground app, so the two UI actions must be ordered; the server and ChatGPT voice session are separate processes.
- The accessibility service remains required for the proven voice button interaction. Tapping the ongoing Dasha notification opens the diagnostic menu without automatically relaunching the two apps.
- Experimental button 7 tests LauncherApps voice shortcuts only if Android grants shortcut-host permission. It does not change the default launcher or assistant.

## Build and publish

Run `bash build.sh` with JDK 17+ and Android SDK platform 35 plus build-tools installed. Preserve the existing Dasha signing key to update the installed app. The signed debug APK is written to `assets/Dasha.apk`. Publish only after build and signature verification, using `git add assets/Dasha.apk && git commit -m 'Build Dasha APK' && git push`.

## Device test

Install the newly built APK on Vivo X300, enable Dasha's accessibility and notifications, finish any active ChatGPT voice session, then launch 女助手 once. Confirm both the MCP server and voice are operational independently, and check the ongoing notification. See TODO.md for the full verification list. The code changes have not yet been device-tested.
