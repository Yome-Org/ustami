package org.ustami

import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** One submitted part with a new task. */
data class PartResult(val attempt: UUID, val submitted_at: String, val mock: Boolean, val score: Int, val total: Int)
/** [percent] is null until the bar is measured. An estimate comes from few results, and the apps draw it lighter. */
data class PartBar(val id: String, val label: String, val percent: Int?, val estimate: Boolean, val results: List<PartResult>)
data class SectionBar(val id: String, val label: String, val percent: Int?, val estimate: Boolean, val parts: List<PartBar>)
/** The points of all parts with a key, for an exam without readiness and for earlier apps. They say how many points of Schreiben the pass mark needs. */
data class PointsBar(val points: Int, val max_points: Int, val writing_max_points: Int, val pass_points: Int, val writing_needed: Int, val estimate: Boolean)
/** [right] of the latest [answers] on the [level]. A skill without a level waits for the learner to choose where to start. */
data class SkillBar(val id: String, val label: String, val level: String?, val percent: Int?, val estimate: Boolean, val right: Int, val answers: Int)
/**
 * How close the learner is to the written exam with a reserve. [percent] and the points are null until all [parts] are measured, the letter included.
 * [missing] says why the bar stops short of its end although the points are there: mock, letter, feedback, failed, late or old.
 */
data class ReadinessBar(val percent: Int?, val estimate: Boolean, val measured: Int, val parts: Int, val points: Int?, val key_points: Int?, val writing_points: Int?,
                        val pass_points: Int, val full_points: Int, val missing: String?)
/** The latest finished mock in which every task was new. [writing] is null when its letter has no points. */
data class MockResult(val started: OffsetDateTime, val points: Double, val pass: Double, val writing: Int?, val submitted: Boolean, val reviewed: Boolean, val late: Boolean)
/** [writing] has the criteria of the letter as its parts. It and [readiness] are null for an exam without grades. */
data class ExamProgress(val exam: String, val sections: List<SectionBar>, val points: PointsBar?, val skills: List<SkillBar>,
                        val writing: SectionBar? = null, val readiness: ReadinessBar? = null)

/** The rules of ADR 0030 for the bars in Progress. They know nothing about the database. */
object Bars {
    /** The latest results that make up the bar of a part. */
    const val RESULTS = 3
    /** Nine right answers of the last ten move a skill up, so nine fill the current level. */
    private const val LEVEL_ANSWERS = 9
    private const val PRACTICE_SHARE = 0.9
    private const val MOST_WITHOUT_MOCK = 95
    private const val MOCK_WEEKS = 6L

    /** The data does not support more than steps of five. */
    private fun percent(share: Double) = (share * 20).roundToInt() * 5
    private fun weight(result: PartResult) = if (result.mock) 2 else 1

    /** The share of right answers, or null without a result. A mock counts twice. */
    private fun share(results: List<PartResult>): Double? = results.ifEmpty { null }?.let { known ->
        known.sumOf { weight(it) * it.score }.toDouble() / known.sumOf { weight(it) * it.total }
    }

    /** [results] are the latest ones of each part. Without weights in the exam all parts of a section count the same. */
    fun sections(sections: List<Section>, label: (String) -> String, written: Written?, results: Map<String, List<PartResult>>): List<SectionBar> = sections.map { section ->
        val parts = section.parts.map { id ->
            val latest = results[id].orEmpty().take(RESULTS)
            PartBar(id, label(id), share(latest)?.let(::percent), latest.isNotEmpty() && latest.sumOf(::weight) < RESULTS, latest)
        }
        val measured = parts.all { it.percent != null }
        val weights = section.parts.associateWith { written?.max_points?.get(it) ?: 1.0 }
        SectionBar(section.id, section.label, if (!measured) null else percent(parts.sumOf { share(it.results)!! * weights.getValue(it.id) } / weights.values.sum()),
            measured && parts.any { it.estimate }, parts)
    }

