package org.ustami

import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper

class FsrsTests {
    /** The file is made by tools/fsrs-reference.py. */
    @Test
    fun `schedules histories like the reference implementation`() {
        val histories = ObjectMapper().readTree(javaClass.getResource("/fsrs-reference.json")!!.readText()).path("histories").values()
        assertEquals(60, histories.size)
        histories.forEachIndexed { number, history ->
            var memory = Memory()
            history.values().forEachIndexed { index, row ->
                val next = Fsrs.next(memory, row.get(0).asInt(), row.get(1).takeIf { !it.isNull }?.asLong())
                memory = next.memory
                val at = "history $number, answer $index"
                assertEquals(row.get(2).asString(), memory.state, at)
                assertEquals(row.get(3).takeIf { !it.isNull }?.asInt(), memory.step, at)
                assertEquals(row.get(4).asDouble(), memory.stability!!, 1e-6 * maxOf(1.0, memory.stability), at)
                assertEquals(row.get(5).asDouble(), memory.difficulty!!, 1e-6, at)
                assertEquals(row.get(6).takeIf { !it.isNull }?.asLong(), next.days, at)
                assertEquals(row.get(7).takeIf { !it.isNull }?.asDouble(), next.wait?.toSeconds()?.toDouble(), at)
            }
        }
    }

    @Test
    fun `the spread of an interval stays near it`() {
        assertEquals(listOf(1L..1L, 2L..2L, 2L..4L, 8L..12L, 93L..107L), listOf(1L, 2, 3, 10, 100).map(Fsrs::fuzzRange))
        val card = Fsrs.next(Memory("review", null, 100.0, 5.0), Fsrs.GOOD, 0).let { it.copy(memory = Memory("review", null, 100.0, 5.0)) }.memory
        val exact = Fsrs.next(card, Fsrs.GOOD, 100).days!!
        val spread = (0..500).map { Fsrs.next(card, Fsrs.GOOD, 100, Random(it)).days!! }
        assertTrue(spread.all { it in Fsrs.fuzzRange(exact) })
        assertTrue(spread.distinct().size > 5)
    }

    @Test
    fun `a study day ends at four in the morning where the learner is`() {
        val berlin = ZoneId.of("Europe/Berlin")
        fun at(text: String) = OffsetDateTime.parse(text)
        // 02:30 in Berlin still belongs to the evening before, 04:30 does not.
        val night = StudyDay(berlin, at("2026-01-11T01:30:00Z"))
        val morning = StudyDay(berlin, at("2026-01-11T03:30:00Z"))
        val evening = at("2026-01-10T21:00:00Z")
        assertEquals(listOf(0L, 1L), listOf(night, morning).map { it.since(evening) })
        assertEquals(at("2026-01-10T03:00:00Z").toInstant(), night.start().toInstant())
        assertEquals(at("2026-01-12T03:00:00Z").toInstant(), morning.start(1).toInstant())
        // The clocks change on 29 March, the day still begins at four.
        assertEquals(at("2026-03-29T02:00:00Z").toInstant(), StudyDay(berlin, at("2026-03-28T12:00:00Z")).start(1).toInstant())
        // 04:30 after the short night and 03:30 after the long one.
        assertEquals(at("2026-03-29T02:00:00Z").toInstant(), StudyDay(berlin, at("2026-03-29T02:30:00Z")).start().toInstant())
        assertEquals(1, StudyDay(berlin, at("2026-03-29T02:30:00Z")).since(at("2026-03-28T21:00:00Z")))
        assertEquals(at("2026-10-24T02:00:00Z").toInstant(), StudyDay(berlin, at("2026-10-25T02:30:00Z")).start().toInstant())
        assertEquals(at("2026-10-25T03:00:00Z").toInstant(), StudyDay(berlin, at("2026-10-25T03:30:00Z")).start().toInstant())
    }
}
