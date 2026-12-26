package org.ustami.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import java.time.Duration
import java.time.OffsetDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var store: Store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(applicationContext, lifecycleScope)
        setContent { UstamiTheme { UstamiScreen(store) } }
        // A guest session starts only after the choice, so signing in at once leaves no empty guest behind.
        if (!store.choosing) store.loadHome()
    }

    override fun onStop() { store.player.pause(); super.onStop() }
    override fun onDestroy() { store.player.release(); super.onDestroy() }
}

@Composable
fun UstamiScreen(store: Store) {
    // Above every screen, so an opened attempt or a new sign-in after an ended session does not drop an unsent report.
    val report = rememberSaveable(saver = ReportDraft.Saver) { ReportDraft() }
    // Signing out leaves nothing for whoever uses the device next.
    LaunchedEffect(store.choosing) { if (store.choosing && !store.profileEnded) report.clear() }
    if (store.choosing) return WelcomeScreen(store)
    var profile by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val current = store.attempt
    val result = current?.optJSONObject("result")
    val leave = { if (current != null && result == null && !current.isNull("deadline")) leaving = true else store.leave() }
    BackHandler(enabled = current != null) { leave() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Ustami", style = MaterialTheme.typography.headlineLarge)
                if (current == null) IconButton({ profile = true }, enabled = !store.busy) { Icon(painterResource(R.drawable.ic_profile), stringResource(R.string.profile)) }
                else TextButton(leave, enabled = !store.busy) { Text(if (result == null) stringResource(R.string.leave) else stringResource(R.string.to_home)) }
            }
            if (store.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            store.error?.let { StudyNotice(it, error = true) }
            when {
                current == null -> Home(store, report)
                result != null -> ResultScreen(store, current, result)
                else -> current.optJSONObject("block")?.let { block ->
                    val needsSound = block.getJSONArray("audio").length() > 0 && !store.soundChecked
                    if (!block.getBoolean("ready") || needsSound) ReadyScreen(store, current, block) else ExamScreen(store, current, block)
                }
            }
        }
    }
    if (profile) ProfileSheet(store) { profile = false }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false; store.leave() }) { Text(stringResource(R.string.leave_section)) } },
        dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.stay)) } },
        text = { Text(stringResource(R.string.leave_warning)) })
    if (store.sessionEnded) AlertDialog({ store.afterSessionEnded(false) },
        { TextButton({ store.afterSessionEnded(true) }) { Text(stringResource(R.string.delete_drafts), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ store.afterSessionEnded(false) }) { Text(stringResource(R.string.keep_drafts)) } },
        title = { Text(stringResource(R.string.session_ended_title)) }, text = { Text(stringResource(R.string.session_ended_text)) })
}

