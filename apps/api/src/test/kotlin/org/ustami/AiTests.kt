package org.ustami

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Socket
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.system.measureTimeMillis
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode

class AiTests : ApiTest() {
    @Autowired lateinit var alerts: Alerts
    @Autowired lateinit var transcripts: Transcripts
    @Autowired lateinit var gateway: AiGateway
    @Autowired lateinit var tx: TransactionTemplate
    private val today = LocalDate.now(ZoneOffset.UTC)
    private val pool = Executors.newCachedThreadPool()

    @BeforeEach
    fun clean() {
        Provider.reset()
        db.sql("truncate ai_budget, admin_alert, ai_call").update()
    }

    private fun budget() = db.sql("select spent_micros, reserved_micros, refusals from ai_budget").query { rs, _ -> Triple(rs.getLong(1), rs.getLong(2), rs.getLong(3)) }.single()
    private fun lastCall() = db.sql("select status, cost_micros, error from ai_call order by id desc limit 1")
        .query { rs, _ -> Triple(rs.getString(1), rs.getObject(2) as Long?, rs.getString(3)) }.single()

    @Test
    fun `slow model does not hold up other learners`() {
        val letters = List(20) { session().let { token -> token to id(letter(token)) } }
        Provider.delayMs = 2_000
        val reviews = letters.map { (token, id) -> CompletableFuture.supplyAsync({ review(token, id).status }, pool) }
        while (Provider.requests.size < 20) Thread.sleep(10)
        val other = measureTimeMillis { start(session(), "mock") }
        assertFalse(reviews.any { it.isDone })
        assertTrue(other < 1_000, "Unrelated learner waited $other ms")
        assertEquals(setOf(200), reviews.map { it.join() }.toSet())
    }

    @Test
    fun `parallel requests cannot exceed the daily budget and raise one alert`() {
        val letters = List(12) { session().let { token -> token to id(letter(token)) } }
        db.sql("insert into ai_budget(day,spent_micros) values(:day,485000)").param("day", today).update()
        Provider.delayMs = 700
        val replies = letters.map { (token, id) -> CompletableFuture.supplyAsync({ review(token, id) }, pool) }.map { it.join() }
        val accepted = replies.count { it.status == 200 }
        assertTrue(accepted in 1..3, "accepted $accepted")
        assertTrue(replies.filter { it.status != 200 }.all { it.status == 429 && it.code == "ai_daily_budget_exhausted" && it.body.path("retry_at").asString() == "${today.plusDays(1)}T00:00Z" })
        val (spent, reserved, refusals) = budget()
        assertEquals(485_000L + accepted * 1_125, spent)
        assertEquals(0, reserved)
        assertEquals(12L - accepted, refusals)
        assertEquals(accepted, Provider.requests.size)

        alerts.deliver(); alerts.deliver()
        assertEquals(1, Provider.messages.size)
        assertFalse("weil" in Provider.messages[0] || "bot-secret" in Provider.messages[0])
    }

    @Test
    fun `cost of an unusable answer is recorded`() {
        val token = session()
        val id = id(letter(token))
        Provider.reply = { mapOf("status" to "incomplete", "incomplete_details" to mapOf("reason" to "max_output_tokens"), "output" to emptyList<Any>(),
            "usage" to mapOf("input_tokens" to 1_000, "output_tokens" to 8_000)) }
        assertEquals("ai_failed", review(token, id).code)
        assertEquals(Triple("failed", 4_125L, "max_output_tokens"), lastCall())
        assertEquals(4_125L, budget().first)
        Provider.reply = Provider::good
        assertEquals(200, review(token, id).status)
    }

    @Test
    fun `timeout keeps the reserve and a rejected request frees it`() {
        val token = session()
        val id = id(letter(token))
        Provider.status = 400
        assertEquals(502, review(token, id).status)
        assertEquals(Triple("failed", 0L, "http_400"), lastCall())
        assertEquals(0, budget().second)
        Provider.status = 502
        assertEquals(502, review(token, id).status)
        assertEquals(Triple("unknown", null, "http_502"), lastCall())
        assertTrue(budget().second > 0)
        Provider.status = 200
        Provider.delayMs = 3_500
        assertEquals(502, review(token, id).status)
        assertEquals("unknown", lastCall().first)
        assertTrue(budget().second > 0)
    }

