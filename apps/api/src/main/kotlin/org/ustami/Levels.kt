package org.ustami

import java.util.Locale
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

val LEVELS = listOf("A1", "A2", "B1", "B2", "C1", "C2")

/** The level of short practice, one for each skill (ADR 0029). It belongs to the learner, so every device of a profile shows the same. */
@Component
class SkillLevels(private val db: JdbcClient) {
    data class Change(val skill: String, val label: String, val from: String, val to: String)

    /** The level of every skill with exercises. A skill whose level is not known yet starts at the lowest one. */
    fun of(exam: Exam, learner: UUID): Map<String, String> = known(exam, learner).let { known ->
        trained(exam).associate { it.id to (known[it.id]?.level ?: LEVELS.first()) }
    }

    private fun trained(exam: Exam) = exam.exercises.map { it.skill }.toSet().let { trained -> exam.info.skills.filter { it.id in trained } }

    private class Known(val level: String, val chosen: Boolean)
    private fun known(exam: Exam, learner: UUID) = db.sql("select skill, level, chosen from skill_level where learner=:learner and exam=:exam")
        .param("learner", learner).param("exam", exam.info.id).query { row, _ -> row.getString("skill") to Known(row.getString("level"), row.getBoolean("chosen")) }.list().toMap()

    /** A skill with its level, null before the learner has said where to start, and the [right] of the latest [answers] that decide about it. */
    class State(val skill: Skill, val level: String?, val chosen: Boolean, val right: Int, val answers: Int)

    /** Every skill with exercises and how far it is on its level. */
    fun states(exam: Exam, learner: UUID): List<State> = known(exam, learner).let { known ->
        trained(exam).map { skill ->
            if (known.isEmpty()) return@map State(skill, null, false, 0, 0)
            val level = known[skill.id]?.level ?: LEVELS.first()
            val window = window(exam, learner, null, skill.id, level)
            // Once all questions of the level are known, the repeated ones can move it up too.
            val latest = listOfNotNull(window.fresh, window.latest.takeIf { window.exhausted }).maxBy { all -> all.count { it.passed } }
            State(skill, level, known[skill.id]?.chosen ?: true, latest.count { it.passed }, latest.size)
        }
    }

    /** Empty until the learner has said where to start. The app asks then. */
    fun view(exam: Exam, learner: UUID) =
        if (known(exam, learner).isEmpty()) emptyList() else of(exam, learner).map { (skill, level) -> mapOf("exam" to exam.info.id, "skill" to skill, "level" to level) }

