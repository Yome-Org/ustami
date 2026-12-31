package org.ustami

import java.text.Normalizer
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import java.util.Random
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper

/** One file of the exercise bank: exercises/<skill>/<level>.json. The format is described in content/README.md. */
data class ExerciseSet(override val id: String, override val version: Int, override val status: String, val skill: String, val level: String,
                       val items: List<Sentence>, override val topics: List<String> = emptyList()) : Pooled

/**
 * A sentence with one gap in braces, or with the parts to put in order separated by `|`. One sentence gives an exercise in
 * every format it lists, so a learner who returns to it meets another task.
 */
data class Sentence(val id: String, val rule: String, val text: String, val wrong: List<String> = emptyList(), val accept: List<String> = emptyList(),
                    val orders: List<String> = emptyList(), val context: String? = null, val hint: String? = null, val note: String? = null,
                    val formats: List<String>) {
    private val answer = gap.find(text)?.groupValues?.get(1)
    private val solution = plain(text)

    fun exercise(set: ExerciseSet, section: String, explanation: String, format: String, random: Random): Exercise {
        val base = Exercise(id, format, section, set.level, context = context, solution = solution, explanation = explanation, note = note)
        fun shuffled(options: List<String>) = options.shuffled(random)
        val gapped = Exercise.gapAtEnd(plain(text.replace(gap, "…")))
        return when (format) {
            "input" -> base.copy(prompt = gapped, hint = hint, accept = listOf(answer!!) + accept)
            "fix" -> base.copy(prompt = plain(text.replace(gap, wrong.first())), options = shuffled(listOf(answer!!) + wrong.drop(1)), accept = listOf(solution))
            "order" -> order(base, random)
            else -> base.copy(prompt = gapped, options = shuffled(listOf(answer!!) + wrong), accept = listOf(answer))
        }
    }

    private fun order(base: Exercise, random: Random): Exercise {
        val (body, tail) = text.split("||").let { it[0] to it.getOrNull(1)?.trim() }
        val chunks = body.split("|").map { plain(it) }
        val last = chunks.last()
        // The end of the sentence is shown, otherwise its punctuation would tell which part comes last.
        val end = last.indexOfAny(charArrayOf(',', ':', '.', '!', '?')).let { if (it < 0) last.length else it }
        val parts = (chunks.drop(1).dropLast(1) + last.take(end)).map { it.trimEnd(',') }
        val accepted = (listOf(parts) + orders.map { order -> order.map { parts[it.digitToInt() - 1] } }).map { it.joinToString(" ") }
        val mixed = generateSequence { parts.shuffled(random) }.first { it.joinToString(" ") !in accepted }
        return base.copy(prompt = chunks.first(), options = mixed, ending = last.drop(end) + tail?.let { " $it" }.orEmpty(), accept = accepted)
    }

    companion object {
        private val gap = Regex("\\{(.+?)}")
        private fun plain(text: String) = text.replace(gap, "$1").replace(Regex("\\s*\\|+\\s*"), " ").trim()
    }
}

/**
 * An exercise as an attempt keeps it. It goes to the client together with its solution: short practice explains every answer
 * at once, and it is not an exam (ADR 0028). The learner answers with a text: the word for the gap, the parts in their order
 * or the whole corrected sentence.
 */
data class Exercise(val id: String, val format: String, val section: String, val level: String? = null, val prompt: String = "", val ending: String? = null,
                    val context: String? = null, val hint: String? = null, val options: List<String> = emptyList(), val accept: List<String> = emptyList(),
                    val solution: String, val explanation: String, val note: String? = null,
                    /** The learner got it wrong before. The result tells which of these are corrected now. */ val repeated: Boolean = false) {
    fun passed(text: String?) = !text.isNullOrBlank() && accept.any { normalize(it) == normalize(text) }

    /** The row of the result. It has the same shape as an answered question of the exam. */
    fun row(text: String?): Map<String, Any?> {
        val whole = { middle: String -> "$prompt $middle${ending.orEmpty()}" }
        return mapOf("prompt" to listOfNotNull(context, if (format == "order") gapAtEnd(whole("…")) else prompt + hint?.let { " ($it)" }.orEmpty()).joinToString("\n"),
            "selected" to text?.trim()?.ifEmpty { null }?.let { if (format == "order") whole(it) else it },
            "correct" to if (format in listOf("order", "fix")) solution else accept.first(),
            "passed" to passed(text), "explanation" to listOfNotNull(note, explanation).joinToString("\n"), "repeated" to repeated)
    }

    companion object {
        /** A gap at the end of a sentence would look like four dots with the full stop. */
        fun gapAtEnd(text: String) = text.replace(Regex("…\\.(?=\\s|$)"), "…")

        /** A learner without a German keyboard may write ae and ss. Clients follow the same rules in their own check. */
        fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.GERMAN)
            .replace("ß", "ss").replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
            .replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ").trim().replace(Regex("\\s+"), " ")

        /** A full stop after a day or a title does not end the sentence: 9. November, Dr. Heller. */
        private const val STOP = "(?<!\\b\\d{1,2}|\\b(?:Dr|Prof|Nr|Str|Hr|Fr|St|ca|bzw|z\\. ?B|d\\. ?h))[.!?]"

        /** The sentence of [text] around the position [at]. A new line always ends it. */
        fun sentence(text: String, at: Int): IntRange {
            val start = Regex("$STOP\\s+(?=\\p{Lu})|\\n+").findAll(text.take(at)).lastOrNull()?.range?.last?.plus(1) ?: 0
            val end = Regex("$STOP(?=\\s|$)|\\n").find(text, at)?.range?.last?.plus(1) ?: text.length
            return start until end
        }
    }
}

