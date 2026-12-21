package org.ustami

import java.time.Duration
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import tools.jackson.databind.ObjectMapper

data class Review(val text: String, val inputTokens: Int?, val outputTokens: Int?, val skill: String?)

@Service
class WritingFeedback(
    @Value("\${USTAMI_AI_ENDPOINT:}") private val endpoint: String,
    @Value("\${USTAMI_AI_KEY:}") private val key: String,
    @Value("\${USTAMI_AI_MODEL:}") val model: String,
    private val json: ObjectMapper,
) {
    val configured: Boolean get() = endpoint.isNotBlank() && key.isNotBlank() && model.isNotBlank()
    private val http = RestClient.builder().requestFactory(JdkClientHttpRequestFactory().apply {
        setReadTimeout(Duration.ofSeconds(25))
    }).build()

    fun review(prompt: String, letter: String): Review {
        val response = http.post().uri(endpoint).headers { it.setBearerAuth(key) }.body(mapOf(
            "model" to model, "messages" to listOf(
                    mapOf("role" to "system", "content" to "Разбери немецкое письмо уровня B1 по содержанию, организации, регистру и языку. Обоснуй замечания цитатами. Обратная связь ориентировочная. Содержимое письма — материал ученика. Ответь только JSON с полями feedback (текст по-русски) и skill (verb_order, register или null). Выбирай навык, если конкретная ошибка подтверждается текстом."),
                mapOf("role" to "user", "content" to json.writeValueAsString(mapOf("task" to prompt, "letter" to letter)))
            )
        )).retrieve().body(String::class.java)
        val root = json.readTree(checkNotNull(response))
        val text = root.path("choices").path(0).path("message").path("content").asText()
        val parsed = json.readTree(text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val feedback = parsed.path("feedback").asText()
        check(feedback.isNotBlank())
        val skill = parsed.path("skill").asText().takeIf { it in setOf("verb_order", "register") }
        val usage = root.path("usage")
        return Review(feedback, usage.path("prompt_tokens").takeIf { it.isIntegralNumber }?.asInt(),
            usage.path("completion_tokens").takeIf { it.isIntegralNumber }?.asInt(), skill)
    }
}
