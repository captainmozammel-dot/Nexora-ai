# Nexora AI — live Android chat app (v1.1)

Kotlin + Jetpack Compose chat app with **streaming Gemini replies**, voice input, saved history,
and an in-app settings screen. Default model: `gemini-3.8-flash`.

## Get an installable APK (no Android Studio needed)
1. Push this folder to a new GitHub repository.
2. Actions tab -> **Build APK** -> **Run workflow**.
3. Download the `NexoraAI-debug-apk` artifact, unzip, and install `app-debug.apk` on your phone
   (allow "install unknown apps" when prompted).

## Or build locally
JDK 17 + Android SDK (Android Studio installs both): `./gradlew assembleDebug`
-> `app/build/outputs/apk/debug/app-debug.apk`

## Go live (30 seconds)
1. Create a key at https://aistudio.google.com/app/apikey
2. Open the app -> gear icon -> paste the key -> **Save**. Start chatting.

The key is stored privately on the device (backup disabled) and sent only to Google, in a request
header. No rebuild needed. Optionally, you can bake a key in at build time with `GEMINI_API_KEY=...`
in `local.properties` or a GitHub secret of the same name (in-app key takes priority).

## Features
- Token-by-token streaming, **Stop** button, auto-scroll, selectable text
- Voice input (system speech recognizer), chat history saved between launches
- Model name editable in Settings (so future model changes need no update)
- Friendly errors: bad key, wrong model, rate limit, offline, safety block

## Notes
- `gemini-2.0-flash` (used by the original starter) was shut down June 1, 2026; Gemini 3 models
  ignore sampling settings such as temperature, so the app no longer sends them.
- For a **public release**, don't ship a shared API key in the APK; route requests through your own
  authenticated backend with rate limits, and add a privacy policy.
- Not implemented: image upload, accounts/sync, Markdown rendering.
