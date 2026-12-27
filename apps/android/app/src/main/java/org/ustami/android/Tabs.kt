package org.ustami.android

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.OffsetDateTime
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
    PROGRESS(R.string.tab_progress, R.drawable.ic_trend),
    SETTINGS(R.string.tab_settings, R.drawable.ic_settings),
}

/** What the tabs keep while an attempt covers them: how far each one is scrolled and whether "About" is open. */
class TabsState(private val scrolls: Map<AppTab, ScrollState>, about: MutableState<Boolean>) {
    var about by about
    fun scroll(tab: AppTab) = scrolls.getValue(tab)
}

@Composable
fun rememberTabsState(): TabsState {
    val scrolls = AppTab.entries.associateWith { rememberScrollState() }
    val about = rememberSaveable { mutableStateOf(false) }
    return remember { TabsState(scrolls, about) }
}

/** Everything around the exam. An open attempt takes the whole screen instead, like the exam itself. */
@Composable
fun TabsScreen(store: Store, state: TabsState, report: ReportDraft) {
    val tab = store.tab
    val about = tab == AppTab.SETTINGS && state.about
    // Back leads to Home first and only then out of the app.
    BackHandler(tab != AppTab.HOME) { if (about) state.about = false else store.tab = AppTab.HOME }
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing, bottomBar = {
        Column {
            // Pinned above the bar, so it stays in sight however far the tab is scrolled. Other tabs do not show it,
            // except before the exam has loaded: then all of them are empty for the same reason.
            store.error?.takeIf { store.actionTab == tab || store.exam == null }?.let {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { StudyNotice(it, error = true) }
            }
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                for (entry in AppTab.entries) NavigationBarItem(entry == tab, {
                    if (entry == tab) state.about = false
                    store.tab = entry
                }, { Icon(painterResource(entry.icon), null) }, label = { TabLabel(stringResource(entry.label)) }, colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer, indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface))
            }
        }
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            when {
                about -> Page(stringResource(R.string.about), rememberScrollState(), back = { state.about = false }) { About() }
                tab == AppTab.SETTINGS -> Page(stringResource(tab.label), state.scroll(tab)) { Settings(store, report) { state.about = true } }
                else -> Page(store.exam?.getString("title")?.takeIf { tab == AppTab.HOME } ?: stringResource(tab.label), state.scroll(tab)) {
                    val exam = store.exam
                    if (exam == null) { if (!store.busy) StudyAction(stringResource(R.string.retry), { store.loadHome() }) }
                    else when (tab) {
                        AppTab.HOME -> Home(store, exam)
                        AppTab.PRACTICE -> Practice(store, exam)
                        else -> Progress(store)
                    }
                }
            }
            if (store.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

/** One line at any text size: a long name gets smaller instead of breaking inside the word. */
@Composable
private fun TabLabel(name: String) = Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(7.sp, 12.sp))

@Composable
private fun Page(title: String, scroll: ScrollState, back: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(20.dp), Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (back != null) IconButton(back, Modifier.offset(x = (-12).dp)) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        }
        content()
    }
}

/** What to do now: continue, take the mock, practise the skill the last letter asked for, or open a section. */
@Composable
private fun Home(store: Store, exam: JSONObject) {
    val (mocks, sections) = objects(exam.getJSONArray("modes")).map { it.getString("id") to it.getString("label") }.partition { it.first == "mock" }
    store.unfinished.firstOrNull()?.let { open ->
        StudyCard {
            StudyRow(open.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { store.open(open.getString("id")) },
                sectionIcon(open.getString("mode")), local(open.getString("started_at")), above = stringResource(R.string.continue_label))
        }
    }
    for ((id, label) in mocks) ActionCard(label, sectionIcon(id), stringResource(R.string.mock_text)) {
        StudyAction(stringResource(R.string.start_mode, label), { store.start(id) }, enabled = !store.busy)
    }
    nextSkill(store.skills)?.let { skill ->
        ActionCard(skill.getString("label"), sectionIcon("drill"), skillProgress(skill), above = stringResource(R.string.practise_next)) {
            StudyAction(stringResource(R.string.practise), { store.start("drill", skill = skill.getString("id")) }, enabled = !store.busy, primary = false)
        }
    }
    Text(stringResource(R.string.sections), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    SectionGrid(sections.map { (id, label) -> id to if (id == "schreiben") stringResource(R.string.write_letter) else stringResource(R.string.practise_mode, label) },
        { store.start(it) }, enabled = !store.busy)
}

@Composable
private fun ActionCard(title: String, @DrawableRes icon: Int, text: String, above: String? = null, action: @Composable () -> Unit) = StudyCard {
    StudyRow(title, icon = icon, detail = text, above = above)
    Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) { action() }
}

