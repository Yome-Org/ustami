package org.ustami.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Every part asks about a text of its own, as in Lesen and Sprachbausteine. */
val JSONObject.isReading: Boolean get() = objects(getJSONArray("parts")).let { parts ->
    parts.isNotEmpty() && isNull("writing") && parts.all { it.text("passage") != null && it.text("audio") == null }
}

private enum class Panel { FULL, HALF, COLLAPSED }

/**
 * Lesen and Sprachbausteine, one part at a time. The text is the screen, and its questions lie in a panel
 * that leaves the text free to scroll, so the learner answers with the text in sight. A wide screen has both side by side.
 */
@Composable
fun ReadingScreen(store: Store, current: JSONObject, block: JSONObject) {
    val mock = current.getString("mode") == "mock"
    val parts = objects(block.getJSONArray("parts"))
    // A continued section opens at the first part that still has a question to answer.
    var index by rememberSaveable { mutableIntStateOf(parts.indexOfFirst { part -> part.items.any { it.id !in store.answers } }.coerceAtLeast(0)) }
    val part = parts[index]
    val text: @Composable (PaddingValues) -> Unit = { padding ->
        key(index) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(20.dp), Arrangement.spacedBy(12.dp)) {
                    Text(part.getString("label"), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    TimeUpNote(current.text("deadline"))
                    RepeatedNote(block)
                    part.task?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    ReadingMaterial(part)
                    part.text("credit")?.let { LinkedText(it) }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp || maxWidth > maxHeight && maxWidth >= 560.dp) {
            Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                Box(Modifier.weight(1f)) { text(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).asPaddingValues()) }
                VerticalDivider()
                Surface(Modifier.widthIn(max = 520.dp).weight(1f, fill = false).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Questions(store, parts, index, mock, { index = it }, Modifier)
                }
            }
        } else QuestionPanel(maxHeight, text) { header -> Questions(store, parts, index, mock, { index = it }, header) }
    }
}

/** The questions over the text in three heights. Dragging or tapping the handle changes the height, scrolling the questions keeps it. */
@Composable
private fun QuestionPanel(height: Dp, text: @Composable (PaddingValues) -> Unit, questions: @Composable (Modifier) -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The title row grows with the text.
    val collapsed = 28.dp + 52.dp * density.fontScale.coerceAtLeast(1f) + bottom
    val above = 88.dp * density.fontScale.coerceIn(1f, 1.5f)
    var size by rememberSaveable { mutableStateOf(Panel.HALF) }
    val state = remember(height, collapsed) {
        AnchoredDraggableState(size, with(density) { DraggableAnchors {
            Panel.FULL at above.toPx()
            Panel.HALF at (height * 0.5f).toPx()
            Panel.COLLAPSED at (height - collapsed).toPx()
        } })
    }
    LaunchedEffect(state) { snapshotFlow { state.settledValue }.collect { size = it } }
    val resize = stringResource(R.string.resize_questions)
    // The end of the text scrolls above the panel at every height. Read while measuring, so dragging does not recompose the text.
    val room = remember(state, height, density) { object : PaddingValues {
        override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
        override fun calculateTopPadding() = 0.dp
        override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
        override fun calculateBottomPadding() = (height - with(density) { state.requireOffset().toDp() }).coerceAtLeast(0.dp)
    } }
    Box(Modifier.fillMaxSize()) {
        text(room)
        Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(density) { (height.toPx() - state.requireOffset()).toDp() }),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 12.dp) {
            Column {
                val drag = Modifier.anchoredDraggable(state, Orientation.Vertical,
                    flingBehavior = AnchoredDraggableDefaults.flingBehavior(state, animationSpec = tween()))
                Box(drag.fillMaxWidth().height(28.dp).clickable(role = Role.Button) {
                    scope.launch { state.animateTo(when (size) { Panel.COLLAPSED -> Panel.HALF; Panel.HALF -> Panel.FULL; Panel.FULL -> Panel.COLLAPSED }) }
                }.semantics { contentDescription = resize }, Alignment.Center) {
                    Surface(Modifier.size(36.dp, 4.dp), CircleShape, MaterialTheme.colorScheme.outline) {}
                }
                questions(drag)
            }
        }
    }
}

/** The questions of one part. The parts can be answered in any order, as on paper. */
@Composable
private fun Questions(store: Store, parts: List<JSONObject>, index: Int, mock: Boolean, open: (Int) -> Unit, header: Modifier) {
    val part = parts[index]
    val items = parts.flatMap { it.items }
    var choosing by rememberSaveable(index) { mutableStateOf<String?>(null) }
    val question = part.items.find { it.id == choosing }
    fun answered(items: List<JSONObject>) = items.count { it.id in store.answers }
    // The list replaces the questions inside the panel. Another sheet would hide the text.
    BackHandler(question != null) { choosing = null }
    Column(Modifier.fillMaxSize()) {
        Row(header.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (question != null) {
                IconButton({ choosing = null }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                Text(stringResource(R.string.choose_answer), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            } else {
                var menu by remember { mutableStateOf(false) }
                Box(Modifier.weight(1f)) {
                    TextButton({ menu = true }) {
                        Text(part.getString("label"), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                        Icon(painterResource(R.drawable.ic_expand), null, Modifier.padding(start = 4.dp).size(20.dp))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        parts.forEachIndexed { other, entry ->
                            DropdownMenuItem({
                                Column {
                                    Text(entry.getString("label"))
                                    Text(stringResource(R.string.answered, answered(entry.items), entry.items.size), color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall.tabular)
                                }
                            }, { menu = false; open(other) }, leadingIcon = { RadioButton(other == index, null) })
                        }
                    }
                }
                val progress = stringResource(R.string.answered, answered(items), items.size)
                Text("${answered(items)}/${items.size}", Modifier.clearAndSetSemantics { contentDescription = progress }, MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium.tabular)
            }
        }
        Box(Modifier.weight(1f)) {
            // Each question of the list keeps its place: only the choices scroll on their own.
            val scroll = key(index) { rememberScrollState() }
            Column(Modifier.fillMaxSize().verticalScroll(if (question == null) scroll else key(choosing) { rememberScrollState() })
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).padding(20.dp, 8.dp, 20.dp, 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(20.dp)) {
                    if (question != null) MatchingChoices(store, part, question) { choosing = null }
                    else {
                        PartAnswers(store, part) { choosing = it.id }
                        if (index + 1 < parts.size) StudyAction(stringResource(R.string.next_part, parts[index + 1].getString("label")), { open(index + 1) }, modifier = Modifier.fillMaxWidth())
                        else SectionSubmission(store, items, mock)
                    }
                }
            }
        }
        ErrorBanner(store.error)
    }
}
