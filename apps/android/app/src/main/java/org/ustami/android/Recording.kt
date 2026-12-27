package org.ustami.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

private const val SKIP = 15_000

/** Follows the recording that plays, whichever part of the screen shows it. */
@Composable
fun PlaybackClock(player: ListeningPlayer) {
    if (!player.playing) return
    LaunchedEffect(player.current) { while (true) { delay(500); player.tick() } }
    // A recording lasts several minutes with pauses, and the screen must stay on.
    val view = LocalView.current
    DisposableEffect(player.current) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
}

/** Which recordings have their card in sight. The one that plays out of sight is shown above the submission. */
class ListeningState {
    val labels = mutableStateMapOf<String, String>()
    val visible = mutableStateMapOf<String, Boolean>()
}

/** The recording of a part. In a mock it plays once, in practice the learner pauses, skips and moves to any place. */
@Composable
fun RecordingCard(store: Store, listening: ListeningState, path: String, label: String, once: Boolean) {
    val player = store.player
    val mine = player.current == path
    val position = if (mine) player.time else store.positions[path] ?: 0
    SideEffect { listening.labels[path] = label }
    ContentCard(Modifier.onGloballyPositioned { listening.visible[path] = it.boundsInWindow().height > it.size.height / 2 }) {
        when {
            once && path in store.played -> StatusLabel(R.drawable.ic_fixed, stringResource(R.string.recording_finished), MaterialTheme.colorScheme.primary)
            mine && !once -> RecordingControls(player, ready = true)
            mine && player.playing -> {
                ProgressLine(player)
                Text(stringResource(R.string.recording_playing), style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                if (mine) ProgressLine(player)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StudyAction(if (position > 0) stringResource(R.string.continue_from, clock(position)) else stringResource(R.string.play_recording),
                        { if (mine) player.resume() else store.play(path) }, enabled = !player.playing || !once, primary = false, icon = R.drawable.ic_play)
                    if (!once && position > 0) TextButton({ store.play(path, 0) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.from_the_start)) }
                    BrokenRecording(store, path)
                }
            }
        }
    }
}

/** Replaces the file of a recording that failed. Playing it again stays possible, because the error may have passed. */
@Composable
fun BrokenRecording(store: Store, path: String) {
    if (store.brokenRecording == path) StudyAction(stringResource(if (store.replacing) R.string.downloading_recording else R.string.download_again),
        { store.replaceRecording(path) }, enabled = !store.replacing, primary = false)
}

@Composable
private fun ProgressLine(player: ListeningPlayer) {
    LinearProgressIndicator({ if (player.duration == 0) 0f else player.time.toFloat() / player.duration }, Modifier.fillMaxWidth())
    Text(stringResource(R.string.time_of, clock(player.time), clock(player.duration)), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.tabular)
}

/** The recording that plays while its card is scrolled away. */
@Composable
fun PinnedPlayer(store: Store, listening: ListeningState, once: Boolean) {
    val player = store.player
    val path = player.current ?: return
    if (path == store.sample || listening.visible[path] != false) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(listening.labels[path].orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.time_of, clock(player.time), clock(player.duration)), style = MaterialTheme.typography.bodySmall.tabular)
            if (!once) SkipButton(player, -SKIP)
            if (!once || !player.playing) PlayButton(player)
            if (!once) SkipButton(player, SKIP)
        }
        LinearProgressIndicator({ if (player.duration == 0) 0f else player.time.toFloat() / player.duration }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun SkipButton(player: ListeningPlayer, by: Int, enabled: Boolean = true) = IconButton({ player.seek(player.time + by) }, enabled = enabled) {
    Icon(painterResource(if (by < 0) R.drawable.ic_back_15 else R.drawable.ic_forward_15), stringResource(if (by < 0) R.string.back_15 else R.string.forward_15), Modifier.size(28.dp))
}

@Composable
private fun PlayButton(player: ListeningPlayer) = IconButton({ if (player.playing) player.pause() else player.resume() }) {
    Icon(painterResource(if (player.playing) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (player.playing) R.string.pause else R.string.play_recording))
}

/** Free playback: the learner pauses, skips 15 seconds in either direction and moves to any place. */
@Composable
private fun RecordingControls(player: ListeningPlayer, ready: Boolean) {
    // Where the finger holds the slider. The recording moves there when it is let go.
    var target by remember { mutableStateOf<Float?>(null) }
    val duration = if (ready) player.duration else 0
    val position = target?.toInt() ?: if (ready) player.time else 0
    val name = stringResource(R.string.recording_position)
    val spoken = stringResource(R.string.time_of, clock(position), clock(duration))
    Column {
        Slider(position.toFloat(), { target = it }, Modifier.fillMaxWidth().semantics { contentDescription = name; stateDescription = spoken }, ready,
            0f..duration.coerceAtLeast(1).toFloat(), onValueChangeFinished = { target?.let { player.seek(it.toInt()) }; target = null })
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) {
            for (time in listOf(position, duration)) Text(clock(time), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.tabular)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            SkipButton(player, -SKIP, ready)
            if (ready) FilledIconButton({ if (player.playing) player.pause() else player.resume() }, Modifier.size(56.dp)) {
                Icon(painterResource(if (player.playing) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (player.playing) R.string.pause else R.string.play_recording), Modifier.size(28.dp))
            } else {
                val loading = stringResource(R.string.downloading_recording)
                Box(Modifier.size(56.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp).semantics { contentDescription = loading }) }
            }
            SkipButton(player, SKIP, ready)
        }
    }
}

