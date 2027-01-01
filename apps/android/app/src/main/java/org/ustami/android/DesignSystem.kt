package org.ustami.android

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val light = lightColorScheme(
    primary = Color(0xFF0B6049), onPrimary = Color.White, primaryContainer = Color(0xFFDCEBE1), onPrimaryContainer = Color(0xFF142D28),
    inversePrimary = Color(0xFF96D8B7), secondary = Color(0xFF3F6355), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E6DA), onSecondaryContainer = Color(0xFF142D28),
    // Material has no colour for a warning, so the third accent is one.
    tertiary = Color(0xFF7B420E), onTertiary = Color.White, tertiaryContainer = Color(0xFFFBE8D3), onTertiaryContainer = Color(0xFF4A2705),
    background = Color(0xFFF2F5EE), onBackground = Color(0xFF142D28), surface = Color(0xFFFAFCF7), onSurface = Color(0xFF142D28),
    surfaceVariant = Color(0xFFE1E9E0), onSurfaceVariant = Color(0xFF4D6257), surfaceTint = Color(0xFF0B6049),
    surfaceBright = Color(0xFFFAFCF7), surfaceDim = Color(0xFFD8DFD5), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6F9F2),
    surfaceContainer = Color(0xFFF0F4EC), surfaceContainerHigh = Color(0xFFEAEFE5), surfaceContainerHighest = Color(0xFFE3E9DE),
    inverseSurface = Color(0xFF24332C), inverseOnSurface = Color(0xFFECF2EA), outline = Color(0xFF73897C), outlineVariant = Color(0xFFC4D0C7),
    error = Color(0xFF982E2A), onError = Color.White, errorContainer = Color(0xFFFBE4E0), onErrorContainer = Color(0xFF631E1A),
)
private val dark = darkColorScheme(
    primary = Color(0xFF96D8B7), onPrimary = Color(0xFF093728), primaryContainer = Color(0xFF164C39), onPrimaryContainer = Color(0xFFDCEBE1),
    inversePrimary = Color(0xFF0B6049), secondary = Color(0xFFB1CDBF), onSecondary = Color(0xFF1D352B),
    secondaryContainer = Color(0xFF2A4A3C), onSecondaryContainer = Color(0xFFDCEBE1),
    tertiary = Color(0xFFFFC082), onTertiary = Color(0xFF4A2705), tertiaryContainer = Color(0xFF5E3510), onTertiaryContainer = Color(0xFFFBE8D3),
    background = Color(0xFF121D18), onBackground = Color(0xFFE2EEE6), surface = Color(0xFF18261F), onSurface = Color(0xFFE2EEE6),
    surfaceVariant = Color(0xFF2A3A32), onSurfaceVariant = Color(0xFFB2C7BC), surfaceTint = Color(0xFF96D8B7),
    surfaceBright = Color(0xFF33453C), surfaceDim = Color(0xFF0F1914), surfaceContainerLowest = Color(0xFF0C1511), surfaceContainerLow = Color(0xFF1B2A23),
    surfaceContainer = Color(0xFF1F2F27), surfaceContainerHigh = Color(0xFF25362E), surfaceContainerHighest = Color(0xFF2F4138),
    inverseSurface = Color(0xFFE2EEE6), inverseOnSurface = Color(0xFF24332C), outline = Color(0xFF94A99D), outlineVariant = Color(0xFF3B4C43),
    error = Color(0xFFFFB4AC), onError = Color(0xFF5F1512), errorContainer = Color(0xFF6B211C), onErrorContainer = Color(0xFFFBE4E0),
)
private val shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp))

@Composable
fun UstamiTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) dark else light, shapes = shapes, content = content)
}

@Composable
fun StudyAction(label: String, onClick: () -> Unit, enabled: Boolean = true, primary: Boolean = true, @DrawableRes icon: Int? = null, modifier: Modifier = Modifier) {
    val size = modifier.heightIn(min = 48.dp)
    val content: @Composable RowScope.() -> Unit = {
        icon?.let { Icon(painterResource(it), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(label)
    }
    if (primary) Button(onClick, size, enabled, content = content) else OutlinedButton(onClick, size, enabled, content = content)
}

/** A statement with an icon in the same colour. The words say it too, so the colour is never the only sign. */
@Composable
fun StatusLabel(@DrawableRes icon: Int, text: String, color: Color, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    Row(modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(icon), null, Modifier.padding(top = 1.dp).size(20.dp), color)
        Text(text, color = color, style = style)
    }
}

/** A row that opens more below it. TalkBack announces whether it is expanded. */
@Composable
fun Disclosure(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = !expanded }.semantics {
            if (expanded) collapse { expanded = false; true } else expand { expanded = true; true }
        }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(turn), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(expanded) { Column(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(12.dp), content = content) }
    }
}

private val address = Regex("""https?://[^\s]+[^\s.,;:)]""")

