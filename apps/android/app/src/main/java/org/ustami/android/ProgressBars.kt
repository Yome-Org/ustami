package org.ustami.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** The bars of the exam on the screen. Null on a server that has none. */
val Store.progress: JSONObject? get() = objects(history.optJSONArray("progress")).find { it.getString("exam") == exam?.getString("id") }

/**
 * A bar with a [share] from 0 to 1, null when it is not measured. Stripes mark a first estimate and a dashed outline what is not measured yet,
 * so the colour is not the only sign. [mark] is a line across the bar, such as the pass mark.
 */
@Composable
fun StudyBar(share: Double?, modifier: Modifier = Modifier, estimate: Boolean = false, mark: Double? = null, height: Dp = 8.dp) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.fillMaxWidth().height(height)) {
        val round = CornerRadius(size.height / 2)
        if (share == null) {
            val line = 1.dp.toPx()
            drawRoundRect(colors.outline, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), round,
                Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            return@Canvas
        }
        drawRoundRect(colors.surfaceVariant, cornerRadius = round)
        // A little of zero stays visible, otherwise it would look like a bar that did not load.
        val filled = Size((size.width * share.coerceAtMost(1.0).toFloat()).coerceAtLeast(size.height / 2), size.height)
        drawRoundRect(colors.primary.copy(alpha = if (estimate) 0.35f else 1f), size = filled, cornerRadius = round)
        if (estimate) clipPath(Path().apply { addRoundRect(RoundRect(0f, 0f, filled.width, filled.height, round)) }) {
            var x = -size.height
            while (x < filled.width + size.height) {
                drawLine(colors.primary.copy(alpha = 0.55f), Offset(x, size.height), Offset(x + size.height / 2, 0f), 3.dp.toPx())
                x += 8.dp.toPx()
            }
        }
        mark?.let {
            val over = 4.dp.toPx()
            drawLine(colors.onSurface, Offset(size.width * it.toFloat(), -over), Offset(size.width * it.toFloat(), size.height + over), 3.dp.toPx())
        }
    }
}

/** A name with its bar. The percentage moves under the name when both do not fit side by side. A [part] stands under its section and is smaller. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BarRow(title: String, percent: Int?, estimate: Boolean, modifier: Modifier = Modifier, detail: String? = null, part: Boolean = false) {
    val type = MaterialTheme.typography
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (part) 32.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp).semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.Center) {
            Text(title, Modifier.padding(end = 12.dp), style = if (part) type.bodyMedium else type.titleMedium)
            if (percent == null) Text(stringResource(R.string.not_measured), color = secondary, style = type.bodySmall)
            else {
                val spoken = stringResource(R.string.first_estimate_spoken, percent)
                Text("$percent%", if (estimate) Modifier.semantics { contentDescription = spoken } else Modifier, style = (if (part) type.bodyMedium else type.bodyLarge).tabular)
            }
        }
        StudyBar(percent?.let { it / 100.0 }, estimate = estimate)
        detail?.let { Text(it, color = secondary, style = type.bodySmall) }
    }
}

private val JSONObject.percent: Int? get() = if (isNull("percent")) null else getInt("percent")
private val JSONObject.estimate: Boolean get() = optBoolean("estimate")
private val JSONObject.parts: List<JSONObject> get() = objects(optJSONArray("parts"))

/** How close the learner is to the written exam with a reserve, or how much is still without a result. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadinessCard(progress: JSONObject, ready: JSONObject) = ContentCard(Modifier.semantics(mergeDescendants = true) {}) {
    val type = MaterialTheme.typography
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val percent = ready.percent
    if (percent != null) {
        val (pass, full) = listOf("pass_points", "full_points").map(ready::getInt)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.Center) {
            Text(stringResource(R.string.ready_title), Modifier.align(Alignment.CenterVertically).padding(end = 12.dp).semantics { heading() }, style = type.titleMedium)
            Text("$percent%", style = type.headlineMedium.tabular, fontWeight = FontWeight.Bold)
        }
        // The exact share, because the rounded one can end before a pass mark that is already reached.
        StudyBar(if (percent < 100) minOf(0.95, ready.getInt("points").toDouble() / full) else 1.0, Modifier.padding(vertical = 4.dp), ready.estimate, pass.toDouble() / full, 12.dp)
        ready.text("missing")?.let {
            Text(stringResource(when (it) {
                "letter" -> R.string.ready_letter
                "feedback" -> R.string.ready_feedback
                "failed" -> R.string.ready_failed
                "late" -> R.string.ready_late
                "old" -> R.string.ready_old
                else -> R.string.ready_mock
            }))
        }
        Text(stringResource(R.string.ready_text, ready.getInt("points"), ready.getInt("key_points"), ready.getInt("writing_points"), pass, full), color = secondary, style = type.bodySmall)
    } else {
        Text(stringResource(R.string.parts_measured, ready.getInt("measured"), ready.getInt("parts")), style = type.headlineSmall.tabular, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.ready_measuring), color = secondary, style = type.bodyMedium)
    }
    EstimateNote(progress)
}

/** Explains the stripes while any bar below has them. */
@Composable
private fun EstimateNote(progress: JSONObject) {
    val parts = (objects(progress.getJSONArray("sections")) + listOfNotNull(progress.optJSONObject("writing"))).flatMap { it.parts }
    if ((parts + objects(progress.getJSONArray("skills"))).any { it.estimate }) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        StudyBar(1.0, Modifier.width(36.dp), estimate = true)
        Text(stringResource(R.string.first_estimate), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

/** The estimated points without the letter, for an exam without readiness and for a server from before it. */
@Composable
fun PointsCard(progress: JSONObject) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val type = MaterialTheme.typography
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val parts = objects(progress.getJSONArray("sections")).flatMap { it.parts }
    val score = progress.optJSONObject("points")
    Text(stringResource(R.string.written_exam), Modifier.semantics { heading() }, secondary, style = type.titleSmall)
    ContentCard(Modifier.semantics(mergeDescendants = true) {}) {
        if (score != null) {
            fun of(name: String) = score.getDouble(name)
            Text(stringResource(R.string.points_of, points(of("points")), points(of("max_points"))), style = type.headlineSmall.tabular, fontWeight = FontWeight.Bold)
            // The bar covers the whole written exam, so its end is out of reach without the letter.
            val whole = of("max_points") + of("writing_max_points")
            StudyBar(of("points") / whole, Modifier.padding(vertical = 4.dp), score.estimate, of("pass_points") / whole, 12.dp)
            Text(passVerdict(score, letter = true))
            Text(stringResource(R.string.points_note), color = secondary, style = type.bodySmall)
        } else {
            Text(stringResource(R.string.parts_measured, parts.count { it.percent != null }, parts.size), style = type.headlineSmall.tabular, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.parts_measured_text), color = secondary, style = type.bodyMedium)
        }
        EstimateNote(progress)
    }
}

