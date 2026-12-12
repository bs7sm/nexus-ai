# NEXUS AI 0.5.0 — Local Android Assistant

Android-first, local-first assistant built with Kotlin, Jetpack Compose, Room, and llama.cpp.

## Runtime
- GGUF model files are imported into the app's private storage; model weights are not bundled in this source archive.
- Model imports are staged, checked for the GGUF file signature, and only promoted after a complete copy.
- The last successfully loaded model path is restored on app launch.
- Native model-load failures release partially allocated llama.cpp resources so another import can be attempted.
- Recent messages from the selected Room conversation are restored into the model's system context.
- The chat context is reset when switching conversations, without unloading model weights.

## Voice status
The current source still uses Android's on-device SpeechRecognizer and TextToSpeech interfaces. Arabic offline recognition and Arabic offline synthesis depend on compatible voice packages installed on the device; this release does not bundle dedicated Arabic ASR/TTS model weights and does not claim a fully self-contained Arabic voice-call experience.

## Build
Use the included GitHub Actions workflow or Android Studio with JDK 17, Android SDK 35, NDK 29.0.13113456, and CMake 3.31.6.

Run repository checks:
```bash
python3 scripts/verify_sprint1.py
```


## Arabic offline voice (0.6.0)

NEXUS AI now bundles an offline Arabic speech path in the APK build:

- Moonshine v2 Arabic base for speech recognition.
- Supertonic 3 int8 for Arabic speech synthesis.
- Hands-free listen → transcribe → local GGUF response → speak → listen loop.

GitHub Actions downloads the model archives and packages their weights into the APK. No Android Arabic speech pack or runtime network connection is required for the voice feature after installation. The GGUF chat model is still imported separately. See `docs/ARABIC_VOICE_0.6.md` for model details and limitations.


## NEXUS AI 0.7.0 — single-APK offline bundle

- The Qwen2.5-0.5B-Instruct Q4_K_M GGUF model is downloaded and checksum-verified during CI, then packaged inside the APK under `assets/models/`.
- On first launch, the app copies the bundled model into its private app storage and loads it automatically. No model picker, user import, or runtime model download is provided.
- Arabic Moonshine ASR and Supertonic TTS assets continue to be bundled during CI.
- About screen attribution: creator/developer `bs7sm`; copyright `© 2026 NEXUS AI`.
- The APK is expected to be large (the GGUF alone is about 491 MB, in addition to audio models and native libraries). First launch needs sufficient free internal storage for the APK plus the private model copy.
