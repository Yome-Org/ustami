package org.ustami.android

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun WritingPhotoInput(letter: String, useText: (String) -> Unit, consent: Boolean, agree: () -> Unit, recognize: suspend (ByteArray) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingCamera by rememberSaveable { mutableStateOf<String?>(null) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var text by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }

    fun run(bytes: ByteArray) {
        scope.launch {
            busy = true; error = null; text = null
            try { text = recognize(bytes) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = describe(context, failure) }
            finally { busy = false }
        }
    }
    fun select(uri: Uri, temporary: File? = null) {
        scope.launch {
            busy = true
            error = null
            text = null
            photo = null
            try { photo = withContext(Dispatchers.IO) { jpeg(context.contentResolver, uri) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = context.getString(R.string.photo_not_opened) }
            finally { temporary?.delete(); busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) select(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val name = pendingCamera
        pendingCamera = null
        if (name != null) {
            val file = File(context.cacheDir, "writing-photos/$name")
            if (captured) select(FileProvider.getUriForFile(context, "${context.packageName}.writing-photos", file), file)
            else file.delete()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({
            try {
                val directory = File(context.cacheDir, "writing-photos").apply { mkdirs() }
                val file = File.createTempFile("letter-", ".jpg", directory)
                pendingCamera = file.name
                camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.writing-photos", file))
            } catch (_: Exception) {
                pendingCamera?.let { File(context.cacheDir, "writing-photos/$it").delete() }
                pendingCamera = null
                error = context.getString(R.string.camera_unavailable)
            }
        }, enabled = !busy) { Text(stringResource(R.string.take_photo)) }
        OutlinedButton({ picker.launch("image/*") }, enabled = !busy) { Text(stringResource(R.string.choose_photo)) }
        photo?.let { bytes ->
            val preview = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
            if (preview != null) Image(preview, stringResource(R.string.letter_photo), Modifier.heightIn(max = 180.dp))
            Text(stringResource(R.string.photo_will_be_sent), style = MaterialTheme.typography.bodySmall)
            Button({ if (consent) run(bytes) else asking = true }, enabled = !busy) { Text(stringResource(R.string.recognise_text)) }
        }
        if (asking) ConsentDialog(stringResource(R.string.send_photo_title), stringResource(R.string.send_photo_text),
            { asking = false }) { asking = false; agree(); photo?.let(::run) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        text?.let { recognized ->
            Text(stringResource(R.string.compare_text))
            Text(recognized)
            Button({ useText(recognized); text = null; photo = null }) {
                Text(if (letter.isEmpty()) stringResource(R.string.insert_text) else stringResource(R.string.replace_draft))
            }
            TextButton({ text = null; photo = null }) { Text(stringResource(R.string.keep_draft)) }
        }
    }
}

private fun jpeg(resolver: ContentResolver, uri: Uri): ByteArray {
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val ratio = minOf(1.0, 2048.0 / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * ratio).toInt().coerceAtLeast(1), (info.size.height * ratio).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        val image = requireNotNull(resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        })
        val orientation = resolver.openInputStream(uri)?.use {
            runCatching { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrNull()
        }
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) image else Bitmap.createBitmap(image, 0, 0, image.width, image.height,
            Matrix().apply { postRotate(degrees) }, true).also { image.recycle() }
    }
    return ByteArrayOutputStream().use { output ->
        try { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)); output.toByteArray() }
        finally { bitmap.recycle() }
    }
}
