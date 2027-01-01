package org.ustami

import java.time.Duration
import java.time.LocalDate
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

/** Delivers administrator notifications separately from learner requests. */
@Component
class Alerts(private val db: JdbcClient,
             @Value("\${USTAMI_TELEGRAM_TOKEN:}") private val token: String,
             @Value("\${USTAMI_TELEGRAM_CHAT:}") private val chat: String,
             @Value("\${USTAMI_ENVIRONMENT:local}") private val environment: String,
             @Value("\${USTAMI_TELEGRAM_API:https://api.telegram.org}") private val api: String) {
    val configured: Boolean get() = token.isNotBlank() && chat.isNotBlank()
    private val log = LoggerFactory.getLogger(javaClass)
    private val http = RestClient.builder().requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(Duration.ofSeconds(10)) }).build()

    @Scheduled(fixedDelayString = "\${ustami.alerts.interval:60s}")
    fun deliver() {
        if (!configured) return
        val pending = db.sql("select kind, day, body from admin_alert where sent_at is null and attempts<20 order by created_at")
            .query { rs, _ -> Triple(rs.getString(1), rs.getObject(2, LocalDate::class.java), rs.getString(3)) }.list()
        for ((kind, day, body) in pending) {
            // The request address contains the bot token, so only the error type goes to the log.
            val sent = runCatching {
                http.post().uri("$api/bot$token/sendMessage").contentType(MediaType.APPLICATION_JSON)
                    .body(mapOf("chat_id" to chat, "text" to "Ustami, $environment. $body")).retrieve().toBodilessEntity()
            }.onFailure { log.warn("Alert {} not delivered: {}", kind, it.javaClass.simpleName) }.isSuccess
            db.sql("update admin_alert set attempts=attempts+1, sent_at=case when :sent then now() end where kind=:kind and day=:day")
                .param("sent", sent).param("kind", kind).param("day", day).update()
        }
    }
}
