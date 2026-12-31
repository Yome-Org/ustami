package org.ustami.android

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import java.net.SocketTimeoutException
import java.util.TimeZone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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
    private val journey = """{"profile":{"email":"learner@example.org"},"attempts":[
        {"id":"m2","mode":"mock","label":"Modelltest","started_at":"2026-02-03T10:00:00Z","submitted_at":"2026-02-03T12:30:00Z","score":43,"total":60,"reviewed":true,
        "outcomes":[{"kind":"fixed","skill":"verb_order","label":"Word order","count":0,"examples":[{"quote":"weil ich Zeit habe","correction":null}]}]},
        {"id":"m1","mode":"mock","label":"Modelltest","started_at":"2026-01-10T10:00:00Z","submitted_at":"2026-01-10T12:30:00Z","score":36,"total":60,"reviewed":true,
        "outcomes":[{"kind":"found","skill":"verb_order","label":"Word order","count":1,"examples":[{"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss"}]}]}],
        "skills":[{"id":"verb_order","label":"Word order","errors":1,"letters":1,"last_check":"correct","state":"fixed","since":"2026-02-03T12:30:00Z"}]}"""
    private var deleted = false
    private var signedIn = false
    private var historyFails = false
    /** Holds the answer to a started attempt, so a scenario can act before it arrives. */
    private var slowStart: CompletableDeferred<Unit>? = null
    /** Holds the feedback of a letter without one, and then its updated result. */
    private var feedback: CompletableDeferred<Unit>? = null
    private var feedbackReady = false
    private var slowResult: CompletableDeferred<Unit>? = null
    private var resultRequested = false
    private var historyLoads = 0
    private val reports = mutableListOf<String>()
    private var severalExams = false
    private var started = ""
    private val twoExams = JSONObject().put("exams", JSONArray(listOf("B1", "B2").map { level -> JSONObject("""{"id":"telc-${level.lowercase()}","title":"telc Deutsch $level",
        "level":"$level","modes":[{"id":"mock","label":"Modelltest"},{"id":"lesen","label":"Lesen"}],"skills":[{"id":"verb_order","label":"Word order"}]}""") })).toString()
    /** The latest attempt is for B2. Both exams have the same skill. */
    private val twoHistories = """{"attempts":[
        {"id":"b2","exam":"telc-b2","mode":"lesen","label":"Lesen","started_at":"2026-02-03T10:00:00Z","submitted_at":"2026-02-03T10:30:00Z","score":7,"total":20,"reviewed":false},
        {"id":"b1","exam":"telc-b1","mode":"lesen","label":"Lesen","started_at":"2026-01-10T10:00:00Z","submitted_at":"2026-01-10T10:30:00Z","score":18,"total":20,"reviewed":false}],
        "skills":[{"id":"verb_order","exam":"telc-b1","label":"Word order","errors":1,"letters":1,"last_check":null,"state":"open"},
        {"id":"verb_order","exam":"telc-b2","label":"Word order","errors":4,"letters":2,"last_check":null,"state":"open"}]}"""
    private val api = object : Api(base = { "test" }) {
        override suspend fun bytes(path: String, method: String, token: String?, body: ByteArray?, contentType: String, timeout: Int): ByteArray {
            if (path == "/api/attempts?all_exams=true") historyLoads++
            return answer(path, method, body).toByteArray()
        }
        private suspend fun answer(path: String, method: String, body: ByteArray?): String = when {
            path == "/api/sessions/current" -> { signedIn = false; "" }
            // The first report fails, so the scenario sees that the text stays.
            path == "/api/reports" -> { reports += String(body!!); if (reports.size == 1) throw ApiError(502, "mail_failed", null) else "" }
            method == "DELETE" -> { deleted = path == "/api/attempts/letter"; "" }
            path == "/api/login/codes" -> """{"id":"code","email":"learner@example.org","expires_at":"2099-01-01T10:15:00Z","resend_at":"2099-01-01T10:01:00Z"}"""
            path == "/api/login" -> if ("482913" in String(body!!)) { signedIn = true; """{"token":"profile"}""" } else throw ApiError(400, "code_invalid", null)
            path == "/api/attempts?all_exams=true" && historyFails -> throw ApiError(503, "unavailable", null)
            path == "/api/attempts?all_exams=true" && signedIn -> journey
            path == "/api/attempts?all_exams=true" && severalExams -> twoHistories
            path == "/api/sessions" -> """{"token":"t"}"""
            path == "/api/attempts?all_exams=true" && deleted -> """{"attempts":[],"skills":[]}"""
            path == "/api/catalog" -> (if (severalExams) twoExams else """{"exams":[{"id":"telc-b1","title":"telc Deutsch B1","sound_check":"/api/audio/telc-b1/check.m4a","modes":[{"id":"mock","label":"Modelltest","blocks":[{"label":"Lesen und Sprachbausteine","minutes":90},{"label":"Hören","minutes":30},{"label":"Schreiben","minutes":30}]},
                {"id":"lesen","label":"Lesen"},{"id":"sprachbausteine","label":"Sprachbausteine"},{"id":"hoeren","label":"Hören"},{"id":"schreiben","label":"Schreiben"}],
                "skills":[{"id":"verb_order","label":"Word order"}]}]}""")
            path == "/api/attempts?all_exams=true" -> """{"attempts":[{"id":"letter","mode":"schreiben","label":"Schreiben","started_at":"2026-01-10T10:00:00Z",
                "submitted_at":"2026-01-10T10:30:00Z","score":0,"total":0,"reviewed":true}],"skills":[]}"""
            path == "/api/attempts/letter/feedback" -> { feedback!!.await(); feedbackReady = true; "" }
            path == "/api/attempts/letter" && feedback != null && !feedbackReady -> JSONObject(letter).put("review", JSONObject.NULL).toString()
            path == "/api/attempts/letter" -> { slowResult?.let { resultRequested = true; it.await() }; letter }
            path.startsWith("/api/audio/") -> "sound"
            else -> { if (path.startsWith("/api/attempts?")) started = path; slowStart?.await(); hearing }
        }
    }

    private val zone = TimeZone.getDefault()

    @Before fun open() {
        // The screenshots show the time of the attempts.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = Store(context, scope, object : Tokens { override fun load(): String? = null; override fun save(token: String) = Unit; override fun clear() = Unit }, api)
        compose.setContent { UstamiTheme(darkTheme = false) { UstamiScreen(store) } }
        appears("Continue with email")
    }

    @After fun close() { scope.cancel(); TimeZone.setDefault(zone) }

    private fun appears(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    // Font rendering differs slightly between macOS and Linux.
    private fun capture(name: String) = compose.onRoot().captureRoboImage("src/test/snapshots/$name.png",
        RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))

    private fun asGuest() { compose.onNodeWithText("Continue without a profile").performClick(); appears("Start Modelltest") }

    private fun tab(name: String) = compose.onNode(hasText(name) and isSelectable()).performClick()

    @Test fun tabsLeadToPracticeProgressAndAbout() {
        asGuest()
        capture("home")
        tab("Practice")
        compose.onNodeWithText("If the feedback on a letter finds a mistake in one of these skills, you will see it here.").assertIsDisplayed()
        compose.onNodeWithText("Modelltest").assertDoesNotExist()
        tab("Settings")
        capture("settings")
        compose.onNodeWithText("About Ustami").performScrollTo().performClick()
        compose.onNodeWithText("not affiliated with telc gGmbH", substring = true).assertIsDisplayed()
        capture("about")
        // Without an email app the address can be copied.
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application).checkActivities(true)
        compose.onNodeWithText("info@yome.network").performClick()
        compose.onNodeWithText("Copy address").performClick()
        assertEquals("info@yome.network", application.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text)
        compose.onNodeWithText("No email app found").assertDoesNotExist()
        Espresso.pressBack()
        compose.onNodeWithText("Report a problem").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Start Modelltest").assertIsDisplayed()
    }

    @Test fun codeOpensTheProfileAndSigningOutReturnsToTheChoice() {
        capture("welcome")
        compose.onNodeWithText("Continue with email").performClick()
        appears("Your email")
        compose.onNodeWithText("Send code").assertIsNotEnabled()
        compose.onNodeWithText("Email").performTextInput("learner@example.org")
        compose.onNodeWithText("Send code").performClick()
        appears("Enter the code")
        val code = compose.onNodeWithContentDescription("Code from the email")
        code.performTextInput("111111")
        appears("This code is wrong. Check the email and try again.")
        code.performTextInput("482913")
        tab("Progress")
        appears("12 points more than last time")
        capture("progress")
        compose.onNodeWithText("Last check: you use it correctly").performScrollTo().performClick()
        appears("Used correctly")
        compose.onNodeWithText("weil ich arbeiten muss").assertExists()
        compose.onNodeWithText("Practise").performClick()
        appears("Check the sound")
        compose.onNodeWithContentDescription("Leave").performClick()
        // The attempt covers the tabs and gives the same one back.
        appears("12 points more than last time")
        tab("Settings")
        aReportKeepsItsTextUntilItIsSent()
        compose.onNodeWithText("learner@example.org").assertExists()
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        appears("Sign out?")
        compose.onAllNodesWithText("Sign out").onLast().performClick()
        appears("Continue without a profile")
        asGuest()
        tab("Progress")
        compose.onNodeWithText("12 points more than last time").assertDoesNotExist()
        tab("Settings")
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        appears("Describe the problem")
        compose.onNodeWithText("Another problem.").assertDoesNotExist()
    }

    private fun aReportKeepsItsTextUntilItIsSent() {
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        appears("Describe the problem")
        compose.onNodeWithText("Send report").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("learner@example.org")).assertExists()
        compose.onNodeWithText("Describe the problem").performTextInput("The recording stops.")
        // The text outlives the form and the screen under it.
        closeReport()
        tab("Home")
        compose.onNodeWithText("Start Modelltest").performScrollTo().performClick()
        appears("Check the sound")
        compose.onNodeWithContentDescription("Leave").performClick()
        appears("Start Modelltest")
        tab("Settings")
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        appears("The recording stops.")
        compose.onNodeWithText("Send report").performScrollTo().performClick()
        appears("The report could not be sent. Try again later or write to support@yome.network.")
        compose.onNodeWithText("The recording stops.").assertExists()
        compose.onNodeWithText("Send report").performScrollTo().performClick()
        appears("Thank you!")
        val report = JSONObject(reports.last())
        assertEquals(listOf("The recording stops.", "learner@example.org", "android"), listOf("message", "email", "platform").map(report::getString))
        compose.onNodeWithText("Close").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Thank you!").fetchSemanticsNodes().isEmpty() }
        // Left for signing out: the next learner on this device must not see it.
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        appears("Describe the problem")
        compose.onNodeWithText("Describe the problem").performTextInput("Another problem.")
        closeReport()
    }

    private fun closeReport() {
        Espresso.pressBack()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Describe the problem").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun theChosenExamSelectsTheHistoryAndTheNextAttempt() {
        severalExams = true
        asGuest()
        // Before a choice the tabs open on the exam of the latest attempt.
        compose.onNodeWithText("telc Deutsch B2").assertIsDisplayed()
        tab("Progress")
        compose.onNodeWithText("7/20").assertExists()
        compose.onNodeWithText("18/20").assertDoesNotExist()
        compose.onNodeWithContentDescription("Exam: telc Deutsch B2").performClick()
        compose.onNodeWithText("telc Deutsch B1").performClick()
        compose.onNodeWithText("18/20").assertExists()
        compose.onNodeWithText("7/20").assertDoesNotExist()
        compose.onNodeWithText("Mistakes in letters: 1").assertExists()
        compose.onNodeWithText("Mistakes in letters: 4").assertDoesNotExist()
        tab("Home")
        compose.onNodeWithText("Start Modelltest").performClick()
        appears("Check the sound")
        assertTrue("exam=telc-b1" in started)
    }

    @Test fun listeningWaitsForTheSoundCheck() {
        asGuest()
        val answer = CompletableDeferred<Unit>().also { slowStart = it }
        compose.onNodeWithText("Start Modelltest").performClick()
        // The learner looks at another tab before the attempt opens.
        tab("Settings")
        compose.onNodeWithText("Report a problem").assertExists()
        answer.complete(Unit)
        appears("Check the sound")
        compose.onNodeWithText("Start").assertIsNotEnabled()
        capture("sound-check")
        compose.onNodeWithContentDescription("Leave").performClick()
        // It gives back the tab it was started from.
        appears("Start Modelltest")
    }

    @Test fun failedHistoryIsNotEmptyAndLeavesSigningInOpen() {
        historyFails = true
        asGuest()
        tab("Progress")
        appears("The history did not load")
        compose.onNodeWithText("No attempts yet").assertDoesNotExist()
        tab("Settings")
        compose.onNodeWithText("Sign in or create a profile").performClick()
        appears("Your email")
        Espresso.pressBack()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Your email").fetchSemanticsNodes().isEmpty() }
        tab("Progress")
        historyFails = false
        compose.onNodeWithText("Try again").performClick()
        appears("Has feedback")
        compose.onNodeWithText("The history did not load").assertDoesNotExist()
        // A list that could not be refreshed stays, but says so.
        historyFails = true
        compose.onNodeWithText("Has feedback").performClick()
        appears("Delete this attempt")
        compose.onNodeWithContentDescription("Close").performClick()
        appears("The history did not load")
        compose.onNodeWithText("Has feedback").assertExists()
        // The owner of a profile is known without the history that holds the address, and so is the privacy note.
        tab("Settings")
        compose.onNodeWithText("random guest ID", substring = true).assertExists()
        compose.onNodeWithText("Sign in or create a profile").performClick()
        appears("Your email")
        compose.onNodeWithText("Email").performTextInput("learner@example.org")
        compose.onNodeWithText("Send code").performClick()
        appears("Enter the code")
        compose.onNodeWithContentDescription("Code from the email").performTextInput("482913")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Enter the code").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("with your email address", substring = true).assertExists()
        compose.onNodeWithText("random guest ID", substring = true).assertDoesNotExist()
    }

    @Test fun letterClosedWhileItsFeedbackLoadsStaysClosed() {
        val answer = CompletableDeferred<Unit>().also { feedback = it }
        val result = CompletableDeferred<Unit>().also { slowResult = it }
        askForFeedback()
        answer.complete(Unit)
        // The feedback is ready, and only the updated result is on its way.
        eventually { resultRequested }
        val loads = closeTheLetter()
        result.complete(Unit)
        // The history is loaded instead, and the letter does not come back over it.
        eventually { historyLoads > loads }
        compose.waitForIdle()
        compose.onNodeWithText("Letter submitted").assertDoesNotExist()
        compose.onNodeWithText("Has feedback").assertExists()
    }

    @Test fun letterClosedBeforeItsFeedbackFailsLeavesACurrentHistory() {
        val answer = CompletableDeferred<Unit>().also { feedback = it }
        askForFeedback()
        val loads = closeTheLetter()
        // Without an answer in time. A refusal by the server takes the same way.
        answer.completeExceptionally(SocketTimeoutException())
        eventually { historyLoads > loads }
        compose.waitForIdle()
        compose.onNodeWithText("Letter submitted").assertDoesNotExist()
    }

    /** For a request that shows nothing on the screen: only idling lets it go on. */
    private fun eventually(condition: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); condition() }

    private fun askForFeedback() {
        asGuest()
        tab("Progress")
        compose.onNodeWithText("Has feedback").performScrollTo().performClick()
        appears("Get feedback on the letter")
        compose.onNodeWithText("Get feedback on the letter").performClick()
        compose.onNodeWithText("Send").performClick()
        compose.waitForIdle()
    }

    private fun closeTheLetter(): Int {
        val loads = historyLoads
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Letter submitted").fetchSemanticsNodes().isEmpty() }
        return loads
    }

    @Test fun pastLetterOpensWithReviewAndIsDeleted() {
        asGuest()
        tab("Progress")
        compose.onNodeWithText("Has feedback").performScrollTo().performClick()
        appears("Word order: the mistake came back")
        capture("review")
        compose.onNodeWithText("Practise: Word order").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Delete this attempt").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        appears("No attempts yet")
        assertTrue(deleted)
    }
}
