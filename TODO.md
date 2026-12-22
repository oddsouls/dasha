# Dasha next steps

## Current 0.1.9 verification
- Cold and warm launch on Vivo X300: MCP stopped/running, with Dasha accessibility granted/revoked; notification permission granted/denied; verify single tap and that the server starts while ChatGPT voice opens, without waiting for server/tunnel readiness. Check both outcomes independently.
- Verify ongoing Dasha notification and tap to return to diagnostic menu. OriginOS can suppress status-bar icons; inspect app notification permission/channel if absent.
- Button 7 tests Android LauncherApps Voice shortcut only with shortcut-host permission. Investigate optional voice-interaction role and manual shortcut availability with Zhanna (Gemini); don't silently replace system launcher or assistant.
- After these tests: investigate with Zhanna (Gemini) supported lock-screen launch on Chinese Vivo X300 / OriginOS 7 after BlueAI Copilot recognizes 打开助手. Explore documented keyguard/assistant mechanisms that preserve authentication and do not bypass the owner's biometric or PIN requirement.
- Source is changed; APK/device verification still required.
