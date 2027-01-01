package org.ustami.android

import android.content.Context
import android.util.Base64
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class Theme(@param:StringRes val label: Int) { SYSTEM(R.string.theme_system), LIGHT(R.string.theme_light), DARK(R.string.theme_dark) }

/** The session has ended and the app already says so. The request has nothing to add. */
class SessionGone : Exception()

class Store(private val context: Context, private val scope: CoroutineScope, tokens: Tokens? = null, api: Api? = null) {
    private val saved = context.getSharedPreferences("ustami", Context.MODE_PRIVATE)
    private val tokens = tokens ?: TokenStore(saved)
    private var token: String? = null
    private val api = api ?: Api({ context.getString(R.string.language_code) }) { BuildConfig.API_URL }

    var exams by mutableStateOf<List<JSONObject>>(emptyList()); private set
    private var chosenExam by mutableStateOf(saved.getString(EXAM, null))
    /**
     * The exam that Home, Practice and Progress show: the chosen one, otherwise the one of the latest attempt, so a profile
     * opens on a new device where the learner works. The first exam of the catalog is the default.
     */
    val exam: JSONObject? get() {
        fun find(id: String?) = exams.find { it.getString("id") == id }
        return find(chosenExam) ?: find(objects(history.optJSONArray("attempts")).firstOrNull()?.text("exam")) ?: exams.firstOrNull()
    }
    var history by mutableStateOf(JSONObject()); private set
    /** Whether [history] is what the server has. After a failed load it is empty or out of date. */
    var historyLoaded by mutableStateOf(false); private set
    var attempt by mutableStateOf<JSONObject?>(null); private set
    var answers by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    var writing by mutableStateOf(""); private set
    /** Answers to the exercises of short practice. */
    var texts by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var played by mutableStateOf<Set<String>>(emptySet()); private set
    var positions by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    var soundChecked by mutableStateOf(false); private set
    var consent by mutableStateOf(saved.getBoolean("aiConsent", false)); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    /** The tab on the screen, and the tab where the last action was started. The learner can leave a tab before its action ends: an error stays there, and an attempt returns there. */
    var tab by mutableStateOf(AppTab.HOME)
    var actionTab by mutableStateOf(AppTab.HOME); private set
    /** The session ended before a deletion. The old history is out of reach, and local drafts wait for the learner's decision. */
    var sessionEnded by mutableStateOf(false); private set
    /** The choice between a profile and guest mode: on the first launch, after signing out and after an ended session. */
    var choosing by mutableStateOf(!saved.getBoolean(GUEST, false) && this.tokens.load() == null); private set
    /** The session of a profile ended, so the choice explains why it is back. */
    var profileEnded by mutableStateOf(false); private set
    /** Known without the history, unlike [email]. */
    var hasProfile by mutableStateOf(saved.getBoolean(PROFILE, false)); private set
    val email: String? get() = history.optJSONObject("profile")?.text("email")
    var downloaded by mutableIntStateOf(0); private set
    var downloadFailed by mutableStateOf(false); private set

    val player = ListeningPlayer(context, saved = { name, time -> positions = positions + (name to time); persist() },
        finished = { name -> positions = positions - name; played = played + name; persist() }, broken = ::playbackBroke)
    /**
     * The recordings that stopped with an error or did not open, each until it is played or opened again. Every attempt has files of
     * its own, so a download that ends after the learner has left does not touch the next attempt.
     */
    private var broken by mutableStateOf(emptySet<File>())
    private var replacing by mutableStateOf(emptySet<File>())
    val sample: String? get() = exam?.text("sound_check")
    /** Waiting for feedback takes up to a minute. Unlike other actions, it does not hold the learner on the result. */
    var reviewing by mutableStateOf(false); private set
    var theme by mutableStateOf(Theme.entries.find { it.name == saved.getString(THEME, null) } ?: Theme.SYSTEM); private set
    /** Short practice belongs to the exam of the open attempt, otherwise to the one on the tabs. */
    private val practiceExam: String? get() = attempt?.text("exam") ?: exam?.getString("id")
    /** The level of each skill in short practice. The server keeps it, so it is the same on every device of a profile. */
    val levels: Map<String, String> get() = levels(practiceExam)
    private fun levels(exam: String?) = objects(history.optJSONArray("levels")).filter { it.getString("exam") == exam }.associate { it.getString("skill") to it.getString("level") }
    val mistakes: Int get() = objects(history.optJSONArray("mistakes")).find { it.getString("exam") == practiceExam }?.getInt("count") ?: 0
    val phrases = PhraseBook(context, this, scope, saved)

