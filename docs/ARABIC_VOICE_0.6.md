# NEXUS AI 0.6.0 — Arabic offline voice

This release adds a fully local speech pipeline to the Android application:

- **ASR:** Moonshine v2 Arabic base, quantized ONNX Runtime files, through sherpa-onnx 2.0.4.
- **TTS:** Supertonic 3 multilingual int8 model, Arabic language code `ar`, through sherpa-onnx 2.0.4.
- **Capture:** Android `AudioRecord` at 16 kHz mono with local silence/turn detection.
- **Playback:** Android `AudioTrack`; no Android Arabic speech package is required.
- **Conversation:** the voice loop transcribes, sends the text to the local GGUF model, speaks the response, then returns to listening.

GitHub Actions downloads the two model archives during the build and packages their required files in `app/src/main/assets/audio_models`. The resulting APK therefore contains the ASR and TTS weights; after installation, the voice path does not download speech models and works offline. The GGUF language model remains separately imported by the user, as before.

The CI workflow is restricted to `arm64-v8a`, matching the current llama.cpp Android build and the target Snapdragon devices. ONNX files are left uncompressed in the APK assets.

Model and runtime references:

- sherpa-onnx Android/JVM dependency: `com.github.k2-fsa:sherpa-onnx:v2.0.4` (JitPack).
- Moonshine Arabic v2 model archive: `sherpa-onnx-moonshine-base-ar-quantized-2026-02-27`.
- Supertonic 3 multilingual int8 model archive: `sherpa-onnx-supertonic-3-tts-int8-2026-05-11` (supports Arabic `ar`).

The APK must be tested on the target phone for recognition accuracy, speech quality, memory pressure, thermal behavior, and interruption behavior. The voice session is hands-free between turns; the on-screen **مقاطعة** control stops current playback and resumes listening. It does not perform full-duplex barge-in while audio is still playing.