@Composable
private fun Home(store: Store, report: ReportDraft) {
    val exam = store.exam
    var deleting by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    if (exam == null) {
        if (!store.busy) Button({ store.loadHome() }) { Text(stringResource(R.string.retry)) }
    } else {
        Text(stringResource(R.string.get_ready, exam.getString("title")), style = MaterialTheme.typography.headlineSmall)
        val works = objects(store.history.optJSONArray("attempts"))
        val open = works.filter { it.isNull("submitted_at") }
        if (open.isNotEmpty()) {
            Text(stringResource(R.string.unfinished), style = MaterialTheme.typography.titleLarge)
            for (entry in open.take(5)) {
                val shape = ButtonDefaults.outlinedShape
                AttemptEntry(Modifier.defaultMinSize(minHeight = ButtonDefaults.MinHeight).clip(shape).border(ButtonDefaults.outlinedButtonBorder(!store.busy), shape),
                    !store.busy, { store.open(entry.getString("id")) }, { deleting = entry.getString("id") }) {
                    Text(stringResource(R.string.continue_attempt, entry.getString("label"), local(entry.getString("started_at")).orEmpty()),
                        Modifier.padding(ButtonDefaults.ContentPadding), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
            HorizontalDivider()
        }
        val (mock, sections) = objects(exam.getJSONArray("modes")).map { it.getString("id") to it.getString("label") }.partition { it.first == "mock" }
        for ((id, label) in mock) StudyAction(stringResource(R.string.start_mode, label), { store.start(id) }, enabled = !store.busy)
        SectionGrid(sections.map { (id, label) -> id to if (id == "schreiben") stringResource(R.string.write_letter) else stringResource(R.string.practise_mode, label) },
            { store.start(it) }, enabled = !store.busy)
        val done = works.filter { !it.isNull("submitted_at") }.sortedByDescending { OffsetDateTime.parse(it.getString("submitted_at")) }
        val mocks = done.filter { it.getString("mode") == "mock" && it.getInt("total") > 0 }.reversed().map { it.getInt("score").toDouble() / it.getInt("total") }
        if (mocks.isNotEmpty()) ScoreTrend(mocks)
        var skill by remember { mutableStateOf<JSONObject?>(null) }
        Section(stringResource(R.string.skills)) {
            val states = objects(store.history.optJSONArray("skills")).associateBy { it.getString("id") }
            for (entry in objects(exam.getJSONArray("skills"))) {
                val state = states[entry.getString("id")]
                Column(Modifier.fillMaxWidth().clickable(enabled = !store.busy) { skill = state ?: entry }.padding(vertical = 8.dp)) {
                    Text(entry.getString("label"))
                    Text(skillProgress(state), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        skill?.let { chosen -> SkillSheet(store, chosen, done) { skill = null } }
        if (done.isNotEmpty()) Section(stringResource(R.string.history, done.size)) {
            for ((month, entries) in done.groupBy { month(it.getString("submitted_at")) }) {
                Text(month, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (entry in entries) AttemptEntry(Modifier.fillMaxWidth(), !store.busy, { store.open(entry.getString("id")) }, { deleting = entry.getString("id") }) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                            Text(entry.getString("label"))
                            Text(local(entry.getString("submitted_at")).orEmpty(), style = MaterialTheme.typography.bodySmall)
                            if (entry.getString("mode") != "drill") for (outcome in objects(entry.optJSONArray("outcomes"))) OutcomeLabel(outcome.getString("kind"), outcome.getString("label"))
                        }
                        Text(if (entry.getInt("total") > 0) "${entry.getInt("score")}/${entry.getInt("total")}" else if (entry.getString("mode") == "drill") "" else if (entry.getBoolean("reviewed")) stringResource(R.string.has_feedback) else stringResource(R.string.no_feedback))
                    }
                }
            }
        }
        Section(stringResource(R.string.privacy_and_data)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (store.email == null) R.string.privacy_note else R.string.privacy_note_profile), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.ai_consent), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Switch(store.consent, store::allowAi)
                }
                val links = LocalUriHandler.current
                TextButton({ links.openUri(PRIVACY_POLICY) }) { Text(stringResource(R.string.privacy_policy)) }
                if (works.isNotEmpty()) TextButton({ clearing = true }, enabled = !store.busy) {
                    Text(stringResource(R.string.delete_history), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    deleting?.let { id -> DeleteAttemptDialog({ deleting = null }) { deleting = null; store.delete(id) } }
    if (clearing) ConfirmDeletion(stringResource(R.string.delete_history_title), stringResource(R.string.delete_history_text), stringResource(R.string.delete_everything),
        { clearing = false }) { clearing = false; store.deleteHistory() }
    // Outside the loaded part: a learner whose home screen does not open has a reason to write too.
    TextButton({ reporting = true }) { Text(stringResource(R.string.report_problem)) }
    if (reporting) ReportSheet(store, report) { reporting = false }
    Text(stringResource(R.string.independent_project), style = MaterialTheme.typography.bodySmall)
}

/** The policy is versioned with the code, so the public repository is its permanent address. */
const val PRIVACY_POLICY = "https://github.com/Yome-Org/ustami/blob/master/PRIVACY.md"

/** Opens on tap. Touch and hold shows a menu with deletion. */
@Composable
private fun AttemptEntry(modifier: Modifier, enabled: Boolean, open: () -> Unit, delete: () -> Unit, content: @Composable () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val label = stringResource(R.string.delete)
    Box {
        Box(modifier.combinedClickable(enabled = enabled, onLongClickLabel = label, onLongClick = { menu = true }, onClick = open)) { content() }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(label, color = MaterialTheme.colorScheme.error) }, { menu = false; delete() })
        }
    }
}

/** Deletion cannot be undone, so it is always confirmed. */
@Composable
private fun DeleteAttemptDialog(dismiss: () -> Unit, delete: () -> Unit) = ConfirmDeletion(stringResource(R.string.delete_attempt_title),
    stringResource(R.string.delete_attempt_text), stringResource(R.string.delete), dismiss, delete)

@Composable
fun ConfirmDeletion(title: String, text: String, action: String, dismiss: () -> Unit, delete: () -> Unit) = AlertDialog(dismiss,
    { TextButton(delete) { Text(action, color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(title) }, text = { Text(text) })

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by remember(title) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text((if (expanded) "▾ " else "▸ ") + title) }
    if (expanded) Column(content = content)
}

/** The screen before a block. The timer is not running yet: there is time for a break and, for Hören, a sound check. */
@Composable
private fun ReadyScreen(store: Store, current: JSONObject, block: JSONObject) {
    val audio = strings(block.getJSONArray("audio"))
    val step = current.getInt("step")
    var heard by remember(step) { mutableStateOf(false) }
    var tried by remember(step) { mutableStateOf(false) }
    var help by remember(step) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (audio.isNotEmpty()) LaunchedEffect(current.getString("id"), step) {
        launch { store.downloadAudio() }
        while (true) { store.player.readVolume(); delay(500) }
    }
    Text(block.getString("label"), style = MaterialTheme.typography.headlineMedium)
    if (!current.isNull("deadline")) Text(stringResource(R.string.timer_running), color = MaterialTheme.colorScheme.error)
    else if (block.getInt("minutes") > 0) Text(stringResource(R.string.minutes_for_section, block.getInt("minutes")))
    if (audio.isNotEmpty()) {
        Text(stringResource(R.string.sound_check), style = MaterialTheme.typography.titleLarge)
        Text(if (block.getBoolean("audio_once")) stringResource(R.string.play_once)
            else stringResource(R.string.play_again))
        if (store.downloadFailed) {
            Text(stringResource(R.string.download_failed), color = MaterialTheme.colorScheme.error)
            OutlinedButton({ scope.launch { store.downloadAudio() } }) { Text(stringResource(R.string.download_again)) }
        } else if (store.downloaded < audio.size + (if (store.sample == null) 0 else 1)) {
            Text(stringResource(R.string.downloading))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Text(stringResource(R.string.downloaded))
            if (store.player.volume < 0.3f) Text(stringResource(R.string.low_volume), color = MaterialTheme.colorScheme.error)
            val sample = store.sample
            OutlinedButton({ tried = true; sample?.let { store.play(it, 0) } }, enabled = sample != null && !store.player.playing) {
                Text(if (store.player.playing) stringResource(R.string.sample_playing) else if (tried) stringResource(R.string.check_again) else stringResource(R.string.check_sound))
            }
            if (tried || sample == null) {
                Text(stringResource(R.string.can_you_hear))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ heard = true; help = false }) { Text(stringResource(R.string.hear_well)) }
                    OutlinedButton({ heard = false; help = true }) { Text(stringResource(R.string.hear_nothing)) }
                }
                if (heard) Text(stringResource(R.string.you_can_start))
                if (help) Text(stringResource(R.string.sound_help))
            }
        }
    }
    Button({
        store.player.stop()
        if (audio.isNotEmpty()) store.confirmSound()
        if (!block.getBoolean("ready")) store.begin()
    }, enabled = !store.busy && (audio.isEmpty() || heard && store.downloaded >= audio.size && store.audioReady())) { Text(stringResource(R.string.start)) }
}