    /** The attempt created during this visit. Only this one may be discarded when it is left untouched. */
    private var justStarted: String? = null

    init {
        // An app that was stopped with a result open leaves its recordings behind. Only those of saved drafts are still needed.
        val drafts = saved.all.keys.filter { it.startsWith(DRAFT) }.map { it.removePrefix(DRAFT) }
        scope.launch(Dispatchers.IO) { File(context.cacheDir, "hoeren").listFiles()?.filter { it.name !in drafts }?.forEach { it.deleteRecursively() } }
    }

    fun choose(value: Theme) { theme = value; saved.edit().putString(THEME, value.name).apply() }

    /** Practice that waits until the learner has said where to start. */
    data class Waiting(val exam: String?, val parent: String?, val skill: String?)
    var waiting by mutableStateOf<Waiting?>(null)

    /** Sets the level all skills start from, and opens the [practice] that waited for it. */
    fun startFrom(level: String, practice: Waiting? = null) = execute {
        val id = practice?.exam ?: practiceExam
        val body = JSONObject().put("exam", id).put("level", level)
        val reply = authorized { api.json("/api/levels", "PUT", it, body) }
        val others = objects(history.optJSONArray("levels")).filter { it.getString("exam") != id }
        history = JSONObject(history.toString()).put("levels", JSONArray(others + objects(reply.getJSONArray("levels"))))
        // The bars of the skills start again with the new level.
        if (practice == null) reload(catalog = false) else open(id, "drill", practice.parent, practice.skill, null)
    }

    /** Vibration belongs to the device too. */
    var haptics by mutableStateOf(saved.getBoolean(HAPTICS, true)); private set
    fun allowHaptics(value: Boolean) { haptics = value; saved.edit().putBoolean(HAPTICS, value).apply() }

    fun chooseExam(id: String?) { chosenExam = id; saved.edit().putString(EXAM, id).apply() }

    fun allowAi(value: Boolean) { consent = value; saved.edit().putBoolean("aiConsent", value).apply() }

    fun loadHome() = execute { reload(catalog = true) }

    /** The tasks and the history do not depend on each other, so one that loads stays although the other fails. */
    private suspend fun reload(catalog: Boolean) {
        val tasks = if (catalog) scope.async { runCatching { exams = objects(api.json("/api/catalog").getJSONArray("exams")) } } else null
        val failed = try { reloadHistory(); null } catch (cancelled: CancellationException) { throw cancelled }
            // The session has ended. The next choice loads everything again, so it does not wait for the tasks.
            catch (gone: SessionGone) { tasks?.cancel(); throw gone }
            catch (failure: Exception) { failure }
        val other = tasks?.await()?.exceptionOrNull()
        (failed ?: other)?.let { throw it }
    }

    fun continueAsGuest() { remember(profile = false, guest = true); loadNext() }

    /** The first load of a new session. While something of the earlier one is still running, it waits for its end. */
    private fun loadNext() {
        historyLoaded = false
        if (busy) loadLater = true else loadHome()
    }
    private var loadLater = false

    /** Returns {id, email, resend_at}. Errors belong to the sign-in sheet, not to the screen under it. */
    suspend fun requestCode(email: String): JSONObject = api.json("/api/login/codes", "POST", body = JSONObject().put("email", email))

