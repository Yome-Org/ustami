package org.ustami.android

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-xhdpi")
class HomeVisualTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val hearing = """{"id":"hearing","mode":"mock","label":"Modelltest","step":1,"deadline":null,"result":null,"block":{"label":"Hören","minutes":30,
        "ready":false,"audio_once":true,"audio":["/api/audio/telc-b1/hoeren-1.m4a"],"writing":null,"parts":[]}}"""
    private val letter = """{"id":"letter","mode":"schreiben","label":"Schreiben","step":0,"deadline":null,"block":null,"result":{"sections":[],"overdue":false},
        "writing":{"prompt":"Nora schreibt dir.","points":["Bedanke dich."],"letter":"Liebe Nora, danke, weil ich muss arbeiten."},
        "review":{"summary":"The letter is clear.","points":[{"point":"Bedanke dich.","covered":true,"quote":null},{"point":"Schlag einen Termin vor.","covered":false,"quote":null,"status":"unconfirmed"}],
        "errors":[{"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss","label":"Word order","explanation":"After weil the verb goes last."}],
        "focus":{"label":"Word order","status":"repeated","quote":"weil ich muss arbeiten","comment":"Try again."}},"skill":{"id":"verb_order","label":"Word order"}}"""
    private var deleted = false
    private val api = object : Api(base = { "test" }) {
        override suspend fun bytes(path: String, method: String, token: String?, body: ByteArray?, contentType: String, timeout: Int): ByteArray = when {
            method == "DELETE" -> { deleted = path == "/api/attempts/letter"; "" }
            path == "/api/sessions" -> """{"token":"t"}"""
            path == "/api/attempts" && deleted -> """{"attempts":[],"skills":[]}"""
            path == "/api/catalog" -> """{"exams":[{"id":"telc-b1","title":"telc Deutsch B1","sound_check":"/api/audio/telc-b1/check.m4a","modes":[{"id":"mock","label":"Modelltest"},
                {"id":"lesen","label":"Lesen"},{"id":"sprachbausteine","label":"Sprachbausteine"},{"id":"hoeren","label":"Hören"},{"id":"schreiben","label":"Schreiben"}],
                "skills":[{"id":"verb_order","label":"Word order"}]}]}"""
            path == "/api/attempts" -> """{"attempts":[{"id":"letter","mode":"schreiben","label":"Schreiben","started_at":"2026-01-10T10:00:00Z",
                "submitted_at":"2026-01-10T10:30:00Z","score":0,"total":0,"reviewed":true}],"skills":[]}"""
            path == "/api/attempts/letter" -> letter
            path.startsWith("/api/audio/") -> "sound"
            else -> hearing
        }.toByteArray()
    }

    @Before fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = Store(context, scope, object : Tokens { override fun load(): String? = null; override fun save(token: String) = Unit }, api)
        compose.setContent { UstamiTheme(darkTheme = false) { UstamiScreen(store) } }
        compose.runOnUiThread { store.loadHome() }
        appears("Start Modelltest")
    }

    @After fun close() { scope.cancel() }

    private fun appears(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    // Font rendering differs slightly between macOS and Linux.
    private fun capture(name: String) = compose.onRoot().captureRoboImage("src/test/snapshots/$name.png",
        RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))

    @Test fun startScreen() = capture("home")

    @Test fun listeningWaitsForTheSoundCheck() {
        compose.onNodeWithText("Start Modelltest").performClick()
        appears("Check the sound")
        compose.onNodeWithText("Start").assertIsNotEnabled()
        capture("sound-check")
    }

    @Test fun pastLetterOpensWithReviewAndIsDeleted() {
        compose.onNodeWithText("▸ History (1)").performScrollTo().performClick()
        compose.onNodeWithText("Has feedback").performScrollTo().performClick()
        appears("Word order: the mistake came back")
        compose.onNodeWithText("Practise: Word order").assertIsDisplayed()
        capture("review")
        compose.onNodeWithText("Delete this attempt").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        appears("Start Modelltest")
        compose.onNodeWithText("▸ History (1)").assertDoesNotExist()
        assertTrue(deleted)
    }
}
