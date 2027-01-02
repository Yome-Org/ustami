package org.ustami

import java.io.File
import java.time.Duration
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.system.exitProcess
import tools.jackson.module.kotlin.jacksonObjectMapper

/** A purpose-written letter with the points and grades its author expects. Several of them stand for a borderline case. */
private data class SampleLetter(val id: String, val task: String, val letter: String, val expected: Map<String, String>, val note: String? = null)

/** Reviews the letters of letters.json several times with the prompt, model and checks of the server, but without its budget. */
fun main(args: Array<String>) {
    val target = args[0]
    val runs = args.getOrNull(1)?.toInt() ?: 3
    val locale = Locale.forLanguageTag(args.getOrNull(2) ?: "en")
    val json = jacksonObjectMapper()
    val ai = OpenAi(System.getenv("USTAMI_AI_ENDPOINT") ?: "https://api.openai.com/v1/responses", System.getenv("OPENAI_API_KEY").orEmpty(),
        System.getenv("USTAMI_AI_MODEL") ?: "gpt-6-luna", Duration.ofMinutes(4), json)
    if (!ai.configured) { System.err.println("Set OPENAI_API_KEY"); exitProcess(2) }
    val exam = Catalog(json, "../../content", false).exam("telc-b1", locale)
    val written = exam.info.written!!
    val letters = json.readValue(SampleLetter::class.java.getResource("/letters.json")!!.readText(), Array<SampleLetter>::class.java)
        .filter { args.size < 4 || it.id in args.drop(3) }
    val pool = Executors.newFixedThreadPool(8)
    val jobs = letters.flatMap { sample -> List(runs) { sample } }.map { sample ->
        pool.submit(Callable {
            val task = exam.writing.first { it.id == sample.task }
            val start = System.nanoTime()
            val reply = runCatching {
                val input = ai.input(LetterReview.request(task, sample.letter, exam.info.level, exam.info.skills, null, locale, json, written.writing_criteria))
                ai.send(input, 8_000)
            }
            val review = reply.mapCatching { LetterReview.accept(checkNotNull(it.json) { it.error.orEmpty() }, task, sample.letter, exam.info.skills, null, ai.model, locale.language, written) }
            mapOf("id" to sample.id, "seconds" to (System.nanoTime() - start) / 1_000_000_000, "usage" to reply.getOrNull()?.usage,
                "error" to review.exceptionOrNull()?.toString(), "review" to review.getOrNull(), "answer" to reply.getOrNull()?.json)
        })
    }
    val results = jobs.map { it.get() }
    pool.shutdown()
    File(target).writeText(json.writeValueAsString(mapOf("model" to ai.model, "version" to LetterReview.VERSION, "letters" to letters, "results" to results)))

    val outside = letters.sumOf { sample ->
        val scores = results.filter { it["id"] == sample.id }.map { (it["review"] as Review?)?.score }
        println("\n${sample.id}: expected ${sample.expected}")
        scores.count { score ->
            val covered = results.filter { it["id"] == sample.id }.map { it["review"] as Review? }.first { it?.score === score }?.points?.count { it.covered }
            val grades = score?.criteria?.associate { it.id to it.grade }.orEmpty()
            val fits = score != null && score.topic == sample.expected["topic"] &&
                (score.topic == "missed" || sample.expected.filterKeys { it in grades }.all { (id, allowed) -> grades.getValue(id) in allowed }) &&
                (score.topic != "met" || covered.toString() in sample.expected.getValue("points"))
            println("  ${if (fits) "ok  " else "DIFF"} topic ${score?.topic}, $covered points, ${grades.values.joinToString(" ")}, ${score?.points} of ${score?.max_points}")
            !fits
        }
    }
    val usage = results.mapNotNull { it["usage"] as Usage? }
    println("\n$outside of ${results.size} reviews differ, ${results.count { it["error"] != null }} failed, " +
        "${usage.sumOf { it.input }} input and ${usage.sumOf { it.output }} output tokens, the slowest took ${results.maxOf { it["seconds"] as Long }} s")
}
