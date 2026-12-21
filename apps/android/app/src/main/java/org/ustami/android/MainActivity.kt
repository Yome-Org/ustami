package org.ustami.android

import android.media.MediaPlayer
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val saved by lazy { getSharedPreferences("ustami", MODE_PRIVATE) }
    private var base by mutableStateOf("http://10.0.2.2:8091")
    private var attempt by mutableStateOf<JSONObject?>(null)
    private var answers by mutableStateOf<Map<String, Int>>(emptyMap())
    private var writing by mutableStateOf("")
    private var played by mutableStateOf<Set<String>>(emptySet())
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var advice by mutableStateOf<String?>(null)
    private var retest by mutableStateOf<String?>(null)
    private var retestDone by mutableStateOf(false)
    private var player: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        base = saved.getString("base", base) ?: base
        setContent { MaterialTheme { Screen() } }
        if (saved.contains("id")) execute { load() }
    }

    override fun onDestroy() {
        player?.release()
        super.onDestroy()
    }

    @Composable
    private fun Screen() {
        val current = attempt
        val block = current?.optJSONObject("block")
        val result = current?.optJSONObject("result")
        Surface {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Ustami", style = MaterialTheme.typography.displaySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                when {
                    result != null -> ResultScreen(current, result)
                    block != null -> ExamScreen(current, block)
                    else -> {
                        Text("Подготовка к telc B1", style = MaterialTheme.typography.headlineSmall)
                        if (saved.contains("id")) Button({ execute { load() } }, enabled = !busy) { Text("Продолжить") }
                        else {
                            Button({ execute { start("mock") } }, enabled = !busy) { Text("Начать Modelltest") }
                            OutlinedButton({ execute { start("practice") } }, enabled = !busy) { Text("Тренировка Sprachbausteine") }
                            for ((label, mode) in listOf("Lesen" to "lesen", "Hören" to "hoeren", "Schreiben" to "schreiben")) {
                                OutlinedButton({ execute { start(mode) } }, enabled = !busy) { Text("Тренировка $label") }
                            }
                        }
                        OutlinedTextField(base, { base = it; saved.edit().putString("base", it).apply() }, label = { Text("Адрес API") })
                    }
                }
            }
        }
    }

    @Composable
    private fun ExamScreen(current: JSONObject, block: JSONObject) {
        Text(block.getString("label"), style = MaterialTheme.typography.headlineMedium)
        val deadline = current.optString("deadline").takeIf { it.isNotBlank() && it != "null" }
        if (deadline != null) {
            var seconds by remember(deadline) { mutableLongStateOf(0) }
            LaunchedEffect(deadline) {
                val end = OffsetDateTime.parse(deadline)
                while (true) {
                    seconds = Duration.between(OffsetDateTime.now(), end).seconds.coerceAtLeast(0)
                    delay(1000)
                }
            }
            Text("%02d:%02d".format(seconds / 60, seconds % 60))
        }
        for (part in objects(block.optJSONArray("parts"))) {
            Text(part.getString("label"), style = MaterialTheme.typography.titleLarge)
            if (!part.isNull("passage")) Text(part.getString("passage"))
            if (!part.isNull("audio")) {
                val file = part.getString("audio")
                OutlinedButton({ play(file) }, enabled = file !in played) { Text("Воспроизвести запись") }
            }
            for (item in objects(part.optJSONArray("items"))) {
                val id = item.getString("id")
                val options = item.getJSONArray("options")
                Text(item.getString("prompt"), style = MaterialTheme.typography.titleMedium)
                for (index in 0 until options.length()) {
                    val selected = answers[id] == index
                    Row {
                        RadioButton(selected, { answers = answers + (id to index); persist() })
                        Text(options.getString(index), modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
        }
        if (!block.isNull("writing")) {
            Text(block.getString("writing"))
            OutlinedTextField(writing, { writing = it; persist() }, label = { Text("Текст письма") }, minLines = 6)
        }
        Button({ execute { submit(current) } }, enabled = !busy) { Text("Сдать раздел") }
    }

    @Composable
    private fun ResultScreen(current: JSONObject, result: JSONObject) {
        val id = current.getString("id")
        LaunchedEffect(id) { kotlin.runCatching { request("/api/attempts/$id/view", "POST") } }
        Text("Результат", style = MaterialTheme.typography.headlineMedium)
        if (result.optBoolean("overdue")) Text("Сдано после окончания времени", color = MaterialTheme.colorScheme.error)
        for (section in objects(result.optJSONArray("sections"))) {
            var expanded by remember(section.getString("label")) { mutableStateOf(false) }
            TextButton({ expanded = !expanded }) {
                Text("${section.getString("label")} · ${section.getInt("score")}/${section.getInt("total")}")
            }
            if (expanded) for (answer in objects(section.optJSONArray("answers"))) {
                Text(answer.getString("prompt"))
                Text(answer.getString("explanation"), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (result.optBoolean("writingSubmitted")) {
            OutlinedButton({ execute { advice = request("/api/attempts/$id/feedback", "POST").getString("feedback") } }, enabled = !busy) {
                Text("Получить разбор письма")
            }
            advice?.let { Text(it) }
            val drill = saved.getString("drill", null)
            if (current.getString("mode") == "mock" && drill == null) {
                Button({ execute {
                    saved.edit().putString("mock", id).apply()
                    start("practice")
                } }, enabled = !busy) { Text("Потренировать грамматику") }
            } else if (current.getString("mode") == "mock" && retest == null) {
                Button({ execute { retest = request("/api/attempts/$id/practice?completed=$drill", "POST").getString("prompt") } },
                    enabled = !busy) { Text("Открыть новое письмо") }
            }
            retest?.let { prompt ->
                Text(prompt)
                if (retestDone) Text("Новое письмо сохранено.")
                else {
                    OutlinedTextField(writing, { writing = it; persist() }, label = { Text("Новое письмо") }, minLines = 6)
                    Button({ execute {
                        request("/api/attempts/$id/retest", "PUT", JSONObject().put("writing", writing))
                        retestDone = true
                    } }, enabled = !busy && writing.isNotBlank()) { Text("Сдать новое письмо") }
                }
            }
        }
        val parent = saved.getString("mock", null)
        if (current.getString("mode") == "practice" && parent != null) {
            Button({ execute {
                saved.edit().putString("drill", id).putString("id", parent).putString("mode", "mock").putInt("step", 0).apply()
                writing = ""
                load()
            } }, enabled = !busy) { Text("Вернуться к письму") }
        }
        OutlinedButton({
            saved.edit().remove("id").remove("mock").remove("drill").apply()
            attempt = null; advice = null; retest = null; retestDone = false
        }, enabled = !busy) { Text("К началу") }
    }

    private fun play(file: String) {
        player?.release()
        player = MediaPlayer().apply {
            setDataSource("${base.trimEnd('/')}/api/audio/$file")
            setOnPreparedListener {
                played = played + file
                persist()
                it.start()
            }
            setOnErrorListener { _, _, _ -> error = "Не удалось воспроизвести запись."; true }
            prepareAsync()
        }
    }

    private fun execute(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        lifecycleScope.launch {
            try { action() } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.localizedMessage ?: "Действие не выполнено." }
            finally { busy = false }
        }
    }

    private suspend fun start(mode: String) {
        if (!saved.contains("token")) {
            saved.edit().putString("token", request("/api/sessions", "POST").getString("token")).apply()
        }
        saved.edit().putString("id", UUID.randomUUID().toString()).putString("mode", mode)
            .putInt("step", 0).remove("answers").remove("writing").remove("played").apply()
        load()
    }

    private suspend fun load() {
        val id = requireNotNull(saved.getString("id", null))
        val mode = requireNotNull(saved.getString("mode", null))
        val parent = saved.getString("mock", null)?.takeIf { mode == "practice" }
        val query = if (parent == null) "" else "&parent=$parent"
        val current = request("/api/attempts?mode=$mode&id=$id$query", "POST")
        if (saved.getInt("step", 0) == current.getInt("step")) {
            val payload = JSONObject(saved.getString("answers", "{}") ?: "{}")
            answers = payload.keys().asSequence().associateWith { payload.getInt(it) }
            writing = saved.getString("writing", "") ?: ""
            played = saved.getStringSet("played", emptySet()).orEmpty().toSet()
        } else {
            answers = emptyMap(); writing = ""; played = emptySet()
        }
        attempt = current
        persist()
    }

    private suspend fun submit(current: JSONObject) {
        val data = JSONObject().put("answers", JSONObject(answers)).put("writing", writing)
        attempt = request("/api/attempts/${current.getString("id")}/blocks/${current.getInt("step")}", "PUT", data)
        player?.release(); player = null
        answers = emptyMap(); writing = ""; played = emptySet()
        persist()
    }

    private fun persist() {
        saved.edit().putInt("step", attempt?.optInt("step") ?: 0).putString("answers", JSONObject(answers).toString())
            .putString("writing", writing).putStringSet("played", played).apply()
    }

    private suspend fun request(path: String, method: String, body: JSONObject? = null): JSONObject {
        val endpoint = base.trimEnd('/') + path
        val token = saved.getString("token", null)
        return withContext(Dispatchers.IO) {
            val connection = URI(endpoint).toURL().openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = 5_000
                connection.readTimeout = 35_000
                if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                check(connection.responseCode in 200..299) { "Сервер ответил кодом ${connection.responseCode}." }
                val content = connection.inputStream.bufferedReader().use { it.readText() }
                if (content.isBlank()) JSONObject() else JSONObject(content)
            } finally { connection.disconnect() }
        }
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).map(array::getJSONObject)
}