    @Test
    fun `duplicate review waits for the running one and the saved one is free`() {
        val token = session()
        val id = id(letter(token))
        Provider.delayMs = 800
        val first = CompletableFuture.supplyAsync({ review(token, id) }, pool)
        while (Provider.requests.isEmpty()) Thread.sleep(10)
        assertEquals("ai_in_progress", review(token, id).code)
        assertEquals(1, Provider.countRequests.size)
        assertEquals(first.join().body, review(token, id).body)
        assertEquals(1, Provider.requests.size)
    }

    @Test
    fun `a letter or a photo that was finished during the token count is not paid again`() {
        val token = session()
        val letter = id(letter(token))
        val photo = File("../../tests/fixtures/writing-photo.jpg").readBytes()
        val open = id(start(token, "schreiben"))
        for ((index, request) in listOf({ review(token, letter) }, { call("POST", "/api/attempts/$open/transcription", token, photo) }).withIndex()) {
            val (fast, slow) = overtaken(request)
            assertEquals(200, fast.status, "$fast")
            assertEquals(fast, slow)
            assertEquals(2 * (index + 1), Provider.countRequests.size)
            assertEquals(index + 1, Provider.requests.size)
        }
        assertEquals(2, db.sql("select count(*) from ai_call").query(Long::class.javaObjectType).single())
        assertEquals(0, budget().second)
    }

    @Test
    fun `learner has a daily limit of paid calls`() {
        val token = session()
        val id = id(letter(token))
        db.sql("""insert into ai_call(attempt_id,learner,operation,day,op_key,status,model,cost_micros)
            select a.id, a.learner, 'writing_feedback', :day, 'x'||n, 'done', 'm', 1 from attempt a, generate_series(1,20) n where a.id=cast(:id as uuid)""")
            .param("day", today).param("id", id).update()
        assertEquals("ai_learner_limit", review(token, id).code)
        assertEquals(0, Provider.requests.size + Provider.countRequests.size)
        assertEquals(0, db.sql("select coalesce(sum(reserved_micros),0) from ai_budget").query(Long::class.javaObjectType).single())
        // Clearing the history does not renew the day's calls.
        assertEquals(204, call("DELETE", "/api/attempts", token).status)
        assertEquals("ai_learner_limit", review(token, id(letter(token))).code)
    }

    @Test
    fun `a paid call cannot start halfway through a deletion`() {
        val token = session()
        val letter = id(letter(token))
        val drill = id(start(token, "drill", "&parent=$letter"))
        val learner = db.sql("select learner from attempt where id='$letter'").query(UUID::class.java).single()
        fun waiting(event: String, query: String) = db.sql("select count(*) from pg_stat_activity where wait_event=:event and query like :query")
            .param("event", event).param("query", "$query%").query(Long::class.javaObjectType).single() > 0
        fun eventually(check: () -> Boolean) = (1..500).any { check().also { done -> if (!done) Thread.sleep(10) } }
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        // Holding the continuing drill stops the deletion after it has gone through the call records.
        val holder = CompletableFuture.runAsync({ tx.executeWithoutResult {
            db.sql("select 1 from attempt where id='$drill' for update").query(Int::class.javaObjectType).single()
            held.countDown()
            release.await()
        } }, pool)
        held.await()
        val deletion = CompletableFuture.supplyAsync({ call("DELETE", "/api/attempts/$letter", token).status }, pool)
        val admission = try {
            assertTrue(eventually { waiting("tuple", "update attempt set parent_id") || waiting("transactionid", "update attempt set parent_id") })
            CompletableFuture.supplyAsync({ runCatching { gateway.admit(learner, UUID.fromString(letter), "feedback:$letter", "writing_feedback", 1) } }, pool)
                .also { admission ->
                    assertTrue(eventually { admission.isDone || waiting("advisory", "select 1 from pg_advisory_xact_lock") })
                    assertFalse(admission.isDone, "The call was admitted while the attempt was being deleted")
                }
        } finally { release.countDown() }
        holder.join()
        assertEquals(204, deletion.join())
        assertEquals("not_found", (admission.join().exceptionOrNull() as ApiError).code)
        assertEquals(0, db.sql("select count(*) from ai_call").query(Long::class.javaObjectType).single())
        assertEquals(0, db.sql("select coalesce(sum(reserved_micros),0) from ai_budget").query(Long::class.javaObjectType).single())
    }

