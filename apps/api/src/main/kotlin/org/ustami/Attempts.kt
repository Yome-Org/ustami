package org.ustami

import java.sql.ResultSet
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode

data class Submission(val answers: Map<String, Int> = emptyMap(), val writing: String = "", val texts: Map<String, String> = emptyMap())

data class Attempt(val id: UUID, val exam: String, val mode: String, val step: Int, val deadline: OffsetDateTime?, val answers: JsonNode,
                   val result: JsonNode?, val review: JsonNode?, val skill: String?, val focusSkill: String?,
                   val contentHash: String?, val parent: UUID?, val startedAt: OffsetDateTime, val submittedAt: OffsetDateTime?,
                   /** Only in the history: the section an unfinished mock stopped in, named as in the snapshot that its screen shows. */
                   val openBlock: String? = null, val practice: String? = null, val level: String? = null) {
    val letter: String get() = answers.path(step.toString()).path("writing").asString("")
    /** A timed block is opened by a separate action: before it there is time to check the sound and take a break. */
    fun ready(block: Block) = block.minutes == 0L || deadline != null
    /** Clients parse whole seconds in UTC. */
    val deadlineText get() = deadline?.toInstant()?.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)?.toString()
}

/**
 * Serialises a learner's paid calls with the deletion of that learner's attempts. Admitting a call, settling it and
 * deleting attempts take this lock first, so a call record can neither appear nor be locked halfway through a deletion.
 * Its seed differs from the lock that guards seen tasks, which is taken after the attempt row.
 */
fun JdbcClient.lockPaidCalls(learner: UUID) {
    sql("select 1 from pg_advisory_xact_lock(hashtextextended(:learner, 1))").param("learner", learner.toString()).query(Int::class.javaObjectType).single()
}

/** Checks answers against the key. A late submission is accepted and marked. */
object Scoring {
    private class Scored(val part: Part, val rows: List<Map<String, Any?>>) {
        val score = rows.count { it["passed"] == true }
        /** Every item of a part weighs the same: 7 of 10 in a part worth 25 gives 17.5. */
        val points = part.maxPoints?.let { it * score / rows.size }
    }

    /** A mock keeps the rules of the written exam in its snapshot, so its result also has telc points of the written exam. */
    fun result(blocks: List<Block>, submitted: JsonNode): Map<String, Any> {
        val scored = blocks.flatMapIndexed { index, block ->
            val answers = submitted.path(index.toString()).path("answers")
            block.parts.map { part ->
                Scored(part, part.items.map { item ->
                    val choice = answers.path(item.id).asInt(-1)
                    mapOf("prompt" to item.prompt, "selected" to item.options.getOrNull(choice), "correct" to item.options[item.answer],
                        "passed" to (choice == item.answer), "explanation" to item.explanation)
                })
            }
        }
        val sections = scored.map {
            mapOf("label" to it.part.label, "score" to it.score, "total" to it.rows.size) +
                (it.points?.let { points -> mapOf("points" to points, "max_points" to it.part.maxPoints) } ?: emptyMap()) +
                mapOf("answers" to it.rows)
        }
        // Short practice is grouped by skill, so mixed practice shows which of them needs more work.
        val practised = blocks.flatMapIndexed { index, block ->
            val texts = submitted.path(index.toString()).path("texts")
            block.exercises.groupBy { it.section }.map { (label, exercises) ->
                val rows = exercises.map { it.row(texts.path(it.id).asString("")) }
                mapOf("label" to label, "score" to rows.count { it["passed"] == true }, "total" to rows.size, "answers" to rows)
            }
        }
        return mapOf("sections" to sections + practised,
            "writingSubmitted" to blocks.indices.any { submitted.path(it.toString()).path("writing").asString("").isNotBlank() },
            "overdue" to blocks.indices.any { submitted.path(it.toString()).path("overdue").asBoolean(false) }) +
            (blocks.firstNotNullOfOrNull { it.written }?.let { written(it, scored) }?.let { mapOf("written" to it) } ?: emptyMap())
    }

