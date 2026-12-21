package org.ustami

import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

data class Item(val id: String, val prompt: String, val options: List<String>, val answer: Int, val explanation: String)
data class Part(val id: String, val label: String, val instruction: String? = null, val passage: String? = null,
                val audio: String? = null, val items: List<Item> = emptyList(), val audioHash: String? = null)
data class WritingTask(val id: String, val version: Int, val prompt: String, val points: List<String>, val register: String, val status: String = "draft")
/** Блок в том виде, в котором его получает попытка: тема письма уже подставлена. */
data class Block(val label: String, val minutes: Long, val parts: List<Part> = emptyList(), val writing: WritingTask? = null)

data class SetBlock(val label: String, val minutes: Long, val parts: List<Part> = emptyList(), val writing: String? = null)
data class ExamSet(val id: String, val version: Int, val title: String, val status: String, val blocks: List<SetBlock>,
                   /** Материал для тренировки раздела, в пробник не попадает. */
                   val practice_only: Boolean = false) {
    fun covers(section: Section) = blocks.flatMap { it.parts }.map { it.id }.containsAll(section.parts)
}
data class Drill(val id: String, val version: Int, val status: String, val skill: String, val label: String, val parts: List<Part>)
data class Section(val id: String, val label: String, val parts: List<String>)
data class Skill(val id: String, val label: String, val hint: String)
data class ExamInfo(val id: String, val title: String, val language: String, val explanation_language: String,
                    val sound_check: String? = null, val sections: List<Section>, val skills: List<Skill>)

class Exam(val info: ExamInfo, val sets: List<ExamSet>, val writing: List<WritingTask>, val drills: List<Drill>, val audio: File) {
    /** Разделы, для которых есть материал. В публичной выдаче часть комплектов может ещё ждать проверки. */
    val sections = info.sections.filter { section -> sets.any { it.status != "retired" && it.covers(section) } }
    fun skill(id: String?) = info.skills.find { it.id == id }
}

/** Содержимое, с которым начинается попытка. */
data class Material(val id: String, val version: Int, val writingTask: String?, val blocks: List<Block>)

@Component
class Catalog(private val json: ObjectMapper, @Value("\${USTAMI_CONTENT:../../content}") root: String,
              @Value("\${USTAMI_PUBLISHED_CONTENT_ONLY:false}") private val publishedOnly: Boolean) {
    val exams: Map<String, Exam> = folders(File(root)).associate { folder ->
        val info = json.readValue(File(folder, "exam.json"), ExamInfo::class.java)
        val writing = load<WritingTask>(folder, "writing").filter { visible(it.status) }
        val sets = load<ExamSet>(folder, "sets").filter { set ->
            visible(set.status) && set.blocks.all { block -> block.writing == null || writing.any { it.id == block.writing } }
        }
        val drills = load<Drill>(folder, "drills").filter { visible(it.status) }
        if (publishedOnly) check(sets.any { !it.practice_only } && writing.isNotEmpty()) { "No published exam set or writing task for ${info.id}" }
        info.id to Exam(info, sets, writing, drills, File(folder, "audio"))
    }.also { check(it.isNotEmpty()) { "No exams in $root" } }

    fun exam(id: String): Exam = exams[id] ?: invalid("unknown_exam")

    fun mock(exam: Exam, set: ExamSet): Material {
        val blocks = set.blocks.map { block ->
            Block(block.label, block.minutes, block.parts, block.writing?.let { id -> exam.writing.first { it.id == id } })
        }
        return Material(set.id, set.version, blocks.firstNotNullOfOrNull { it.writing }?.id, blocks)
    }

    fun section(set: ExamSet, section: Section): Material {
        val parts = set.blocks.flatMap { it.parts }.filter { it.id in section.parts }
        return Material(set.id, set.version, null, listOf(Block(section.label, 0, parts)))
    }

    fun letter(task: WritingTask) = Material(task.id, task.version, task.id, listOf(Block("Schreiben", 0, writing = task)))
    fun drill(drill: Drill) = Material(drill.id, drill.version, null, listOf(Block(drill.label, 0, drill.parts)))

    private fun folders(root: File) = root.listFiles { file -> File(file, "exam.json").isFile }.orEmpty().sortedBy { it.name }
    private fun visible(status: String) = !publishedOnly || status in setOf("validated", "reviewed")
    private inline fun <reified T> load(folder: File, kind: String): List<T> =
        File(folder, kind).listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.name }
            .map { json.readValue(it, T::class.java) }
}

fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
fun sha256(text: String): String = sha256(text.toByteArray())
