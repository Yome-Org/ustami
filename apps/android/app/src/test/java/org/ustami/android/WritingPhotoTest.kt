package org.ustami.android

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ActivityScenario
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Robolectric cannot decode with ImageDecoder. Every photo gets its own width, so the pages can be told apart. */
@Implements(ImageDecoder::class)
class PhotoDecoder {
    companion object {
        private val decoded = AtomicInteger()

        @JvmStatic @Implementation
        fun decodeBitmap(source: ImageDecoder.Source, listener: ImageDecoder.OnHeaderDecodedListener): Bitmap =
            Bitmap.createBitmap(40 * decoded.incrementAndGet(), 60, Bitmap.Config.ARGB_8888)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-xhdpi", shadows = [PhotoDecoder::class])
class WritingPhotoTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var open by mutableStateOf(true)
    private val sent = mutableListOf<List<ByteArray>>()

    /** The gallery returns one photo each time. */
    private val gallery = object : ActivityResultRegistry(), ActivityResultRegistryOwner {
        override val activityResultRegistry get() = this
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            val photo = Uri.parse("content://gallery/letter")
            dispatchResult(requestCode, if (contract is ActivityResultContracts.PickMultipleVisualMedia) listOf(photo) else photo)
        }
    }

    private fun show(scenario: ActivityScenario<ComponentActivity>) = scenario.onActivity { activity ->
        activity.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides gallery) {
                Column { if (open) WritingPhotoInput("", {}, true, {}, { sent += it; "Liebe Nora" }) }
            }
        }
    }

    private fun appears(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun recognise(): List<ByteArray> {
        val before = sent.size
        compose.onNodeWithText("Recognise text").performClick()
        compose.waitUntil(10_000) { sent.size > before }
        appears("Liebe Nora")
        return sent.last()
    }

    @Test fun firstPageSurvivesARestartAndLeavesWithTheLetter() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            show(scenario)
            compose.onNodeWithText("Choose photos").performClick()
            appears("Page 1")
            val first = recognise().single()

            scenario.recreate()
            show(scenario)
            appears("Page 1")
            compose.onNodeWithText("Choose photos").performClick()
            appears("Page 2")
            val pages = recognise()
            assertEquals(2, pages.size)
            assertArrayEquals(first, pages[0])

            lateinit var directory: File
            scenario.onActivity { directory = File(it.cacheDir, "writing-photos") }
            assertEquals(2, directory.list()!!.size)
            compose.onNodeWithContentDescription("Remove page 1").performClick()
            compose.waitForIdle()
            assertEquals(1, directory.list()!!.size)
            open = false
            compose.waitForIdle()
            assertEquals(0, directory.list()!!.size)
        }
    }
}