    /** Works without a session: a report is not connected to the history, and a learner whose session has ended can still write. */
    suspend fun report(message: String, email: String) {
        api.json("/api/reports", "POST", body = JSONObject().put("message", message).put("email", email).put("platform", "android")
            .put("version", ReportContext.version).put("system", ReportContext.system).put("device", ReportContext.device))
    }

    /** Opens the profile. What this device did as a guest joins it on the server, so drafts keep their attempts. */
    suspend fun signIn(id: String, code: String) {
        // An answer that is still waiting counts before the cards join the profile, if the server can be reached.
        phrases.tryDeliver()
        val known = token ?: tokens.load()
        use(api.json("/api/login", "POST", known, JSONObject().put("id", id).put("code", code)).getString("token"))
        history = JSONObject()
        phrases.forget(joined = true)
        remember(profile = true, guest = false)
        loadNext()
        // Otherwise it goes out now, with the same id. If this fails too, it waits for the decks to load.
        phrases.tryDeliver()
    }

    /** The history stays in the profile. This device forgets the key, the drafts and the consent, whoever uses it next. */
    fun signOut() = execute {
        // Without a connection the key is still forgotten here, and nobody else has it.
        val known = token ?: tokens.load()?.also { token = it }
        try { api.json("/api/sessions/current", "DELETE", known, timeout = 5_000) }
        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
        if (!replaced(known)) forgetLearner()
    }

    /** Ends the access of every other device. [done] runs when the server has confirmed it. */
    fun signOutOtherDevices(done: () -> Unit) = execute {
        if (withCurrentSession { api.json("/api/sessions/others", "DELETE", it) }) done()
    }

    /** Deletes the address and the whole history on the server, then everything on this device. */
    fun deleteProfile() = execute {
        if (withCurrentSession { api.json("/api/profile", "DELETE", it) }) forgetLearner()
    }

    private suspend fun forgetLearner() {
        use(null)
        history = JSONObject()
        phrases.forget()
        allowAi(false)
        phrases.allow(false)
        endings++
        chooseExam(null)
        remember(profile = false, guest = false)
        // Last, because the learner may sign in again while the files are being removed. Nothing may be cleared after that.
        discard(null)
    }

    /** The history still belongs to the profile, so the learner signs in again. Drafts wait on this device. */
    private fun endProfile() {
        endings++
        close()
        use(null)
        history = JSONObject()
        phrases.forget()
        remember(profile = false, guest = false)
        profileEnded = true
    }

    private fun remember(profile: Boolean, guest: Boolean) {
        saved.edit().putBoolean(PROFILE, profile).putBoolean(GUEST, guest).apply()
        hasProfile = profile
        profileEnded = false
        choosing = !profile && !guest
        if (choosing) tab = AppTab.HOME
    }

    private fun use(next: String?) { token = next; if (next == null) tokens.clear() else tokens.save(next) }

    /** A task started from a result belongs to the exam of that result, practice of a skill to the [exam] of the skill. */
    fun start(mode: String, parent: String? = null, skill: String? = null, practice: String? = null, exam: String? = null) {
        // New questions need a level. Before the first ones the app asks for it once. An older server knows no levels.
        val id = exam ?: practiceExam
        val unknown = history.has("levels") && levels(id).isEmpty() && (exams.find { it.getString("id") == id }?.optJSONArray("levels")?.length() ?: 0) > 0
        if (mode == "drill" && practice == null && unknown && !busy) waiting = Waiting(id, parent, skill)
        else execute { open(id, mode, parent, skill, practice) }
    }

    private suspend fun open(exam: String?, mode: String, parent: String?, skill: String?, practice: String?) {
        val id = UUID.randomUUID().toString()
        justStarted = id
        val path = buildString {
            append("/api/attempts?mode=$mode&id=$id&discardable=true")
            exam?.let { append("&exam=$it") }
            parent?.let { append("&parent=$it") }
            skill?.let { append("&skill=$it") }
            if (mode == "drill") append("&practice=${practice ?: "new"}")
        }
        show(authorized { api.json(path, "POST", it) })
    }

