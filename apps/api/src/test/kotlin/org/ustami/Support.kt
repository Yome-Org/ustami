package org.ustami

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.postgresql.PostgreSQLContainer
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** The database runs in a container: tests never touch the developer's local data. */
val postgres: PostgreSQLContainer by lazy { PostgreSQLContainer("postgres:17-alpine").also { it.start() } }

/** The model, the voice and Telegram in one test server. Each test sets the answer. */
object Provider {
    val json = ObjectMapper()
    val requests = CopyOnWriteArrayList<JsonNode>()
    val countRequests = CopyOnWriteArrayList<JsonNode>()
    val messages = CopyOnWriteArrayList<String>()
    val mails = CopyOnWriteArrayList<JsonNode>()
    /** Texts sent to the voice, and how many times its access token was requested. */
    val speeches = CopyOnWriteArrayList<String>()
    val tokens = CopyOnWriteArrayList<String>()
    @Volatile var speechStatus = 200
    @Volatile var mailStatus = 200
    @Volatile var delayMs = 0L
    @Volatile var status = 200
    @Volatile var countStatus = 200
    /** Runs before the tokens of a request are counted. */
    @Volatile var beforeCount: () -> Unit = {}
    @Volatile var inputTokens = 1_000
    @Volatile var reply: (JsonNode) -> Map<String, Any?> = ::good

    fun reset() { requests.clear(); countRequests.clear(); messages.clear(); mails.clear(); speeches.clear(); speechStatus = 200; mailStatus = 200; delayMs = 0; status = 200; countStatus = 200; beforeCount = {}; inputTokens = 1_000; reply = ::good }

    fun answer(payload: Any, input: Int = 1_000, output: Int = 2_000): Map<String, Any?> = mapOf("status" to "completed",
        "output" to listOf(mapOf("type" to "reasoning", "summary" to emptyList<Any>()),
            mapOf("type" to "message", "role" to "assistant", "content" to listOf(mapOf("type" to "output_text", "text" to json.writeValueAsString(payload))))),
        "usage" to mapOf("input_tokens" to input, "output_tokens" to output))

    fun good(request: JsonNode): Map<String, Any?> {
        val format = request.path("text").path("format")
        if (format.path("name").asString() == "phrase_cards")
            return answer(mapOf("cards" to json.readTree(request.path("input").asString()).path("phrases").values().map { phraseCard(it.asString()) }))
        if (format.path("name").asString() == "writing_ocr") return answer(mapOf("text" to "Liebe Nora, danke."))
        val points = json.readTree(request.path("input").asString()).path("points").size()
        return answer(buildMap {
            put("summary", "The letter is clear.")
            put("points", List(points) { mapOf("covered" to true, "quote" to null) })
            put("errors", listOf(mapOf("quote" to "weil ich muss arbeiten", "correction" to "weil ich arbeiten muss", "skill" to "verb_order", "explanation" to "The verb goes last.")))
            if (format.path("schema").path("properties").has("focus"))
                put("focus", mapOf("status" to "repeated", "quote" to "weil ich muss arbeiten", "comment" to "The mistake came back."))
            if (format.path("schema").path("properties").has("grades")) {
                put("topic", mapOf("reason" to "It answers the task.", "status" to "met"))
                // The letter of the tests has no closing.
                put("greeting", "Hallo")
                put("closing", null)
                put("grades", mapOf("schreiben_design" to mapOf("reason" to "Clear and friendly.", "quote" to "Hallo", "grade" to "A"),
                    "schreiben_accuracy" to mapOf("reason" to "The verb is in the wrong place.", "quote" to "weil ich muss arbeiten", "grade" to "B")))
            }
        })
    }

