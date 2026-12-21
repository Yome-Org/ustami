package org.ustami

import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/** Задание, выданное попытке. `repeated` значит, что ученик его уже открывал: нового в пуле не нашлось. */
data class Pick(val block: Int, val type: String, val task: String, val version: Int, val repeated: Boolean)
/** Содержимое, с которым начинается попытка. */
data class Material(val blocks: List<Block>, val picks: List<Pick>)

/** Собирает пробник, раздел, письмо или упражнение из отдельных заданий. Учёт пройденного общий для пробника и тренировки. */
@Component
class Pool(private val db: JdbcClient) {
    fun mock(exam: Exam, learner: UUID): Material {
        if (!exam.mock) invalid("no_content")
        val draw = Draw(exam, learner, practice = false)
        return draw.material(exam.info.mock.mapIndexed { index, block ->
            Block(block.label, block.minutes, block.parts.map { draw.part(index, it) }, if (block.writing) draw.take(index, WRITING, exam.writing) else null)
        })
    }

    fun section(exam: Exam, learner: UUID, section: Section): Material {
        if (section !in exam.sections) invalid("no_content")
        val draw = Draw(exam, learner, practice = true)
        return draw.material(listOf(Block(section.label, 0, section.parts.map { draw.part(0, it) })))
    }

    /** Новое письмо никогда не повторяет тему исходного, если в пуле есть другая. */
    fun letter(exam: Exam, learner: UUID, source: UUID?): Material {
        val previous = db.sql("select task from attempt_task where attempt_id=:id and type='$WRITING'").param("id", source).query(String::class.java).optional().orElse(null)
        val draw = Draw(exam, learner, practice = true)
        val task = draw.take(0, WRITING, exam.writing.filter { it.id != previous }.ifEmpty { exam.writing })
        return draw.material(listOf(Block("Schreiben", 0, writing = task)))
    }

    fun drill(exam: Exam, learner: UUID, skill: String?): Pair<Drill, Material> {
        val draw = Draw(exam, learner, practice = true)
        val drill = draw.take(0, DRILL, exam.drills.filter { skill == null || it.skill == skill })
        return drill to draw.material(listOf(Block(drill.label, 0, drill.parts)))
    }

    private data class Use(val opened: Long = 0, val assigned: Long = 0, val last: Instant = Instant.EPOCH)

    private inner class Draw(private val exam: Exam, private val learner: UUID, private val practice: Boolean) {
        private val uses = db.sql("""select type, task, count(opened_at) opened, count(*) assigned, max(coalesce(opened_at, assigned_at)) last
            from attempt_task join attempt on attempt.id=attempt_id where learner=:learner and exam=:exam group by type, task""")
            .param("learner", learner).param("exam", exam.info.id).query { row, _ ->
                (row.getString("type") to row.getString("task")) to
                    Use(row.getLong("opened"), row.getLong("assigned"), row.getObject("last", OffsetDateTime::class.java).toInstant())
            }.list().toMap()
        private val picks = mutableListOf<Pick>()
        private val topics = mutableSetOf<String>()

        fun part(block: Int, type: String) = exam.type(type).part(take(block, type, exam.tasks.getValue(type)))

        /** Сначала новое, затем то, что ученик открывал реже и давнее. При равенстве порядок у каждого ученика свой. */
        fun <T : Pooled> take(block: Int, type: String, all: List<T>): T {
            if (all.isEmpty()) invalid("no_content")
            fun use(task: Pooled) = uses[type to task.id] ?: Use()
            val (seen, fresh) = all.partition { use(it).opened > 0 }
            // Тренировка не забирает последние новые задания, иначе следующий пробник пришлось бы собирать из знакомых.
            val reserve = if (practice && type != WRITING && type != DRILL) minOf(3, all.size / 10) else 0
            return (if (fresh.size > reserve || seen.isEmpty()) all else seen).minWith(compareBy<T>({ use(it).opened },
                { task -> task.topics.count { it in topics } }, { use(it).assigned }, { use(it).last }, { sha256("$learner/$type/${it.id}") })).also {
                topics += it.topics
                picks += Pick(block, type, it.id, it.version, use(it).opened > 0)
            }
        }

        fun material(blocks: List<Block>) = Material(blocks, picks)
    }

    companion object {
        const val WRITING = "writing"
        const val DRILL = "drill"
    }
}
