package org.ustami

import java.nio.file.Path
import java.time.Duration
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jacksonObjectMapper

class RuleTests {
    private val json = ObjectMapper()
    private val skill = Skill("verb_order", "Word order", "")
    private val task = WritingTask("t", 1, "Schreib.", listOf("Danke"), "informal")
    private fun accept(text: String, focus: Skill? = skill) = LetterReview.accept(json.readTree(text), task, "Hallo Nora,\nweil  ich muss arbeiten.", listOf(skill), focus, "m")

    @Test
    fun `quotes missing from the letter are not shown to the learner`() {
        val review = accept("""{"summary":"OK","points":[{"covered":true,"quote":"Danke dir"}],"errors":[
            {"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss","skill":"verb_order","explanation":"x"},
            {"quote":"ich habe gegeht","correction":"ich bin gegangen","skill":null,"explanation":"x"},
            {"quote":"Hallo Nora","correction":"Hallo  Nora","skill":null,"explanation":"x"}],
            "focus":{"status":"correct","quote":"weil ich Zeit habe","comment":"x"}}""")
        assertEquals(listOf("weil ich muss arbeiten"), review.errors.map { it.quote })
        assertNull(review.points.single().quote)
        assertEquals(false, review.points.single().covered)
        assertEquals("unconfirmed", review.points.single().status)
        fun point(json: String) = accept("""{"summary":"OK","points":[$json],"errors":[]}""", null).points.single()
        assertEquals("missing", point("""{"covered":false,"quote":"Hallo Nora"}""").status)
        assertEquals("covered", point("""{"covered":true,"quote":"Hallo Nora, … ich muss arbeiten"}""").status)
        assertEquals("unconfirmed", point("""{"covered":true,"quote":"Hallo Nora … bis morgen"}""").status)
        assertEquals("not_observed", review.focus!!.status)
        assertFailsWith<IllegalStateException> { accept("""{"summary":"OK","points":[],"errors":[]}""", null) }
    }

