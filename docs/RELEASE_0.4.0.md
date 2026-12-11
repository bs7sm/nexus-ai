# NEXUS AI 0.4.0 — update notes

## Included
- Persistent dark/light appearance preference.
- Conversation history remains stored in Room; recent conversation is selected on launch.
- Previously imported GGUF model is restored automatically when the app starts.
- Arabic voice dictation uses Android's on-device SpeechRecognizer only. It does not fall back to a network recognizer.
- Assistant replies can be read aloud only when the device has an installed Arabic TTS voice that does not require a network connection.
- Clear status messages are shown when local Arabic speech packs are unavailable.
- Improved chat error handling and model import/status feedback.
- Microphone permission is requested only when the user taps the microphone.

## Important limitations
- Arabic offline speech recognition and offline Arabic TTS depend on compatible language packs installed on the Android device. They are not bundled in this APK and availability varies by device/ROM.
- The GGUF language model is still imported separately by the user. It is not embedded in the APK.
- Android build/installation must still be verified by GitHub Actions or an Android SDK build environment. The repository contract checks pass, but this container does not have an Android SDK/Gradle installation to produce or certify an APK.
