package org.ustami.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// What the server sends

/** What waits today with the subdecks. [total] ignores the daily limits. */
class DeckCounts(json: JSONObject) {
    val new = json.getInt("new")
    val repeat = json.getInt("learning") + json.getInt("review")
    val total = json.getInt("total")
    val waiting get() = new + repeat
}

class Deck(json: JSONObject) {
    val id: String = json.getString("id")
    val parent = json.text("parent")
    val name: String = json.getString("name")
    val newPerDay = json.getInt("new_per_day")
    val reviewsPerDay = json.getInt("reviews_per_day")
    /** Absent in the answer to a change. */
    val counts = json.optJSONObject("counts")?.let(::DeckCounts)
}

class Note(json: JSONObject) {
    val id: String = json.getString("id")
    /** Empty in an imported note. Its cards are shown by their page. */
    val content = PhraseContent(json.optJSONObject("content") ?: JSONObject())
    val generated = json.getBoolean("generated")
    /** The addresses of the recordings by their text. */
    val audio = objects(json.getJSONArray("audio")).associate { it.getString("text") to it.getString("path") }
}

class PhraseCard private constructor(private val json: JSONObject, val note: Note) {
    constructor(json: JSONObject) : this(json, Note(json.getJSONObject("note")))

    val id: String = json.getString("id")
    val deck: String = json.getString("deck")
    /** Only a card from an Anki deck has it. */
    val page = json.optJSONObject("page")?.let(::CardPage)
    val state: String = json.getString("state")
    val due = json.text("due")
    val reps = json.getInt("reps")
    val suspended = json.getBoolean("suspended")
    /** What each answer would do. Only the cards of a study queue have it. */
    val answers = objects(json.optJSONArray("answers")).associateBy { it.getInt("rating") }
    val title get() = page?.title ?: note.content.phrase

    fun with(note: Note) = PhraseCard(json, note)
}

/**
 * The German parts and their explanations in the card language. After an edit it is sent back whole, also with parts
 * that this version of the app does not know.
 */
class PhraseContent(private val json: JSONObject) {
    val phrase get() = this["phrase"]
    val meaning get() = this["meaning"]
    val usage get() = this["usage"]
    val pattern get() = this["pattern"].ifEmpty { null }
    val level get() = this["level"].ifEmpty { null }
    val examples get() = objects(json.optJSONArray("examples"))
    val related get() = objects(json.optJSONArray("related"))
    val mistake: JSONObject? get() = json.optJSONObject("mistake")
    val colloquial: JSONObject? get() = json.optJSONObject("colloquial")
    val forms get() = json.optJSONObject("forms")?.let { forms -> listOfNotNull(forms.text("present"), forms.text("past"), forms.text("perfect")).joinToString(" · ") }
    /** The word in the gap, or null without one. */
    val answer get() = json.optJSONObject("gap")?.text("answer")
    val options get() = strings(json.optJSONObject("gap")?.optJSONArray("options"))

    class Question(val before: String, val answer: String, val after: String)
    /** The first example around its gap. Without it the card asks by the meaning. */
    val question: Question? get() {
        val text = examples.firstOrNull()?.getString("text") ?: return null
        val found = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(answer ?: return null)}(?![\\p{L}\\p{N}])").find(text) ?: return null
        return Question(text.substring(0, found.range.first), found.value, text.substring(found.range.last + 1))
    }
    /** What is read aloud after the answer. */
    val spoken: String get() = if (question == null) phrase else examples.first().getString("text")

    /** A text by its path: names of objects and numbers in lists. A part that is missing reads as an empty text. */
    operator fun get(vararg path: Any): String {
        var place: Any? = json
        for (step in path) place = if (step is Int) (place as? JSONArray)?.opt(step) else (place as? JSONObject)?.opt(step as String)
        return place as? String ?: ""
    }

    /** A copy with another text. [optional] texts disappear when they are cleared. */
    fun with(text: String, vararg path: Any, optional: Boolean = false): PhraseContent {
        val copy = JSONObject(json.toString())
        var place: Any = copy
        for (step in path.dropLast(1)) place = if (step is Int) (place as JSONArray).getJSONObject(step)
            else (place as JSONObject).let { parent -> parent.opt(step as String).takeIf { it is JSONObject || it is JSONArray } ?: JSONObject().also { parent.put(step, it) } }
        (place as JSONObject).put(path.last() as String, if (optional && text.isEmpty()) JSONObject.NULL else text)
        return PhraseContent(copy)
    }

    /** What is saved: without the examples that were cleared. A changed gap word takes the place of the old one among the options. */
    fun trimmed(old: PhraseContent): JSONObject {
        val copy = JSONObject(json.toString())
        copy.put("examples", JSONArray(objects(copy.optJSONArray("examples")).filter { it.optString("text").isNotEmpty() || it.optString("translation").isNotEmpty() }))
        val gap = copy.optJSONObject("gap")
        if (gap != null && options.isNotEmpty() && answer != old.answer) gap.put("options", JSONArray(options.map { if (it == old.answer) answer else it }))
        return copy
    }

    override fun equals(other: Any?) = other is PhraseContent && json.toString() == other.json.toString()
    override fun hashCode() = json.toString().hashCode()

    companion object { val levels = listOf("A1", "A2", "B1", "B2", "C1", "C2") }
}