/** The skill to suggest on Home: an open mistake before a practised one, one that came back first, then the most frequent. */
fun nextSkill(skills: List<JSONObject>): JSONObject? = skills.filter { it.optString("state") != "fixed" && it.getInt("errors") > 0 }
    .maxWithOrNull(compareBy({ it.optString("state") != "practised" }, { it.text("last_check") == "repeated" }, { it.getInt("errors") }))

/** Training by choice: a skill to work on or a whole section. The mock is an exam with a single play, so it starts from Home. */
@Composable
private fun Practice(store: Store, exam: JSONObject) {
    val known = store.skills.associateBy { it.getString("id") }
    val skills = objects(exam.getJSONArray("skills"))
    // Said once instead of under every skill. Feedback without mistakes in these skills leaves the list empty, so the note promises only mistakes.
    StudyGroup(stringResource(R.string.skills), if (skills.none { it.getString("id") in known }) stringResource(R.string.skills_note) else null) {
        for (skill in skills) {
            val id = skill.getString("id")
            StudyRow(skill.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { store.start("drill", skill = id) },
                sectionIcon("drill"), known[id]?.let { skillProgress(it) })
        }
    }
    StudyGroup(stringResource(R.string.sections), stringResource(R.string.practice_note)) {
        for (mode in objects(exam.getJSONArray("modes"))) {
            val id = mode.getString("id")
            if (id != "mock") StudyRow(mode.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { store.start(id) }, sectionIcon(id))
        }
    }
}

/** The learning history: how the mocks go, which mistakes are open or fixed, and every step in order. */
@Composable
private fun Progress(store: Store) {
    var deleting by remember { mutableStateOf<String?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    var skill by remember { mutableStateOf<JSONObject?>(null) }
    val done = store.done
    val mocks = done.filter { it.getString("mode") == "mock" && it.getInt("total") > 0 }.reversed()
    val (fixed, open) = store.skills.partition { it.optString("state") == "fixed" }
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
    if (mocks.isNotEmpty()) StudyGroup(mocks.last().getString("label")) {
        Box(Modifier.padding(16.dp)) { ScoreTrend(mocks.map { it.getInt("score").toDouble() / it.getInt("total") }) }
    }
    for ((title, skills) in listOf(R.string.to_work_on to open, R.string.fixed to fixed)) if (skills.isNotEmpty()) StudyGroup(stringResource(title)) {
        for (entry in skills) StudyRow(entry.getString("label"), Modifier.clickable(!store.busy, role = Role.Button) { skill = entry },
            outcomeIcon(entry.optString("state")), skillProgress(entry))
    }
    if (store.email == null && done.isNotEmpty()) StudyCard { ProfileInvite(!store.busy) { signingIn = true } }
    for ((month, entries) in done.groupBy { month(it.getString("submitted_at")) }) StudyGroup(month) {
        for (entry in entries) AttemptRow(store, entry, entry.getString("submitted_at"), when {
            entry.getInt("total") > 0 -> "${entry.getInt("score")}/${entry.getInt("total")}"
            entry.getString("mode") == "drill" -> null
            else -> stringResource(if (entry.getBoolean("reviewed")) R.string.has_feedback else R.string.no_feedback)
        }) { deleting = it }
    }
    skill?.let { chosen -> SkillSheet(store, chosen, done) { skill = null } }
    if (signingIn) SignInSheet(store) { signingIn = false }
    deleting?.let { id -> DeleteAttemptDialog({ deleting = null }) { deleting = null; store.delete(id) } }
}

/** Opens on tap. Touch and hold shows a menu with deletion. */
@Composable
private fun AttemptRow(store: Store, entry: JSONObject, date: String, trailing: String?, delete: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val id = entry.getString("id")
    val label = stringResource(R.string.delete)
    Box {
        StudyRow(entry.getString("label"), Modifier.combinedClickable(!store.busy, role = Role.Button, onLongClickLabel = label, onLongClick = { menu = true }) { store.open(id) },
            sectionIcon(entry.getString("mode")), local(date), trailing) {
            if (entry.getString("mode") != "drill") for (outcome in objects(entry.optJSONArray("outcomes"))) OutcomeLabel(outcome.getString("kind"), outcome.getString("label"))
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(label, color = MaterialTheme.colorScheme.error) }, { menu = false; delete(id) })
        }
    }
}

