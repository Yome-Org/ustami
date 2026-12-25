package org.ustami

import java.time.OffsetDateTime
import java.util.UUID

/** A mistake as written and its correction. For a skill that worked, the phrase that shows it. */
data class Example(val quote: String, val correction: String?)

/**
 * What an attempt changed for one skill: found is the first mistake, repeated is a later one, practised is a drill,
 * fixed is a letter that used the skill correctly after practice.
 */
data class Outcome(val kind: String, val skill: String, val count: Int, val examples: List<Example>)

/** Where the learner stands with a skill: open, practised or fixed. */
data class SkillJourney(val state: String, val since: OffsetDateTime)

/**
 * The learning history told from the saved attempts: which problems letters revealed, what was practised and what is fixed.
 * Nothing extra is stored, so a deleted attempt also disappears from here. It works the same for guests and profiles.
 */
class Timeline(val outcomes: Map<UUID, List<Outcome>>, val skills: Map<Pair<String, String>, SkillJourney>) {
    companion object {
        fun of(attempts: List<Attempt>): Timeline {
            val outcomes = mutableMapOf<UUID, List<Outcome>>()
            val skills = mutableMapOf<Pair<String, String>, SkillJourney>()
            val mistaken = mutableSetOf<Pair<String, String>>()
            for (attempt in attempts.filter { it.submittedAt != null }.sortedBy { it.submittedAt }) {
                val found = if (attempt.mode == "drill") listOfNotNull(attempt.skill?.let { Outcome("practised", it, 0, emptyList()) })
                    else letter(attempt) { (attempt.exam to it) in mistaken }
                for (outcome in found) {
                    val key = attempt.exam to outcome.skill
                    if (outcome.kind in setOf("found", "repeated")) mistaken += key
                    val before = skills[key]?.state
                    val state = when (outcome.kind) {
                        "fixed" -> "fixed"
                        // Extra practice does not undo a skill that already works.
                        "practised" -> if (before == "fixed") "fixed" else "practised"
                        else -> "open"
                    }
                    if (state != before) skills[key] = SkillJourney(state, attempt.submittedAt!!)
                }
                if (found.isNotEmpty()) outcomes[attempt.id] = found
            }
            return Timeline(outcomes, skills)
        }

        private fun letter(attempt: Attempt, known: (String) -> Boolean): List<Outcome> {
            val review = attempt.review ?: return emptyList()
            val focus = review.path("focus")
            val checked = focus.path("skill").asString("")
            val status = focus.path("status").asString("")
            val proof = listOfNotNull(focus.path("quote").asString("").ifBlank { null }?.let { Example(it, null) })
            val mistakes = review.path("errors").values().filter { it.path("skill").asString("").isNotEmpty() }.groupBy { it.path("skill").asString() }
            val outcomes = mistakes.filterKeys { it != checked || status != "correct" }.map { (skill, errors) ->
                Outcome(if (known(skill)) "repeated" else "found", skill, errors.size,
                    errors.map { Example(it.path("quote").asString(), it.path("correction").asString()) })
            }
            // The check of the practised skill decides about that skill, as in Attempts.skills.
            return when {
                status == "correct" -> listOf(Outcome("fixed", checked, 0, proof)) + outcomes
                status == "repeated" && checked !in mistakes -> listOf(Outcome("repeated", checked, 1, proof)) + outcomes
                else -> outcomes
            }
        }
    }
}