    @Test
    fun `a letter gets its points from the task points and the grades of the model`() {
        val letter = "Hallo Nora, danke. Ich komme gern. Bis bald"
        val task = task.copy(points = listOf("Danke", "Komm", "Bring", "Frag"))
        val rules = Written(60, 45.0, emptyList(), emptyMap(), 20, listOf(15, 9, 3, 0),
            listOf(Criterion("task", "Task points", "", true), Criterion("design", "Style", "x"), Criterion("accuracy", "Grammar", "y")))
        fun score(topic: String, accuracy: String = "B", vararg quotes: String?) = LetterReview.accept(json.valueToTree(mapOf("summary" to "OK", "errors" to emptyList<Any>(),
            "points" to List(4) { mapOf("covered" to (quotes.getOrNull(it) != null), "quote" to quotes.getOrNull(it)) },
            "topic" to mapOf("reason" to "Why", "status" to topic),
            "grades" to mapOf("design" to mapOf("reason" to "Good", "quote" to "nicht im Brief", "grade" to "A"), "accuracy" to mapOf("reason" to "Fine", "quote" to "Ich komme gern", "grade" to accuracy)))),
            task, letter, listOf(skill), null, "m", "en", rules).score

        // Two points are covered, one has a quote that is not in the letter and one is missing: C, A and B.
        val score = score("met", "B", "danke", "Ich komme gern", "Ich bringe Kuchen")!!
        assertEquals(listOf("C" to 3, "A" to 15, "B" to 9), score.criteria.map { it.grade to it.points })
        assertEquals(27 to 45, score.points to score.max_points)
        assertEquals(listOf(null, null, "Ich komme gern"), score.criteria.map { it.quote })
        assertEquals(listOf(null, "Good", "Fine"), score.criteria.map { it.reason })
        // The wrong situation costs only the task points, a missed topic everything.
        assertEquals(listOf("D", "A", "B"), score("wrong_situation", "B", "danke")!!.criteria.map { it.grade })
        val missed = score("missed", "B", "danke", "danke", "danke", "danke")!!
        assertEquals(0 to listOf("Why", null, null), missed.points to missed.criteria.map { it.reason })
        // An A for style needs a greeting and a closing that are in the letter. Other grades do not change.
        val framed = rules.copy(writing_criteria = rules.writing_criteria.map { it.copy(greeting_and_closing = it.id == "design") })
        fun design(greeting: String?, closing: String?, grade: String = "A", letter: String = "Hallo Nora, danke. Ich komme gern. Bis bald") = LetterReview.accept(json.valueToTree(mapOf("summary" to "OK", "errors" to emptyList<Any>(),
            "points" to List(4) { mapOf("covered" to false, "quote" to null) }, "topic" to mapOf("reason" to "Why", "status" to "met"), "greeting" to greeting, "closing" to closing,
            "grades" to listOf("design", "accuracy").associateWith { mapOf("reason" to "Good", "quote" to null, "grade" to grade) })),
            task, letter, listOf(skill), null, "m", "en", framed).score!!.criteria.drop(1).joinToString("") { it.grade }
        assertEquals(listOf("AA", "BA", "BA", "BA", "CC"), listOf(design("Hallo Nora", "Bis bald"), design(null, "Bis bald"), design("Hallo Nora", null),
            design("Hallo Nora", "Viele Grüße"), design(null, null, "C")))
        // Both have to stand in their place: greetings passed on in the text do not close the letter.
        val body = "ich freue mich auf das Fest und bringe einen Kuchen mit. Paul lässt dir viele Grüße ausrichten. Er kann am Freitag leider nicht kommen, weil er arbeiten muss."
        for ((end, closing) in listOf("" to "viele Grüße", "\nPaul lässt dir viele Grüße ausrichten.\nAlex" to "viele Grüße", "\nViele Grüße auch an deine Eltern. $body" to "Viele Grüße"))
            assertEquals("BA", design("Hallo Nora", closing, letter = "Hallo Nora,\n$body$end"), end)
        for ((end, closing) in listOf("\n\nViele Grüße\nAlex" to "Viele Grüße", "\nBis bald und liebe Grüße, Alex" to "liebe Grüße", "\nViele Grüße dein Alex" to "Viele Grüße",
            "\nMit freundlichen Grüßen\nAlex Muster\nMusterstraße 5\n12345 Musterstadt\nTelefon 0000 12345" to "Mit freundlichen  Grüßen",
            "\nViele Grüße\nAlex\n\nPS: Soll ich noch etwas mitbringen, zum Beispiel Getränke, Musik oder ein paar Stühle für den Garten?" to "Viele Grüße"))
            assertEquals("AA", design("Hallo Nora", closing, letter = "Musterstadt, 3. Mai\nBetreff: Dein Fest\n\nHallo Nora,\n$body$end"), end)
        assertEquals("BA", design("Hallo Nora", "Viele Grüße", letter = "Viele Grüße\nIch komme gern zu deinem Fest.\nHallo Nora"))
        assertEquals("BA", design("Hallo Nora", "Viele Grüße", letter = "Hallo Nora,\n$body\nPaul lässt ausrichten: Viele Grüße!\nAlex"))
        assertEquals("BA", design("Hallo", "Viele Grüße", letter = "$body Sag Paul bitte Hallo von mir.\nViele Grüße\nAlex"))
        // The learner has paid for the feedback with a call, so a broken grade does not take it away.
        assertNull(score("met", "E"))
        val asked = LetterReview.request(task, letter, "B1", listOf(skill), null, Locale.ENGLISH, json, rules.writing_criteria)
        assertTrue("comment and every reason in German" in LetterReview.request(task, letter, "B1", listOf(skill), null, Locale.GERMAN, json, rules.writing_criteria).instructions)
        assertEquals(setOf("design", "accuracy"), ((asked.schema["properties"] as Map<*, *>)["grades"] as Map<*, *>).let { (it["properties"] as Map<*, *>).keys })
    }

