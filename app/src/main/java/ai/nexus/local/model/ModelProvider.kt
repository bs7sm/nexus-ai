package ai.nexus.local.model
/** Local inference boundary. Remote endpoints are not supported in Sprint 1. */
interface ModelProvider {
    val id: String
    suspend fun generate(prompt: String, maxTokens: Int = 256): ModelResponse
}
data class ModelResponse(val text: String, val modelId: String, val isMock: Boolean)