    fun open(id: String) = execute { show(authorized { api.json("/api/attempts/$id", token = it) }) }

    /**
     * Leaves without submitting. The answers stay in the draft, and the attempt is listed as unfinished.
     * A section opened by accident leaves nothing behind.
     */
    fun leave() {
        // Ending the sound saves the position of a recording, and a recording that was started counts as work.
        player.stop()
        val untouched = attempt?.takeIf { it.getString("id") == justStarted && isUntouched(it) }?.getString("id")
        forgetFinishedRecordings()
        // The answers stay as they are, because the screen is still sliding away. The next attempt replaces them.
        attempt = null
        execute {
            historyLoaded = false
            untouched?.let { discardUntouched(it) }
            reload(catalog = exams.isEmpty())
        }
    }

    /** While the app is in the background, the learner may continue the attempt on another device. Its draft is unknown here. */
    fun enterBackground() { justStarted = null }

    /** No answer, letter text, submitted block or started recording. The sound check is not work. */
    private fun isUntouched(current: JSONObject) = current.optJSONObject("result") == null && current.getInt("step") == 0
        && answers.isEmpty() && texts.isEmpty() && writing.isEmpty() && (played + positions.keys).all { it == sample }

    /** The server can refuse if the attempt was reopened or received work elsewhere. Then it stays in the list. */
    private suspend fun discardUntouched(id: String) {
        try { authorized { api.json("/api/attempts/$id/untouched", "DELETE", it, timeout = 5_000) } }
        catch (_: ApiError) { return } catch (_: java.io.IOException) { return }
        discard(id)
    }

    /** Deletes the attempt on the server, then its draft and recordings on this device. */
    fun delete(id: String) = execute {
        // The draft of a deleted attempt goes in any case, also if another session has begun meanwhile.
        if (!withCurrentSession { token -> api.json("/api/attempts/$id", "DELETE", token).also { discard(id) } }) return@execute run { sessionEnded = true }
        reloadHistory()
    }

    /** Clears the whole history on the server and every draft on this device. The session stays. */
    fun deleteHistory() = execute {
        if (!withCurrentSession { api.json("/api/attempts", "DELETE", it) }) return@execute run { sessionEnded = true }
        phrases.forget()
        discard(null)
        reloadHistory()
    }

    /** After an ended session: optionally removes the drafts on this device, then opens a new empty history. */
    /** The old attempt stays closed in either case: with the new guest it could not be opened or deleted. */
    fun afterSessionEnded(deleteDrafts: Boolean) = execute {
        sessionEnded = false
        if (deleteDrafts) discard(null) else close()
        reloadHistory()
    }

    /**
     * Deleting never starts a new guest. A new session would answer 204 for its empty history,
     * and the old history would look deleted while it is still on the server.
     */
    private suspend fun withCurrentSession(action: suspend (String) -> JSONObject): Boolean {
        val known = token ?: tokens.load()?.also { token = it } ?: return false.also { history = JSONObject(); phrases.forget() }
        return try {
            action(known)
            if (replaced(known)) throw SessionGone()
            true
        } catch (refused: ApiError) {
            if (refused.status != 401) throw refused
            // Signing in ends the session of the guest, so this says nothing about the one that is here now.
            if (token != known) throw SessionGone()
            if (hasProfile) { endProfile(); throw SessionGone() }
            endings++
            // The list belongs to the ended session. Keeping it would offer to delete it again as another guest.
            history = JSONObject()
            phrases.forget()
            false
        }
    }

    /**
     * Another session has begun since the request with the key [used]. A late answer must not clear what belongs to it.
     * If the session has only ended, nobody has gone on yet, and what the learner asked for is completed here.
     */
    private fun replaced(used: String?) = token != used && !choosing

