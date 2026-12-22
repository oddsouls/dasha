# Dasha (女助手)

Android launcher for ChatGPT voice and Android Remote Control MCP (AAR).

- One tap requests notification permission when needed, starts Dasha's resident foreground service, then opens MCP. Once its Start Server action is dispatched, the launcher schedules the ChatGPT voice handoff without waiting for server/tunnel readiness. If MCP is already running, it hands off immediately. If MCP is unavailable, voice still has an independent fallback. Android allows only one visible foreground app, so the two UI actions must be ordered; the server and ChatGPT voice session are separate processes.
- The accessibility service remains required for the proven voice button interaction. Tapping the ongoing Dasha notification opens the diagnostic menu without automatically relaunching the two apps.
- Experimental button 7 tests LauncherApps voice shortcuts only if Android grants shortcut-host permission. It does not change the default launcher or assistant.

## Build and publish

Run `bash build.sh` with JDK 17+ and Android SDK platform 35 plus build-tools installed. The APK is written to `assets/Dasha.apk`. Local debug builds without a configured key are development-only and must not be published as updates.

For updates, recover the original signing keystore and check its certificate SHA-256 against the old APK using `apksigner verify --print-certs old.apk`. The private key cannot be recovered from the APK itself. Store the key securely with a backup; never commit the keystore or passwords. Configure the repository's Actions secrets:

- `DASHA_DEBUG_KEYSTORE_B64`: base64 of the original keystore.
- `DASHA_KEYSTORE_PASSWORD`, `DASHA_KEY_ALIAS`, `DASHA_KEY_PASSWORD`: matching credentials.
- `DASHA_SIGNER_SHA256`: certificate SHA-256 fingerprint expected on the installed APK.

For the one-time migration to a new permanent key when no original key exists, run `bash setup-signing.sh` on a trusted Linux machine with `gh`, JDK 17+ and OpenSSL, authenticated to GitHub with repository secret-write permissions. The script reuses its local key on subsequent runs, refuses to replace an already configured key when the local backup is missing, stores credentials as Actions secrets, and starts the build. Back up the entire `~/.local/share/dasha-signing` directory securely before relying on future updates.

CI refuses to publish if any secret is missing or the actual APK signer differs from the expected fingerprint. If the original private key cannot be recovered, arrange an authorized one-time migration (export data if needed, uninstall old app, install with a new persistent key) and use that key for future updates. Do not silently uninstall or alter the application ID. Use the version-specific release APK link, not the stale branch asset.

## Device test

Install the newly built APK on Vivo X300, enable Dasha's accessibility and notifications, finish any active ChatGPT voice session, then launch 女助手 once. Confirm both the MCP server and voice are operational independently, and check the ongoing notification. See TODO.md for the full verification list. The code changes have not yet been device-tested.
