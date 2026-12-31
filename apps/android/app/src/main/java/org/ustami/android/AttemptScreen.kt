package org.ustami.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.OffsetDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The section is on the screen, not its sound check or the pause before it. */
fun Store.isOpen(current: JSONObject): Boolean {
    val block = current.optJSONObject("block") ?: return false
    return current.optJSONObject("result") == null && block.getBoolean("ready") && (block.getJSONArray("audio").length() == 0 || soundChecked)
}

/** A section, a letter or a result on the whole screen. The timer stays in the title bar, so it is visible while scrolling. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttemptScreen(store: Store, current: JSONObject, open: Boolean) {
    var leaving by remember { mutableStateOf(false) }
    val result = current.optJSONObject("result")
    val block = current.optJSONObject("block")
    val deadline = current.text("deadline")
    // An answer to a submission must not open the attempt again after the learner has left it.
    val leave = { if (!store.busy || store.reviewing) { if (result == null && deadline != null) leaving = true else store.leave() } }
    BackHandler { leave() }
    PlaybackClock(store.player)
    val reading = open && block?.isReading == true
    val bar = TopAppBarDefaults.pinnedScrollBehavior()
    val listening = remember { ListeningState() }
    val exercises = if (open) block?.exercises.orEmpty() else emptyList()
    val training = remember(current.getString("id"), exercises.isEmpty()) { if (exercises.isEmpty()) null else TrainingState(store, exercises) }
    Scaffold(Modifier.nestedScroll(bar.nestedScrollConnection), containerColor = MaterialTheme.colorScheme.background, topBar = {
        Box {
            CenterAlignedTopAppBar({
                if (result == null && deadline != null) Countdown(deadline)
                else Text(current.getString("label"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            }, navigationIcon = {
                IconButton(leave, enabled = !store.busy || store.reviewing) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close)) }
            }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
                scrollBehavior = bar)
            // Over the edge of the bar, so nothing moves when an action starts.
            if (store.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter))
        }
    }, bottomBar = {
        if (!reading) Column {
            ErrorBanner(store.error)
            val items = if (open && block != null) objects(block.getJSONArray("parts")).flatMap { it.items } else emptyList()
            when {
                training != null -> BottomSurface { TrainingAction(store, training) }
                items.isNotEmpty() -> BottomSurface {
                    PinnedPlayer(store, listening, block!!.getBoolean("audio_once"))
                    SectionSubmission(store, items, mock = current.getString("mode") == "mock")
                }
                open && block?.optJSONObject("writing") != null -> BottomSurface { LetterBar(store, current, block.getJSONObject("writing")) }
                else -> Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }) { padding ->
        if (reading) Box(Modifier.padding(top = padding.calculateTopPadding())) { ReadingScreen(store, current, block!!) }
        // The padding is outside the scroll, so the line being typed is never under the bar or the keyboard.
        else BoxWithConstraints(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            val wide = maxWidth >= 840.dp && LocalDensity.current.fontScale < 1.6f
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = if (wide) 1100.dp else 640.dp).fillMaxWidth().padding(20.dp, 12.dp, 20.dp, 24.dp), Arrangement.spacedBy(16.dp)) {
                    if (result != null) ResultScreen(store, current, result)
                    else if (training != null) TrainingScreen(store, training)
                    else if (block != null) { if (open) ExamScreen(store, current, block, listening, wide) else ReadyScreen(store, current, block) }
                }
            }
        }
    }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false; store.leave() }) { Text(stringResource(R.string.leave)) } },
        dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.stay)) } },
        text = { Text(stringResource(R.string.leave_warning)) })
}

/** The actions of a section above the system bar and the keyboard. */
@Composable
private fun BottomSurface(content: @Composable ColumnScope.() -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 1100.dp).fillMaxWidth().padding(20.dp, 8.dp), Arrangement.spacedBy(8.dp), content = content)
    }
}