    @Test
    fun `readiness is full only with the reserve and a recent mock that passed`() {
        val now = java.time.OffsetDateTime.parse("2026-03-01T10:00:00Z")
        val rules = Written(60, 45.0, listOf("lesen"), mapOf("l1" to 100.0, "l2" to 80.0), 20)
        fun results(score: Int, total: Int, count: Int) = List(count) { PartResult(java.util.UUID.randomUUID(), "2026-01-01T10:00:00Z", false, score, total) }
        fun bars(section: String, vararg parts: Pair<String, List<PartResult>>) = Bars.sections(listOf(Section(section, section, parts.map { it.first })), { it }, null, parts.toMap())
        fun ready(first: Int, second: Int, letter: Int?, mock: MockResult? = null, count: Int = 3) = Bars.readiness(bars("lesen", "l1" to results(first, 100, count), "l2" to results(second, 80, 3)),
            bars("schreiben", "t" to (letter?.let { results(it, 15, 3) } ?: emptyList()), "d" to (letter?.let { results(it, 15, 3) } ?: emptyList())).single(), rules, mock, now)!!
        val passed = MockResult(now.minusWeeks(5), 110.0, 135.0, 27, true, true, false)

        // Nothing is shown before the letter is measured.
        ready(100, 80, null).let { assertEquals(listOf(null, null, 2, 3), listOf(it.percent, it.points, it.measured, it.parts)) }
        // The example of ADR 0030: 110 and 27 points are 90 % of 155.
        ready(60, 50, 9).let { assertEquals(listOf<Any?>(90, 137, 110, 27, 135, 155, null, false), listOf(it.percent, it.points, it.key_points, it.writing_points, it.pass_points, it.full_points, it.missing, it.estimate)) }
        assertTrue(ready(60, 50, 9, count = 2).estimate)
        // 154 points would round to 100 %.
        assertEquals(95 to null, ready(70, 57, 9, passed).let { it.percent to it.missing })
        assertEquals(100 to null, ready(70, 58, 9, passed).let { it.percent to it.missing })
        for ((mock, reason) in listOf(null to "mock", passed.copy(started = now.minusWeeks(7)) to "old", passed.copy(late = true) to "late", passed.copy(writing = 24) to "failed",
            passed.copy(writing = null, reviewed = false) to "feedback", passed.copy(writing = null) to "mock", passed.copy(writing = null, submitted = false, reviewed = false) to "letter",
            // The key alone reaches the pass mark here, but a mock without the points of its letter shows nothing about the letter.
            passed.copy(points = 140.0, writing = null, reviewed = false) to "feedback", passed.copy(points = 140.0, writing = null, submitted = false, reviewed = false) to "letter"))
            assertEquals(95 to reason, ready(70, 58, 9, mock).let { it.percent to it.missing })
        assertEquals(100, ready(70, 58, 9, passed.copy(points = 140.0, writing = 0)).percent)
        assertNull(Bars.readiness(emptyList(), null, rules.copy(reserve = null), passed, now))
    }

    @Test
    fun `a stale or incomplete translation falls back to the base language`() {
        val item = Item(prompt = "?", options = listOf("a", "b"), answer = 0, explanation = "base")
        val info = ExamInfo("t", "T", "B1", "de", "en", null, listOf(PartType("x", "X")), emptyList(), emptyList(), listOf(skill))
        val exam = Exam(info, mapOf("x" to List(3) { Task("$it", 2, "draft", items = listOf(item)) }), emptyList(), emptyList(), java.io.File("."))
        val translated = exam.translated(Translation("ru", explanations = mapOf(
            "tasks/x/0" to Explanations(2, listOf("translated")), "tasks/x/1" to Explanations(1, listOf("stale")), "tasks/x/2" to Explanations(2, emptyList()))))
        assertEquals(listOf("translated", "base", "base"), translated.tasks.getValue("x").map { it.items.single().explanation })
        assertEquals("Word order", translated.skill("verb_order")!!.label)
    }

    @Test
    fun `next skill prefers mistakes that keep coming back`() {
        fun error(skill: String?) = LetterError("q", "c", skill, null, "")
        assertEquals("cases", LetterReview.nextSkill(listOf(error("tenses"), error("cases")), mapOf("cases" to 2)))
        assertEquals("tenses", LetterReview.nextSkill(listOf(error("tenses"), error("cases")), emptyMap()))
        assertNull(LetterReview.nextSkill(listOf(error(null)), mapOf("cases" to 5)))
    }

