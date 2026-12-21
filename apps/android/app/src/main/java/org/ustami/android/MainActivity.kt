package org.ustami.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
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
        store.loadHome()
    }

    override fun onStop() { store.player.pause(); super.onStop() }
    override fun onDestroy() { store.player.release(); super.onDestroy() }
}

@Composable
fun UstamiScreen(store: Store) {
    var leaving by remember { mutableStateOf(false) }
    val current = store.attempt
    val result = current?.optJSONObject("result")
    val leave = { if (current != null && result == null && !current.isNull("deadline")) leaving = true else store.leave() }
    BackHandler(enabled = current != null) { leave() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Ustami", style = MaterialTheme.typography.headlineLarge)
                if (current != null) TextButton(leave, enabled = !store.busy) { Text(if (result == null) "Выйти" else "К началу") }
            }
            if (store.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            store.error?.let { StudyNotice(it, error = true) }
            when {
                current == null -> Home(store)
                result != null -> ResultScreen(store, current, result)
                else -> current.optJSONObject("block")?.let { block ->
                    val needsSound = block.getJSONArray("audio").length() > 0 && !store.soundChecked
                    if (!block.getBoolean("ready") || needsSound) ReadyScreen(store, current, block) else ExamScreen(store, current, block)
                }
            }
        }
    }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false; store.leave() }) { Text("Выйти из раздела") } },
        dismissButton = { TextButton({ leaving = false }) { Text("Остаться") } },
        text = { Text("Ответы сохранятся, но таймер продолжит идти.") })
}

