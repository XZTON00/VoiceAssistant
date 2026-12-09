# Voice Assistant (Gemini + ElevenLabs)

Native Android app. Speak -> Gemini answers -> ElevenLabs speaks it.

## Build the APK with GitHub
1. Create a new GitHub repo and upload everything in this folder (keep the `.github` folder).
2. Open the **Actions** tab -> **Build APK** -> **Run workflow** (it also runs on every push).
3. When it finishes, open the run and download **VoiceAssistant-APK** under Artifacts.
4. Unzip it, copy `app-debug.apk` to your phone, and install (allow "install unknown apps").

## First launch
Open Settings in the app and paste your Gemini key (aistudio.google.com) and ElevenLabs key.
Without an ElevenLabs key it uses the phone's own voice.