/** The language of meanings and translations. The examples are German, so German is not one of them. */
object CardLanguage {
    val all = listOf("en", "ru", "uk")
    /** The learner's choice, otherwise the language of the app. Null in a German app without a choice. */
    fun current(chosen: String?, app: String) = listOf(chosen, app).firstOrNull { it in all }
    /** The language by its own name. */
    fun name(code: String): String = Locale.forLanguageTag(code).let { locale -> locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) } }
}

/** What the learner has typed and not turned into cards yet. It outlives the form. */
data class PhraseEntry(val lines: List<Line> = listOf(Line())) {
    data class Line(val text: String = "", val id: String = PhraseBook.newId())

    val phrases get() = lines.map { it.text.trim() }.filter { it.isNotEmpty() }
    val tooLong get() = phrases.any { it.length > MAX_LENGTH }

    /** [next] is the field to go on with, [left] the number of lines that did not fit. */
    class Split(val entry: PhraseEntry, val next: String, val left: Int)

    fun with(id: String, text: String) = PhraseEntry(lines.map { if (it.id == id) it.copy(text = text) else it })

    /** A pasted list fills one field per line. Null if the field has a single line. */
    fun split(id: String): Split? {
        val index = lines.indexOfFirst { it.id == id && it.text.contains('\n') }
        if (index < 0) return null
        val parts = lines[index].text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val fitting = parts.drop(1).take(MAX_LINES - lines.size)
        val next = lines.toMutableList()
        next[index] = lines[index].copy(text = parts.firstOrNull().orEmpty())
        next.addAll(index + 1, fitting.map { Line(it) })
        // The return key asks for the next field.
        if (parts.size < 2 && index == lines.lastIndex && next[index].text.isNotEmpty() && lines.size < MAX_LINES) next += Line()
        return Split(PhraseEntry(next), next[minOf(index + maxOf(1, fitting.size), next.lastIndex)].id, maxOf(0, parts.size - 1 - fitting.size))
    }

    companion object {
        const val MAX_LINES = 10
        const val MAX_LENGTH = 120
    }
}

class CreatedCards(json: JSONObject) {
    val notes = objects(json.getJSONArray("notes")).map(::Note)
    val rejected = strings(json.getJSONArray("rejected"))
}

/** An answer in a study session that the server has not confirmed. */
class PendingAnswer(val card: String, rating: Int, reps: Int, duration: Long) {
    val body: JSONObject = JSONObject().put("id", PhraseBook.newId()).put("rating", rating).put("reps", reps).put("duration_ms", duration)
}

// Decks and cards

/** The learner's decks. Study days and limits are counted on the server, so everything here needs a connection. */
class PhraseBook(private val context: Context, private val store: Store, private val scope: CoroutineScope, private val saved: SharedPreferences) {
    /** Null until they load for the first time. */
    var decks by mutableStateOf<List<Deck>?>(null); private set
    /** The largest file that the server imports, known once the decks have loaded. */
    private var packageBytes: Long? = null
    var loading by mutableStateOf(false); private set
    var creating by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    /** It is kept here because the study session ends with its screen. */
    var pending by mutableStateOf<PendingAnswer?>(null)
    var entry by mutableStateOf(PhraseEntry())

