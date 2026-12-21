package org.ustami.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class Store(private val context: Context, private val scope: CoroutineScope, tokens: Tokens? = null, api: Api? = null) {
    private val saved = context.getSharedPreferences("ustami", Context.MODE_PRIVATE)
    private val tokens = tokens ?: TokenStore(saved)
    private var token: String? = null
    private val api = api ?: Api { address }

    var address by mutableStateOf((if (BuildConfig.DEBUG) saved.getString("base", null) else null) ?: BuildConfig.API_URL); private set
    var exam by mutableStateOf<JSONObject?>(null); private set
    var history by mutableStateOf(JSONObject()); private set
    var attempt by mutableStateOf<JSONObject?>(null); private set
    var answers by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    var writing by mutableStateOf(""); private set
    var played by mutableStateOf<Set<String>>(emptySet()); private set
    var positions by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    var soundChecked by mutableStateOf(false); private set
    var consent by mutableStateOf(saved.getBoolean("aiConsent", false)); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var downloaded by mutableIntStateOf(0); private set
    var downloadFailed by mutableStateOf(false); private set

    val player = ListeningPlayer(context, saved = { name, time -> positions = positions + (name to time); persist() },
        finished = { name -> positions = positions - name; played = played + name; persist() })
    val sample: String? get() = exam?.text("sound_check")

    fun connect(value: String) { address = value; saved.edit().putString("base", value).apply() }
    fun allowAi(value: Boolean) { consent = value; saved.edit().putBoolean("aiConsent", value).apply() }

    fun loadHome() = execute {
        exam = objects(api.json("/api/catalog").getJSONArray("exams")).first()
        history = authorized { api.json("/api/attempts", token = it) }
    }

    fun start(mode: String, parent: String? = null, skill: String? = null) = execute {
        val path = buildString {
            append("/api/attempts?mode=$mode&id=${UUID.randomUUID()}")
            exam?.let { append("&exam=${it.getString("id")}") }
            parent?.let { append("&parent=$it") }
            skill?.let { append("&skill=$it") }
        }
        show(authorized { api.json(path, "POST", it) })
    }

    fun open(id: String) = execute { show(authorized { api.json("/api/attempts/$id", token = it) }) }

    /** Выход без сдачи. Ответы остаются в черновике, работа видна в списке незаконченных. */
    fun leave() {
        player.stop()
        attempt = null
        loadHome()
    }

    fun answer(id: String, index: Int) { answers = answers + (id to index); persist() }
    fun write(text: String) { writing = text; persist() }
    fun confirmSound() { soundChecked = true; persist() }

    fun begin() = attempt?.let { current -> execute {
        show(authorized { api.json("/api/attempts/${current.getString("id")}/blocks/${current.getInt("step")}/begin", "POST", it) })
    } }

    fun submit() = attempt?.let { current -> execute {
        val data = JSONObject().put("answers", JSONObject(answers)).put("writing", writing)
        val next = authorized { api.json("/api/attempts/${current.getString("id")}/blocks/${current.getInt("step")}", "PUT", it, data) }
        player.stop()
        show(next)
    } }

    suspend fun markViewed(id: String) { runCatching { api.json("/api/attempts/$id/view", "POST", token) } }

    fun review() = attempt?.let { current -> execute {
        val id = current.getString("id")
        authorized { api.json("/api/attempts/$id/feedback", "POST", it, timeout = 90_000) }
        show(authorized { api.json("/api/attempts/$id", token = it) })
    } }

    suspend fun transcribe(jpeg: ByteArray): String {
        val id = requireNotNull(attempt).getString("id")
        return JSONObject(String(api.bytes("/api/attempts/$id/transcription", "POST", token, jpeg, "image/jpeg", 90_000))).getString("text")
    }

    /** Скачивает все записи блока заранее. После этого прослушивание не зависит от сети. */
    suspend fun downloadAudio() {
        val block = attempt?.optJSONObject("block") ?: return
        downloaded = 0
        downloadFailed = false
        try {
            for (path in strings(block.getJSONArray("audio")) + listOfNotNull(sample)) {
                val file = audioFile(path)
                if (!file.isFile) {
                    val bytes = api.bytes(path)
                    withContext(Dispatchers.IO) {
                        file.parentFile?.mkdirs()
                        val part = File(file.path + ".part")
                        part.writeBytes(bytes)
                        check(part.renameTo(file))
                    }
                }
                downloaded++
            }
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { downloadFailed = true }
    }

    fun audioReady(): Boolean = strings(attempt?.optJSONObject("block")?.optJSONArray("audio")).all { audioFile(it).isFile }

    fun play(path: String, from: Int = positions[path] ?: 0) {
        error = null
        try { player.play(audioFile(path), path, from) } catch (_: Exception) {
            error = "Запись не открылась. Она не засчитана, попробуй ещё раз."
            scope.launch { downloadAudio() }
        }
    }

    private fun audioFile(path: String) = File(context.cacheDir, "hoeren/${attempt?.getString("id")}/${path.substringAfterLast('/')}")

    private fun execute(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.localizedMessage ?: "Действие не выполнено." }
            finally { busy = false }
        }
    }

    /** Запрос с сессией. Если сервер её больше не знает, один раз получаем новую. */
    private suspend fun authorized(action: suspend (String) -> JSONObject): JSONObject {
        val known = token ?: tokens.load()?.also { token = it } ?: renew()
        return try { action(known) } catch (refused: ApiError) {
            if (refused.status != 401) throw refused
            action(renew())
        }
    }

    private suspend fun renew(): String = api.json("/api/sessions", "POST").getString("token").also { token = it; tokens.save(it) }

    private fun show(next: JSONObject) {
        val id = next.getString("id")
        if (next.optJSONObject("result") != null) {
            // Сданная работа живёт на сервере, черновик и записи больше не нужны.
            saved.edit().remove("draft:$id").apply()
            File(context.cacheDir, "hoeren/$id").deleteRecursively()
            attempt = next
            restoreDraft(JSONObject())
            return
        }
        val draft = JSONObject(saved.getString("draft:$id", null) ?: "{}")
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
        played = strings(draft.optJSONArray("played")).toSet()
        soundChecked = draft.optBoolean("soundChecked")
    }

    private fun persist() {
        val current = attempt ?: return
        if (current.optJSONObject("result") != null) return
        val draft = JSONObject().put("step", current.getInt("step")).put("answers", JSONObject(answers)).put("writing", writing)
            .put("played", org.json.JSONArray(played.toList())).put("positions", JSONObject(positions)).put("soundChecked", soundChecked)
        saved.edit().putString("draft:${current.getString("id")}", draft.toString()).apply()
    }
}
