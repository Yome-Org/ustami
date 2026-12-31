package org.ustami.android

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.OffsetDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the learner is among the phrases. It outlives the tab, so an attempt that covers it gives the same place back. */
class PhrasePlace {
    val decks = LazyListState()
    var deck by mutableStateOf<DeckState?>(null)
    var card by mutableStateOf<PhraseCard?>(null)
    /** The history this place belongs to. */
    var era = 0
    /** Screens over the tabs, the latest one on top. */
    var covers by mutableStateOf<List<Cover>>(emptyList()); private set

    sealed interface Cover
    class Studying(val study: PhraseStudy) : Cover
    class Adding(val deck: String?) : Cover
    class Editing(val note: Note, val saved: (Note) -> Unit) : Cover

    fun open(cover: Cover) { covers = covers + cover }
    fun close(cover: Cover) { covers = covers - cover }
    fun home() { card = null; deck = null }
    /** The decks belong to another history now, or the session has ended. */
    fun clear() { home(); covers = emptyList() }
}

/** The cards of one deck and its subdecks, as far as they are loaded. */
class DeckState(val id: String, private val book: PhraseBook) {
    val list = LazyListState()
    var cards by mutableStateOf<List<PhraseCard>>(emptyList()); private set
    var next by mutableStateOf<Int?>(null); private set
    var loaded by mutableStateOf(false); private set
    var query by mutableStateOf("")
    val deck get() = book.decks?.find { it.id == id }

    suspend fun reload() {
        // A deck that was deleted while another tab was in front has nothing to load before it closes.
        if (deck == null) return
        val asked = query
        try {
            val page = book.cards(id, asked, 0)
            if (asked != query) return
            cards = page.cards
            next = page.next
            loaded = true
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { if (deck != null) book.show(failure) }
    }

    suspend fun more() {
        val offset = next ?: return
        val asked = query
        try {
            val page = book.cards(id, asked, offset)
            if (asked != query || next != offset) return
            val known = cards.map { it.id }.toSet()
            cards = cards + page.cards.filter { it.id !in known }
            next = page.next
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            // Without this the row would ask again and again.
            next = null
            book.show(failure)
        }
    }
}

/** What covers the tabs. */
@Composable
fun PhraseCover(store: Store, place: PhrasePlace, cover: PhrasePlace.Cover) = when (cover) {
    is PhrasePlace.Studying -> StudyScreen(store, place, cover)
    is PhrasePlace.Adding -> AddPhrasesScreen(store, place, cover)
    is PhrasePlace.Editing -> NoteEditor(store, place, cover)
}

/** The decks, one deck or one card. */
@Composable
fun PhrasesTab(store: Store, place: PhrasePlace) {
    val book = store.phrases
    // Also after the history was deleted or a session began.
    LaunchedEffect(book.decks == null) { if (book.decks == null) book.run { book.load() } }
    val deck = place.deck
    // The deck was deleted, or the decks belong to another history now.
    LaunchedEffect(deck, book.decks) { if (deck != null && book.decks != null && deck.deck == null) place.home() }
    BackHandler(deck != null) { if (place.card != null) place.card = null else place.deck = null }
    AnimatedContent(deck to place.card, contentKey = { (deck, card) -> deck?.id to card?.id },
        transitionSpec = { fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(60)) }, label = "phrases") { (deck, card) ->
        when {
            deck != null && card != null -> CardScreen(store, place, deck, card)
            deck != null -> DeckScreen(store, place, deck)
            else -> DecksScreen(store, place)
        }
    }
}

// Shared parts

class MenuItem(val label: String, @param:DrawableRes val icon: Int, val destructive: Boolean = false, val action: () -> Unit)

