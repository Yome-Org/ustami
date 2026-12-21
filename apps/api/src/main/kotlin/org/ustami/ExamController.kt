package org.ustami

import java.io.File
import java.time.OffsetDateTime
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.JsonNode

data class Item(val id: String, val prompt: String, val options: List<String>, val answer: Int, val explanation: String)
data class Part(val label: String, val passage: String?, val audio: String?, val items: List<Item>)
data class Block(val label: String, val minutes: Long, val parts: List<Part>, val writing: String?)
data class Exam(val version: Int, val blocks: List<Block>, val retest: String)
data class Submission(val answers: Map<String, Int> = emptyMap(), val writing: String = "")
data class MetricQuery(val metric: String, val from: String? = null, val to: String? = null)
data class Attempt(val mode: String, val step: Int, val deadline: OffsetDateTime?, val answers: JsonNode, val result: JsonNode?, val skill: String?)

@RestController
class ExamController(
    private val db: JdbcClient,
    private val json: ObjectMapper,
    @Value("\${USTAMI_CONTENT:../../content/telc-b1}") content: String,
    @Value("\${USTAMI_METRICS:../../analytics/metrics.json}") metrics: String,
    @Value("\${USTAMI_OWNER_TOKEN:}") private val owner: String,
    @Value("\${USTAMI_AGENT_TOKEN:}") private val agent: String,
    private val feedbackProvider: WritingFeedback,
) {
    private val exam = json.readValue(File(content, "modelltest-v1.json"), Exam::class.java)
    private val fixture = json.readTree(File(content, "sprachbausteine-pilot.json"))
    private val audio = File(content, "audio")
    private val metricIds = setOf("first_mock_starts", "learning_cycle_completion_7d")
    private val catalog = json.readTree(File(metrics))
    private val practiceBlock = Block("Sprachbausteine", 0, listOf(Part(
        fixture.path("title").asText(),
        fixture.path("paragraphs").joinToString("\n\n") { it.asText() }, null,
        fixture.path("items").values().map { item ->
            val options = listOf("a", "b", "c")
            Item("practice-${item.path("gap").asInt()}", "Lücke ${item.path("gap").asInt()}",
                options.map { item.path("options").path(it).asText() },
                options.indexOf(item.path("correctOption").asText()), item.path("explanation").asText())
        }
    )), null)

    @GetMapping("/health")
    fun health() = mapOf("status" to "ok")

    @GetMapping("/api/audio/{name}")
    fun audio(@PathVariable name: String): org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> {
        val file = File(audio, name)
        if (name !in exam.blocks.flatMap { it.parts }.mapNotNull { it.audio } || !file.isFile)
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return org.springframework.http.ResponseEntity.ok()
            .contentType(org.springframework.http.MediaType.parseMediaType("audio/mp4"))
            .body(org.springframework.core.io.FileSystemResource(file))
    }

    @PostMapping("/api/sessions")
    fun session() = mapOf("token" to UUID.randomUUID().toString())

    @PostMapping("/api/attempts")
    fun start(@RequestHeader("Authorization") auth: String, @RequestParam mode: String,
              @RequestParam id: UUID, @RequestParam(required = false) parent: UUID?): Map<String, Any?> {
        val learner = learner(auth)
        if (mode !in listOf("mock", "practice", "lesen", "hoeren", "schreiben")) bad("Unknown mode")
        val skill = parent?.let {
            val source = read(it, learner)
            if (mode != "practice" || source.mode != "mock" || source.result == null) bad("Invalid practice source")
            source.skill
        }
        db.sql("insert into attempt(id, learner, mode, deadline, parent_id, skill) values (:id,:learner,:mode,:deadline,:parent,:skill) on conflict do nothing")
            .param("id", id).param("learner", learner).param("mode", mode)
            .param("deadline", deadline(blocks(mode, skill).first())).param("parent", parent).param("skill", skill).update()
        val attempt = read(id, learner)
        if (attempt.mode != mode) bad("Attempt mode already set")
        return view(id, attempt)
    }

    @GetMapping("/api/attempts/{id}")
    fun get(@PathVariable id: UUID, @RequestHeader("Authorization") auth: String) = view(id, read(id, learner(auth)))

    @PutMapping("/api/attempts/{id}/blocks/{step}")
    @Transactional
    fun submit(@PathVariable id: UUID, @PathVariable step: Int, @RequestHeader("Authorization") auth: String,
               @RequestBody submission: Submission): Map<String, Any?> {
        val learner = learner(auth)
        val attempt = read(id, learner, lock = true)
        if (step < 0 || step > attempt.step) bad("Unexpected step")
        if (attempt.result != null || step < attempt.step) return view(id, attempt)
        val blocks = blocks(attempt.mode, attempt.skill)
        val items = blocks[step].parts.flatMap { it.items }
        if (submission.answers.any { (key, answer) -> items.none { it.id == key && answer in it.options.indices } }) bad("Invalid answer")
        if (submission.writing.length > 5000) bad("Writing is too long")
        val expired = attempt.deadline?.isBefore(OffsetDateTime.now()) == true
        val data = mutableMapOf<String, Any>()
        for (index in 0 until step) data[index.toString()] = attempt.answers.path(index.toString())
        data[step.toString()] = mapOf("answers" to submission.answers, "writing" to submission.writing, "overdue" to expired)
        val encoded = json.writeValueAsString(data)
        if (step + 1 < blocks.size) {
            db.sql("update attempt set step=:step, deadline=:deadline, answers=cast(:answers as jsonb) where id=:id")
                .param("step", step + 1).param("deadline", deadline(blocks[step + 1])).param("answers", encoded).param("id", id).update()
        } else {
            val submitted = json.readTree(encoded)
            val sections = blocks.flatMapIndexed { index, block ->
                val answers = submitted.path(index.toString()).path("answers")
                block.parts.map { part ->
                    val rows = part.items.map { item ->
                        val choice = answers.path(item.id).asInt(-1)
                        mapOf("prompt" to item.prompt, "selected" to item.options.getOrNull(choice), "correct" to item.options[item.answer],
                            "passed" to (choice == item.answer), "explanation" to item.explanation)
                    }
                    mapOf("label" to part.label, "score" to rows.count { it["passed"] == true }, "total" to rows.size, "answers" to rows)
                }
            }
            val letter = submitted.path(step.toString()).path("writing").asText()
            val result = mapOf("sections" to sections, "writingSubmitted" to letter.isNotBlank(),
                "overdue" to blocks.indices.any { submitted.path(it.toString()).path("overdue").asBoolean() })
            db.sql("update attempt set answers=cast(:answers as jsonb), result=cast(:result as jsonb), submitted_at=now() where id=:id")
                .param("answers", encoded).param("result", json.writeValueAsString(result)).param("id", id).update()
        }
        return view(id, read(id, learner))
    }

    @PostMapping("/api/attempts/{id}/view")
    fun viewed(@PathVariable id: UUID, @RequestHeader("Authorization") auth: String) {
        read(id, learner(auth))
        db.sql("update attempt set viewed_at=coalesce(viewed_at,now()) where id=:id and submitted_at is not null").param("id", id).update()
    }

    @PostMapping("/api/attempts/{id}/feedback")
    @Transactional
    fun feedback(@PathVariable id: UUID, @RequestHeader("Authorization") auth: String): org.springframework.http.ResponseEntity<Map<String, String>> {
        val attempt = read(id, learner(auth), lock = true)
        val letter = attempt.answers.path(attempt.step.toString()).path("writing").asText()
        if (attempt.mode !in listOf("mock", "schreiben") || attempt.result == null || letter.isBlank()) bad("No submitted letter")
        val cached = db.sql("select feedback from attempt where id=:id and feedback is not null")
            .param("id", id).query(String::class.java).optional()
        if (cached.isPresent) return org.springframework.http.ResponseEntity.ok(mapOf("feedback" to cached.get()))
        if (!feedbackProvider.configured) return org.springframework.http.ResponseEntity.status(503).body(mapOf("error" to "AI feedback is not configured"))
        val started = System.nanoTime()
        val review = runCatching { feedbackProvider.review(exam.blocks.last().writing.orEmpty(), letter) }
        val elapsed = (System.nanoTime() - started) / 1_000_000
        val report = review.getOrNull()
        db.sql("insert into feedback_call(attempt_id,duration_ms,success,input_tokens,output_tokens,model) values(:id,:ms,:success,:input,:output,:model)")
            .param("id", id).param("ms", elapsed).param("success", report != null).param("input", report?.inputTokens)
            .param("output", report?.outputTokens).param("model", feedbackProvider.model).update()
        if (report == null) return org.springframework.http.ResponseEntity.status(502).body(mapOf("error" to "AI feedback failed"))
        db.sql("update attempt set feedback=:feedback, skill=:skill where id=:id")
            .param("feedback", report.text).param("skill", report.skill).param("id", id).update()
        return org.springframework.http.ResponseEntity.ok(mapOf("feedback" to report.text))
    }

    @PostMapping("/api/attempts/{id}/practice")
    fun practice(@PathVariable id: UUID, @RequestHeader("Authorization") auth: String, @RequestParam completed: UUID): Map<String, String> {
        val learner = learner(auth)
        val attempt = read(id, learner)
        if (attempt.mode != "mock" || attempt.result == null) bad("Submit a mock first")
        val drill = read(completed, learner)
        if (drill.mode != "practice" || drill.result == null) bad("Complete the practice exercise first")
        val linked = db.sql("select exists(select 1 from attempt where id=:completed and parent_id=:id)")
            .param("completed", completed).param("id", id).query(Boolean::class.javaObjectType).single()
        if (!linked) bad("Practice belongs to a different attempt")
        db.sql("update attempt set practiced_at=coalesce(practiced_at,now()) where id=:id").param("id", id).update()
        return mapOf("prompt" to exam.retest)
    }

    @PutMapping("/api/attempts/{id}/retest")
    fun retest(@PathVariable id: UUID, @RequestHeader("Authorization") auth: String, @RequestBody submission: Submission) {
        read(id, learner(auth))
        if (submission.writing.isBlank() || submission.writing.length > 5000) bad("Invalid writing")
        db.sql("update attempt set retest=coalesce(retest,:letter), retested_at=coalesce(retested_at,now()) where id=:id and practiced_at is not null")
            .param("letter", submission.writing).param("id", id).update().also { if (it == 0) bad("Complete practice first") }
    }

    @GetMapping("/internal/analytics/v1/summary")
    fun stats(@RequestHeader("Authorization", required = false) auth: String?,
              @RequestParam(required = false) from: String?, @RequestParam(required = false) to: String?): Map<String, Long> {
        requireAnalytics(auth)
        val start = boundary(from, "1970-01-01")
        val end = boundary(to, "9999-12-31")
        if (!start.isBefore(end)) bad("Invalid period")
        val funnel = db.sql("""
            with first_mocks as (
                select distinct on (learner) started_at, submitted_at, viewed_at, practiced_at, retested_at
                from attempt where mode='mock' order by learner, started_at, id
            )
            select count(*) as started, count(submitted_at) as submitted, count(viewed_at) as viewed,
                   count(practiced_at) as practiced, count(retested_at) as retested,
                   count(*) filter (where started_at + interval '168 hours' <= now()) as eligible_7d,
                   count(*) filter (where started_at + interval '168 hours' <= now()
                       and viewed_at <= practiced_at and practiced_at <= retested_at
                       and retested_at <= started_at + interval '168 hours') as completed_7d,
                   (select count(*) from attempt where mode<>'mock' and submitted_at is not null
                       and started_at >= :start and started_at < :end) as sections
            from first_mocks where started_at >= :start and started_at < :end
        """).param("start", start).param("end", end).query { rs, _ ->
            listOf("started", "submitted", "viewed", "practiced", "retested", "eligible_7d", "completed_7d", "sections").associateWith(rs::getLong)
        }.single()
        val operations = db.sql("""
            select count(*) as feedback_calls, count(*) filter (where not success) as feedback_failures,
                   coalesce(round(percentile_cont(0.95) within group (order by duration_ms)), 0) as feedback_p95_ms
            from feedback_call where created_at >= :start and created_at < :end
        """).param("start", start).param("end", end).query { rs, _ ->
            listOf("feedback_calls", "feedback_failures", "feedback_p95_ms").associateWith(rs::getLong)
        }.single()
        return funnel + operations
    }

    @GetMapping("/internal/analytics/v1/catalog")
    fun metrics(@RequestHeader("Authorization", required = false) auth: String?): Map<String, Any> {
        requireAnalytics(auth)
        return mapOf("schema_version" to catalog.path("schema_version").asInt(), "metrics" to metricDefinitions(),
            "available_filters" to listOf("from", "to"))
    }

    @PostMapping("/internal/analytics/v1/query")
    fun query(@RequestHeader("Authorization", required = false) auth: String?, @RequestBody query: MetricQuery): Map<String, Any?> {
        requireAnalytics(auth)
        val definition = metricDefinitions().find { it.path("id").asText() == query.metric } ?: bad("Unknown metric")
        val summary = stats(auth, query.from, query.to)
        val denominator = if (query.metric == "learning_cycle_completion_7d") summary.getValue("eligible_7d") else null
        val numerator = if (denominator == null) summary.getValue("started") else summary.getValue("completed_7d")
        return mapOf("metric" to query.metric, "version" to definition.path("version").asInt(), "from" to query.from,
            "to" to query.to, "timezone" to "UTC", "as_of" to OffsetDateTime.now(ZoneOffset.UTC).toString(),
            "numerator" to numerator, "denominator" to denominator,
            "value" to when (denominator) { null -> numerator; 0L -> null; else -> numerator.toDouble() / denominator })
    }

    private fun metricDefinitions() = catalog.path("metrics").values().filter { it.path("id").asText() in metricIds }

    private fun requireAnalytics(auth: String?) {
        if (auth == null || listOf(owner, agent).none { it.isNotBlank() && auth == "Bearer $it" })
            throw ResponseStatusException(HttpStatus.FORBIDDEN)
    }

    private fun boundary(value: String?, fallback: String): OffsetDateTime =
        runCatching { LocalDate.parse(value ?: fallback).atStartOfDay().atOffset(ZoneOffset.UTC) }
            .getOrElse { bad("Expected a date in YYYY-MM-DD format") }

    private fun blocks(mode: String, skill: String?): List<Block> = when (mode) {
        "mock" -> exam.blocks
        "lesen" -> listOf(exam.blocks[0].copy(label = "Lesen", minutes = 0, parts = exam.blocks[0].parts.take(3)))
        "hoeren" -> listOf(exam.blocks[1].copy(minutes = 0))
        "schreiben" -> listOf(exam.blocks[2].copy(minutes = 0))
        else -> listOf(skill?.let(drills::get) ?: practiceBlock)
    }
    private fun deadline(block: Block) = if (block.minutes == 0L) null else OffsetDateTime.now().plusMinutes(block.minutes)
    private fun bad(message: String): Nothing = throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)
    private fun learner(auth: String): UUID = runCatching { UUID.fromString(auth.removePrefix("Bearer ")) }
        .getOrElse { throw ResponseStatusException(HttpStatus.UNAUTHORIZED) }

    private fun read(id: UUID, learner: UUID, lock: Boolean = false): Attempt {
        val sql = "select mode,step,deadline,answers,result,skill from attempt where id=:id and learner=:learner"
        return db.sql(if (lock) "$sql for update" else sql).param("id", id).param("learner", learner)
            .query { rs, _ -> Attempt(rs.getString("mode"), rs.getInt("step"), rs.getObject("deadline", OffsetDateTime::class.java),
                json.readTree(rs.getString("answers")), rs.getString("result")?.let { json.readTree(it) }, rs.getString("skill")) }
            .optional().orElseThrow { ResponseStatusException(HttpStatus.NOT_FOUND) }
    }

    private fun view(id: UUID, attempt: Attempt): Map<String, Any?> {
        val block = blocks(attempt.mode, attempt.skill)[attempt.step]
        return mapOf("id" to id, "mode" to attempt.mode, "step" to attempt.step, "deadline" to attempt.deadline?.toString(),
            "block" to if (attempt.result != null) null else mapOf(
                "label" to block.label, "writing" to block.writing,
                "parts" to block.parts.map { part -> mapOf("label" to part.label, "passage" to part.passage,
                    "audio" to part.audio, "items" to part.items.map { item ->
                        mapOf("id" to item.id, "prompt" to item.prompt, "options" to item.options)
                    }) }),
            "result" to attempt.result)
    }

    private val drills = mapOf(
        "verb_order" to Block("Порядок слов", 0, listOf(Part("Nebensätze", null, null, listOf(
            Item("weil-1", "Ich komme später, weil …", listOf("ich noch arbeiten muss", "ich muss noch arbeiten", "muss ich noch arbeiten"), 0,
                "После weil спрягаемый глагол ставится в конец придаточного предложения."),
            Item("verb-2", "Morgen …", listOf("ich bringe Werkzeug mit", "bringe ich Werkzeug mit", "mitbringe ich Werkzeug"), 1,
                "В повествовательном главном предложении глагол занимает вторую позицию.")
        ))), null),
        "register" to Block("Регистр письма", 0, listOf(Part("Anrede und Gruß", null, null, listOf(
            Item("register-1", "Sie schreiben zum ersten Mal an Frau Weber von der Hausverwaltung.",
                listOf("Hallo Sabine!", "Hi!", "Sehr geehrte Frau Weber,"), 2, "В первом деловом письме подходит формальное обращение."),
            Item("register-2", "Sie schreiben an Ihren Freund Paul.", listOf("Liebe Grüße", "Hochachtungsvoll", "Sehr geehrte Damen und Herren"), 0,
                "В личном письме другу естественно закончить письмо словами Liebe Grüße.")
        ))), null)
    )
}
