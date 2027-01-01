package org.ustami.android

import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var store: Store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(applicationContext, lifecycleScope)
        setContent {
            val dark = store.theme.isDark()
            // The system bars follow the theme, also when it changes while the app is open.
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
            }
            // The system keeps the choice too, so the next launch screen already has the right colour.
            LaunchedEffect(store.theme) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(UiModeManager::class.java).setApplicationNightMode(when (store.theme) {
                    Theme.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                    Theme.LIGHT -> UiModeManager.MODE_NIGHT_NO
                    Theme.DARK -> UiModeManager.MODE_NIGHT_YES
                })
            }
            UstamiTheme(dark) { UstamiScreen(store) }
        }
        // A guest session starts only after the choice, so signing in at once leaves no empty guest behind.
        if (!store.choosing) store.loadHome()
    }

    override fun onStop() { store.player.pause(); store.phrases.silence(); store.enterBackground(); super.onStop() }
    override fun onDestroy() { store.player.release(); store.phrases.player.release(); store.phrases.voice.release(); super.onDestroy() }
}

@Composable
private fun Theme.isDark() = when (this) {
    Theme.SYSTEM -> isSystemInDarkTheme()
    Theme.LIGHT -> false
    Theme.DARK -> true
}

/** Opens web pages in a browser tab over the app, so Back returns to the same place. Browsers without such tabs open them as usual. */
private class PageLinks(private val context: Context, private val toolbar: Int) : UriHandler {
    override fun openUri(uri: String) {
        // Only a page has a tab. Without an email app the caller offers to copy the address, so that failure goes on to it.
        if (!uri.startsWith("http")) return context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
        val extras = Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).putExtras(extras).putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", toolbar)
        try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { Toast.makeText(context, uri, Toast.LENGTH_LONG).show() }
    }
}

/** The learner turned vibration off. */
private object Still : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit }

/** What the screen shows. [open] tells a running section from its sound check. */
private data class Shown(val attempt: JSONObject?, val open: Boolean) {
    val key = attempt?.let { "${it.getString("id")} ${it.getInt("step")} ${it.optJSONObject("result") != null} $open" }.orEmpty()
}

/** The transition between the tabs and a screen over them. */
private fun AnimatedContentTransitionScope<*>.over(fromTabs: Boolean, toTabs: Boolean): ContentTransform = when {
    fromTabs -> slideInVertically(tween(300)) { it } togetherWith ExitTransition.KeepUntilTransitionsFinished
    toTabs -> (EnterTransition.None togetherWith slideOutVertically(tween(250)) { it }).apply { targetContentZIndex = -1f }
    else -> fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(90))
}

@Composable
fun UstamiScreen(store: Store) {
    // Above every screen, so an opened attempt or a new sign-in after an ended session does not drop an unsent report.
    val report = rememberSaveable(saver = ReportDraft.Saver) { ReportDraft() }
    // Signing out leaves nothing for whoever uses the device next.
    LaunchedEffect(store.choosing) { if (store.choosing && !store.profileEnded) report.clear() }
    val context = LocalContext.current
    val toolbar = MaterialTheme.colorScheme.surface.toArgb()
    CompositionLocalProvider(LocalUriHandler provides remember(context, toolbar) { PageLinks(context, toolbar) },
        // One place for the setting, so it covers every vibration in the app.
        LocalHapticFeedback provides if (store.haptics) LocalHapticFeedback.current else Still) {
        if (store.choosing) return@CompositionLocalProvider WelcomeScreen(store)
        val tabs = rememberTabsState()
        Surface(color = MaterialTheme.colorScheme.background) {
            // An attempt slides over the tabs and away from them. What follows inside it replaces the last screen in place.
            AnimatedContent(Shown(store.attempt, store.attempt?.let(store::isOpen) == true), transitionSpec = { over(initialState.attempt == null, targetState.attempt == null) },
                contentKey = { it.key }, label = "attempt") { shown ->
                if (shown.attempt != null) AttemptScreen(store, shown.attempt, shown.open)
                // Studying and entering phrases take the whole screen in the same way.
                else AnimatedContent(tabs.phrases.covers.lastOrNull(), transitionSpec = { over(initialState == null, targetState == null) }, label = "phrases") { cover ->
                    if (cover == null) TabsScreen(store, tabs, report) else PhraseCover(store, tabs.phrases, cover)
                }
            }
        }
        // Whatever is open belongs to the history that is gone.
        LaunchedEffect(store.phrases.era) { if (store.phrases.era != tabs.phrases.era) { tabs.phrases.era = store.phrases.era; tabs.phrases.clear() } }
        store.waiting?.let { practice ->
            LevelSheet(store.exams.find { it.getString("id") == practice.exam }, first = true, { store.waiting = null }) { level -> store.waiting = null; store.startFrom(level, practice) }
        }
        if (store.sessionEnded) AlertDialog({ store.afterSessionEnded(false) },
            { TextButton({ store.afterSessionEnded(true) }) { Text(stringResource(R.string.delete_drafts), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ store.afterSessionEnded(false) }) { Text(stringResource(R.string.keep_drafts)) } },
            title = { Text(stringResource(R.string.session_ended_title)) }, text = { Text(stringResource(R.string.session_ended_text)) })
    }
}

/** Deletion cannot be undone, so it is always confirmed. */
@Composable
fun DeleteAttemptDialog(dismiss: () -> Unit, delete: () -> Unit) = ConfirmDeletion(stringResource(R.string.delete_attempt_title),
    stringResource(R.string.delete_attempt_text), stringResource(R.string.delete), dismiss, delete)

@Composable
fun ConfirmDeletion(title: String, text: String, action: String, dismiss: () -> Unit, delete: () -> Unit) = AlertDialog(dismiss,
    { TextButton(delete) { Text(action, color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(title) }, text = { Text(text) })

/** Explicit consent before the first upload. */
@Composable
fun ConsentDialog(title: String, text: String, dismiss: () -> Unit, agree: () -> Unit) = AlertDialog(dismiss,
    { TextButton(agree) { Text(stringResource(R.string.send)) } }, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.do_not_send)) } },
    title = { Text(title) }, text = { Text(text) })
