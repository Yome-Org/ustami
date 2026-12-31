package org.ustami

import java.time.Duration
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random

/** What the algorithm remembers about a card. A new card has neither stability nor difficulty. */
data class Memory(val state: String = "new", val step: Int? = null, val stability: Double? = null, val difficulty: Double? = null)

/** The next state and the pause before it: minutes for a learning step, whole study days for a review. */
data class Scheduled(val memory: Memory, val wait: Duration?, val days: Long?)

/**
 * FSRS-6 with the default parameters, the algorithm that Anki offers. Ported from py-fsrs 6.3.5
 * (MIT, Copyright (c) 2022 Open Spaced Repetition), and FsrsTests compares both on generated histories.
 *
 * The caller counts [elapsedDays], because a study day ends at night and not 24 hours after the last answer.
 */
object Fsrs {
    const val AGAIN = 1
    const val HARD = 2
    const val GOOD = 3
    const val EASY = 4
    private const val RETENTION = 0.9
    private const val MAX_DAYS = 36_500L
    private val learning = listOf(Duration.ofMinutes(1), Duration.ofMinutes(10))
    private val relearning = listOf(Duration.ofMinutes(10))
    private val w = doubleArrayOf(0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835,
        0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542)
    private val decay = -w[20]
    private val factor = 0.9.pow(1 / decay) - 1

    /** Without [fuzz] the interval is exact. With it, cards learnt together do not come back on the same day. */
    fun next(memory: Memory, rating: Int, elapsedDays: Long?, fuzz: Random? = null): Scheduled {
        require(rating in AGAIN..EASY)
        val before = memory.stability
        val hard = memory.difficulty
        val stability: Double
        val difficulty: Double
        if (before == null || hard == null) {
            stability = floor(w[rating - 1])
            difficulty = initialDifficulty(rating).coerceIn(1.0, 10.0)
        } else {
            stability = floor(if (elapsedDays != null && elapsedDays < 1) sameDay(before, rating) else later(before, hard, elapsedDays ?: 0, rating))
            difficulty = nextDifficulty(hard, rating)
        }
        fun step(state: String, index: Int, wait: Duration) = Scheduled(Memory(state, index, stability, difficulty), wait, null)
        fun review() = Scheduled(Memory("review", null, stability, difficulty), null, days(stability).let { if (fuzz == null) it else fuzzed(it, fuzz) })

        if (memory.state == "review") return if (rating == AGAIN) step("relearning", 0, relearning[0]) else review()
        val (state, steps) = if (memory.state == "relearning") "relearning" to relearning else "learning" to learning
        val at = memory.step ?: 0
        return when {
            rating == AGAIN -> step(state, 0, steps[0])
            rating == EASY || at >= steps.size -> review()
            rating == GOOD -> if (at + 1 == steps.size) review() else step(state, at + 1, steps[at + 1])
            at > 0 -> step(state, at, steps[at])
            steps.size == 1 -> step(state, 0, steps[0].multipliedBy(3).dividedBy(2))
            else -> step(state, 0, (steps[0] + steps[1]).dividedBy(2))
        }
    }

    private fun floor(stability: Double) = maxOf(stability, 0.001)
    private fun initialDifficulty(rating: Int) = w[4] - exp(w[5] * (rating - 1)) + 1

    private fun nextDifficulty(difficulty: Double, rating: Int): Double {
        val damped = difficulty + (10 - difficulty) * -(w[6] * (rating - 3)) / 9
        return (w[7] * initialDifficulty(EASY) + (1 - w[7]) * damped).coerceIn(1.0, 10.0)
    }

    private fun sameDay(stability: Double, rating: Int): Double {
        val change = exp(w[17] * (rating - 3 + w[18])) * stability.pow(-w[19])
        return stability * if (rating == AGAIN) change else maxOf(change, 1.0)
    }

    private fun later(stability: Double, difficulty: Double, elapsedDays: Long, rating: Int): Double {
        val recall = (1 + factor * elapsedDays / stability).pow(decay)
        if (rating == AGAIN) return minOf(
            w[11] * difficulty.pow(-w[12]) * ((stability + 1).pow(w[13]) - 1) * exp((1 - recall) * w[14]),
            stability / exp(w[17] * w[18]))
        val bonus = when (rating) { HARD -> w[15]; EASY -> w[16]; else -> 1.0 }
        return stability * (1 + exp(w[8]) * (11 - difficulty) * stability.pow(-w[9]) * (exp((1 - recall) * w[10]) - 1) * bonus)
    }

    private fun days(stability: Double): Long =
        Math.rint(stability / factor * (RETENTION.pow(1 / decay) - 1)).toLong().coerceIn(1, MAX_DAYS)

    /** The state of a card whose history is unknown, from its interval and its ease of the older Anki algorithm, as Anki estimates it. */
    fun estimate(days: Long, factor: Int): Memory {
        val stability = days.toDouble().coerceIn(0.1, MAX_DAYS.toDouble())
        val difficulty = when (factor) {
            // With FSRS Anki keeps the difficulty in the same place. An ease is never below 1300.
            in 100..1_100 -> 1 + (factor - 100) / 1_000.0 * 9
            else -> 11 - ((if (factor > 0) factor else 2_500) / 1_000.0 - 1) / (exp(w[8]) * stability.pow(-w[9]) * (exp((1 - RETENTION) * w[10]) - 1))
        }
        return Memory("review", null, stability, difficulty.coerceIn(1.0, 10.0))
    }

    /** The bounds that [fuzzed] may choose from. */
    fun fuzzRange(days: Long): LongRange {
        if (days < 3) return days..days
        val delta = 1 + 0.15 * (minOf(days.toDouble(), 7.0) - 2.5).coerceAtLeast(0.0) +
            0.1 * (minOf(days.toDouble(), 20.0) - 7).coerceAtLeast(0.0) + 0.05 * (days - 20.0).coerceAtLeast(0.0)
        val last = Math.rint(days + delta).toLong().coerceAtMost(MAX_DAYS)
        return Math.rint(days - delta).toLong().coerceIn(2, last)..last
    }

    private fun fuzzed(days: Long, random: Random) = fuzzRange(days).let { random.nextLong(it.first, it.last + 1) }
}