    @Test
    fun `a deleted attempt stays deleted when its paid call finishes later`() {
        val photo = File("../../tests/fixtures/writing-photo.jpg").readBytes()
        val token = session()
        val open = id(start(token, "schreiben"))
        Provider.delayMs = 800
        val recognition = CompletableFuture.supplyAsync({ call("POST", "/api/attempts/$open/transcription", token, photo) }, pool)
        while (Provider.requests.isEmpty()) Thread.sleep(10)
        assertEquals(204, call("DELETE", "/api/attempts/$open", token).status)
        assertEquals(200, recognition.join().status)
        assertEquals(null, transcripts.find(Transcripts.key(java.util.UUID.fromString(open), listOf(photo))))
        val (status, cost, _) = lastCall()
        assertEquals("done", status)
        assertTrue(cost!! > 0)
        assertEquals(cost, budget().first)
        assertTrue(db.sql("select attempt_id is null from ai_call").query(Boolean::class.javaObjectType).single())
    }

    @Test
    fun `two pages share one recognition request and cache in the submitted order`() {
        val first = File("../../tests/fixtures/writing-photo.jpg").readBytes()
        val image = BufferedImage(384, 384, BufferedImage.TYPE_INT_RGB)
        val random = Random(0)
        image.setRGB(0, 0, image.width, image.height, IntArray(image.width * image.height) { random.nextInt() }, 0, image.width)
        val second = ByteArrayOutputStream().also {
            check(ImageIO.write(image, "jpeg", it))
        }.toByteArray()
        val pages = listOf(first, second).map { Base64.getEncoder().encodeToString(it) }
        assertTrue(pages.sumOf { it.length } > 64 * 1024)
        val token = session()
        val path = "/api/attempts/${id(start(token, "schreiben"))}/transcription"
        val letter = "Liebe Nora,\n\nvielen Dank.\n\nViele Grüße"
        Provider.reply = { Provider.answer(mapOf("text" to letter)) }

        assertEquals("invalid_photo", call("POST", path, token, mapOf("photos" to (pages + pages.first()))).code)
        assertEquals("invalid_photo", call("POST", path, token, mapOf("photos" to emptyList<String>())).code)
        assertEquals("invalid_photo", call("POST", path, token, mapOf("photos" to listOf(pages.first(), "invalid!"))).code)
        val oversized = Base64.getEncoder().encodeToString(ByteArray(5 * 1024 * 1024 + 1))
        assertEquals("photo_too_large", call("POST", path, token, mapOf("photos" to listOf(pages.first(), oversized))).code)
        assertTrue(Provider.countRequests.isEmpty())
        assertTrue(Provider.requests.isEmpty())

        repeat(2) {
            val reply = call("POST", path, token, mapOf("photos" to pages))
            assertEquals(200, reply.status)
            assertEquals(letter, reply.body.path("text").asString())
        }
        fun images(request: JsonNode) = request.path("input").get(0).path("content").values()
            .filter { it.path("type").asString() == "input_image" }.map { it.path("image_url").asString() }
        val expected = pages.map { "data:image/jpeg;base64,$it" }
        assertEquals(expected, images(Provider.countRequests.single()))
        assertEquals(expected, images(Provider.requests.single()))

        assertEquals(200, call("POST", path, token, mapOf("photos" to pages.reversed())).status)
        assertEquals(listOf(expected, expected.reversed()), Provider.requests.map(::images))
    }

