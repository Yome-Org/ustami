package org.ustami

import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Semaphore
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/** Prices in microdollars per million tokens. Input uses the cache write price, which is the upper bound. */
data class Tariff(val id: String, val input: Long, val output: Long)

@ConfigurationProperties("ustami.ai")
data class AiSettings(
    val dailyBudgetMicros: Long = 500_000,
    val learnerDailyCalls: Int = 20,
    /** Phrase cards have their own share of the daily budget and their own learner limit, so that letters keep the rest (ADR 0026). */
    val phraseBudgetMicros: Long = 200_000,
    val learnerDailyPhraseCalls: Int = 30,
    /** How long a request for phrase cards may take with their check. The apps wait 90 seconds. */
    val phrasePatience: Duration = Duration.ofSeconds(80),
    val parallelCalls: Int = 8,
    /** Photo recognitions held in memory at once. Two pages take up to 14 MB before decoding. */
    val parallelPhotos: Int = 8,
    val timeout: Duration = Duration.ofSeconds(75),
    /** Tariff of another model. Without it paid calls are switched off. */
    val tariff: Tariff? = null,
)

/**
 * The only way to the paid model (ADR 0009). The reserve is committed before the request, the request itself runs outside
 * a transaction and does not hold a database connection.
 */
@Component
@EnableConfigurationProperties(AiSettings::class)
class AiGateway(private val db: JdbcClient, private val tx: TransactionTemplate, private val ai: OpenAi, private val settings: AiSettings) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val slots = Semaphore(settings.parallelCalls)
    private val tariff = settings.tariff ?: Tariff("gpt-6-luna-2026-12", 125_000, 500_000).takeIf { ai.model == "gpt-6-luna" }
    val configured: Boolean get() = ai.configured && tariff != null
    val model: String get() = ai.model

    /** Records of deleted attempts keep the learner only while they count towards that day's limit. */
    @Scheduled(fixedDelay = 3_600_000)
    fun forgetDeletedLearners() {
        db.sql("update ai_call set learner=null where attempt_id is null and learner is not null and day<:today")
            .param("today", LocalDate.now(ZoneOffset.UTC)).update()
    }

    fun requireConfigured() { if (!configured) throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "ai_unavailable") }

    /**
     * [accept] parses the answer and throws when it is unusable: the cost is recorded all the same.
     * [save] stores the result in one transaction with the final cost.
     * [attempt] is null for work that does not belong to an attempt.
     * [key] stays in the record of the call for good, so it must not name the learner.
     * [saved] finds the result of an equal request that has finished since the caller looked for it. Then nothing is paid.
     */
    fun <T : Any> call(learner: UUID, attempt: UUID?, key: String, request: AiRequest,
                       accept: (tools.jackson.databind.JsonNode) -> T, saved: () -> T?, save: (T) -> Unit): T {
        requireConfigured()
        precheck(learner, key, request)
        if (!slots.tryAcquire()) throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "ai_busy", now().plusSeconds(15))
        try {
            val input = ai.input(request)
            val tokens = try { ai.count(input) } catch (error: Exception) {
                log.warn("AI input count failed: {}", error.javaClass.simpleName)
                throw ApiError(HttpStatus.BAD_GATEWAY, "ai_failed")
            }
            val reserve = cost(Usage(tokens, request.maxOutputTokens.toLong()))
            var ready: T? = null
            val call = admit(learner, attempt, key, request.operation, reserve) { saved().also { ready = it } != null } ?: return checkNotNull(ready)
            val started = System.nanoTime()
            val reply = try { ai.send(input, request.maxOutputTokens) } catch (error: Exception) {
                val free = error is AiRejected || causes(error).any { it is java.net.ConnectException || it is java.net.http.HttpConnectTimeoutException }
                // The outcome is unknown: the request may have been processed, so the reserve stays until the end of the day.
                val code = if (error is AiRejected || error is AiUncertain) error.message else error.javaClass.simpleName
                settle(call, started, if (free) "failed" else "unknown", if (free) 0 else null, null, code)
                throw ApiError(HttpStatus.BAD_GATEWAY, "ai_failed")
            }
            val spent = reply.usage?.let(::cost)
            // A cost above the reserve pauses further calls, but the learner still gets the answer that is already paid for.
            val above = "usage_above_reserve".takeIf { spent != null && spent > reserve }
            val result = reply.json?.let { runCatching { accept(it) }.getOrNull() }
            if (result == null) {
                settle(call, started, if (spent == null) "unknown" else "failed", spent, reply.usage, above ?: reply.error ?: "invalid_result")
                throw ApiError(HttpStatus.BAD_GATEWAY, "ai_failed")
            }
            settle(call, started, "done", spent ?: reserve, reply.usage, above) { save(result) }
            return result
        } finally { slots.release() }
    }

    fun cost(usage: Usage): Long {
        val price = checkNotNull(tariff)
        return Math.ceilDiv(usage.input * price.input + usage.output * price.output, 1_000_000L)
    }

    internal data class Call(val id: Long, val learner: UUID, val day: LocalDate, val reserve: Long)

    /** Refuses early, before the letter or photo is sent to the token counter. The final decision is still made by [admit]. */
    private fun precheck(learner: UUID, key: String, request: AiRequest) {
        val day = LocalDate.now(ZoneOffset.UTC)
        val open = db.sql("select not paused and spent_micros+reserved_micros+:least<=:limit from ai_budget where day=:day")
            .param("least", cost(Usage(0, request.maxOutputTokens.toLong()))).param("limit", settings.dailyBudgetMicros).param("day", day)
            .query(Boolean::class.javaObjectType).optional().orElse(true)
        if (!open) throw exhausted(day, request.operation)
        checkLearner(learner, day, request.operation)
        checkShare(day, request.operation, cost(Usage(0, request.maxOutputTokens.toLong())))
        val running = db.sql("select exists(select 1 from ai_call where op_key=:key and status='running' and created_at>=now()-make_interval(secs=>:secs))")
            .param("key", key).param("secs", abandonedAfter).query(Boolean::class.javaObjectType).single()
        if (running) throw inProgress()
    }

    private fun checkLearner(learner: UUID, day: LocalDate, operation: String) {
        // The check belongs to a request for cards that has been counted already.
        if (operation == PhraseCheck.OPERATION) return
        val phrases = operation == PhraseCards.OPERATION
        val used = db.sql("""select count(*) from ai_call where learner=:learner and day=:day and (operation=:phrases)=:own and operation<>:check
            and not (status='failed' and coalesce(cost_micros,0)=0)""")
            .param("learner", learner).param("day", day).param("phrases", PhraseCards.OPERATION).param("check", PhraseCheck.OPERATION).param("own", phrases).query(Long::class.javaObjectType).single()
        if (used >= if (phrases) settings.learnerDailyPhraseCalls else settings.learnerDailyCalls) throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "ai_learner_limit", tomorrow(day))
    }

    /** Phrase cards may take only their share of the day, whatever is left of the shared budget. */
    private fun checkShare(day: LocalDate, operation: String, reserve: Long) {
        if (operation !in PHRASES) return
        val used = db.sql("select coalesce(sum(coalesce(cost_micros,reserved_micros)),0) from ai_call where day=:day and operation in (:operations)")
            .param("day", day).param("operations", PHRASES).query(Long::class.javaObjectType).single()
        if (used + reserve > settings.phraseBudgetMicros) throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "ai_phrase_budget_exhausted", tomorrow(day))
    }

    companion object { /** What the share for phrase cards pays for. */ val PHRASES = listOf(PhraseCards.OPERATION, PhraseCheck.OPERATION) }

    /** Counts the refusal and alerts the administrator, so it must run outside the transaction that was refused. */
    private fun exhausted(day: LocalDate, operation: String): ApiError {
        tx.executeWithoutResult {
            db.sql("insert into ai_budget(day,refusals) values(:day,1) on conflict (day) do update set refusals=ai_budget.refusals+1").param("day", day).update()
            alert(day, operation)
        }
        return ApiError(HttpStatus.TOO_MANY_REQUESTS, "ai_daily_budget_exhausted", tomorrow(day))
    }

    /** Null if [finished] says that an equal request already has its result. */
    internal fun admit(learner: UUID, attempt: UUID?, key: String, operation: String, reserve: Long, finished: () -> Boolean = { false }): Call? {
        val day = LocalDate.now(ZoneOffset.UTC)
        var done = false
        try {
            tx.execute {
                // A deletion of the learner's attempts finishes first, and the attempt may be gone after it.
                db.lockPaidCalls(learner)
                if (attempt != null && !db.sql("select exists(select 1 from attempt where id=:id)").param("id", attempt).query(Boolean::class.javaObjectType).single())
                    throw ApiError(HttpStatus.NOT_FOUND, "not_found")
                // An equal request may be saving its result right now, also for a learner who has just signed in. This waits for it.
                db.sql("select id from ai_call where op_key=:key and status='running' for update").param("key", key).query(Long::class.javaObjectType).list()
                done = finished()
                if (done) return@execute null
                // The process may have stopped in the middle of a call. Such a call no longer blocks a retry, its reserve is kept.
                db.sql("update ai_call set status='unknown', error='abandoned' where op_key=:key and status='running' and created_at<now()-make_interval(secs=>:secs)")
                    .param("key", key).param("secs", abandonedAfter).update()
                db.sql("insert into ai_budget(day) values(:day) on conflict do nothing").param("day", day).update()
                val admitted = db.sql("update ai_budget set reserved_micros=reserved_micros+:reserve where day=:day and not paused and spent_micros+reserved_micros+:reserve<=:limit")
                    .param("reserve", reserve).param("day", day).param("limit", settings.dailyBudgetMicros).update()
                if (admitted == 0) return@execute null
                checkLearner(learner, day, operation)
                // The updated row of the budget is locked, so parallel admissions see each other's reserves.
                checkShare(day, operation, reserve)
                val id = db.sql("""insert into ai_call(attempt_id,learner,operation,day,op_key,status,reserved_micros,tariff,model)
                    values(:attempt,:learner,:operation,:day,:key,'running',:reserve,:tariff,:model) returning id""")
                    .param("attempt", attempt).param("learner", learner).param("operation", operation).param("day", day).param("key", key)
                    .param("reserve", reserve).param("tariff", tariff!!.id).param("model", ai.model).query(Long::class.javaObjectType).single()
                Call(id, learner, day, reserve)
            }?.let { return it }
        } catch (_: DuplicateKeyException) {
            throw inProgress()
        }
        if (done) return null
        throw exhausted(day, operation)
    }

    private fun settle(call: Call, started: Long, status: String, cost: Long?, usage: Usage?, error: String?, save: () -> Unit = {}) {
        tx.executeWithoutResult {
            db.lockPaidCalls(call.learner)
            db.sql("""update ai_call set status=:status, cost_micros=:cost, input_tokens=:input, output_tokens=:output, error=:error,
                duration_ms=:ms where id=:id""")
                .param("status", status).param("cost", cost).param("input", usage?.input).param("output", usage?.output)
                .param("error", error).param("ms", (System.nanoTime() - started) / 1_000_000).param("id", call.id).update()
            if (cost != null) {
                val spent = db.sql("""update ai_budget set reserved_micros=reserved_micros-:reserve,
                    spent_micros=spent_micros+:cost, paused=paused or :cost>:reserve where day=:day returning spent_micros""")
                    .param("reserve", call.reserve).param("cost", cost).param("day", call.day).query(Long::class.javaObjectType).single()
                if (cost > call.reserve) alert(call.day, "usage_above_reserve")
                else if (spent >= settings.dailyBudgetMicros) alert(call.day, "settlement")
            }
            save()
        }
        if (error != null) log.warn("AI call {} finished as {}: {}", call.id, status, error)
    }

    private fun alert(day: LocalDate, operation: String) {
        val (spent, reserved) = db.sql("select spent_micros, reserved_micros from ai_budget where day=:day").param("day", day)
            .query { rs, _ -> rs.getLong(1) to rs.getLong(2) }.single()
        fun usd(micros: Long) = "$" + "%.4f".format(java.util.Locale.ROOT, micros / 1_000_000.0)
        val reason = if (operation == "usage_above_reserve") "AI is paused: the provider reported a cost above the reserve." else "The daily AI budget is used up."
        db.sql("insert into admin_alert(kind,day,body) values(:kind,:day,:body) on conflict do nothing").param("day", day)
            .param("kind", if (operation == "usage_above_reserve") "ai_usage" else "ai_budget")
            .param("body", "$reason Limit ${usd(settings.dailyBudgetMicros)}, spent ${usd(spent)}, reserved ${usd(reserved)}. " +
                "Operation: $operation. Resets at ${day.plusDays(1)} 00:00 UTC.").update()
    }

    private val abandonedAfter = (settings.timeout.toSeconds() + 30).toDouble()
    private fun inProgress() = ApiError(HttpStatus.CONFLICT, "ai_in_progress", now().plusSeconds(10))
    private fun tomorrow(day: LocalDate) = day.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC)
    private fun now() = OffsetDateTime.now(ZoneOffset.UTC).withNano(0)
    private fun causes(error: Throwable) = generateSequence(error) { it.cause }.take(10)
}
