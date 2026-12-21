package org.ustami.android

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val light = lightColorScheme(
    primary = Color(0xFF0B6049), onPrimary = Color.White, primaryContainer = Color(0xFFDCEBE1),
    onPrimaryContainer = Color(0xFF142D28), background = Color(0xFFF2F5EE), surface = Color(0xFFFAFCF7),
    onSurface = Color(0xFF142D28), onSurfaceVariant = Color(0xFF4D6257), outline = Color(0xFF73897C),
    error = Color(0xFF982E2A), errorContainer = Color(0xFFFBE4E0), onErrorContainer = Color(0xFF631E1A),
)
private val dark = darkColorScheme(
    primary = Color(0xFF96D8B7), onPrimary = Color(0xFF093728), primaryContainer = Color(0xFF164C39),
    onPrimaryContainer = Color(0xFFDCEBE1), background = Color(0xFF121D18), surface = Color(0xFF18261F),
    onSurface = Color(0xFFE2EEE6), onSurfaceVariant = Color(0xFFB2C7BC), outline = Color(0xFF94A99D),
)
private val shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp))

@Composable
fun UstamiTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) dark else light, shapes = shapes, content = content)
}

@Composable
fun StudyAction(label: String, onClick: () -> Unit, enabled: Boolean = true, primary: Boolean = true) {
    val modifier = Modifier.heightIn(min = 48.dp)
    if (primary) Button(onClick, modifier, enabled) { Text(label) }
    else OutlinedButton(onClick, modifier, enabled) { Text(label) }
}

@Composable
fun StudyNotice(message: String, error: Boolean = false) {
    val color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val text = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = color,
        contentColor = text, shape = MaterialTheme.shapes.medium) {
        Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
