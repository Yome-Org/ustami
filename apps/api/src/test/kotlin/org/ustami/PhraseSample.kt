package org.ustami

import java.io.File
import java.time.Duration
import java.util.Locale
import java.util.concurrent.CompletableFuture
import kotlin.system.exitProcess
import tools.jackson.module.kotlin.jacksonObjectMapper

/** Writes cards for a file with one phrase per line with the prompt, model and checks of the server, but without its budget. */
fun main(args: Array<String>) {
    val (source, language, target) = args
    val json = jacksonObjectMapper()
    val ai = OpenAi(System.getenv("USTAMI_AI_ENDPOINT") ?: "https://api.openai.com/v1/responses", System.getenv("OPENAI_API_KEY").orEmpty(),
        System.getenv("USTAMI_AI_MODEL") ?: "gpt-6-luna", Duration.ofMinutes(4), json)
    if (!ai.configured) { System.err.println("Set OPENAI_API_KEY"); exitProcess(2) }
    val phrases = File(source).readLines().map { it.trim() }.filter { it.isNotEmpty() }
    val batches = phrases.chunked(System.getenv("USTAMI_SAMPLE_SIZE")?.toInt() ?: PhraseCards.MAX_PHRASES).map { batch ->
        CompletableFuture.supplyAsync {
            val start = System.nanoTime()
            val request = PhraseCards.request(batch, Locale.forLanguageTag(language), json).let { it.copy(effort = System.getenv("USTAMI_SAMPLE_EFFORT") ?: it.effort) }
            val reply = runCatching { ai.count(ai.input(request)); ai.send(ai.input(request), request.maxOutputTokens) }
            val cards = reply.mapCatching { PhraseCards.accept(checkNotNull(it.json) { it.error.orEmpty() }, batch.size, json) }
            val seconds = (System.nanoTime() - start) / 1_000_000_000
            val usage = reply.getOrNull()?.usage
            println("${batch.size} phrases, $seconds s, ${usage?.input} input and ${usage?.output} output tokens" + (cards.exceptionOrNull()?.let { ", failed: ${it.message}" } ?: ""))
            val raw = reply.getOrNull()?.json?.path("cards")
            cards.map { it.mapIndexed { index, card -> Triple(batch[index], card, raw?.get(index)) } }
        }
    }.map { it.join() }
    val cards = batches.flatMap { it.getOrDefault(emptyList()) }
    File(target).writeText(json.writeValueAsString(mapOf("model" to ai.model, "version" to PhraseCards.VERSION,
        // The raw answer shows what the checks changed or refused.
        "cards" to cards.map { (phrase, card, raw) -> mapOf("phrase" to phrase, "card" to card, "answer" to raw) })))
    println("${cards.count { it.second != null }} of ${phrases.size} cards")
    if (batches.any { it.isFailure }) exitProcess(1)
}
