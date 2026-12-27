package org.ustami.android

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource

/** Starts an email to the address. A device without an email app offers to copy the address instead. */
@Composable
fun rememberEmailLink(address: String): () -> Unit {
    val links = LocalUriHandler.current
    val context = LocalContext.current
    var missingApp by rememberSaveable { mutableStateOf(false) }
    if (missingApp) AlertDialog({ missingApp = false }, {
        TextButton({
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(address, address))
            missingApp = false
        }) { Text(stringResource(R.string.copy_address)) }
    }, dismissButton = { TextButton({ missingApp = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.no_email_app)) }, text = { Text(address) })
    return { runCatching { links.openUri("mailto:$address") }.onFailure { missingApp = true } }
}
