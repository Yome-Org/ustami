package org.ustami.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The first screen: a profile or guest mode. Both keep the history, a profile also opens it on another device. */
@Composable
fun WelcomeScreen(store: Store) {
    var signingIn by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 32.dp), Arrangement.spacedBy(28.dp)) {
                Column {
                    Text("Ustami", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.welcome_subtitle), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (store.profileEnded) StudyNotice(stringResource(R.string.profile_ended))
                BenefitRow(R.drawable.ic_trend, stringResource(R.string.benefit_progress), stringResource(R.string.benefit_progress_text))
                BenefitRow(R.drawable.ic_devices, stringResource(R.string.benefit_devices), stringResource(R.string.benefit_devices_text))
                BenefitRow(R.drawable.ic_mail, stringResource(R.string.benefit_password), stringResource(R.string.benefit_password_text))
            }
            Column(Modifier.widthIn(max = 520.dp).padding(top = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Button({ signingIn = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.continue_with_email)) }
                TextButton(store::continueAsGuest, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.continue_as_guest)) }
                Text(stringResource(R.string.welcome_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
    if (signingIn) SignInSheet(store) { signingIn = false }
}

/** The profile behind the icon in the header: signing in for a guest, the address and signing out for a profile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSheet(store: Store, dismiss: () -> Unit) {
    val email = store.email ?: return SignInSheet(store, dismiss)
    var signingOut by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetContent(stringResource(R.string.profile), email) {
            StudyAction(stringResource(R.string.sign_out), { signingOut = true }, primary = false)
            TextButton({ deleting = true }) { Text(stringResource(R.string.delete_profile), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (signingOut) AlertDialog({ signingOut = false }, { TextButton({ dismiss(); store.signOut() }) { Text(stringResource(R.string.sign_out)) } },
        dismissButton = { TextButton({ signingOut = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.sign_out_title)) }, text = { Text(stringResource(R.string.sign_out_text)) })
    if (deleting) ConfirmDeletion(stringResource(R.string.delete_profile_title), stringResource(R.string.delete_profile_text), stringResource(R.string.delete_profile),
        { deleting = false }) { dismiss(); store.deleteProfile() }
}

/** Two steps in one sheet: the email address, then the code from the email. Signing in and creating a profile are the same. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInSheet(store: Store, dismiss: () -> Unit) {
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { SignInSteps(store, dismiss) }
}

@Composable
private fun SignInSteps(store: Store, done: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf<JSONObject?>(null) }
    var entering by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try { action() } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { problem = describe(context, failure); code = "" }
            finally { busy = false }
        }
    }
    fun request(address: String) = run { sent = store.requestCode(address); code = ""; entering = true }
    fun send() {
        val address = email.trim().lowercase()
        val last = sent
        // After a step back the code from a moment ago is still good.
        if (last != null && last.getString("email") == address && secondsUntil(last.getString("resend_at")) > 0) entering = true else request(address)
    }

    val last = sent
    if (!entering || last == null) SheetContent(stringResource(R.string.your_email), stringResource(R.string.your_email_text)) {
        OutlinedTextField(email, { email = it; problem = null }, Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
            label = { Text(stringResource(R.string.email)) }, isError = problem != null, supportingText = problem?.let { { Text(it) } }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if ('@' in email) send() }))
        Button(::send, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy && '@' in email) { Text(stringResource(R.string.send_code)) }
        val links = LocalUriHandler.current
        TextButton({ links.openUri(PRIVACY_POLICY) }) { Text(stringResource(R.string.privacy_policy)) }
    } else SheetContent(stringResource(R.string.enter_code), stringResource(R.string.enter_code_text, last.getString("email"))) {
        CodeField(code, { value ->
            // The field stays enabled while the code is checked, otherwise the keyboard would close.
            if (!busy && value != code) {
                code = value
                if (value.isNotEmpty()) problem = null
                if (value.length == CODE_LENGTH) run { store.signIn(last.getString("id"), value); done() }
            }
        }, invalid = problem)
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        var wait by remember(last) { mutableLongStateOf(secondsUntil(last.getString("resend_at"))) }
        LaunchedEffect(last) { while (wait > 0) { delay(1000); wait = secondsUntil(last.getString("resend_at")) } }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            TextButton({ entering = false; code = ""; problem = null }, enabled = !busy) { Text(stringResource(R.string.change_email)) }
            TextButton({ request(last.getString("email")) }, enabled = !busy && wait <= 0) {
                Text(if (wait > 0) stringResource(R.string.resend_in, wait) else stringResource(R.string.resend))
            }
        }
    }
}

/** How one skill developed: the mistakes with their corrections, the practice and the letters that proved it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillSheet(store: Store, skill: JSONObject, done: List<JSONObject>, dismiss: () -> Unit) {
    val id = skill.getString("id")
    val steps = done.flatMap { entry -> objects(entry.optJSONArray("outcomes")).filter { it.getString("skill") == id }.map { entry to it } }
    ModalBottomSheet(dismiss) {
        SheetContent(skill.getString("label"), skillProgress(skill.takeIf { it.has("errors") })) {
            Button({ dismiss(); store.start("drill", skill = id) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.practise)) }
            for ((entry, outcome) in steps) {
                val kind = outcome.getString("kind")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(outcomeIcon(kind)), null, Modifier.size(24.dp), if (kind == "fixed" || kind == "practised") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(when (kind) {
                            "fixed" -> R.string.step_fixed
                            "practised" -> R.string.step_practised
                            "repeated" -> R.string.step_repeated
                            else -> R.string.step_found
                        }), style = MaterialTheme.typography.titleSmall)
                        Text(local(entry.getString("submitted_at")).orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        for (example in objects(outcome.optJSONArray("examples"))) {
                            val correction = example.text("correction")
                            Text(example.getString("quote"), textDecoration = if (correction == null) null else TextDecoration.LineThrough,
                                fontStyle = if (correction == null) FontStyle.Italic else null, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            correction?.let { Text(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetContent(title: String, detail: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** What the latest letters and practice say about a skill. */
@Composable
fun skillProgress(state: JSONObject?): String = when {
    state == null -> stringResource(R.string.no_letter_data)
    state.optString("state") == "fixed" -> stringResource(R.string.last_check_correct)
    state.optString("state") == "practised" -> stringResource(R.string.practised_waiting)
    state.text("last_check") == "repeated" -> stringResource(R.string.last_check_repeated)
    else -> stringResource(R.string.mistakes_in_letters, state.getInt("errors"))
}

fun month(raw: String): String = OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("LLLL yyyy"))
    .replaceFirstChar { it.titlecase() }

private fun secondsUntil(raw: String): Long = Duration.between(OffsetDateTime.now(), OffsetDateTime.parse(raw)).seconds.coerceAtLeast(0)
