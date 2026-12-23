# Dasha (Даша)

Android launcher for ChatGPT voice and Android Remote Control MCP (AAR).

Open Dasha to request ChatGPT voice first, then start Android Remote Control MCP. Tap the ongoing notification to open diagnostics. Switch modes using the notification action, the Dasha Quick Settings tile or the menu. The selection persists across reboots. Switching modes cancels pending steps and takes effect on the next launch.

- **With Accessibility** (default) uses Dasha’s existing ChatGPT and MCP button automation. It waits for active voice controls or a bounded timeout before opening MCP, and checks for Stop Server before pressing Start Server. No Shizuku permission is needed.
- **Without Accessibility** uses ChatGPT assistant intents and the voice link. Start Shizuku and authorize Dasha for automatic status checks and server startup. Dasha checks the two apps’ foreground services and uses the [MCP project's ADB start activity](https://github.com/danielealbano/android-remote-control-mcp/blob/main/app/src/main/AndroidManifest.xml) for a stopped server. Without Shizuku, Dasha requests voice and offers manual MCP access from the notification. A running service does not confirm voice audio or tunnel connectivity. ChatGPT entry points and service names can vary by version.
- Dasha does not change Android accessibility settings. The MCP app has separate permissions for controlling the phone. Allow notifications for tray controls and enable background conversations in ChatGPT to continue talking while another app is open.

## Build and publish

Before **every build**, read the current `APK_VPS_UPLOAD.md` in `oddsouls/myapk` in full and follow it exactly. The local checkout is at `/home/osa/u/myapk`. See AGENTS.md. Complete SSH preflight, previous release comparison and signing checks before assigning the next unused version code.

Dasha uses package `com.oddsouls.dasha` on Android 8.0 and later. The current signing certificate SHA-256 is `158ebf79c46a674bd83f298c12e8d69952a12b1d1f94e7c6a74800e53edb4658`, verified against release dasha-f45c75bd6079. The old branch asset v4 has a different signer. Never uninstall an existing app automatically or regenerate the signing key.

Use JDK 17, Gradle 8.9 or compatible, SDK 35 and build-tools 35.0.0. The workstation key and password are stored privately under `~/.local/share/dasha-signing`. External signing uses DASHA_KEYSTORE, DASHA_KEYSTORE_PASSWORD, DASHA_KEY_ALIAS and DASHA_KEY_PASSWORD. Keep all credentials outside Git.

After assigning the version, run `bash build.sh` for the signed release. Run `bash build-and-publish.sh` to publish the already built APK over SSH. It checks the package, version and signer and verifies both files in the Dasha directory on VDSina. To retry a transfer use the same verified file without rebuilding.

## System assistant experiment (Android 12+)

From Dasha Settings choose **Назначить Дашу голосовым помощником (тест)**, confirm the Android role picker, or use **Открыть системные настройки помощника** to choose the default digital assistant manually. Dasha never changes the default app itself. Check all three diagnostics: assistant role held, active voice interaction service, and shortcut host permission. A role alone can be insufficient.

With the phone unlocked, invoke the system assistant using its system gesture first. Then try the headset button. If a real system assistant invocation reaches the service, it opens Dasha's existing ChatGPT-first launch flow; the last voice-session and activity invocation diagnostics show the handoff separately. The app does not collect audio or assist screenshots. Android 11 and older keep the activity-based fallback to avoid replacing their system recognizer.

Vivo/OriginOS headset routing can still be OEM-specific: if the system gesture works but the headset does not increment the last session time, check the device's headset/BlueLM assistant mapping. This is a device-test requirement, not proof that the headset now works. Restore the prior assistant from Android settings if needed.

## Device test

On Vivo X300, test both modes with voice and MCP stopped and already running. Check the notification, tile and persisted mode after restarting. See TODO.md for the device checklist.