    /** A card as the model writes it. It does not know "xyzzy". */
    fun phraseCard(phrase: String): Map<String, Any?> = mapOf("known" to (phrase != "xyzzy"), "phrase" to phrase, "cases" to listOf(mapOf("word" to phrase, "case" to "Akkusativ")), "meaning" to "meaning of $phrase",
        "usage" to "Used every day.", "level" to "B1", "question" to mapOf("text" to "Beispiel mit [$phrase].", "translation" to "Example with $phrase.", "wrong" to null),
        "second_example" to mapOf("text" to "Noch einmal $phrase.", "translation" to "Once more $phrase."),
        "forms" to null, "related" to emptyList<Any>(), "mistake" to null, "colloquial" to mapOf("text" to "$phrase, ne?", "note" to "Among friends"))

    /** A throwaway key: the server signs its token request with it. */
    val speechCredentials: String by lazy {
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private
        Base64.getEncoder().encodeToString(json.writeValueAsBytes(mapOf("client_email" to "speech@example.org", "token_uri" to "$address/token",
            "private_key" to "-----BEGIN PRIVATE KEY-----\n${Base64.getMimeEncoder().encodeToString(key.encoded)}\n-----END PRIVATE KEY-----\n")))
    }

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 100).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/v1/responses/input_tokens") { exchange ->
            countRequests.add(json.readTree(exchange.requestBody.readAllBytes()))
            beforeCount()
            val body = json.writeValueAsBytes(mapOf("input_tokens" to inputTokens))
            exchange.sendResponseHeaders(countStatus, body.size.toLong()); exchange.responseBody.use { it.write(body) }
        }
        createContext("/v1/responses") { exchange ->
            val request = json.readTree(exchange.requestBody.readAllBytes())
            requests.add(request)
            Thread.sleep(delayMs)
            val body = if (status == 200) json.writeValueAsBytes(reply(request)) else "{}".toByteArray()
            exchange.responseHeaders.set("Content-Type", "application/json")
            runCatching { exchange.sendResponseHeaders(status, body.size.toLong()); exchange.responseBody.use { it.write(body) } }
        }
        createContext("/emails") { exchange ->
            mails.add(json.readTree(exchange.requestBody.readAllBytes()))
            val known = exchange.requestHeaders.getFirst("Authorization") == "Bearer mail-key" && exchange.requestHeaders.getFirst("User-Agent") == "ustami-api"
            val body = (if (mailStatus == 200) """{"id":"1"}""" else """{"name":"validation_error","message":"learner@example.org is refused"}""").toByteArray()
            exchange.sendResponseHeaders(if (known) mailStatus else 403, body.size.toLong()); exchange.responseBody.use { it.write(body) }
        }
        createContext("/token") { exchange ->
            tokens.add(String(exchange.requestBody.readAllBytes()))
            val body = """{"access_token":"voice-token","expires_in":3600}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong()); exchange.responseBody.use { it.write(body) }
        }
        createContext("/speech") { exchange ->
            val text = json.readTree(exchange.requestBody.readAllBytes()).path("input").path("text").asString()
            speeches.add(text)
            val known = exchange.requestHeaders.getFirst("Authorization") == "Bearer voice-token"
            val body = json.writeValueAsBytes(mapOf("audioContent" to Base64.getEncoder().encodeToString("mp3:$text".toByteArray())))
            exchange.sendResponseHeaders(if (known) speechStatus else 401, body.size.toLong()); exchange.responseBody.use { it.write(body) }
        }
        createContext("/bot") { exchange ->
            messages.add(String(exchange.requestBody.readAllBytes()))
            exchange.sendResponseHeaders(200, 2); exchange.responseBody.use { it.write("{}".toByteArray()) }
        }
        start()
    }
    val address = "http://127.0.0.1:${server.address.port}"
}

/** Sends one request twice. The second finishes while the first still waits for its number of tokens. */
fun <T> overtaken(request: () -> T): Pair<T, T> {
    val gate = CountDownLatch(1)
    val counted = CountDownLatch(1)
    val turn = AtomicInteger()
    Provider.beforeCount = { if (turn.getAndIncrement() == 0) { counted.countDown(); gate.await(2, TimeUnit.SECONDS) } }
    val slow = CompletableFuture.supplyAsync(request)
    check(counted.await(5, TimeUnit.SECONDS))
    val fast = try { request() } finally { gate.countDown() }
    return fast to slow.join()
}

data class Reply(val status: Int, val body: JsonNode) {
    val code: String get() = body.path("code").asString("")
}

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = ["ustami.ai.parallel-calls=40", "ustami.ai.parallel-photos=2", "ustami.ai.timeout=3s", "ustami.alerts.interval=1h",
    "ustami.limits.sessions.requests=1000", "ustami.limits.sessions.window=1h",
    "USTAMI_AGENT_TOKEN=agent", "USTAMI_OWNER_TOKEN=owner", "RESEND_API_KEY=mail-key", "USTAMI_MAIL_FROM=Ustami <login@example.org>", "USTAMI_SUPPORT_EMAIL=support@example.org", "ustami.limits.reports.requests=1000", "ustami.limits.reports.window=1h", "ustami.anki.package-bytes=1000000", "ustami.anki.media-bytes=6000", "ustami.limits.packages.requests=1000", "ustami.limits.packages.window=1h", "OPENAI_API_KEY=key", "USTAMI_TELEGRAM_TOKEN=bot-secret", "USTAMI_TELEGRAM_CHAT=1"])
abstract class ApiTest {
    @LocalServerPort var port = 0
    @Autowired lateinit var db: JdbcClient
    private val json = ObjectMapper()
    private val http = HttpClient.newHttpClient()

    companion object {
        @JvmStatic @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { postgres.jdbcUrl }
            registry.add("spring.datasource.username") { postgres.username }
            registry.add("spring.datasource.password") { postgres.password }
            registry.add("USTAMI_AI_ENDPOINT") { Provider.address + "/v1/responses" }
            registry.add("USTAMI_MAIL_ENDPOINT") { Provider.address + "/emails" }
            registry.add("ustami.speech.endpoint") { Provider.address + "/speech" }
            registry.add("ustami.speech.credentials") { Provider.speechCredentials }
            registry.add("ustami.speech.monthly-characters") { 200 }
            registry.add("USTAMI_TELEGRAM_API") { Provider.address }
        }
    }

    fun call(method: String, path: String, token: String? = null, body: Any? = null, language: String? = null, type: String = if (body is ByteArray) "image/jpeg" else "application/json"): Reply {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path"))
        token?.let { request.header("Authorization", "Bearer $it") }
        language?.let { request.header("Accept-Language", it) }
        val bytes = when (body) { null -> ByteArray(0); is ByteArray -> body; else -> json.writeValueAsBytes(body) }
        request.header("Content-Type", type)
        val response = http.send(request.method(method, HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.ofString())
        return Reply(response.statusCode(), json.readTree(response.body().ifBlank { "{}" }))
    }

    /** The body as bytes, for recordings. */
    fun download(path: String, token: String): Pair<Int, ByteArray> =
        http.send(HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).header("Authorization", "Bearer $token").build(), HttpResponse.BodyHandlers.ofByteArray())
            .also { cacheControl = it.headers().firstValue("cache-control").orElse(null) }.let { it.statusCode() to it.body() }
    /** The header of the last download. */
    var cacheControl: String? = null

    fun session(): String = call("POST", "/api/sessions").body.path("token").asString()
    fun start(token: String, mode: String, extra: String = ""): JsonNode =
        call("POST", "/api/attempts?mode=$mode&id=${UUID.randomUUID()}$extra", token).also { check(it.status == 200) { "$mode: $it" } }.body
    fun id(attempt: JsonNode): String = attempt.path("id").asString()
    fun letter(token: String, parent: String? = null, text: String = "Hallo, ich komme später, weil ich muss arbeiten."): JsonNode {
        val attempt = start(token, "schreiben", parent?.let { "&parent=$it" }.orEmpty())
        return call("PUT", "/api/attempts/${id(attempt)}/blocks/0", token, mapOf("writing" to text)).also { check(it.status == 200) { "$it" } }.body
    }
    fun review(token: String, id: String) = call("POST", "/api/attempts/$id/feedback", token)
}
