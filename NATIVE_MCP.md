# Dasha MCP (embedded in Panda)

Owner-approved scope, 2026-12-23. The server is named **Dasha**, while the Android launcher is Panda (package com.oddsouls.dasha). Replace the external Android Remote Control MCP gradually, with independent end-to-end verification before disabling/uninstalling the old app. Do not lose the working voice or remote-control connection.

## First milestone
- Run a native MCP server inside Panda's foreground resident service; avoid a second Android app. Start/stop explicitly, report actual readiness, authenticate every request, keep credentials out of Git and logs. A local endpoint is not yet a remotely connected ChatGPT MCP server: provide an authenticated encrypted relay and verify connection separately.
- Read TYPE_PROXIMITY through Android SensorManager: report sensor availability, near/far/unknown, distance and maximum range, and timestamp. Never infer physical pocket placement from proximity alone.
- Read pocket-mode active/inactive and screen interactive/keyguard state. Distinguish proximity-blanked display from device lock and do not bypass the lock screen.
- Start/stop the existing pocket mode and report verified state without disabling normal Android security.

## Incremental device control
- Open authorised apps by package, read foreground app and visible accessibility nodes, find unambiguous exact labels/resource IDs, tap/click/long-click, scroll, focus editable input, replace/append text without losing an existing draft, and copy/read clipboard where Android permits. Avoid hard-coded coordinates when a node is available. Verify the destination and current foreground app before actions.
- Do not expose arbitrary shell or password/private authentication fields. All UI actions must be owner-authenticated, explicit and fail closed at the keyguard. Do not expose unprotected public device-control endpoints.
- Supply actual operation results; do not claim a message was sent or a clipboard response was read until verified.

### Telegram (Saved Messages)
1. Open Telegram (org.telegram.messenger), navigate to Saved Messages (Избранное), verify the destination.
2. Locate and focus the actual message composer, insert the authorized text, verify the draft, tap Send once and verify the sent message.
3. For ordinary short messages, read the visible text from the accessibility screen.
4. For a long message, long-press the exact intended message, verify selection, tap the Copy icon, then read the complete clipboard; do not confuse this with forwarding or deleting.

### Zhanna (Gemini)
1. Open Gemini (com.google.android.apps.bard; visible UI may belong to com.google.android.googlequicksearchbox).
2. Focus the actual composer, enter the authorized prompt, verify and send once.
3. Wait until generation completes; scroll to the latest response if needed.
4. Tap Copy on the newest response, then read the entire clipboard. This is the normal path for long multi-paragraph responses; do not reconstruct from truncated UI nodes or create a public share link.
5. The current Android clipboard restrictions may require bringing the MCP host app to the foreground before reading. Verify this with Panda on Vivo X300; preserve the complete response, including line breaks.

## Acceptance
- Test real uncovered/covered proximity readings on Vivo X300 while voice remains active.
- Validate a Telegram Saved Messages send and long-message copy, and a Gemini prompt with complete response copy.
- Prove authenticated remote reachability and reconnection, including screen blanking and wake-up. Confirm voice remains connected.
- Retire the external app only after all required capabilities have been verified and the owner can recover the new server if disconnected. Keep existing signing/version/build procedure and do not claim an APK was built without successful verification.
