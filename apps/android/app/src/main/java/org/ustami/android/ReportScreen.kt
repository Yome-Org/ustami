package org.ustami.android

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the learner has typed. It outlives the form and the screen under it, until the report is sent or the learner signs out. */
class ReportDraft(message: String = "", email: String? = null) {
    var message by mutableStateOf(message)
    var email by mutableStateOf(email)
    fun clear() { message = ""; email = null }

    companion object {
        val Saver = listSaver<ReportDraft, String?>({ listOf(it.message, it.email) }, { ReportDraft(it[0].orEmpty(), it[1]) })
    }
}

/** The app and the device a report comes from. The form shows the learner exactly what is sent. */
object ReportContext {
    const val SUPPORT = "support@yome.network"
    /** The same limit as on the server. */
    const val MAX_LENGTH = 4000
    val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val system get() = "Android ${Build.VERSION.RELEASE}"
    val device get() = if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) Build.MODEL else "${Build.MANUFACTURER} ${Build.MODEL}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportSheet(store: Store, draft: ReportDraft, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    // The address the report was sent with, empty without one. Null until it is sent.
    var sent by remember { mutableStateOf<String?>(null) }
    val email = draft.email ?: store.email.orEmpty()
    val tooLong = draft.message.length > ReportContext.MAX_LENGTH

    fun send() {
        busy = true
        problem = null
        scope.launch {
            try {
                store.report(draft.message, email.trim())
                sent = email.trim()
                draft.clear()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                problem = if (failure is IOException || failure is ApiError && failure.code in listOf("invalid_email", "rate_limited")) describe(context, failure)
                    else context.getString(R.string.report_failed, ReportContext.SUPPORT)
            } finally { busy = false }
        }
    }

    // The sheet stays open while sending, otherwise the learner would not know whether to send again.
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || !busy })) {
        val address = sent
        if (address != null) SheetContent(stringResource(R.string.report_thanks), stringResource(if (address.isEmpty()) R.string.report_sent else R.string.report_sent_reply)) {
            Button(dismiss, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.close)) }
        } else SheetContent(stringResource(R.string.report_problem), stringResource(R.string.report_hint)) {
            OutlinedTextField(draft.message, { draft.message = it; problem = null }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text(stringResource(R.string.report_message)) }, isError = tooLong,
                supportingText = if (tooLong) { { Text(stringResource(R.string.report_too_long, ReportContext.MAX_LENGTH)) } } else null,
                minLines = 4, maxLines = 10, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            OutlinedTextField(email, { draft.email = it; problem = null }, Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress }, enabled = !busy,
                label = { Text(stringResource(R.string.report_email)) }, supportingText = { Text(stringResource(R.string.report_email_hint)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email))
            Text(stringResource(R.string.report_context, "Ustami ${ReportContext.version}, ${ReportContext.device}, ${ReportContext.system}"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(::send, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy && draft.message.isNotBlank() && !tooLong) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.report_send))
            }
            val links = LocalUriHandler.current
            // A device without an email app has nothing to open the link with.
            TextButton({ runCatching { links.openUri("mailto:${ReportContext.SUPPORT}") } }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.report_write, ReportContext.SUPPORT))
            }
        }
    }
}
