package org.ustami.android

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
        "focus":{"label":"Word order","status":"repeated","quote":"weil ich muss arbeiten","comment":"Try again."},
        "score":{"topic":"met","points":21,"max_points":45,"criteria":[{"id":"schreiben_task","label":"Task points","grade":"B","points":9,"max_points":15,"reason":null,"quote":null},{"id":"schreiben_design","label":"Style and connection","grade":"B","points":9,"max_points":15,"reason":"Friendly and clear, but the sentences hardly connect.","quote":"Liebe Nora, danke"},{"id":"schreiben_accuracy","label":"Grammar and spelling","grade":"C","points":3,"max_points":15,"reason":"The verb is in the wrong place.","quote":"weil ich muss arbeiten"}]}},"skill":{"id":"verb_order","label":"Word order"}}"""
    /** Every part has a result, the one of Lesen 1 is a first estimate. */
    private val allParts get() = run {
        fun part(id: String, label: String, percent: Int, total: Int, estimate: Boolean = false) = """{"id":"$id","label":"$label","percent":$percent,"estimate":$estimate,"results":[
            {"attempt":"m2","submitted_at":"2026-02-03T12:30:00Z","mock":true,"score":${total * percent / 100},"total":$total}]}"""
        fun section(id: String, label: String, percent: Int, estimate: Boolean, vararg parts: String) = """{"id":"$id","label":"$label","percent":$percent,"estimate":$estimate,"parts":[${parts.joinToString()}]}"""
        """{"exam":"telc-b1","points":{"points":112,"max_points":180,"writing_max_points":45,"pass_points":135,"writing_needed":23,"estimate":true},"writing":{"id":"schreiben","label":"Schreiben","percent":60,"estimate":true,"parts":[{"id":"schreiben_task","label":"Task points","percent":100,"estimate":true,"results":[{"attempt":"m2","submitted_at":"2026-02-03T12:30:00Z","mock":true,"score":15,"total":15}]},{"id":"schreiben_design","label":"Style and connection","percent":60,"estimate":true,"results":[{"attempt":"m2","submitted_at":"2026-02-03T12:30:00Z","mock":true,"score":9,"total":15}]},{"id":"schreiben_accuracy","label":"Grammar and spelling","percent":20,"estimate":true,"results":[{"attempt":"m2","submitted_at":"2026-02-03T12:30:00Z","mock":true,"score":3,"total":15}]}]},"readiness":{"percent":90,"estimate":true,"measured":9,"parts":9,"points":139,"key_points":112,"writing_points":27,"pass_points":135,"full_points":155,"missing":null},"sections":[
            ${section("lesen", "Lesen", 75, true, part("lesen-1", "Lesen 1", 80, 5, estimate = true), part("lesen-2", "Lesen 2", 60, 5), part("lesen-3", "Lesen 3", 80, 10))},
            ${section("sprachbausteine", "Sprachbausteine", 55, false, part("sprachbausteine-1", "Sprachbausteine 1", 60, 10), part("sprachbausteine-2", "Sprachbausteine 2", 50, 10))},
            ${section("hoeren", "Hören", 55, false, part("hoeren-1", "Hören 1", 40, 5), part("hoeren-2", "Hören 2", 60, 10), part("hoeren-3", "Hören 3", 60, 5))}],
            "skills":[{"id":"verb_order","label":"Word order","level":"B1","percent":85,"estimate":false,"right":5,"answers":10},
            {"id":"tenses","label":"Tenses and verb forms","level":"B1","percent":60,"estimate":true,"right":0,"answers":0}]}"""
    }
    private val journey get() = """{"profile":{"email":"learner@example.org"},"attempts":[
        {"id":"m2","mode":"mock","label":"Modelltest","started_at":"2026-02-03T10:00:00Z","submitted_at":"2026-02-03T12:30:00Z","score":43,"total":60,"reviewed":true,
        "outcomes":[{"kind":"fixed","skill":"verb_order","label":"Word order","count":0,"examples":[{"quote":"weil ich Zeit habe","correction":null}]}]},
        {"id":"m1","mode":"mock","label":"Modelltest","started_at":"2026-01-10T10:00:00Z","submitted_at":"2026-01-10T12:30:00Z","score":36,"total":60,"reviewed":true,
        "outcomes":[{"kind":"found","skill":"verb_order","label":"Word order","count":1,"examples":[{"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss"}]}]}],
        "skills":[{"id":"verb_order","label":"Word order","errors":1,"letters":1,"last_check":"correct","state":"fixed","since":"2026-02-03T12:30:00Z"}],"progress":[$allParts]}"""
    private val training = """{"id":"training","mode":"drill","label":"Mixed practice","step":0,"deadline":null,"result":null,"practice":"mixed","level":null,
        "block":{"label":"Mixed practice","minutes":0,"ready":true,"audio_once":false,"audio":[],"writing":null,"parts":[],"exercises":[
        {"id":"t1","format":"choice","section":"Cases and endings","level":"A2","prompt":"Ich fahre mit … Bus.","ending":null,"context":null,"hint":null,"options":["der","dem","den"],
        "accept":["dem"],"solution":"Ich fahre mit dem Bus.","explanation":"Mit always takes the dative.","note":"mit + Dativ"},
        {"id":"t2","format":"fix","section":"Tenses","level":"B1","prompt":"Gestern bin ich gearbeitet.","ending":null,"context":null,"hint":null,"options":["habe","hatte","war"],
        "accept":["Gestern habe ich gearbeitet."],"solution":"Gestern habe ich gearbeitet.","explanation":"Arbeiten forms the perfect with haben.","note":null},
        {"id":"t3","format":"input","section":"Tenses","level":"B1","prompt":"Letztes Jahr … wir in Köln.","ending":null,"context":null,"hint":"sein","options":[],
        "accept":["waren"],"solution":"Letztes Jahr waren wir in Köln.","explanation":"The past tense of sein is war.","note":null},
        {"id":"t4","format":"order","section":"Word order","level":"B1","prompt":"Ich bleibe zu Hause,","ending":".","context":null,"hint":null,"options":["bin","weil","krank","ich"],
        "accept":["weil ich krank bin"],"solution":"Ich bleibe zu Hause, weil ich krank bin.","explanation":"After weil the verb goes last.","note":null}]}}"""
    private val trainingResult = """{"id":"training","mode":"drill","label":"Mixed practice","step":0,"deadline":null,"block":null,"practice":"mixed","level":null,
        "result":{"overdue":false,"level_changes":[{"skill":"verb_order","label":"Word order","from":"B1","to":"B2"}],"sections":[{"label":"Word order","score":3,"total":4,"answers":[
        {"prompt":"Ich bleibe zu Hause, …","selected":"weil ich krank bin","correct":"weil ich krank bin","passed":true,"repeated":true,"explanation":"After weil the verb goes last."}]}]}}"""
    /** One of the mistakes again, and its result. */
    private val repair get() = JSONObject(training).put("id", "repair").put("practice", "mistakes").apply {
        getJSONObject("block").run { put("exercises", JSONArray().put(getJSONArray("exercises").getJSONObject(0))) }
    }.toString()
    private val repaired get() = JSONObject(trainingResult).put("id", "repair").put("practice", "mistakes").toString()
    private var openMistakes = 3
    private var trained: JSONObject? = null
    private val vibrations = mutableListOf<HapticFeedbackType>()
    private val vibrator = object : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { vibrations += hapticFeedbackType } }
    private var level: String? = null
    private var levelExam: String? = null
    /** Empty until the learner has said where to start. */
    private val levels get() = level?.let { """[{"exam":"telc-b1","skill":"verb_order","level":"$it"}]""" } ?: "[]"
    private var deleted = false
    private var signedIn = false
    private var historyFails = false
    private var catalogFails = false
    /** The latest attempt was made for B1 on another device. */
    private var newerExam = false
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
        "level":"$level","modes":[{"id":"mock","label":"Modelltest"},{"id":"lesen","label":"Lesen"}],"skills":[{"id":"verb_order","label":"Word order"}],"levels":["A1","A2"]}""") })).toString()
    /** The latest attempt is for B2. Both exams have the same skill. */
    private val twoHistories = """{"attempts":[
        {"id":"b2","exam":"telc-b2","mode":"lesen","label":"Lesen","started_at":"2026-02-03T10:00:00Z","submitted_at":"2026-02-03T10:30:00Z","score":7,"total":20,"reviewed":false},
        {"id":"b1","exam":"telc-b1","mode":"lesen","label":"Lesen","started_at":"2026-01-10T10:00:00Z","submitted_at":"2026-01-10T10:30:00Z","score":18,"total":20,"reviewed":false}],
        "skills":[{"id":"verb_order","exam":"telc-b1","label":"Word order","errors":1,"letters":1,"last_check":null,"state":"open"},
        {"id":"verb_order","exam":"telc-b2","label":"Word order","errors":4,"letters":2,"last_check":null,"state":"open"}],
        "levels":[{"exam":"telc-b2","skill":"verb_order","level":"A2"}]}"""
    private val api = object : Api(base = { "test" }) {
        override suspend fun bytes(path: String, method: String, token: String?, body: ByteArray?, contentType: String, timeout: Int): ByteArray {
            if (path == "/api/attempts?all_exams=true") historyLoads++
            return answer(path, method, body).toByteArray()
        }
        private suspend fun answer(path: String, method: String, body: ByteArray?): String = when {
            path.startsWith("/api/decks") -> """{"decks":[]}"""
            path == "/api/sessions/current" -> { signedIn = false; "" }
            // The first report fails, so the scenario sees that the text stays.
            path == "/api/reports" -> { reports += String(body!!); if (reports.size == 1) throw ApiError(502, "mail_failed", null) else "" }
            // The server refuses one of the choices.
            path == "/api/levels" -> JSONObject(String(body!!)).also { levelExam = it.getString("exam") }.getString("level").let { if (it == "C2") throw ApiError(503, "unavailable", null); level = it; """{"levels":$levels}""" }
            method == "DELETE" -> { deleted = path == "/api/attempts/letter"; "" }
            path == "/api/login/codes" -> """{"id":"code","email":"learner@example.org","expires_at":"2099-01-01T10:15:00Z","resend_at":"2099-01-01T10:01:00Z"}"""
            path == "/api/login" -> if ("482913" in String(body!!)) { signedIn = true; """{"token":"profile"}""" } else throw ApiError(400, "code_invalid", null)
            path == "/api/attempts?all_exams=true" && historyFails -> throw ApiError(503, "unavailable", null)
            path == "/api/attempts?all_exams=true" && signedIn -> journey
            path == "/api/attempts?all_exams=true" && severalExams && newerExam -> JSONObject(twoHistories).run { val all = getJSONArray("attempts"); put("attempts", JSONArray(listOf(all.get(1), all.get(0)))) }.toString()
            path == "/api/attempts?all_exams=true" && severalExams -> twoHistories
            path == "/api/sessions" -> """{"token":"t"}"""
            path == "/api/attempts?all_exams=true" && deleted -> """{"attempts":[],"skills":[]}"""
            path == "/api/catalog" && catalogFails -> throw ApiError(503, "unavailable", null)
            path == "/api/catalog" -> (if (severalExams) twoExams else """{"exams":[{"id":"telc-b1","title":"telc Deutsch B1","sound_check":"/api/audio/telc-b1/check.m4a","modes":[{"id":"mock","label":"Modelltest","blocks":[{"label":"Lesen und Sprachbausteine","minutes":90},{"label":"Hören","minutes":30},{"label":"Schreiben","minutes":30}]},
                {"id":"lesen","label":"Lesen","parts":[{"id":"lesen-1","label":"Lesen 1"},{"id":"lesen-2","label":"Lesen 2"},{"id":"lesen-3","label":"Lesen 3"}]},
                {"id":"sprachbausteine","label":"Sprachbausteine","parts":[{"id":"sprachbausteine-1","label":"Sprachbausteine 1"},{"id":"sprachbausteine-2","label":"Sprachbausteine 2"}]},
                {"id":"hoeren","label":"Hören","parts":[{"id":"hoeren-1","label":"Hören 1"},{"id":"hoeren-2","label":"Hören 2"},{"id":"hoeren-3","label":"Hören 3"}]},{"id":"schreiben","label":"Schreiben"}],
                "skills":[{"id":"verb_order","label":"Word order"}],"levels":["A1","A2","B1","B2","C1","C2"]}]}""")
            path == "/api/attempts?all_exams=true" -> """{"attempts":[{"id":"letter","mode":"schreiben","label":"Schreiben","started_at":"2026-01-10T10:00:00Z",
                "submitted_at":"2026-01-10T10:30:00Z","score":0,"total":0,"reviewed":true}],"skills":[],"mistakes":[{"exam":"telc-b1","count":$openMistakes}],
                "levels":$levels}"""
            path == "/api/attempts/letter/feedback" -> { feedback!!.await(); feedbackReady = true; "" }
            path == "/api/attempts/letter" && feedback != null && !feedbackReady -> JSONObject(letter).put("review", JSONObject.NULL).toString()
            path == "/api/attempts/letter" -> { slowResult?.let { resultRequested = true; it.await() }; letter }
            path.startsWith("/api/audio/") -> "sound"
            "mode=drill" in path && "practice=new" in path && !signedIn && !severalExams -> training
            "practice=mistakes" in path -> repair
            path == "/api/attempts/repair/blocks/0" -> { openMistakes = 0; repaired }
            path == "/api/attempts/training/blocks/0" -> { trained = JSONObject(String(body!!)); trainingResult }
            else -> { if (path.startsWith("/api/attempts?")) started = path; slowStart?.await(); hearing }
        }
    }

    private val zone = TimeZone.getDefault()
    private lateinit var store: Store

    @Before fun open() {
        // The screenshots show the time of the attempts.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val context = ApplicationProvider.getApplicationContext<Context>()
        store = Store(context, scope, object : Tokens { override fun load(): String? = null; override fun save(token: String) = Unit; override fun clear() = Unit }, api)
        compose.setContent { CompositionLocalProvider(LocalHapticFeedback provides vibrator) { UstamiTheme(darkTheme = false) { UstamiScreen(store) } } }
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
        theFirstPracticeAsksWhereToStart()
        shortPracticeExplainsEveryAnswer()
        tab("Settings")
        capture("settings")
        compose.onNodeWithText("Vibration").performScrollTo().performClick()
        tab("Practice")
        vibrations.clear()
        shortPracticeStaysStill()
        tab("Settings")
        compose.onNodeWithText("About Ustami").performScrollTo().performClick()
        compose.onNodeWithText("not affiliated with telc gGmbH", substring = true).assertIsDisplayed()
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

    /** New questions wait for a level. The app asks once, and a level the server refused leaves the question open. */
    private fun theFirstPracticeAsksWhereToStart() {
        fun practise() { compose.onNodeWithText("Word order").performScrollTo().performClick(); appears("Your level of German") }
        practise()
        compose.onNodeWithText("Practically everything, without effort").performScrollTo().performClick()
        appears("The server answered with code 503.")
        compose.onNodeWithText("A1").assertDoesNotExist()
        practise()
        compose.onNodeWithText("I don't know").performScrollTo().performClick()
        appears("Ich fahre mit … Bus.")
        compose.onNodeWithContentDescription("Close").performClick()
        appears("A1")
    }

    /** The setting covers every vibration, here the choice and the verdict. */
    private fun shortPracticeStaysStill() {
        compose.onNodeWithText("Mixed practice").performScrollTo().performClick()
        appears("Ich fahre mit … Bus.")
        compose.onNodeWithText("dem").performScrollTo().performClick()
        compose.onNodeWithText("Check").performClick()
        appears("Correct")
        assertEquals(emptyList<HapticFeedbackType>(), vibrations)
        compose.onNodeWithContentDescription("Close").performClick()
        appears("Mixed practice")
    }

    /** Every format is answered once. The first answer is wrong, and it stays the one that counts. */
    private fun shortPracticeExplainsEveryAnswer() {
        fun press(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
        fun check() = compose.onNodeWithText("Check").performClick()
        fun next() = compose.onNodeWithText("Continue").performClick()
        compose.onNodeWithText("To correct: 3").assertExists()
        press("Mixed practice")
        appears("Ich fahre mit … Bus.")
        compose.onNodeWithText("Check").assertIsNotEnabled()
        press("der")
        check()
        appears("Not quite")
        compose.onNodeWithText("Ich fahre mit dem Bus.").assertExists()
        assertEquals(listOf(HapticFeedbackType.SegmentTick, HapticFeedbackType.Reject), vibrations)
        capture("training")
        next()

        // Leaving keeps the answer, and the round goes on with the next question.
        compose.onNodeWithContentDescription("Close").performClick()
        appears("Mixed practice")
        press("Mixed practice")
        appears("Replace it with")
        press("bin")
        press("habe")
        check()
        appears("Gestern habe ich gearbeitet.")
        next()

        compose.onNodeWithText("Your answer").performTextInput("Waren")
        check()
        appears("Correct")
        next()

        for (part in listOf("weil", "ich", "krank", "bin")) press(part)
        check()
        compose.onNodeWithText("See the result").performClick()
        assertEquals(HapticFeedbackType.Confirm, vibrations.last())
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Word order: level B2 instead of B1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("3 of 4").assertExists()
        compose.onNodeWithText("Earlier mistakes corrected: 1").assertExists()
        val texts = trained!!.getJSONObject("texts")
        assertEquals(listOf("der", "Gestern habe ich gearbeitet.", "Waren", "weil ich krank bin"), listOf("t1", "t2", "t3", "t4").map(texts::getString))
        compose.onNodeWithContentDescription("Close").performClick()
        appears("My mistakes")

        // The last mistake is corrected, so the result does not offer mistakes that the server no longer has.
        press("My mistakes")
        appears("Ich fahre mit … Bus.")
        press("dem")
        check()
        compose.onNodeWithText("See the result").performClick()
        appears("Start mixed practice")
        compose.onNodeWithText("Practise mistakes again").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        appears("Mixed practice")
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
        compose.onNodeWithText("112 in the tasks and 27 in the letter", substring = true).assertExists()
        // A bar opens the results it is made of and starts practice of exactly this part.
        compose.onNodeWithText("Hören 1").performScrollTo().performClick()
        appears("Modelltest, counts twice")
        compose.onNodeWithText("2/5").assertExists()
        compose.onNodeWithText("Practise").performClick()
        appears("Check the sound")
        assertTrue(started, "mode=hoeren-1&" in "$started&")
        compose.onNodeWithContentDescription("Close").performClick()
        appears("12 points more than last time")
        compose.onNodeWithText("Level B1 · Last check: you use it correctly").performScrollTo().performClick()
        appears("Used correctly")
        compose.onNodeWithText("weil ich arbeiten muss").assertExists()
        compose.onNodeWithText("Practise").performClick()
        appears("Check the sound")
        compose.onNodeWithContentDescription("Close").performClick()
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
        compose.onNodeWithContentDescription("Close").performClick()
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
        compose.onNodeWithContentDescription("Close").performClick()
        appears("Start Modelltest")

        // The level is known only for B2, so practice for B1 asks for it.
        tab("Practice")
        compose.onNodeWithText("A2").assertDoesNotExist()
        compose.onNodeWithText("Word order").performScrollTo().performClick()
        appears("Your level of German")
        compose.onNodeWithText("I don't know").performScrollTo().performClick()
        appears("Check the sound")
        assertTrue(started, "mode=drill" in started && "exam=telc-b1" in started)
        assertEquals("telc-b1", levelExam)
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
        compose.onNodeWithContentDescription("Close").performClick()
        // It gives back the tab it was started from.
        appears("Start Modelltest")
    }

    /** The tasks and the history load without each other. */
    @Test fun failedCatalogLeavesTheHistory() {
        catalogFails = true
        compose.onNodeWithText("Continue without a profile").performClick()
        appears("Try again")
        tab("Progress")
        appears("Has feedback")
        compose.onNodeWithText("The history did not load").assertDoesNotExist()
        catalogFails = false
        tab("Practice")
        compose.onNodeWithText("Try again").performClick()
        appears("Mixed practice")
    }

    /** The card of a skill stays open while a newer attempt from another device moves the tabs to another exam. */
    @Test fun theCardOfASkillKeepsItsExam() {
        severalExams = true
        asGuest()
        tab("Progress")
        compose.onNodeWithText("Mistakes in letters: 4").performScrollTo().performClick()
        appears("Practise")
        newerExam = true
        store.loadHome()
        eventually { store.exam!!.getString("id") == "telc-b1" && !store.busy }
        compose.onNodeWithText("Practise").performClick()
        appears("Check the sound")
        assertTrue(started, "mode=drill" in started && "exam=telc-b2" in started)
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