    /**
     * Points of the written exam. Schreiben gets no score from the AI, so the summary says how many of its points
     * would still be needed for the pass mark. Without a weight for every subtest part there is no summary:
     * an incomplete total would look like a fail.
     */
    private fun written(rules: WrittenRules, scored: List<Scored>): Map<String, Any>? {
        val byPart = scored.associateBy { it.part.id }
        val subtests = rules.subtests.map { subtest ->
            val parts = subtest.parts.map { byPart[it]?.takeIf { part -> part.points != null } ?: return null }
            mapOf("label" to subtest.label, "points" to parts.sumOf { it.points!! }, "max_points" to parts.sumOf { it.part.maxPoints!! })
        }
        val points = subtests.sumOf { it.getValue("points") as Double }
        val max = subtests.sumOf { it.getValue("max_points") as Double }
        val pass = (max + rules.writingMaxPoints) * rules.passPercent / 100
        return mapOf("subtests" to subtests, "points" to points, "max_points" to max, "writing_max_points" to rules.writingMaxPoints,
            "pass_points" to pass, "writing_needed" to maxOf(0.0, pass - points))
    }
}

@Component
class Attempts(private val db: JdbcClient, private val json: ObjectMapper, private val audio: AudioArchive, private val levels: SkillLevels) {
    private val columns = "id,exam,mode,step,deadline,answers,result,review,skill,focus_skill,content_hash,parent_id,started_at,submitted_at,practice,level"
    private val blockList = object : TypeReference<List<Block>>() {}

    fun read(id: UUID, learner: UUID, lock: Boolean = false): Attempt =
        db.sql("select $columns from attempt where id=:id and learner=:learner" + if (lock) " for update" else "")
            .param("id", id).param("learner", learner).query { rs, _ -> map(rs) }.optional().orElseThrow { ApiError(HttpStatus.NOT_FOUND, "not_found") }

    /** The latest attempts for one exam, or for each of them when [exam] is null. The limit counts per exam, so no exam pushes out another. */
    fun history(learner: UUID, exam: String?): List<Attempt> =
        // Unfinished attempts in the old format have no content snapshot and cannot be continued.
        // One statement reads the section together with its deadline, because a submission changes both.
        db.sql("""select $columns, case when mode='mock' and submitted_at is null
                then (select body->step->>'label' from content_snapshot where hash=content_hash) end open_block
            from (select *, row_number() over (partition by exam order by started_at desc, id) place from attempt
                where learner=:learner and (cast(:exam as text) is null or exam=:exam) and (submitted_at is not null or content_hash is not null)) recent
            where place<=200 order by started_at desc, id""")
            .param("learner", learner).param("exam", exam).query { rs, _ -> map(rs).copy(openBlock = rs.getString("open_block")) }.list()

    /**
     * All reviewed letters and drills for the timeline, without their answers and results. The list of the history ends after
     * 200 attempts, but what an older letter proved about a skill still holds.
     */
    fun milestones(learner: UUID, exam: String?): List<Attempt> =
        db.sql("""select ${columns.replace("answers,result", "'{}'::jsonb answers,null::jsonb result")} from attempt
            where learner=:learner and (cast(:exam as text) is null or exam=:exam) and submitted_at is not null
                and (review is not null or (mode='drill' and skill is not null))""")
            .param("learner", learner).param("exam", exam).query { rs, _ -> map(rs) }.list()

    fun blocks(attempt: Attempt): List<Block> = attempt.contentHash?.let { hash ->
        json.readValue(db.sql("select body from content_snapshot where hash=:hash").param("hash", hash).query(String::class.java).single(), blockList)
    } ?: emptyList()

    fun create(id: UUID, learner: UUID, exam: String, mode: String, material: Material, parent: UUID?, skill: String?, focus: String?,
               discardable: Boolean = false): Boolean {
        val blocks = material.blocks.map { block ->
            block.copy(parts = block.parts.map { part -> part.copy(audioHash = part.audio?.let { audio.hash(exam, it) }) })
        }
        val body = json.writeValueAsString(blocks)
        val hash = sha256(body)
        db.sql("insert into content_snapshot(hash,body) values(:hash,cast(:body as jsonb)) on conflict do nothing").param("hash", hash).param("body", body).update()
        val added = db.sql("""insert into attempt(id,learner,exam,mode,parent_id,skill,focus_skill,content_hash,discardable,practice,level)
            values(:id,:learner,:exam,:mode,:parent,:skill,:focus,:hash,:discardable,:practice,:level) on conflict do nothing""")
            .param("id", id).param("learner", learner).param("exam", exam).param("mode", mode).param("parent", parent).param("skill", skill)
            .param("focus", focus).param("hash", hash).param("discardable", discardable)
            .param("practice", material.round?.practice).param("level", material.round?.level).update()
        if (added == 0) return false
        for (pick in material.picks) db.sql("""insert into attempt_task(attempt_id,block,type,task,version,repeated)
            values(:id,:block,:type,:task,:version,:repeated)""")
            .param("id", id).param("block", pick.block).param("type", pick.type).param("task", pick.task).param("version", pick.version)
            .param("repeated", pick.repeated).update()
        blocks.flatMap { it.exercises }.forEachIndexed { position, exercise ->
            db.sql("insert into attempt_exercise(attempt_id,position,exercise,format,repeated) values(:id,:position,:exercise,:format,:repeated)")
                .param("id", id).param("position", position).param("exercise", exercise.id).param("format", exercise.format)
                .param("repeated", exercise.repeated).update()
        }
        if (blocks[0].minutes == 0L) opened(id, 0)
        return true
    }