    /** Removes local traces of one attempt, or of all of them when [id] is null. */
    private suspend fun discard(id: String?) {
        if (id == null || attempt?.optString("id") == id) close()
        val editor = saved.edit()
        for (key in saved.all.keys) if (if (id == null) key.startsWith(DRAFT) else key == DRAFT + id) editor.remove(key)
        editor.apply()
        withContext(Dispatchers.IO) { File(context.cacheDir, if (id == null) "hoeren" else "hoeren/$id").deleteRecursively() }
    }

    /** Closes the open attempt. Its saved draft stays on the device. */
    private fun close() {
        player.stop()
        forgetFinishedRecordings()
        attempt = null
        restoreDraft(JSONObject())
    }

    private suspend fun reloadHistory() {
        historyLoaded = false
        // A guest who signs in meanwhile needs the list of the profile.
        do {
            var used: String? = null
            // Without the parameter the server lists only telc B1, for the apps released before the choice of an exam.
            val loaded = authorized { used = it; api.json("/api/attempts?all_exams=true", token = it) }
            if (used == token) history = loaded
        } while (used != token)
        historyLoaded = true
        if (email != null && !hasProfile) remember(profile = true, guest = false)
    }

    /** Without an [index] the question is open again. */
    fun answer(id: String, index: Int?) { answers = if (index == null) answers - id else answers + (id to index); persist() }
    fun answer(id: String, text: String) { texts = texts + (id to text); persist() }
    fun write(text: String) { writing = text; persist() }
    fun confirmSound() { soundChecked = true; persist() }

    fun begin() = attempt?.let { current -> execute {
        show(authorized { api.json("/api/attempts/${current.getString("id")}/blocks/${current.getInt("step")}/begin", "POST", it) })
    } }

    fun submit() = attempt?.let { current -> execute {
        val data = JSONObject().put("answers", JSONObject(answers)).put("texts", JSONObject(texts)).put("writing", writing)
        val next = authorized { api.json("/api/attempts/${current.getString("id")}/blocks/${current.getInt("step")}", "PUT", it, data) }
        player.stop()
        show(next)
        // The result offers the mistakes that are still open, so it needs the count after this round. Leaving loads it again.
        if (next.optJSONObject("result") != null && next.getString("mode") == "drill")
            try { reloadHistory() } catch (_: ApiError) { } catch (_: java.io.IOException) { }
    } }

    suspend fun markViewed(id: String) { runCatching { api.json("/api/attempts/$id/view", "POST", token) } }

    fun review() = attempt?.let { current -> if (!busy) execute {
        val id = current.getString("id")
        // The learner may leave during either request. The feedback then waits in the history, which leaving could not reload.
        fun left() = attempt?.getString("id") != id
        reviewing = true
        try {
            val outcome = runCatching {
                authorized { api.json("/api/attempts/$id/feedback", "POST", it, timeout = 90_000) }
                if (!left()) authorized { api.json("/api/attempts/$id", token = it) } else null
            }
            currentCoroutineContext().ensureActive()
            (outcome.exceptionOrNull() as? SessionGone)?.let { throw it }
            // Also after a refusal, a timeout or a lost connection: the letter itself may be missing from the list.
            if (left()) reloadHistory()
            val updated = outcome.getOrThrow()
            if (updated != null && !left()) show(updated)
        } finally { reviewing = false }
    } }

    suspend fun transcribe(photos: List<ByteArray>): String {
        justStarted = null
        val id = requireNotNull(attempt).getString("id")
        val path = "/api/attempts/$id/transcription"
        if (photos.size == 1) {
            val reply = api.bytes(path, "POST", token, photos.single(), "image/jpeg", 90_000)
            return JSONObject(reply.decodeToString()).getString("text")
        }
        val body = withContext(Dispatchers.Default) {
            val encoded = photos.map { Base64.encodeToString(it, Base64.NO_WRAP) }
            JSONObject().put("photos", JSONArray(encoded)).toString().replace("\\/", "/").encodeToByteArray()
        }
        val reply = api.bytes(path, "POST", token, body, "application/json", 90_000)
        return JSONObject(reply.decodeToString()).getString("text")
    }

