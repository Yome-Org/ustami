package org.ustami

import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import java.util.Locale
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import org.springframework.web.servlet.LocaleResolver
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper

data class Item(val id: String = "", val prompt: String = "", val options: List<String> = emptyList(), val answer: Int, val explanation: String)
/**
 * maxPoints is the weight of the whole part in the exam. Drills and snapshots made before weights existed have none.
 * Snapshots taken before credit became its own field keep it at the end of the instruction and have no credit.
 */
data class Part(val id: String, val label: String, val instruction: String? = null, val passage: String? = null,
                val audio: String? = null, val items: List<Item> = emptyList(), val audioHash: String? = null, val credit: String? = null,
                val maxPoints: Double? = null)
/** A block as the attempt receives it: tasks and the letter topic are already filled in. The Schreiben block of a mock also keeps the rules of the written exam. */
data class Block(val label: String, val minutes: Long, val parts: List<Part> = emptyList(), val writing: WritingTask? = null, val written: WrittenRules? = null,
                 val exercises: List<Exercise> = emptyList())
/** The rules of the written exam as an attempt saw them at its start: a later change to the catalog does not move its pass mark. */
data class WrittenRules(val passPercent: Int, val writingMaxPoints: Double, val subtests: List<Subtest>)
data class Subtest(val label: String, val parts: List<String>)

/** Material the server picks from the pool. Topics help to avoid a mock that is all about one thing. */
interface Pooled { val id: String; val version: Int; val status: String; val topics: List<String> }
data class Task(override val id: String, override val version: Int, override val status: String, override val topics: List<String> = emptyList(),
                val instruction: String? = null, val credit: String? = null, val passage: String? = null, val audio: String? = null,
                val options: List<String> = emptyList(), val items: List<Item>) : Pooled
data class WritingTask(override val id: String, override val version: Int, val prompt: String, val points: List<String>, val register: String,
                       override val status: String = "draft", override val topics: List<String> = emptyList()) : Pooled
data class Drill(override val id: String, override val version: Int, override val status: String, val skill: String, val label: String, val parts: List<Part>,
                 override val topics: List<String> = emptyList()) : Pooled

/** Task type: everything shared by the tasks of one exam part. The narrator says the Hören task numbers aloud, so they belong to the type. */
data class PartType(val id: String, val label: String, val instruction: String? = null, val first_number: Int? = null) {
    fun part(task: Task, maxPoints: Double? = null): Part {
        val gaps = "{{" in task.passage.orEmpty()
        return Part(id, label, task.instruction ?: instruction, task.passage, task.audio,
            maxPoints = maxPoints, items = task.items.mapIndexed { index, item ->
                item.copy(id = "$id-${index + 1}", options = item.options.ifEmpty { task.options }, prompt = when {
                    first_number != null -> "${first_number + index}. ${item.prompt}"
                    item.prompt.isEmpty() && gaps -> "Lücke ${index + 1}"
                    else -> item.prompt
                })
            }, credit = task.credit)
    }
}
data class MockBlock(val label: String, val minutes: Long, val parts: List<String> = emptyList(), val writing: Boolean = false)
data class Section(val id: String, val label: String, val parts: List<String>)
/**
 * Rules of the written exam: the weight of each part scored by key and the pass mark, which covers them and Schreiben together.
 * They are kept apart from the part types, so that changing a weight does not invalidate the review receipts of tasks.
 * The reserve above the pass mark fills the readiness, and the grades are the points of A, B, C and D in every criterion of the letter.
 * Without them an exam has no readiness (ADR 0030).
 */
data class Written(val pass_percent: Int, val writing_max_points: Double, val subtests: List<String>, val max_points: Map<String, Double>,
                   val reserve: Int? = null, val writing_grades: List<Int> = emptyList(), val writing_criteria: List<Criterion> = emptyList())
/**
 * What a letter is graded for. The hint tells the model what the grades mean. One criterion comes from the covered task points, and the server grades it.
 * With [greeting_and_closing] the best grade needs both in the letter.
 */