@Composable
fun MoreMenu(items: List<MenuItem>, label: String = stringResource(R.string.more_options), enabled: Boolean = true, first: @Composable ColumnScope.(() -> Unit) -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, enabled = enabled) { Icon(painterResource(R.drawable.ic_more), label) }
        DropdownMenu(open, { open = false }) {
            first { open = false }
            for (item in items) {
                val color = if (item.destructive) MaterialTheme.colorScheme.error else Color.Unspecified
                DropdownMenuItem({ Text(item.label, color = color) }, { open = false; item.action() },
                    leadingIcon = { Icon(painterResource(item.icon), null, tint = if (item.destructive) color else LocalContentColor.current) })
            }
        }
    }
}

/** A list with its title and actions like the other tabs, and the error of the last action under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhraseList(book: PhraseBook, title: String, list: LazyListState, refresh: (suspend () -> Unit)?, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit, content: LazyListScope.() -> Unit) = Column {
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(refreshing, { if (refresh != null) scope.launch { refreshing = true; try { refresh() } finally { refreshing = false } } }, Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Row(Modifier.widthIn(max = 1100.dp).fillMaxWidth().padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (back != null) IconButton(back, Modifier.offset(x = (-12).dp)) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = if (back == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall)
                    actions()
                }
            }
            content()
        }
    }
    ErrorBanner(book.error)
}

/** One row of a long list that looks like a card with rows. */
@Composable
private fun ListRow(index: Int, last: Int, content: @Composable () -> Unit) {
    val corner = MaterialTheme.shapes.medium
    val none = CornerSize(0.dp)
    val shape = corner.copy(topStart = if (index == 0) corner.topStart else none, topEnd = if (index == 0) corner.topEnd else none,
        bottomStart = if (index == last) corner.bottomStart else none, bottomEnd = if (index == last) corner.bottomEnd else none)
    Surface(Modifier.widthIn(max = 1100.dp).fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.padding(top = if (index == 0) 4.dp else 0.dp, bottom = if (index == last) 4.dp else 0.dp)) { content() }
    }
}

