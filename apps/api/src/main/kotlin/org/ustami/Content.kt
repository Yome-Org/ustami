package org.ustami

import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

data class Item(val id: String = "", val prompt: String = "", val options: List<String> = emptyList(), val answer: Int, val explanation: String)
data class Part(val id: String, val label: String, val instruction: String? = null, val passage: String? = null,
                val audio: String? = null, val items: List<Item> = emptyList(), val audioHash: String? = null)
/** Блок в том виде, в котором его получает попытка: задания и тема письма уже подставлены. */
data class Block(val label: String, val minutes: Long, val parts: List<Part> = emptyList(), val writing: WritingTask? = null)

/** Материал, который сервер выбирает из пула. Общие темы помогают не собрать пробник об одном и том же. */
interface Pooled { val id: String; val version: Int; val status: String; val topics: List<String> }
data class Task(override val id: String, override val version: Int, override val status: String, override val topics: List<String> = emptyList(),
                val instruction: String? = null, val credit: String? = null, val passage: String? = null, val audio: String? = null,
                val options: List<String> = emptyList(), val items: List<Item>) : Pooled
data class WritingTask(override val id: String, override val version: Int, val prompt: String, val points: List<String>, val register: String,
                       override val status: String = "draft", override val topics: List<String> = emptyList()) : Pooled
data class Drill(override val id: String, override val version: Int, override val status: String, val skill: String, val label: String, val parts: List<Part>,
                 override val topics: List<String> = emptyList()) : Pooled

/** Тип задания: то, что одинаково у всех заданий этой части экзамена. Номера заданий в Hören произносит диктор, поэтому они закреплены за типом. */
data class PartType(val id: String, val label: String, val instruction: String? = null, val first_number: Int? = null) {
    fun part(task: Task): Part {
        val gaps = "{{" in task.passage.orEmpty()
        return Part(id, label, listOfNotNull(task.instruction ?: instruction, task.credit).joinToString("\n\n").ifEmpty { null }, task.passage, task.audio,
            task.items.mapIndexed { index, item ->
                item.copy(id = "$id-${index + 1}", options = item.options.ifEmpty { task.options }, prompt = when {
                    first_number != null -> "${first_number + index}. ${item.prompt}"
                    item.prompt.isEmpty() && gaps -> "Lücke ${index + 1}"
                    else -> item.prompt
                })
            })
    }
}
data class MockBlock(val label: String, val minutes: Long, val parts: List<String> = emptyList(), val writing: Boolean = false)
data class Section(val id: String, val label: String, val parts: List<String>)
data class Skill(val id: String, val label: String, val hint: String)
data class ExamInfo(val id: String, val title: String, val language: String, val explanation_language: String, val sound_check: String? = null,
                    val parts: List<PartType>, val mock: List<MockBlock>, val sections: List<Section>, val skills: List<Skill>)

class Exam(val info: ExamInfo, val tasks: Map<String, List<Task>>, val writing: List<WritingTask>, val drills: List<Drill>, val audio: File) {
    /** Разделы, для которых есть материал. В публичной выдаче часть заданий может ещё ждать проверки. */
    val sections = info.sections.filter { covers(it.parts) }
    val mock = info.mock.all { covers(it.parts) && (!it.writing || writing.isNotEmpty()) }
    fun skill(id: String?) = info.skills.find { it.id == id }
    fun type(id: String) = info.parts.first { it.id == id }
    private fun covers(parts: List<String>) = parts.all { !tasks[it].isNullOrEmpty() }
}

@Component
class Catalog(private val json: ObjectMapper, @Value("\${USTAMI_CONTENT:../../content}") root: String,
              @Value("\${USTAMI_PUBLISHED_CONTENT_ONLY:false}") private val publishedOnly: Boolean) {
    val exams: Map<String, Exam> = folders(File(root)).associate { folder ->
        val info = json.readValue(File(folder, "exam.json"), ExamInfo::class.java)
        val exam = Exam(info, info.parts.associate { it.id to load<Task>(folder, "tasks/${it.id}") }, load(folder, "writing"), load(folder, "drills"), File(folder, "audio"))
        check(!publishedOnly || exam.mock) { "No published task for every part of the mock in ${info.id}" }
        info.id to exam
    }.also { check(it.isNotEmpty()) { "No exams in $root" } }

    fun exam(id: String): Exam = exams[id] ?: invalid("unknown_exam")

    private fun folders(root: File) = root.listFiles { file -> File(file, "exam.json").isFile }.orEmpty().sortedBy { it.name }
    private fun visible(status: String) = status in setOf("validated", "reviewed") || !publishedOnly && status == "draft"
    private inline fun <reified T : Pooled> load(folder: File, kind: String): List<T> =
        File(folder, kind).listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.name }
            .map { json.readValue(it, T::class.java) }.filter { visible(it.status) }
}

fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
fun sha256(text: String): String = sha256(text.toByteArray())
