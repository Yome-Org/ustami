package org.ustami

import java.util.Random
import java.util.UUID
import java.util.concurrent.CompletableFuture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode

class ExerciseTests : ApiTest() {
    @Autowired lateinit var catalog: Catalog
    @Autowired lateinit var tx: TransactionTemplate

    private fun round(token: String, extra: String) = start(token, "drill", extra)
    private fun exercises(attempt: JsonNode) = attempt.path("block").path("exercises").values().toList()
    private fun ids(attempt: JsonNode) = exercises(attempt).map { id(it) }.toSet()
    private fun submit(token: String, attempt: JsonNode, right: (Int) -> Boolean = { true }): JsonNode {
        val texts = exercises(attempt).mapIndexed { index, one -> id(one) to if (right(index)) one.path("accept").path(0).asString() else "falsch" }.toMap()
        return call("PUT", "/api/attempts/${id(attempt)}/blocks/0", token, mapOf("texts" to texts)).also { assertEquals(200, it.status, "$it") }.body.path("result")
    }
    private fun mistakes(token: String) = call("GET", "/api/attempts", token).body.path("mistakes").path(0).path("count").asInt()

    private fun levels(reply: JsonNode) = reply.path("levels").values().associate { it.path("skill").asString() to it.path("level").asString() }
    private fun levels(token: String) = levels(call("GET", "/api/attempts", token).body)
    private fun choose(token: String, level: String) =
        levels(call("PUT", "/api/levels", token, mapOf("level" to level)).also { assertEquals(200, it.status, "$it") }.body)
    private fun change(result: JsonNode) = result.path("level_changes").values().single().let { one -> listOf("skill", "label", "from", "to").map { one.path(it).asString() } }

    @Test
    fun `every sentence of the bank works in each of its formats`() {
        val exam = catalog.exam("telc-b1")
        assertEquals(LEVELS, exam.levels)
        for (set in exam.exercises) for (sentence in set.items) for (format in sentence.formats) {
            val exercise = sentence.exercise(set, set.skill, exam.rules.getValue(sentence.rule), format, Random(1))
            assertTrue(exercise.passed(exercise.accept.first()), "${sentence.id} $format")
            assertFalse(exercise.passed(" "), sentence.id)
            assertFalse("…." in exercise.prompt, sentence.id)
            assertEquals(Exercise.normalize(exercise.solution), Exercise.normalize(when (format) {
                "fix" -> exercise.accept.first()
                "order" -> "${exercise.prompt} ${exercise.accept.first()}${exercise.ending}"
                else -> exercise.prompt.replace("…", exercise.accept.first())
            }), "${sentence.id} $format")
            when (format) {
                "choice" -> assertEquals(1, exercise.options.count(exercise::passed), sentence.id)
                "fix" -> assertFalse(exercise.passed(exercise.prompt), sentence.id)
                "order" -> assertFalse(exercise.passed(exercise.options.joinToString(" ")), sentence.id)
            }
        }
    }

    @Test
    fun `each skill moves by its own answers and mixed practice follows`() {
        val token = session()
        fun bar(skill: String) = call("GET", "/api/attempts", token).body.path("progress").path(0).path("skills").values().single { id(it) == skill }
            .let { bar -> listOf("level", "percent", "estimate").map { name -> bar.path(name).let { if (it.isNull) null else it.asString() } } }
        assertEquals(listOf(null, null, "false"), bar("cases"))
        assertEquals(setOf("B1"), choose(token, "B1").values.toSet())
        assertEquals(listOf("B1", "60", "true"), bar("cases"))
        val first = round(token, "&practice=new&skill=cases")
        assertEquals("skill" to "B1", first.path("practice").asString() to first.path("level").asString())
        assertEquals(10, ids(first).size)
        assertTrue(ids(first).all { it.startsWith("cases-b1-") })
        assertTrue(exercises(first).map { it.path("format").asString() }.toSet().size > 1)
        // Nine right answers of ten move the skill up, and only this one.
        val result = submit(token, first) { it > 0 }
        assertEquals(9, result.path("sections").path(0).path("score").asInt())
        assertEquals(listOf("cases", "Cases and endings", "B1", "B2"), change(result))
        assertEquals(listOf("B2", "90", "false"), bar("cases"))
        assertEquals(mapOf("B2" to listOf("cases")), levels(token).entries.filter { it.value != "B1" }.groupBy({ it.value }, { it.key }))

        val mixed = round(token, "&practice=new")
        assertEquals("mixed" to "Mixed practice", mixed.path("practice").asString() to mixed.path("label").asString())
        val fresh = exercises(mixed).filter { !it.path("repeated").asBoolean() }.map { id(it) }
        val parts = fresh.groupBy({ it.substringBeforeLast("-").substringBeforeLast("-") }, { it.split("-")[1] })
        assertEquals(setOf("b2"), parts.getValue("cases").toSet())
        assertEquals(setOf("b1"), parts.filterKeys { it != "cases" }.values.flatten().toSet())
    }

