# NEXUS AI 0.5.0 — Engine and model-import stabilization

## Included
- Native initialization errors are captured as an explicit engine error state, including linkage errors.
- Partial llama.cpp model/context/sampler allocations are released safely after failed loads.
- Failed model loads return the engine to an initialized state when native initialization succeeded, allowing retry without reinstalling the app.
- GGUF import is copied to a temporary file, checked for a valid `GGUF` header and non-truncated size, then atomically renamed.
- The last successfully loaded model path is persisted and restored after restart.
- The model provider reports distinct model-open and context-allocation failures.
- Conversation context can be reset without unloading model weights, and the app restores up to 12 recent messages from the selected conversation.
- Fixed token-limit accounting after prompt truncation and bounded generation to the requested token count.
- Added a turn-based voice conversation session: it listens, sends speech to the local LLM, speaks the answer, then listens again; tapping the call control during speech interrupts the answer.
- Version bumped to 0.5.0 (versionCode 5).

## Not included / not yet verified
- No APK build was run in this editing environment because Android SDK/Gradle are not installed here.
- No device runtime test has been run on the Galaxy S21 Ultra.
- Arabic voice remains dependent on Android-provided offline speech packages. A self-contained voice conversation requires integrating and packaging dedicated Arabic ASR and TTS engines/models; it is not represented as complete in this release.
- GGUF model weights remain external to the APK.

## Required acceptance test on device
1. Import the known Qwen2.5-0.5B-Instruct Q4_K_M GGUF file.
2. Confirm the status reaches `النموذج المحلي جاهز`.
3. Send a short Arabic prompt and verify a non-empty generated answer.
4. Force-close and reopen; verify the model restores without re-import.
5. Switch conversations; verify the previous conversation does not leak into the new context.
6. Try importing a non-GGUF file; verify it is rejected before replacing the current model.
