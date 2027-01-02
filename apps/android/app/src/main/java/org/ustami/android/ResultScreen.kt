package org.ustami.android

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlin.math.roundToInt
import org.json.JSONObject

private enum class Outcome { CORRECT, WRONG, UNANSWERED }
private val JSONObject.outcome get() = if (getBoolean("passed")) Outcome.CORRECT else if (text("selected") == null) Outcome.UNANSWERED else Outcome.WRONG
@get:DrawableRes private val Outcome.icon get() = when (this) {
    Outcome.CORRECT -> R.drawable.ic_fixed
    Outcome.WRONG -> R.drawable.ic_mistake
    Outcome.UNANSWERED -> R.drawable.ic_unanswered
}
private val Outcome.color @Composable get() = when (this) {
    Outcome.CORRECT -> MaterialTheme.colorScheme.primary
    Outcome.WRONG -> MaterialTheme.colorScheme.error
    Outcome.UNANSWERED -> MaterialTheme.colorScheme.tertiary
}

/** What a finished attempt leads to: the only main action of its result. */
sealed interface NextStep {
    /** The submitted letter has no feedback yet. */
    data object Feedback : NextStep
    /** The feedback is there, and its skill can be practised. */
    data object Practice : NextStep
    /** Practice after a letter is checked in a new one. */
    data class NewLetter(val parent: String) : NextStep
    /** The mock ended without a letter. */
    data object FirstLetter : NextStep
    /** Another exercise of the same section or skill. */
    data class Exercise(val skill: String?) : NextStep
    /** The learner's own mistakes again, while there are any. */
    data object Mistakes : NextStep
}