/** The profile, privacy controls and information about the project. It opens without a connection too. */
@Composable
private fun Settings(store: Store, report: ReportDraft, about: () -> Unit) {
    var signingIn by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    var deletingProfile by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    val email = store.email
    val error = MaterialTheme.colorScheme.error
    fun Modifier.button(action: () -> Unit) = clickable(!store.busy, role = Role.Button, onClick = action)

    if (email != null) StudyGroup(stringResource(R.string.profile)) {
        StudyRow(stringResource(R.string.email), detail = email)
        StudyRow(stringResource(R.string.sign_out), Modifier.button { signingOut = true })
    } else if (!store.hasProfile) StudyGroup(stringResource(R.string.profile)) { ProfileInvite(!store.busy) { signingIn = true } }
    StudyGroup(stringResource(R.string.privacy_and_data), stringResource(if (email == null) R.string.privacy_note else R.string.privacy_note_profile)) {
        Row(Modifier.fillMaxWidth().toggleable(store.consent, role = Role.Switch, onValueChange = store::allowAi).padding(16.dp, 12.dp),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.ai_consent), Modifier.weight(1f))
            Switch(store.consent, null)
        }
        StudyRow(stringResource(R.string.privacy_policy), Modifier.clickable(role = Role.Button) { links.openUri(PRIVACY_POLICY) })
        if (store.attempts.isNotEmpty()) StudyRow(stringResource(R.string.delete_history), Modifier.button { clearing = true }, color = error)
        if (email != null) StudyRow(stringResource(R.string.delete_profile), Modifier.button { deletingProfile = true }, color = error)
    }
    StudyCard {
        StudyRow(stringResource(R.string.report_problem), Modifier.clickable(role = Role.Button) { reporting = true })
        StudyRow(stringResource(R.string.about), Modifier.clickable(role = Role.Button, onClick = about))
    }

    if (signingIn) SignInSheet(store) { signingIn = false }
    if (reporting) ReportSheet(store, report) { reporting = false }
    if (signingOut) AlertDialog({ signingOut = false }, { TextButton({ signingOut = false; store.signOut() }) { Text(stringResource(R.string.sign_out)) } },
        dismissButton = { TextButton({ signingOut = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.sign_out_title)) }, text = { Text(stringResource(R.string.sign_out_text)) })
    if (deletingProfile) ConfirmDeletion(stringResource(R.string.delete_profile_title), stringResource(R.string.delete_profile_text), stringResource(R.string.delete_profile),
        { deletingProfile = false }) { deletingProfile = false; store.deleteProfile() }
    if (clearing) ConfirmDeletion(stringResource(R.string.delete_history_title), stringResource(R.string.delete_history_text), stringResource(R.string.delete_everything),
        { clearing = false }) { clearing = false; store.deleteHistory() }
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
        StudyRow(PUBLISHER_CONTACT, Modifier.clickable(role = Role.Button) { runCatching { links.openUri("mailto:$PUBLISHER_CONTACT") } })
        StudyRow(stringResource(R.string.imprint), Modifier.clickable(role = Role.Button) { links.openUri(IMPRINT) })
    }
    StudyGroup(stringResource(R.string.sources_and_licences), stringResource(R.string.about_licences)) {
        for ((label, address) in listOf(R.string.recording_sources to RECORDING_SOURCES, R.string.source_code to SOURCE_CODE, R.string.privacy_policy to PRIVACY_POLICY))
            StudyRow(stringResource(label), Modifier.clickable(role = Role.Button) { links.openUri(address) })
    }
}

val Store.attempts get() = objects(history.optJSONArray("attempts"))
val Store.skills get() = objects(history.optJSONArray("skills"))
val Store.unfinished get() = attempts.filter { it.isNull("submitted_at") }
/** Finished attempts, the latest first. */
val Store.done get() = attempts.filter { !it.isNull("submitted_at") }.sortedByDescending { OffsetDateTime.parse(it.getString("submitted_at")) }