    @Test
    fun `apps without a choice of an exam keep the first one and a letter is reviewed at the level of its own`(@TempDir folder: Path) {
        for ((id, level) in listOf("telc-a2" to "A2", "telc-b1" to "B1", "telc-b2" to "B2")) folder.resolve(id).toFile().apply { mkdir() }.resolve("exam.json").writeText(
            """{"id":"$id","title":"$id","level":"$level","language":"de","explanation_language":"en","parts":[],"mock":[],"sections":[],"skills":[]}""")
        val exams = Catalog(jacksonObjectMapper(), folder.toString(), false).all(Locale.ENGLISH)
        assertEquals(listOf("telc-b1", "telc-a2", "telc-b2"), exams.map { it.info.id })
        for (exam in exams) assertTrue("in German at level ${exam.info.level}." in LetterReview.request(task, "Hallo", exam.info.level, listOf(skill), null, Locale.ENGLISH, json).instructions)
    }

    @Test
    fun `telc points weigh each part and the summary says what Schreiben needs`() {
        fun part(id: String, items: Int, max: Double?) = Part(id, id, items = List(items) { Item("$id-$it", "", listOf("a", "b"), 0, "") }, maxPoints = max)
        fun answers(right: Map<String, Int>) = json.valueToTree<JsonNode>(mapOf("0" to mapOf("answers" to
            right.flatMap { (id, count) -> List(count) { "$id-$it" to 0 } }.toMap())))
        fun mock(percent: Int, vararg parts: Part) = listOf(Block("A", 0, parts.toList()),
            Block("Schreiben", 30, written = WrittenRules(percent, 45.0, listOf(Subtest("Lesen", listOf("l1", "l2")), Subtest("Hören", listOf("h1"))))))
        val weighted = arrayOf(part("l1", 10, 25.0), part("l2", 10, 15.0), part("h1", 5, 25.0))

        val result = Scoring.result(mock(60, *weighted), answers(mapOf("l1" to 7, "l2" to 3, "h1" to 5)))
        @Suppress("UNCHECKED_CAST") val sections = result.getValue("sections") as List<Map<String, Any>>
        assertEquals(listOf(17.5, 4.5, 25.0), sections.map { it["points"] })
        @Suppress("UNCHECKED_CAST") val written = result.getValue("written") as Map<String, Any>
        assertEquals(listOf(22.0, 25.0), (written["subtests"] as List<Map<String, Any>>).map { it["points"] })
        // 60 % of 65 key-scored points and 45 for Schreiben is 66, so the letter needs 19 more.
        assertEquals(listOf(47.0, 65.0, 66.0, 19.0), listOf("points", "max_points", "pass_points", "writing_needed").map { written[it] })
        assertEquals(0.0, (Scoring.result(mock(50, *weighted), answers(mapOf("l1" to 10, "l2" to 10, "h1" to 5)))["written"] as Map<*, *>)["writing_needed"])

        // A part without a weight leaves no summary: a partial total would look like a fail. Practice has no rules at all.
        assertNull(Scoring.result(mock(60, part("l1", 10, 25.0), part("l2", 10, null), part("h1", 5, 25.0)), answers(emptyMap()))["written"])
        assertNull(Scoring.result(listOf(Block("A", 0, weighted.toList())), answers(emptyMap()))["written"])
    }

    @Test
    fun `bars follow the latest results and say when they are an estimate`() {
        val sections = listOf(Section("lesen", "Lesen", listOf("l1", "l2")), Section("hoeren", "Hören", listOf("h1")))
        val rules = Written(60, 45.0, listOf("lesen", "hoeren"), mapOf("l1" to 25.0, "l2" to 15.0, "h1" to 25.0))
        fun result(score: Int, mock: Boolean = false) = PartResult(java.util.UUID.randomUUID(), "2026-01-01T10:00:00Z", mock, score, 10)
        fun bars(vararg results: Pair<String, List<PartResult>>) = Bars.sections(sections, { it.uppercase() }, rules, results.toMap())

        // Only three results count, and the mock among them twice: (2 × 8 + 5 + 4) / 40.
        val lesen = bars("l1" to listOf(result(8, mock = true), result(5), result(4), result(0))).first()
        assertEquals(listOf(65 to false, null to false), lesen.parts.map { it.percent to it.estimate })
        assertEquals(3, lesen.parts.first().results.size)
        // A section waits for all of its parts, and the points wait for all sections.
        assertNull(lesen.percent)
        assertNull(Bars.points(listOf(lesen), rules))

        // One mock counts as two results, so one more is missing. The estimate passes on to the section and the sum.
        val all = bars("l1" to List(3) { result(8) }, "l2" to listOf(result(4, mock = true)), "h1" to List(3) { result(5) })
        assertEquals(listOf(false, true), all.first().parts.map { it.estimate })
        // 20 of 25 and 6 of 15 points.
        assertEquals(listOf(65 to true, 50 to false), all.map { it.percent to it.estimate })
        // 20, 6 and 12.5 points. The sum is rounded down, so Schreiben has to bring the missing half as well.
        assertEquals(PointsBar(38, 65, 45, 66, 28, true), Bars.points(all, rules))
        assertEquals(0, Bars.points(bars(*listOf("l1", "l2", "h1").map { it to List(3) { result(10) } }.toTypedArray()), rules.copy(pass_percent = 50))!!.writing_needed)
        // 62.5 of the 63 points that pass are not enough yet.
        val close = bars("l1" to List(3) { result(9) }, "l2" to List(3) { result(10) }, "h1" to List(3) { result(10) })
        assertEquals(PointsBar(62, 65, 45, 63, 1, false), Bars.points(close, rules.copy(pass_percent = 57)))
        assertNull(Bars.points(all, null))
    }

