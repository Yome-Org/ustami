package org.ustami

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.net.Inet6Address
import java.net.InetAddress
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import tools.jackson.databind.ObjectMapper

/** Requests per window. Network limits allow for a whole class behind one address. */
data class Limit(val requests: Int, val window: Duration)

@ConfigurationProperties("ustami.limits")
data class LimitSettings(
    val sessions: Limit = Limit(60, Duration.ofHours(1)),
    val attempts: Limit = Limit(300, Duration.ofHours(1)),
    val loginCodes: Limit = Limit(60, Duration.ofHours(1)),
    val logins: Limit = Limit(300, Duration.ofHours(1)),
    val reports: Limit = Limit(10, Duration.ofHours(1)),
    val ai: Limit = Limit(120, Duration.ofHours(1)),
    val analytics: Limit = Limit(120, Duration.ofMinutes(1)),
    /** Imports and exports of decks, which are large. */
    val packages: Limit = Limit(30, Duration.ofHours(1)),
    val other: Limit = Limit(1200, Duration.ofMinutes(1)),
    val learnerAttempts: Limit = Limit(40, Duration.ofHours(1)),
    /** Codes sent to one address. */
    val loginEmail: Limit = Limit(5, Duration.ofHours(1)),
    val jsonBytes: Long = 64 * 1024,
)

/** Token bucket in process memory. The pilot API runs as a single process. */
@Component
@EnableConfigurationProperties(LimitSettings::class)
class Limiter {
    private class Bucket(var tokens: Double, var at: Long)
    private val buckets = ConcurrentHashMap<String, Bucket>()

    fun take(key: String, limit: Limit) {
        val now = System.nanoTime()
        val refill = limit.requests.toDouble() / limit.window.toNanos()
        var wait = 0L
        buckets.compute(key) { _, old ->
            val bucket = old ?: Bucket(limit.requests.toDouble(), now)
            bucket.tokens = minOf(limit.requests.toDouble(), bucket.tokens + (now - bucket.at) * refill)
            bucket.at = now
            if (bucket.tokens >= 1) bucket.tokens -= 1 else wait = ((1 - bucket.tokens) / refill).toLong()
            bucket
        }
        if (wait > 0) throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", OffsetDateTime.now(ZoneOffset.UTC).plusNanos(wait).plusSeconds(1).withNano(0))
    }

    @Scheduled(fixedDelay = 600_000)
    fun forgetIdle() {
        val old = System.nanoTime() - Duration.ofHours(2).toNanos()
        buckets.keys.forEach { key -> buckets.computeIfPresent(key) { _, bucket -> bucket.takeIf { it.at > old } } }
    }
}

@Component
class RequestLimits(private val limiter: Limiter, private val settings: LimitSettings, private val json: ObjectMapper) : OncePerRequestFilter() {
    private val transcriptionPath = Regex("/api/attempts/[^/]+/transcription")

    override fun shouldNotFilter(request: HttpServletRequest) = request.requestURI == "/health"

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        try {
            val path = request.requestURI
            val post = request.method == "POST"
            val (group, limit) = when {
                path.startsWith("/internal/") -> "analytics" to settings.analytics
                post && path == "/api/sessions" -> "sessions" to settings.sessions
                post && path == "/api/login/codes" -> "login-codes" to settings.loginCodes
                post && path == "/api/login" -> "logins" to settings.logins
                post && path == "/api/reports" -> "reports" to settings.reports
                post && path == "/api/attempts" -> "attempts" to settings.attempts
                post && (path.endsWith("/feedback") || path.endsWith("/transcription") || path == "/api/phrases") -> "ai" to settings.ai
                path == "/api/imports" || path == "/api/export" -> "packages" to settings.packages
                else -> "other" to settings.other
            }
            limiter.take("$group:${network(request.remoteAddr)}", limit)
            // Transcription bounds the upload stream and validates the size of each JPEG. An import has a limit of its own.
            if (!(post && (transcriptionPath.matches(path) || path == "/api/imports")) && request.contentType?.startsWith("image/") != true) {
                if (request.contentLengthLong > settings.jsonBytes) throw ApiError(HttpStatus.CONTENT_TOO_LARGE, "body_too_large")
                if (request.getHeader("Transfer-Encoding") != null) throw ApiError(HttpStatus.LENGTH_REQUIRED, "length_required")
            }
        } catch (error: ApiError) {
            response.status = error.status.value()
            response.contentType = "application/json"
            response.writer.write(json.writeValueAsString(error.body()))
            return
        }
        chain.doFilter(request, response)
    }

    /** One IPv6 subscriber usually has a whole /64 network. */
    private fun network(address: String): String = when (val parsed = runCatching { InetAddress.getByName(address) }.getOrNull()) {
        is Inet6Address -> parsed.address.take(8).joinToString("") { "%02x".format(it) }
        else -> address
    }
}