/** A turn or paragraph. A name before a colon is the speaker, the interviewer's questions start with a dash. */
data class HeardLine(val speaker: String?, val words: String)

private val speaker = Regex("""^([^:.,!?–]{1,40}): """)

fun heardLines(text: String): List<HeardLine> = text.lines().filter { it.isNotBlank() }.map { line ->
    speaker.find(line)?.let { HeardLine(it.groupValues[1], line.substring(it.range.last + 1)) } ?: HeardLine(null, line)
}

/**
 * The recording of a finished Hören part over its answers. The transcript opens on demand: hearing the passage again
 * without reading it is the exercise, and the words settle what stays unclear.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingReview(store: Store, section: JSONObject, path: String, dismiss: () -> Unit) {
    var reading by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempts by remember { mutableIntStateOf(0) }
    val transcript = objects(section.optJSONArray("transcript"))
    LaunchedEffect(attempts) {
        try { store.openRecording(path) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { failed = true }
    }
    DisposableEffect(Unit) { onDispose { store.player.stop() } }
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // The sheet has a window of its own.
        PlaybackClock(store.player)
        Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(section.getString("label"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(dismiss) { Text(stringResource(R.string.close)) }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(24.dp, 8.dp, 24.dp, 16.dp), Arrangement.spacedBy(16.dp)) {
            if (transcript.isNotEmpty()) {
                if (!reading) Text(stringResource(R.string.listen_first), color = MaterialTheme.colorScheme.onSurfaceVariant)
                StudyAction(stringResource(if (reading) R.string.hide_transcript else R.string.show_transcript), { reading = !reading }, primary = false, icon = R.drawable.ic_text)
                if (reading) Transcript(transcript)
            }
            section.text("credit")?.let { LinkedText(it) }
        }
        HorizontalDivider()
        Column(Modifier.padding(24.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
            val broken = store.brokenRecording == path
            if (failed || broken) {
                StatusLabel(R.drawable.ic_mistake, stringResource(if (broken) R.string.playback_failed else R.string.recording_download_failed), MaterialTheme.colorScheme.error)
                StudyAction(stringResource(R.string.download_again), { failed = false; attempts++ }, primary = false)
            } else RecordingControls(store.player, ready = store.player.current == path)
        }
    }
}

@Composable
private fun Transcript(texts: List<JSONObject>) = SelectionContainer {
    val german = LocaleList("de")
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        for (text in texts) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // In the words of the narrator, so the heading can be found by ear.
            if (!text.isNull("number")) Text("Aufgabe ${text.getInt("number")}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium.copy(localeList = german))
            for (line in heardLines(text.getString("text"))) Column {
                line.speaker?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge.copy(localeList = german)) }
                Text(line.words, style = MaterialTheme.typography.bodyLarge.copy(localeList = german))
            }
        }
    }
}