    /** Downloads all recordings of the block in advance. After that, listening does not depend on the network. */
    suspend fun downloadAudio() {
        val block = attempt?.optJSONObject("block") ?: return
        downloaded = 0
        downloadFailed = false
        try {
            for (path in strings(block.getJSONArray("audio")) + listOfNotNull(sample)) {
                download(path)
                downloaded++
            }
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { downloadFailed = true }
    }

    private suspend fun download(path: String): File {
        val file = audioFile(path)
        if (!file.isFile) fetch(path, file)
        return file
    }

    /** An earlier file stays until the new one has arrived in full. */
    private suspend fun fetch(path: String, file: File) {
        val bytes = api.bytes(path)
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.writeBytes(bytes)
            check(part.renameTo(file))
        }
    }

    /** Downloads a recording of the open section again. A damaged file fails at every try. */
    fun replaceRecording(path: String) {
        val file = audioFile(path)
        if (file in replacing) return
        replacing = replacing + file
        error = null
        scope.launch {
            try {
                fetch(path, file)
                broken = broken - file
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (file in broken && file == audioFile(path)) error = context.getString(R.string.recording_download_failed) }
            finally { replacing = replacing - file }
        }
    }

    /** Both are about the file of the open attempt. */
    fun isBroken(path: String) = audioFile(path) in broken
    fun isReplacing(path: String) = audioFile(path) in replacing

    /** Prepares a recording of the finished attempt. Right after the submission it is still on the device, later it is downloaded again. */
    suspend fun openRecording(path: String) {
        broken = broken - audioFile(path)
        val id = attempt?.getString("id")
        val file = download(path)
        if (id == null || attempt?.getString("id") != id) throw CancellationException()
        // A damaged file would fail every time.
        try { player.load(file, path, rewinds = true) } catch (failure: Exception) { file.delete(); throw failure }
    }

    private fun playbackBroke(path: String) {
        broken = broken + audioFile(path)
        // The file may be damaged, so the next try to open it downloads it again.
        if (attempt?.optJSONObject("result") != null) audioFile(path).delete()
        // While answering, the learner decides: the file may be fine, and listening must not depend on the network.
        else error = context.getString(R.string.playback_failed)
    }

    /** The recordings of a finished attempt stay on the device only while its result is open. */
    private fun forgetFinishedRecordings() {
        val finished = attempt?.takeIf { it.optJSONObject("result") != null }?.getString("id") ?: return
        scope.launch(Dispatchers.IO) { File(context.cacheDir, "hoeren/$finished").deleteRecursively() }
    }

    fun audioReady(): Boolean = strings(attempt?.optJSONObject("block")?.optJSONArray("audio")).all { audioFile(it).isFile }

    fun play(path: String, from: Int = positions[path] ?: 0) {
        error = null
        broken = broken - audioFile(path)
        try { player.play(audioFile(path), path, from) } catch (_: Exception) {
            error = context.getString(R.string.recording_failed)
            if (audioFile(path).isFile) broken = broken + audioFile(path) else scope.launch { downloadAudio() }
        }
    }

    private fun audioFile(path: String) = File(context.cacheDir, "hoeren/${attempt?.getString("id")}/${path.substringAfterLast('/')}")

