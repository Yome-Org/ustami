package org.ustami.android

import android.content.Context
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaPlayer

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-xhdpi")
class ExamVisualTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Main)
    private var submitted: JSONObject? = null
    private var unfinished: JSONObject? = null
    /** The path of the recording when the attempt is a Hören part instead of the texts. */
    private var recording: String? = null
    /** The recording of a second part. */
    private var other: String? = null
    private var downloads = 0
    private var offline = false
    /** Holds the next download of the recording. */
    private var hold: CompletableDeferred<Unit>? = null
    private var attemptId = "reading"
    private lateinit var decoder: ShadowMediaPlayer

    private val headlines = listOf("Dach der Schule wird erneuert", "Stadt bittet um Hilfe", "Mehr Busse am Abend", "Museum öffnet später")
    private val ads = listOf("A", "B", "C", "D", NO_AD)
    private fun item(id: String, prompt: String, options: List<String>) = JSONObject().put("id", id).put("prompt", prompt).put("options", JSONArray(options))
    private fun part(label: String, instruction: String, passage: String, vararg items: JSONObject) =
        JSONObject().put("label", label).put("instruction", instruction).put("passage", passage).put("audio", JSONObject.NULL).put("items", JSONArray(items.toList()))
    private val parts = listOf(
        part("Lesen 1", "Lesen Sie die Texte und wählen Sie zu jedem Text die passende Überschrift.",
            "A. In den Ferien bekommt die Schule ein neues Dach. Der Unterricht beginnt pünktlich.\n\nB. Nach dem Sturm sucht die Stadt Menschen, die im Park Äste sammeln.",
            item("lesen-1-1", "Welche Überschrift passt zu Text A?", headlines), item("lesen-1-2", "Welche Überschrift passt zu Text B?", headlines)),
        part("Lesen 3", "Lesen Sie die Situationen und finden Sie die passende Anzeige.",
            "A · Nachbarschaftshilfe. Wir gießen Ihre Pflanzen und leeren den Briefkasten.\nB · Stadtbad: Kurse ab 1. Juni. Dienstag und Freitag um 9 Uhr.\n" +
                "C · Kleinbus zu vermieten. Neun Sitze, ideal für Gruppen.\nD · Dr. Pohl hilft auch am Wochenende. Bitte rufen Sie vorher an.",
            item("lesen-3-1", "Sie fahren drei Wochen weg und haben viele Blumen.", ads), item("lesen-3-2", "Sie haben am Sonntag Zahnschmerzen.", ads)))
    private fun attempt(result: JSONObject?) = JSONObject().put("id", attemptId).put("mode", "lesen").put("label", "Lesen").put("step", 0).put("deadline", JSONObject.NULL)
        .put("result", result ?: JSONObject.NULL).put("writing", JSONObject.NULL).put("review", JSONObject.NULL)
        .put("block", if (result != null) JSONObject.NULL else JSONObject().put("label", "Lesen").put("minutes", 90).put("ready", true).put("audio_once", false)
            .put("audio", JSONArray(listOfNotNull(recording, other))).put("writing", JSONObject.NULL).put("parts", JSONArray(listOfNotNull(recording, other).map(::hearing).ifEmpty { parts })))
    private fun hearing(audio: String) = part("Hören 1", "Hören Sie die Durchsagen.", "", item("hoeren-1-1", "Der Zug fährt heute später.", listOf("Richtig", "Falsch")))
        .put("passage", JSONObject.NULL).put("audio", audio)
    private fun answer(prompt: String, selected: String?, correct: String) = JSONObject().put("prompt", prompt).put("selected", selected ?: JSONObject.NULL)
        .put("correct", correct).put("passed", selected == correct).put("explanation", "The text says so.")
    private val result = JSONObject().put("overdue", false).put("sections", JSONArray(listOf(JSONObject().put("label", "Lesen 1").put("score", 1).put("total", 3)
        .put("passage", parts[0].getString("passage")).put("answers", JSONArray(listOf(answer("Text A?", headlines[0], headlines[0]), answer("Text B?", headlines[2], headlines[1]),
            answer("Text C?", null, headlines[3])))))))

    private val heard get() = JSONObject().put("overdue", false).put("sections", JSONArray(listOf(JSONObject().put("label", "Hören 1").put("score", 0).put("total", 1)
        .put("recording", recording).put("answers", JSONArray(listOf(answer("Der Zug fährt heute später.", null, "Richtig")))))))

    private val api = object : Api(base = { "test" }) {
        override suspend fun bytes(path: String, method: String, token: String?, body: ByteArray?, contentType: String, timeout: Int): ByteArray = when {
            path == "/api/sessions" -> """{"token":"t"}"""
            path == "/api/catalog" -> """{"exams":[{"id":"telc-b1","title":"telc Deutsch B1","sound_check":null,"modes":[{"id":"mock","label":"Modelltest"},{"id":"lesen","label":"Lesen"}],"skills":[]}]}"""
            path == "/api/attempts?all_exams=true" -> JSONObject().put("attempts", JSONArray(listOfNotNull(unfinished))).put("skills", JSONArray()).toString()
            path == other -> "other sound"
            path == recording -> { hold?.also { hold = null }?.await(); if (offline) throw IOException("offline"); downloads++; "sound $downloads" }
            path.endsWith("/submit") || method == "PUT" -> { submitted = JSONObject(String(body!!)); attempt(if (recording == null) result else heard).toString() }
            else -> attempt(if (submitted == null) null else result).toString()
        }.toByteArray()
    }

    private fun home() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = Store(context, scope, object : Tokens { override fun load(): String? = null; override fun save(token: String) = Unit; override fun clear() = Unit }, api)
        compose.setContent { UstamiTheme(darkTheme = false) { UstamiScreen(store) } }
        appears("Continue without a profile")
        compose.onNodeWithText("Continue without a profile").performClick()
        appears("Practise Lesen")
    }

    private fun open() {
        home()
        compose.onNodeWithText("Practise Lesen").performScrollTo().performClick()
        appears("Welche Überschrift passt zu Text A?")
    }

    @After fun close() = scope.cancel()

    private fun appears(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun answered(count: Int) = compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Answered: $count of 4").fetchSemanticsNodes().isNotEmpty() }
    private fun capture(name: String) = compose.onRoot().captureRoboImage("src/test/snapshots/$name.png",
        RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))

    @Test fun readingIsAnsweredBesideTheTextAndSubmittedWithAWarning() {
        open()
        compose.onAllNodesWithText("Choose").onFirst().performClick()
        appears("Choose an answer")
        capture("headline-choices")
        compose.onNodeWithText(headlines[0]).performClick()
        answered(1)
        // The next question says which headline is taken, and still allows it.
        compose.onNodeWithText("Choose").performClick()
        appears("Already chosen")
        compose.onNodeWithText(headlines[2]).performClick()
        answered(2)
        compose.onNodeWithText("Next: Lesen 3").performScrollTo().performClick()
        appears("Kleinbus zu vermieten.")
        capture("classified-ads")
        compose.onNodeWithText("Check answers").performScrollTo().performClick()
        appears("Without an answer: 2. Check anyway?")
        compose.onNodeWithText("Keep answering").performClick()
        assertNull(submitted)
        compose.onNodeWithText("Check answers").performScrollTo().performClick()
        compose.onAllNodesWithText("Check answers").onLast().performClick()
        appears("Your answers")
        val answers = submitted!!.getJSONObject("answers")
        assertEquals(setOf("lesen-1-1", "lesen-1-2"), answers.keys().asSequence().toSet())
        // The score and the mistakes are in sight, the correct answers open on demand.
        compose.onNodeWithText("1 of 3").assertIsDisplayed()
        compose.onNodeWithText("Text B?").assertExists()
        compose.onNodeWithText("Text A?").assertDoesNotExist()
        capture("result")
        compose.onNodeWithText("Correct answers: 1").performScrollTo().performClick()
        compose.onNodeWithText("Text A?").assertExists()
        compose.onNodeWithContentDescription("Close").performClick()
        appears("Start Modelltest")
    }

    @Test fun endOfTheTextScrollsAboveThePanelAtEveryHeight() {
        open()
        val text = compose.onNodeWithText("Nach dem Sturm", substring = true)
        val panel = compose.onNodeWithContentDescription("Resize the questions")
        val tops = List(3) {
            compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Nach dem Sturm", substring = true)))
                .performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> scroll(0f, 100_000f) }
            compose.waitForIdle()
            val top = panel.getUnclippedBoundsInRoot().top
            val end = text.getUnclippedBoundsInRoot().bottom
            assertTrue("The text ends at $end under the panel at $top", end <= top)
            panel.performClick()
            compose.waitForIdle()
            top
        }
        assertEquals("The panel had three heights", 3, tops.distinct().size)
    }

    /** Opens a new attempt with the recording. */
    private fun hear() {
        recording = "/api/audio/durchsagen.m4a"
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        ShadowMediaPlayer.setCreateListener { _, shadow -> decoder = shadow }
        compose.onNodeWithText("Practise Lesen").performScrollTo().performClick()
        appears("I hear it well")
        compose.onNodeWithText("I hear it well", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Start").performScrollTo().performClick()
        appears("Play recording")
    }

    private fun breaks() = compose.runOnIdle { decoder.invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_MALFORMED) }
    private fun recordingOf(attempt: String) = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "hoeren/$attempt/durchsagen.m4a")

    @Test fun downloadForAnEarlierAttemptLeavesTheErrorOfTheOpenOne() {
        home()
        hear()
        compose.onNodeWithText("Play recording").performClick()
        breaks()
        val earlier = CompletableDeferred<Unit>().also { hold = it }
        compose.onNodeWithText("Download again").performClick()
        appears("Downloading the recording")
        compose.onNodeWithContentDescription("Close").performClick()
        appears("Practise Lesen")

        // The same recording in another attempt is another file, and it can be downloaded while the first one is on its way.
        attemptId = "second"
        hear()
        compose.onNodeWithText("Play recording").performClick()
        breaks()
        compose.onNodeWithText("Download again").assertIsEnabled()
        val before = downloads
        earlier.complete(Unit)
        compose.waitUntil(10_000) { compose.waitForIdle(); downloads > before && recordingOf("reading").readText() == "sound $downloads" }
        compose.onNodeWithText("Download again").assertIsEnabled()
        compose.onNodeWithText("The recording stopped because of an error", substring = true).assertExists()
        compose.onNodeWithText("Download again").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Download again").fetchSemanticsNodes().isEmpty() && recordingOf("second").readText() == "sound $downloads" }
    }

    @Test fun anotherRecordingLeavesTheBrokenOneToBeDownloaded() {
        other = "/api/audio/gespraech.m4a"
        home()
        hear()
        compose.onAllNodesWithText("Play recording")[0].performScrollTo().performClick()
        breaks()
        compose.onAllNodesWithText("Play recording")[1].performScrollTo().performClick()
        compose.onNodeWithContentDescription("Pause").assertExists()
        compose.onNodeWithText("Download again").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Download again").fetchSemanticsNodes().isEmpty() && recordingOf("reading").readText() == "sound 2" }
        // The other recording plays on.
        compose.onNodeWithContentDescription("Pause").assertExists()
    }

    @Test fun brokenPlaybackIsReportedAndStartsAgain() {
        home()
        hear()
        compose.onNodeWithText("Play recording").performClick()
        compose.onNodeWithContentDescription("Pause").assertExists()
        breaks()
        appears("The recording stopped because of an error")
        compose.onNodeWithText("Play recording").performClick()
        compose.onNodeWithContentDescription("Pause").assertExists()
        compose.onNodeWithText("The recording stopped because of an error", substring = true).assertDoesNotExist()
        assertEquals(1, downloads)

        // A damaged file fails every time. It is replaced only by a new one that has arrived, because it may be fine and the network may be gone.
        breaks()
        val file = recordingOf("reading")
        offline = true
        compose.onNodeWithText("Download again").performClick()
        appears("The recording did not download")
        assertEquals("sound 1", file.readText())
        offline = false
        compose.onNodeWithText("Download again").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Download again").fetchSemanticsNodes().isEmpty() && file.readText() == "sound 2" }
        compose.onNodeWithText("The recording did not download", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Play recording").performClick()
        compose.onNodeWithContentDescription("Pause").assertExists()

        compose.onNodeWithText("Check answers").performClick()
        compose.onAllNodesWithText("Check answers").onLast().performClick()
        appears("Your answers")
        compose.onNodeWithContentDescription("Recording, Hören 1").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Play recording").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Play recording").performClick()
        breaks()
        appears("The recording stopped because of an error")
        compose.onNodeWithContentDescription("Downloading the recording").assertDoesNotExist()
        // The file may be damaged, so the next try has a new one.
        val before = downloads
        compose.onNodeWithText("Download again").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Play recording").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(before + 1, downloads)
    }

    @Test fun timeLeftOnHomeRunsOut() {
        unfinished = JSONObject().put("id", "mock").put("mode", "mock").put("label", "Modelltest").put("started_at", "2026-01-10T10:00:00Z")
            .put("submitted_at", JSONObject.NULL).put("block", "Hören").put("deadline", OffsetDateTime.now().plusSeconds(4).toString())
        home()
        compose.onNodeWithText("1 min left", substring = true).assertExists()
        appears("Time is up")
        compose.onNodeWithText("1 min left", substring = true).assertDoesNotExist()
    }

    /** Only a text in the expected format gets the print of the exam, so a new task must not fall out of it unnoticed. */
    @Test fun everyReadingTaskHasTheFormatOfItsPrint() {
        val tasks = File("../../../content/telc-b1/tasks")
        fun each(part: String, check: (String, JSONObject) -> Unit) {
            val files = File(tasks, part).listFiles { file -> file.extension == "json" }!!
            assertTrue(part, files.isNotEmpty())
            for (file in files) check("$part/${file.name}", JSONObject(file.readText()))
        }
        each("lesen-1") { name, task -> assertEquals(name, 5, Clipping.parse(task.getString("passage"))?.size) }
        each("lesen-3") { name, task ->
            val parsed = ClassifiedAd.parse(task.getString("passage"), strings(task.getJSONArray("options")))
            assertNotNull(name, parsed)
            for (ad in parsed!!) assertTrue("$name ${ad.id}: ${ad.headline}", ad.headline.isNotBlank() && ad.headline.length <= 110)
        }
        assertNull(Clipping.parse("A. One.\n\nC. Three."))
        assertNull(ClassifiedAd.parse("A · One.\nB", null))
    }

    @Test fun headlinesOfAdsEndWithTheirFirstSentence() {
        for ((text, headline) in listOf("Dr. Pohl hilft. Rufen Sie an." to "Dr. Pohl hilft.", "Kurse ab 1. Juni. Um 9 Uhr." to "Kurse ab 1. Juni.", "Nachhilfe bis zur 10. Klasse. Auch online." to "Nachhilfe bis zur 10. Klasse.",
            "Kinder von 4 bis 10. Spiele und Musik." to "Kinder von 4 bis 10.", "Flohmarkt: Sonntag ab 9 Uhr." to "Flohmarkt:", "Alte Platten gesucht! Bitte melden." to "Alte Platten gesucht!"))
            assertEquals(headline, ClassifiedAd.parse("A · $text", null)!!.single().headline)
    }

    @Test fun choicesFitTheirLength() {
        fun questions(count: Int, vararg options: String) = List(count) { item("$it", "?", options.toList()) }
        for ((items, style) in listOf(questions(5, "Richtig", "Falsch") to AnswerStyle.SEGMENTS, questions(5, *headlines.toTypedArray()) to AnswerStyle.MATCHING,
            questions(1, *headlines.toTypedArray()) to AnswerStyle.LIST, questions(2, "sie zu spät gekommen ist", "er krank war", "es regnet") to AnswerStyle.LIST))
            assertEquals(style, answerStyle(items[0], items, largeText = false))
        val short = questions(5, "Richtig", "Falsch")
        assertEquals(AnswerStyle.LIST, answerStyle(short[0], short, largeText = true))
    }

    @Test fun sharedWordsFillTheTargetAndCanBeReturnedForReplacement() {
        val options = listOf("gehen", "bleibt", "kommen", "schreibt", "schlafen")
        val task = part("Sprachbausteine 2", "", "Wir [1] ____ heute. Ihr [2] ____ morgen. Sie [3] ____ später. Er [4] ____ bald.",
            *(1..4).map { item("sprachbausteine-2-$it", "$it", options) }.toTypedArray())
        val block = JSONObject().put("parts", JSONArray(listOf(task)))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = Store(context, scope, object : Tokens { override fun load(): String? = null; override fun save(token: String) = Unit; override fun clear() = Unit }, api)
        compose.setContent {
            UstamiTheme(darkTheme = false) { ReadingScreen(store, JSONObject().put("mode", "sprachbausteine-2"), block) }
        }

        fun tapInline(sentence: String, word: String) {
            val letter = compose.onNodeWithText(sentence, substring = true)
            val layout = mutableListOf<TextLayoutResult>()
            letter.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            val text = layout.single()
            val offset = text.layoutInput.text.text.indexOf(sentence) + sentence.indexOf(word)
            letter.performTouchInput { click(text.getBoundingBox(offset).center) }
        }

        val firstWord = compose.onNodeWithText("gehen")
        val originalSlot = firstWord.getUnclippedBoundsInRoot()
        firstWord.performClick().assertIsNotEnabled()
        assertEquals(originalSlot, firstWord.getUnclippedBoundsInRoot())
        tapInline("Sie [3]", "[3]")
        compose.onNodeWithText("Gap 3").assertIsDisplayed()
        compose.onNodeWithText("kommen").performClick().assertIsNotEnabled()
        compose.onNodeWithText("Sie kommen später.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Gap 4").assertIsDisplayed()
        compose.onNodeWithText("schreibt").performClick().assertIsNotEnabled()
        compose.onNodeWithText("Gap 2").assertIsDisplayed()

        tapInline("Wir gehen heute.", "gehen")
        firstWord.assertIsEnabled()
        assertEquals(originalSlot, firstWord.getUnclippedBoundsInRoot())
        compose.onNodeWithText("Gap 1").assertIsDisplayed()
        compose.onNodeWithText("bleibt").performClick()
        compose.onNodeWithText("Wir bleibt heute.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Gap 2").assertIsDisplayed()
    }

    /** A narrower button would break the word in the middle, because buttons have no hyphenation. */
    @Test fun longWordsOfTheBankStayOnOneLine() {
        val words = listOf("zu", "angekommen", "ausgestiegen", "wahrscheinlich", "zurückschicken")
        compose.setContent {
            UstamiTheme(darkTheme = false) { Box(Modifier.width(320.dp)) { WordBank(listOf(item("sprachbausteine-2-1", "1", words)), emptyMap(), "sprachbausteine-2-1") {} } }
        }
        for (word in words) {
            val layout = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(word, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            assertEquals(word, 1, layout.single().lineCount)
        }
    }

    @Test fun transcriptNamesItsSpeakers() = assertEquals(
        listOf(HeardLine("Berna", "Ich reise gern."), HeardLine(null, "– Wie war es? Und: warum?"), HeardLine(null, "Um 9:30 Uhr geht es los.")),
        heardLines("Berna: Ich reise gern.\n\n– Wie war es? Und: warum?\nUm 9:30 Uhr geht es los."))

    @Test fun resultLeadsToOneNextStep() {
        fun current(mode: String) = JSONObject().put("mode", mode)
        val modes = listOf("mock", "lesen")
        val letter = current("schreiben").put("writing", JSONObject())
        assertEquals(NextStep.Feedback, nextStep(letter, modes))
        assertEquals(NextStep.Practice, nextStep(letter.put("review", JSONObject()), modes))
        assertEquals(NextStep.NewLetter("letter"), nextStep(current("drill").put("parent", "letter"), modes))
        assertEquals(NextStep.Mistakes, nextStep(current("drill").put("practice", "mistakes"), modes))
        assertEquals(NextStep.Exercise(null), nextStep(current("drill").put("practice", "mixed"), modes))
        assertEquals(NextStep.FirstLetter, nextStep(current("mock"), modes))
        assertEquals(NextStep.Exercise(null), nextStep(current("lesen"), modes))
        assertNull(nextStep(current("hoeren-2"), modes))
    }

    /** The server applies the same rules, so the explanation and the result agree. */
    @Test fun answersAreComparedWithoutCaseUmlautSpellingAndPunctuation() {
        val exercise = JSONObject().put("accept", JSONArray(listOf("Größe, die U-Bahn")))
        for (text in listOf("groesse die u-bahn", " Größe  die U-Bahn. ", "GRÖSSE DIE U-BAHN")) assertTrue(text, accepts(exercise, text))
        for (text in listOf("Größe die U Bahn", "die U-Bahn Größe", "")) assertFalse(text, accepts(exercise, text))
    }
}
