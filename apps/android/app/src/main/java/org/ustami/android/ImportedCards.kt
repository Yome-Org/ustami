package org.ustami.android

import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** Both sides of a card from an Anki deck. The server has filled in the template and removed what could run or load something. */
class CardPage(json: JSONObject) {
    val title: String = json.getString("title")
    val subtitle: String = json.getString("subtitle")
    private val question = json.getString("question")
    private val answer = json.getString("answer")
    private val css = json.getString("css")
    val questionSounds = strings(json.getJSONArray("question_sounds"))
    val answerSounds = strings(json.getJSONArray("answer_sounds"))

    /** What the button plays. After the answer the question can be heard again too, and what both sides name is played once. */
    fun sounds(answer: Boolean) = if (answer) questionSounds.filter { it !in answerSounds } + answerSounds else questionSounds

    /** The page the way Anki shows it, with its class names, because decks style them. The policy lets nothing in from outside. */
    fun document(answer: Boolean, dark: Boolean): String = """
        <!doctype html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src ${CardMedia.HOST}; font-src ${CardMedia.HOST}; style-src 'unsafe-inline'">
        <style>html{color-scheme:${if (dark) "dark" else "light"}}body{margin:20px;font:20px sans-serif;overflow-wrap:break-word}img{max-width:100%;height:auto}
        .cloze{font-weight:bold;color:blue}.card.nightMode{color:white;background-color:#1c1c1e}.nightMode .cloze{color:lightblue}
        $css</style></head><body dir="auto" class="card card1${if (dark) " nightMode night_mode" else ""}"><div id="qa">${if (answer) this.answer else question}</div></body></html>
        """.trimIndent().replace(SERVER_MEDIA, CardMedia.MEDIA)

    private companion object { const val SERVER_MEDIA = "ustami-media://note/" }
}

/**
 * Gives the page its text and the pictures and fonts that came with its deck. Nothing goes to the network: the host does not
 * exist, and every address is answered here. A web view treats an https page and its files as one place, so fonts load too.
 */
class CardMedia(private val load: suspend (String) -> File) : WebViewClient() {
    private var document = ""

    fun show(view: WebView, page: String) {
        if (page == document) return
        document = page
        // As in Anki, a long question moves up for the answer. The number makes every page a new one.
        view.loadUrl("$HOST/card/${page.hashCode()}#answer")
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    /** Called on a thread of the web view, which may wait. */
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val address = request.url.toString()
        return when {
            request.isForMainFrame && address.startsWith("$HOST/card/") -> WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(document.toByteArray()))
            address.startsWith(MEDIA) -> media(Uri.decode(address.removePrefix(MEDIA).substringBefore('#')))
            else -> refusal()
        }
    }

    private fun media(name: String) = try {
        val file = runBlocking(Dispatchers.Main) { load(name) }
        WebResourceResponse(MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()), null, file.inputStream())
    } catch (_: Exception) { refusal() }

    private fun refusal() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    companion object {
        const val HOST = "https://card.ustami.invalid"
        const val MEDIA = "$HOST/media/"
    }
}

/** One side of an imported card with its sounds. */
@Composable
fun ImportedSide(book: PhraseBook, note: Note, page: CardPage, answer: Boolean) = Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val zoom = (LocalDensity.current.fontScale * 100).toInt()
    val scope = rememberCoroutineScope()
    val media = remember(note.id) { CardMedia { book.media(it, note) } }
    key(note.id) {
        AndroidView({ context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(Color.TRANSPARENT)
                webViewClient = media
                settings.javaScriptEnabled = false
                settings.blockNetworkLoads = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
            }
        }, Modifier.weight(1f).fillMaxWidth(), onRelease = { it.destroy() }) { view ->
            view.settings.textZoom = zoom
            media.show(view, page.document(answer, dark))
        }
    }
    val sounds = page.sounds(answer)
    if (sounds.isNotEmpty()) StudyAction(stringResource(R.string.listen), { scope.launch { book.playSounds(sounds, note) } }, primary = false, icon = R.drawable.ic_volume, modifier = Modifier.padding(12.dp))
}

// Import and export

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSheet(book: PhraseBook, dismiss: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<JSONObject?>(null) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) {
            busy = true
            problem = null
            scope.launch {
                try { report = book.importDecks(file); haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { problem = book.message(failure) } finally { busy = false }
            }
        }
    }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || !busy })) {
        if (busy) KeepScreenOn()
        val done = report
        if (done != null) SheetContent(stringResource(R.string.import_anki), listOfNotNull(if (done.getInt("existing") > 0) stringResource(R.string.imported_existing_note) else null,
            if (done.getInt("cards") > 0) stringResource(R.string.imported_simpler) else null).joinToString("\n")) {
            StudyCard {
                for ((label, name) in listOf(R.string.imported_cards to "cards", R.string.imported_existing to "existing", R.string.imported_skipped to "skipped", R.string.imported_missing to "missing_media"))
                    if (name == "cards" || done.getInt(name) > 0) StudyRow(stringResource(label), trailing = NumberFormat.getIntegerInstance().format(done.getInt(name)))
            }
            Button(dismiss, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.done)) }
        } else SheetContent(stringResource(R.string.import_anki), stringResource(R.string.import_how)) {
            Text(stringResource(R.string.import_languages), color = secondary)
            Text(stringResource(R.string.import_private), color = secondary, style = MaterialTheme.typography.bodySmall)
            Problem(problem)
            // Android does not know the type of these files, and every app that offers them names another one. The server checks the content.
            Button({ chooser.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), !busy) {
                if (busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)) }
                Text(stringResource(if (busy) R.string.importing else R.string.choose_file))
            }
            if (busy) Text(stringResource(R.string.importing_note), color = secondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A locked screen could interrupt a long transfer. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
}

/** Without a [deck] everything goes into the file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(book: PhraseBook, deck: Deck?, dismiss: () -> Unit) {
    var file by remember { mutableStateOf<File?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(attempt) {
        problem = null
        try { file = book.exportDecks(deck) } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { problem = book.message(failure) }
    }
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target ->
        val ready = file
        if (target != null && ready != null) scope.launch {
            problem = null
            try { book.copy(ready, target); saved = true } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { problem = context.getString(R.string.action_failed) }
        }
    }
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetContent(stringResource(R.string.export_anki), stringResource(R.string.export_note)) {
            Problem(problem)
            val ready = file
            when {
                ready != null -> {
                    if (saved) StudyNotice(stringResource(R.string.file_saved))
                    StudyAction(stringResource(R.string.save_file), { saved = false; place.launch(ready.name) }, primary = !saved, icon = R.drawable.ic_import, modifier = Modifier.fillMaxWidth())
                    StudyAction(stringResource(R.string.share_file), {
                        val address = FileProvider.getUriForFile(context, "${context.packageName}.writing-photos", ready)
                        val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        // The system's own sheet reads the name of the file from the clip data.
                        send.clipData = ClipData.newRawUri(ready.name, address)
                        context.startActivity(Intent.createChooser(send, null))
                    }, primary = false, icon = R.drawable.ic_share, modifier = Modifier.fillMaxWidth())
                }
                problem != null -> StudyAction(stringResource(R.string.retry), { attempt++ }, primary = false)
                else -> { KeepScreenOn(); Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp); Text(stringResource(R.string.export_preparing)) } }
            }
        }
    }
}
