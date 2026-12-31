package org.ustami.android

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import java.util.Locale
import org.json.JSONObject

val JSONObject.exercises get() = objects(optJSONArray("exercises"))

/** The server compares answers by the same rules: case, punctuation and the spelling of umlauts do not matter. */
fun normalized(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
    .replace("ß", "ss").replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
    .map { if (it.isLetterOrDigit() || it == '-') it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")

fun accepts(exercise: JSONObject, text: String) = strings(exercise.getJSONArray("accept")).any { normalized(it) == normalized(text) }

/** Short practice: one question at a time, and every answer is explained at once. The first answer counts. */
class TrainingState(private val store: Store, val exercises: List<JSONObject>) {
    /** The answered question whose explanation is on the screen. */
    var explained by mutableStateOf<String?>(null); private set
    /** The text the server checks, or null while the answer is incomplete. */
    var response by mutableStateOf<String?>(null)
    val current get() = exercises.find { it.id == explained } ?: exercises.find { it.id !in store.texts }
    val done get() = exercises.count { it.id in store.texts }

    /** Returns whether the answer is right, or null if there is nothing to check. */
    fun check(): Boolean? {
        val exercise = current ?: return null
        val answer = response ?: return null
        store.answer(exercise.id, answer)
        explained = exercise.id
        return accepts(exercise, answer)
    }

    fun next() { explained = null; response = null }
}

@Composable
fun TrainingScreen(store: Store, state: TrainingState) {
    val total = state.exercises.size
    val progress by animateFloatAsState(state.done.toFloat() / total, label = "progress")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.answered, state.done, total), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.tabular)
        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().clearAndSetSemantics {}, drawStopIndicator = {})
    }
    val exercise = state.current ?: return Text(stringResource(R.string.all_answered), style = MaterialTheme.typography.titleMedium)
    val answered = store.texts[exercise.id]
    key(exercise.id) { ExerciseView(exercise, answered, state.response) { if (answered == null) state.response = it } }
    if (state.explained != null && answered != null) key(exercise.id) {
        val shown = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(shown, enter = fadeIn() + slideInVertically { it / 2 }) { AnswerExplanation(exercise, accepts(exercise, answered)) }
    }
}

/** One button that checks, goes on and finally shows the result, always in the same place. */
@Composable
fun TrainingAction(store: Store, state: TrainingState) {
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val wide = Modifier.fillMaxWidth()
    when {
        state.explained == null && state.current != null ->
            // The keyboard makes room for the explanation.
            StudyAction(stringResource(R.string.check), {
                focus.clearFocus()
                state.check()?.let { right -> haptics.performHapticFeedback(if (right) HapticFeedbackType.Confirm else HapticFeedbackType.Reject) }
            }, enabled = state.response != null && !store.busy, modifier = wide)
        state.done == state.exercises.size -> StudyAction(stringResource(R.string.see_result), { store.submit() }, enabled = !store.busy, modifier = wide)
        else -> StudyAction(stringResource(R.string.continue_label), { state.next() }, modifier = wide)
    }
}