    private fun execute(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        actionTab = tab
        scope.launch {
            try { action() } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: SessionGone) { }
            catch (failure: Exception) { error = describe(context, failure) }
            finally { busy = false }
            if (loadLater) { loadLater = false; if (!choosing) loadHome() }
        }
    }

    /** A request of the phrase screens. They have their own loading state and errors, and the session is the same. */
    suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, timeout: Int = 20_000): JSONObject =
        if (method != "DELETE") authorized { api.json(path, method, it, body, timeout) }
        else if (withCurrentSession { api.json(path, method, it) }) JSONObject()
        else { sessionEnded = true; throw SessionGone() }
    suspend fun file(path: String): ByteArray = authorized { api.bytes(path, token = it, timeout = 30_000) }
    suspend fun upload(path: String, open: () -> InputStream): JSONObject = authorized { api.upload(path, it, open) }
    suspend fun download(path: String, to: File) = authorized { api.download(path, it, to) }

    /** Counts the sessions that have ended here. What was asked for in an earlier one must not reach the next. */
    private var endings = 0

    /**
     * A request with a session. If the server no longer knows the guest, a new one is requested once. The end of a profile
     * leads to the choice between a profile and guest mode, and until then nothing starts a session.
     */
    private suspend fun <T> authorized(action: suspend (String) -> T): T {
        if (profileEnded) throw SessionGone()
        val begun = endings
        fun check() { if (begun != endings) throw SessionGone() }
        val used = token ?: tokens.load()?.also { token = it } ?: renew(null)
        val answer = try { action(used) } catch (refused: ApiError) {
            if (refused.status != 401) throw refused
            check()
            // A guest who has signed in meanwhile, or a renewed one, goes on with the new key.
            if (token == used && hasProfile) { endProfile(); throw SessionGone() }
            action(renew(used))
        }
        check()
        return answer
    }

    private val renewing = Mutex()

    /**
     * The history and the decks may ask at the same time. They share one new guest, or the work of one of them would be lost.
     * A new guest starts with an empty history, even if loading it fails. Whoever has signed in meanwhile keeps their session.
     */
    private suspend fun renew(used: String?): String {
        val begun = endings
        return renewing.withLock {
            token?.takeIf { it != used }?.let { return it }
            val guest = api.json("/api/sessions", "POST").getString("token")
            if (begun != endings) throw SessionGone()
            token?.takeIf { it != used }?.let { return it }
            use(guest)
            history = JSONObject()
            phrases.forget(renewed = true)
            guest
        }
    }

    private fun show(next: JSONObject) {
        tab = actionTab
        val id = next.getString("id")
        if (attempt?.getString("id") != id) forgetFinishedRecordings()
        if (next.optJSONObject("result") != null) {
            // A submitted attempt lives on the server, and the draft is no longer needed.
            saved.edit().remove(DRAFT + id).apply()
            attempt = next
            restoreDraft(JSONObject())
            return
        }
        val draft = JSONObject(saved.getString(DRAFT + id, null) ?: "{}")
        val sameStep = draft.optInt("step", -1) == next.getInt("step")
        attempt = next
        restoreDraft(if (sameStep) draft else JSONObject())
        persist()
    }

    private fun restoreDraft(draft: JSONObject) {
        fun numbers(name: String) = draft.optJSONObject(name)?.let { values -> values.keys().asSequence().associateWith { values.getInt(it) } }.orEmpty()
        answers = numbers("answers")
        positions = numbers("positions")
        writing = draft.optString("writing")
        texts = draft.optJSONObject("texts")?.let { values -> values.keys().asSequence().associateWith { values.getString(it) } }.orEmpty()
        played = strings(draft.optJSONArray("played")).toSet()
        soundChecked = draft.optBoolean("soundChecked")
    }

    private fun persist() {
        val current = attempt ?: return
        if (current.optJSONObject("result") != null) return
        val draft = JSONObject().put("step", current.getInt("step")).put("answers", JSONObject(answers)).put("texts", JSONObject(texts)).put("writing", writing)
            .put("played", org.json.JSONArray(played.toList())).put("positions", JSONObject(positions)).put("soundChecked", soundChecked)
        saved.edit().putString(DRAFT + current.getString("id"), draft.toString()).apply()
    }

    private companion object {
        const val GUEST = "continuesAsGuest"
        const val PROFILE = "hasProfile"
        const val THEME = "theme"
        const val HAPTICS = "haptics"
        const val EXAM = "exam"
        const val DRAFT = "draft:"
    }
}