    /** Null until every part has a result. A sum of some parts would look like a bad result. */
    fun points(sections: List<SectionBar>, written: Written?): PointsBar? {
        if (written == null) return null
        val parts = sections.flatMap { it.parts }.associateBy { it.id }
        if (written.max_points.keys.any { parts[it]?.percent == null }) return null
        // Rounded down, so that whole points never claim a pass mark that is half a point away. The small addition absorbs the error of binary fractions.
        val points = floor(written.max_points.entries.sumOf { (id, max) -> max * share(parts.getValue(id).results)!! } + 1e-9).toInt()
        val max = written.max_points.values.sum()
        val pass = ceil((max + written.writing_max_points) * written.pass_percent / 100).toInt()
        return PointsBar(points, max.roundToInt(), written.writing_max_points.roundToInt(), pass, maxOf(0, pass - points), written.max_points.keys.any { parts.getValue(it).estimate })
    }

    /** The points of all parts and the letter against the pass mark with its reserve. Only a recent passed mock opens the last step. */
    fun readiness(sections: List<SectionBar>, writing: SectionBar?, written: Written?, mock: MockResult?, now: OffsetDateTime): ReadinessBar? {
        val reserve = written?.reserve ?: return null
        if (writing == null) return null
        val parts = sections.flatMap { it.parts }.filter { it.id in written.max_points }
        val pass = ceil((written.max_points.values.sum() + written.writing_max_points) * written.pass_percent / 100).toInt()
        val full = pass + reserve
        val measured = parts.count { it.percent != null } + if (writing.percent != null) 1 else 0
        val empty = ReadinessBar(null, false, measured, written.max_points.size + 1, null, null, null, pass, full, null)
        if (measured < empty.parts) return empty
        val key = parts.sumOf { written.max_points.getValue(it.id) * share(it.results)!! }
        val letter = written.writing_max_points * writing.parts.map { share(it.results)!! }.average()
        // Rounded down for the same reason as the points without the letter.
        val points = floor(key + letter + 1e-9).toInt()
        val missing = if (points < full) null else missing(mock, now)
        val percent = if (points >= full && missing == null) 100 else minOf(MOST_WITHOUT_MOCK, percent(points.toDouble() / full))
        val keyPoints = floor(key + 1e-9).toInt()
        return empty.copy(percent = percent, estimate = writing.estimate || parts.any { it.estimate }, points = points, key_points = keyPoints,
            writing_points = points - keyPoints, missing = missing)
    }

    /** What keeps the latest mock from showing that the learner is ready. */
    private fun missing(mock: MockResult?, now: OffsetDateTime): String? = when {
        mock == null -> "mock"
        mock.started.isBefore(now.minusWeeks(MOCK_WEEKS)) -> "old"
        mock.late -> "late"
        // The pass mark counts only together with the points of the letter, even when the other parts reach it alone.
        !mock.submitted -> "letter"
        !mock.reviewed -> "feedback"
        // Feedback without points cannot be repeated, so only another mock can tell.
        mock.writing == null -> "mock"
        mock.points + mock.writing < mock.pass -> "failed"
        else -> null
    }

    /** Practice fills 90 %: every completed level is a step, and right answers fill the current one. Only a letter gives the rest. */
    fun skill(exam: String, level: String, right: Int, provenInLetter: Boolean): Int {
        val steps = LEVELS.indexOf(exam) + 1
        val done = LEVELS.indexOf(level) + minOf(right, LEVEL_ANSWERS).toDouble() / LEVEL_ANSWERS
        return percent(PRACTICE_SHARE * minOf(1.0, done / steps) + if (provenInLetter) 1 - PRACTICE_SHARE else 0.0)
    }
}

/** How far the learner is in every part of the exam and every skill. Nothing extra is stored, so a deleted attempt also leaves the bars. */
@Component
class Progress(private val db: JdbcClient, private val levels: SkillLevels) {
    fun of(exam: Exam, learner: UUID, timeline: Timeline): ExamProgress {
        val sections = Bars.sections(exam.sections, { exam.type(it).label }, exam.info.written, results(exam, learner))
        val written = exam.info.written
        val writing = written?.writing_criteria?.ifEmpty { null }?.let { criteria ->
            Bars.sections(listOf(Section("schreiben", "Schreiben", criteria.map { it.id })), { id -> criteria.first { it.id == id }.label }, null, letters(exam, learner)).single()
        }
        return ExamProgress(exam.info.id, sections, Bars.points(sections, written), levels.states(exam, learner).map { state ->
            val proven = timeline.skills[exam.info.id to state.skill.id]?.state == "fixed"
            SkillBar(state.skill.id, state.skill.label, state.level, state.level?.let { Bars.skill(exam.info.level, it, state.right, proven) },
                state.level != null && state.chosen, state.right, state.answers)
        }, writing, Bars.readiness(sections, writing, written, mock(exam, learner), OffsetDateTime.now()))
    }

