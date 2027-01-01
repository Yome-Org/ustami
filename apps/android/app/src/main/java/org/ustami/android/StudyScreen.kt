package org.ustami.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val german = LocaleList("de")

/** Studying a deck: the question, then the whole card with four answers. */
@Composable
fun StudyScreen(store: Store, place: PhrasePlace, cover: PhrasePlace.Studying) {
    val book = store.phrases
    val study = cover.study
    val card = study.current
    var deleting by remember { mutableStateOf(false) }
    val close = { place.close(cover); book.run { book.load() } }
    LaunchedEffect(study) { book.run { study.resume() } }
    // A side is played once, also when the editor was open over it meanwhile.
    LaunchedEffect(card?.id, study.revealed) {
        if (card == null || !study.look() || !book.autoplay) return@LaunchedEffect
        val page = card.page
        when {
            page != null && study.revealed -> book.playSounds(page.answerSounds, card.note, automatic = true)
            page != null -> { book.prepareSounds(page.answerSounds, card.note); book.playSounds(page.questionSounds, card.note, automatic = true) }
            // Only a recording of the server needs the consent.
            !book.consent && card.note.content.spoken in card.note.audio -> Unit
            study.revealed -> book.speak(card.note.content.spoken, card.note, automatic = true)
            else -> book.prepare(card.note.content.spoken, card.note)
        }
    }
    DisposableEffect(card?.id) { onDispose { book.silence() } }
    val keys = remember { FocusRequester() }
    LaunchedEffect(Unit) { keys.requestFocus() }
    fun rate(rating: Rating) { book.explain(); book.run { study.rate(rating) } }

    // With a keyboard the space bar shows the answer, and the digits rate it.
    Box(Modifier.focusRequester(keys).onKeyEvent { event ->
        val rating = Rating.entries.getOrNull(listOf(Key.One, Key.Two, Key.Three, Key.Four).indexOf(event.key))
        when {
            event.type != KeyEventType.KeyDown || study.current == null -> false
            event.key == Key.Spacebar && !study.revealed -> { study.reveal(); true }
            rating != null && study.revealed && !study.saving -> { rate(rating); true }
            else -> false
        }
    }.focusable()) {
        CoverScreen(study.counts?.takeIf { card != null }?.let { stringResource(R.string.cards_left, it.waiting) }.orEmpty(), close, actions = {
            if (card != null) MoreMenu(listOfNotNull(
                if (card.page == null) MenuItem(stringResource(R.string.edit), R.drawable.ic_edit) { place.open(PhrasePlace.Editing(card.note, study::update)) } else null,
                MenuItem(stringResource(R.string.pause_card), R.drawable.ic_pause) { book.run { if (book.move(card, suspended = true) != null) study.drop(card) else study.fail(book.error) } },
                MenuItem(stringResource(R.string.delete), R.drawable.ic_delete, destructive = true) { deleting = true }), stringResource(R.string.card_actions), enabled = !study.saving) {
                DropdownMenuItem({ Text(stringResource(if (card.page == null) R.string.read_after_answer else R.string.play_automatically)) }, { book.playAutomatically(!book.autoplay) },
                    leadingIcon = { Checkbox(book.autoplay, null) })
            }
        }, bottom = { if (card != null || study.error != null) BottomSurface { StudyActions(study, card, book, ::rate) } }) {
            when {
                card != null -> key(card.id) {
                    if (card.page != null) ImportedSide(book, card.note, card.page, study.revealed)
                    else key(study.revealed) { CardColumn { if (study.revealed) Answer(book, study, card) else Question(study, card.note.content) } }
                }
                study.finished -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    EmptyPlace(R.drawable.ic_fixed, stringResource(R.string.done_for_today),
                        if (study.answered > 0) stringResource(R.string.answers_in_session, study.answered) else stringResource(R.string.nothing_waits)) { StudyAction(stringResource(R.string.back_to_deck), close) }
                }
                study.error == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
    if (deleting && card != null) DeleteCardDialog({ deleting = false }) {
        deleting = false
        book.run { if (book.delete(card)) study.drop(card) else study.fail(book.error) }
    }
}

@Composable
private fun CardColumn(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(20.dp), Arrangement.spacedBy(20.dp), content = content)
}

@Composable
private fun Question(study: PhraseStudy, content: PhraseContent) {
    var hint by remember { mutableStateOf(false) }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val parts = content.question
    if (parts == null) {
        Text(stringResource(R.string.how_in_german), color = secondary)
        return Text(content.meaning, style = MaterialTheme.typography.headlineSmall)
    }
    Text(buildAnnotatedString {
        append(parts.before)
        // One width for every answer, so the gap does not give away its length.
        withStyle(SpanStyle(background = MaterialTheme.colorScheme.primaryContainer)) { append("\u00A0\u00A0\u00A0\u00A0…\u00A0\u00A0\u00A0\u00A0") }
        append(parts.after)
    }, Modifier.semantics { contentDescription = "${parts.before} … ${parts.after}" }, style = MaterialTheme.typography.headlineSmall.copy(localeList = german))
    val translation = content.examples.first().getString("translation")
    if (translation.isNotEmpty()) {
        if (hint) Text(translation, color = secondary)
        else TextButton({ hint = true }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(end = 12.dp)) {
            Icon(painterResource(R.drawable.ic_hint), null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.show_translation))
        }
    }
    if (content.options.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (option in content.options) OutlinedButton({ study.reveal(option) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface)) { German(option, style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun Answer(book: PhraseBook, study: PhraseStudy, card: PhraseCard) {
    study.chosen?.let { chosen ->
        val style = MaterialTheme.typography.titleMedium
        if (chosen == card.note.content.answer) StatusLabel(R.drawable.ic_fixed, stringResource(R.string.correct), MaterialTheme.colorScheme.primary, style = style)
        else StatusLabel(R.drawable.ic_mistake, stringResource(R.string.your_answer, chosen), MaterialTheme.colorScheme.error, style = style)
    }
    CardParts(book, card.note)
}

@Composable
private fun StudyActions(study: PhraseStudy, card: PhraseCard?, book: PhraseBook, rate: (Rating) -> Unit) {
    study.error?.let {
        StudyNotice(it, error = true)
        StudyAction(stringResource(R.string.retry), { book.run { study.resume() } }, primary = false)
    }
    if (card == null) return
    if (!study.revealed) return StudyAction(stringResource(R.string.show_answer), { study.reveal() }, primary = card.note.content.options.isEmpty(), modifier = Modifier.fillMaxWidth())
    if (!book.explained) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.how_well), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.how_well_text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    for (row in Rating.entries.chunked(if (LocalDensity.current.fontScale < 1.6f) 4 else 2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        for (rating in row) AnswerButton(stringResource(rating.label), card.answers[rating.value]?.let { interval(it) }.orEmpty(), rating == study.suggested, !study.saving, Modifier.weight(1f)) { rate(rating) }
    }
}

@Composable
private fun AnswerButton(title: String, time: String, suggested: Boolean, enabled: Boolean, modifier: Modifier, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Button(action, modifier.heightIn(min = 56.dp), enabled, MaterialTheme.shapes.medium,
        if (suggested) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(colors.surface, colors.primary),
        border = if (suggested) null else BorderStroke(1.dp, colors.outlineVariant), contentPadding = PaddingValues(4.dp, 6.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, maxLines = 1, autoSize = TextAutoSize.StepBased(9.sp, 15.sp), fontWeight = FontWeight.SemiBold)
            if (time.isNotEmpty()) Text(time, maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 13.sp))
        }
    }
}

// The card

/** A generated card to read, for example right after it was written. */
@Composable
fun CardAnswer(book: PhraseBook, note: Note) {
    DisposableEffect(note.id) { onDispose { book.silence() } }
    Column {
        Box(Modifier.weight(1f)) { CardColumn { CardParts(book, note) } }
        ErrorBanner(book.error)
    }
}

/** Everything the card says. Parts without content are left out. */
@Composable
private fun CardParts(book: PhraseBook, note: Note) = SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
    val content = note.content
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val type = MaterialTheme.typography
    val question = content.question
    question?.let { parts ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val mark = SpanStyle(fontWeight = FontWeight.Bold, background = MaterialTheme.colorScheme.primaryContainer)
            SpokenText(book, note, content.examples.first().getString("text"), type.headlineSmall, buildAnnotatedString { append(parts.before); withStyle(mark) { append(parts.answer) }; append(parts.after) })
            Text(content.examples.first().getString("translation"), color = secondary)
        }
    }
    ContentCard {
        SpokenText(book, note, content.phrase, type.titleLarge.copy(fontWeight = FontWeight.Bold))
        Text(content.meaning)
        content.pattern?.let { German(it, style = type.titleSmall) }
        content.forms?.let { German(it, style = type.bodyMedium) }
        content.level?.let { Text(stringResource(R.string.level_about, it), color = secondary, style = type.bodySmall) }
        if (content.usage.isNotEmpty()) Text(content.usage, color = secondary)
    }
    for (example in if (question == null) content.examples else content.examples.drop(1)) Sentence(book, note, example.getString("text"), example.getString("translation"))
    content.colloquial?.let { Part(stringResource(R.string.in_conversation)) {
        SpokenText(book, note, it.getString("text"), type.titleMedium)
        Text(it.getString("note"), color = secondary)
    } }
    content.mistake?.let { Part(stringResource(R.string.common_mistake)) {
        for ((icon, label, text) in listOf(Triple(R.drawable.ic_mistake, R.string.wrong, it.getString("wrong")), Triple(R.drawable.ic_fixed, R.string.correct, it.getString("right"))))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(icon), stringResource(label), Modifier.size(24.dp), if (icon == R.drawable.ic_fixed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                German(text)
            }
        Text(it.getString("why"), color = secondary)
    } }
    if (content.related.isNotEmpty()) Part(stringResource(R.string.other_uses)) {
        for (related in content.related) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            German(related.getString("phrase"), style = type.titleMedium)
            Text(related.getString("meaning"), color = secondary)
            Sentence(book, note, related.getString("example"), related.getString("translation"))
        }
    }
    if (note.generated) StatusLabel(R.drawable.ic_ai, stringResource(R.string.written_by_ai), secondary, style = type.bodySmall)
} }