/** Plain text with its web addresses turned into links, for credits and licences. */
@Composable
fun LinkedText(text: String, modifier: Modifier = Modifier) {
    val links = LocalUriHandler.current
    val style = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    Text(buildAnnotatedString {
        append(text)
        for (match in address.findAll(text)) addLink(LinkAnnotation.Url(match.value, style) { links.openUri(match.value) }, match.range.first, match.range.last + 1)
    }, modifier, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

/** The source and licence of a passage or recording. Learners rarely need it, so it opens on demand. */
@Composable
fun CreditButton(credit: String) {
    var shown by remember { mutableStateOf(false) }
    IconButton({ shown = true }) { Icon(painterResource(R.drawable.ic_info), stringResource(R.string.source_and_licence), tint = MaterialTheme.colorScheme.primary) }
    if (shown) AlertDialog({ shown = false }, { TextButton({ shown = false }) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.source_and_licence)) }, text = { LinkedText(credit) })
}

/** The error of an action, pinned to the bottom of its screen, so it stays in sight however far the screen is scrolled. */
@Composable
fun ErrorBanner(message: String?) {
    var last by remember { mutableStateOf("") }
    if (message != null) last = message
    AnimatedVisibility(message != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { StudyNotice(message ?: last, error = true) }
    }
}

/** Digits of one width, so a running clock does not shake. */
val TextStyle.tabular get() = copy(fontFeatureSettings = "tnum")

fun clock(milliseconds: Int) = "%d:%02d".format(milliseconds / 60_000, milliseconds / 1000 % 60)

/** The exam sections as buttons of one size: a list on a phone, two in a row on a wider screen, then four. Three would leave one alone. */
@Composable
fun SectionGrid(sections: List<Pair<String, String>>, onClick: (String) -> Unit, enabled: Boolean = true) {
    BoxWithConstraints(Modifier.widthIn(max = 1200.dp).fillMaxWidth()) {
        // A button fits its icon and the longest label on one line, also at a larger text size.
        val button = 84.dp + 192.dp * LocalDensity.current.fontScale
        val columns = listOf(4, 2).firstOrNull { maxWidth >= button * it + 12.dp * (it - 1) } ?: 1
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (row in sections.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                for ((mode, label) in row) SectionAction(mode, label, { onClick(mode) }, Modifier.weight(1f).fillMaxHeight(), enabled)
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SectionAction(mode: String, label: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean) {
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled) {
        Icon(painterResource(sectionIcon(mode)), null, Modifier.size(24.dp), if (enabled) MaterialTheme.colorScheme.primary else LocalContentColor.current)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f))
    }
}

/** A section the app does not know yet gets a neutral icon, because new sections need no code changes. */
@DrawableRes
fun sectionIcon(mode: String) = when {
    mode == "mock" -> R.drawable.ic_timer
    mode == "drill" -> R.drawable.ic_practised
    mode.startsWith("lesen") -> R.drawable.ic_lesen
    mode.startsWith("sprachbausteine") -> R.drawable.ic_sprachbausteine
    mode == "schreiben" -> R.drawable.ic_schreiben
    mode.startsWith("hoeren") -> R.drawable.ic_hoeren
    else -> R.drawable.ic_section
}

/** A surface for one topic, one level above the background of a tab. */
@Composable
fun StudyCard(content: @Composable ColumnScope.() -> Unit) = Surface(Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) { Column(Modifier.padding(vertical = 4.dp), content = content) }

/** The same surface for text and controls instead of rows. */
@Composable
fun ContentCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Surface(modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), content = content) }

/** Rows on one topic with a heading above the card and a note under it. */
@Composable
fun StudyGroup(title: String?, note: String? = null, rows: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        title?.let { Text(it, Modifier.semantics { heading() }, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall) }
        StudyCard(rows)
        note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
    }
}

/**
 * One row of a list. [modifier] makes it a button, [above] is a small label over the title.
 * [trailing] stands at the end, or under the title when it would leave less than the longest word of the text needs.
 */