data class Criterion(val id: String, val label: String, val hint: String, val from_points: Boolean = false, val greeting_and_closing: Boolean = false)
data class Skill(val id: String, val label: String, val hint: String)
data class Named(val id: String, val label: String)
/** level is the CEFR level of the exam, such as B1. Feedback on letters is written for it. */
data class ExamInfo(val id: String, val title: String, val level: String, val language: String, val explanation_language: String, val sound_check: String? = null,
                    val parts: List<PartType>, val mock: List<MockBlock>, val sections: List<Section>, val skills: List<Skill>,
                    val written: Written? = null, /** Names of short practice that belongs to no single skill. */ val practice: List<Named> = emptyList())

/** Translated explanations of one task. They apply only to the version they were made for. */
data class Explanations(val version: Int, val texts: List<String>)
/**
 * The part of a cutting recipe the learner may read after the attempt: what the people in the recording say, text by text and without the narrator.
 * Earlier recordings are hashes of replaced files with exactly the same words.
 */
data class Recipe(val texts: List<Heard> = emptyList(), val earlier_recordings: List<String> = emptyList())
data class Heard(val transcript: String)
/** One file in locales/: labels and explanations in another language. Everything missing here stays in the base language. */
data class Translation(val language: String, val labels: Map<String, String> = emptyMap(), val skills: Map<String, String> = emptyMap(),
                       val drills: Map<String, String> = emptyMap(), val rules: Map<String, String> = emptyMap(), val explanations: Map<String, Explanations> = emptyMap())

class Exam(val info: ExamInfo, val tasks: Map<String, List<Task>>, val writing: List<WritingTask>, val drills: List<Drill>, val audio: File,
           val exercises: List<ExerciseSet> = emptyList(), /** Explanations of the exercises: one text for every grammar rule. */ val rules: Map<String, String> = emptyMap()) {
    /** Sections that have material. In the public catalog some tasks may still be waiting for review. */
    val sections = info.sections.filter { covers(it.parts) }
    /** What can be practised without a timer: a whole section or one part of it. Parts outside the sections are not in the exam. */
    fun practised(id: String): Section? = info.sections.find { it.id == id }
        ?: info.parts.find { part -> part.id == id && info.sections.any { id in it.parts } }?.let { Section(it.id, it.label, listOf(it.id)) }
    val mock = info.mock.all { covers(it.parts) && (!it.writing || writing.isNotEmpty()) }
    fun skill(id: String?) = info.skills.find { it.id == id }
    /** Levels with exercises. Without them short practice falls back to the drills. */
    val levels = LEVELS.filter { level -> exercises.any { it.level == level } }
    fun practice(id: String) = info.practice.find { it.id == id }?.label ?: id
    /** Rules for the snapshot of a mock. A subtest without a section means broken content, and the check of content reports it. */
    fun writtenRules(): WrittenRules? = info.written?.let { rules ->
        WrittenRules(rules.pass_percent, rules.writing_max_points, rules.subtests.map { id ->
            val section = info.sections.find { it.id == id } ?: return null
            Subtest(section.label, section.parts)
        })
    }
    fun type(id: String) = info.parts.first { it.id == id }

    fun translated(to: Translation): Exam {
        fun items(path: String, version: Int, items: List<Item>): List<Item> {
            val texts = to.explanations[path]?.takeIf { it.version == version && it.texts.size == items.size }?.texts ?: return items
            return items.mapIndexed { index, item -> item.copy(explanation = texts[index]) }
        }
        return Exam(info.copy(explanation_language = to.language,
            parts = info.parts.map { it.copy(label = to.labels[it.id] ?: it.label) },
            sections = info.sections.map { it.copy(label = to.labels[it.id] ?: it.label) },
            skills = info.skills.map { it.copy(label = to.skills[it.id] ?: it.label) },
            practice = info.practice.map { it.copy(label = to.labels[it.id] ?: it.label) },
            written = info.written?.let { written -> written.copy(writing_criteria = written.writing_criteria.map { it.copy(label = to.labels[it.id] ?: it.label) }) }),
            tasks.mapValues { (type, all) -> all.map { it.copy(items = items("tasks/$type/${it.id}", it.version, it.items)) } }, writing,
            drills.map { drill ->
                val texts = items("drills/${drill.id}", drill.version, drill.parts.flatMap { it.items }).iterator()
                drill.copy(label = to.drills[drill.id] ?: drill.label, parts = drill.parts.map { part -> part.copy(items = part.items.map { texts.next() }) })
            }, audio, exercises, rules + to.rules)
    }

    fun covers(parts: List<String>) = parts.all { !tasks[it].isNullOrEmpty() }
}

