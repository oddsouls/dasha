# Dasha (Даша)

Android launcher for ChatGPT voice and Android Remote Control MCP (AAR).

Open Dasha to request ChatGPT voice first, then start Android Remote Control MCP. Tap the ongoing notification to open diagnostics. Switch modes using the notification action, the Dasha Quick Settings tile or the menu. The selection persists across reboots. Switching modes cancels pending steps and takes effect on the next launch.

- **With Accessibility** (default) uses Dasha’s existing ChatGPT and MCP button automation. It waits for active voice controls or a bounded timeout before opening MCP, and checks for Stop Server before pressing Start Server. No Shizuku permission is needed.
- **Without Accessibility** uses ChatGPT assistant intents and the voice link. Start Shizuku and authorize Dasha for automatic status checks and server startup. Dasha checks the two apps’ foreground services and uses the [MCP project's ADB start activity](https://github.com/danielealbano/android-remote-control-mcp/blob/main/app/src/main/AndroidManifest.xml) for a stopped server. Without Shizuku, Dasha requests voice and offers manual MCP access from the notification. A running service does not confirm voice audio or tunnel connectivity. ChatGPT entry points and service names can vary by version.
- The Accessibility button on the main screen and battery test opens Android settings for enabling Dasha. When connected, Dasha can disable its own service on request. With the service off, voice launch uses the direct route and keeps the selected startup priority. The MCP app has separate permissions for controlling the phone. Allow notifications for tray controls and enable background conversations in ChatGPT to continue talking while another app is open.

## Silent battery experiment on Android 14+

Long-press Dasha and choose **Заряд в чате**, or use that button in the tray menu. This entry point supports two modes and uses neither Shizuku nor MCP. Voice input and playback belong to ChatGPT. The bridge has no microphone, speech engine, image storage or network transport. Sending messages still uses the normal ChatGPT service.

### Accessibility mode

Open the intended ChatGPT voice conversation with text visible, return to **Заряд в чате**, choose **Через Accessibility без захвата экрана** and enable Dasha's service in Android. The launch button authorizes a single test and brings ChatGPT to the foreground. Leave that conversation visible. The test uses Android accessibility nodes to insert the instruction, check the exact field contents, request sending once and recognize both framed emoji rows in one visible tree. It then repeats the field and send checks for the battery reading. The detector skips editable fields. This mode does not request MediaProjection, use the Dasha keyboard or synthesize speech. A click request cannot confirm delivery.

The accessibility reader links the ChatGPT placeholder to its input field by their bounds, including the separate hint and nested message label seen on Vivo. A Stop control during generation pauses both insertion and sending. The send button may appear only after text is inserted. Recheck the field and the action before each click. A changed window, a draft, password fields, missing text or ambiguous controls can prevent automatic operation. If ChatGPT does not expose a composer, tap the empty field. If the send control is unavailable, inspect the message and send it manually. The test screen shows checks and the last result. The app retains the completion status and count locally without keeping chat text, images or the battery reading.

### Screen capture mode

1. Enable and select the temporary **Даша · заряд** keyboard in Android. Open a voice chat with visible text. Enable automatic insertion and sending on the test screen if desired.
2. Start the three-minute test and share **only the ChatGPT app**. Android lets the user choose the capture target and does not expose its package to the scanner. Screen off, stopping sharing or the notification stop action cancels capture.
3. Focus an empty ChatGPT composer. The keyboard can insert the English instruction once, or use **Вставить запрос**. Send it if still in the field. Keep both rows of squares visible. The unframed prompt and other sessions must not trigger a response.
4. A matching frame stops capture immediately and allows three more minutes for transfer. The test screen shows how many frames were checked, whether the window is hidden and the furthest recognition stage reached. Only the battery percentage is available. If focus changed, tap the composer and use **Вставить заряд**. Automatic sending requires an unchanged field, an explicit IME send action and a matching editor session. Check delivery in the chat. The keyboard never synthesizes Enter. A copy button on the test screen is available for manual transfer with any keyboard.
5. Restore the normal keyboard. Repeat with a draft, a changed color, one missing row and a locked screen to check rejection. Live rendering, keyboard focus and actual speech still need verification on the target device.

Each challenge contains a random 24-bit value followed by CRC-8/SMBUS. Each pair of bits maps to red, blue, green or yellow, most significant pair first. ChatGPT copies two rows of eight squares and frames each with purple at both ends. Dasha samples the RGBA image locally and verifies both rows, the current challenge and checksum. This detects transcription errors and accidental reuse. It cannot authenticate the source of a displayed image. Only the single battery query is supported.

## Build and publish

Before **every build**, read the current `APK_VPS_UPLOAD.md` in `oddsouls/myapk` in full and follow it exactly. The local checkout is at `/home/osa/u/myapk`. See AGENTS.md. Complete SSH preflight, previous release comparison and signing checks before assigning the next unused version code.

Dasha uses package `com.oddsouls.dasha` on Android 8.0 and later. The current signing certificate SHA-256 is `158ebf79c46a674bd83f298c12e8d69952a12b1d1f94e7c6a74800e53edb4658`, verified against release dasha-f45c75bd6079. The old branch asset v4 has a different signer. Never uninstall an existing app automatically or regenerate the signing key.

Use JDK 17, Gradle 8.13 or compatible, SDK 36 and build-tools 35.0.0. The workstation key and password are stored privately under `~/.local/share/dasha-signing`. External signing uses DASHA_KEYSTORE, DASHA_KEYSTORE_PASSWORD, DASHA_KEY_ALIAS and DASHA_KEY_PASSWORD. Keep all credentials outside Git.

Run `bash build.sh` for the signed release. After checking SSH and signatures, the script increments the highest assigned integer from Gradle, local release APKs and the published APK by one. Settings, Android's version name and the APK filename use that number. Keep the assigned number in Gradle even after a failed build. For CI, supply the expected next number and record any unpublished CI assignment in Gradle before another build.

Run `bash build-and-publish.sh` to publish the already built APK over SSH. It checks the package, version and signer and verifies both files in the Dasha directory on VDSina. To retry a transfer use the same verified file without rebuilding.

## Device test

On Vivo X300, test both modes with voice and MCP stopped and already running. Check the notification, tile and persisted mode after restarting. See TODO.md for the device checklist.
