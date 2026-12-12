NEXUS AI 0.6 Arabic voice compile fix

Replace:
app/src/main/java/ai/nexus/local/voice/ArabicVoiceEngine.kt

with the file at the same path in this archive.

This targets sherpa-onnx v2.0.4 Java API:
- Uses Builder APIs.
- Uses filesystem model paths (copies bundled assets to app-private filesDir).
- Uses OfflineRecognizer(config) and OfflineTts(config).
- Uses GenerationConfig setters.

Then run the existing GitHub Actions workflow or:
gradle --no-daemon testDebugUnitTest assembleDebug

Important:
This is a source correction, not a verified APK. The Android build still needs to run.
