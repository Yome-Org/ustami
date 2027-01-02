package org.ustami.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import org.json.JSONObject

internal enum class GapMode { INDIVIDUAL, SHARED }

internal val JSONObject.gapMode: GapMode?
    get() {
        val id = items.firstOrNull()?.id.orEmpty()
        val label = optString("label")
        return when {
            id.startsWith("sprachbausteine-2-") || label == "Sprachbausteine 2" -> GapMode.SHARED
            id.startsWith("sprachbausteine-1-") || label == "Sprachbausteine 1" -> GapMode.INDIVIDUAL
            else -> null
        }
    }

internal fun emptyGap(items: List<JSONObject>, answers: Map<String, Int>, preferred: String?): JSONObject? {
    val empty = items.filter { it.id !in answers }
    return empty.firstOrNull { it.id == preferred } ?: empty.firstOrNull()
}

private val gapMarker = Regex("""\[(\d+)] ____""")

/** Keep the letter as flowing text. Only the gap markers and inserted words are links. */
@Composable
internal fun GapPassage(
    passage: String, items: List<JSONObject>, answers: Map<String, Int>, activeGap: String?, tapGap: (JSONObject) -> Unit,
) = SelectionContainer {
    Sheet {
        val colors = MaterialTheme.colorScheme
        Text(buildAnnotatedString {
            var end = 0
            for (match in gapMarker.findAll(passage)) {
                val number = match.groupValues[1].toIntOrNull() ?: continue
                val item = items.getOrNull(number - 1) ?: continue
                val word = answers[item.id]?.let(item.options::getOrNull)
                val active = item.id == activeGap
                append(passage.substring(end, match.range.first))
                val style = SpanStyle(
                    color = if (active) colors.primary else if (word == null) colors.onSurfaceVariant else colors.printInk,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    textDecoration = if (word == null) TextDecoration.None else TextDecoration.Underline,
                )
                withLink(LinkAnnotation.Clickable(item.id, TextLinkStyles(style)) { tapGap(item) }) {
                    append(word ?: "[$number]\u00A0____")
                }
                end = match.range.last + 1
            }
            append(passage.substring(end))
        }, style = MaterialTheme.typography.bodyLarge.print().copy(lineHeight = 1.6.em))
    }
}

@Composable
internal fun WordBank(items: List<JSONObject>, answers: Map<String, Int>, activeGap: String?, choose: (Int) -> Unit) {
    val options = items.firstOrNull()?.options.orEmpty()
    val used = items.mapNotNull { answers[it.id] }.toSet()
    val target = items.indexOfFirst { it.id == activeGap }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val heading = if (target >= 0) stringResource(R.string.gap_number, target + 1) else stringResource(R.string.all_answered)
        Text(heading, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val spacing = 8.dp
            val padding = 4.dp
            val density = LocalDensity.current
            // The longest word fits its button on one line. A narrower one would be broken in the middle without a hyphen.
            val measurer = rememberTextMeasurer()
            val style = MaterialTheme.typography.labelLarge
            val longest = remember(options, style, density) { options.maxOfOrNull { measurer.measure(it, style, softWrap = false).size.width } ?: 0 }
            val minimum = maxOf(94.dp * density.fontScale, with(density) { longest.toDp() } + padding * 2 + 1.dp)
            val columns = ((maxWidth + spacing) / (minimum + spacing)).toInt().coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                for (row in options.withIndex().chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                        for ((index, word) in row) {
                            OutlinedButton({ choose(index) }, Modifier.weight(1f).heightIn(min = 48.dp),
                                enabled = activeGap != null && index !in used, shape = MaterialTheme.shapes.medium,
                                contentPadding = PaddingValues(padding),
                                colors = ButtonDefaults.outlinedButtonColors(disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))) {
                                Text(word, textAlign = TextAlign.Center)
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
