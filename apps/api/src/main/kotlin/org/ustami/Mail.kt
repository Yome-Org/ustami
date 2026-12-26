package org.ustami

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.util.HtmlUtils
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** An email the server can send. [sample] fills the preview in the admin panel. An email to the support team is not [localized]. */
enum class MailTemplate(val id: String, val title: String, val trigger: String, val sample: Map<String, String>, val localized: Boolean = true) {
    LOGIN_CODE("login-code", "Sign-in code", "A learner asks for a code to sign in or to create a profile.",
        mapOf("code" to "482913", "minutes" to LoginCodes.LIFETIME.toMinutes().toString())),
    PROBLEM_REPORT("problem-report", "Problem report", "A learner sends the form Report a problem. It goes to the support address.",
        mapOf("subject" to "Problem report: iOS 0.1.0 (1)", "preheader" to "The recording stops after a few seconds.",
            "message" to "The recording stops after a few seconds.\nI opened Hören 1 and tapped Play.", "email" to "learner@example.org",
            "app" to "iOS 0.1.0 (1)", "device" to "iPhone18,3, iOS 26.1", "app_language" to "English"), localized = false),
}

data class Mail(val language: String, val subject: String, val html: String, val text: String)

/** Builds emails from resources/mail. The admin preview and the real email take the same path. */
@Component
class Mails(private val json: ObjectMapper) {
    private val texts: Map<String, JsonNode> = PathMatchingResourcePatternResolver().getResources("classpath:mail/locales/*.json")
        .associate { it.filename!!.removeSuffix(".json") to it.inputStream.use(json::readTree) }
    private val files = (listOf("layout.html") + MailTemplate.entries.flatMap { listOf("${it.id}.html", "${it.id}.txt") }).associateWith { name ->
        checkNotNull(javaClass.getResourceAsStream("/mail/$name")) { "No mail/$name" }.use { it.readAllBytes().decodeToString() }
    }
    /** English first, it is the source language. */
    val languages: List<String> = texts.keys.sortedBy { if (it == "en") "" else it }

    fun languages(template: MailTemplate): List<String> = if (template.localized) languages else listOf("en")

    /** A language without a translation falls back to English. */
    fun render(template: MailTemplate, language: String, values: Map<String, String>): Mail {
        val known = if (language in texts && template.localized) language else "en"
        val all = texts.getValue(known)
        val strings = all.path(template.id).propertyNames().associateWith { fill(all.path(template.id).path(it).asString(), values) } +
            ("footer" to all.path("footer").asString()) + ("language" to known) + values
        val escaped = strings.mapValues { HtmlUtils.htmlEscape(it.value, "UTF-8") }
        val content = fill(files.getValue("${template.id}.html"), escaped).trimEnd()
        return Mail(known, strings.getValue("subject"), fill(files.getValue("layout.html"), escaped + ("content" to content)),
            fill(files.getValue("${template.id}.txt"), strings).trim())
    }

    private fun fill(text: String, values: Map<String, String>) =
        placeholder.replace(text) { match -> checkNotNull(values[match.groupValues[1]]) { "No value for ${match.value}" } }
    private val placeholder = Regex("\\{\\{(\\w+)}}")
}

@ConfigurationProperties("ustami.mail")
data class MailSettings(
    /** Emails per UTC day for the whole server. The default is the daily quota of the free Resend plan. */
    val dailyLimit: Int = 100,
    /** Problem reports within [dailyLimit], so that they cannot use up the emails with sign-in codes. */
    val dailyReports: Int = 30,
    val timeout: Duration = Duration.ofSeconds(10),
)