    /**
     * Rounds submitted at the same time, or a round and a choice in Settings, change the levels one after the other. The next one
     * reads what the previous one saved. The lock comes after the attempt row and before the time of the submission, and it ends
     * with the transaction.
     */
    fun lock(learner: UUID) {
        db.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:learner, 5))").param("learner", learner.toString()).query(Int::class.javaObjectType).single()
    }

    /** Sets the level the learner starts from in every skill that has exercises on it. */
    fun choose(exam: Exam, learner: UUID, level: String) {
        val sets = exam.exercises.filter { it.level == level }
        if (sets.isEmpty()) invalid("unknown_level")
        lock(learner)
        for (set in sets) set(exam, learner, set.skill, level, chose = true)
    }

    /** The answers that count start again with the new level. A level the learner [chose] is a guess, so the first change comes sooner. */
    private fun set(exam: Exam, learner: UUID, skill: String, level: String, chose: Boolean) {
        db.sql("""insert into skill_level(learner,exam,skill,level,chosen,changed_at) values(:learner,:exam,:skill,:level,:chosen,clock_timestamp())
            on conflict(learner,exam,skill) do update set level=excluded.level, chosen=excluded.chosen, changed_at=excluded.changed_at""")
            .param("learner", learner).param("exam", exam.info.id).param("skill", skill).param("level", level).param("chosen", chose).update()
    }

    private class Answer(val exercise: String, val passed: Boolean, val repeated: Boolean, val current: Boolean, val counts: Boolean)

    /**
     * Moves the skills of a submitted round by the latest answers on their current level. Only the first answer
     * to a question counts: after it the learner knows the solution, so a right answer says little about the level.
     * Once every question of the level has been answered, known ones count too, but only upwards. Otherwise the skill would be stuck.
     * The caller holds the [lock].
     */
    fun adjust(exam: Exam, learner: UUID, attempt: UUID): List<Change> =
        of(exam, learner).mapNotNull { (skill, level) -> adjust(exam, learner, attempt, skill, level) }

    /** The [fresh] first answers and the [latest] of all since the level began, the newest first and at most [WINDOW] of each. */
    private class Window(val fresh: List<Answer>, val latest: List<Answer>, /** Every question of the level has been answered. */ val exhausted: Boolean, val current: Boolean)

    /** [attempt] is a round that is being submitted. */
    private fun window(exam: Exam, learner: UUID, attempt: UUID?, skill: String, level: String): Window {
        val sentences = exam.exercises.find { it.skill == skill && it.level == level }?.items?.map { it.id }.orEmpty()
        if (sentences.isEmpty()) return Window(emptyList(), emptyList(), false, false)
        // The latest answers come first. The round itself is not submitted yet.
        val answers = db.sql("""select exercise, passed, repeated, attempt.id is not distinct from cast(:attempt as uuid) as current,
                (attempt.id is not distinct from cast(:attempt as uuid) or submitted_at > coalesce((select changed_at
                from skill_level where learner=:learner and exam=:exam and skill=:skill), '-infinity')) as counts
            from attempt_exercise join attempt on attempt.id=attempt_id
            where learner=:learner and exam=:exam and passed is not null and exercise in (:sentences)
            order by submitted_at desc nulls first, position desc""")
            .param("learner", learner).param("exam", exam.info.id).param("sentences", sentences).param("attempt", attempt).param("skill", skill)
            .query { row, _ -> Answer(row.getString("exercise"), row.getBoolean("passed"), row.getBoolean("repeated"), row.getBoolean("current"), row.getBoolean("counts")) }.list()
        val first = answers.asReversed().distinctBy { it.exercise }.asReversed()
        return Window(first.filter { it.counts && !it.repeated }.take(WINDOW), answers.filter { it.counts }.take(WINDOW), first.size == sentences.size, answers.any { it.current })
    }

    private fun adjust(exam: Exam, learner: UUID, attempt: UUID, skill: String, level: String): Change? {
        val sets = exam.exercises.filter { it.skill == skill }.associateBy { it.level }
        val window = window(exam, learner, attempt, skill, level)
        // A round without questions of this skill changes nothing.
        if (!window.current) return null
        val moved = known(exam, learner)[skill]?.chosen == false
        val fresh = window.fresh
        val latest = window.latest
        val step = when {
            fresh.any { it.current } && fresh.size >= (if (moved) WINDOW else FIRST) && right(fresh) >= UP -> 1
            fresh.any { it.current } && fresh.size >= (if (moved) WINDOW else FIRST) && right(fresh) <= DOWN -> -1
            window.exhausted && latest.size == WINDOW && right(latest) >= UP -> 1
            else -> 0
        }
        val next = LEVELS.getOrNull(LEVELS.indexOf(level) + step)
        if (step == 0 || next == null || next !in sets) return null
        return Change(skill, exam.skill(skill)!!.label, level, next).also { set(exam, learner, skill, next, chose = false) }
    }

    private fun right(answers: List<Answer>) = answers.count { it.passed } * 100 / answers.size

    /** What the profile already knows about a skill is better than the choice of a guest on a new device. */
    fun join(guest: UUID, learner: UUID) {
        db.sql("""insert into skill_level(learner,exam,skill,level,chosen,changed_at) select :learner, exam, skill, level, chosen, changed_at from skill_level
            where learner=:guest on conflict do nothing""").param("learner", learner).param("guest", guest).update()
        forget(guest)
    }

    fun forget(learner: UUID) { db.sql("delete from skill_level where learner=:learner").param("learner", learner).update() }

    private companion object {
        /** The latest answers that decide, and how many are enough for the first change after a choice. */
        const val WINDOW = 10
        const val FIRST = 5
        /** Percent of right answers from which a skill goes up, and up to which it goes down. */
        const val UP = 90
        const val DOWN = 40
    }
}

data class LevelChoice(val exam: String = DEFAULT_EXAM, val level: String = "")

@RestController
class LevelController(private val catalog: Catalog, private val sessions: Sessions, private val levels: SkillLevels) {
    /** Where the learner starts, for all skills at once. From there each skill follows its own answers. */
    @PutMapping("/api/levels")
    @Transactional
    fun choose(@RequestBody choice: LevelChoice, @RequestHeader("Authorization", required = false) auth: String?, locale: Locale): Map<String, Any> {
        val learner = sessions.learner(auth)
        val exam = catalog.exam(choice.exam, locale)
        levels.choose(exam, learner, choice.level)
        return mapOf("levels" to levels.view(exam, learner))
    }
}