@Composable
private fun Sentence(book: PhraseBook, note: Note, text: String, translation: String) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SpokenText(book, note, text)
    if (translation.isNotEmpty()) Text(translation, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Part(title: String, content: @Composable ColumnScope.() -> Unit) = ContentCard {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    content()
}

/** A German text with a button that reads it aloud. Only a recording of the server needs the consent. */
@Composable
private fun SpokenText(book: PhraseBook, note: Note, text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, shown: AnnotatedString = AnnotatedString(text)) = Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val play: () -> Unit = { scope.launch { book.speak(text, note) } }
    Text(shown, Modifier.weight(1f).padding(top = 8.dp), style = style.copy(localeList = german))
    IconButton({ if (book.consent || text !in note.audio) play() else asking = true }) { Icon(painterResource(R.drawable.ic_volume), stringResource(R.string.listen), tint = MaterialTheme.colorScheme.primary) }
    if (asking) ConsentDialog(stringResource(R.string.send_phrases_title), stringResource(R.string.send_phrases_text), { asking = false }) { asking = false; book.allow(true); play() }
}

/** A card opened from its deck. */
@Composable
fun CardScreen(store: Store, place: PhrasePlace, deck: DeckState, card: PhraseCard) {
    val book = store.phrases
    var deleting by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    fun change(to: String? = null, suspended: Boolean? = null) = book.run {
        book.move(card, to, suspended)?.let { moved -> if (place.card?.id == moved.id) place.card = moved; deck.reload() }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 1100.dp).fillMaxWidth().padding(20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ place.card = null }, Modifier.offset(x = (-12).dp)) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(stringResource(R.string.card), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            if (card.page == null) IconButton({ place.open(PhrasePlace.Editing(card.note) { note -> place.card = card.with(note); book.run { deck.reload() } }) }) {
                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.edit))
            }
            MoreMenu(listOfNotNull(if (book.decks.orEmpty().size < 2) null else MenuItem(stringResource(R.string.move_to_deck), R.drawable.ic_folder) { moving = true },
                MenuItem(stringResource(if (card.suspended) R.string.resume else R.string.pause_card), if (card.suspended) R.drawable.ic_play else R.drawable.ic_pause) { change(suspended = !card.suspended) },
                MenuItem(stringResource(R.string.delete), R.drawable.ic_delete, destructive = true) { deleting = true }), stringResource(R.string.card_actions))
        }
        Box(Modifier.weight(1f)) { if (card.page != null) ImportedSide(book, card.note, card.page, answer = true) else CardColumn { CardParts(book, card.note) } }
        ErrorBanner(book.error)
    }
    DisposableEffect(card.id) { onDispose { book.silence() } }
    if (deleting) DeleteCardDialog({ deleting = false }) {
        deleting = false
        book.run { if (book.delete(card)) { if (place.card?.id == card.id) place.card = null; deck.reload() } }
    }
    if (moving) DeckChoice(book, card.deck, { moving = false }) { moving = false; change(to = it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckChoice(book: PhraseBook, current: String, dismiss: () -> Unit, choose: (String) -> Unit) = ModalBottomSheet(dismiss) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp, 0.dp, 24.dp, 24.dp), Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.move_to_deck), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        StudyCard {
            for ((deck, depth) in book.tree) if (deck.id != current) StudyRow(deck.name, Modifier.clickable(role = Role.Button) { choose(deck.id) }.padding(start = (depth * 16).coerceAtMost(96).dp), R.drawable.ic_folder)
        }
    }
}