    /** A reopened attempt can have a draft on another device. This update serialises with automatic deletion. */
    fun keep(id: UUID, learner: UUID) {
        db.sql("update attempt set discardable=false where id=:id and learner=:learner and discardable")
            .param("id", id).param("learner", learner).update()
    }

    /** A task counts as seen once the learner has looked at it. An abandoned mock does not use up the blocks that were never opened. */
    fun opened(id: UUID, block: Int) {
        db.sql("""select 1 from attempt, lateral pg_advisory_xact_lock(hashtextextended(learner::text, 0)) where id=:id""")
            .param("id", id).query(Int::class.javaObjectType).single()
        db.sql("""update attempt_task current set opened_at=clock_timestamp(), repeated=($previouslyOpened)
            from attempt owner where current.attempt_id=:id and current.block=:block and current.opened_at is null and owner.id=current.attempt_id""")
            .param("id", id).param("block", block).update()
    }

    /**
     * Moves the attempts of a guest to a profile. A task that both have opened was new only the first time, otherwise it would
     * count twice in Progress. The attempts move first and the lock of [opened] follows, in the order of the other writers. A task that
     * another device opens in the profile meanwhile is either seen here or waits and then sees the moved attempts.
     */
    fun join(guest: UUID, learner: UUID) {
        val moved = db.sql("update attempt set learner=:learner where learner=:guest returning id")
            .param("learner", learner).param("guest", guest).query(UUID::class.java).list()
        if (moved.isEmpty()) return
        db.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:learner, 0))").param("learner", learner.toString()).query(Int::class.javaObjectType).single()
        db.sql("""update attempt_task current set repeated=true from attempt owner
            where owner.id=current.attempt_id and owner.learner=:learner and not current.repeated
            and exists(select 1 from attempt_task previous join attempt other on other.id=previous.attempt_id
                where other.learner=:learner and other.exam=owner.exam and (other.id in (:moved))<>(owner.id in (:moved))
                and previous.type=current.type and previous.task=current.task
                and (previous.opened_at, previous.attempt_id) < (current.opened_at, current.attempt_id))""")
            .param("learner", learner).param("moved", moved).update()
    }

    /** Task types of the block for which the pool had nothing new. */
    fun repeated(id: UUID, block: Int): Set<String> =
        db.sql("""select current.type from attempt_task current join attempt owner on owner.id=current.attempt_id
            where current.attempt_id=:id and current.block=:block and
            (case when current.opened_at is null then $previouslyOpened else current.repeated end)""")
            .param("id", id).param("block", block).query { rs, _ -> rs.getString(1) }.list().toSet()

    private val previouslyOpened = """exists(select 1 from attempt_task previous
        join attempt other on other.id=previous.attempt_id
        where other.learner=owner.learner and other.exam=owner.exam and other.id<>owner.id
        and previous.type=current.type and previous.task=current.task and previous.opened_at is not null)"""

    /**
     * Deletes one attempt, or the whole history when [id] is null, with answers, letters, feedback and seen tasks.
     * The whole history includes decks, saved phrases and imported media.
     * Attempts that continued a deleted one stay without the link. Paid call records stay for the daily budget without
     * the attempt. They keep the learner until the end of their UTC day, so that clearing the history does not renew
     * the daily limit, and [AiGateway.forgetDeletedLearners] removes it after that.
     *
     * [lockPaidCalls] keeps paid calls out while the attempts go. Rows are then locked in the order other writers use:
     * call records before attempts, as when a paid call is settled, and a continuing attempt before its parent,
     * as when a drill or a letter is submitted.
     */
    fun delete(learner: UUID, id: UUID?, onlyUntouched: Boolean = false): List<UUID> {
        db.lockPaidCalls(learner)
        if (onlyUntouched) {
            // Hold the same row lock as reopening, starting a timer or submitting until the deletion commits.
            val untouched = db.sql("""select discardable and step=0 and deadline is null and submitted_at is null
                and result is null and answers='{}'::jsonb and not exists(select 1 from ai_call where attempt_id=:id)
                from attempt where id=:id and learner=:learner for update""")
                .param("id", requireNotNull(id)).param("learner", learner).query(Boolean::class.javaObjectType).optional().orElse(null)
            if (untouched == null) return emptyList()
            if (!untouched) throw ApiError(HttpStatus.CONFLICT, "attempt_not_untouched")
        }
        // Clearing the whole history also takes the saved phrases with their cards and recordings.
        if (id == null) for (table in listOf("deck", "note", "deck_import", "note_type")) db.sql("delete from $table where learner=:learner").param("learner", learner).update()
        val owned = "select id from attempt where learner=:learner" + if (id == null) "" else " and id=:id"
        fun run(sql: String) = db.sql(sql).param("learner", learner).let { if (id == null) it else it.param("id", id) }
        run("update ai_call set attempt_id=null, learner=case when day<:today then null else learner end where attempt_id in ($owned)")
            .param("today", LocalDate.now(ZoneOffset.UTC)).update()
        run("update attempt set parent_id=null where parent_id in ($owned)").update()
        val deleted = run("delete from attempt where id in ($owned) returning id").query { rs, _ -> rs.getObject(1, UUID::class.java) }.list()
        // The levels come from the answers. A learner without a history is asked for a level again. A round that is being submitted
        // holds its attempt until its levels are saved, so they are deleted after the attempts.
        if (id == null) levels.forget(learner)
        return deleted
    }

    fun exists(id: UUID): Boolean = db.sql("select exists(select 1 from attempt where id=:id)").param("id", id).query(Boolean::class.javaObjectType).single()

    /** Mistakes from the five latest reviewed letters for the same exam, except the current one. */
    fun recentErrors(learner: UUID, exam: String, except: UUID): Map<String, Int> =
        db.sql("""select error->>'skill', count(*) from (select review from attempt where learner=:learner and exam=:exam and id<>:except and review is not null
            order by submitted_at desc limit 5) letters, jsonb_array_elements(review->'errors') error where error->>'skill' is not null group by 1""")
            .param("learner", learner).param("exam", exam).param("except", except).query { rs, _ -> rs.getString(1) to rs.getInt(2) }.list().toMap()

    data class SkillState(val errors: Long, val letters: Long, val last: String?)

    /** What is known about each skill: mistakes in letters and the outcome of the latest check after practice. */
    fun skills(learner: UUID, exam: String): Map<String, SkillState> {
        val errors = db.sql("""select error->>'skill', count(*), count(distinct id) from attempt, jsonb_array_elements(review->'errors') error
            where learner=:learner and exam=:exam and review is not null and error->>'skill' is not null group by 1""")
            .param("learner", learner).param("exam", exam).query { rs, _ -> rs.getString(1) to (rs.getLong(2) to rs.getLong(3)) }.list().toMap()
        val checks = db.sql("""select distinct on (focus_skill) focus_skill, review#>>'{focus,status}' from attempt
            where learner=:learner and exam=:exam and review#>>'{focus,status}' in ('correct','repeated') order by focus_skill, submitted_at desc""")
            .param("learner", learner).param("exam", exam).query { rs, _ -> rs.getString(1) to rs.getString(2) }.list().toMap()
        return (errors.keys + checks.keys).associateWith { SkillState(errors[it]?.first ?: 0, errors[it]?.second ?: 0, checks[it]) }
    }

    private fun map(rs: ResultSet) = Attempt(rs.getObject("id", UUID::class.java), rs.getString("exam"), rs.getString("mode"), rs.getInt("step"),
        rs.getObject("deadline", OffsetDateTime::class.java), json.readTree(rs.getString("answers")), rs.getString("result")?.let(json::readTree),
        rs.getString("review")?.let(json::readTree), rs.getString("skill"), rs.getString("focus_skill"),
        rs.getString("content_hash"), rs.getObject("parent_id", UUID::class.java), rs.getObject("started_at", OffsetDateTime::class.java), rs.getObject("submitted_at", OffsetDateTime::class.java),
        practice = rs.getString("practice"), level = rs.getString("level"))
}