/** Null when the exam no longer offers the exercise. [modes] are the sections and their parts. */
fun nextStep(current: JSONObject, modes: List<String>): NextStep? {
    if (current.optJSONObject("writing") != null) return if (current.isNull("review")) NextStep.Feedback else NextStep.Practice
    current.text("parent")?.let { return NextStep.NewLetter(it) }
    return when (val mode = current.getString("mode")) {
        "mock" -> NextStep.FirstLetter
        "drill" -> if (current.text("practice") == "mistakes") NextStep.Mistakes else NextStep.Exercise(current.optJSONObject("skill")?.getString("id"))
        else -> NextStep.Exercise(null).takeIf { mode in modes }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
fun ResultScreen(store: Store, current: JSONObject, result: JSONObject) {
    val id = current.getString("id")
    val sections = objects(result.optJSONArray("sections"))
    var deleting by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { store.markViewed(id) }
    Text(stringResource(if (sections.isEmpty()) R.string.letter_submitted else R.string.result), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    if (result.optBoolean("overdue")) StatusLabel(R.drawable.ic_timer, stringResource(R.string.submitted_late), MaterialTheme.colorScheme.tertiary)
    val written = result.optJSONObject("written")
    if (written != null) WrittenScore(written, current.optJSONObject("writing") != null, current.optJSONObject("review")) else if (sections.isNotEmpty()) AnswerSummary(sections)
    objects(result.optJSONArray("level_changes")).takeIf { it.isNotEmpty() }?.let { LevelChanges(it) }
    val answers: @Composable () -> Unit = {
        if (sections.isNotEmpty()) Heading(stringResource(R.string.your_answers))
        for (section in sections) SectionReview(store, section)
    }
    // A mock goes on with its letter, so its long review comes last. Elsewhere the review leads to the next step.
    if (current.getString("mode") == "mock") { Next(store, current); answers() } else { answers(); Next(store, current) }
    HorizontalDivider()
    TextButton({ deleting = true }, enabled = !store.busy) {
        Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.delete_attempt), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (deleting) DeleteAttemptDialog({ deleting = false }) { deleting = false; store.delete(id) }
}

/** One main action. A letter also offers a new one without practice, as a secondary action. */
@Composable
private fun Next(store: Store, current: JSONObject) {
    val id = current.getString("id")
    val wide = Modifier.fillMaxWidth()
    var asking by remember(id) { mutableStateOf(false) }
    current.optJSONObject("writing")?.let { writing ->
        ContentCard {
            Disclosure(stringResource(R.string.your_letter)) {
                TaskText(writing)
                HorizontalDivider()
                SelectionContainer { Text(writing.getString("letter")) }
            }
        }
        current.optJSONObject("review")?.let { ReviewText(it) }
    }
    @Composable fun newLetter(parent: String?, primary: Boolean) = StudyAction(stringResource(if (parent == null) R.string.write_letter else R.string.write_new_letter),
        { store.start("schreiben", parent = parent) }, enabled = !store.busy, primary = primary, modifier = wide)
    @Composable fun exercise(skill: String?, primary: Boolean) = StudyAction(stringResource(R.string.new_exercise, current.getString("label")),
        { store.start(current.getString("mode"), skill = skill) }, enabled = !store.busy, primary = primary, modifier = wide)
    when (val next = nextStep(current, objects(store.exam?.optJSONArray("modes")).flatMap { listOf(it) + objects(it.optJSONArray("parts")) }.map { it.getString("id") })) {
        NextStep.Feedback -> {
            StudyAction(stringResource(R.string.get_feedback), { if (store.consent) store.review() else asking = true }, enabled = !store.busy, modifier = wide)
            if (store.reviewing) Text(stringResource(R.string.feedback_takes), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            newLetter(id, primary = false)
        }
        NextStep.Practice -> {
            StudyAction(current.optJSONObject("skill")?.let { stringResource(R.string.practise_skill, it.getString("label")) } ?: stringResource(R.string.short_practice),
                { store.start("drill", parent = id) }, enabled = !store.busy, modifier = wide)
            newLetter(id, primary = false)
        }
        is NextStep.NewLetter -> {
            newLetter(next.parent, primary = true)
            if (current.text("practice") != null) exercise(current.optJSONObject("skill")?.getString("id"), primary = false)
        }
        NextStep.FirstLetter -> newLetter(null, primary = true)
        is NextStep.Exercise -> exercise(next.skill, primary = true)
        // Everything may be corrected by now. Then practice goes on with new questions.
        NextStep.Mistakes -> if (store.mistakes > 0) StudyAction(stringResource(R.string.mistakes_again), { store.start("drill", practice = "mistakes") }, enabled = !store.busy, modifier = wide)
            else StudyAction(stringResource(R.string.start_mixed), { store.start("drill") }, enabled = !store.busy, modifier = wide)
        null -> Unit
    }
    if (asking) ConsentDialog(stringResource(R.string.send_letter_title), stringResource(R.string.send_letter_text),
        { asking = false }) { asking = false; store.allowAi(true); store.review() }
}

/** Skills that moved to another level with this round. */
@Composable
private fun LevelChanges(changes: List<JSONObject>) = ContentCard {
    for (change in changes) {
        val (label, from, to) = listOf("label", "from", "to").map(change::getString)
        val spoken = stringResource(R.string.level_changed_spoken, label, to, from)
        // The levels sort by their names.
        StatusLabel(if (to > from) R.drawable.ic_trend else R.drawable.ic_swap, "$label: $from\u00a0→\u00a0$to", if (to > from) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            Modifier.clearAndSetSemantics { contentDescription = spoken }, style = MaterialTheme.typography.titleMedium)
    }
    Text(stringResource(R.string.level_changed_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

/** The score of a section or a drill: how many answers are correct, and what the rest are. */
@Composable
private fun AnswerSummary(sections: List<JSONObject>) {
    val score = sections.sumOf { it.getInt("score") }
    val total = sections.sumOf { it.getInt("total") }
    val answers = sections.flatMap { objects(it.getJSONArray("answers")) }
    val outcomes = answers.groupingBy { it.outcome }.eachCount()
    val corrected = answers.count { it.optBoolean("repeated") && it.outcome == Outcome.CORRECT }
    val growth = remember { Animatable(0f) }
    LaunchedEffect(Unit) { growth.animateTo(1f, tween(700)) }
    ContentCard(Modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(R.string.correct_answers), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
        val whole = stringResource(R.string.score_of, score, total)
        // The score counts up to its value, and TalkBack reads only the value.
        Text(stringResource(R.string.score_of, (growth.value * score).roundToInt(), total), Modifier.clearAndSetSemantics { text = AnnotatedString(whole) },
            style = MaterialTheme.typography.displaySmall.tabular, fontWeight = FontWeight.Bold)
        if (total > 0) LinearProgressIndicator({ growth.value * score / total }, Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {}, drawStopIndicator = {})
        for ((outcome, text) in listOf(Outcome.WRONG to R.string.mistakes_count, Outcome.UNANSWERED to R.string.not_answered_count))
            outcomes[outcome]?.let { StatusLabel(outcome.icon, stringResource(text, it), outcome.color) }
        if (corrected > 0) StatusLabel(R.drawable.ic_fixed, stringResource(R.string.corrected_count, corrected), MaterialTheme.colorScheme.primary)
    }
}

/** Points of a part can be halves: 17.5 of 25. */
fun points(value: Double): String = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

/**
 * Points of the written exam by the telc scheme. Until the feedback estimates those of the letter, the pass mark is shown as what Schreiben still needs.
 * A mock can end without a letter: then nothing is left to add, and only the key-scored points decide.
 */
@Composable
internal fun WrittenScore(score: JSONObject, letter: Boolean, review: JSONObject?) = ContentCard {
    val estimate = review?.optJSONObject("score")
    fun of(name: String) = points(score.getDouble(name))
    Heading(stringResource(R.string.written_exam))
    for (subtest in objects(score.getJSONArray("subtests")))
        ScoreRow(subtest.getString("label"), stringResource(R.string.points_of, points(subtest.getDouble("points")), points(subtest.getDouble("max_points"))))
    ScoreRow("Schreiben", if (estimate != null) stringResource(R.string.about_points, points(estimate.getDouble("points")), points(estimate.getDouble("max_points")))
        else if (letter) stringResource(R.string.not_scored, of("writing_max_points")) else stringResource(R.string.not_submitted))
    HorizontalDivider()
    ScoreRow(stringResource(R.string.scored_by_key), stringResource(R.string.points_of, of("points"), of("max_points")), bold = true)
    if (estimate != null) {
        val total = score.getDouble("points") + estimate.getDouble("points")
        val pass = score.getDouble("pass_points")
        ScoreRow(stringResource(R.string.estimated_total), stringResource(R.string.points_of, points(total), points(score.getDouble("max_points") + estimate.getDouble("max_points"))), bold = true)
        Text(if (total >= pass) stringResource(R.string.total_passed, points(pass)) else stringResource(R.string.total_missed, points(pass), points(pass - total)))
    } else Text(passVerdict(score, letter))
    // Feedback from before the grades stays without points.
    Text(stringResource(if (estimate != null) R.string.telc_scheme_estimate else if (letter && review == null) R.string.telc_scheme_letter else R.string.telc_scheme), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

/** What the pass mark still needs from Schreiben. */
@Composable
fun passVerdict(score: JSONObject, letter: Boolean): String {
    fun of(name: String) = points(score.getDouble(name))
    val needed = score.getDouble("writing_needed")
    return when {
        needed <= 0 -> stringResource(R.string.pass_reached, of("pass_points"))
        !letter -> stringResource(R.string.pass_no_letter, of("pass_points"))
        needed > score.getDouble("writing_max_points") -> stringResource(R.string.pass_out_of_reach, of("pass_points"))
        else -> stringResource(R.string.pass_needs, of("pass_points"), of("writing_needed"), of("writing_max_points"))
    }
}

@Composable
private fun ScoreRow(label: String, value: String, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else null
    // The points move under the name when both do not fit.
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
        Text(label, Modifier.padding(end = 12.dp), fontWeight = weight)
        Text(value, fontWeight = weight, style = LocalTextStyle.current.tabular)
    }
}

/** One part of the exam. What went wrong is in sight, and correct answers open on demand. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionReview(store: Store, section: JSONObject) {
    var reading by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    val label = section.getString("label")
    val (correct, missed) = objects(section.getJSONArray("answers")).partition { it.outcome == Outcome.CORRECT }
    ContentCard {
        val score = "$label · ${section.getInt("score")}/${section.getInt("total")}"
        Text(if (section.isNull("points") || section.isNull("max_points")) score
            else "$score · ${stringResource(R.string.points_of, points(section.getDouble("points")), points(section.getDouble("max_points")))}",
            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium.tabular)
        // A mock has several texts, so TalkBack hears which part the button belongs to.
        if (section.text("passage") != null) SourceAction(R.string.read_text, R.drawable.ic_text, label) { reading = true }
        val recording = section.text("recording")
        if (recording != null) SourceAction(if (section.isNull("transcript")) R.string.recording else R.string.recording_and_transcript, R.drawable.ic_hoeren, label) { listening = true }
        missed.forEachIndexed { index, answer ->
            if (index > 0) HorizontalDivider()
            AnswerReview(answer)
        }
        if (correct.isNotEmpty()) {
            if (missed.isNotEmpty()) HorizontalDivider()
            Disclosure(stringResource(R.string.correct_answers_count, correct.size)) { for (answer in correct) AnswerReview(answer) }
        }
        if (listening && recording != null) RecordingReview(store, section, recording) { listening = false }
        if (reading) ModalBottomSheet({ reading = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                TextButton({ reading = false }) { Text(stringResource(R.string.close)) }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp, 8.dp, 20.dp, 24.dp), Arrangement.spacedBy(12.dp)) {
                ReadingMaterial(section)
                section.text("credit")?.let { LinkedText(it) }
            }
        }
    }
}

@Composable
private fun SourceAction(text: Int, @DrawableRes icon: Int, part: String, open: () -> Unit) {
    val name = stringResource(text)
    StudyAction(name, open, primary = false, icon = icon, modifier = Modifier.semantics { contentDescription = "$name, $part" })
}

@Composable
private fun AnswerReview(answer: JSONObject) = Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp)) {
    val outcome = answer.outcome
    Text(answer.getString("prompt"), style = MaterialTheme.typography.titleSmall)
    StatusLabel(outcome.icon, answer.text("selected")?.let { stringResource(R.string.your_answer, it) } ?: stringResource(R.string.not_answered), outcome.color)
    if (outcome != Outcome.CORRECT) Text(stringResource(R.string.correct_answer, answer.getString("correct")), fontWeight = FontWeight.Medium)
    else if (answer.optBoolean("repeated")) Text(stringResource(R.string.corrected_now), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    Text(answer.getString("explanation"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ReviewText(review: JSONObject) = BoxWithConstraints {
    val wide = maxWidth >= 800.dp && LocalDensity.current.fontScale < 1.6f
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Heading(stringResource(R.string.feedback))
        SelectionContainer { Text(review.getString("summary")) }
        review.optJSONObject("score")?.let { LetterScore(it) }
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) { Focus(review); Points(review) }
            Column(Modifier.weight(1f)) { Errors(review) }
        } else { Focus(review); Points(review); Errors(review) }
        Text(stringResource(R.string.feedback_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

/** The criteria of the exam with their grades and what each grade is based on. */
@Composable
private fun LetterScore(score: JSONObject) = ContentCard {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(R.string.estimated_points), color = secondary, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.points_of, points(score.getDouble("points")), points(score.getDouble("max_points"))), style = MaterialTheme.typography.headlineSmall.tabular, fontWeight = FontWeight.Bold)
    }
    for (criterion in objects(score.getJSONArray("criteria"))) Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp)) {
        ScoreRow(criterion.getString("label"), "${criterion.getString("grade")} · ${points(criterion.getDouble("points"))}/${points(criterion.getDouble("max_points"))}", bold = true)
        criterion.text("reason")?.let { Text(it) }
        criterion.text("quote")?.let { Text("“$it”", color = secondary, fontStyle = FontStyle.Italic) }
    }
    Text(stringResource(R.string.score_note), color = secondary, style = MaterialTheme.typography.bodySmall)
}

/** Whether the skill the last practice was about works in this letter. */
@Composable
private fun Focus(review: JSONObject) {
    val focus = review.optJSONObject("focus") ?: return
    val label = focus.getString("label")
    val (icon, text, color) = when (focus.getString("status")) {
        "correct" -> Triple(R.drawable.ic_fixed, R.string.focus_correct, MaterialTheme.colorScheme.primary)
        "repeated" -> Triple(R.drawable.ic_repeated, R.string.focus_repeated, MaterialTheme.colorScheme.error)
        else -> Triple(R.drawable.ic_question, R.string.focus_not_observed, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    ContentCard {
        StatusLabel(icon, stringResource(text, label), color, style = MaterialTheme.typography.titleSmall)
        focus.text("quote")?.let { Text("“$it”", fontStyle = FontStyle.Italic) }
        Text(focus.getString("comment"))
    }
}

@Composable
private fun Points(review: JSONObject) {
    val points = objects(review.optJSONArray("points"))
    if (points.isNotEmpty()) ContentCard {
        Text(stringResource(R.string.task_points), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        for (point in points) {
            val unconfirmed = point.optString("status") == "unconfirmed"
            val (icon, state, color) = when {
                point.getBoolean("covered") -> Triple(R.drawable.ic_fixed, R.string.point_covered, MaterialTheme.colorScheme.primary)
                unconfirmed -> Triple(R.drawable.ic_question, R.string.point_unconfirmed, MaterialTheme.colorScheme.tertiary)
                else -> Triple(R.drawable.ic_mistake, R.string.point_not_covered, MaterialTheme.colorScheme.error)
            }
            Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(icon), null, Modifier.size(22.dp), color)
                Column(Modifier.weight(1f)) {
                    Text(point.getString("point"))
                    Text(stringResource(if (unconfirmed) R.string.no_exact_quote else state), color = color, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Errors(review: JSONObject) {
    val errors = objects(review.optJSONArray("errors"))
    if (errors.isNotEmpty()) ContentCard {
        Text(stringResource(R.string.what_to_fix), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        errors.forEachIndexed { index, error ->
            if (index > 0) HorizontalDivider()
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    error.text("label")?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) }
                    val before = stringResource(R.string.before_correction, error.getString("quote"))
                    val after = stringResource(R.string.after_correction, error.getString("correction"))
                    // TalkBack does not read a line through the text.
                    Text(error.getString("quote"), Modifier.semantics { contentDescription = before }, MaterialTheme.colorScheme.error, textDecoration = TextDecoration.LineThrough)
                    Text(error.getString("correction"), Modifier.semantics { contentDescription = after }, MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(error.getString("explanation"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