    @Test
    fun `five answers are enough for the first change and ten for the next`() {
        val token = session()
        choose(token, "B1")
        /** A round that is cut to [size] questions, as a mixed one brings only a few of a skill. */
        fun cut(size: Int, right: Boolean): JsonNode {
            val attempt = round(token, "&practice=new&skill=cases")
            db.sql("""delete from attempt_exercise where attempt_id=:id and position not in
                (select position from attempt_exercise where attempt_id=:id and not repeated order by position limit :size)""")
                .param("id", UUID.fromString(id(attempt))).param("size", size).update()
            return submit(token, attempt) { right }
        }
        // Four answers say too little. With the fifth one the wrong start is corrected.
        assertTrue(cut(4, false).path("level_changes").isMissingNode)
        assertEquals(listOf("cases", "Cases and endings", "B1", "A2"), change(cut(1, false)))
        // From here on it takes ten, and they count from the change on.
        repeat(2) { cut(3, true) }
        assertEquals("A2", levels(token)["cases"])
    }

    @Test
    fun `a learner says once where to start and may start again`() {
        val token = session()
        assertEquals(emptyMap<String, String>(), levels(token))
        // Nothing is known about a learner whose app did not ask, so practice begins at the lowest level.
        assertEquals("A1", round(token, "&practice=new&skill=tenses").path("level").asString())
        assertEquals(6, choose(token, "C2").size)
        assertEquals(setOf("C2"), levels(token).values.toSet())
        // There is nothing above the last level.
        assertTrue(submit(token, round(token, "&practice=new&skill=tenses")).path("level_changes").isMissingNode)
        assertEquals("C1", change(submit(token, round(token, "&practice=new&skill=cases")) { false }).last())
        assertEquals(setOf("A2"), choose(token, "A2").values.toSet())
        assertEquals("unknown_level", call("PUT", "/api/levels", token, mapOf("level" to "B3")).code)
        // A cleared history starts over, and so does the question.
        assertEquals(204, call("DELETE", "/api/attempts", token).status)
        assertEquals(emptyMap<String, String>(), levels(token))
    }

    @Test
    fun `a mistake returns until it is answered correctly`() {
        val token = session()
        assertEquals("no_mistakes", call("POST", "/api/attempts?mode=drill&practice=mistakes&id=${UUID.randomUUID()}", token).code)
        choose(token, "A2")
        val attempt = round(token, "&practice=new&skill=tenses")
        assertEquals(0, mistakes(token))
        assertEquals(7, submit(token, attempt) { it >= 3 }.path("sections").path(0).path("score").asInt())
        assertEquals(3, mistakes(token))
        val wrong = ids(attempt).toList().take(3).toSet()
        val next = exercises(round(token, "&practice=new&skill=tenses")).filter { it.path("repeated").asBoolean() }.map { id(it) }
        assertEquals(2, next.size)
        assertTrue(wrong.containsAll(next))
        val repair = round(token, "&practice=mistakes")
        assertEquals(wrong, ids(repair))
        val repaired = submit(token, repair) { it > 0 }
        assertTrue(repaired.path("level_changes").isMissingNode)
        val rows = repaired.path("sections").values().flatMap { it.path("answers").values() }
        assertEquals(2, rows.count { it.path("repeated").asBoolean() && it.path("passed").asBoolean() })
        assertEquals(1, mistakes(token))
    }

    @Test
    fun `known questions move the level only up and only when the bank has nothing new`() {
        val token = session()
        choose(token, "B1")
        val sentences = catalog.exam("telc-b1").exercises.single { it.skill == "register" && it.level == "B1" }.items.map { it.id }.toSet()
        val seen = mutableSetOf<String>()
        fun stays(attempt: JsonNode, right: (Int) -> Boolean) = submit(token, attempt, right).let { assertTrue(it.path("level_changes").isMissingNode, "$it") }
        /** Every second new question is right and every known one wrong, so the answers themselves never move the level. */
        fun mixed() = round(token, "&practice=new&skill=register").let { attempt -> stays(attempt) { index -> seen.add(id(exercises(attempt)[index])) && seen.size % 2 == 0 } }
        repeat(3) { mixed() }
        assertFalse(seen.containsAll(sentences))
        val mistakes = round(token, "&practice=mistakes")
        assertEquals(10, exercises(mistakes).size)
        stays(mistakes) { true }
        while (!seen.containsAll(sentences)) mixed()

        fun known() = round(token, "&practice=new&skill=register").also { assertTrue(seen.containsAll(ids(it))) }
        fun latest() = call("GET", "/api/attempts", token).body.path("progress").path(0).path("skills").values().single { id(it) == "register" }
            .let { it.path("right").asInt() to it.path("answers").asInt() }
        // The bar follows the latest answers as well, also down.
        stays(known()) { false }
        assertEquals(0 to 10, latest())
        stays(known()) { it < 8 }
        assertEquals(8 to 10, latest())
        assertEquals(listOf("B1", "B2"), change(submit(token, known()) { it < 9 }).takeLast(2))
    }