@Composable
private fun Home(store: Store) {
    val exam = store.exam
    if (exam == null) {
        if (!store.busy) Button({ store.loadHome() }) { Text("Повторить") }
    } else {
        Text("Подготовка к ${exam.getString("title")}", style = MaterialTheme.typography.headlineSmall)
        val works = objects(store.history.optJSONArray("attempts"))
        val open = works.filter { it.isNull("submitted_at") }
        if (open.isNotEmpty()) {
            Text("Не закончено", style = MaterialTheme.typography.titleLarge)
            for (entry in open.take(5)) OutlinedButton({ store.open(entry.getString("id")) }, enabled = !store.busy) {
                Text("Продолжить: ${entry.getString("label")}, ${local(entry.getString("started_at"))}")
            }
            HorizontalDivider()
        }
        for (mode in objects(exam.getJSONArray("modes"))) {
            val id = mode.getString("id")
            val label = mode.getString("label")
            val title = when (id) { "mock" -> "Начать $label"; "schreiben" -> "Написать письмо"; else -> "Тренировка $label" }
            StudyAction(title, { store.start(id) }, enabled = !store.busy, primary = id == "mock")
        }
        Section("Навыки") {
            val states = objects(store.history.optJSONArray("skills")).associateBy { it.getString("id") }
            for (skill in objects(exam.getJSONArray("skills"))) {
                val state = states[skill.getString("id")]
                Column(Modifier.fillMaxWidth().clickable(enabled = !store.busy, onClickLabel = "Тренировать") { store.start("drill", skill = skill.getString("id")) }.padding(vertical = 8.dp)) {
                    Text(skill.getString("label"))
                    Text(when (state?.text("last_check")) {
                        "correct" -> "Последняя проверка: применяешь верно"
                        "repeated" -> "Последняя проверка: ошибка повторилась"
                        else -> state?.let { "Ошибок в письмах: ${it.getInt("errors")}" } ?: "Пока нет данных из писем"
                    }, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        val done = works.filter { !it.isNull("submitted_at") }
        if (done.isNotEmpty()) Section("История (${done.size})") {
            for (entry in done) Row(Modifier.fillMaxWidth().clickable(enabled = !store.busy) { store.open(entry.getString("id")) }.padding(vertical = 8.dp), Arrangement.SpaceBetween) {
                Column {
                    Text(entry.getString("label"))
                    Text(local(entry.getString("submitted_at")).orEmpty(), style = MaterialTheme.typography.bodySmall)
                }
                Text(if (entry.getInt("total") > 0) "${entry.getInt("score")}/${entry.getInt("total")}" else if (entry.getBoolean("reviewed")) "Есть разбор" else "Без разбора")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Отправлять письма и фото в OpenAI для разбора", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Switch(store.consent, store::allowAi)
        }
    }
    if (BuildConfig.DEBUG) OutlinedTextField(store.address, store::connect, label = { Text("Адрес API") })
    Text("Независимый проект, не связан с telc gGmbH.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by remember(title) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text((if (expanded) "▾ " else "▸ ") + title) }
    if (expanded) Column(content = content)
}

/** Экран перед блоком. Таймер ещё не идёт: можно передохнуть, а для Hören проверить звук. */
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
    if (!current.isNull("deadline")) Text("Таймер этого раздела уже идёт.", color = MaterialTheme.colorScheme.error)
    else if (block.getInt("minutes") > 0) Text("На раздел ${block.getInt("minutes")} минут. Таймер начнётся, когда нажмёшь «Начать».")
    if (audio.isNotEmpty()) {
        Text("Проверка перед Hören", style = MaterialTheme.typography.titleLarge)
        Text(if (block.getBoolean("audio_once")) "Каждую запись можно включить один раз. Диктор объяснит, когда читать задания и когда слушать."
            else "На тренировке записи можно повторять. Диктор объяснит, когда читать задания и когда слушать.")
        if (store.downloadFailed) {
            Text("Записи не загрузились. Проверь связь, таймер ещё не запущен.", color = MaterialTheme.colorScheme.error)
            OutlinedButton({ scope.launch { store.downloadAudio() } }) { Text("Загрузить ещё раз") }
        } else if (store.downloaded < audio.size + (if (store.sample == null) 0 else 1)) {
            Text("Загружаем записи на устройство")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Text("Записи загружены, интернет больше не нужен.")
            if (store.player.volume < 0.3f) Text("Громкость низкая, прибавь звук кнопками.", color = MaterialTheme.colorScheme.error)
            val sample = store.sample
            OutlinedButton({ tried = true; sample?.let { store.play(it, 0) } }, enabled = sample != null && !store.player.playing) {
                Text(if (store.player.playing) "Звучит образец…" else if (tried) "Проверить ещё раз" else "Проверить звук")
            }
            if (tried || sample == null) {
                Text("Слышно «Nummer eins, Nummer zwei, Nummer drei»?")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ heard = true; help = false }) { Text("Слышу хорошо") }
                    OutlinedButton({ heard = false; help = true }) { Text("Не слышу") }
                }
                if (heard) Text("Можно начинать.")
                if (help) Text("Прибавь громкость мультимедиа, отключи или заново подключи наушники и проверь, куда идёт звук. Затем нажми «Проверить ещё раз».")
            }
        }
    }
    Button({
        store.player.stop()
        if (audio.isNotEmpty()) store.confirmSound()
        if (!block.getBoolean("ready")) store.begin()
    }, enabled = !store.busy && (audio.isEmpty() || heard && store.downloaded >= audio.size && store.audioReady())) { Text("Начать") }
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
        WritingPhotoInput(store.writing, store::write, store.consent, { store.allowAi(true) }, store::transcribe)
        OutlinedTextField(store.writing, store::write, Modifier.fillMaxWidth(), label = { Text("Текст письма") }, minLines = 8,
            // Подсказки клавиатуры исправили бы ошибки, которые нужно увидеть в разборе.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false))
        Text("Слов: ${store.writing.split(Regex("\\s+")).count { it.isNotEmpty() }}", style = MaterialTheme.typography.bodySmall)
    }
    Button({ store.submit() }, enabled = !store.busy && (current.getString("mode") != "schreiben" || store.writing.isNotBlank())) { Text("Сдать раздел") }
}

@Composable
private fun Timer(deadline: String) {
    val end = remember(deadline) { OffsetDateTime.parse(deadline) }
    var seconds by remember(deadline) { mutableLongStateOf(Duration.between(OffsetDateTime.now(), end).seconds.coerceAtLeast(0)) }
    LaunchedEffect(deadline) { while (true) { seconds = Duration.between(OffsetDateTime.now(), end).seconds.coerceAtLeast(0); delay(1000) } }
    if (seconds == 0L) Text("Время вышло. Раздел можно сдать, он будет отмечен как поздний.", color = MaterialTheme.colorScheme.error)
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
        Text("${clock(player.time)} из ${clock(player.duration)}", style = MaterialTheme.typography.bodySmall)
        if (player.playing) {
            LaunchedEffect(path) { while (true) { delay(500); player.tick() } }
            // Запись идёт несколько минут с паузами, экран за это время не должен погаснуть.
            val view = LocalView.current
            DisposableEffect(path) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        }
    }
    when {
        once && path in store.played -> Text("Запись прослушана.")
        mine && player.playing -> if (once) Text("Запись идёт. Следуй инструкциям диктора.", style = MaterialTheme.typography.bodySmall)
            else OutlinedButton({ player.pause() }) { Text("Пауза") }
        else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ if (mine) player.resume() else store.play(path) }, enabled = !player.playing) {
                Text(if (position > 0) "Продолжить с ${clock(position)}" else "Воспроизвести запись")
            }
            if (!once && position > 0) OutlinedButton({ store.play(path, 0) }, enabled = !player.playing) { Text("Сначала") }
        }
    }
}