// Editing

@Composable
fun NoteEditor(store: Store, place: PhrasePlace, cover: PhrasePlace.Editing) {
    val book = store.phrases
    val note = cover.note
    var content by remember { mutableStateOf(note.content) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun save() {
        busy = true
        problem = null
        scope.launch {
            try { cover.saved(book.edit(note, content)); place.close(cover) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { problem = book.message(failure) } finally { busy = false }
        }
    }
    @Composable fun Field(label: Int, vararg path: Any, optional: Boolean = false) = OutlinedTextField(content.get(*path), { problem = null; content = content.with(it, *path, optional = optional) }, Modifier.fillMaxWidth(), !busy,
        label = { Text(stringResource(label)) })
    CoverScreen(stringResource(R.string.card), { if (content == note.content) place.close(cover) else leaving = true }, closable = !busy, busy = busy,
        actions = { TextButton(::save, enabled = !busy && content != note.content) { Text(stringResource(R.string.save)) } }, bottom = { Column(Modifier.imePadding()) { ErrorBanner(problem) } }) {
        CardColumn {
            Group(null) {
                Field(R.string.field_phrase, "phrase")
                Field(R.string.field_pattern, "pattern", optional = true)
                Field(R.string.field_meaning, "meaning")
                Field(R.string.field_usage, "usage")
                ChoiceField(stringResource(R.string.field_level), listOf("" to stringResource(R.string.not_set)) + PhraseContent.levels.map { it to it }, content.level.orEmpty(), !busy) { content = content.with(it, "level", optional = true) }
            }
            for (index in content.examples.indices) Group(if (index == 0) R.string.first_example else R.string.example) {
                Field(R.string.field_sentence, "examples", index, "text")
                Field(R.string.field_translation, "examples", index, "translation")
                if (index == 0) Field(R.string.field_gap, "gap", "answer")
            }
            Group(R.string.in_conversation) {
                Field(R.string.field_phrase, "colloquial", "text")
                Field(R.string.field_note, "colloquial", "note")
            }
            Group(R.string.common_mistake) {
                Field(R.string.wrong, "mistake", "wrong")
                Field(R.string.correct, "mistake", "right")
                Field(R.string.field_explanation, "mistake", "why")
            }
            for (index in content.related.indices) Group(R.string.other_uses) {
                Field(R.string.field_phrase, "related", index, "phrase")
                Field(R.string.field_meaning, "related", index, "meaning")
                Field(R.string.field_sentence, "related", index, "example")
                Field(R.string.field_translation, "related", index, "translation")
            }
            Text(stringResource(R.string.clear_part), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ place.close(cover) }) { Text(stringResource(R.string.discard_changes), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.keep_editing)) } }, text = { Text(stringResource(R.string.unsaved_changes)) })
}

@Composable
private fun Group(title: Int?, content: @Composable ColumnScope.() -> Unit) = ContentCard {
    title?.let { Text(stringResource(it), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
    content()
}
