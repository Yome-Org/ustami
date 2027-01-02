package org.ustami

import java.sql.ResultSet
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.*

/**
 * What the paid providers have used, what is left and what has failed, for the admin panel. All days are in UTC, as the
 * limits are. The numbers are our own records: other users of the same provider account are not in them.
 */
@RestController
class UsageController(private val db: JdbcClient, private val sessions: Sessions, private val gateway: AiGateway, private val ai: AiSettings,
                      private val speech: Speech, private val voice: SpeechSettings, private val alerts: Alerts) {
    /** The period is [from, to), by default the last 30 days with today. The limits always refer to today and this month. */
    @GetMapping("/internal/analytics/v1/usage")
    fun usage(@RequestHeader("Authorization", required = false) auth: String?,
              @RequestParam(required = false) from: String?, @RequestParam(required = false) to: String?): Map<String, Any?> {
        sessions.requireAnalytics(auth)
        val today = LocalDate.now(ZoneOffset.UTC)
        val end = date(to) ?: today.plusDays(1)
        val start = date(from) ?: end.minusDays(30)
        if (!start.isBefore(end) || ChronoUnit.DAYS.between(start, end) > MAX_DAYS) invalid("invalid_period")
        val month = today.withDayOfMonth(1)
        return mapOf("as_of" to OffsetDateTime.now(ZoneOffset.UTC).withNano(0).toString(), "from" to start.toString(), "to" to end.toString(),
            "ai" to mapOf("configured" to gateway.configured, "model" to gateway.model, "daily_limit_micros" to ai.dailyBudgetMicros,
                "phrase_limit_micros" to ai.phraseBudgetMicros, "today" to budget(today), "month" to budget(month),
                "phrases_today_micros" to db.sql("select coalesce(sum(coalesce(cost_micros,reserved_micros)),0) from ai_call where day=:day and operation in (:operations)")
                    .param("day", today).param("operations", AiGateway.PHRASES).query(Long::class.javaObjectType).single(),
                "operations" to operations(start, end), "errors" to errors(start, end)),
            "speech" to mapOf("configured" to speech.configured, "monthly_limit" to voice.monthlyCharacters,
                "month_characters" to (db.sql("select characters from speech_usage where month=:month").param("month", month)
                    .query(Long::class.javaObjectType).optional().orElse(0)),
                // Days before the first record were not counted, which is not the same as zero.
                "counted_since" to db.sql("select min(day) from speech_day").query { rs, _ -> rs.getString(1).orEmpty() }.single().ifEmpty { null }),
            "days" to days(start, end),
            "alerts" to mapOf("configured" to alerts.configured, "pending" to db.sql("select count(*) from admin_alert where sent_at is null")
                .query(Long::class.javaObjectType).single(), "recent" to db.sql("select kind, day, body, sent_at is not null as sent from admin_alert order by created_at desc limit 10")
                .query { rs, _ -> mapOf("kind" to rs.getString("kind"), "day" to rs.getString("day"), "body" to rs.getString("body"), "sent" to rs.getBoolean("sent")) }.list()))
    }

    private fun budget(since: LocalDate): Map<String, Any> = db.sql("""select coalesce(sum(spent_micros),0) as spent_micros, coalesce(sum(reserved_micros),0) as reserved_micros,
        coalesce(sum(refusals),0) as refusals, coalesce(bool_or(paused),false) as paused from ai_budget where day>=:since""").param("since", since)
        .query { rs, _ -> numbers(rs, "spent_micros", "reserved_micros", "refusals") + ("paused" to rs.getBoolean("paused")) }.single()

    private fun days(from: LocalDate, to: LocalDate) = period("""
        select to_char(d, 'YYYY-MM-DD') as day, coalesce(b.spent_micros,0) as ai_spent_micros, coalesce(b.reserved_micros,0) as ai_reserved_micros,
               coalesce(b.refusals,0) as ai_refusals, coalesce(c.calls,0) as ai_calls, coalesce(c.failures,0) as ai_failures,
               coalesce(s.characters,0) as speech_characters, coalesce(s.recordings,0) as speech_recordings,
               coalesce(s.failures,0) as speech_failures, coalesce(s.refusals,0) as speech_refusals
        from generate_series(cast(:from as date), cast(:to as date) - 1, interval '1 day') d
        left join ai_budget b on b.day=cast(d as date)
        left join (select day, count(*) filter (where status<>'running') as calls, count(*) filter (where status in ('failed','unknown')) as failures
                   from ai_call where day>=:from and day<:to group by day) c on c.day=cast(d as date)
        left join speech_day s on s.day=cast(d as date) order by d""", from, to) { rs ->
        mapOf<String, Any?>("day" to rs.getString("day")) + numbers(rs, "ai_spent_micros", "ai_reserved_micros", "ai_refusals", "ai_calls", "ai_failures",
            "speech_characters", "speech_recordings", "speech_failures", "speech_refusals")
    }

    /** A call is priced if the provider has reported its usage. A finished call without it is charged with its whole reserve, which is an estimate. */
    private fun operations(from: LocalDate, to: LocalDate) = period("""
        select operation, count(*) as calls, count(*) filter (where status='failed') as failures, count(*) filter (where status='unknown') as unknown,
               coalesce(sum(input_tokens),0) as input_tokens, coalesce(sum(output_tokens),0) as output_tokens, coalesce(sum(cost_micros),0) as cost_micros,
               count(cost_micros) filter (where input_tokens is not null) as priced_calls, coalesce(sum(cost_micros) filter (where input_tokens is null),0) as estimated_micros,
               coalesce(round(percentile_cont(0.95) within group (order by duration_ms) filter (where duration_ms is not null)),0) as p95_ms
        from ai_call where day>=:from and day<:to and status<>'running' group by operation order by cost_micros desc, operation""", from, to) { rs ->
        mapOf<String, Any?>("operation" to rs.getString("operation")) + numbers(rs, "calls", "failures", "unknown", "input_tokens", "output_tokens", "cost_micros", "priced_calls", "estimated_micros", "p95_ms")
    }

    private fun errors(from: LocalDate, to: LocalDate) = period("""
        select operation, error, count(*) as calls, max(day) as last_day from ai_call where day>=:from and day<:to and error is not null
        group by operation, error order by calls desc, error limit 10""", from, to) { rs ->
        mapOf("operation" to rs.getString("operation"), "error" to rs.getString("error"), "calls" to rs.getLong("calls"), "last_day" to rs.getString("last_day"))
    }

    private fun <T : Any> period(sql: String, from: LocalDate, to: LocalDate, row: (ResultSet) -> T): List<T> =
        db.sql(sql).param("from", from).param("to", to).query { rs, _ -> row(rs) }.list()
    private fun numbers(rs: ResultSet, vararg names: String): Map<String, Any> = names.associateWith { rs.getLong(it) }
    private fun date(value: String?): LocalDate? = value?.ifBlank { null }?.let { runCatching { LocalDate.parse(it) }.getOrElse { invalid("invalid_date") } }

    private companion object { const val MAX_DAYS = 366L }
}
