package ai.nexus.local.model

import android.content.Context
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout

/**
 * Local GGUF inference backed by the official llama.cpp Android sample engine.
 * The GGUF file is imported separately and is never packaged inside the APK.
 */
class LlamaCppModelProvider(context: Context) : ModelProvider {
    override val id: String = "llama.cpp-local"
    private val engine = AiChat.getInferenceEngine(context.applicationContext)
    @Volatile private var ready = false

    val isReady: Boolean get() = ready

    suspend fun loadModel(modelPath: String) {
        withTimeout(60_000) {
            engine.state.first {
                it is InferenceEngine.State.Initialized ||
                    it is InferenceEngine.State.Error
            }
        }.let { state ->
            if (state is InferenceEngine.State.Error) {
                throw IllegalStateException("تعذر تهيئة محرك الذكاء الاصطناعي", state.exception)
            }
        }
        engine.loadModel(modelPath)
        engine.setSystemPrompt(
            "أنت NEXUS AI، مساعد عربي محلي يعمل دون إنترنت. " +
                "أجب بوضوح وصدق، ولا تدّع تنفيذ إجراء لم تنفذه."
        )
        ready = true
    }

    override suspend fun generate(prompt: String, maxTokens: Int): ModelResponse {
        check(ready) { "يرجى تحميل نموذج GGUF أولاً." }
        val answer = engine.sendUserPrompt(prompt, maxTokens.coerceIn(32, 512)).toList().joinToString("")
        return ModelResponse(answer, id, isMock = false)
    }
}
