package org.ustami

import java.util.Locale
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class ReportRequest(val message: String = "", val email: String = "", val platform: String = "", val version: String = "",
                         val system: String = "", val device: String = "")

/**
 * Forwards a problem report to the support address and keeps no copy. The request needs no session, so a learner whose
 * session has ended can still write, and the report is not connected to a history.
 */
@RestController
class ReportController(private val mailer: Mailer) {
    @PostMapping("/api/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun report(@RequestBody request: ReportRequest, locale: Locale) {
        val message = request.message.trim()
        if (message.isEmpty()) invalid("empty_report")
        if (message.length > MAX_LENGTH) invalid("report_too_long")
        val email = request.email.takeIf { it.isNotBlank() }?.let(::emailAddress)
        val platform = platforms[request.platform] ?: invalid("invalid_report")
        val version = line(request.version)
        mailer.report(email, mapOf(
            "subject" to "Problem report: $platform $version".trim(),
            "preheader" to line(message),
            "message" to message,
            "email" to (email ?: "Not given"),
            "app" to "$platform $version".trim(),
            "device" to listOf(line(request.device), line(request.system)).filter { it.isNotEmpty() }.joinToString(", "),
            "app_language" to Locale.forLanguageTag(locale.language).getDisplayLanguage(Locale.ENGLISH)))
    }

    /** One short line, whatever the client sent. */
    private fun line(value: String) = value.replace(Regex("[\\s\\p{Cntrl}]+"), " ").trim().take(80)

    companion object {
        const val MAX_LENGTH = 4000
        private val platforms = mapOf("ios" to "iOS", "android" to "Android")
    }
}