    /** The criteria of the latest letters with points. Only the first letter on a task counts, because a corrected version shows the feedback and not the exam. */
    private fun letters(exam: Exam, learner: UUID): Map<String, List<PartResult>> =
        db.sql("""select letter.id, mode, submitted_at, criterion->>'id' criterion, (criterion->>'points')::int score, (criterion->>'max_points')::int total
            from (select attempt.id, mode, submitted_at, review from attempt join attempt_task on attempt_id=attempt.id and type='${Pool.WRITING}'
                where learner=:learner and exam=:exam and submitted_at is not null and not repeated and jsonb_typeof(review->'score')='object'
                order by submitted_at desc, attempt.id limit ${Bars.RESULTS}) letter
            cross join lateral jsonb_array_elements(review#>'{score,criteria}') criterion order by submitted_at desc, letter.id""")
            .param("learner", learner).param("exam", exam.info.id)
            .query { row, _ -> row.getString("criterion") to result(row) }.list().groupBy({ it.first }, { it.second })

    /** The latest mock by the start of its first block. One with a familiar task neither opens the last step of the readiness nor takes it away. */
    private fun mock(exam: Exam, learner: UUID): MockResult? =
        db.sql("""select coalesce((select min(opened_at) from attempt_task where attempt_id=attempt.id and block=0), started_at) started,
                (result#>>'{written,points}')::float8 points, (result#>>'{written,pass_points}')::float8 pass,
                (review#>>'{score,points}')::int writing, (result->>'writingSubmitted')::boolean submitted, review is not null reviewed, (result->>'overdue')::boolean late
            from attempt where learner=:learner and exam=:exam and mode='mock' and submitted_at is not null and jsonb_typeof(result->'written')='object'
                and not exists(select 1 from attempt_task where attempt_id=attempt.id and repeated)
            order by started desc, id limit 1""")
            .param("learner", learner).param("exam", exam.info.id).query { row, _ ->
                MockResult(row.getObject("started", OffsetDateTime::class.java), row.getDouble("points"), row.getDouble("pass"),
                    (row.getObject("writing") as Number?)?.toInt(), row.getBoolean("submitted"), row.getBoolean("reviewed"), row.getBoolean("late"))
            }.optional().orElse(null)

    private fun result(row: ResultSet) = PartResult(row.getObject("id", UUID::class.java), row.getObject("submitted_at", OffsetDateTime::class.java).toString(),
        row.getString("mode") == "mock", row.getInt("score"), row.getInt("total"))

    /**
     * The latest results of each part with a new task, the newest first. A part handed in without a single answer was skipped
     * and says nothing in practice, but in a mock it is a real zero. The sections of a result have no identifier of their part
     * and stand in the order of the snapshot.
     */
    private fun results(exam: Exam, learner: UUID): Map<String, List<PartResult>> =
        db.sql("""with recent as (
                select attempt.id, mode, submitted_at, result, content_hash, type,
                    row_number() over (partition by type order by submitted_at desc, attempt.id) place
                from attempt join attempt_task on attempt_id=attempt.id
                where learner=:learner and exam=:exam and submitted_at is not null and content_hash is not null and not repeated and type in (:parts)
                    and (mode='mock' or exists(select 1 from jsonb_object_keys(answers#>'{0,answers}') item where regexp_replace(item, '-[0-9]+$', '')=type)))
            select recent.id, mode, submitted_at, type, (section->>'score')::int score, (section->>'total')::int total
            from recent join content_snapshot on hash=content_hash
            cross join lateral (select part->>'id' part, row_number() over (order by block_place, part_place) place
                from jsonb_array_elements(body) with ordinality blocks(block, block_place), jsonb_array_elements(block->'parts') with ordinality parts(part, part_place)) parts
            cross join lateral jsonb_array_elements(result->'sections') with ordinality sections(section, section_place)
            where recent.place<=${Bars.RESULTS} and part=type and section_place=parts.place
            order by recent.place""")
            .param("learner", learner).param("exam", exam.info.id).param("parts", exam.info.sections.flatMap { it.parts }.ifEmpty { listOf("") })
            .query { row, _ -> row.getString("type") to result(row) }.list().groupBy({ it.first }, { it.second })
}