/** What an empty place is for, in the middle of the page. */
@Composable
fun EmptyPlace(@DrawableRes icon: Int, title: String, text: String?, modifier: Modifier = Modifier, actions: @Composable ColumnScope.() -> Unit) =
    Column(modifier.widthIn(max = 480.dp).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Icon(painterResource(icon), null, Modifier.size(48.dp), MaterialTheme.colorScheme.primary)
        Text(title, Modifier.semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        text?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        actions()
    }

/** A whole screen over the tabs with a close button in the title bar. The content scrolls by itself. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverScreen(title: String, close: () -> Unit, closable: Boolean = true, @DrawableRes icon: Int = R.drawable.ic_close, busy: Boolean = false,
                actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    BackHandler { if (closable) close() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets.safeDrawing, topBar = {
        Box {
            CenterAlignedTopAppBar({ Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium.tabular) }, navigationIcon = {
                IconButton(close, enabled = closable) { Icon(painterResource(icon), stringResource(if (icon == R.drawable.ic_close) R.string.close else R.string.back)) }
            }, actions = actions, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter))
        }
    }, bottomBar = bottom) { padding -> Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) { content() } }
}

private val german = LocaleList("de")
/** German text, so that TalkBack reads it with a German voice. */
@Composable
fun German(text: String, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color, style = style.copy(localeList = german), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

/** A choice that opens a menu, with its label over the value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ChoiceField(label: String, options: List<Pair<T, String>>, chosen: T, enabled: Boolean = true, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { if (enabled) open = it }) {
        OutlinedTextField(options.find { it.first == chosen }?.second ?: stringResource(R.string.choose), {}, Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
            enabled, readOnly = true, label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) }, singleLine = true)
        ExposedDropdownMenu(open, { open = false }) {
            for ((value, name) in options) DropdownMenuItem({ Text(name) }, { open = false; choose(value) }, Modifier.semantics { selected = value == chosen },
                trailingIcon = { if (value == chosen) Icon(painterResource(R.drawable.ic_fixed), null) })
        }
    }
}

// Decks

@Composable
private fun countsText(counts: DeckCounts): String = when {
    counts.total == 0 -> stringResource(R.string.no_cards_yet)
    counts.waiting == 0 -> stringResource(R.string.done_for_today)
    else -> listOfNotNull(if (counts.repeat > 0) stringResource(R.string.to_repeat_count, counts.repeat) else null,
        if (counts.new > 0) stringResource(R.string.new_count, counts.new) else null).joinToString(" · ")
}

/** The learner's decks with what waits in them today. */
@Composable
private fun DecksScreen(store: Store, place: PhrasePlace) {
    val book = store.phrases
    val decks = book.decks
    var form by remember { mutableStateOf<DeckForm?>(null) }
    var importing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val tree = remember(decks) { book.tree }
    PhraseList(book, stringResource(R.string.tab_phrases), place.decks, book::load, actions = {
        if (decks != null) {
            MoreMenu(listOfNotNull(MenuItem(stringResource(R.string.new_deck), R.drawable.ic_new_folder) { form = DeckForm() },
                MenuItem(stringResource(R.string.import_anki), R.drawable.ic_import) { importing = true },
                if (decks.isEmpty()) null else MenuItem(stringResource(R.string.export_everything), R.drawable.ic_export) { exporting = true }))
            IconButton({ place.open(PhrasePlace.Adding(null)) }) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_phrases)) }
        }
    }) {
        when {
            decks == null -> item {
                if (book.loading || book.error == null) Box(Modifier.fillParentMaxHeight(0.6f), Alignment.Center) { CircularProgressIndicator() }
                else EmptyPlace(R.drawable.ic_mistake, stringResource(R.string.decks_failed), null, Modifier.padding(top = 48.dp)) { StudyAction(stringResource(R.string.retry), { book.run { book.load() } }, primary = false) }
            }
            decks.isEmpty() -> item {
                EmptyPlace(R.drawable.ic_cards, stringResource(R.string.phrases_empty), stringResource(R.string.phrases_empty_text), Modifier.padding(top = 48.dp)) {
                    // The icon in the title has the same name, so only one of them is read in a row.
                    StudyAction(stringResource(R.string.add_phrases), { place.open(PhrasePlace.Adding(null)) })
                    TextButton({ importing = true }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.import_anki)) }
                }
            }
            else -> itemsIndexed(tree, { _, (deck, _) -> deck.id }) { index, (deck, depth) ->
                ListRow(index, tree.lastIndex) {
                    StudyRow(deck.name, Modifier.clickable(role = Role.Button) { place.deck = DeckState(deck.id, book) }.padding(start = (depth * 16).coerceAtMost(96).dp), detail = deck.counts?.let { countsText(it) })
                }
            }
        }
    }
    form?.let { DeckSheet(book, it) { form = null } }
    if (importing) ImportSheet(book) { importing = false }
    if (exporting) ExportSheet(book, null) { exporting = false }
}

