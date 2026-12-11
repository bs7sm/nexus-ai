package ai.nexus.local.model

import android.content.Context
import android.util.Log
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException

/** Local GGUF inference backed by the llama.cpp Android engine. */
class LlamaCppModelProvider(context: Context) : ModelProvider {
    override val id: String = "llama.cpp-local"
    private val engine = AiChat.getInferenceEngine(context.applicationContext)
    @Volatile private var ready = false

    val isReady: Boolean get() = ready

    suspend fun loadModel(modelPath: String) {
        val initState = withTimeout(120_000) {
            engine.state.first {
                it is InferenceEngine.State.Initialized ||
                    it is InferenceEngine.State.Error
            }
        }
        if (initState is InferenceEngine.State.Error) {
            throw IllegalStateException(
                "فشل تشغيل مكتبة الذكاء الاصطناعي الأصلية: ${initState.exception.message}",
                initState.exception
            )
        }

        val model = File(modelPath)
        if (!model.isFile || !model.canRead()) throw IOException("ملف النموذج غير قابل للقراءة")
        if (model.length() < 1_000_000L) throw IOException("حجم الملف صغير جداً ولا يبدو نموذج GGUF صالحاً")
        model.inputStream().use { input ->
            val magic = ByteArray(4)
            if (input.read(magic) != 4 || String(magic, Charsets.US_ASCII) != "GGUF") {
                throw IOException("الملف المحدد ليس ملف GGUF صالحاً")
            }
        }

        ready = false
        val current = engine.state.value
        if (current is InferenceEngine.State.ModelReady || current is InferenceEngine.State.Error) {
            engine.cleanUp()
        }
        try {
            engine.loadModel(model.absolutePath)
            engine.setSystemPrompt(BASE_SYSTEM_PROMPT)
            ready = true
            Log.i("NEXUS", "GGUF model ready: ${model.name} (${model.length()} bytes)")
        } catch (e: Exception) {
            ready = false
            if (engine.state.value is InferenceEngine.State.Error) {
                runCatching { engine.cleanUp() }
                    .onFailure { Log.e("NEXUS", "Failed to recover engine after model error", it) }
            }
            Log.e("NEXUS", "GGUF model load failed: ${model.absolutePath}", e)
            throw e
        }
    }

    /** Rebuilds the native chat context for the selected Room conversation. */
    suspend fun restoreConversation(history: List<Pair<String, String>>) {
        check(ready) { "لا يوجد نموذج محمّل" }
        val recent = history.takeLast(12).joinToString("\n") { (role, text) ->
            val label = if (role == "assistant") "NEXUS" else "المستخدم"
            "$label: ${text.take(1200)}"
        }
        val prompt = if (recent.isBlank()) BASE_SYSTEM_PROMPT else
            "$BASE_SYSTEM_PROMPT\n\nسياق المحادثة السابقة، استخدمه لفهم المتابعة ولا تعِد كتابته:\n$recent"
        try {
            engine.resetConversation(prompt)
        } catch (e: Exception) {
            ready = false
            runCatching { engine.cleanUp() }
            throw e
        }
    }

    override suspend fun generate(prompt: String, maxTokens: Int): ModelResponse {
        check(ready && engine.state.value is InferenceEngine.State.ModelReady) {
            "محرك الذكاء الاصطناعي غير جاهز. أعد تحميل النموذج من الإعدادات."
        }
        try {
            val answer = engine.sendUserPrompt(prompt, maxTokens.coerceIn(32, 384)).toList().joinToString("").trim()
            if (answer.isBlank()) throw IOException("لم يُنتج النموذج أي نص. تحقق من توافق ملف GGUF أو الذاكرة المتاحة.")
            return ModelResponse(answer, id, isMock = false)
        } catch (e: Exception) {
            if (engine.state.value is InferenceEngine.State.Error) {
                ready = false
                runCatching { engine.cleanUp() }
            }
            throw e
        }
    }

    companion object {
        private const val BASE_SYSTEM_PROMPT =
            "أنت NEXUS AI، مساعد عربي محلي يعمل دون إنترنت. أجب بوضوح وصدق وبأسلوب طبيعي. " +
                "استفد من سياق المحادثة السابقة عند توفره، ولا تدّع تنفيذ إجراء لم تنفذه."
    }
}
