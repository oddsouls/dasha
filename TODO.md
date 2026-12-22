# Dasha next steps

## Current 0.1.9 verification
- Cold and warm launch on Vivo X300: MCP stopped/running, with Dasha accessibility granted/revoked; notification permission granted/denied; verify single tap and that the server starts while ChatGPT voice opens, without waiting for server/tunnel readiness. Check both outcomes independently.
- Verify ongoing Dasha notification and tap to return to diagnostic menu. OriginOS can suppress status-bar icons; inspect app notification permission/channel if absent.
- Button 7 tests Android LauncherApps Voice shortcut only with shortcut-host permission. Investigate optional voice-interaction role and manual shortcut availability with Zhanna (Gemini); don't silently replace system launcher or assistant.
- After these tests: investigate with Zhanna (Gemini) supported lock-screen launch on Chinese Vivo X300 / OriginOS 7 after BlueAI Copilot recognizes 打开助手. Explore documented keyguard/assistant mechanisms that preserve authentication and do not bypass the owner's biometric or PIN requirement.
- Source is changed; APK/device verification still required.

## Open task — Zhanna (Gemini) while Vivo X300 is locked (2026-12-22)
- [ ] Resume research and device testing: allow Dasha to invoke and consult Zhanna through the AR/AAR MCP while the secure lock screen remains enabled; do not bypass authentication or disable protection.
- Confirmed: AAR returned the live lock-screen state at 12:04 Samara, so the server was responsive while the phone was locked. Direct launch of `com.google.android.apps.bard` and an activity intent `android.intent.action.ASSIST` scoped to `com.google.android.googlequicksearchbox` both reported success, but the subsequent screen state still showed the keyguard, not Gemini. Neither is a verified lock-screen launch route.
- Google documents lock-screen Gemini assistance: https://support.google.com/gemini/answer/14576209 ; general questions can be answered without unlocking when enabled. Android distinguishes supported assistant/keyguard entry points from ordinary activity launches. Chinese OriginOS users report assistant shortcut workarounds, but these are not verified on this phone.
- Next: with Andrey's authorization, inspect Gemini's `Gemini on lock screen` / `Use Gemini without unlocking` option and OriginOS assistant settings/permissions. Test the supported assistant entry point with the phone locked, then verify actual Gemini UI and whether a harmless question can be sent and answered via MCP without unlocking. Keep ordinary full-app access protected; if the system requests authentication, report it. Record proven steps and limitations in `oddsouls/book` SKILLS.md and X300.txt.


## Experimental pocket mode (0.1.12)
- User-enabled only; default unlimited, selectable 15/30/60/120/240 minutes; saved choice. Unlimited holds wake locks until explicitly stopped or service is destroyed, not automatically restarted at boot. Foreground service acquires partial CPU and proximity display wake locks; the display blanks when the sensor reports near and returns when uncovered. No forced lock dismissal, security-setting changes, or permission escalation.
- Stop via menu or notification; wake locks are released on stop, timeout or service destruction. Not enabled at boot; ordinary power-button locking remains unchanged.
- Verify on Vivo X300: start unlocked; cover/uncover sensor; confirm display actually blanks/returns, no keyguard after uncovering, AR remains responsive while covered, Gemini can open and a harmless query returns, and existing ChatGPT voice is not interrupted. Test timeout, stop action, power button and notification. Record failures; CPU wake lock does not guarantee third-party apps survive OriginOS background restrictions.
- Without a supported proximity wake lock, ordinary Android apps cannot arbitrarily power off the display while keeping the session unlocked via public APIs. Do not silently disable the lock screen.