@RestController
class AttemptController(private val db: JdbcClient, private val json: ObjectMapper, private val catalog: Catalog, private val sessions: Sessions,
                        private val attempts: Attempts, private val pool: Pool, private val training: Training, private val levels: SkillLevels, private val progress: Progress,
                        private val limiter: Limiter, private val limits: LimitSettings,
                        private val audioArchive: AudioArchive, private val transcripts: Transcripts,
                        private val profiles: Profiles) {
    private val letters = listOf("mock", "schreiben")

    @GetMapping("/health")
    fun health() = mapOf("status" to "ok")

    /** The selection screen is built from this answer, so a new section or skill needs no app update. */
    @GetMapping("/api/catalog")
    fun catalog(locale: Locale) = mapOf("exams" to catalog.all(locale).map { exam ->
        mapOf("id" to exam.info.id, "title" to exam.info.title, "level" to exam.info.level,
            "sound_check" to exam.info.sound_check?.let { audioPath(audioArchive.hash(exam.info.id, it)) },
            "modes" to listOfNotNull(mapOf("id" to "mock", "label" to "Modelltest",
                "blocks" to exam.info.mock.map { mapOf("label" to it.label, "minutes" to it.minutes) }).takeIf { exam.mock }) + exam.sections.map { section ->
                    mapOf("id" to section.id, "label" to section.label, "parts" to section.parts.map { mapOf("id" to it, "label" to exam.type(it).label) })
                } +
                mapOf("id" to "schreiben", "label" to "Schreiben"),
            "skills" to exam.info.skills.map { mapOf("id" to it.id, "label" to it.label) }, "levels" to exam.levels)
    })

    @GetMapping("/api/audio/{hash:[a-f0-9]{64}}.m4a")
    fun audio(@PathVariable hash: String): ResponseEntity<Resource> =
        ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/mp4"))
            .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
            .body(FileSystemResource(audioArchive.file(hash)))

    @GetMapping("/api/audio/{exam}/{name}")
    fun legacyAudio(@PathVariable exam: String, @PathVariable name: String): ResponseEntity<Resource> =
        audio(audioArchive.legacyHash(exam, name))

    /** Apps released before the choice of an exam show one list, so attempts and skills for other exams come only on request. */
    @GetMapping("/api/attempts")
    fun history(@RequestHeader("Authorization", required = false) auth: String?,
                @RequestParam("all_exams", defaultValue = "false") allExams: Boolean, locale: Locale): Map<String, Any?> {
        val learner = sessions.learner(auth)
        val only = DEFAULT_EXAM.takeUnless { allExams }
        val history = attempts.history(learner, only)
        val timeline = Timeline.of(attempts.milestones(learner, only))
        return mapOf("profile" to profiles.email(learner)?.let { mapOf("email" to it) }, "attempts" to history.map { attempt ->
            val exam = catalog.find(attempt.exam, locale)
            val sections = attempt.result?.path("sections")?.values().orEmpty()
            mapOf("id" to attempt.id, "exam" to attempt.exam, "mode" to attempt.mode, "label" to label(attempt, exam),
                "started_at" to attempt.startedAt.toString(), "submitted_at" to attempt.submittedAt?.toString(),
                // Where an unfinished mock stopped, and until when its open section can be answered in time.
                "block" to attempt.openBlock,
                "deadline" to attempt.deadlineText?.takeIf { attempt.submittedAt == null },
                "score" to sections.sumOf { it.path("score").asInt() }, "total" to sections.sumOf { it.path("total").asInt() },
                "reviewed" to (attempt.review != null), "skill" to exam?.skill(attempt.skill)?.label,
                "sections" to sections.map { mapOf("label" to it.path("label").asString(), "score" to it.path("score").asInt(), "total" to it.path("total").asInt()) },
                "outcomes" to timeline.outcomes[attempt.id].orEmpty().mapNotNull { outcome -> exam?.skill(outcome.skill)?.let {
                    mapOf("kind" to outcome.kind, "skill" to it.id, "label" to it.label, "count" to outcome.count, "examples" to outcome.examples)
                } })
        }, "mistakes" to catalog.all(locale).filter { only == null || it.info.id == only }.map { mapOf("exam" to it.info.id, "count" to training.mistakeCount(it, learner)) },
        "levels" to catalog.all(locale).filter { only == null || it.info.id == only }.flatMap { levels.view(it, learner) },
        "progress" to catalog.all(locale).filter { only == null || it.info.id == only }.map { progress.of(it, learner, timeline) },
        "skills" to catalog.all(locale).filter { only == null || it.info.id == only }.flatMap { exam ->
            val known = attempts.skills(learner, exam.info.id)
            exam.info.skills.mapNotNull { skill -> known[skill.id]?.let { state ->
                val journey = timeline.skills[exam.info.id to skill.id]
                mapOf("exam" to exam.info.id, "id" to skill.id, "label" to skill.label, "errors" to state.errors, "letters" to state.letters, "last_check" to state.last,
                    "state" to (journey?.state ?: "open"), "since" to journey?.since?.toString())
            } }
        })
    }

    @PostMapping("/api/attempts")
    @Transactional
    fun start(@RequestHeader("Authorization", required = false) auth: String?, @RequestParam mode: String, @RequestParam id: UUID,
              @RequestParam(defaultValue = DEFAULT_EXAM) exam: String, @RequestParam(required = false) parent: UUID?,
              @RequestParam(required = false) skill: String?, @RequestParam(defaultValue = "false") discardable: Boolean,
              @RequestParam(required = false) practice: String?,
              locale: Locale): Map<String, Any?> {
        val learner = sessions.writer(auth)
        val created = if (!attempts.exists(id)) {
            limiter.take("learner:$learner", limits.learnerAttempts)
            val source = parent?.let { attempts.read(it, learner) }
            if (source != null && (mode !in listOf("drill", "schreiben") || source.mode !in letters || source.result == null)) invalid("invalid_parent")
            create(catalog.exam(source?.exam ?: exam, locale), id, learner, mode, source, skill, discardable, practice)
        } else false
        if (!created) attempts.keep(id, learner)
        val attempt = attempts.read(id, learner)
        if (attempt.mode != mode) invalid("attempt_mode_mismatch")
        return view(attempt, locale)
    }

    private fun create(exam: Exam, id: UUID, learner: UUID, mode: String, source: Attempt?, wanted: String?, discardable: Boolean,
                       practice: String?): Boolean {
        val name = exam.info.id
        return when (mode) {
            "mock" -> attempts.create(id, learner, name, mode, pool.mock(exam, learner), null, null, null, discardable)
            "schreiben" -> attempts.create(id, learner, name, mode, pool.letter(exam, learner, source?.id), source?.id, null, source?.skill, discardable)
            "drill" -> {
                if (wanted != null && exam.skill(wanted) == null) invalid("unknown_skill")
                if (practice !in listOf(null, "new", "mistakes")) invalid("unknown_practice")
                val skill = wanted ?: source?.skill
                // Clients that ask for a kind of practice can show exercises. Earlier ones get a drill, and so does a level without published exercises.
                val round = when (practice) {
                    "mistakes" -> training.mistakes(exam, learner, id)
                    "new" -> training.round(exam, learner, id, skill)
                    else -> null
                }
                if (round != null) return attempts.create(id, learner, name, mode, round, source?.id, skill.takeIf { practice == "new" }, null, discardable)
                val (drill, material) = pool.drill(exam, learner, skill)
                attempts.create(id, learner, name, mode, material, source?.id, drill.skill, null, discardable)
            }
            else -> {
                val section = exam.practised(mode) ?: invalid("unknown_mode")
                attempts.create(id, learner, name, mode, pool.section(exam, learner, section), null, null, null, discardable)
            }
        }
    }

    /** Deletes the attempt with its letter and feedback. Deleting it again, or an attempt of someone else, changes nothing. */
    @DeleteMapping("/api/attempts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    fun delete(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?) {
        transcripts.forget(attempts.delete(sessions.learner(auth), id))
    }

    @DeleteMapping("/api/attempts/{id}/untouched")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    fun discard(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?) {
        transcripts.forget(attempts.delete(sessions.learner(auth), id, onlyUntouched = true))
    }

    /** Clears the whole history. The session stays, so the learner can start again. */
    @DeleteMapping("/api/attempts")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    fun clear(@RequestHeader("Authorization", required = false) auth: String?) {
        transcripts.forget(attempts.delete(sessions.learner(auth), null))
    }

    @GetMapping("/api/attempts/{id}")
    @Transactional
    fun get(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?, locale: Locale): Map<String, Any?> {
        val learner = sessions.learner(auth)
        attempts.keep(id, learner)
        return view(attempts.read(id, learner), locale)
    }

    /** Opens a block and starts its timer. A repeated call does not move the deadline. */
    @PostMapping("/api/attempts/{id}/blocks/{step}/begin")
    @Transactional
    fun begin(@PathVariable id: UUID, @PathVariable step: Int, @RequestHeader("Authorization", required = false) auth: String?,
              locale: Locale): Map<String, Any?> {
        val learner = sessions.learner(auth)
        val attempt = attempts.read(id, learner, lock = true)
        if (step < 0 || step > attempt.step) invalid("unexpected_step")
        if (attempt.result != null || step < attempt.step) return view(attempt, locale)
        val block = open(attempt)[step]
        if (!attempt.ready(block)) {
            db.sql("update attempt set deadline=:deadline where id=:id").param("deadline", OffsetDateTime.now().plusMinutes(block.minutes)).param("id", id).update()
            attempts.opened(id, step)
        }
        return view(attempts.read(id, learner), locale)
    }

    @PutMapping("/api/attempts/{id}/blocks/{step}")
    @Transactional
    fun submit(@PathVariable id: UUID, @PathVariable step: Int, @RequestHeader("Authorization", required = false) auth: String?,
               @RequestBody submission: Submission, locale: Locale): Map<String, Any?> {
        val learner = sessions.writer(auth)
        val attempt = attempts.read(id, learner, lock = true)
        if (step < 0 || step > attempt.step) invalid("unexpected_step")
        if (attempt.result != null || step < attempt.step) return view(attempt, locale)
        val blocks = open(attempt)
        val block = blocks[step]
        if (!attempt.ready(block)) throw ApiError(HttpStatus.CONFLICT, "block_not_started")
        val items = block.parts.flatMap { it.items }
        if (submission.answers.any { (key, answer) -> items.none { it.id == key && answer in it.options.indices } }) invalid("invalid_answer")
        if (submission.texts.any { (key, text) -> block.exercises.none { it.id == key } || text.length > 500 }) invalid("invalid_answer")
        // An app from before the exercises shows an empty screen for such a round. Its empty submission must not count as ten mistakes.
        if (block.exercises.any { submission.texts[it.id].isNullOrBlank() }) throw ApiError(HttpStatus.GONE, "content_unavailable")
        if (submission.writing.length > 5000) invalid("writing_too_long")
        if (submission.writing.isNotEmpty() && block.writing == null) invalid("no_open_writing")
        if (attempt.mode == "schreiben" && submission.writing.isBlank()) invalid("empty_writing")
        val data = mutableMapOf<String, Any>()
        for (index in 0 until step) data[index.toString()] = attempt.answers.path(index.toString())
        data[step.toString()] = mapOf("answers" to submission.answers, "writing" to submission.writing, "texts" to submission.texts,
            "overdue" to (attempt.deadline?.isBefore(OffsetDateTime.now()) == true))
        val encoded = json.writeValueAsString(data)
        if (step + 1 < blocks.size) {
            db.sql("update attempt set step=:step, deadline=null, answers=cast(:answers as jsonb) where id=:id")
                .param("step", step + 1).param("answers", encoded).param("id", id).update()
        } else {
            // now() is the time the transaction began. A round may have waited since then while the learner started again from another level.
            if (attempt.practice != null) levels.lock(learner)
            val submitted = db.sql("select clock_timestamp()").query(OffsetDateTime::class.java).single()
            val result = Scoring.result(blocks, json.readTree(encoded)) + if (attempt.practice == null) emptyMap() else training.settle(catalog.find(attempt.exam, locale), learner, attempt, block.exercises, submission.texts)
            db.sql("update attempt set answers=cast(:answers as jsonb), result=cast(:result as jsonb), submitted_at=:submitted where id=:id")
                .param("submitted", submitted).param("answers", encoded).param("result", json.writeValueAsString(result)).param("id", id).update()
            // The funnel needs the learning cycle steps on the original attempt (ANALYTICS.md).
            if (attempt.mode == "drill") db.sql("update attempt set practiced_at=coalesce(practiced_at,now()) where id=(select parent_id from attempt where id=:id)")
                .param("id", id).update()
            if (attempt.mode == "schreiben") db.sql("update attempt set retested_at=coalesce(retested_at,now()) where id=(select parent_id from attempt where id=:id) and practiced_at is not null")
                .param("id", id).update()
        }
        return view(attempts.read(id, learner), locale)
    }

    @PostMapping("/api/attempts/{id}/view")
    fun viewed(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?) {
        attempts.read(id, sessions.learner(auth))
        db.sql("update attempt set viewed_at=coalesce(viewed_at,now()) where id=:id and submitted_at is not null").param("id", id).update()
    }

    private fun open(attempt: Attempt) = attempts.blocks(attempt).ifEmpty { throw ApiError(HttpStatus.GONE, "content_unavailable") }

    private fun view(attempt: Attempt, locale: Locale): Map<String, Any?> {
        val exam = catalog.find(attempt.exam, locale)
        val blocks = attempts.blocks(attempt)
        val base = mapOf("id" to attempt.id, "exam" to attempt.exam, "mode" to attempt.mode, "label" to label(attempt, exam), "step" to attempt.step, "parent" to attempt.parent,
            "deadline" to attempt.deadlineText, "practice" to attempt.practice, "level" to attempt.level)
        if (attempt.result == null) return base + mapOf("block" to view(attempt, open(attempt)[attempt.step]), "result" to null)
        val task = blocks.lastOrNull()?.writing
        val letter = attempt.letter
        return base + mapOf("block" to null, "result" to withSources(attempt, attempt.result, blocks, exam),
            "writing" to if (letter.isBlank()) null else mapOf("prompt" to task?.prompt, "points" to task?.points.orEmpty(), "letter" to letter),
            "review" to attempt.review, "skill" to exam?.skill(attempt.skill)?.let { mapOf("id" to it.id, "label" to it.label) })
    }

    /**
     * Adds to a finished result what its questions were about, so that a learner can recheck an answer: the reading text, or
     * the recording with its transcript. They come from the snapshot of the attempt when it is read, so results saved earlier
     * get them too.
     */
    private fun withSources(attempt: Attempt, result: JsonNode, blocks: List<Block>, exam: Exam?): JsonNode {
        val parts = blocks.flatMap { it.parts }
        val copy = result.deepCopy()
        val sections = copy.path("sections").values().toList()
        // Sections are saved in the order of the parts. A result that does not match its snapshot stays without sources.
        if (sections.map { it.path("label").asString() } != parts.map { it.label }) return result
        for ((section, part) in sections.zip(parts)) (section as ObjectNode).apply {
            val recording = part.audio?.let { part.audioHash ?: audioArchive.findLegacyHash(attempt.exam, it) }
            if (part.passage == null && recording == null) return@apply
            part.passage?.let { put("passage", passage(part)) }
            part.credit?.let { put("credit", it) }
            recording?.let {
                put("recording", audioPath(it))
                transcript(attempt.exam, it, part, exam)?.let { texts -> set("transcript", json.valueToTree<JsonNode>(texts)) }
            }
        }
        return copy
    }

    /**
     * The transcript is found by the recording the learner heard: a corrected transcript reaches earlier results as well, and a
     * recording replaced by other words does not get the new ones. The narrator reads the number of an item before its own text,
     * and a conversation shared by all items has none.
     */
    private fun transcript(examId: String, hash: String, part: Part, exam: Exam?): List<Map<String, Any?>>? {
        val texts = audioArchive.name(examId, hash)?.let { catalog.transcript(examId, it) } ?: return null
        val first = exam?.info?.parts?.find { it.id == part.id }?.first_number?.takeIf { texts.size == part.items.size }
        return texts.mapIndexed { index, text -> mapOf("number" to first?.plus(index), "text" to text) }
    }

    private fun passage(part: Part) = part.passage?.replace(gap, "[$1] ____")

    private fun view(attempt: Attempt, block: Block): Map<String, Any?> {
        val ready = attempt.ready(block)
        val audioPaths = block.parts.associate { part ->
            part.id to part.audio?.let { audioPath(part.audioHash ?: audioArchive.legacyHash(attempt.exam, it)) }
        }
        return mapOf("label" to block.label, "minutes" to block.minutes, "ready" to ready,
            // The learner should know that a familiar task inflates the result.
            "repeated" to attempts.repeated(attempt.id, attempt.step).let { types -> block.parts.filter { it.id in types }.map { it.label } +
                if (Pool.WRITING in types) listOf("Schreiben") else emptyList() },
            // In a mock each recording plays once, in practice it can be repeated.
            "audio_once" to (attempt.mode == "mock"),
            "audio" to block.parts.mapNotNull { audioPaths[it.id] },
            "writing" to block.writing?.takeIf { ready }?.let { mapOf("prompt" to it.prompt, "points" to it.points) },
            "exercises" to block.exercises,
            "parts" to if (!ready) emptyList() else block.parts.map { part ->
                // Clients released before the credit field read it at the end of the instruction.
                mapOf("label" to part.label, "instruction" to listOfNotNull(part.instruction, part.credit).joinToString("\n\n").ifEmpty { null },
                    "passage" to passage(part), "audio" to audioPaths[part.id], "credit" to part.credit,
                    "items" to part.items.map { mapOf("id" to it.id, "prompt" to it.prompt, "options" to it.options) })
            })
    }

    private fun label(attempt: Attempt, exam: Exam?): String {
        val info = exam?.info
        return when (attempt.mode) {
            "mock" -> "Modelltest"
            "schreiben" -> "Schreiben"
            "drill" -> attempt.practice?.takeIf { it != "skill" }?.let { exam?.practice(it) } ?: info?.skills?.find { it.id == attempt.skill }?.label ?: "Drill"
            else -> info?.sections?.find { it.id == attempt.mode }?.label ?: info?.parts?.find { it.id == attempt.mode }?.label ?: attempt.mode
        }
    }

    private fun audioPath(hash: String) = "/api/audio/$hash.m4a"
    private val gap = Regex("\\{\\{(\\d+)}}")
}