/** What kind of short practice an attempt is: one skill, several skills or the learner's own mistakes. */
data class Round(val practice: String, val level: String?)

/** Builds short practice from the exercise bank and from questions the learner got wrong. */
@Component
class Training(private val db: JdbcClient, private val json: ObjectMapper, private val levels: SkillLevels) {
    private data class Use(val answered: Long = 0, val assigned: Long = 0, val last: Instant = Instant.EPOCH)
    private data class Outcome(val passed: Boolean, val at: Instant)
    private class Mistake(val id: String, val at: Instant, val set: ExerciseSet? = null, private val question: (Random) -> Exercise) {
        fun build(random: Random) = question(random).copy(repeated = true)
    }

    /** One skill, or several of them when [skill] is null, each on its own level. Null when the bank has nothing for this choice. */
    fun round(exam: Exam, learner: UUID, attempt: UUID, skill: String?): Material? {
        val current = levels.of(exam, learner)
        val sets = exam.exercises.filter { it.level == current[it.skill] && (skill == null || it.skill == skill) }
        if (sets.isEmpty()) return null
        val draw = Draw(exam, learner, attempt)
        val returning = mistakes(exam, learner, draw).filter { if (it.set == null) skill == null else it.set in sets }.take(RETURNING).map { it.build(draw.random) }
        val queue = sets.shuffled(draw.random)
        val chosen = returning.map { it.id }.toMutableSet()
        val fresh = generateSequence(0) { it + 1 }.take(SIZE * queue.size).map { queue[it % queue.size] }.mapNotNull { set ->
            if (chosen.size >= SIZE) null else draw.take(set, chosen)?.also { chosen += it.id }
        }.toList()
        val label = if (skill == null) exam.practice("mixed") else exam.skill(skill)!!.label
        return Material(listOf(Block(label, 0, exercises = (returning + fresh).shuffled(draw.random))), emptyList(), if (skill == null) Round("mixed", null) else Round("skill", current[skill]))
    }

    fun mistakes(exam: Exam, learner: UUID, attempt: UUID): Material {
        val draw = Draw(exam, learner, attempt)
        val exercises = mistakes(exam, learner, draw).take(SIZE).map { it.build(draw.random) }
        if (exercises.isEmpty()) invalid("no_mistakes")
        return Material(listOf(Block(exam.practice("mistakes"), 0, exercises = exercises.shuffled(draw.random))), emptyList(), Round("mistakes", null))
    }

    fun mistakeCount(exam: Exam, learner: UUID): Int = mistakes(exam, learner, Draw(exam, learner, learner)).size

    /** Saves the outcome of every exercise. Returns what the result adds to the score: skills that moved to another level. */
    fun settle(exam: Exam?, learner: UUID, attempt: Attempt, exercises: List<Exercise>, texts: Map<String, String>): Map<String, Any> {
        for (exercise in exercises) db.sql("update attempt_exercise set passed=:passed where attempt_id=:id and exercise=:exercise")
            .param("passed", exercise.passed(texts[exercise.id])).param("id", attempt.id).param("exercise", exercise.id).update()
        val changes = exam?.let { levels.adjust(it, learner, attempt.id) }
        return if (changes.isNullOrEmpty()) emptyMap() else mapOf("level_changes" to changes)
    }

    /** Open mistakes, the oldest first. A mistake closes when its question is answered correctly later. */
    private fun mistakes(exam: Exam, learner: UUID, draw: Draw): List<Mistake> {
        val outcomes = db.sql("""select distinct on (exercise) exercise, passed, submitted_at from attempt_exercise join attempt on attempt.id=attempt_id
            where learner=:learner and exam=:exam and passed is not null order by exercise, submitted_at desc""")
            .param("learner", learner).param("exam", exam.info.id).query { row, _ ->
                row.getString("exercise") to Outcome(row.getBoolean("passed"), row.getObject("submitted_at", OffsetDateTime::class.java).toInstant())
            }.list().toMap()
        val bank = exam.exercises.flatMap { set -> set.items.mapNotNull { sentence ->
            outcomes[sentence.id]?.takeIf { !it.passed }?.let { Mistake(sentence.id, it.at, set) { random -> draw.build(set, sentence, random) } }
        } }
        return (bank + gaps(exam, learner).filter { mistake -> outcomes[mistake.id]?.let { it.passed && it.at > mistake.at } != true }).sortedBy { it.at }
    }

