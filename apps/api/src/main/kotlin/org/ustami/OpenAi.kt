package org.ustami

import java.time.Duration
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

data class Usage(val input: Long, val output: Long)

/** The model's answer. The cost is known even when the answer itself is unusable. */
data class AiReply(val json: JsonNode?, val usage: Usage?, val error: String?)

data class AiRequest(val operation: String, val instructions: String, val input: Any, val schema: Map<String, Any>,
                     val maxOutputTokens: Int, /** How long a reasoning model thinks, null for its default. */ val effort: String? = null)

/** The provider rejected the request before generation, so there is no charge. */
class AiRejected(message: String) : RuntimeException(message)
class AiUncertain(message: String) : RuntimeException(message)

@Component
class OpenAi(
    @Value("\${USTAMI_AI_ENDPOINT:https://api.openai.com/v1/responses}") private val endpoint: String,
    @Value("\${OPENAI_API_KEY:\${USTAMI_AI_KEY:}}") private val key: String,
    @Value("\${USTAMI_AI_MODEL:gpt-6-luna}") val model: String,
    @Value("\${ustami.ai.timeout:75s}") timeout: Duration,
    private val json: ObjectMapper,
) {
    val configured: Boolean get() = endpoint.isNotBlank() && key.isNotBlank() && model.isNotBlank()
    private val http = RestClient.builder().requestFactory(JdkClientHttpRequestFactory(
        java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build(),
    ).apply { setReadTimeout(timeout) }).build()

    fun input(request: AiRequest): Map<String, Any> = mapOf(
        "model" to model,
        "instructions" to request.instructions,
        "input" to request.input,
        "text" to mapOf("format" to mapOf("type" to "json_schema", "name" to request.operation, "strict" to true, "schema" to request.schema)),
    ) + (request.effort?.let { mapOf("reasoning" to mapOf("effort" to it)) } ?: emptyMap())

    fun count(input: Map<String, Any>): Long {
        val count = post(endpoint.trimEnd('/') + "/input_tokens", input).path("input_tokens")
        check(count.isIntegralNumber && count.asLong() in 1..Int.MAX_VALUE.toLong())
        return count.asLong()
    }

    fun send(input: Map<String, Any>, maxOutputTokens: Int): AiReply {
        val root = post(endpoint, input + mapOf("store" to false, "max_output_tokens" to maxOutputTokens))
        val usage = root.path("usage").let { node ->
            if (node.path("input_tokens").isIntegralNumber && node.path("output_tokens").isIntegralNumber)
                Usage(node.path("input_tokens").asLong(), node.path("output_tokens").asLong()) else null
        }
        val content = root.path("output").values().filter { it.path("type").asString("") == "message" }.flatMap { it.path("content").values() }
        val text = content.filter { it.path("type").asString("") == "output_text" }.joinToString("") { it.path("text").asString("") }
        val error = when {
            root.path("status").asString("") != "completed" -> root.path("incomplete_details").path("reason").asString("incomplete")
            content.any { it.path("type").asString("") == "refusal" } -> "refusal"
            text.isBlank() -> "empty"
            else -> null
        }
        if (error != null) return AiReply(null, usage, error)
        val parsed = runCatching { json.readTree(text) }.getOrNull() ?: return AiReply(null, usage, "invalid_json")
        return AiReply(parsed, usage, null)
    }

    private fun post(url: String, body: Map<String, Any>): JsonNode {
        val raw = try {
            http.post().uri(url).headers { it.setBearerAuth(key) }
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(json.writeValueAsString(body)).retrieve().body(String::class.java)
        } catch (error: RestClientResponseException) {
            val status = error.statusCode.value()
            if (status in setOf(400, 401, 403, 404, 422, 429)) throw AiRejected("http_$status")
            throw AiUncertain("http_$status")
        }
        return json.readTree(checkNotNull(raw))
    }
}

fun obj(vararg properties: Pair<String, Any>): Map<String, Any> = mapOf("type" to "object", "properties" to mapOf(*properties),
    "required" to properties.map { it.first }, "additionalProperties" to false)
val string: Map<String, Any> = mapOf("type" to "string")
val stringOrNull: Map<String, Any> = mapOf("type" to listOf("string", "null"))
fun oneOf(values: List<String?>): Map<String, Any> = mapOf("type" to if (null in values) listOf("string", "null") else "string", "enum" to values)
fun listOfSchema(items: Map<String, Any>, size: IntRange? = null): Map<String, Any> =
    mapOf("type" to "array", "items" to items) + (size?.let { mapOf("minItems" to it.first, "maxItems" to it.last) } ?: emptyMap())