/** The cards of one deck and its subdecks, and the way into studying. */
@Composable
private fun DeckScreen(store: Store, place: PhrasePlace, state: DeckState) {
    val book = store.phrases
    val deck = state.deck
    var form by remember { mutableStateOf<DeckForm?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PhraseCard?>(null) }
    // Typing asks once it pauses. Closing a screen over the tabs asks again, because it may have changed the cards.
    var asked by remember { mutableStateOf(state.query) }
    LaunchedEffect(state.query, place.covers.isEmpty()) {
        if (state.query != asked) delay(300)
        asked = state.query
        state.reload()
    }
    PhraseList(book, deck?.name.orEmpty(), state.list, { book.load(); state.reload() }, back = { place.deck = null }, actions = {
        MoreMenu(listOf(MenuItem(stringResource(R.string.deck_settings), R.drawable.ic_settings) { form = deck?.let(::DeckForm) },
            MenuItem(stringResource(R.string.new_subdeck), R.drawable.ic_new_folder) { form = DeckForm(state.id) },
            MenuItem(stringResource(R.string.export_deck), R.drawable.ic_export) { exporting = true },
            MenuItem(stringResource(R.string.delete_deck), R.drawable.ic_delete, destructive = true) { deleting = true }))
        IconButton({ place.open(PhrasePlace.Adding(state.id)) }) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_phrases)) }
    }) {
        val counts = deck?.counts
        if (counts != null && state.query.isEmpty()) item {
            ContentCard(Modifier.widthIn(max = 1100.dp)) {
                Text(countsText(counts), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (counts.waiting > 0) StudyAction(stringResource(R.string.study), { place.open(PhrasePlace.Studying(PhraseStudy(deck, book))) })
                else if (counts.total == 0) StudyAction(stringResource(R.string.add_phrases), { place.open(PhrasePlace.Adding(state.id)) })
            }
        }
        if (state.cards.isNotEmpty() || state.query.isNotEmpty()) item {
            OutlinedTextField(state.query, { state.query = it }, Modifier.widthIn(max = 1100.dp).fillMaxWidth().padding(top = 16.dp, bottom = 16.dp), singleLine = true,
                label = { Text(stringResource(R.string.search_cards)) }, leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                trailingIcon = if (state.query.isEmpty()) null else { { IconButton({ state.query = "" }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search)) } } })
        }
        if (state.cards.isEmpty() && state.loaded && state.query.isNotEmpty()) item {
            Text(stringResource(R.string.nothing_found), Modifier.padding(24.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(state.cards, { _, card -> card.id }) { index, card ->
            ListRow(index, state.cards.lastIndex) {
                DeletableRow(true, { removing = card }, listOf(MenuItem(stringResource(if (card.suspended) R.string.resume else R.string.pause_card), if (card.suspended) R.drawable.ic_play else R.drawable.ic_pause) {
                    book.run { book.move(card, suspended = !card.suspended); state.reload() }
                })) {
                    StudyRow(card.title.ifEmpty { "…" }, Modifier.clickable(role = Role.Button) { book.error = null; place.card = card }, detail = card.page?.subtitle?.ifEmpty { null } ?: card.note.content.meaning.ifEmpty { null }) {
                        Text(status(card), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (state.next != null) item(key = "more") {
            CircularProgressIndicator(Modifier.padding(16.dp))
            LaunchedEffect(state.next) { state.more() }
        }
    }
    form?.let { DeckSheet(book, it) { form = null } }
    if (exporting) ExportSheet(book, deck) { exporting = false }
    if (deleting) ConfirmDeletion(stringResource(R.string.delete_deck_title), stringResource(R.string.delete_deck_text), stringResource(R.string.delete_deck), { deleting = false }) {
        deleting = false
        deck?.let { book.run { book.delete(it) } }
    }
    removing?.let { card -> DeleteCardDialog({ removing = null }) { removing = null; book.run { if (book.delete(card)) state.reload() } } }
}

@Composable
fun DeleteCardDialog(dismiss: () -> Unit, delete: () -> Unit) =
    ConfirmDeletion(stringResource(R.string.delete_card_title), stringResource(R.string.delete_card_text), stringResource(R.string.delete), dismiss, delete)

@Composable
private fun status(card: PhraseCard): String {
    // Read so that the text follows a new language.
    LocalConfiguration.current
    val due = card.due?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
    val now = System.currentTimeMillis()
    return when {
        card.suspended -> stringResource(R.string.card_paused)
        card.state == "new" || due == null -> stringResource(R.string.card_new)
        due <= now -> stringResource(R.string.card_to_repeat)
        else -> DateUtils.getRelativeTimeSpanString(due, now, DateUtils.MINUTE_IN_MILLIS).toString()
    }
}

// Deck settings

class DeckForm private constructor(val id: String, val known: Boolean, val name: String, val parent: String?, val newPerDay: Int, val reviewsPerDay: Int) {
    constructor(parent: String? = null) : this(PhraseBook.newId(), false, "", parent, 20, 200)
    constructor(deck: Deck) : this(deck.id, true, deck.name, deck.parent, deck.newPerDay, deck.reviewsPerDay)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckSheet(book: PhraseBook, form: DeckForm, dismiss: () -> Unit) {
    var name by remember { mutableStateOf(form.name) }
    var parent by remember { mutableStateOf(form.parent) }
    var newPerDay by remember { mutableIntStateOf(form.newPerDay) }
    var reviewsPerDay by remember { mutableIntStateOf(form.reviewsPerDay) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val family = remember(book.decks) { book.family(form.id) }
    fun save() {
        busy = true
        problem = null
        scope.launch {
            try { book.save(form.id, name.trim(), parent, newPerDay, reviewsPerDay); dismiss() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { problem = book.message(failure) } finally { busy = false }
        }
    }
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || !busy })) {
        SheetContent(stringResource(if (form.known) R.string.deck_settings else if (form.parent == null) R.string.new_deck else R.string.new_subdeck), stringResource(R.string.deck_limits_note)) {
            OutlinedTextField(name, { name = it; problem = null }, Modifier.fillMaxWidth(), !busy, label = { Text(stringResource(R.string.deck_name)) }, isError = name.trim().length > 100, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            ChoiceField(stringResource(R.string.deck_inside), listOf<Pair<String?, String>>(null to stringResource(R.string.deck_no_parent)) + book.tree.filter { it.first.id !in family }.map { it.first.id to it.first.name },
                parent, !busy) { parent = it }
            Limit(stringResource(R.string.new_per_day), newPerDay, 5, !busy) { newPerDay = it }
            Limit(stringResource(R.string.reviews_per_day), reviewsPerDay, 25, !busy) { reviewsPerDay = it }
            Problem(problem)
            Button(::save, Modifier.fillMaxWidth().heightIn(min = 52.dp), !busy && name.isNotBlank() && name.trim().length <= 100) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.save))
            }
        }
    }
}

@Composable
fun Problem(text: String?) { text?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }

@Composable
private fun Limit(label: String, value: Int, step: Int, enabled: Boolean, change: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f))
    IconButton({ change((value - step).coerceAtLeast(0)) }, enabled = enabled && value > 0) { Icon(painterResource(R.drawable.ic_remove), "$label: ${stringResource(R.string.less)}") }
    Text("$value", Modifier.widthIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge.tabular)
    IconButton({ change((value + step).coerceAtMost(9_999)) }, enabled = enabled && value < 9_999) { Icon(painterResource(R.drawable.ic_add), "$label: ${stringResource(R.string.more)}") }
}

// Entering phrases

/** One field, more with the plus. The return key and pasted lists open further fields. */
@Composable
fun AddPhrasesScreen(store: Store, place: PhrasePlace, cover: PhrasePlace.Adding) {
    val book = store.phrases
    var created by remember { mutableStateOf<CreatedCards?>(null) }
    var read by remember { mutableStateOf<Note?>(null) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(Unit) { book.error = null }
    val shown = created
    val note = read
    val close = { place.close(cover) }
    when {
        note != null -> CoverScreen(note.content.phrase, { read = null; book.silence() }, icon = R.drawable.ic_back) { CardAnswer(book, note) }
        shown != null -> CoverScreen(stringResource(if (shown.notes.isEmpty()) R.string.new_phrases else R.string.new_cards_ready), close,
            actions = { TextButton(close) { Text(stringResource(R.string.done)) } }) { CreatedList(shown, { read = it }) { created = null } }
        else -> CoverScreen(stringResource(R.string.new_phrases), close, closable = !book.creating, busy = book.creating) {
            PhraseForm(book, cover.deck) { result -> haptics.performHapticFeedback(HapticFeedbackType.Confirm); created = result }
        }
    }
}

@Composable
private fun FormColumn(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(20.dp, 12.dp, 20.dp, 24.dp), Arrangement.spacedBy(16.dp), content = content)
}

@Composable
private fun PhraseForm(book: PhraseBook, start: String?, done: (CreatedCards) -> Unit) {
    val entry = book.entry
    var deck by remember { mutableStateOf(start) }
    val target = deck ?: book.tree.firstOrNull()?.first?.id
    // How many pasted lines did not fit.
    var left by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf<String?>(entry.lines.last().id) }
    var asking by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val enabled = !book.creating
    fun create() {
        focus.clearFocus()
        left = 0
        scope.launch { book.createCards(target)?.let(done) }
    }
    FormColumn {
        for (line in entry.lines) key(line.id) {
            val requester = remember { FocusRequester() }
            LaunchedEffect(focused) { if (focused == line.id) { requester.requestFocus(); focused = null } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(line.text, { text ->
                    val next = book.entry.with(line.id, text)
                    val split = next.split(line.id)
                    book.entry = split?.entry ?: next
                    if (split != null) { left = split.left; focused = split.next }
                }, Modifier.weight(1f).focusRequester(requester), enabled, label = { Text(stringResource(R.string.german_phrase)) }, placeholder = { Text("warten auf") }, isError = line.text.trim().length > PhraseEntry.MAX_LENGTH,
                    // The keyboard may offer German words, but it must not replace them with words of another language.
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, hintLocales = german))
                if (entry.lines.size > 1) IconButton({ book.entry = PhraseEntry(entry.lines - line) }, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.remove_field), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (entry.lines.size < PhraseEntry.MAX_LINES) StudyAction(stringResource(R.string.another_phrase), {
            val line = PhraseEntry.Line()
            book.entry = PhraseEntry(entry.lines + line)
            focused = line.id
        }, enabled, primary = false, icon = R.drawable.ic_add)
        val small = MaterialTheme.typography.bodySmall
        when {
            entry.tooLong -> Text(stringResource(R.string.phrase_too_long, PhraseEntry.MAX_LENGTH), color = MaterialTheme.colorScheme.error, style = small)
            left > 0 -> Text(stringResource(R.string.phrases_left_out, PhraseEntry.MAX_LINES, left), color = MaterialTheme.colorScheme.tertiary, style = small)
            else -> Text(stringResource(R.string.paste_list), color = MaterialTheme.colorScheme.onSurfaceVariant, style = small)
        }
        val tree = book.tree
        if (tree.size > 1) ChoiceField(stringResource(R.string.deck), tree.map { it.first.id to it.first.name }, target, enabled) { deck = it }
        ChoiceField(stringResource(R.string.translations_in), CardLanguage.all.map { it to CardLanguage.name(it) }, book.language, enabled) { it?.let(book::choose) }
        if (book.language == null) Text(stringResource(R.string.translations_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = small)
        book.error?.let { StudyNotice(it, error = true) }
        Button({ if (book.consent) create() else asking = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled && entry.phrases.isNotEmpty() && !entry.tooLong && book.language != null) {
            Text(stringResource(if (book.creating) R.string.writing_cards else R.string.create_cards))
        }
        if (book.creating) Text(stringResource(R.string.writing_cards_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = small)
    }
    if (asking) ConsentDialog(stringResource(R.string.send_phrases_title), stringResource(R.string.send_phrases_text), { asking = false }) { asking = false; book.allow(true); create() }
}

/** What came out of the request. The learner reads the cards before studying them, because a model wrote them. */
@Composable
private fun CreatedList(created: CreatedCards, read: (Note) -> Unit, again: () -> Unit) = FormColumn {
    if (created.notes.isNotEmpty()) StudyGroup(null, stringResource(R.string.new_cards_note)) {
        for (note in created.notes) StudyRow(note.content.phrase, Modifier.clickable(role = Role.Button) { read(note) }, detail = note.content.meaning, end = R.drawable.ic_next)
    }
    if (created.rejected.isNotEmpty()) StudyGroup(stringResource(R.string.no_card_for), stringResource(R.string.no_card_note)) { for (phrase in created.rejected) StudyRow(phrase) }
    StudyAction(stringResource(if (created.rejected.isEmpty()) R.string.add_more else R.string.correct_and_add), again, primary = false)
}