    /** Phrases also go to another company, so they have a consent of their own. */
    var consent by mutableStateOf(saved.getBoolean(CONSENT, false)); private set
    fun allow(value: Boolean) { consent = value; saved.edit().putBoolean(CONSENT, value).apply() }
    private var chosenLanguage by mutableStateOf(saved.getString(LANGUAGE, null))
    val language get() = CardLanguage.current(chosenLanguage, context.getString(R.string.language_code))
    fun choose(language: String) { chosenLanguage = language; saved.edit().putString(LANGUAGE, language).apply() }
    var autoplay by mutableStateOf(saved.getBoolean(AUTOPLAY, true)); private set
    fun playAutomatically(value: Boolean) { autoplay = value; saved.edit().putBoolean(AUTOPLAY, value).apply() }
    /** The first answers come with an explanation of the buttons. */
    var explained by mutableStateOf(saved.getBoolean(EXPLAINED, false)); private set
    fun explain() { if (!explained) { explained = true; saved.edit().putBoolean(EXPLAINED, true).apply() } }

    val player = ListeningPlayer(context, saved = { _, _ -> }, finished = { }, broken = { })
    var voice = DeviceVoice(context)
    /** The headphones were disconnected: nothing may sound aloud, also what is still loading or waits for the voice of the device. */
    private val noisy = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = silence() }

    init { context.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }

    private var version = 0
    /** A repeated attempt to create the first deck does not create a second one. */
    private var firstDeck = newId()
    /** The request without a confirmed answer. The same words go out with the same id and are not paid twice. */
    private var sent: JSONObject? = null
    private val downloads = mutableMapOf<String, Deferred<Result<File>>>()
    /** The text asked for last. A slower download must not talk over it. */
    private var wanted = ""
    private val recordings = File(context.cacheDir, "phrases")
    private val exports = File(context.cacheDir, "exports")

    init { scope.launch(Dispatchers.IO) { dropOldExports() } }

    /** Counts the histories. What is open belongs to one of them. */
    var era by mutableIntStateOf(0); private set

    /** Work that goes on although its screen is left. */
    fun run(action: suspend () -> Unit) { scope.launch { action() } }

    /**
     * The history was deleted or belongs to somebody else now. With a new guest session the request that has asked for it
     * goes on, so its answer and the entered phrases stay valid. Cards that have joined a profile keep the answer that waits
     * for the server and the phrases without cards.
     */
    fun forget(renewed: Boolean = false, joined: Boolean = false) {
        decks = null
        error = null
        if (!joined) pending = null
        if (!renewed) {
            version++
            loading = false
            if (!joined) { era++; entry = PhraseEntry(); sent = null }
        }
        firstDeck = newId()
        silence()
        downloads.values.forEach { it.cancel() }
        downloads.clear()
        recordings.deleteRecursively()
        exports.deleteRecursively()
    }

    suspend fun load() {
        val turn = ++version
        loading = true
        try {
            // The counts include an answer that was left waiting.
            tryDeliver()
            if (turn != version) return
            val answer = store.call("/api/decks?zone=$zone")
            if (turn != version) return
            decks = objects(answer.getJSONArray("decks")).map(::Deck)
            packageBytes = answer.optLong("package_bytes").takeIf { it > 0 }
            error = null
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { if (turn == version) show(failure) }
        finally { if (turn == version) loading = false }
    }

    /** Every deck under its parent with its depth. */
    val tree: List<Pair<Deck, Int>> get() {
        val children = decks.orEmpty().groupBy { it.parent }
        fun level(parent: String?, depth: Int): List<Pair<Deck, Int>> = children[parent].orEmpty().flatMap { listOf(it to depth) + level(it.id, depth + 1) }
        return level(null, 0)
    }
    /** The deck and everything under it. None of them can become its parent. */
    fun family(id: String): Set<String> = decks.orEmpty().filter { it.parent == id }.flatMap { family(it.id) }.toSet() + id

    /** Creates the deck or changes it. [id] stays the same for repeated attempts of one form. */
    suspend fun save(id: String, name: String, parent: String?, newPerDay: Int, reviewsPerDay: Int) {
        if (decks.orEmpty().none { it.id == id }) create(id, name, parent)
        store.call("/api/decks/$id", "PATCH", JSONObject().put("name", name).put("parent", parent ?: JSONObject.NULL).put("top", parent == null)
            .put("new_per_day", newPerDay).put("reviews_per_day", reviewsPerDay))
        load()
    }

    private suspend fun create(id: String, name: String, parent: String?) =
        store.call("/api/decks", "POST", JSONObject().put("id", id).put("name", name).put("parent", parent ?: JSONObject.NULL))

    suspend fun delete(deck: Deck) = change { store.call("/api/decks/${deck.id}", "DELETE") } != null
    suspend fun delete(card: PhraseCard) = change { store.call("/api/cards/${card.id}", "DELETE") } != null
    suspend fun move(card: PhraseCard, deck: String? = null, suspended: Boolean? = null) =
        change { PhraseCard(store.call("/api/cards/${card.id}", "PATCH", JSONObject().put("deck", deck).put("suspended", suspended))) }

    /** Null after a failure, which [error] describes. */
    private suspend fun <T : Any> change(action: suspend () -> T): T? {
        val result = try { action() } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { show(failure); return null }
        load()
        return result
    }

    suspend fun edit(note: Note, content: PhraseContent) =
        Note(store.call("/api/notes/${note.id}", "PATCH", JSONObject().put("content", content.trimmed(note.content))))

    class CardList(val cards: List<PhraseCard>, val next: Int?)
    suspend fun cards(deck: String, query: String, offset: Int): CardList {
        val page = store.call("/api/decks/$deck/cards?query=${Uri.encode(query)}&offset=$offset")
        return CardList(objects(page.getJSONArray("cards")).map(::PhraseCard), if (page.isNull("next_offset")) null else page.getInt("next_offset"))
    }

    suspend fun queue(deck: Deck) = store.call("/api/decks/${deck.id}/queue?zone=$zone")

    /** Sends the waiting answer. It goes out with the same id every time, so it counts once. */
    suspend fun deliver() {
        val waiting = pending ?: return
        try { store.call("/api/cards/${waiting.card}/reviews?zone=$zone", "POST", waiting.body) }
        // Another device was faster, or the card is gone. A refused answer would be refused again.
        catch (refused: ApiError) { if (refused.status !in 400..499 || refused.status in listOf(401, 408, 429)) throw refused }
        if (pending === waiting) pending = null
    }
    /** For moments when the answer may go on waiting. */
    suspend fun tryDeliver() { try { deliver() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { } }

    // New cards

    /** Writes the cards for what is entered. The first phrases of a learner create their first deck. */
    suspend fun createCards(deck: String?): CreatedCards? {
        val phrases = entry.phrases
        val language = language
        if (creating || phrases.isEmpty() || language == null) return null
        creating = true
        error = null
        try {
            // Without the list it is unknown whether there is a deck already.
            if (decks == null) load()
            val known = decks ?: return null
            if (known.isEmpty()) create(firstDeck, context.getString(R.string.my_phrases), null)
            val request = JSONObject().put("id", sent?.getString("id") ?: "").put("deck", deck ?: known.firstOrNull()?.id ?: firstDeck)
                .put("phrases", JSONArray(phrases)).put("language", language)
            if (sent?.toString() != request.toString()) request.put("id", newId())
            sent = request
            val created = CreatedCards(store.call("/api/phrases", "POST", request, 90_000))
            sent = null
            // What got no card stays in the form to be corrected.
            entry = if (created.rejected.isEmpty()) PhraseEntry() else PhraseEntry(created.rejected.map { PhraseEntry.Line(it) })
            load()
            return created
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            show(failure)
            return null
        } finally { creating = false }
    }

    // Anki

    /**
     * The connection of Android loses a refusal that arrives while the file is still on its way, so a file that is too
     * large is refused here. Some apps do not tell the size of their files, then the bytes are counted on the way.
     */
    suspend fun importDecks(file: Uri): JSONObject {
        val limit = packageBytes
        fun check(size: Long) { if (limit != null && size > limit) throw ApiError(413, "package_too_large", null) }
        check(withContext(Dispatchers.IO) { runCatching { context.contentResolver.openAssetFileDescriptor(file, "r")?.use { it.length } }.getOrNull() } ?: -1)
        val report = store.upload("/api/imports?zone=$zone") {
            object : FilterInputStream(context.contentResolver.openInputStream(file) ?: throw UnreadableFile()) {
                private var sent = 0L
                override fun read(into: ByteArray, offset: Int, length: Int) = super.read(into, offset, length).also { if (it > 0) { sent += it; check(sent) } }
            }
        }
        load()
        return report
    }

    /**
     * Writes the deck, or everything, into a file with a readable name in a folder of its own. Another app may read
     * a shared file later, so it stays for a day.
     */
    suspend fun exportDecks(deck: Deck?): File {
        deliver()
        val name = (deck?.name ?: "Ustami").map { if (it in "/\\:?*\"<>|" || it.isISOControl()) ' ' else it }.joinToString("").take(80)
        val file = File(File(exports, newId()), "$name.apkg")
        withContext(Dispatchers.IO) {
            dropOldExports()
            file.parentFile?.mkdirs()
        }
        try { store.download("/api/export?zone=$zone" + deck?.let { "&deck=${it.id}" }.orEmpty(), file) } catch (failure: Throwable) { file.delete(); throw failure }
        return file
    }

    private fun dropOldExports() {
        val yesterday = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        exports.listFiles()?.filter { it.lastModified() < yesterday }?.forEach { it.deleteRecursively() }
    }

    suspend fun copy(file: File, to: Uri) = withContext(Dispatchers.IO) {
        val target = context.contentResolver.openOutputStream(to, "wt") ?: throw UnreadableFile()
        target.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    /** A file that another app does not hand over. It is no failure of the connection. */
    private class UnreadableFile : Exception()

    // Sound

    /** Plays a text of the note. Without a recording the device reads it. The [automatic] playback after an answer stays silent about a failure. */
    suspend fun speak(text: String, note: Note, automatic: Boolean = false) {
        val path = note.audio[text]
        if (path != null) return play(listOf(path), automatic, text)
        silence()
        wanted = text
        read(text, text, automatic, ApiError(0, "speech_unavailable", null))
    }
    /** The device reads the [text]. If it cannot, the learner sees why there is no recording. */
    private suspend fun read(text: String, turn: String, automatic: Boolean, failure: Exception) {
        if (!voice.speak(text) { wanted == turn } && !automatic && wanted == turn) show(failure)
    }
    /** Plays the sounds of an imported card one after another. A side that is left meanwhile falls silent. */
    suspend fun playSounds(names: List<String>, note: Note, automatic: Boolean = false) = play(names.map { path(it, note) }, automatic)

    private suspend fun play(paths: List<String>, automatic: Boolean, text: String? = null) {
        if (paths.isEmpty()) return
        val turn = paths.joinToString(" ")
        voice.stop()
        wanted = turn
        try {
            for (path in paths) {
                val file = recording(path)
                if (wanted != turn) return
                try { player.play(file, path) } catch (_: Exception) { file.delete(); throw ApiError(0, "unsupported_sound", null) }
                while (player.current == path && player.playing) delay(100)
                // Another sound, a call or a disconnected headphone.
                if (wanted != turn || player.current != null) return
            }
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            if (wanted != turn) return
            player.stop()
            if (text != null) read(text, turn, automatic, failure) else if (!automatic) show(failure)
        }
    }

    fun prepare(text: String, note: Note) { note.audio[text]?.let(::prepare) }
    fun prepareSounds(names: List<String>, note: Note) { for (name in names) prepare(path(name, note)) }
    private fun prepare(path: String) = run { try { recording(path) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { } }

    /** A picture, a sound or a font that came with an imported note. */
    suspend fun media(name: String, note: Note): File = recording(path(name, note))
    private fun path(name: String, note: Note) = "/api/notes/${note.id}/media?name=${Uri.encode(name)}"

    fun silence() {
        wanted = ""
        player.stop()
        voice.stop()
    }

    fun release() {
        silence()
        player.release()
        voice.release()
        context.unregisterReceiver(noisy)
    }

    private suspend fun recording(path: String): File {
        // A name from a deck can be too long for a file.
        val name = MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(recordings, name)
        if (withContext(Dispatchers.IO) { file.isFile }) return file
        val download = downloads.getOrPut(path) { scope.async {
            try {
                val bytes = store.file(path)
                withContext(Dispatchers.IO) {
                    recordings.mkdirs()
                    val part = File(file.path + ".part")
                    part.writeBytes(bytes)
                    if (!part.renameTo(file)) throw IOException()
                }
                Result.success(file)
            } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { Result.failure(failure) }
        } }
        try { return download.await().getOrThrow() } finally { if (downloads[path] === download && download.isCompleted) downloads.remove(path) }
    }

    fun message(failure: Throwable) = describePhrases(context, failure)
    fun show(failure: Throwable) { message(failure)?.let { error = it } }

    companion object {
        private const val CONSENT = "phraseConsent"
        private const val LANGUAGE = "cardLanguage"
        private const val AUTOPLAY = "phraseAutoplay"
        private const val EXPLAINED = "phraseAnswersExplained"

        fun newId() = UUID.randomUUID().toString()
        /** The study day begins by the clock of the device. */
        val zone: String get() = Uri.encode(TimeZone.getDefault().id)
    }
}

// Studying

enum class Rating(val value: Int, @param:StringRes val label: Int) { AGAIN(1, R.string.rating_again), HARD(2, R.string.rating_hard), GOOD(3, R.string.rating_good), EASY(4, R.string.rating_easy) }

/**
 * One study session. An answer moves on to the next card at once and is saved meanwhile.
 * Until it is saved, the next card can be seen but not answered, so at most one answer waits for a connection.
 */
class PhraseStudy(val deck: Deck, private val book: PhraseBook) {
    var cards by mutableStateOf<List<PhraseCard>>(emptyList()); private set
    var counts by mutableStateOf<DeckCounts?>(null); private set
    var revealed by mutableStateOf(false); private set
    /** The option the learner tapped. */
    var chosen by mutableStateOf<String?>(null); private set
    var answered by mutableIntStateOf(0); private set
    var error by mutableStateOf<String?>(null); private set
    private var loaded by mutableStateOf(false)
    private var busy = false
    private var shownAt = SystemClock.elapsedRealtime()

    val current get() = cards.firstOrNull()
    /** An answer is not saved yet, maybe one from an earlier session. */
    val saving get() = book.pending != null
    val finished get() = loaded && cards.isEmpty() && !saving && error == null
    /** A wrong option means that the learner forgot. The choice stays theirs. */
    val suggested get() = if (chosen != null && chosen != current?.note?.content?.answer) Rating.AGAIN else Rating.GOOD

    /** A failure of an action on the card. */
    fun fail(message: String?) { error = message }

    /** Whether this side of the card is on the screen for the first time. */
    fun look(): Boolean { val side = "${current?.id} $revealed"; return (side != seen).also { seen = side } }
    private var seen = ""

    fun reveal(option: String? = null) {
        if (current == null || revealed) return
        chosen = option
        revealed = true
    }

    suspend fun rate(rating: Rating) {
        val card = current
        if (!revealed || saving || card == null) return
        book.pending = PendingAnswer(card.id, rating.value, card.reps, (SystemClock.elapsedRealtime() - shownAt).coerceIn(0, 600_000))
        answered++
        next()
        resume()
    }

    /** Saves the waiting answer if there is one and brings the queue up to date. */
    suspend fun resume() {
        if (busy) return
        busy = true
        error = null
        try {
            var queue: JSONObject
            do {
                book.deliver()
                queue = book.queue(deck)
                // The next card may have been answered meanwhile, then this queue is out of date.
            } while (saving)
            counts = DeckCounts(queue.getJSONObject("counts"))
            val fresh = objects(queue.getJSONArray("cards")).map(::PhraseCard)
            // The card on the screen stays there, even if the server would show another one first. If it is gone from the queue, so is the card:
            // it was deleted, paused, moved or answered on another device.
            val shown = fresh.find { it.id == current?.id }
            if (shown != null) cards = listOf(shown) + (fresh - shown) else show(fresh)
            loaded = true
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            // The cards at hand are enough to go on, and the next answer asks again.
            if (saving || cards.isEmpty()) error = book.message(failure)
        } finally { busy = false }
    }

    fun update(note: Note) { cards = cards.map { if (it.note.id == note.id) it.with(note) else it } }

    /** The card on the screen was deleted, paused or moved. */
    suspend fun drop(card: PhraseCard) {
        if (current?.id != card.id) return
        next()
        resume()
    }

    private fun next() = show(cards.drop(1))

    private fun show(queue: List<PhraseCard>) {
        cards = queue
        revealed = false
        chosen = null
        shownAt = SystemClock.elapsedRealtime()
    }
}

/** The interval on an answer button, short enough for four buttons in a row. */
fun interval(forecast: JSONObject, locale: Locale = Locale.getDefault()): String {
    val days = if (forecast.isNull("days")) null else forecast.getInt("days")
    val (amount, unit) = when {
        days == null -> maxOf(1, forecast.optDouble("minutes", 1.0).roundToInt()) to MeasureUnit.MINUTE
        days < 100 -> days to MeasureUnit.DAY
        days < 730 -> (days / 30.4).roundToInt() to MeasureUnit.MONTH
        else -> (days / 365.0).roundToInt() to MeasureUnit.YEAR
    }
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT).format(Measure(amount, unit))
}
