package org.ustami.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.OffsetDateTime
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The policy is versioned with the code, so the public repository is its permanent address. */
const val PRIVACY_POLICY = "https://github.com/Yome-Org/ustami/blob/master/PRIVACY.md"
private const val RECORDING_SOURCES = "https://github.com/Yome-Org/ustami/blob/master/content/telc-b1/audio/SOURCES.md"
private const val SOURCE_CODE = "https://github.com/Yome-Org/ustami"
/** The imprint on the publisher's website names its representative and register entry. */
const val IMPRINT = "https://yome.network/legal/imprint"
const val PUBLISHER = "Yome Network UG (haftungsbeschränkt)"
const val PUBLISHER_ADDRESS = "Kolonnenstraße 8, 10827 Berlin, Germany"
const val PUBLISHER_CONTACT = "info@yome.network"

enum class AppTab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    HOME(R.string.tab_home, R.drawable.ic_home),
    PRACTICE(R.string.tab_practice, R.drawable.ic_practice),
    PHRASES(R.string.tab_phrases, R.drawable.ic_cards),
    PROGRESS(R.string.tab_progress, R.drawable.ic_trend),
    SETTINGS(R.string.tab_settings, R.drawable.ic_settings),
}

/** What the tabs keep while another screen covers them: how far each one is scrolled, whether "About" is open and the place among the phrases. */
class TabsState(private val scrolls: Map<AppTab, ScrollState>, about: MutableState<Boolean>, val phrases: PhrasePlace) {
    var about by about
    fun scroll(tab: AppTab) = scrolls.getValue(tab)
}

@Composable
fun rememberTabsState(): TabsState {
    val phrases = remember { PhrasePlace() }
    val scrolls = AppTab.entries.associateWith { rememberScrollState() }
    val about = rememberSaveable { mutableStateOf(false) }
    return remember { TabsState(scrolls, about, phrases) }
}