@Composable
fun StudyRow(title: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, detail: String? = null, trailing: String? = null,
             above: String? = null, color: Color = Color.Unspecified, @DrawableRes end: Int? = null, extra: @Composable ColumnScope.() -> Unit = {}) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(16.dp, 10.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        // As on iOS, the icon gives its width to the text at the largest text sizes.
        icon?.takeIf { LocalDensity.current.fontScale < 1.6f }?.let { Icon(painterResource(it), null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary) }
        Layout(listOf(
            {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    above?.let { Text(it, color = secondary, style = MaterialTheme.typography.bodySmall) }
                    Text(title, color = color, style = MaterialTheme.typography.bodyLarge)
                    detail?.let { Text(it, color = secondary, style = MaterialTheme.typography.bodyMedium) }
                }
            },
            { trailing?.let { Text(it, color = secondary, style = MaterialTheme.typography.bodyMedium) } },
            { Column(verticalArrangement = Arrangement.spacedBy(2.dp), content = extra) },
        ), Modifier.weight(1f)) { (texts, statuses, extras), constraints ->
            val width = constraints.maxWidth
            val status = statuses.firstOrNull()?.measure(Constraints(maxWidth = width))
            val taken = status?.let { it.width + 16.dp.roundToPx() } ?: 0
            // The narrowest width of a text is its longest word.
            val beside = maxOf(texts.single().minIntrinsicWidth(Constraints.Infinity), extras.single().minIntrinsicWidth(Constraints.Infinity)) + taken <= width
            val column = Constraints(maxWidth = if (beside) width - taken else width)
            val text = texts.single().measure(column)
            val more = extras.single().measure(column)
            val gap = 2.dp.roundToPx()
            val under = if (status == null || beside) 0 else gap + status.height
            val left = text.height + under + if (more.height > 0) gap + more.height else 0
            val height = if (beside) maxOf(left, status?.height ?: 0) else left
            layout(width, height) {
                text.placeRelative(0, if (beside) (height - left) / 2 else 0)
                if (more.height > 0) more.placeRelative(0, height - more.height - if (beside) (height - left) / 2 else 0)
                status?.placeRelative(if (beside) width - status.width else 0, if (beside) (height - status.height) / 2 else text.height + gap)
            }
        }
        // A page outside the app is told apart from a screen inside it.
        end?.let { Icon(painterResource(it), null, Modifier.size(20.dp), secondary) }
    }
}

@Composable
fun StudyNotice(message: String, error: Boolean = false) {
    val color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val text = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = color,
        contentColor = text, shape = MaterialTheme.shapes.medium) {
        Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** One reason in a short list, with an icon in front. */
@Composable
fun BenefitRow(@DrawableRes icon: Int, title: String, detail: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp)) {
        Icon(painterResource(icon), null, Modifier.size(28.dp), MaterialTheme.colorScheme.primary)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

const val CODE_LENGTH = 6

/** A six-digit code from an email. It is one text field drawn as boxes, so autofill, paste and TalkBack work as usual. */
@Composable
fun CodeField(code: String, onChange: (String) -> Unit, invalid: String? = null, focus: Boolean = true) {
    val label = stringResource(R.string.code_label)
    val requester = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { requester.requestFocus() }
    BasicTextField(code, { value -> onChange(value.filter { it in '0'..'9' }.take(CODE_LENGTH)) },
        Modifier.widthIn(max = 360.dp).fillMaxWidth().focusRequester(requester).semantics {
            contentDescription = label
            contentType = ContentType.SmsOtpCode
            invalid?.let { error(it) }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true,
        decorationBox = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (index in 0 until CODE_LENGTH) {
                    val color = if (invalid != null) MaterialTheme.colorScheme.error else if (index == code.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    Box(Modifier.weight(1f).height(56.dp).border(if (invalid != null || index == code.length) 2.dp else 1.dp, color, MaterialTheme.shapes.small), Alignment.Center) {
                        Text(code.getOrNull(index)?.toString().orEmpty(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        })
}

/** What a step of the learning history changed for a skill. The icon and the words differ, not only the colour. */
@Composable
fun OutcomeLabel(kind: String, skill: String) {
    val good = kind == "fixed" || kind == "practised"
    Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(painterResource(outcomeIcon(kind)), null, Modifier.size(18.dp), if (good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        Text(stringResource(when (kind) {
            "fixed" -> R.string.outcome_fixed
            "practised" -> R.string.outcome_practised
            "repeated" -> R.string.outcome_repeated
            else -> R.string.outcome_found
        }, skill), style = MaterialTheme.typography.bodySmall)
    }
}

@DrawableRes
fun outcomeIcon(kind: String) = when (kind) {
    "fixed" -> R.drawable.ic_fixed
    "practised" -> R.drawable.ic_practised
    "repeated" -> R.drawable.ic_repeated
    else -> R.drawable.ic_mistake
}

/** Results of the latest mocks as bars from 0 to 1, the oldest first. The newest is highlighted. */
@Composable
fun ScoreTrend(shares: List<Double>) {
    val percent = shares.map { (it * 100).roundToInt() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text("${percent.last()}%", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            val change = if (percent.size > 1) percent[percent.size - 1] - percent[percent.size - 2] else null
            Text(when {
                change == null -> stringResource(R.string.trend_first)
                change > 0 -> stringResource(R.string.trend_more, change)
                change < 0 -> stringResource(R.string.trend_less, -change)
                else -> stringResource(R.string.trend_same)
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val shown = percent.takeLast(8)
        val growth = remember { Animatable(0f) }
        LaunchedEffect(Unit) { growth.animateTo(1f, tween(600)) }
        if (shown.size > 1) Row(Modifier.fillMaxWidth().height(120.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.Bottom) {
            shown.forEachIndexed { index, value ->
                val last = index == shown.lastIndex
                Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.Bottom, Alignment.CenterHorizontally) {
                    Text("$value", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(24.dp).height(((96 * value / 100).coerceAtLeast(2) * growth.value).dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = if (last) 1f else 0.3f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)))
                }
            }
        }
    }
}