/** The exam of a request that names none. It also comes first in the catalog, because apps released before the choice of an exam show the first one. */
const val DEFAULT_EXAM = "telc-b1"

@Component
class Catalog(private val json: ObjectMapper, @Value("\${USTAMI_CONTENT:../../content}") root: String,
              @Value("\${USTAMI_PUBLISHED_CONTENT_ONLY:false}") private val publishedOnly: Boolean) {
    val exams: Map<String, Exam> = folders(File(root)).associate { folder ->
        val info = json.readValue(File(folder, "exam.json"), ExamInfo::class.java)
        val exam = Exam(info, info.parts.associate { it.id to load<Task>(folder, "tasks/${it.id}") }, load(folder, "writing"), load(folder, "drills"), File(folder, "audio"),
            info.skills.flatMap { load<ExerciseSet>(folder, "exercises/${it.id}") },
            File(folder, "exercises/rules.json").takeIf { it.isFile }?.let { json.readValue(it, object : TypeReference<Map<String, String>>() {}) } ?: emptyMap())
        check(!publishedOnly || exam.mock) { "No published task for every part of the mock in ${info.id}" }
        info.id to exam
    }.also { check(it.isNotEmpty()) { "No exams in $root" } }

    private val translated: Map<String, Map<String, Exam>> = folders(File(root)).associate { folder ->
        val exam = exams.getValue(folder.name)
        folder.name to File(folder, "locales").listFiles { file -> file.extension == "json" }.orEmpty()
            .map { json.readValue(it, Translation::class.java) }.associate { it.language to exam.translated(it) }
    }
    private val recipes: Map<String, Map<String, Recipe>> = exams.mapValues { (_, exam) ->
        val ending = ".cut.json"
        exam.audio.listFiles { file -> file.name.endsWith(ending) }.orEmpty().associate { file ->
            file.name.removeSuffix(ending) + ".m4a" to json.readValue(file, Recipe::class.java)
        }
    }
    /** What is said in the current recording of this name, one entry per text. */
    fun transcript(exam: String, recording: String): List<String>? = recipes[exam]?.get(recording)?.texts?.map { it.transcript }

    /** The current recording that says the same as an earlier one with this hash. */
    fun sameSpeech(exam: String, hash: String): String? = recipes[exam]?.entries?.find { hash in it.value.earlier_recordings }?.key

    val languages: Set<String> = exams.values.map { it.info.explanation_language }.toSet() + translated.values.flatMap { it.keys }

    /** An exam with labels and explanations in the learner's language, or in the base one if there is no translation. */
    fun find(id: String, locale: Locale): Exam? = translated[id]?.get(locale.language) ?: exams[id]
    fun all(locale: Locale): List<Exam> = exams.keys.map { exam(it, locale) }
    fun exam(id: String, locale: Locale = Locale.ENGLISH): Exam = find(id, locale) ?: invalid("unknown_exam")

    private fun folders(root: File) = root.listFiles { file -> File(file, "exam.json").isFile }.orEmpty()
        .sortedWith(compareBy({ it.name != DEFAULT_EXAM }, { it.name }))
    private fun visible(status: String) = status in setOf("validated", "reviewed") || !publishedOnly && status == "draft"
    private inline fun <reified T : Pooled> load(folder: File, kind: String): List<T> =
        File(folder, kind).listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.name }
            .map { json.readValue(it, T::class.java) }.filter { visible(it.status) }
}

/** The request language comes from Accept-Language. A language without a translation falls back to English. */
@Configuration
class Languages {
    @Bean
    fun localeResolver(catalog: Catalog): LocaleResolver = AcceptHeaderLocaleResolver().apply {
        supportedLocales = catalog.languages.map(Locale::forLanguageTag)
        setDefaultLocale(Locale.ENGLISH)
    }
}

fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
fun sha256(text: String): String = sha256(text.toByteArray())
