# Dasha — native MCP and voice launcher

Owner-approved scope, 2026-12-23. The Android application and its own MCP server are both named **Dasha** (package com.oddsouls.dasha). Panda is no longer a product name. Replace the external Android Remote Control MCP gradually, with independent end-to-end verification before disabling/uninstalling the old app. Do not lose the working voice or remote-control connection.

## Voice and local commands (decision, 2026-12-23)

The official ChatGPT Android app owns the microphone, speech recognition, conversation and spoken replies. Dasha handles phone actions. Keep the existing ChatGPT voice session running. The target design must work with Dasha's Accessibility service disabled. This decision supersedes earlier plans that depend on screen reading, simulated taps or Accessibility screenshots. Existing prototype features that require Accessibility remain outside this path.

The goal is to pass commands and results between the two apps on the phone without a separate internet relay. ChatGPT Voice itself still uses the network.

The [Android AppFunctions](https://developer.android.com/ai/appfunctions) battery experiment uses the platform service on API 36 and later. The Vivo X300 reported Android 17 and ChatGPT 1.2026.349. Its manifest declares the caller permission. Discovery, permission grant and invocation from Voice are separate checks. Tasker can trigger local actions from Android events, but it needs an explicit signal from ChatGPT to act on a voice request.

### Battery test without Accessibility

1. Keep Dasha's Accessibility service off. Long-press the Dasha icon and select «Тест заряда» or open the battery test in Settings. The shortcut opens a separate screen without starting MCP or the normal launch flow. It displays the ChatGPT permission check and Accessibility status. Leave unrelated accessibility settings unchanged.
2. Tap «Проверить функцию». This makes a round trip through Android's AppFunctionManager. If the function has just been installed, allow time for indexing. The self-test result belongs to Dasha alone.
3. On Android 17, tap «Начать тест на 3 минуты». The test permits one anonymous read from a caller accepted by Android. It ends on success, cancellation, process exit or timeout. Start or resume ChatGPT Voice and ask it to call Dasha's getBatteryLevel via Android AppFunctions and read the battery percent and verification number.
4. Compare both spoken numbers with a fresh timestamped external result. [Android 17 hides caller identity](https://developer.android.com/reference/android/app/appfunctions/AppFunctionService#onExecuteFunction(android.app.appfunctions.ExecuteAppFunctionRequest,java.lang.String,android.content.pm.SigningInfo,android.os.CancellationSignal,android.os.OutcomeReceiver)). The app labels that result as unattributed. On Android 16 a named ChatGPT call is recorded separately from local and shell tests. The last response, time, source status and Accessibility state stay in private preferences.

The v20 self-test on the Vivo failed with error 1000 because Dasha rejected the empty caller sent by Android 17. Dasha now marks its own requests in the extras with a process-local random value. This keeps the self-test independent of external permissions. Android also checks access at invocation time. A successful self-test does not establish that Voice can invoke the function.

The XML metadata describes a non-null string response (AndroidX type 8). The schema and accompanying license in assets come from androidx.appfunctions:appfunctions:1.0.0. Keep the service, XML and metadata test in sync. The service exposes only the battery reading and a per-call number used for comparison. No audio or chat content goes through Dasha.

## Startup contract — highest priority
1. The owner launches Dasha.
2. Dasha starts ChatGPT voice (or confirms its existing session), followed by Dasha's own MCP server. The server stays available in the resident foreground service; the notification tray shows actual readiness and provides a stop/recovery control.
3. Do not automatically open Telegram or Gemini. The assistant independently opens either through Dasha MCP when the owner asks. They are tools, not startup prerequisites.
4. Check remote connectivity from ChatGPT separately from local service readiness. The external server is only a temporary migration fallback, not part of the target startup.

## Settings UI
- Put every detailed MCP configuration and diagnostic control in Dasha's existing **Settings** section, not on the main screen. This includes server enable/start/stop, local/remote connection state, port, secure pairing/authentication, relay configuration, connection check, and diagnostic logs. Only show supported controls; never display keys in the logs.
- Provide a single persistent **MCP enabled / disabled** switch on the main screen and a matching action in the ongoing tray notification (also accessible from Settings). Enabled starts the embedded server and permits automatic restart on subsequent Dasha launches; disabled stops it and prevents automatic restart. This controls only MCP, not ChatGPT voice or the resident tray service. Display actual listening/remote reachability independently of the switch's requested state. Do not silently enable the legacy MCP when the switch is off.
- Keep the tray notification concise with the actual server state, the persistent on/off action and an entry point to Settings. Keep the main screen focused on ordinary user operations such as pocket mode and voice.

## First milestone
- Run a native MCP server inside Dasha's foreground resident service; avoid a second Android app. Start/stop explicitly, report actual readiness, authenticate every request, keep credentials out of Git and logs. Prefer a loopback-only listener (127.0.0.1); no public listening port. A local endpoint is not yet a remotely connected ChatGPT MCP server: mobile ChatGPT does not support direct local MCP apps according to the official documentation. Investigate an authenticated encrypted outbound tunnel (including OpenAI Secure MCP Tunnel where available), and verify connection separately. Commands still traverse the internet in that configuration; don't represent it as offline. See https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt and https://help.openai.com/en/articles/20001256-plugins-in-chatgpt.
- Read TYPE_PROXIMITY through Android SensorManager: report sensor availability, near/far/unknown, distance and maximum range, and timestamp. Never infer physical pocket placement from proximity alone.
- Report the phone's current local time, time zone, UTC offset and Unix timestamp. Report BatteryManager capacity, instantaneous and average net battery current, voltage, charge counter, charging status and estimated net battery power, with unknown/unsupported fields represented as null. Compare covered/uncovered readings under the same conditions over time; whole-device power draw is supporting evidence, not proof that the screen is physically off.
- Read pocket-mode active/inactive and screen interactive/keyguard state. Distinguish proximity-blanked display from device lock and do not bypass the lock screen.
- Start/stop the existing pocket mode and report verified state without disabling normal Android security.

## Incremental device control
- [ ] Add an authenticated `get_screenshot` MCP tool returning actual image content (MIME type, encoded image, dimensions and capture timestamp). Use the Android AccessibilityService screenshot API where supported and owner-enabled; do not capture authentication/secure windows or bypass FLAG_SECURE. Return an explicit error when capture is unavailable, rather than fabricating an image. Rate-limit and bound screenshot size; do not persist or log image data by default. A screenshot does not establish physical display brightness. Verify a fresh capture on the Vivo X300.
- Open authorised apps by package, read foreground app and visible accessibility nodes, find unambiguous exact labels/resource IDs, tap/click/long-click, scroll, focus editable input, replace/append text without losing an existing draft, and copy/read clipboard where Android permits. Avoid hard-coded coordinates when a node is available. Verify the destination and current foreground app before actions.
- Do not expose arbitrary shell or password/private authentication fields. All UI actions must be owner-authenticated, explicit and fail closed at the keyguard. Do not expose unprotected public device-control endpoints.
- Supply actual operation results; do not claim a message was sent or a clipboard response was read until verified.

### Telegram (Saved Messages) — required, pending implementation
1. Open Telegram (org.telegram.messenger), navigate to Saved Messages (Избранное), verify the destination.
2. Locate and focus the actual message composer, insert the authorized text, verify the draft, tap Send once and verify the sent message.
3. For ordinary short messages, read the visible text from the accessibility screen.
4. For a long message, long-press the exact intended message, verify selection, tap the Copy icon, then read the complete clipboard; do not confuse this with forwarding or deleting.

### Zhanna (Gemini) — required, pending implementation
1. Open Gemini (com.google.android.apps.bard; visible UI may belong to com.google.android.googlequicksearchbox).
2. Focus the actual composer, enter the authorized prompt, verify and send once.
3. Wait until generation completes; scroll to the latest response if needed.
4. Tap Copy on the newest response, then read the entire clipboard. This is the normal path for long multi-paragraph responses; do not reconstruct from truncated UI nodes or create a public share link.
5. The current Android clipboard restrictions may require bringing the MCP host app to the foreground before reading. Verify this with Dasha on Vivo X300; preserve the complete response, including line breaks.

## Reliability and diagnostics
- Retry transient, read-only operations up to three total attempts with a short bounded delay. Return attempt count, elapsed time, last-stage and safe cause code if all attempts fail.
- Recheck actual UI state after a failed action or ambiguous response. Never blindly retry Send, append text, delete or another state-changing operation: use a client-supplied request ID / idempotency key and operation journal, and verify whether the first action already took effect. If the result is uncertain, report it explicitly rather than risking duplicate messages.
- Authentication errors, missing permissions, keyguard, invalid arguments and unsupported features fail immediately. Do not retry permanent failures.
- Diagnostic response fields: operation, stage, attempt count, elapsedMs, machine-readable error code, retryable, safe exception type/message, next recovery step; never include bearer credentials, passwords, private message content or raw screen data in logs. Keep separate local readiness vs remote connectivity and actual operation success vs request acceptance.

## Acceptance
- Test real uncovered/covered proximity readings on Vivo X300 while voice remains active.
- Validate a Telegram Saved Messages send and long-message copy, and a Gemini prompt with complete response copy.
- Prove authenticated remote reachability and reconnection, including screen blanking and wake-up. Confirm voice remains connected.
- Retire the external app only after all required capabilities have been verified and the owner can recover the new server if disconnected. Keep existing signing/version/build procedure and do not claim an APK was built without successful verification.

## Prototype source checkpoint — 2026-12-23
- Embedded listener, persistent enable/disable, voice-first startup, secure pairing, Android status, phone clock, battery telemetry, screenshot and preliminary companion navigation/draft/send are implemented in source.
- The listener is loopback-only (127.0.0.1:8765) with a generated private bearer key. Remote ChatGPT access is **not configured or verified**; keep the old AAR installed/running as a manual fallback. The enable switch controls the native MCP only, opens no companion automatically, and is enabled by default for this prototype. Pairing key is displayed only in a secure dialog after explicit owner action.
- The companion send command journals the request ID before clicking Send once and distinguishes requested from verified. Verify the outgoing text separately using visible UI; unsupported/ambiguous Telegram headers or Gemini composers fail closed. Complete long-response clipboard workflow and end-to-end remote relay remain pending.
- Pocket mode uses real proximity wake-lock blanking where supported, plus an accessibility black mask when near OR ambient light is <=3 lux. It removes the mask after both clear (bright >=10 lux) for 1.8 seconds. Dark-only masking is not physical panel power-off; long press (mask), notification or ordinary power-button locking remain exit paths. Confirm no spontaneous lock and compare unplugged battery draw under repeatable conditions.
- Build and device tests are pending. Do not equate this checkpoint with a verified release; follow AGENTS.md and APK_VPS_UPLOAD.md before changing version or building/publishing.