    @Test
    fun `a skill fills its bar on the way to the level of the exam and ends with a letter`() {
        assertEquals(0, Bars.skill("B1", "A1", 0, false))
        // The example of ADR 0030: (1 + 6/9) / 3 of the way.
        assertEquals(50, Bars.skill("B1", "A2", 6, false))
        assertEquals(60, Bars.skill("B1", "A2", 6, true))
        // Practice alone ends at 90 %, also above the level of the exam.
        assertEquals(listOf(90, 90, 100), listOf(Bars.skill("B1", "B1", 10, false), Bars.skill("B1", "C1", 0, false), Bars.skill("B1", "B2", 3, true)))
    }

    @Test
    fun `a server reachable from outside needs an explicit choice about drafts`() {
        PublicContent("127.0.0.1", "none", "")
        PublicContent("0.0.0.0", "none", "true")
        assertFailsWith<IllegalStateException> { PublicContent("0.0.0.0", "none", "") }
        assertFailsWith<IllegalStateException> { PublicContent("127.0.0.1", "native", "") }
    }

    @Test
    fun `limiter refuses the request above the limit and names the time`() {
        val limiter = Limiter()
        repeat(3) { limiter.take("a", Limit(3, Duration.ofHours(1))) }
        val refusal = assertFailsWith<ApiError> { limiter.take("a", Limit(3, Duration.ofHours(1))) }
        assertEquals("rate_limited", refusal.code)
        assertEquals(true, refusal.retryAt != null)
        limiter.take("b", Limit(3, Duration.ofHours(1)))
    }

    @Test
    fun `migration keeps sessions, reviews and repeated letters of the previous version`() {
        postgres.createConnection("").use { it.createStatement().execute("create database legacy") }
        val source = DriverManagerDataSource(postgres.jdbcUrl.replace("/${postgres.databaseName}", "/legacy"), postgres.username, postgres.password)
        Flyway.configure().dataSource(source).target("4").load().migrate()
        val db = JdbcClient.create(source)
        db.sql("""insert into attempt(id,learner,mode,step,result,submitted_at,practiced_at,retested_at,retest,feedback,skill) values
            ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000aa','mock',2,'{}',now(),now(),now(),'Lieber Paul','Review','register')""").update()
        db.sql("insert into feedback_call(attempt_id,duration_ms,success,model) values('00000000-0000-0000-0000-000000000001',5,true,'m')").update()
        Flyway.configure().dataSource(source).load().migrate()
        val learner = Sessions(db, "", "").learner("Bearer 00000000-0000-0000-0000-0000000000aa")
        val tx = TransactionTemplate(DataSourceTransactionManager(source))
        val archive = AudioArchive(db, Catalog(jacksonObjectMapper(), "../../content", false), tx)
        val history = Attempts(db, json, archive, SkillLevels(db)).history(learner, null)
        assertEquals(2, history.size)
        assertEquals("Lieber Paul", history.single { it.mode == "schreiben" }.letter)
        assertEquals("Review", history.single { it.mode == "mock" }.review!!.path("summary").asString())
        assertEquals(listOf("treffen-im-park"), db.sql("select task from attempt_task where type='writing' and opened_at is not null").query(String::class.java).list())
        assertEquals("done", db.sql("select status from ai_call").query(String::class.java).single())
    }
}
