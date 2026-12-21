# Dasha

Minimal Android launcher that hands off directly to the official ChatGPT app's voice-mode link. No account credentials, network permissions, microphone access, or background services of its own.

## Build and publish

Run `bash build.sh` with JDK 17+ and Android SDK platform 34 or 35 plus build-tools installed. The resulting signed debug APK is written to `assets/Dasha.apk`. To publish it, run `git add assets/Dasha.apk && git commit -m 'Build Dasha APK' && git push`.

The voice launch must be verified on the Vivo X300 after the current voice conversation ends. The link is a compatibility entry point, not a guarantee of future ChatGPT behavior.

## Device test

Install `assets/Dasha.apk`, finish any active ChatGPT voice session, then launch Даша. Verify that audio starts without tapping the ChatGPT voice control. If successful, configure BlueAI to launch Даша (`com.oddsouls.dasha`).

The app has an original illustrated launcher icon and Russian label Даша. It does not start AAR; AAR must be separately running if phone control is desired.