@Composable
private fun ExamScreen(store: Store, current: JSONObject, block: JSONObject) {
    Text(block.getString("label"), style = MaterialTheme.typography.headlineMedium)
    current.text("deadline")?.let { Timer(it) }
    for (part in objects(block.getJSONArray("parts"))) {
        Text(part.getString("label"), style = MaterialTheme.typography.titleLarge)
        part.text("instruction")?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        part.text("passage")?.let { Text(it) }
        part.text("audio")?.let { Recording(store, it, block.getBoolean("audio_once")) }
        for (item in objects(part.getJSONArray("items"))) {
            val id = item.getString("id")
            Text(item.getString("prompt"), style = MaterialTheme.typography.titleMedium)
            strings(item.getJSONArray("options")).forEachIndexed { index, option ->
                val selected = store.answers[id] == index
                Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { store.answer(id, index) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, null)
                    Text(option, Modifier.padding(start = 12.dp))
                }
            }
        }
    }
    block.optJSONObject("writing")?.let { task ->
        TaskText(task)
        // Pages restored after a restart belong to their own letter.
        key(current.getString("id")) {
            WritingPhotoInput(store.writing, store::write, store.consent, { store.allowAi(true) }, store::transcribe)
        }
        OutlinedTextField(store.writing, store::write, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.letter_text)) }, minLines = 8,
            // Keyboard suggestions would fix the mistakes the feedback should show.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false))
        Text(stringResource(R.string.words, store.writing.split(Regex("\\s+")).count { it.isNotEmpty() }), style = MaterialTheme.typography.bodySmall)
    }
    Button({ store.submit() }, enabled = !store.busy && (current.getString("mode") != "schreiben" || store.writing.isNotBlank())) { Text(stringResource(R.string.submit_section)) }
}

