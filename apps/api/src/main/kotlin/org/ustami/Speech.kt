package org.ustami

import java.net.URI
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Semaphore
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** [credentials] is the JSON key of a Google service account in base64. Without it the device reads the cards. */
@ConfigurationProperties("ustami.speech")
data class SpeechSettings(
    val credentials: String = "",
    val endpoint: String = "https://eu-texttospeech.googleapis.com/v1/text:synthesize",
    /** The texts of a card are spread over the voices, so that the ear does not get used to one. */
    val voices: List<String> = listOf("Aoede", "Charon", "Kore", "Fenrir", "Leda", "Orus", "Zephyr", "Puck").map { "de-DE-Chirp3-HD-$it" },
    /** Half of the free million characters a month, because other projects of the same billing account share it (ADR 0026). */
    val monthlyCharacters: Long = 500_000,
    val learner: Limit = Limit(200, Duration.ofHours(1)),
)

/** Reads the German texts of cards aloud. Every recording is made once and belongs to its note. */
@Component
@EnableConfigurationProperties(SpeechSettings::class)
class Speech(private val db: JdbcClient, private val tx: TransactionTemplate, private val json: ObjectMapper, private val limiter: Limiter,
             private val settings: SpeechSettings) {
    private class Account(val email: String, val key: PrivateKey, val tokenUri: String)
    private class Token(val value: String, val until: Instant)
    private val log = LoggerFactory.getLogger(javaClass)
    private val slots = Semaphore(8)
    private val http = RestClient.builder().requestFactory(JdkClientHttpRequestFactory(
        java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()).apply { setReadTimeout(Duration.ofSeconds(20)) }).build()
    private val account = settings.credentials.takeIf { it.isNotBlank() }?.let { encoded ->
        runCatching { account(json.readTree(Base64.getDecoder().decode(encoded.trim()))) }
            .onFailure { log.error("Speech credentials cannot be read: {}", it.javaClass.simpleName) }.getOrNull()
    }
    private var token: Token? = null
    val configured: Boolean get() = account != null && settings.voices.isNotEmpty()

    /** A text always has the same voice. */
    private fun voice(text: String) = settings.voices[Math.floorMod(text.hashCode(), settings.voices.size)]
    fun hash(text: String) = sha256("${voice(text)}\n$text")

    fun response(learner: UUID, note: UUID, hash: String, texts: List<String>): ResponseEntity<ByteArray> {
        val text = texts.find { hash(it) == hash } ?: missing()
        val body = stored(note, hash) ?: record(learner, note, hash, text)
        // The app keeps the file itself and deletes it with the history. A copy in the cache of the system would stay.
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/mpeg")).cacheControl(CacheControl.noStore()).body(body)
    }

    private fun stored(note: UUID, hash: String): ByteArray? = db.sql("select body from note_audio where note_id=:note and hash=:hash")
        .param("note", note).param("hash", hash).query { rs, _ -> rs.getBytes(1) }.optional().orElse(null)

    private fun record(learner: UUID, note: UUID, hash: String, text: String): ByteArray {
        val account = account ?: throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "speech_unavailable")
        limiter.take("speech:$learner", settings.learner)
        if (!slots.tryAcquire()) throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "speech_busy", OffsetDateTime.now(ZoneOffset.UTC).withNano(0).plusSeconds(5))
        val body = try {
            reserve(text.codePointCount(0, text.length).toLong())
            val reply = http.post().uri(URI(settings.endpoint)).headers { it.setBearerAuth(token(account)) }.contentType(MediaType.APPLICATION_JSON)
                .body(json.writeValueAsString(mapOf("input" to mapOf("text" to text), "voice" to mapOf("languageCode" to voice(text).take(5), "name" to voice(text)),
                    "audioConfig" to mapOf("audioEncoding" to "MP3")))).retrieve().body(String::class.java)
            Base64.getDecoder().decode(json.readTree(checkNotNull(reply)).path("audioContent").asString("")).also { check(it.isNotEmpty()) }
        } catch (error: ApiError) { throw error } catch (error: Exception) {
            // The text of the card must not get into the log.
            count("failures")
            log.warn("Speech failed: {}", (error as? org.springframework.web.client.RestClientResponseException)?.statusCode?.value() ?: error.javaClass.simpleName)
            throw ApiError(HttpStatus.BAD_GATEWAY, "speech_failed")
        } finally { slots.release() }
        count("recordings")
        // The note may have been deleted or edited in the meantime.
        db.sql("insert into note_audio(note_id,hash,body) select id,:hash,:body from note where id=:note on conflict do nothing")
            .param("hash", hash).param("body", body).param("note", note).update()
        return body
    }

    /** Characters count before the request and stay counted after a failure, because the provider may have processed it. */
    private fun reserve(characters: Long) {
        val month = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1)
        val admitted = tx.execute {
            db.sql("""insert into speech_usage(month,characters) select :month,:characters where :characters<=:limit
                on conflict (month) do update set characters=speech_usage.characters+:characters where speech_usage.characters+:characters<=:limit""")
                .param("month", month).param("characters", characters).param("limit", settings.monthlyCharacters).update()
                .also { if (it > 0) count("characters", characters) }
        }
        if (admitted > 0) return
        count("refusals")
        tx.executeWithoutResult {
            db.sql("insert into admin_alert(kind,day,body) values('speech_limit',:month,:body) on conflict do nothing").param("month", month)
                .param("body", "The monthly limit of synthesised speech is used up: ${settings.monthlyCharacters} characters. New texts are read by the voice of the device until ${month.plusMonths(1)} 00:00 UTC.").update()
        }
        throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "speech_monthly_limit", month.plusMonths(1).atStartOfDay().atOffset(ZoneOffset.UTC))
    }

    /** Adds to a counter of the current UTC day. The admin panel shows them, the limit does not depend on them. */
    private fun count(column: String, by: Long = 1) {
        db.sql("insert into speech_day(day,$column) values(:day,:by) on conflict (day) do update set $column=speech_day.$column+:by")
            .param("day", LocalDate.now(ZoneOffset.UTC)).param("by", by).update()
    }

    /** OAuth for a service account: a signed assertion is exchanged for a token that lives for an hour. */
    @Synchronized
    private fun token(account: Account): String {
        token?.takeIf { it.until.isAfter(Instant.now().plusSeconds(60)) }?.let { return it.value }
        val now = Instant.now()
        fun part(value: Any) = Base64.getUrlEncoder().withoutPadding().encodeToString(if (value is ByteArray) value else json.writeValueAsBytes(value))
        val claims = part(mapOf("alg" to "RS256", "typ" to "JWT")) + "." + part(mapOf("iss" to account.email, "aud" to account.tokenUri,
            "scope" to "https://www.googleapis.com/auth/cloud-platform", "iat" to now.epochSecond, "exp" to now.plusSeconds(3600).epochSecond))
        val signature = Signature.getInstance("SHA256withRSA").run { initSign(account.key); update(claims.toByteArray()); sign() }
        val reply = json.readTree(http.post().uri(URI(account.tokenUri)).contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion=$claims.${part(signature)}").retrieve().body(String::class.java)!!)
        return Token(reply.path("access_token").asString(), now.plusSeconds(reply.path("expires_in").asLong(3600))).also { token = it }.value
    }

    private fun account(node: JsonNode): Account {
        val pem = node.path("private_key").asString().replace(Regex("-----[A-Z ]+-----|\\s"), "")
        return Account(node.path("client_email").asString(), KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem))),
            node.path("token_uri").asString("https://oauth2.googleapis.com/token"))
    }
}