/** The bars of every section with its parts, and then of the skills. A tap opens what a bar is made of. */
@Composable
fun Bars(progress: JSONObject, level: String, known: List<JSONObject>, enabled: Boolean, openResults: (JSONObject) -> Unit, openSkill: (JSONObject) -> Unit) {
    fun Modifier.opens(action: () -> Unit) = clickable(enabled, role = Role.Button, onClick = action)
    for (section in objects(progress.getJSONArray("sections"))) StudyCard {
        BarRow(section.getString("label"), section.percent, section.estimate, Modifier.opens { openResults(section) })
        for (part in section.parts) BarRow(part.getString("label"), part.percent, part.estimate, Modifier.opens { openResults(part) }, part = true)
    }
    // The criteria of the letter stand in place of parts. Practice of any of them starts a new letter.
    progress.optJSONObject("writing")?.let { writing ->
        StudyCard {
            BarRow(writing.getString("label"), writing.percent, writing.estimate, Modifier.opens { openResults(writing) },
                detail = if (writing.percent != null) stringResource(R.string.letters_estimated) else null)
            for (part in writing.parts) BarRow(part.getString("label"), part.percent, part.estimate,
                Modifier.opens { openResults(JSONObject(part.toString()).put("practice", writing.getString("id"))) }, part = true)
        }
    }
    val skills = objects(progress.getJSONArray("skills"))
    if (skills.isNotEmpty()) StudyGroup(stringResource(R.string.skills_on_the_way, level)) {
        for (skill in skills) {
            val state = known.find { it.getString("id") == skill.getString("id") }
            // The level, and what the letters say about the skill. Before the first one the level can be the learner's own choice.
            val more = state?.let { skillProgress(it) } ?: if (skill.estimate) stringResource(R.string.own_estimate) else null
            val detail = skill.text("level")?.let { listOfNotNull(stringResource(R.string.level_of, it), more).joinToString(" · ") }
            BarRow(skill.getString("label"), skill.percent, skill.estimate, Modifier.opens {
                openSkill(state ?: JSONObject().put("id", skill.getString("id")).put("exam", progress.getString("exam")).put("label", skill.getString("label")).put("errors", 0))
            }, detail)
        }
    }
}

/** The results behind the bar of a section or of one part, and practice of exactly that. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultsSheet(store: Store, exam: String, bar: JSONObject, dismiss: () -> Unit) = ModalBottomSheet(dismiss) {
    val mode = bar.text("practice") ?: bar.getString("id")
    SheetContent(bar.getString("label"), stringResource(if (mode == "schreiben") R.string.letters_note else R.string.bar_note)) {
        Button({ dismiss(); store.start(mode, exam = exam) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.practise)) }
        for (part in if (bar.has("parts")) bar.parts else listOf(bar)) StudyGroup(part.getString("label").takeIf { bar.has("parts") }) {
            val results = objects(part.getJSONArray("results"))
            if (results.isEmpty()) StudyRow(stringResource(R.string.not_measured))
            for (result in results) StudyRow(local(result.getString("submitted_at")).orEmpty(), detail = if (result.getBoolean("mock")) stringResource(R.string.mock_counts_twice) else null,
                trailing = "${result.getInt("score")}/${result.getInt("total")}")
        }
    }
}

/** How far the skill is on its level, for the sheet of the skill. */
@Composable
fun SkillLevelBar(bar: JSONObject) {
    val level = bar.text("level") ?: return
    val answers = bar.getInt("answers")
    StudyCard {
        BarRow(stringResource(R.string.level_of, level), bar.percent, bar.estimate,
            detail = if (answers > 0) stringResource(R.string.right_on_level, bar.getInt("right"), answers) else null)
    }
}