    @Test
    fun `unfinished uploads take a limited number of slots`() {
        val photo = File("../../tests/fixtures/writing-photo.jpg").readBytes()
        val token = session()
        val path = "/api/attempts/${id(start(token, "schreiben"))}/transcription"
        fun attempt(body: ByteArray = photo) = call("POST", path, token, body)
        assertEquals(200, attempt().status)
        val stalled = mutableListOf<Socket>()
        // The headers promise more than is sent, so the server keeps waiting for the rest of the body.
        fun stall() {
            stalled += Socket("127.0.0.1", port).apply {
                getOutputStream().write(("POST $path HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer $token\r\n" +
                    "Content-Type: application/json\r\nContent-Length: 1000000\r\n\r\n{").toByteArray())
            }
        }
        try {
            while (attempt().code != "ai_busy" && stalled.size < 10) { stall(); Thread.sleep(200) }
            assertEquals("ai_busy", attempt().code)
            // The refusal also reaches a client that is still sending a large upload.
            assertEquals("ai_busy", attempt(ByteArray(4 * 1024 * 1024)).code)
        } finally { stalled.forEach { it.close() } }
        var last = attempt()
        for (retry in 1..10) if (last.status != 200) { Thread.sleep(200); last = attempt() }
        assertEquals(200, last.status)
    }

    @Test
    fun `same photo is recognised once and needs an open letter`() {
        val photo = File("../../tests/fixtures/writing-photo.jpg").readBytes()
        val token = session()
        val open = id(start(token, "schreiben"))
        repeat(3) { assertEquals("Liebe Nora, danke.", call("POST", "/api/attempts/$open/transcription", token, photo).body.path("text").asString()) }
        assertEquals(1, Provider.requests.size)
        val counted = Provider.countRequests.single()
        for (key in listOf("model", "instructions", "input", "text")) {
            assertEquals(Provider.requests.single().path(key), counted.path(key))
        }
        assertFalse(counted.has("max_output_tokens"))
        assertEquals("invalid_photo", call("POST", "/api/attempts/$open/transcription", token, byteArrayOf(1, 2, 3)).code)
        assertEquals("no_open_writing", call("POST", "/api/attempts/${id(letter(token))}/transcription", token, photo).code)

        val another = id(start(token, "schreiben"))
        Provider.countStatus = 503
        assertEquals("ai_failed", call("POST", "/api/attempts/$another/transcription", token, photo).code)
        Provider.countStatus = 200
        Provider.inputTokens = 100_000
        db.sql("update ai_budget set spent_micros=490000 where day=:day").param("day", today).update()
        assertEquals("ai_daily_budget_exhausted", call("POST", "/api/attempts/$another/transcription", token, photo).code)
        assertEquals(1, Provider.requests.size)
    }

    @Test
    fun `provider usage above a counted reserve pauses further generation`() {
        val token = session()
        val letter = id(letter(token))
        Provider.reply = { Provider.answer(emptyMap<String, Any>(), input = 9_000, output = 8_000) }
        assertEquals("ai_failed", review(token, letter).code)
        assertEquals(Triple("failed", 5_125L, "usage_above_reserve"), lastCall())
        assertEquals("ai_daily_budget_exhausted", review(token, letter).code)
        assertEquals(1, Provider.requests.size)
        assertEquals(1, Provider.countRequests.size)
    }

    @Test
    fun `an answer above the reserve is still delivered and raises its own alert`() {
        val token = session()
        val letter = id(letter(token))
        db.sql("insert into admin_alert(kind,day,body,sent_at) values('ai_budget',:day,'earlier',now())").param("day", today).update()
        Provider.reply = { request -> Provider.good(request) + ("usage" to mapOf("input_tokens" to 9_000, "output_tokens" to 8_000)) }
        val review = review(token, letter)
        assertEquals(200, review.status)
        assertEquals(review.body, review(token, letter).body)
        assertEquals(Triple("done", 5_125L, "usage_above_reserve"), lastCall())
        assertEquals("ai_daily_budget_exhausted", review(token, id(letter(token))).code)
        assertEquals(1, Provider.requests.size)
        alerts.deliver()
        assertTrue("paused" in Provider.messages.single())
    }
}
