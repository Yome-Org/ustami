package org.ustami

import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.*
import tools.jackson.databind.ObjectMapper

data class MetricQuery(val metric: String, val from: String? = null, val to: String? = null)

@RestController
@RequestMapping("/internal/analytics/v1")
class AnalyticsController(private val db: JdbcClient, json: ObjectMapper, private val sessions: Sessions,
                          @Value("\${USTAMI_METRICS:../../analytics/metrics.json}") metrics: String) {
    private val catalog = json.readTree(File(metrics))
    private val metricIds = setOf("first_mock_starts", "learning_cycle_completion_7d")

    @GetMapping("/summary")
    fun stats(@RequestHeader("Authorization", required = false) auth: String?,
              @RequestParam(required = false) from: String?, @RequestParam(required = false) to: String?): Map<String, Long> {
        sessions.requireAnalytics(auth)
        val start = boundary(from, "1970-01-01")
        val end = boundary(to, "9999-12-31")
        if (!start.isBefore(end)) invalid("invalid_period")
        val funnel = db.sql("""
            with first_mocks as (
                select distinct on (learner) started_at, submitted_at, viewed_at, practiced_at, retested_at
                from attempt where mode='mock' order by learner, started_at, id
            )
            select count(*) as started, count(submitted_at) as submitted, count(viewed_at) as viewed,
                   count(practiced_at) as practiced, count(retested_at) as retested,
                   count(*) filter (where started_at + interval '168 hours' <= now()) as eligible_7d,
                   count(*) filter (where started_at + interval '168 hours' <= now()
                       and viewed_at <= practiced_at and practiced_at <= retested_at
                       and retested_at <= started_at + interval '168 hours') as completed_7d,
                   (select count(*) from attempt where mode<>'mock' and submitted_at is not null
                       and started_at >= :start and started_at < :end) as sections
            from first_mocks where started_at >= :start and started_at < :end
        """).param("start", start).param("end", end).query { rs, _ ->
            listOf("started", "submitted", "viewed", "practiced", "retested", "eligible_7d", "completed_7d", "sections").associateWith(rs::getLong)
        }.single()
        val operations = db.sql("""
            select count(*) filter (where operation='writing_feedback' and status<>'running') as feedback_calls,
                   count(*) filter (where operation='writing_feedback' and status in ('failed','unknown')) as feedback_failures,
                   coalesce(round(percentile_cont(0.95) within group (order by duration_ms)
                       filter (where operation='writing_feedback' and duration_ms is not null)), 0) as feedback_p95_ms,
                   count(*) filter (where operation='writing_ocr' and status<>'running') as ocr_calls,
                   count(*) filter (where operation='writing_ocr' and status in ('failed','unknown')) as ocr_failures,
                   count(*) filter (where operation='phrase_cards' and status<>'running') as phrase_calls,
                   count(*) filter (where operation='phrase_cards' and status in ('failed','unknown')) as phrase_failures,
                   count(*) filter (where status='unknown') as ai_unknown_calls
            from ai_call where created_at >= :start and created_at < :end
        """).param("start", start).param("end", end).query { rs, _ ->
            listOf("feedback_calls", "feedback_failures", "feedback_p95_ms", "ocr_calls", "ocr_failures", "phrase_calls", "phrase_failures", "ai_unknown_calls").associateWith(rs::getLong)
        }.single()
        val budget = db.sql("""
            select coalesce(sum(spent_micros),0) as ai_spent_micros, coalesce(sum(reserved_micros),0) as ai_reserved_micros,
                   coalesce(sum(refusals),0) as ai_budget_refusals,
                   (select count(*) from admin_alert where sent_at is null and day >= :start and day < :end) as alerts_pending
            from ai_budget where day >= :start and day < :end
        """).param("start", start.toLocalDate()).param("end", end.toLocalDate()).query { rs, _ ->
            listOf("ai_spent_micros", "ai_reserved_micros", "ai_budget_refusals", "alerts_pending").associateWith(rs::getLong)
        }.single()
        return funnel + operations + budget
    }

    @GetMapping("/catalog")
    fun metrics(@RequestHeader("Authorization", required = false) auth: String?): Map<String, Any> {
        sessions.requireAnalytics(auth)
        return mapOf("schema_version" to catalog.path("schema_version").asInt(), "metrics" to definitions(), "available_filters" to listOf("from", "to"))
    }

    @PostMapping("/query")
    fun query(@RequestHeader("Authorization", required = false) auth: String?, @RequestBody query: MetricQuery): Map<String, Any?> {
        sessions.requireAnalytics(auth)
        val definition = definitions().find { it.path("id").asString() == query.metric } ?: invalid("unknown_metric")
        val summary = stats(auth, query.from, query.to)
        val denominator = if (query.metric == "learning_cycle_completion_7d") summary.getValue("eligible_7d") else null
        val numerator = if (denominator == null) summary.getValue("started") else summary.getValue("completed_7d")
        return mapOf("metric" to query.metric, "version" to definition.path("version").asInt(), "from" to query.from,
            "to" to query.to, "timezone" to "UTC", "as_of" to OffsetDateTime.now(ZoneOffset.UTC).toString(),
            "numerator" to numerator, "denominator" to denominator,
            "value" to when (denominator) { null -> numerator; 0L -> null; else -> numerator.toDouble() / denominator })
    }

    private fun definitions() = catalog.path("metrics").values().filter { it.path("id").asString() in metricIds }

    private fun boundary(value: String?, fallback: String): OffsetDateTime =
        runCatching { LocalDate.parse(value ?: fallback).atStartOfDay().atOffset(ZoneOffset.UTC) }.getOrElse { invalid("invalid_date") }
}