@Composable
private fun Timer(deadline: String) {
    val end = remember(deadline) { OffsetDateTime.parse(deadline) }
    var seconds by remember(deadline) { mutableLongStateOf(Duration.between(OffsetDateTime.now(), end).seconds.coerceAtLeast(0)) }
    LaunchedEffect(deadline) { while (true) { seconds = Duration.between(OffsetDateTime.now(), end).seconds.coerceAtLeast(0); delay(1000) } }
    if (seconds == 0L) Text(stringResource(R.string.time_is_up), color = MaterialTheme.colorScheme.error)
    else Text("%02d:%02d".format(seconds / 60, seconds % 60))
}

@Composable
private fun TaskText(task: JSONObject) {
    task.text("prompt")?.let { Text(it) }
    for (point in strings(task.optJSONArray("points"))) Text("• $point")
}

@Composable
private fun Recording(store: Store, path: String, once: Boolean) {
    val player = store.player
    val mine = player.current == path
    val position = if (mine) player.time else store.positions[path] ?: 0
    fun clock(ms: Int) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
    if (mine) {
        LinearProgressIndicator({ if (player.duration == 0) 0f else player.time.toFloat() / player.duration }, Modifier.fillMaxWidth())
        Text(stringResource(R.string.time_of, clock(player.time), clock(player.duration)), style = MaterialTheme.typography.bodySmall)
        if (player.playing) {
            LaunchedEffect(path) { while (true) { delay(500); player.tick() } }
            // A recording lasts several minutes with pauses, and the screen must stay on.
            val view = LocalView.current
            DisposableEffect(path) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        }
    }
    when {
        once && path in store.played -> Text(stringResource(R.string.recording_finished))
        mine && player.playing -> if (once) Text(stringResource(R.string.recording_playing), style = MaterialTheme.typography.bodySmall)
            else OutlinedButton({ player.pause() }) { Text(stringResource(R.string.pause)) }
        else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ if (mine) player.resume() else store.play(path) }, enabled = !player.playing) {
                Text(if (position > 0) stringResource(R.string.continue_from, clock(position)) else stringResource(R.string.play_recording))
            }
            if (!once && position > 0) OutlinedButton({ store.play(path, 0) }, enabled = !player.playing) { Text(stringResource(R.string.from_the_start)) }
        }
    }
}