/** The only way to send an email. Every email is admitted against the daily limit and recorded without its address. */
@Component
@EnableConfigurationProperties(MailSettings::class)
class Mailer(private val db: JdbcClient, private val tx: TransactionTemplate, private val mails: Mails, private val json: ObjectMapper,
             val settings: MailSettings,
             @Value("\${USTAMI_MAIL_ENDPOINT:https://api.resend.com/emails}") private val endpoint: String,
             @Value("\${RESEND_API_KEY:}") private val key: String,
             @Value("\${USTAMI_MAIL_FROM:}") val from: String,
             @Value("\${USTAMI_SUPPORT_EMAIL:}") private val support: String) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val http = RestClient.builder().requestFactory(JdkClientHttpRequestFactory(
        java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
    ).apply { setReadTimeout(settings.timeout) }).build()
    val configured: Boolean get() = key.isNotBlank() && from.isNotBlank()

    /** A problem report for the support team. An answer to the email goes to the learner who left an address. */
    fun report(replyTo: String?, values: Map<String, String>) {
        if (support.isBlank()) throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "mail_unavailable")
        send(support, MailTemplate.PROBLEM_REPORT, "en", values, replyTo)
    }

    fun send(to: String, template: MailTemplate, language: String, values: Map<String, String>, replyTo: String? = null) {
        if (!configured) throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "mail_unavailable")
        val mail = mails.render(template, language, values)
        val delivery = admit(template, mail.language)
        val error = runCatching {
            // Resend refuses requests without a User-Agent.
            http.post().uri(endpoint).header("Authorization", "Bearer $key").header("User-Agent", "ustami-api")
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("from" to from, "to" to listOf(to), "subject" to mail.subject, "html" to mail.html, "text" to mail.text) +
                    listOfNotNull(replyTo?.let { "reply_to" to it }))
                .retrieve().toBodilessEntity()
        }.exceptionOrNull()
        val code = error?.let(::describe)
        // After a timeout the email may still arrive, so it keeps counting towards the limit.
        val status = if (error == null) "sent" else if (error is RestClientResponseException) "failed" else "unknown"
        db.sql("update mail_delivery set status=:status, error=:error where id=:id")
            .param("status", status).param("error", code).param("id", delivery).update()
        if (code == null) return
        log.warn("Email {} {}: {}", delivery, status, code)
        alert("mail_failed", "Emails are not being delivered: $code.")
        throw ApiError(HttpStatus.BAD_GATEWAY, "mail_failed")
    }

    private fun admit(template: MailTemplate, language: String): Long {
        val day = today()
        var reportsUsed = false
        tx.execute {
            db.sql("select 1 from pg_advisory_xact_lock(hashtextextended('mail', 2))").query(Int::class.javaObjectType).single()
            reportsUsed = template == MailTemplate.PROBLEM_REPORT && count("status<>'failed' and template='${template.id}'") >= settings.dailyReports
            if (reportsUsed || count("status<>'failed'") >= settings.dailyLimit) null
            else db.sql("insert into mail_delivery(template,language,day,status) values(:template,:language,:day,'sending') returning id")
                .param("template", template.id).param("language", language).param("day", day).query(Long::class.javaObjectType).single()
        }?.let { return it }
        if (reportsUsed) alert("report_limit", "The daily limit of ${settings.dailyReports} problem reports is used up. Resets at ${day.plusDays(1)} 00:00 UTC.")
        else alert("mail_limit", "The daily limit of ${settings.dailyLimit} emails is used up, nobody can sign in with a new code. Resets at ${day.plusDays(1)} 00:00 UTC.")
        throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "mail_daily_limit", day.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC))
    }

    /** Emails of the current UTC day that match [condition]. */
    fun count(condition: String): Long = db.sql("select count(*) from mail_delivery where day=:day and $condition")
        .param("day", today()).query(Long::class.javaObjectType).single()

    private fun alert(kind: String, body: String) {
        db.sql("insert into admin_alert(kind,day,body) values(:kind,:day,:body) on conflict do nothing")
            .param("kind", kind).param("day", today()).param("body", body).update()
    }

    /** The provider's message may quote the address, so only its error code is kept. */
    private fun describe(error: Throwable): String {
        if (error !is RestClientResponseException) return error.javaClass.simpleName
        val name = runCatching { json.readTree(error.responseBodyAsString).path("name").asString("") }.getOrDefault("")
        return "http_${error.statusCode.value()}" + if (Regex("[a-z_]{1,60}").matches(name)) " $name" else ""
    }

    private fun today() = LocalDate.now(ZoneOffset.UTC)
}

@RestController
class MailController(private val sessions: Sessions, private val mails: Mails, private val mailer: Mailer) {
    /** Every email with sample values in every language, for the admin panel. */
    @GetMapping("/internal/mail/v1/templates")
    fun templates(@RequestHeader("Authorization", required = false) auth: String?): Map<String, Any?> {
        sessions.requireOwner(auth)
        return mapOf("from" to mailer.from.ifBlank { null }, "configured" to mailer.configured, "daily_limit" to mailer.settings.dailyLimit,
            "sent_today" to mailer.count("status='sent'"), "failed_today" to mailer.count("status in ('failed','unknown')"),
            "templates" to MailTemplate.entries.map { template ->
                mapOf("id" to template.id, "title" to template.title, "trigger" to template.trigger,
                    "previews" to mails.languages(template).map { mails.render(template, it, template.sample) })
            })
    }
}
