# ST STUDIO

Native Android vocal recording app built with Kotlin (no WebView).

## Included in this build
- Mono 44.1 kHz microphone recording to WAV.
- Real-time audio monitoring (use headphones).
- Input gain control.
- Real-time tone filter, echo, simple reverb, and compressor.
- Local recording storage inside the app's Music folder.
- GitHub Actions debug APK build.

## Important: AutoTune
A real AutoTune requires pitch detection, musical key/scale correction, and a low-latency pitch-shifting engine. That DSP is not implemented or validated in this version, so this build does **not** claim to provide working AutoTune yet. The voice preset selector is currently a selector only, not a set of mastered vocal chains.

## Build and install
Push to `main` or run **Build Android APK** in GitHub Actions. Download the `ST-STUDIO-debug-apk` artifact and install `app-debug.apk`. Minimum Android version: 8.0 (API 26).

## Device testing
This source has not yet been verified on a physical Android phone. Microphone permission is required. Headphones are recommended to avoid feedback.
