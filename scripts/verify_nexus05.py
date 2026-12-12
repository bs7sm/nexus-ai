#!/usr/bin/env python3
"""Static contract checks for NEXUS AI 0.7.0 single-APK offline bundle."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

main = read("app/src/main/java/ai/nexus/local/MainActivity.kt")
voice = read("app/src/main/java/ai/nexus/local/voice/ArabicVoiceEngine.kt")
workflow = read(".github/workflows/android.yml")
provider = read("app/src/main/java/ai/nexus/local/model/LlamaCppModelProvider.kt")

checks = {
    "native initialization failures are captured": "catch (e: Throwable)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/java/com/arm/aichat/internal/InferenceEngineImpl.kt"),
    "chat context can be restored": "resetConversation(systemPrompt: String)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/java/com/arm/aichat/InferenceEngine.kt"),
    "native context cleanup is null-safe": "if (g_context != nullptr)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/cpp/ai_chat.cpp"),
    "native model cleanup is null-safe": "if (g_model != nullptr)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/cpp/ai_chat.cpp"),
    "bundled GGUF is copied from APK assets": 'assets.open("models/qwen2.5-0.5b-instruct-q4_k_m.gguf")' in main,
    "bundled GGUF is validated before installation": 'String(magic, Charsets.US_ASCII) == "GGUF"' in main,
    "bundled GGUF uses an atomic staging file": 'qwen-model-${UUID.randomUUID()}.part' in main and 'staging.renameTo(target)' in main,
    "model path is persisted after automatic install": 'putString("model_path", bundledModel.absolutePath)' in main,
    "model picker and import controls are removed": "OpenDocument()" not in main and "اختيار ملف النموذج" not in main and "تغيير نموذج GGUF" not in main,
    "recent chat history is restored": "getRecent(conversationId, 12)" in main,
    "Moonshine Arabic v2 merged decoder is configured": "decoder_model_merged.ort" in voice and "OfflineMoonshineModelConfig.builder()" in voice and ".setMergedDecoder(" in voice,
    "Supertonic 3 Arabic TTS is configured": "sherpa-onnx-supertonic-3-tts-int8-2026-05-11" in voice and 'mapOf("lang" to "ar")' in voice,
    "microphone capture uses AudioRecord": "AudioRecord(" in voice,
    "audio playback uses AudioTrack": "AudioTrack.Builder()" in voice,
    "voice conversation automatically loops": "while (isActive)" in main and "captureAndTranscribe()" in main,
    "Android system speech packages are not used": "SpeechRecognizer" not in main and "TextToSpeech" not in main,
    "CI downloads Moonshine and Supertonic model archives": "moonshine-base-ar-quantized-2026-02-27.tar.bz2" in workflow and "supertonic-3-tts-int8-2026-05-11.tar.bz2" in workflow,
    "sherpa-onnx 2.0.4 is included": "com.github.k2-fsa:sherpa-onnx:v2.0.4" in read("app/build.gradle.kts"),
    "GGUF provider remains real local inference": "engine.sendUserPrompt(prompt, maxTokens.coerceIn(32, 384))" in provider,
    "version is 0.7.0": 'versionName = "0.7.0"' in read("app/build.gradle.kts"),
    "GGUF is not compressed in APK assets": '"gguf"' in read("app/build.gradle.kts"),
    "CI downloads and verifies the embedded GGUF": "qwen2.5-0.5b-instruct-q4_k_m.gguf" in workflow and "sha256sum --check" in workflow,
    "developer attribution is visible": "صاحب الفكرة والمطور: bs7sm" in main,
    "application launcher icon is configured": '@mipmap/ic_launcher' in read("app/src/main/AndroidManifest.xml"),
}

for label, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {label}")

if not all(checks.values()):
    raise SystemExit(1)
print(f"{len(checks)}/{len(checks)} NEXUS 0.7 checks passed")