@Composable
private fun ResultScreen(store: Store, current: JSONObject, result: JSONObject) {
    val id = current.getString("id")
    var asking by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { store.markViewed(id) }
    Text(if (result.optJSONArray("sections")?.length() == 0) "Письмо сдано" else "Результат", style = MaterialTheme.typography.headlineMedium)
    if (result.optBoolean("overdue")) Text("Сдано после окончания времени", color = MaterialTheme.colorScheme.error)
    for (section in objects(result.optJSONArray("sections"))) Section("${section.getString("label")} · ${section.getInt("score")}/${section.getInt("total")}") {
        for (answer in objects(section.getJSONArray("answers"))) Column(Modifier.padding(vertical = 8.dp)) {
            val passed = answer.getBoolean("passed")
            Text(answer.getString("prompt"), fontWeight = FontWeight.Bold)
            Text((if (passed) "✓ " else "✗ ") + "Твой ответ: ${answer.text("selected") ?: "нет"}")
            if (!passed) Text("Правильно: ${answer.getString("correct")}")
            Text(answer.getString("explanation"), style = MaterialTheme.typography.bodySmall)
        }
    }
    val writing = current.optJSONObject("writing")
    if (writing != null) {
        Section("Твоё письмо") { TaskText(writing); Text(writing.getString("letter"), Modifier.padding(top = 12.dp)) }
        val review = current.optJSONObject("review")
        if (review != null) {
            ReviewText(review)
            OutlinedButton({ store.start("drill", parent = id) }, enabled = !store.busy) {
                Text(current.optJSONObject("skill")?.let { "Потренировать: ${it.getString("label")}" } ?: "Короткая тренировка")
            }
        } else {
            Button({ if (store.consent) store.review() else asking = true }, enabled = !store.busy) { Text("Получить разбор письма") }
            if (store.busy) Text("Разбор обычно занимает до минуты.", style = MaterialTheme.typography.bodySmall)
        }
    }
    // Цикл продолжается от самого письма или от письма, после которого была тренировка.
    (if (writing != null) id else current.text("parent"))?.let { source ->
        val next = { store.start("schreiben", parent = source) }
        // Пока разбора нет, главное действие на экране — получить его.
        if (writing != null && current.isNull("review")) OutlinedButton(next, enabled = !store.busy) { Text("Написать новое письмо") }
        else Button(next, enabled = !store.busy) { Text("Написать новое письмо") }
        Text("Писем может быть сколько угодно. Следующая тема будет другой.", style = MaterialTheme.typography.bodySmall)
    }
    if (asking) ConsentDialog("Отправить письмо в OpenAI?", "Текст письма и задание уйдут в OpenAI, чтобы получить разбор. Приложение не добавляет к нему имя и контакты, но сам текст уходит целиком, поэтому не пиши в нём настоящие личные данные. Согласие можно отозвать на главном экране.",
        { asking = false }) { asking = false; store.allowAi(true); store.review() }
}

@Composable
private fun ReviewText(review: JSONObject) {
    Text("Разбор", style = MaterialTheme.typography.titleLarge)
    Text(review.getString("summary"))
    review.optJSONObject("focus")?.let { focus ->
        val label = focus.getString("label")
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            Text(when (focus.getString("status")) {
                "correct" -> "$label: получилось"
                "repeated" -> "$label: ошибка повторилась"
                else -> "$label: в этом письме не проверить"
            }, fontWeight = FontWeight.Bold)
            focus.text("quote")?.let { Text("«$it»") }
            Text(focus.getString("comment"))
        } }
    }
    val points = objects(review.optJSONArray("points"))
    if (points.isNotEmpty()) Text("Пункты задания", fontWeight = FontWeight.Bold)
    for (point in points) {
        val unconfirmed = point.optString("status") == "unconfirmed"
        Text((if (point.getBoolean("covered")) "✓ " else if (unconfirmed) "? " else "✗ ") + point.getString("point"))
        if (unconfirmed) Text("AI не нашёл точную цитату. Проверь этот пункт ещё раз.", style = MaterialTheme.typography.bodySmall)
    }
    val errors = objects(review.optJSONArray("errors"))
    if (errors.isNotEmpty()) Text("Что исправить", fontWeight = FontWeight.Bold)
    for (error in errors) Column {
        error.text("label")?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
        Text(error.getString("quote"), textDecoration = TextDecoration.LineThrough)
        Text(error.getString("correction"), fontWeight = FontWeight.Bold)
        Text(error.getString("explanation"), style = MaterialTheme.typography.bodySmall)
    }
    Text("Разбор составил AI. Это учебная подсказка, а не оценка экзамена.", style = MaterialTheme.typography.bodySmall)
}

/** Явное согласие до первой отправки. */
@Composable
fun ConsentDialog(title: String, text: String, dismiss: () -> Unit, agree: () -> Unit) = AlertDialog(dismiss,
    { TextButton(agree) { Text("Отправить") } }, dismissButton = { TextButton(dismiss) { Text("Не отправлять") } },
    title = { Text(title) }, text = { Text(text) })
