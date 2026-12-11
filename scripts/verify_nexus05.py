#!/usr/bin/env python3
"""Static contract checks for NEXUS AI 0.5.0."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

checks = {
    "engine captures native initialization failures": "catch (e: Throwable)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/java/com/arm/aichat/internal/InferenceEngineImpl.kt"),
    "engine can reset chat without unloading model": "resetConversation(systemPrompt: String)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/java/com/arm/aichat/InferenceEngine.kt"),
    "partial native context cleanup is null-safe": "if (g_context != nullptr)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/cpp/ai_chat.cpp"),
    "partial native model cleanup is null-safe": "if (g_model != nullptr)" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/cpp/ai_chat.cpp"),
    "generation limit uses remaining requested tokens": "stop_generation_position = current_position + n_predict" in read("third_party/llama.cpp/examples/llama.android/lib/src/main/cpp/ai_chat.cpp"),
    "GGUF import validates magic": '== "GGUF"' in read("app/src/main/java/ai/nexus/local/MainActivity.kt"),
    "GGUF import uses staging file": 'import-${UUID.randomUUID()}.part' in read("app/src/main/java/ai/nexus/local/MainActivity.kt"),
    "model path is persisted": 'putString("model_path", modelPath)' in read("app/src/main/java/ai/nexus/local/MainActivity.kt"),
    "recent chat history is queried": "getRecent(conversationId, 12)" in read("app/src/main/java/ai/nexus/local/MainActivity.kt"),
    "voice conversation auto-listens after TTS": "if (voiceConversationActive) beginVoiceTurn()" in read("app/src/main/java/ai/nexus/local/MainActivity.kt"),
    "version is 0.5.0": 'versionName = "0.5.0"' in read("app/build.gradle.kts"),
}

for label, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {label}")

if not all(checks.values()):
    raise SystemExit(1)
print(f"{len(checks)}/{len(checks)} NEXUS 0.5 checks passed")