/** The seconds until [deadline], counted down to zero on the screen that shows them. */
@Composable
fun rememberSeconds(deadline: String): Long {
    fun left() = Duration.between(OffsetDateTime.now(), OffsetDateTime.parse(deadline)).let { if (it.isNegative) 0 else (it.toMillis() + 999) / 1000 }
    var seconds by remember(deadline) { mutableLongStateOf(left()) }
    LaunchedEffect(deadline) { while (seconds > 0) { delay(1000); seconds = left() } }
    return seconds
}

@Composable
private fun Countdown(deadline: String) {
    val seconds = rememberSeconds(deadline)
    val color = if (seconds < 60) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val clock = "%02d:%02d".format(seconds / 60, seconds % 60)
    val spoken = if (seconds == 0L) stringResource(R.string.time_is_up_short) else "${stringResource(R.string.time_remaining)} $clock"
    Row(Modifier.clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_timer), null, Modifier.size(20.dp), color)
        Text(if (seconds == 0L) stringResource(R.string.time_is_up_short) else clock, color = color, style = MaterialTheme.typography.titleMedium.tabular)
    }
}

@Composable
fun TimeUpNote(deadline: String?) {
    if (deadline != null && rememberSeconds(deadline) == 0L) StudyNotice(stringResource(R.string.time_is_up), error = true)
}

/** A familiar task is easier than a new one, and the learner should know what such a result is worth. */
@Composable
fun RepeatedNote(block: JSONObject) {
    val labels = strings(block.optJSONArray("repeated"))
    if (labels.isNotEmpty()) Text(stringResource(R.string.repeated_tasks, labels.joinToString()), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ScreenTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)

/** The screen before a block. The timer is not running yet: there is time for a break and, for Hören, a sound check. */
@Composable
private fun ReadyScreen(store: Store, current: JSONObject, block: JSONObject) {
    val audio = strings(block.getJSONArray("audio"))
    val step = current.getInt("step")
    var heard by remember(step) { mutableStateOf<Boolean?>(null) }
    if (audio.isNotEmpty()) LaunchedEffect(current.getString("id"), step) {
        launch { store.downloadAudio() }
        while (true) { store.player.readVolume(); delay(500) }
    }
    ScreenTitle(block.getString("label"))
    if (!current.isNull("deadline")) StatusLabel(R.drawable.ic_timer, stringResource(R.string.timer_running), MaterialTheme.colorScheme.tertiary)
    else if (block.getInt("minutes") > 0) Text(stringResource(R.string.minutes_for_section, block.getInt("minutes")))
    RepeatedNote(block)
    if (audio.isNotEmpty()) SoundCheck(store, block, audio.size, heard) { heard = it }
    StudyAction(stringResource(R.string.start), {
        store.player.stop()
        if (audio.isNotEmpty()) store.confirmSound()
        if (!block.getBoolean("ready")) store.begin()
    }, enabled = !store.busy && (audio.isEmpty() || heard == true && store.downloaded >= audio.size && store.audioReady()), modifier = Modifier.fillMaxWidth())
}

@Composable
private fun SoundCheck(store: Store, block: JSONObject, recordings: Int, heard: Boolean?, answer: (Boolean) -> Unit) = ContentCard {
    var tried by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sample = store.sample
    Text(stringResource(R.string.sound_check), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Text(stringResource(if (block.getBoolean("audio_once")) R.string.play_once else R.string.play_again), color = MaterialTheme.colorScheme.onSurfaceVariant)
    val files = recordings + if (sample == null) 0 else 1
    if (store.downloadFailed) {
        StatusLabel(R.drawable.ic_mistake, stringResource(R.string.download_failed), MaterialTheme.colorScheme.error)
        StudyAction(stringResource(R.string.download_again), { scope.launch { store.downloadAudio() } }, primary = false)
    } else if (store.downloaded < files) {
        Text(stringResource(R.string.downloading))
        LinearProgressIndicator({ store.downloaded.toFloat() / files }, Modifier.fillMaxWidth())
    } else {
        StatusLabel(R.drawable.ic_fixed, stringResource(R.string.downloaded), MaterialTheme.colorScheme.primary)
        if (store.player.volume < 0.3f) StatusLabel(R.drawable.ic_volume, stringResource(R.string.low_volume), MaterialTheme.colorScheme.tertiary)
        StudyAction(stringResource(if (store.player.playing) R.string.sample_playing else if (tried) R.string.check_again else R.string.check_sound),
            { tried = true; sample?.let { store.play(it, 0) } }, enabled = sample != null && !store.player.playing, primary = false, icon = R.drawable.ic_hoeren)
        sample?.let { BrokenRecording(store, it) }
        if (tried || sample == null) {
            Text(stringResource(R.string.can_you_hear))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                for ((index, option) in listOf(true to R.string.hear_well, false to R.string.hear_nothing).withIndex())
                    SegmentedButton(heard == option.first, { answer(option.first) }, SegmentedButtonDefaults.itemShape(index, 2), Modifier.heightIn(min = 48.dp)) { Text(stringResource(option.second)) }
            }
            if (heard == true) StatusLabel(R.drawable.ic_fixed, stringResource(R.string.you_can_start), MaterialTheme.colorScheme.primary)
            if (heard == false) Text(stringResource(R.string.sound_help))
        }
    }
}

/** Hören, a letter or a drill on one page. */
@Composable
private fun ExamScreen(store: Store, current: JSONObject, block: JSONObject, listening: ListeningState, wide: Boolean) {
    var choosing by remember { mutableStateOf<Pair<JSONObject, JSONObject>?>(null) }
    ScreenTitle(block.getString("label"))
    TimeUpNote(current.text("deadline"))
    RepeatedNote(block)
    for (part in objects(block.getJSONArray("parts"))) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(part.getString("label"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            part.text("credit")?.let { CreditButton(it) }
        }
        part.task?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        ReadingMaterial(part)
        part.text("audio")?.let { RecordingCard(store, listening, it, part.getString("label"), block.getBoolean("audio_once")) }
        Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(20.dp)) { PartAnswers(store, part, if (wide) 2 else 1) { choosing = part to it } }
    }
    choosing?.let { (part, item) -> ChoicesSheet(store, part, item) { choosing = null } }
    block.optJSONObject("writing")?.let { task ->
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.weight(2f), Arrangement.spacedBy(16.dp)) { Assignment(store, current, task) }
            Letter(store, Modifier.weight(3f), 20)
        } else {
            Assignment(store, current, task)
            Letter(store, Modifier, 10)
        }
    }
}