    @Test
    fun `rounds submitted at the same time move the level one after the other`() = repeat(6) {
        val token = session()
        choose(token, "A2")
        val rounds = List(2) { round(token, "&practice=new&skill=cases") }
        // One round alone moves the skill up, the other one down.
        val changes = rounds.mapIndexed { index, attempt -> CompletableFuture.supplyAsync { submit(token, attempt) { index == 0 } } }
            .flatMap { it.get().path("level_changes").values().toList() }
        assertEquals(1, changes.size, "$changes")
        assertEquals(changes.single().path("to").asString(), levels(token)["cases"])
    }

    @Test
    fun `a round that waited while the learner started again counts from the new start`() {
        val token = session()
        choose(token, "B1")
        val first = round(token, "&practice=new&skill=cases")
        fun waits() = db.sql("select count(*) from pg_locks where not granted").query(Long::class.javaObjectType).single() > 0
        // The submission has begun and waits for its attempt. The new start is saved before it goes on.
        val submission = tx.execute {
            db.sql("select 1 from attempt where id=:id for update").param("id", UUID.fromString(id(first))).query(Int::class.javaObjectType).single()
            CompletableFuture.supplyAsync { submit(token, first) { it < 5 } }.also {
                assertTrue((1..500).any { waits().also { done -> if (!done) Thread.sleep(10) } })
                choose(token, "B1")
            }
        }!!
        assertTrue(submission.get().path("level_changes").isMissingNode)
        // Eight new right answers follow two wrong ones of the first round. Without those two the skill would go up.
        val second = round(token, "&practice=new&skill=cases")
        assertEquals(2, exercises(second).count { it.path("repeated").asBoolean() })
        assertTrue(submit(token, second).path("level_changes").isMissingNode)
        assertEquals("B1", levels(token)["cases"])
    }

    @Test
    fun `a sentence around a gap is not cut at a date or a title`() {
        fun sentence(text: String) = text.substring(Exercise.sentence(text, text.indexOf("…")))
        assertEquals("das Konzert … 9. November kann leider nicht stattfinden.", sentence("Liebe Musikfreunde,\n\ndas Konzert … 9. November kann leider nicht stattfinden. Der Sänger ist krank."))
        assertEquals("Am Dienstag, dem 8. Oktober, … unser erster Elternabend statt.", sentence("Hallo! Am Dienstag, dem 8. Oktober, … unser erster Elternabend statt. Wir beginnen um 19 Uhr."))
        assertEquals("Ich … gern vom 4. bis zum 15. Mai kommen.", sentence("Das war schön. Ich … gern vom 4. bis zum 15. Mai kommen. Ist das möglich?"))
        assertEquals("Sehr geehrte Frau Dr. Heller, am Montag … ich einen Termin.", sentence("Sehr geehrte Frau Dr. Heller, am Montag … ich einen Termin. Leider bin ich krank."))
        assertEquals("Seit 2019 … ich hier.", sentence("Ich kam im Jahr 2018. Seit 2019 … ich hier. Und du?"))
    }

    @Test
    fun `an app that cannot show exercises does not spoil the round`() {
        val token = session()
        choose(token, "B1")
        val attempt = round(token, "&practice=new&skill=cases")
        assertEquals("content_unavailable", call("PUT", "/api/attempts/${id(attempt)}/blocks/0", token, emptyMap<String, Any>()).code)
        assertEquals(0 to "B1", mistakes(token) to levels(token)["cases"])
        assertEquals(10, submit(token, attempt).path("sections").path(0).path("score").asInt())
    }

    @Test
    fun `gaps of a submitted text become mistakes and an open text reveals nothing`() {
        val token = session()
        val attempt = start(token, "sprachbausteine")
        assertEquals(0, mistakes(token))
        val items = attempt.path("block").path("parts").values().flatMap { it.path("items").values() }
        val reply = call("PUT", "/api/attempts/${id(attempt)}/blocks/0", token, mapOf("answers" to items.associate { id(it) to 0 })).body
        val wrong = reply.path("result").path("sections").values().flatMap { it.path("answers").values() }.filter { !it.path("passed").asBoolean() }
        assertEquals(wrong.size, mistakes(token))
        // Texts handed in without answers correct nothing, however many follow.
        repeat(21) { assertEquals(200, call("PUT", "/api/attempts/${id(start(token, "sprachbausteine"))}/blocks/0", token, emptyMap<String, Any>()).status) }
        assertEquals(wrong.size, mistakes(token))
        val repair = round(token, "&practice=mistakes")
        val shown = exercises(repair)
        assertEquals(minOf(10, wrong.size), shown.size)
        for (one in shown) {
            assertTrue("…" in one.path("prompt").asString() && "{{" !in one.path("prompt").asString(), "$one")
            assertTrue(one.path("options").values().map { it.asString() }.contains(one.path("accept").path(0).asString()), "$one")
        }
        submit(token, repair)
        assertEquals(wrong.size - shown.size, mistakes(token))
    }
}