/** What was right and why. The icon and the words tell it, not only the colour. */
@Composable
private fun AnswerExplanation(exercise: JSONObject, passed: Boolean) = ContentCard(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
    if (passed) StatusLabel(R.drawable.ic_fixed, stringResource(R.string.correct), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    else StatusLabel(R.drawable.ic_mistake, stringResource(R.string.not_quite), MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
    Text(exercise.getString("solution"), fontWeight = FontWeight.SemiBold)
    exercise.text("note")?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
    Text(exercise.getString("explanation"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ExerciseView(exercise: JSONObject, answered: String?, response: String?, respond: (String?) -> Unit) {
    val format = exercise.getString("format")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(listOfNotNull(exercise.getString("section"), exercise.text("level")).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(when (format) {
            "input" -> R.string.task_input
            "fix" -> R.string.task_fix
            "order" -> R.string.task_order
            else -> R.string.task_choice
        }), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    }
    // A wrong answer must not keep the colour of a right one next to its explanation.
    val failed = answered != null && !accepts(exercise, answered)
    exercise.text("context")?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    when (format) {
        "input" -> TypedAnswer(exercise, answered != null, respond)
        "fix" -> CorrectedAnswer(exercise, answered != null, respond)
        "order" -> OrderedAnswer(exercise, answered != null, failed, respond)
        else -> ChosenAnswer(exercise, answered, response, respond)
    }
}

@Composable
private fun ChosenAnswer(exercise: JSONObject, answered: String?, response: String?, respond: (String?) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    Text(exercise.getString("prompt"), style = MaterialTheme.typography.titleLarge)
    Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
        for (option in exercise.options) {
            val chosen = (answered ?: response) == option
            val right = answered != null && accepts(exercise, option)
            val wrong = answered != null && chosen && !right
            val accent = if (wrong) colors.error else colors.primary
            Surface(Modifier.fillMaxWidth().selectable(chosen, answered == null, Role.RadioButton) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); respond(option) },
                shape = MaterialTheme.shapes.small, color = if (right || chosen && !wrong) colors.primaryContainer else colors.surface,
                border = BorderStroke(if (chosen || right) 2.dp else 1.dp, if (chosen || right) accent else colors.outlineVariant)) {
                Row(Modifier.heightIn(min = 48.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    if (right || wrong) Icon(painterResource(if (right) R.drawable.ic_fixed else R.drawable.ic_mistake), null, Modifier.size(24.dp), accent)
                    else RadioButton(chosen, null, enabled = answered == null)
                    Text(option, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TypedAnswer(exercise: JSONObject, answered: Boolean, respond: (String?) -> Unit) {
    var text by remember { mutableStateOf("") }
    Text(exercise.getString("prompt"), style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(text, { text = it.take(500); respond(text.takeIf(String::isNotBlank)) }, Modifier.fillMaxWidth(), readOnly = answered, singleLine = true,
        label = { Text(stringResource(R.string.your_answer_label)) }, supportingText = exercise.text("hint")?.let { hint -> { Text(stringResource(R.string.base_form, hint)) } },
        // Keyboard suggestions would give the answer away.
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface))
}

private fun words(text: String) = text.split(' ').filter { it.isNotEmpty() }

@Composable
private fun CorrectedAnswer(exercise: JSONObject, answered: Boolean, respond: (String?) -> Unit) {
    val words = remember { words(exercise.getString("prompt")) }
    val solution = remember { words(exercise.getString("solution")) }
    var word by remember { mutableStateOf<Int?>(null) }
    var replacement by remember { mutableStateOf<String?>(null) }
    fun update() { replacement?.let { chosen -> if (word != null) respond(words.mapIndexed { index, text -> if (index == word) chosen else text }.joinToString(" ")) } }
    // After the answer the right word takes the place of the wrong one, whatever the learner chose.
    val mistake = if (answered) words.zip(solution).indexOfFirst { (shown, right) -> shown != right } else -1
    Parts {
        words.forEachIndexed { index, text ->
            PartButton(text, word == index || index == mistake, !answered, answered && index != mistake, correction = solution.getOrNull(index).takeIf { index == mistake }) { word = index; update() }
        }
    }
    Text(stringResource(R.string.replace_with), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    Parts {
        for (option in exercise.options) {
            val right = mistake >= 0 && normalized(option) == normalized(solution[mistake])
            PartButton(option, replacement == option || right, !answered, answered && !right) { replacement = option; update() }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun OrderedAnswer(exercise: JSONObject, answered: Boolean, failed: Boolean, respond: (String?) -> Unit) {
    val options = exercise.options
    // Positions, because two parts may have the same text.
    var placed by remember { mutableStateOf(emptyList<Int>()) }
    fun place(next: List<Int>) { placed = next; respond(next.takeIf { it.size == options.size }?.joinToString(" ") { options[it] }) }
    LookaheadScope {
        // The same part moves between the two rows, so it flies to its new place.
        val parts = remember { options.map { text -> movableContentOf<Modifier, Boolean, Boolean, () -> Unit> { modifier, chosen, enabled, choose -> PartButton(text, chosen, enabled, modifier = modifier, choose = choose) } } }
        val moving = Modifier.animateBounds(this)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Parts {
                Text(exercise.getString("prompt"), Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.titleLarge)
                for (index in placed) parts[index](moving, !failed, !answered) { place(placed - index) }
                val ending = exercise.text("ending").orEmpty()
                // An ellipsis already ends with a full stop.
                val rest = if (placed.size == options.size) ending else if (ending == ".") "…" else "…$ending"
                if (rest.isNotEmpty()) Text(rest, Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.titleLarge)
            }
            if (placed.size < options.size) {
                HorizontalDivider()
                Parts { for (index in options.indices - placed.toSet()) parts[index](moving, false, !answered) { place(placed + index) } }
            }
        }
    }
}

/** Words that wrap like a line of text. */
@Composable
private fun Parts(content: @Composable FlowRowScope.() -> Unit) = FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), content = content)

/** Only a word that can be tapped has a shadow. It sinks under the finger. [correction] is the right word for the place of a wrong one. */
@Composable
private fun PartButton(text: String, chosen: Boolean, enabled: Boolean, wrong: Boolean = false, modifier: Modifier = Modifier, correction: String? = null, choose: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val height by animateDpAsState(if (enabled && !pressed) 2.dp else 0.dp, label = "height")
    Surface(modifier.offset { IntOffset(0, if (enabled) (2.dp - height).roundToPx() else 0) }
        .selectable(chosen, touches, LocalIndication.current, enabled, Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); choose() },
        shape = MaterialTheme.shapes.small, shadowElevation = height,
        color = if (chosen && !wrong) colors.primaryContainer else colors.surface,
        border = BorderStroke(if (chosen) 2.dp else 1.dp, if (!chosen) colors.outlineVariant else if (wrong) colors.error else colors.primary)) {
        Row(Modifier.animateContentSize().defaultMinSize(48.dp, 48.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.titleMedium, color = if (correction == null) Color.Unspecified else colors.onSurfaceVariant,
                textDecoration = if (correction == null) null else TextDecoration.LineThrough)
            if (correction != null) Text(correction, style = MaterialTheme.typography.titleMedium)
        }
    }
}