@Composable
private fun Assignment(store: Store, current: JSONObject, task: JSONObject) {
    ContentCard { TaskText(task) }
    // Pages restored after a restart belong to their own letter.
    key(current.getString("id")) { WritingPhotoInput(store.writing, store::write, store.consent, { store.allowAi(true) }, store::transcribe) }
}

@Composable
private fun Letter(store: Store, modifier: Modifier, lines: Int) = OutlinedTextField(store.writing, store::write, modifier.fillMaxWidth(), enabled = !store.busy,
    label = { Text(stringResource(R.string.letter_text)) }, minLines = lines,
    // Keyboard suggestions would fix the mistakes the feedback should show.
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false),
    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface))

/** The word count stays above the keyboard together with the assignment. The submission takes their place when the keyboard is gone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LetterBar(store: Store, current: JSONObject, task: JSONObject) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var reading by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.words, store.writing.split(Regex("\\s+")).count { it.isNotEmpty() }), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.tabular)
        if (typing) {
            IconButton({ reading = true }) { Icon(painterResource(R.drawable.ic_text), stringResource(R.string.view_assignment), tint = MaterialTheme.colorScheme.primary) }
            TextButton({ keyboard?.hide(); focus.clearFocus() }) { Text(stringResource(R.string.done)) }
        } else StudyAction(stringResource(R.string.finish_letter), { store.submit() }, enabled = !store.busy && (current.getString("mode") != "schreiben" || store.writing.isNotBlank()))
    }
    if (reading) ModalBottomSheet({ reading = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.writing_assignment), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TaskText(task)
        }
    }
}

@Composable
fun TaskText(task: JSONObject) = SelectionContainer {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        task.text("prompt")?.let { Text(it) }
        for (point in strings(task.optJSONArray("points"))) Text("• $point")
    }
}