/** Everything around the exam. An open attempt takes the whole screen instead, like the exam itself. */
@Composable
fun TabsScreen(store: Store, state: TabsState, report: ReportDraft) {
    val tab = store.tab
    val about = tab == AppTab.SETTINGS && state.about
    fun open(entry: AppTab) {
        // A tap on the open tab leads to its first screen.
        if (entry == tab) { state.about = false; state.phrases.home() }
        store.tab = entry
    }
    // Back leads to Home first and only then out of the app.
    BackHandler(tab != AppTab.HOME) { if (about) state.about = false else store.tab = AppTab.HOME }
    BoxWithConstraints {
        // The bar would take a fifth of the height in landscape and spread four icons over a tablet.
        val rail = maxWidth >= 600.dp
        Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets.safeDrawing, bottomBar = {
            Column {
                // Pinned above the bar, so it stays in sight however far the tab is scrolled. Other tabs do not show it,
                // except before the exam has loaded: then they are empty for the same reason. The phrases load on their own.
                ErrorBanner(store.error?.takeIf { store.actionTab == tab || store.exam == null && tab != AppTab.PHRASES })
                if (rail) Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
                else NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    // The gaps between the items and some air at the edges of the screen.
                    val size = tabLabelSize((LocalConfiguration.current.screenWidthDp / AppTab.entries.size - 14).dp)
                    for (entry in AppTab.entries) NavigationBarItem(entry == tab, { open(entry) }, { Icon(painterResource(entry.icon), null) }, label = { TabLabel(stringResource(entry.label), size) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer, selectedTextColor = MaterialTheme.colorScheme.onSurface))
                }
            }
        }) { insets ->
            Row(Modifier.fillMaxSize().padding(insets)) {
                if (rail) NavigationRail(containerColor = MaterialTheme.colorScheme.background, windowInsets = WindowInsets(0)) {
                    val size = tabLabelSize(72.dp)
                    Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        for (entry in AppTab.entries) NavigationRailItem(entry == tab, { open(entry) }, { Icon(painterResource(entry.icon), null) }, label = { TabLabel(stringResource(entry.label), size) },
                            colors = NavigationRailItemDefaults.colors(selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer, selectedTextColor = MaterialTheme.colorScheme.onSurface))
                    }
                }
                Box(Modifier.weight(1f)) {
                    AnimatedContent(tab to about, transitionSpec = { fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(60)) }, label = "tab") { (tab, about) ->
                        TabPage(store, state, report, tab, about)
                    }
                    if (store.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun TabPage(store: Store, state: TabsState, report: ReportDraft, tab: AppTab, about: Boolean) = when {
    about -> Page(stringResource(R.string.about), rememberScrollState(), back = { state.about = false }) { About() }
    tab == AppTab.PHRASES -> PhrasesTab(store, state.phrases)
    tab == AppTab.SETTINGS -> Page(stringResource(tab.label), state.scroll(tab)) { Settings(store, report) { state.about = true } }
    else -> Page(store.exam?.getString("title")?.takeIf { tab == AppTab.HOME } ?: stringResource(tab.label), state.scroll(tab), refresh = store.takeIf { tab != AppTab.PRACTICE }, action = { ExamChoice(store) }) {
        val exam = store.exam
        // The history does not need the tasks.
        if (exam == null && tab != AppTab.PROGRESS) { if (!store.busy) StudyAction(stringResource(R.string.retry), { store.loadHome() }) }
        else when (tab) {
            AppTab.HOME -> Home(store, exam!!)
            AppTab.PRACTICE -> Practice(store, exam!!)
            else -> Progress(store)
        }
    }
}

/** One line at any text size. The longest name decides, so that all names are equally large and none is cut. */
@Composable
private fun tabLabelSize(room: Dp): TextUnit {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium
    val names = AppTab.entries.map { stringResource(it.label) }
    val width = with(LocalDensity.current) { room.roundToPx() }
    return remember(names, width, style, measurer) {
        generateSequence(12f) { it - 0.5f }.map { it.sp }.first { size -> size.value <= 5f || names.all { measurer.measure(it, style.copy(fontSize = size), maxLines = 1).size.width <= width } }
    }
}

@Composable
private fun TabLabel(name: String, size: TextUnit) = Text(name, fontSize = size, maxLines = 1, softWrap = false)

/** [refresh] loads the exam and the history again when the page is pulled down. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(title: String, scroll: ScrollState, back: (() -> Unit)? = null, refresh: Store? = null, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val page: @Composable () -> Unit = {
        // Cards and sections end at the same edge on a tablet.
        Column(Modifier.fillMaxSize().verticalScroll(scroll).wrapContentWidth().widthIn(max = 1100.dp).fillMaxWidth().padding(20.dp), Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (back != null) IconButton(back, Modifier.offset(x = (-12).dp)) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                action?.invoke()
            }
            content()
        }
    }
    if (refresh == null) page() else {
        var pulled by remember { mutableStateOf(false) }
        LaunchedEffect(refresh.busy) { if (!refresh.busy) pulled = false }
        PullToRefreshBox(pulled && refresh.busy, { pulled = true; refresh.loadHome() }) { page() }
    }
}

/** Switches the exam of the tabs. It appears once the catalog offers more than one. */
@Composable
private fun ExamChoice(store: Store) {
    val exam = store.exam
    if (exam == null || store.exams.size < 2) return
    var open by remember { mutableStateOf(false) }
    val label = "${stringResource(R.string.exam)}: ${exam.getString("title")}"
    Box {
        // An attempt that is opening belongs to the exam it was started from.
        TextButton({ open = true }, Modifier.semantics { contentDescription = label }, enabled = !store.busy) {
            Text(exam.text("level") ?: exam.getString("title"), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
            Icon(painterResource(R.drawable.ic_expand), null)
        }
        DropdownMenu(open, { open = false }) {
            for (entry in store.exams.sortedBy { it.getString("title") }) DropdownMenuItem({ Text(entry.getString("title")) },
                { open = false; store.chooseExam(entry.getString("id")) },
                Modifier.semantics { selected = entry == exam },
                trailingIcon = { if (entry == exam) Icon(painterResource(R.drawable.ic_fixed), null) })
        }
    }
}

/** What to do now: continue, take the mock, practise the skill the last letter asked for, or open a section. */
@Composable
private fun Home(store: Store, exam: JSONObject) {
    val (mocks, sections) = objects(exam.getJSONArray("modes")).map { it.getString("id") to it.getString("label") }.partition { it.first == "mock" }
    store.unfinished.firstOrNull()?.let { ContinueCard(store, it) }
    for ((id, label) in mocks) ActionCard(label, sectionIcon(id), stringResource(R.string.mock_text)) {
        // How long the exam takes is worth knowing before the start.
        for (block in objects(objects(exam.getJSONArray("modes")).first { it.getString("id") == id }.optJSONArray("blocks")))
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
                Text(block.getString("label"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.minutes_short, block.getInt("minutes")), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium.tabular)
            }
        StudyAction(stringResource(R.string.start_mode, label), { store.start(id) }, enabled = !store.busy, modifier = Modifier.padding(top = 6.dp))
    }
    nextSkill(store.skills)?.let { skill ->
        ActionCard(skill.getString("label"), sectionIcon("drill"), skillProgress(skill), above = stringResource(R.string.practise_next)) {
            StudyAction(stringResource(R.string.practise), { store.practise(skill) }, enabled = !store.busy, primary = false)
        }
    }
    Text(stringResource(R.string.sections), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    SectionGrid(sections.map { (id, label) -> id to if (id == "schreiben") stringResource(R.string.write_letter) else stringResource(R.string.practise_mode, label) },
        { store.start(it) }, enabled = !store.busy)
}

/** The attempt to finish: which section it stopped in, and how much of its time is left. */
@Composable
private fun ContinueCard(store: Store, open: JSONObject) {
    val colors = MaterialTheme.colorScheme
    val left = open.text("deadline")?.let { (rememberSeconds(it) + 59) / 60 }
    val title = listOfNotNull(open.getString("label"), open.text("block")).joinToString(" · ")
    Surface({ store.open(open.getString("id")) }, Modifier.fillMaxWidth(), !store.busy, MaterialTheme.shapes.medium, colors.primaryContainer, colors.onPrimaryContainer) {
        Row(Modifier.padding(16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(painterResource(sectionIcon(open.getString("mode"))), null, Modifier.size(28.dp), colors.primary)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.continue_label), style = MaterialTheme.typography.labelLarge)
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (left == null) local(open.getString("started_at"))?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                else StatusLabel(R.drawable.ic_timer, if (left > 0) stringResource(R.string.minutes_left, left.toInt()) else stringResource(R.string.time_is_up_short),
                    if (left > 0) colors.onPrimaryContainer else colors.error, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(painterResource(R.drawable.ic_next), null, tint = colors.primary)
        }
    }
}

@Composable
private fun ActionCard(title: String, @DrawableRes icon: Int, text: String, above: String? = null, action: @Composable ColumnScope.() -> Unit) = StudyCard {
    StudyRow(title, icon = icon, detail = text, above = above)
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), content = action)
}

/** The skill to suggest on Home: an open mistake before a practised one, one that came back first, then the most frequent. */
fun nextSkill(skills: List<JSONObject>): JSONObject? = skills.filter { it.optString("state") != "fixed" && it.getInt("errors") > 0 }
    .maxWithOrNull(compareBy({ it.optString("state") != "practised" }, { it.text("last_check") == "repeated" }, { it.getInt("errors") }))

/** Training by choice: a skill to work on, a whole section or one of its parts. The mock is an exam with a single play, so it starts from Home. */
@Composable
private fun Practice(store: Store, exam: JSONObject) {
    val known = store.skills.associateBy { it.getString("id") }
    val skills = objects(exam.getJSONArray("skills"))
    val levels = strings(exam.optJSONArray("levels"))
    if (levels.isNotEmpty() || store.mistakes > 0) StudyGroup(stringResource(R.string.short_practice), if (levels.isEmpty()) null else stringResource(R.string.level_note)) {
        if (levels.isNotEmpty()) {
            StudyRow(stringResource(R.string.mixed_practice), Modifier.clickable(!store.busy, role = Role.Button) { store.start("drill") },
                R.drawable.ic_swap, stringResource(R.string.mixed_practice_text))
        }
        if (store.mistakes > 0) StudyRow(stringResource(R.string.my_mistakes), Modifier.clickable(!store.busy, role = Role.Button) { store.start("drill", practice = "mistakes") },
            R.drawable.ic_repeated, stringResource(R.string.to_correct, store.mistakes))
    }
    // Said once instead of under every skill. Feedback without mistakes in these skills leaves the list empty, so the note promises only mistakes.
    StudyGroup(stringResource(R.string.skills), if (skills.none { it.getString("id") in known }) stringResource(R.string.skills_note) else null) {
        for (skill in skills) {
            val id = skill.getString("id")
            StudyRow(skill.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { store.start("drill", skill = id) },
                sectionIcon("drill"), known[id]?.let { skillProgress(it) }, store.levels[id])
        }
    }
    StudyGroup(stringResource(R.string.sections), stringResource(R.string.practice_note)) {
        for (mode in objects(exam.getJSONArray("modes"))) {
            val id = mode.getString("id")
            if (id != "mock") StudyRow(mode.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { store.start(id) }, sectionIcon(id))
            // The names of the parts stand under the name of their section, beside its icon.
            for (part in objects(mode.optJSONArray("parts"))) StudyRow(part.getString("label"),
                Modifier.clickable(!store.busy, role = Role.Button) { store.start(part.getString("id")) }.padding(start = if (LocalDensity.current.fontScale < 1.6f) 40.dp else 16.dp))
        }
    }
}

/** Where to start. The app asks before the first practice, and Settings offers it again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LevelSheet(exam: JSONObject?, first: Boolean, dismiss: () -> Unit, choose: (String) -> Unit) = ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
    val levels = strings(exam?.optJSONArray("levels"))
    SheetContent(stringResource(if (first) R.string.level_question else R.string.level_restart), stringResource(if (first) R.string.level_question_text else R.string.level_restart_text)) {
        StudyCard {
            for (level in levels) StudyRow(level, Modifier.clickable(role = Role.Button) { choose(level) }, detail = stringResource(when (level) {
                "A1" -> R.string.level_a1
                "A2" -> R.string.level_a2
                "B1" -> R.string.level_b1
                "B2" -> R.string.level_b2
                "C1" -> R.string.level_c1
                else -> R.string.level_c2
            }))
        }
        if (first) levels.firstOrNull()?.let { lowest ->
            StudyCard { StudyRow(stringResource(R.string.level_unknown), Modifier.clickable(role = Role.Button) { choose(lowest) }, detail = stringResource(R.string.level_unknown_text, lowest)) }
        }
    }
}

/** How far every part of the exam and every skill is, and the learning history: how the mocks go and every step in order. */
@Composable
private fun Progress(store: Store) {
    var deleting by remember { mutableStateOf<String?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    var skill by remember { mutableStateOf<JSONObject?>(null) }
    /** The exam and the section or part whose results are open. */
    var results by remember { mutableStateOf<Pair<String, JSONObject>?>(null) }
    // Without attempts the tab stays empty and leads to practice.
    val progress = store.progress?.takeIf { store.attempts.isNotEmpty() }
    val done = store.done
    val mocks = done.filter { it.getString("mode") == "mock" && it.getInt("total") > 0 }.reversed()
    // A skill without exercises has no bar.
    val barred = objects(progress?.optJSONArray("skills")).map { it.getString("id") }
    val (fixed, open) = store.skills.filter { it.getString("id") !in barred }.partition { it.optString("state") == "fixed" }
    if (!store.historyLoaded) {
        // What was loaded before stays below. An empty list would look as if the attempts were gone.
        if (!store.busy) {
            Text(stringResource(R.string.history_failed), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.history_failed_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
            StudyAction(stringResource(R.string.retry), { store.loadHome() })
        }
    } else if (store.unfinished.isEmpty() && done.isEmpty() && !store.busy) {
        Text(stringResource(R.string.no_attempts), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.no_attempts_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
        StudyAction(stringResource(R.string.browse_practice), { store.tab = AppTab.PRACTICE }, primary = false)
    }
    if (store.unfinished.isNotEmpty()) StudyGroup(stringResource(R.string.unfinished)) {
        for (entry in store.unfinished) AttemptRow(store, entry, entry.getString("started_at"), null) { deleting = it }
    }
    progress?.let { bars -> bars.optJSONObject("readiness")?.let { ReadinessCard(bars, it) } ?: PointsCard(bars) }
    progress?.let { Bars(it, store.exam?.let { exam -> exam.text("level") ?: exam.getString("title") }.orEmpty(), store.skills, !store.busy, { bar -> results = it.getString("exam") to bar }) { chosen -> skill = chosen } }
    for ((title, skills) in listOf(R.string.to_work_on to open, R.string.fixed to fixed)) if (skills.isNotEmpty()) StudyGroup(stringResource(title)) {
        for (entry in skills) StudyRow(entry.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { skill = entry },
            outcomeIcon(entry.optString("state")), skillProgress(entry))
    }
    if (mocks.isNotEmpty()) StudyGroup(mocks.last().getString("label")) {
        Box(Modifier.padding(16.dp)) { ScoreTrend(mocks.map { it.getInt("score").toDouble() / it.getInt("total") }) }
    }
    if (store.email == null && done.isNotEmpty()) StudyCard { ProfileInvite(!store.busy) { signingIn = true } }
    for ((month, entries) in done.groupBy { month(it.getString("submitted_at")) }) StudyGroup(month) {
        for (entry in entries) AttemptRow(store, entry, entry.getString("submitted_at"), when {
            entry.getInt("total") > 0 -> "${entry.getInt("score")}/${entry.getInt("total")}"
            entry.getString("mode") == "drill" -> null
            else -> stringResource(if (entry.getBoolean("reviewed")) R.string.has_feedback else R.string.no_feedback)
        }) { deleting = it }
    }
    skill?.let { chosen -> SkillSheet(store, chosen) { skill = null } }
    results?.let { (exam, bar) -> ResultsSheet(store, exam, bar) { results = null } }
    if (signingIn) SignInSheet(store) { signingIn = false }
    deleting?.let { id -> DeleteAttemptDialog({ deleting = null }) { deleting = null; store.delete(id) } }
}

/** Opens on tap. It is deleted by swiping it to the start or from the menu, and asks first in both cases. */
@Composable
private fun AttemptRow(store: Store, entry: JSONObject, date: String, trailing: String?, delete: (String) -> Unit) {
    val id = entry.getString("id")
    DeletableRow(!store.busy, { delete(id) }) {
        StudyRow(entry.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { store.open(id) }, sectionIcon(entry.getString("mode")), local(date), trailing) {
            if (entry.getString("mode") != "drill") for (outcome in objects(entry.optJSONArray("outcomes"))) OutcomeLabel(outcome.getString("kind"), outcome.getString("label"))
        }
    }
}

/** Swiping the row to the start calls [delete], and so does its menu, which can have other [items] too. The caller asks before it deletes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeletableRow(enabled: Boolean, delete: () -> Unit, items: List<MenuItem> = emptyList(), row: @Composable () -> Unit) {
    val swipe = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(swipe, {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 20.dp), Alignment.CenterEnd) {
            Icon(painterResource(R.drawable.ic_delete), null, tint = MaterialTheme.colorScheme.onErrorContainer)
        }
    }, enableDismissFromStartToEnd = false, gesturesEnabled = enabled, onDismiss = { delete(); scope.launch { swipe.reset() } }) {
        Row(Modifier.background(MaterialTheme.colorScheme.surface), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { row() }
            MoreMenu(items + MenuItem(stringResource(R.string.delete), R.drawable.ic_delete, destructive = true, action = delete), enabled = enabled)
        }
    }
}

/** The profile, privacy controls and information about the project. It opens without a connection too. */
@Composable
private fun Settings(store: Store, report: ReportDraft, about: () -> Unit) {
    var signingIn by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    var signingOutOthers by remember { mutableStateOf(false) }
    var othersSignedOut by remember { mutableStateOf(false) }
    var deletingProfile by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var restarting by remember { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    val context = LocalContext.current
    val languageSettings = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)) else null
    val email = store.email
    val error = MaterialTheme.colorScheme.error
    // Deleting the history also deletes the decks, so the button has to know about them.
    LaunchedEffect(store.historyLoaded) { if (store.historyLoaded && store.phrases.decks == null) store.phrases.run { store.phrases.load() } }
    fun Modifier.button(action: () -> Unit) = clickable(!store.busy, role = Role.Button, onClick = action)

    if (email != null) StudyGroup(stringResource(R.string.profile)) {
        StudyRow(stringResource(R.string.email), detail = email)
        StudyRow(stringResource(R.string.sign_out), Modifier.button { signingOut = true })
        StudyRow(stringResource(R.string.sign_out_others), Modifier.button { signingOutOthers = true }, detail = if (othersSignedOut) stringResource(R.string.others_signed_out) else null)
    } else if (!store.hasProfile) StudyGroup(stringResource(R.string.profile)) { ProfileInvite(!store.busy) { signingIn = true } }
    StudyGroup(stringResource(R.string.appearance), if (languageSettings == null) null else stringResource(R.string.language_hint)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
            for ((index, theme) in Theme.entries.withIndex()) SegmentedButton(store.theme == theme, { store.choose(theme) }, SegmentedButtonDefaults.itemShape(index, Theme.entries.size),
                Modifier.heightIn(min = 48.dp), icon = {}) { Text(stringResource(theme.label), maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, 14.sp)) }
        }
        SwitchRow(stringResource(R.string.vibration), store.haptics, store::allowHaptics)
        // Android keeps the language of each app, so the row only leads there.
        languageSettings?.let { settings ->
            val language = LocalConfiguration.current.locales[0].let { it.getDisplayLanguage(it).replaceFirstChar(Char::titlecase) }
            StudyRow(stringResource(R.string.app_language), Modifier.clickable(role = Role.Button) { runCatching { context.startActivity(settings) } }, trailing = language, end = R.drawable.ic_open_out)
        }
    }
    if (store.levels.isNotEmpty()) StudyGroup(stringResource(R.string.short_practice)) {
        StudyRow(stringResource(R.string.level_restart), Modifier.button { restarting = true })
    }
    StudyGroup(stringResource(R.string.privacy_and_data), stringResource(if (store.hasProfile) R.string.privacy_note_profile else R.string.privacy_note)) {
        SwitchRow(stringResource(R.string.ai_consent), store.consent, store::allowAi)
        SwitchRow(stringResource(R.string.phrase_consent), store.phrases.consent, store.phrases::allow)
        StudyRow(stringResource(R.string.privacy_policy), Modifier.clickable(role = Role.Button) { links.openUri(PRIVACY_POLICY) }, end = R.drawable.ic_open_out)
        if (objects(store.history.optJSONArray("attempts")).isNotEmpty() || !store.phrases.decks.isNullOrEmpty()) StudyRow(stringResource(R.string.delete_history), Modifier.button { clearing = true }, color = error)
        if (email != null) StudyRow(stringResource(R.string.delete_profile), Modifier.button { deletingProfile = true }, color = error)
    }
    StudyCard {
        StudyRow(stringResource(R.string.report_problem), Modifier.clickable(role = Role.Button) { reporting = true })
        StudyRow(stringResource(R.string.about), Modifier.clickable(role = Role.Button, onClick = about))
    }

    if (signingIn) SignInSheet(store) { signingIn = false }
    if (restarting) LevelSheet(store.exam, first = false, { restarting = false }) { level -> restarting = false; store.startFrom(level) }
    if (reporting) ReportSheet(store, report) { reporting = false }
    if (signingOut) AlertDialog({ signingOut = false }, { TextButton({ signingOut = false; store.signOut() }) { Text(stringResource(R.string.sign_out)) } },
        dismissButton = { TextButton({ signingOut = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.sign_out_title)) }, text = { Text(stringResource(R.string.sign_out_text)) })
    if (signingOutOthers) AlertDialog({ signingOutOthers = false }, { TextButton({ signingOutOthers = false; store.signOutOtherDevices { othersSignedOut = true } }) { Text(stringResource(R.string.sign_out_others)) } },
        dismissButton = { TextButton({ signingOutOthers = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.sign_out_others_title)) }, text = { Text(stringResource(R.string.sign_out_others_text)) })
    if (deletingProfile) ConfirmDeletion(stringResource(R.string.delete_profile_title), stringResource(R.string.delete_profile_text), stringResource(R.string.delete_profile),
        { deletingProfile = false }) { deletingProfile = false; store.deleteProfile() }
    if (clearing) ConfirmDeletion(stringResource(R.string.delete_history_title), stringResource(R.string.delete_history_text), stringResource(R.string.delete_everything),
        { clearing = false }) { clearing = false; store.deleteHistory() }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).padding(16.dp, 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(checked, null)
    }

/** Offers signing in where the history is, without a reminder anywhere else. */
@Composable
private fun ProfileInvite(enabled: Boolean, open: () -> Unit) = StudyRow(stringResource(R.string.profile_invite),
    Modifier.clickable(enabled, role = Role.Button, onClick = open), R.drawable.ic_profile, stringResource(R.string.profile_invite_text))

@Composable
private fun About() {
    val links = LocalUriHandler.current
    StudyGroup(null, stringResource(R.string.about_independent)) { StudyRow(stringResource(R.string.version), trailing = ReportContext.version) }
    StudyGroup(stringResource(R.string.publisher)) {
        StudyRow(PUBLISHER, detail = PUBLISHER_ADDRESS)
        StudyRow(PUBLISHER_CONTACT, Modifier.clickable(role = Role.Button, onClick = rememberEmailLink(PUBLISHER_CONTACT)))
        StudyRow(stringResource(R.string.imprint), Modifier.clickable(role = Role.Button) { links.openUri(IMPRINT) }, end = R.drawable.ic_open_out)
    }
    StudyGroup(stringResource(R.string.sources_and_licences), stringResource(R.string.about_licences)) {
        for ((label, address) in listOf(R.string.recording_sources to RECORDING_SOURCES, R.string.source_code to SOURCE_CODE, R.string.privacy_policy to PRIVACY_POLICY))
            StudyRow(stringResource(label), Modifier.clickable(role = Role.Button) { links.openUri(address) }, end = R.drawable.ic_open_out)
    }
}

/** The history of the exam on the screen. The levels share the names of sections and skills, so mixed lists would mislead. */
val Store.attempts get() = ofExam("attempts", exam?.getString("id"))
val Store.skills get() = ofExam("skills", exam?.getString("id"))
private fun Store.ofExam(list: String, id: String?) = objects(history.optJSONArray(list)).filter { id == null || (it.text("exam") ?: id) == id }
/**
 * How a skill developed and its practice belong to the exam of the skill. While its card is open, a newer attempt
 * from another device can move the tabs to another exam.
 */
fun Store.done(skill: JSONObject) = finished(ofExam("attempts", skill.text("exam") ?: exam?.getString("id")))
fun Store.practise(skill: JSONObject) = start("drill", skill = skill.getString("id"), exam = skill.text("exam"))
val Store.unfinished get() = attempts.filter { it.isNull("submitted_at") }
/** Finished attempts, the latest first. */
val Store.done get() = finished(attempts)
private fun finished(attempts: List<JSONObject>) = attempts.filter { !it.isNull("submitted_at") }.sortedByDescending { OffsetDateTime.parse(it.getString("submitted_at")) }