@Composable
private fun ResultScreen(store: Store, current: JSONObject, result: JSONObject) {
    val id = current.getString("id")
    var asking by remember(id) { mutableStateOf(false) }
    var deleting by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { store.markViewed(id) }
    Text(if (result.optJSONArray("sections")?.length() == 0) stringResource(R.string.letter_submitted) else stringResource(R.string.result), style = MaterialTheme.typography.headlineMedium)
    if (result.optBoolean("overdue")) Text(stringResource(R.string.submitted_late), color = MaterialTheme.colorScheme.error)
    for (section in objects(result.optJSONArray("sections"))) Section("${section.getString("label")} · ${section.getInt("score")}/${section.getInt("total")}") {
        for (answer in objects(section.getJSONArray("answers"))) Column(Modifier.padding(vertical = 8.dp)) {
            val passed = answer.getBoolean("passed")
            Text(answer.getString("prompt"), fontWeight = FontWeight.Bold)
            Text((if (passed) "✓ " else "✗ ") + stringResource(R.string.your_answer, answer.text("selected") ?: stringResource(R.string.none)))
            if (!passed) Text(stringResource(R.string.correct_answer, answer.getString("correct")))
            Text(answer.getString("explanation"), style = MaterialTheme.typography.bodySmall)
        }
    }
    val writing = current.optJSONObject("writing")
    if (writing != null) {
        Section(stringResource(R.string.your_letter)) { TaskText(writing); Text(writing.getString("letter"), Modifier.padding(top = 12.dp)) }
        val review = current.optJSONObject("review")
        if (review != null) {
            ReviewText(review)
            OutlinedButton({ store.start("drill", parent = id) }, enabled = !store.busy) {
                Text(current.optJSONObject("skill")?.let { stringResource(R.string.practise_skill, it.getString("label")) } ?: stringResource(R.string.short_practice))
            }
        } else {
            Button({ if (store.consent) store.review() else asking = true }, enabled = !store.busy) { Text(stringResource(R.string.get_feedback)) }
            if (store.busy) Text(stringResource(R.string.feedback_takes), style = MaterialTheme.typography.bodySmall)
        }
    }
    // The cycle continues from this letter or from the one before the drill.
    (if (writing != null) id else current.text("parent"))?.let { source ->
        val next = { store.start("schreiben", parent = source) }
        // Until there is feedback, getting it is the main action on the screen.
        if (writing != null && current.isNull("review")) OutlinedButton(next, enabled = !store.busy) { Text(stringResource(R.string.write_new_letter)) }
        else Button(next, enabled = !store.busy) { Text(stringResource(R.string.write_new_letter)) }
        Text(stringResource(R.string.letters_unlimited), style = MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider()
    TextButton({ deleting = true }, enabled = !store.busy) { Text(stringResource(R.string.delete_attempt), color = MaterialTheme.colorScheme.error) }
    if (deleting) DeleteAttemptDialog({ deleting = false }) { deleting = false; store.delete(id) }
    if (asking) ConsentDialog(stringResource(R.string.send_letter_title), stringResource(R.string.send_letter_text),
        { asking = false }) { asking = false; store.allowAi(true); store.review() }
}

@Composable
private fun ReviewText(review: JSONObject) {
    Text(stringResource(R.string.feedback), style = MaterialTheme.typography.titleLarge)
    Text(review.getString("summary"))
    review.optJSONObject("focus")?.let { focus ->
        val label = focus.getString("label")
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            Text(when (focus.getString("status")) {
                "correct" -> stringResource(R.string.focus_correct, label)
                "repeated" -> stringResource(R.string.focus_repeated, label)
                else -> stringResource(R.string.focus_not_observed, label)
            }, fontWeight = FontWeight.Bold)
            focus.text("quote")?.let { Text("“$it”") }
            Text(focus.getString("comment"))
        } }
    }
    val points = objects(review.optJSONArray("points"))
    if (points.isNotEmpty()) Text(stringResource(R.string.task_points), fontWeight = FontWeight.Bold)
    for (point in points) {
        val unconfirmed = point.optString("status") == "unconfirmed"
        Text((if (point.getBoolean("covered")) "✓ " else if (unconfirmed) "? " else "✗ ") + point.getString("point"))
        if (unconfirmed) Text(stringResource(R.string.no_exact_quote), style = MaterialTheme.typography.bodySmall)
    }
    val errors = objects(review.optJSONArray("errors"))
    if (errors.isNotEmpty()) Text(stringResource(R.string.what_to_fix), fontWeight = FontWeight.Bold)
    for (error in errors) Column {
        error.text("label")?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
        Text(error.getString("quote"), textDecoration = TextDecoration.LineThrough)
        Text(error.getString("correction"), fontWeight = FontWeight.Bold)
        Text(error.getString("explanation"), style = MaterialTheme.typography.bodySmall)
    }
    Text(stringResource(R.string.feedback_note), style = MaterialTheme.typography.bodySmall)
}

/** Explicit consent before the first upload. */
@Composable
fun ConsentDialog(title: String, text: String, dismiss: () -> Unit, agree: () -> Unit) = AlertDialog(dismiss,
    { TextButton(agree) { Text(stringResource(R.string.send)) } }, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.do_not_send)) } },
    title = { Text(title) }, text = { Text(text) })
