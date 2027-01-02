package org.ustami.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.json.JSONObject

enum class AnswerStyle { SEGMENTS, MATCHING, LIST }

val JSONObject.items get() = objects(optJSONArray("items"))
val JSONObject.options get() = strings(getJSONArray("options"))
val JSONObject.id: String get() = getString("id")

/** Matching questions share a list of long choices. Short choices fit in one row. */
fun answerStyle(item: JSONObject, items: List<JSONObject>, largeText: Boolean): AnswerStyle {
    val options = item.options
    val fits = if (options.size <= 2) 16 else 12
    if (!largeText && options.size <= 3 && options.all { it.length <= fits }) return AnswerStyle.SEGMENTS
    val shared = items.size > 1 && items.all { it.options == options }
    return if (shared && options.size >= 4) AnswerStyle.MATCHING else AnswerStyle.LIST
}

/** The instruction without the credit. The server still appends the credit for clients released before the field. */
val JSONObject.task: String? get() {
    val instruction = text("instruction") ?: return null
    val credit = text("credit") ?: return instruction
    return instruction.removeSuffix(credit).trim().ifEmpty { null }
}

/** The questions of a part. [choose] opens the shared list of a matching question. */
@Composable
fun PartAnswers(store: Store, part: JSONObject, columns: Int = 1, choose: (JSONObject) -> Unit) {
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val items = part.items
    for (row in items.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        for (item in row) Box(Modifier.weight(1f)) { Question(store, item, answerStyle(item, items, largeText), choose) }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
internal fun Question(store: Store, item: JSONObject, style: AnswerStyle, choose: (JSONObject) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val selected = store.answers[item.id]
    val options = item.options
    val prompt = item.getString("prompt")
    fun answer(index: Int) { if (index != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); store.answer(item.id, index) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(prompt, style = MaterialTheme.typography.titleMedium)
        when (style) {
            AnswerStyle.SEGMENTS -> SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = prompt }) {
                options.forEachIndexed { index, option ->
                    // The filled segment is a strong enough sign, and a check mark would take the width of the word.
                    SegmentedButton(selected == index, { answer(index) }, SegmentedButtonDefaults.itemShape(index, options.size), Modifier.heightIn(min = 48.dp),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = MaterialTheme.colorScheme.primary, activeContentColor = MaterialTheme.colorScheme.onPrimary,
                            inactiveContainerColor = MaterialTheme.colorScheme.surface),
                        icon = {}) { Text(option, textAlign = TextAlign.Center) }
                }
            }
            AnswerStyle.MATCHING -> ChoiceField(selected?.let(options::getOrNull), prompt) { choose(item) }
            AnswerStyle.LIST -> Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { index, option -> ChoiceRow(selected == index, { answer(index) }) { Text(option, Modifier.weight(1f)) } }
            }
        }
    }
}

/** The chosen answer of a matching question. A tap opens the list. */
@Composable
private fun ChoiceField(value: String?, prompt: String, open: () -> Unit) {
    val state = value ?: stringResource(R.string.not_chosen)
    val accent = MaterialTheme.colorScheme.primary
    Surface(open, Modifier.fillMaxWidth().semantics { contentDescription = prompt; stateDescription = state }, shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(if (value == null) 1.dp else 2.dp, if (value == null) MaterialTheme.colorScheme.outline else accent)) {
        Row(Modifier.heightIn(min = 48.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(value ?: stringResource(R.string.choose), Modifier.weight(1f), if (value == null) accent else MaterialTheme.colorScheme.onSurface)
            Icon(painterResource(R.drawable.ic_choose), null, Modifier.size(20.dp), accent)
        }
    }
}

@Composable
private fun ChoiceRow(selected: Boolean, choose: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = choose), shape = MaterialTheme.shapes.small,
        color = if (selected) colors.primaryContainer else colors.surface, contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant)) {
        Row(Modifier.heightIn(min = 48.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            RadioButton(selected, null)
            content()
        }
    }
}

/** The long choices of a matching question at full width. A choice closes the list. */
@Composable
fun MatchingChoices(store: Store, part: JSONObject, item: JSONObject, close: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val selected = store.answers[item.id]
    val taken = part.items.filter { it.id != item.id }.mapNotNull { store.answers[it.id] }.toSet()
    val print = part.readingPrint
    fun answer(index: Int?) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); store.answer(item.id, index); close() }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Text(item.getString("prompt"), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
        Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            item.options.forEachIndexed { index, option ->
                ChoiceRow(selected == index, { answer(index) }) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        when {
                            print == ReadingPrint.HEADLINES -> PrintedHeadline(option, index)
                            print == ReadingPrint.CLASSIFIEDS && option == NO_AD -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("x", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                Text(option)
                            }
                            else -> Text(option)
                        }
                        // Several situations can have no ad.
                        if (index in taken && option != NO_AD) Text(stringResource(R.string.already_chosen), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (selected != null) TextButton({ answer(null) }) { Text(stringResource(R.string.clear_answer)) }
    }
}

/** The list of a matching question over the page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoicesSheet(store: Store, part: JSONObject, item: JSONObject, close: () -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.choose_answer), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            MatchingChoices(store, part, item, close)
        }
    }
}

/**
 * How many questions are answered and the submission. Until every question has an answer, it is not the main action and asks first.
 * A part of the [mock] is handed in for good, practice shows the answers.
 */
@Composable
fun SectionSubmission(store: Store, items: List<JSONObject>, mock: Boolean) {
    val action = stringResource(if (mock) R.string.finish_part else R.string.check_answers)
    val haptics = LocalHapticFeedback.current
    var confirming by remember { mutableStateOf(false) }
    val answered = items.count { it.id in store.answers }
    val left = items.size - answered
    fun submit() { confirming = false; haptics.performHapticFeedback(HapticFeedbackType.Confirm); store.submit() }
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.answered, answered, items.size), Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium.tabular)
        StudyAction(action, { if (left == 0) submit() else confirming = true }, enabled = !store.busy, primary = left == 0)
    }
    if (confirming) AlertDialog({ confirming = false }, { TextButton({ submit() }) { Text(action) } },
        dismissButton = { TextButton({ confirming = false }) { Text(stringResource(R.string.keep_answering)) } },
        title = { Text(stringResource(if (mock) R.string.finish_unanswered else R.string.check_unanswered, left)) })
}