    /** Wrong answers in Sprachbausteine. Only submitted attempts count: nothing from a task of a future mock is shown here. */
    private fun gaps(exam: Exam, learner: UUID): List<Mistake> {
        val seen = mutableSetOf<String>()
        return db.sql("""select answers, submitted_at, body, (select jsonb_object_agg(type, task) from attempt_task where attempt_id=attempt.id) tasks
            from attempt join content_snapshot on hash=content_hash where learner=:learner and exam=:exam and submitted_at is not null
            and exists(select 1 from attempt_task where attempt_id=attempt.id and type like 'sprachbausteine-%') order by submitted_at desc""")
            .param("learner", learner).param("exam", exam.info.id).query { row, _ ->
                val answers = json.readTree(row.getString("answers"))
                val tasks = json.readTree(row.getString("tasks"))
                val at = row.getObject("submitted_at", OffsetDateTime::class.java).toInstant()
                json.readValue(row.getString("body"), blockList).flatMapIndexed { step, block ->
                    block.parts.filter { it.id.startsWith("sprachbausteine-") && it.passage != null }.flatMap { part -> part.items.mapIndexedNotNull { index, item ->
                        val key = "${part.id}/${tasks.path(part.id).asString("")}/${index + 1}"
                        val choice = answers.path(step.toString()).path("answers").path(item.id).asInt(-1)
                        // A gap left empty says nothing, so the last given answer still counts.
                        if (choice !in item.options.indices || !seen.add(key) || choice == item.answer) null
                        else Mistake(key, at) { random -> gap(key, part, index, choice, random) }
                    } }
                }
            }.list().flatten()
    }

    /** One gap of a finished text: its sentence with the other gaps filled, the right word, the learner's choice and other words of the task. */
    private fun gap(key: String, part: Part, index: Int, choice: Int, random: Random): Exercise {
        val item = part.items[index]
        val filled = part.passage!!.replace(Regex("\\{\\{(\\d+)}}")) { match ->
            val number = match.groupValues[1].toInt() - 1
            if (number == index) "…" else part.items[number].let { it.options[it.answer] }
        }
        val at = filled.indexOf("…")
        val sentence = filled.substring(Exercise.sentence(filled, at)).trim()
        val right = item.options[item.answer]
        val options = (listOf(right, item.options[choice]) + item.options.shuffled(random)).distinctBy(Exercise::normalize).take(minOf(4, item.options.size))
        return Exercise(key, "choice", part.label, prompt = Exercise.gapAtEnd(sentence), options = options.shuffled(random), accept = listOf(right),
            solution = sentence.replace("…", right), explanation = item.explanation)
    }

    /** Chooses sentences and formats for one attempt. The same attempt id always gives the same round. */
    private inner class Draw(private val exam: Exam, private val learner: UUID, attempt: UUID) {
        val random = Random(attempt.leastSignificantBits xor attempt.mostSignificantBits)
        private val formats = db.sql("""select exercise, format, count(passed) answered, count(*) assigned, max(started_at) last
            from attempt_exercise join attempt on attempt.id=attempt_id where learner=:learner and exam=:exam group by exercise, format""")
            .param("learner", learner).param("exam", exam.info.id).query { row, _ ->
                (row.getString("exercise") to row.getString("format")) to
                    Use(row.getLong("answered"), row.getLong("assigned"), row.getObject("last", OffsetDateTime::class.java).toInstant())
            }.list().toMap()
        private val uses = formats.entries.groupBy({ it.key.first }, { it.value })
            .mapValues { (_, all) -> Use(all.sumOf { it.answered }, all.sumOf { it.assigned }, all.maxOf { it.last }) }
        private val rules = mutableMapOf<String, Int>()
        private val given = mutableMapOf<String, Int>()

        /** New sentences first, then those answered less often and longer ago. Rules alternate within a round. */
        fun take(set: ExerciseSet, chosen: Set<String>): Exercise? = set.items.filter { it.id !in chosen }.minWithOrNull(compareBy(
            { use(it).answered }, { rules[it.rule] ?: 0 }, { use(it).assigned }, { use(it).last }, { sha256("$learner/${it.id}") }))?.let { build(set, it, random) }

        fun build(set: ExerciseSet, sentence: Sentence, random: Random): Exercise {
            val format = sentence.formats.minWith(compareBy({ formats[sentence.id to it]?.answered ?: 0L }, { given[it] ?: 0 }, { sha256("$learner/${sentence.id}/$it") }))
            rules.merge(sentence.rule, 1, Int::plus)
            given.merge(format, 1, Int::plus)
            return sentence.exercise(set, exam.skill(set.skill)?.label ?: set.skill, exam.rules.getValue(sentence.rule), format, random)
        }

        private fun use(sentence: Sentence) = uses[sentence.id] ?: Use()
    }

    companion object {
        const val SIZE = 10
        /** Earlier mistakes in a round with new sentences. */
        private const val RETURNING = 2
        private val blockList = object : TypeReference<List<Block>>() {}
    }
}
