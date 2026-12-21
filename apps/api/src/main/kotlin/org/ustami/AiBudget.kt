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
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/** Цены в микродолларах за миллион токенов. Для входа берём цену записи в кеш, это верхняя граница. */
data class Tariff(val id: String, val input: Long, val output: Long)

@ConfigurationProperties("ustami.ai")
data class AiSettings(
    val dailyBudgetMicros: Long = 500_000,
    val learnerDailyCalls: Int = 20,
    val parallelCalls: Int = 8,
    val timeout: Duration = Duration.ofSeconds(75),
    /** Тариф другой модели. Без него платные вызовы выключены. */
    val tariff: Tariff? = null,
)

/**
 * Единственный путь к платной модели (ADR 0009). Резерв фиксируется до запроса, сам запрос идёт вне транзакции
 * и не держит соединение с базой.
 */
@Component
@EnableConfigurationProperties(AiSettings::class)
class AiGateway(private val db: JdbcClient, private val tx: TransactionTemplate, private val ai: OpenAi, private val settings: AiSettings) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val slots = Semaphore(settings.parallelCalls)
    private val tariff = settings.tariff ?: Tariff("gpt-6-luna-2026-12", 125_000, 500_000).takeIf { ai.model == "gpt-6-luna" }
    val configured: Boolean get() = ai.configured && tariff != null
    val model: String get() = ai.model

    fun requireConfigured() { if (!configured) throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "ai_unavailable") }

    /**
     * [accept] разбирает ответ и бросает исключение, если тот непригоден: расход при этом всё равно записывается.
     * [save] сохраняет результат в одной транзакции с итоговой стоимостью.
     */
    fun <T : Any> call(learner: UUID, attempt: UUID, key: String, request: AiRequest,
                       accept: (tools.jackson.databind.JsonNode) -> T, save: (T) -> Unit = {}): T {
        requireConfigured()
        if (!slots.tryAcquire()) throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "ai_busy", now().plusSeconds(15))
        try {
            val input = ai.input(request)
            val tokens = try { ai.count(input) } catch (error: Exception) {
                log.warn("AI input count failed: {}", error.javaClass.simpleName)
                throw ApiError(HttpStatus.BAD_GATEWAY, "ai_failed")
            }
            val reserve = cost(Usage(tokens, request.maxOutputTokens.toLong()))
            val call = admit(learner, attempt, key, request.operation, reserve)
            val started = System.nanoTime()
            val reply = try { ai.send(input, request.maxOutputTokens) } catch (error: Exception) {
                val free = error is AiRejected || causes(error).any { it is java.net.ConnectException || it is java.net.http.HttpConnectTimeoutException }
                // Исход неизвестен: запрос мог быть выполнен, поэтому резерв остаётся до конца суток.
                val code = if (error is AiRejected || error is AiUncertain) error.message else error.javaClass.simpleName
                settle(call, started, if (free) "failed" else "unknown", if (free) 0 else null, null, code)
                throw ApiError(HttpStatus.BAD_GATEWAY, "ai_failed")
            }
            val spent = reply.usage?.let(::cost)
            if (spent != null && spent > reserve) {
                settle(call, started, "failed", spent, reply.usage, "usage_above_reserve")
                throw ApiError(HttpStatus.BAD_GATEWAY, "ai_failed")
            }
            val result = reply.json?.let { runCatching { accept(it) }.getOrNull() }
            if (result == null) {
                settle(call, started, if (spent == null) "unknown" else "failed", spent, reply.usage, reply.error ?: "invalid_result")
                throw ApiError(HttpStatus.BAD_GATEWAY, "ai_failed")
            }
            settle(call, started, "done", spent ?: reserve, reply.usage, null) { save(result) }
            return result
        } finally { slots.release() }
    }

    fun cost(usage: Usage): Long {
        val price = checkNotNull(tariff)
        return Math.ceilDiv(usage.input * price.input + usage.output * price.output, 1_000_000L)
    }

    private data class Call(val id: Long, val day: LocalDate, val reserve: Long)

    private fun admit(learner: UUID, attempt: UUID, key: String, operation: String, reserve: Long): Call {
        val day = LocalDate.now(ZoneOffset.UTC)
        val tomorrow = day.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC)
        try {
            return tx.execute {
                // Процесс мог остановиться посреди вызова. Такой вызов больше не мешает повтору, его резерв сохраняется.
                db.sql("update ai_call set status='unknown', error='abandoned' where op_key=:key and status='running' and created_at<now()-make_interval(secs=>:secs)")
                    .param("key", key).param("secs", (settings.timeout.toSeconds() + 30).toDouble()).update()
                db.sql("insert into ai_budget(day) values(:day) on conflict do nothing").param("day", day).update()
                val admitted = db.sql("update ai_budget set reserved_micros=reserved_micros+:reserve where day=:day and not paused and spent_micros+reserved_micros+:reserve<=:limit")
                    .param("reserve", reserve).param("day", day).param("limit", settings.dailyBudgetMicros).update()
                if (admitted == 0) throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "ai_daily_budget_exhausted", tomorrow)
                val used = db.sql("select count(*) from ai_call where learner=:learner and day=:day and not (status='failed' and coalesce(cost_micros,0)=0)")
                    .param("learner", learner).param("day", day).query(Long::class.javaObjectType).single()
                if (used >= settings.learnerDailyCalls) throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "ai_learner_limit", tomorrow)
                val id = db.sql("""insert into ai_call(attempt_id,learner,operation,day,op_key,status,reserved_micros,tariff,model)
                    values(:attempt,:learner,:operation,:day,:key,'running',:reserve,:tariff,:model) returning id""")
                    .param("attempt", attempt).param("learner", learner).param("operation", operation).param("day", day).param("key", key)
                    .param("reserve", reserve).param("tariff", tariff!!.id).param("model", ai.model).query(Long::class.javaObjectType).single()
                Call(id, day, reserve)
            }
        } catch (_: DuplicateKeyException) {
            throw ApiError(HttpStatus.CONFLICT, "ai_in_progress", now().plusSeconds(10))
        } catch (refused: ApiError) {
            if (refused.code == "ai_daily_budget_exhausted") tx.executeWithoutResult {
                db.sql("update ai_budget set refusals=refusals+1 where day=:day").param("day", day).update()
                    .also { if (it == 0) db.sql("insert into ai_budget(day,refusals) values(:day,1) on conflict (day) do update set refusals=ai_budget.refusals+1").param("day", day).update() }
                alert(day, operation)
            }
            throw refused
        }
    }

    private fun settle(call: Call, started: Long, status: String, cost: Long?, usage: Usage?, error: String?, save: () -> Unit = {}) {
        tx.executeWithoutResult {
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
        val reason = if (operation == "usage_above_reserve") "AI приостановлен: провайдер сообщил расход выше резерва." else "Дневной бюджет AI исчерпан."
        db.sql("insert into admin_alert(kind,day,body) values('ai_budget',:day,:body) on conflict do nothing").param("day", day)
            .param("body", "$reason Лимит ${usd(settings.dailyBudgetMicros)}, списано ${usd(spent)}, в резерве ${usd(reserved)}. " +
                "Операция: $operation. Сброс: ${day.plusDays(1)} 00:00 UTC.").update()
    }

    private fun now() = OffsetDateTime.now(ZoneOffset.UTC).withNano(0)
    private fun causes(error: Throwable) = generateSequence(error) { it.cause }.take(10)
}
