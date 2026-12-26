package org.ustami

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class ReportTests : ApiTest() {
    @Autowired lateinit var alerts: Alerts

    @BeforeEach fun clean() {
        Provider.reset()
        db.sql("delete from mail_delivery").update()
        db.sql("delete from admin_alert").update()
    }

    private fun report(message: String = "The recording stops.", email: String = "", platform: String = "ios", version: String = "0.1.0 (1)", language: String? = null) =
        call("POST", "/api/reports", null, mapOf("message" to message, "email" to email, "platform" to platform, "version" to version,
            "system" to "iOS 26.1", "device" to "iPhone18,3"), language)

    @Test
    fun `a report reaches support with the reply address and is not stored`() {
        assertEquals(204, report("  <b>Hören</b> stops.\nThen {{code}} & silence. ", " Learner@Example.org ", version = "0.1.0\r\nBcc: x", language = "uk").status)
        val mail = Provider.mails.single()
        assertEquals("support@example.org", mail.path("to").get(0).asString())
        assertEquals("learner@example.org", mail.path("reply_to").asString())
        assertEquals("Problem report: iOS 0.1.0 Bcc: x", mail.path("subject").asString())
        assertTrue("&lt;b&gt;Hören&lt;/b&gt; stops.\nThen {{code}} &amp; silence." in mail.path("html").asString())
        val text = mail.path("text").asString()
        for (line in listOf("<b>Hören</b> stops.\nThen {{code}} & silence.", "Reply to: learner@example.org", "Device: iPhone18,3, iOS 26.1", "App language: Ukrainian"))
            assertTrue(line in text, text)
        assertEquals("problem-report en sent", db.sql("select template||' '||language||' '||status from mail_delivery").query(String::class.java).single())

        assertEquals(204, report(platform = "android").status)
        assertFalse(Provider.mails.last().has("reply_to"))
        assertTrue("Reply to: Not given" in Provider.mails.last().path("text").asString())
    }

    @Test
    fun `an unusable report is refused before an email is sent`() {
        assertEquals("empty_report", report(" \n ").code)
        assertEquals("report_too_long", report("a".repeat(ReportController.MAX_LENGTH + 1)).code)
        assertEquals("invalid_email", report(email = "not an address").code)
        assertEquals("invalid_report", report(platform = "other").code)
        assertEquals(0, Provider.mails.size)
        Provider.mailStatus = 500
        assertEquals("mail_failed", report().code)
    }

    @Test
    fun `reports cannot use up the emails with sign-in codes`() {
        db.sql("insert into mail_delivery(template,language,day,status) select 'problem-report','en',(now() at time zone 'UTC')::date,'sent' from generate_series(1,29)").update()
        assertEquals(204, report().status)
        assertEquals("mail_daily_limit", report().code)
        assertEquals(200, call("POST", "/api/login/codes", null, mapOf("email" to "learner-reports@example.org")).status)
        alerts.deliver()
        assertTrue("problem reports" in Provider.messages.single())
    }
}
