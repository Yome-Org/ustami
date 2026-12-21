package org.ustami

import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AttemptTests : ApiTest() {
    @BeforeEach fun clean() = Provider.reset()

    @Test
    fun `only issued sessions are accepted and rotation keeps the learner`() {
        assertEquals("session_expired", call("GET", "/api/attempts", UUID.randomUUID().toString()).code)
        assertEquals(401, call("GET", "/api/attempts").status)
        val token = session()
        val attempt = id(start(token, "lesen"))
        assertEquals(0, db.sql("select count(*) from learner_session where token_hash=:token").param("token", token).query(Long::class.javaObjectType).single())
        assertEquals(404, call("GET", "/api/attempts/$attempt", session()).status)
        val fresh = call("POST", "/api/sessions/rotate", token).body.path("token").asString()
        assertEquals(401, call("GET", "/api/attempts/$attempt", token).status)
        assertEquals(200, call("GET", "/api/attempts/$attempt", fresh).status)
        assertEquals(200, call("DELETE", "/api/sessions/current", fresh).status)
        assertEquals(401, call("GET", "/api/attempts/$attempt", fresh).status)
    }

    @Test
    fun `timed block stays closed until begin and repeated submit gives one result`() {
        val token = session()
        val mock = start(token, "mock")
        val path = "/api/attempts/${id(mock)}/blocks"
        assertFalse(mock.path("block").path("ready").asBoolean())
        assertEquals(0, mock.path("block").path("parts").size())
        assertEquals("block_not_started", call("PUT", "$path/0", token, emptyMap<String, Any>()).code)
        val opened = call("POST", "$path/0/begin", token).body
        assertTrue(opened.path("deadline").asString().endsWith("Z"))
        assertEquals(opened.path("deadline"), call("POST", "$path/0/begin", token).body.path("deadline"))
        assertFalse("explanation" in opened.toString() || "\"answer\"" in opened.toString() || "{{" in opened.toString())
        assertTrue("[1] ____" in opened.toString())

        val hearing = call("PUT", "$path/0", token, mapOf("answers" to mapOf("lesen-1-1" to 4))).body
        assertEquals(3, hearing.path("block").path("audio").size())
        assertTrue(hearing.path("deadline").isNull)
        assertTrue(hearing.path("block").path("audio_once").asBoolean())
        call("POST", "$path/1/begin", token)
        call("PUT", "$path/1", token, emptyMap<String, Any>())
        call("POST", "$path/2/begin", token)
        val results = List(4) { CompletableFuture.supplyAsync { call("PUT", "$path/2", token, mapOf("writing" to "Liebe Nora, danke.")) } }.map { it.join() }
        assertEquals(1, results.map { it.body.path("result") }.toSet().size)
        assertEquals(1, results[0].body.path("result").path("sections").values().first().path("score").asInt())
        assertEquals("Liebe Nora, danke.", results[0].body.path("writing").path("letter").asString())
    }

    @Test
    fun `attempt keeps the task it was started with`() {
        val token = session()
        val attempt = start(token, "lesen")
        val saved = db.sql("select content_hash from attempt where id=:id").param("id", UUID.fromString(id(attempt))).query(String::class.java).single()
        db.sql("insert into content_snapshot select 'edited', replace(body::text, 'Stadtbücherei', 'Bibliothek')::jsonb from content_snapshot where hash=:hash").param("hash", saved).update()
        db.sql("update attempt set content_hash='edited' where id=:id").param("id", UUID.fromString(id(attempt))).update()
        assertTrue("Bibliothek" in call("GET", "/api/attempts/${id(attempt)}", token).body.toString())
        assertTrue("Stadtbücherei" in start(token, "lesen").toString())
    }

    @Test
    fun `letters continue without a limit and never repeat the previous topic`() {
        val token = session()
        var parent: String? = null
        val topics = mutableListOf<String>()
        repeat(13) {
            val letter = letter(token, parent)
            parent = id(letter)
            topics += db.sql("select writing_task from attempt where id=:id").param("id", UUID.fromString(parent)).query(String::class.java).single()
        }
        assertEquals(10, topics.take(10).toSet().size)
        topics.zipWithNext { a, b -> assertNotEquals(a, b) }
        assertEquals(13, call("GET", "/api/attempts", token).body.path("attempts").size())
    }

    @Test
    fun `review selects a drill and the next letter checks the same skill`() {
        val token = session()
        val first = id(letter(token))
        val review = review(token, first).body
        assertEquals("verb_order", review.path("errors").values().first().path("skill").asString())
        assertTrue(review.path("focus").isNull)
        val drill = start(token, "drill", "&parent=$first")
        assertEquals("Порядок слов", drill.path("label").asString())
        call("PUT", "/api/attempts/${id(drill)}/blocks/0", token, emptyMap<String, Any>())

        val second = id(letter(token, first))
        assertEquals("repeated", review(token, second).body.path("focus").path("status").asString())
        val third = id(letter(token, second, "Hallo, ich komme, weil ich Zeit habe."))
        Provider.reply = { Provider.answer(mapOf("summary" to "Хорошо.", "points" to List(4) { mapOf("covered" to true, "quote" to null) }, "errors" to emptyList<Any>(),
            "focus" to mapOf("status" to "correct", "quote" to "weil ich Zeit habe", "comment" to "Верно."))) }
        assertEquals("correct", review(token, third).body.path("focus").path("status").asString())
        val skill = call("GET", "/api/attempts", token).body.path("skills").values().first()
        assertEquals("correct", skill.path("last_check").asString())
        assertEquals(2, skill.path("letters").asInt())
        val row = db.sql("select practiced_at is not null and retested_at is not null from attempt where id=:id").param("id", UUID.fromString(first)).query(Boolean::class.javaObjectType).single()
        assertTrue(row)
    }

    @Test
    fun `any skill can be practised directly and foreign parents are rejected`() {
        val token = session()
        assertEquals("Предлоги", start(token, "drill", "&skill=prepositions").path("label").asString())
        val foreign = id(letter(session()))
        assertEquals(404, call("POST", "/api/attempts?mode=schreiben&id=${UUID.randomUUID()}&parent=$foreign", token).status)
        assertEquals("unknown_mode", call("POST", "/api/attempts?mode=nope&id=${UUID.randomUUID()}", token).code)
        assertEquals("unknown_skill", call("POST", "/api/attempts?mode=drill&skill=nope&id=${UUID.randomUUID()}", token).code)
        assertEquals("body_too_large", call("PUT", "/api/attempts/$foreign/blocks/0", token, mapOf("writing" to "a".repeat(70_000))).code)
    }
}
