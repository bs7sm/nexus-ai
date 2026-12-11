package ai.nexus.local.model
class MockModelProvider : ModelProvider {
    override val id = "mock-local-v0"
    override suspend fun generate(prompt: String, maxTokens: Int): ModelResponse {
        val excerpt = prompt.trim().take(120)
        return ModelResponse(
            text = "هذه استجابة اختبار محلية وليست نموذج ذكاء اصطناعي فعلياً. الطلب: $excerpt",
            modelId = id,
            isMock = true
        )
    }
}
