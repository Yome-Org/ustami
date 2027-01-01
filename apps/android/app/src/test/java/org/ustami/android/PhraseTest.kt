package org.ustami.android

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioFocusRequest as FocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.shadows.ShadowTextToSpeech

/** The lists and the study session against a stub of the API. Requests run one after another, and each test starts with an empty server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-xhdpi")
class PhraseTest {
    /** Holds the removal of files, which runs outside the main thread, while a test does something else. */
    @Volatile private var files: CountDownLatch? = null
    private val context = object : ContextWrapper(ApplicationProvider.getApplicationContext()) {
        override fun getCacheDir(): File {
            if (Looper.myLooper() != Looper.getMainLooper()) files?.let { filesWait = true; it.await(10, TimeUnit.SECONDS) }
            return super.getCacheDir()
        }
    }
    @Volatile private var filesWait = false
    private val scope = CoroutineScope(Dispatchers.Main)
    private val server = PhraseServer()
    private val store = Store(context, scope, NoTokens, server)
    private val book = store.phrases
    private val deck = Deck(JSONObject(PhraseServer.view("deck", null)))

    @After fun close() = scope.cancel()

    private fun until(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) { check(System.currentTimeMillis() < end) { "Timed out" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(2) }
    }
    private fun <T> wait(action: suspend () -> T): T {
        var result: Result<T>? = null
        scope.launch { result = runCatching { action() } }
        until { result != null }
        return result!!.getOrThrow()
    }
    private fun enter(vararg phrases: String) { book.entry = PhraseEntry(phrases.map { PhraseEntry.Line(it) }) }

    @Test fun theDeviceReadsATextWithoutARecording() {
        wait { book.load() }
        val spoken = mutableListOf<String>()
        var stops = 0
        var available = true
        // Notes what it is asked to read instead of reading it.
        book.voice = object : DeviceVoice(context) {
            override suspend fun speak(text: String, wanted: () -> Boolean): Boolean { spoken += text; return available }
            override fun stop() { stops++ }
        }
        val text = "Ich warte auf dich."
        val note = Note(JSONObject(PhraseServer.note("a", "warten auf")).put("audio", JSONArray("""[{"text":"$text","path":"/api/notes/note-a/audio/1"}]""")))
        val request = "GET /api/notes/note-a/audio/1"
        for (automatic in listOf(false, true)) {
            server.refusals[request] = 429
            wait { book.speak(text, note, automatic) }
        }
        assertEquals(listOf(text, text), spoken)
        assertNull(book.error)

        // A card that is left before the answer stays silent.
        server.refusals[request] = 429
        val answer = server.hold(request)
        val left = scope.launch { book.speak(text, note) }
        until { server.bodies(request).size == 3 }
        val before = stops
        // So does one whose headphones are disconnected before it.
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        until { stops == before + 1 }
        answer.complete(Unit)
        until { left.isCompleted }
        assertEquals(2, spoken.size)

        // Without a German voice the learner is told why there is no sound.
        available = false
        server.refusals[request] = 429
        wait { book.speak(text, note, automatic = true) }
        assertNull(book.error)
        server.refusals[request] = 429
        wait { book.speak(text, note) }
        assertNotNull(book.error)
    }

    /** The server has no voice, so the card comes without addresses. */
    @Test @Config(shadows = [QueueingEngine::class]) fun aFailedOrInterruptedVoiceOfTheDeviceEndsTheReading() {
        ShadowTextToSpeech.addVoice(Voice("de", Locale.GERMANY, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet()))
        val note = Note(JSONObject(PhraseServer.note("a", "warten auf")))
        fun read(automatic: Boolean = false): Pair<Job, QueueingEngine> {
            val job = scope.launch { book.speak("Ich warte auf dich.", note, automatic) }
            shadowOf(Looper.getMainLooper()).idle()
            val engine = Shadow.extract<QueueingEngine>(ShadowTextToSpeech.getLastTextToSpeechInstance())
            until { engine.queued != null }
            return job to engine
        }
        // The headphones are disconnected while the engine is still starting.
        val waiting = scope.launch { book.speak("Ich warte auf dich.", note) }
        shadowOf(Looper.getMainLooper()).idle()
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
        val starting = Shadow.extract<QueueingEngine>(ShadowTextToSpeech.getLastTextToSpeechInstance())
        starting.onInitListener.onInit(TextToSpeech.SUCCESS)
        until { waiting.isCompleted }
        assertNull(starting.queued)
        assertNull(book.error)

        // The engine has taken the text and fails afterwards.
        read(automatic = true).let { (job, engine) -> engine.fail(); until { job.isCompleted } }
        assertNull(book.error)
        read().let { (job, engine) -> engine.fail(); until { job.isCompleted } }
        assertNotNull(book.error)
        book.error = null

        // The headphones are disconnected in the middle of the text.
        read().let { (job, engine) ->
            assertFalse(engine.isStopped)
            context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            until { job.isCompleted }
            assertTrue(engine.isStopped)
        }
        assertNull(book.error)
        // Nothing has left the device.
        assertTrue(server.requests.isEmpty())
    }

    /** The engine answers on its own thread, and another text may start before the app handles the answer. */
    @Test @Config(shadows = [QueueingEngine::class, FocusLog::class]) fun theEndOfATextLeavesTheAudioFocusToTheNextOne() {
        ShadowTextToSpeech.addVoice(Voice("de", Locale.GERMANY, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet()))
        val voice = DeviceVoice(context)
        val focus = Shadow.extract<FocusLog>(context.getSystemService(AudioManager::class.java))
        val first = scope.launch { voice.speak("Erster Satz.") { true } }
        shadowOf(Looper.getMainLooper()).idle()
        val engine = Shadow.extract<QueueingEngine>(ShadowTextToSpeech.getLastTextToSpeechInstance())
        engine.onInitListener.onInit(TextToSpeech.SUCCESS)
        until { engine.queued != null }
        assertEquals(1, focus.held.size)

        thread { engine.finish() }.join()
        // Nothing is let go outside the main thread, where the next text asks for the focus.
        assertEquals(1, focus.held.size)
        val second = scope.launch(start = CoroutineStart.UNDISPATCHED) { voice.speak("Zweiter Satz.") { true } }
        assertNotNull(engine.queued)
        until { first.isCompleted }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, focus.held.size)

        thread { engine.finish() }.join()
        until { second.isCompleted }
        assertTrue(focus.held.isEmpty())
        voice.release()
    }

    @Test fun theFirstPhrasesCreateOneDeckAndARepeatedRequestKeepsItsId() {
        book.choose("ru")
        enter(" warten auf ", "", "xyzzy")
        server.failures["POST /api/phrases"] = SocketTimeoutException()
        assertNull(wait { book.createCards(null) })
        assertNotNull(book.error)
        assertEquals(listOf("warten auf", "xyzzy"), book.entry.phrases)

        assertEquals(listOf("warten auf"), wait { book.createCards(null) }!!.notes.map { it.content.phrase })
        // The word without a card waits to be corrected.
        assertEquals(listOf("xyzzy"), book.entry.phrases)
        assertNull(book.error)
        assertEquals(1, server.decks.size)
        val requests = server.bodies("POST /api/phrases")
        assertEquals(1, requests.map { it.getString("id") }.toSet().size)
        assertEquals("ru", requests.last().getString("language"))

        // Other words are another request.
        enter("warten")
        wait { book.createCards(null) }
        assertNotEquals(requests.last().getString("id"), server.bodies("POST /api/phrases").last().getString("id"))
        assertEquals(1, server.decks.size)
    }

    @Test fun anAnswerMovesOnAtOnceAndIsSentAgainUnchanged() {
        server.queue = listOf("a", "b")
        val study = PhraseStudy(deck, book)
        wait { study.resume() }
        assertEquals("a", study.current?.id)
        // Without the answer on the screen nothing can be rated.
        wait { study.rate(Rating.GOOD) }
        assertTrue(server.bodies("POST /api/cards/a/reviews").isEmpty())

        study.reveal("an")
        assertEquals(Rating.AGAIN, study.suggested)
        server.failures["POST /api/cards/a/reviews"] = IOException()
        wait { study.rate(Rating.AGAIN) }
        assertEquals("b", study.current?.id)
        assertFalse(study.revealed)
        assertTrue(study.saving)
        assertNotNull(study.error)
        // The next card waits until the first answer is saved.
        study.reveal()
        assertEquals(Rating.GOOD, study.suggested)
        wait { study.rate(Rating.GOOD) }
        assertEquals("b", study.current?.id)

        wait { study.resume() }
        val sent = server.bodies("POST /api/cards/a/reviews")
        assertEquals(2, sent.size)
        assertEquals(sent[0].toString(), sent[1].toString())
        assertEquals(1, sent.last().getInt("rating"))
        assertEquals(3, sent.last().getInt("reps"))
        assertNull(study.error)
        // The open card stays although the server would show the forgotten one first.
        assertEquals(listOf("b", "a"), study.cards.map { it.id })
        assertTrue(study.revealed)

        // Another device has answered this card meanwhile.
        server.refusals["POST /api/cards/b/reviews"] = 409
        server.queue = listOf("a")
        wait { study.rate(Rating.GOOD) }
        assertEquals("a", study.current?.id)
        study.reveal()
        server.queue = emptyList()
        wait { study.rate(Rating.EASY) }
        assertTrue(study.finished)
        assertEquals(3, study.answered)
    }

    @Test fun aWaitingAnswerOutlivesTheStudyScreen() {
        val path = "POST /api/cards/a/reviews"
        server.queue = listOf("a", "b")
        val closed = PhraseStudy(deck, book)
        wait { closed.resume() }
        closed.reveal()
        server.failures[path] = IOException()
        wait { closed.rate(Rating.HARD) }

        // Still offline: the next session does not lose the answer and takes no other.
        server.failures[path] = IOException()
        val reopened = PhraseStudy(deck, book)
        wait { reopened.resume() }
        assertTrue(reopened.saving)
        assertNotNull(reopened.error)

        server.queue = listOf("b")
        wait { reopened.resume() }
        val sent = server.bodies(path)
        assertEquals(3, sent.size)
        assertEquals(1, sent.map { it.getString("id") }.toSet().size)
        assertEquals(2, sent.last().getInt("rating"))
        assertFalse(reopened.saving)
        assertEquals("b", reopened.current?.id)
        assertEquals(0, reopened.answered)

        // The list of decks sends it too.
        reopened.reveal()
        server.failures["POST /api/cards/b/reviews"] = SocketTimeoutException()
        wait { reopened.rate(Rating.GOOD) }
        wait { book.load() }
        assertEquals(2, server.bodies("POST /api/cards/b/reviews").size)
        assertNull(book.pending)

        // Deleting names the card and not its note, which can have other cards.
        wait { book.delete(reopened.cards.firstOrNull() ?: PhraseCard(JSONObject(PhraseServer.card("a")))) }
        assertEquals(listOf("DELETE /api/cards/"), server.requests.map { it.first }.filter { it.startsWith("DELETE") }.map { it.dropLast(1) })
    }

    @Test fun aWaitingAnswerJoinsTheProfileAndIsForgottenAfterwards() {
        val path = "POST /api/cards/a/reviews"
        server.queue = listOf("a")
        val study = PhraseStudy(deck, book)
        wait { study.resume() }
        study.reveal()
        server.failures[path] = SocketTimeoutException()
        wait { study.rate(Rating.GOOD) }
        enter("warten auf")

        // The attempt before the sign-in fails too, the one after it arrives.
        server.failures[path] = SocketTimeoutException()
        wait { store.signIn("code", "123456") }
        until { !store.busy && book.pending == null }
        val sent = server.bodies(path)
        assertEquals(3, sent.size)
        assertEquals(1, sent.map { it.getString("id") }.toSet().size)
        assertEquals("profile", server.keys[path])
        assertEquals(listOf("warten auf"), book.entry.phrases)

        // Whoever uses the device after a sign-out gets nothing of it.
        book.allow(true)
        server.queue = listOf("b")
        wait { study.resume() }
        study.reveal()
        server.failures["POST /api/cards/b/reviews"] = SocketTimeoutException()
        wait { study.rate(Rating.GOOD) }
        assertNotNull(book.pending)
        store.signOut()
        until { !store.busy }
        assertNull(book.pending)
        assertTrue(book.entry.phrases.isEmpty())
        assertFalse(book.consent)
    }

    @Test fun anAnswerDuringTheRefreshOfTheQueueIsSent() {
        server.queue = listOf("a", "b", "c")
        val study = PhraseStudy(deck, book)
        wait { study.resume() }
        study.reveal()
        server.queue = listOf("b", "c")
        val slow = server.hold("GET /api/decks/deck/queue")
        var done = false
        scope.launch { study.rate(Rating.GOOD); done = true }
        until { server.held.isEmpty() }
        study.reveal()
        wait { study.rate(Rating.GOOD) }
        server.queue = listOf("c")
        slow.complete(Unit)
        until { done }
        assertEquals(1, server.bodies("POST /api/cards/b/reviews").size)
        assertFalse(study.saving)
        assertEquals(listOf("c"), study.cards.map { it.id })
    }

    /** The next card is on the screen before the server confirms that it is still there. */
    @Test fun aCardThatIsGoneFromTheQueueLeavesTheScreen() {
        server.queue = listOf("a", "b", "c")
        val study = PhraseStudy(deck, book)
        wait { study.resume() }
        study.reveal()
        server.queue = listOf("c")
        val slow = server.hold("GET /api/decks/deck/queue")
        var done = false
        scope.launch { study.rate(Rating.GOOD); done = true }
        until { server.held.isEmpty() }
        assertEquals("b", study.current?.id)
        study.reveal("an")
        slow.complete(Unit)
        until { done }
        assertEquals(listOf("c"), study.cards.map { it.id })
        assertFalse(study.revealed)
        assertNull(study.chosen)
        study.reveal()
        server.queue = emptyList()
        wait { study.rate(Rating.GOOD) }
        assertTrue(study.finished)
        assertEquals(2, study.answered)
        assertTrue(server.bodies("POST /api/cards/b/reviews").isEmpty())
    }

    /** The decks learn first that the session has ended. The history that was already on its way must not bring the profile back. */
    @Test fun aLateHistoryDoesNotReviveAnEndedProfile() {
        for (goesOn in listOf(false, true)) {
            wait { store.signIn("code", "123456") }
            until { !store.busy }
            assertEquals("learner@example.org", store.email)
            val sessions = server.bodies("POST /api/sessions").size
            val slow = server.hold("GET /api/attempts")
            store.loadHome()
            until { server.held.isEmpty() }
            server.refusals["GET /api/decks"] = 401
            wait { book.load() }
            assertTrue(store.profileEnded)
            if (goesOn) store.continueAsGuest()
            slow.complete(Unit)
            until { !store.busy }
            assertNull(store.email)
            assertFalse(store.hasProfile)
            assertEquals(!goesOn, store.choosing)
            assertEquals(!goesOn, store.profileEnded)
            // The guest gets a history of their own, and nobody gets a session before the choice.
            assertEquals(goesOn, store.historyLoaded)
            assertEquals(sessions + if (goesOn) 1 else 0, server.bodies("POST /api/sessions").size)
        }
    }

    /** A slow list of tasks does not hold up the choice after an ended session. */
    @Test fun anEndedProfileDoesNotWaitForTheCatalog() {
        wait { store.signIn("code", "123456") }
        until { !store.busy }
        val slow = server.hold("GET /api/catalog")
        server.refusals["GET /api/attempts"] = 401
        store.loadHome()
        until { store.profileEnded && !store.busy }
        assertNull(store.error)
        slow.complete(Unit)
    }

    /** A guest signs in while the history is loading. */
    @Test fun aLateGuestHistoryDoesNotReplaceTheProfile() {
        val slow = server.hold("GET /api/attempts")
        store.loadHome()
        until { server.held.isEmpty() && server.bodies("GET /api/attempts").isNotEmpty() }
        wait { store.signIn("code", "123456") }
        slow.complete(Unit)
        until { !store.busy }
        assertEquals("learner@example.org", store.email)
        assertTrue(store.hasProfile)
    }

    /** The first launch asks for a guest session, and the learner signs in before it arrives. */
    @Test fun aLateGuestSessionDoesNotReplaceTheProfile() {
        val slow = server.hold("POST /api/sessions")
        store.loadHome()
        until { server.held.isEmpty() }
        wait { store.signIn("code", "123456") }
        slow.complete(Unit)
        until { !store.busy }
        assertEquals("learner@example.org", store.email)
        assertTrue(store.historyLoaded)
        wait { book.load() }
        assertEquals(listOf("profile", "profile"), listOf(server.keys["GET /api/attempts"], server.keys["GET /api/decks"]))
    }

    /** Signing in ends the guest session. What it refuses afterwards says nothing about the profile. */
    @Test fun aLateRefusalOfTheGuestDoesNotEndTheProfile() {
        val card = PhraseCard(JSONObject(PhraseServer.card("a")))
        for ((path, delete) in listOf<Pair<String, () -> Unit>>("DELETE /api/cards/a" to { scope.launch { book.delete(card) } }, "DELETE /api/attempts/x" to { store.delete("x") })) {
            store.signOut()
            until { !store.busy }
            store.continueAsGuest()
            until { !store.busy }
            server.refusals[path] = 401
            val slow = server.hold(path)
            delete()
            until { server.held.isEmpty() }
            wait { store.signIn("code", "123456") }
            slow.complete(Unit)
            until { !store.busy && store.historyLoaded }
            assertEquals(path, "learner@example.org", store.email)
            assertTrue(store.hasProfile)
            assertFalse(store.profileEnded || store.sessionEnded || store.choosing)
            // Nothing is deleted in the profile instead.
            assertEquals(1, server.requests.count { it.first == path })
        }
    }

    /** The decks learn first that the session has ended, and the server confirms the deletion only after the next sign-in. */
    @Test fun aLateConfirmationDoesNotTouchTheNextProfile() {
        val actions = listOf<Pair<String, () -> Unit>>("DELETE /api/profile" to store::deleteProfile, "DELETE /api/sessions/current" to store::signOut,
            "DELETE /api/attempts" to store::deleteHistory)
        for ((path, act) in actions) for (goesOn in listOf(true, false)) {
            wait { store.signIn("code", "123456") }
            until { !store.busy }
            val slow = server.hold(path)
            act()
            until { server.held.isEmpty() }
            server.refusals["GET /api/decks"] = 401
            wait { book.load() }
            assertTrue(path, store.profileEnded)
            if (goesOn) {
                wait { store.signIn("code", "123456"); book.load() }
                assertFalse("The confirmation must arrive after the sign-in", store.historyLoaded)
            }
            slow.complete(Unit)
            until { !store.busy }
            assertEquals(path, goesOn, store.hasProfile)
            assertEquals(path, !goesOn, store.choosing)
            if (goesOn) assertTrue(path, store.historyLoaded)
            assertEquals(path, goesOn, book.decks != null)
            // If nobody has gone on, what the learner asked for is complete. Only the deleted history leaves a profile to return to.
            assertEquals(path, !goesOn && path == "DELETE /api/attempts", store.profileEnded)
        }
    }

    /** The server has confirmed, and the learner signs in again while the recordings are still being removed. */
    @Test fun aSignInDuringTheCleanupIsKept() {
        for (act in listOf<() -> Unit>(store::deleteProfile, store::signOut)) {
            wait { store.signIn("code", "123456") }
            until { !store.busy }
            filesWait = false
            files = CountDownLatch(1)
            act()
            until { filesWait }
            wait { store.signIn("code", "123456") }
            files!!.countDown()
            files = null
            until { !store.busy }
            assertTrue(store.hasProfile)
            assertFalse(store.choosing)
            assertTrue(store.historyLoaded)
            assertEquals("learner@example.org", store.email)
        }
    }

    @Test fun theHistoryAndTheDecksShareOneNewGuestAndAreForgottenTogether() {
        server.decks += listOf("top" to null, "verbs" to "top", "other" to null)
        store.loadHome()
        wait { book.load() }
        until { !store.busy }
        assertEquals(1, server.bodies("POST /api/sessions").size)
        assertTrue(store.historyLoaded)
        // The new guest has emptied the list if it began during the load, so the tab asks again.
        if (book.decks == null) wait { book.load() }
        assertEquals(listOf("top" to 0, "verbs" to 1, "other" to 0), book.tree.map { (deck, depth) -> deck.id to depth })
        assertEquals(setOf("top", "verbs"), book.family("top"))
        store.deleteHistory()
        until { !store.busy }
        assertNull(book.decks)
    }

    @Test fun anImportSendsTheFileAndAnExportHasAReadableName() {
        val file = Uri.parse("content://decks/1")
        shadowOf(context.contentResolver).registerInputStreamSupplier(file) { "package".byteInputStream() }
        server.refusals["POST /api/imports"] = 413
        val refused = runCatching { wait { book.importDecks(file) } }.exceptionOrNull()!!
        assertEquals("This file is too large. Export the decks one by one or without media.", book.message(refused))
        server.decks += "Slovesa" to null
        assertEquals(2, wait { book.importDecks(file) }.getInt("cards"))
        assertEquals("package", server.uploaded)
        // The list of decks tells the limit, and a larger file is refused although its size shows only on the way.
        server.packageBytes = 6
        wait { book.load() }
        server.uploaded = ""
        val large = runCatching { wait { book.importDecks(file) } }.exceptionOrNull()!!
        assertEquals("This file is too large. Export the decks one by one or without media.", book.message(large))
        assertEquals("", server.uploaded)
        assertEquals(listOf("Slovesa"), book.decks!!.map { it.name })

        // A name that no file could have becomes a readable one.
        val exported = wait { book.exportDecks(Deck(JSONObject(PhraseServer.view("d", null)).put("name", "A/B: C"))) }
        assertEquals("A B  C.apkg", exported.name)
        assertEquals("exported d", exported.readText())
        // Another app may still read the first file when a deck of the same name is exported.
        val second = wait { book.exportDecks(Deck(JSONObject(PhraseServer.view("e", null)).put("name", "A/B: C"))) }
        assertEquals("A B  C.apkg", second.name)
        assertEquals(listOf("exported d", "exported e"), listOf(exported.readText(), second.readText()))
        server.failures["GET /api/export"] = IOException()
        assertNotNull(book.message(runCatching { wait { book.exportDecks(null) } }.exceptionOrNull()!!))
        assertEquals("exported d", exported.readText())
        // After a day it is gone.
        exported.parentFile!!.setLastModified(System.currentTimeMillis() - 25 * 60 * 60 * 1000)
        wait { book.exportDecks(null) }
        assertEquals(listOf(false, true), listOf(exported.exists(), second.exists()))
        book.forget()
        assertFalse(second.exists())
    }

    @Test fun anImportedCardIsStudiedByItsPage() {
        server.queue = listOf("imported")
        val study = PhraseStudy(deck, book)
        wait { study.resume() }
        val card = study.current!!
        val page = card.page!!
        assertEquals("猫", card.title)
        assertEquals(listOf("猫 1.mp3", "b.mp3"), page.sounds(answer = true))
        study.reveal()
        assertEquals(Rating.GOOD, study.suggested)
        // Media keep their names on the way to the server.
        assertTrue(runCatching { wait { book.media("猫 1&2.png", card.note) } }.isFailure)
        assertEquals("/api/notes/n/media?name=${Uri.encode("猫 1&2.png")}", server.paths.last())
        wait { study.rate(Rating.GOOD) }
        assertEquals(1, server.bodies("POST /api/cards/imported/reviews").size)

        val light = page.document(answer = false, dark = false)
        assertTrue("default-src 'none'" in light && "<div id=\"qa\">猫</div>" in light)
        assertFalse("nightMode night_mode" in light)
        val answer = page.document(answer = true, dark = true)
        assertTrue("nightMode night_mode" in answer && "<img src=\"${CardMedia.MEDIA}ko%C4%8Dka.png\">" in answer)
    }

    @Test fun aPastedListFillsTheFields() {
        fun texts(entry: PhraseEntry) = entry.lines.map { it.text }
        val pasted = PhraseEntry(listOf(PhraseEntry.Line("warten auf\n\n sich freuen \nobwohl")))
        val filled = pasted.split(pasted.lines[0].id)!!
        assertEquals(listOf("warten auf", "sich freuen", "obwohl"), texts(filled.entry))
        assertEquals(filled.entry.lines[2].id, filled.next)
        assertEquals(0, filled.left)
        // The return key opens the next field once.
        val last = filled.entry.lines[2].id
        val opened = filled.entry.with(last, "obwohl\n").split(last)!!
        assertEquals(listOf("warten auf", "sich freuen", "obwohl", ""), texts(opened.entry))
        assertEquals(opened.entry.lines.last().id, opened.next)
        assertNull(opened.entry.split(opened.next))

        val long = PhraseEntry(listOf(PhraseEntry.Line((1..13).joinToString("\n") { "wort $it" })))
        val split = long.split(long.lines[0].id)!!
        assertEquals(3, split.left)
        assertEquals(PhraseEntry.MAX_LINES, split.entry.lines.size)
        assertFalse(split.entry.tooLong)
        assertTrue(split.entry.with(split.next, "a".repeat(121)).tooLong)
    }

    @Test fun theGapIsAWholeWordOfTheFirstExample() {
        fun content(answer: String) = PhraseContent(JSONObject("""{"phrase":"warten auf","examples":[{"text":"Ich warte darauf, auf dich.","translation":"x"}],"gap":{"answer":"$answer","options":["an","auf"]},"later":1}"""))
        val old = content("auf")
        assertEquals("Ich warte darauf, ", old.question!!.before)
        assertEquals(" dich.", old.question!!.after)
        assertEquals("Ich warte darauf, auf dich.", old.spoken)
        assertNull(content("über").question)
        assertEquals("warten auf", content("über").spoken)

        // An edited gap word replaces the old one among the options. Cleared parts go, and what the app does not know stays.
        val edited = old.with("für", "gap", "answer").with("", "examples", 0, "text").with("", "examples", 0, "translation").with("+ Akk.", "pattern", optional = true)
        assertNotEquals(old, edited)
        assertEquals("auf", old.answer)
        val saved = edited.trimmed(old)
        assertEquals(listOf("an", "für"), strings(saved.getJSONObject("gap").getJSONArray("options")))
        assertEquals(0, saved.getJSONArray("examples").length())
        assertEquals("+ Akk." to 1, saved.getString("pattern") to saved.getInt("later"))
        assertTrue(edited.with("", "pattern", optional = true).trimmed(old).isNull("pattern"))
        assertEquals("falsch", old.with("falsch", "mistake", "wrong").mistake!!.getString("wrong"))
    }

    @Test fun languagesAndIntervalsFollowTheLearner() {
        assertEquals("ru", CardLanguage.current(null, "ru"))
        assertEquals("uk", CardLanguage.current("uk", "ru"))
        assertNull(CardLanguage.current(null, "de"))
        assertEquals("en", CardLanguage.current("en", "de"))
        fun shown(days: Int?, minutes: Double? = null) = interval(JSONObject().put("days", days ?: JSONObject.NULL).put("minutes", minutes ?: JSONObject.NULL), Locale.ENGLISH)
        assertEquals(listOf("1 min", "6 min", "8 days", "4 mths", "2 yrs"), listOf(shown(null, 0.2), shown(null, 5.5), shown(8), shown(120), shown(800)))
    }
}

/** The way from the first phrase to the end of a study session, on the screen. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-xhdpi")
class PhraseVisualTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val server = PhraseServer()

    @After fun close() = scope.cancel()

    private fun appears(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun press(text: String) = compose.onNodeWithText(text).performClick()

    @Test fun phrasesBecomeCardsAndAreStudied() {
        val store = Store(ApplicationProvider.getApplicationContext(), scope, NoTokens, server)
        compose.setContent { UstamiTheme(darkTheme = false) { UstamiScreen(store) } }
        appears("Continue without a profile")
        press("Continue without a profile")
        compose.waitUntil(10_000) { compose.waitForIdle(); !store.busy }
        compose.onNode(hasText("Phrases") and isSelectable()).performClick()
        appears("No phrases yet")

        // Nothing is sent before the learner agrees.
        press("Add phrases")
        appears("Create cards")
        compose.onNodeWithText("Create cards").assertIsNotEnabled()
        compose.onNodeWithText("German word or phrase").performTextInput("warten auf\nxyzzy")
        press("Create cards")
        press("Don't send")
        assertTrue(server.bodies("POST /api/phrases").isEmpty())
        press("Create cards")
        press("Send")
        appears("Your new cards")
        compose.onNodeWithText("xyzzy").assertExists()
        press("warten auf")
        appears("Written by AI, it can be wrong")
        Espresso.pressBack()
        appears("Your new cards")
        press("Done")

        server.queue = listOf("a", "b")
        appears("My phrases")
        press("My phrases")
        appears("Study")
        // A card is paused from its row and deleted only after a question.
        compose.onAllNodesWithContentDescription("More options").onLast().performClick()
        press("Delete")
        appears("Delete this card?")
        press("Cancel")
        assertTrue(server.requests.none { it.first.startsWith("DELETE") })
        press("Study")
        appears("Left: 2")
        press("Show the translation")
        appears("I am waiting for you.")
        press("an")
        appears("Your answer: an")
        compose.onRoot().captureRoboImage("src/test/snapshots/phrase-answer.png", RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))
        server.queue = listOf("b")
        press("Again")
        appears("Left: 1")
        // The explanation of the buttons comes only once.
        press("auf")
        appears("Correct")
        compose.onNodeWithText("How well did you remember?").assertDoesNotExist()

        // An edit keeps the study session, and unsaved changes are not lost by mistake.
        compose.onNodeWithContentDescription("Card actions").performClick()
        press("Edit")
        appears("First example, the question of the card")
        compose.onNode(hasSetTextAction() and hasText("waiting for somebody")).performTextReplacement("to wait for")
        compose.onNodeWithContentDescription("Close").performClick()
        press("Keep editing")
        press("Save")
        appears("to wait for")
        assertEquals("to wait for", server.bodies("PATCH /api/notes/note-b").single().getJSONObject("content").getString("meaning"))
        server.queue = emptyList()
        press("Good")
        appears("Done for today")
        compose.onNodeWithText("Answers in this session: 2").assertIsDisplayed()
        assertEquals(listOf(1, 3), server.requests.filter { it.first.endsWith("/reviews") }.map { it.second.getInt("rating") })
        press("Back to the deck")
        appears("Cards that wait")
    }
}

/** Takes a text and reports nothing until the test says how the reading ended. */
@Implements(TextToSpeech::class)
class QueueingEngine : ShadowTextToSpeech() {
    var queued: String? = null
    private var stopped = false
    @Implementation override fun speak(text: CharSequence, queueMode: Int, params: Bundle?, utteranceId: String): Int {
        queued = utteranceId
        stopped = false
        return TextToSpeech.SUCCESS
    }
    @Implementation override fun stop(): Int { stopped = true; return TextToSpeech.SUCCESS }
    override fun isStopped() = stopped
    fun fail() { utteranceProgressListener.onError(queued, TextToSpeech.ERROR_SYNTHESIS); queued = null }
    fun finish() { val id = queued; queued = null; utteranceProgressListener.onDone(id) }
}

/** Knows who holds the audio focus. */
@Implements(AudioManager::class)
class FocusLog : ShadowAudioManager() {
    val held = mutableSetOf<FocusRequest>()
    @Implementation override fun requestAudioFocus(request: FocusRequest): Int { held += request; return super.requestAudioFocus(request) }
    @Implementation override fun abandonAudioFocusRequest(request: FocusRequest): Int { held -= request; return super.abandonAudioFocusRequest(request) }
}

private object NoTokens : Tokens { override fun load(): String? = null; override fun save(token: String) = Unit; override fun clear() = Unit }

/** Remembers every request and answers like the API. */
private class PhraseServer : Api(base = { "test" }) {
    val requests = mutableListOf<Pair<String, JSONObject>>()
    val paths = mutableListOf<String>()
    val decks = mutableListOf<Pair<String, String?>>()
    var queue = emptyList<String>()
    /** Failures and refusals that happen once. */
    val failures = mutableMapOf<String, IOException>()
    val refusals = mutableMapOf<String, Int>()
    /** The session key of the last request. */
    val keys = mutableMapOf<String, String?>()
    /** Answers that the server has read already and that are still on their way. */
    val held = mutableMapOf<String, CompletableDeferred<Unit>>()
    fun hold(name: String) = CompletableDeferred<Unit>().also { held[name] = it }
    var uploaded = ""
    var packageBytes = 100

    fun bodies(name: String) = requests.filter { it.first == name }.map { it.second }

    override suspend fun upload(path: String, token: String?, open: () -> InputStream): JSONObject {
        uploaded = open().use { String(it.readBytes()) }
        return JSONObject(answer("POST", path, token, null))
    }
    override suspend fun download(path: String, token: String?, to: File) = to.writeText(answer("GET", path, token, null))
    override suspend fun bytes(path: String, method: String, token: String?, body: ByteArray?, contentType: String, timeout: Int) = answer(method, path, token, body).toByteArray()

    private suspend fun answer(method: String, path: String, token: String?, data: ByteArray?): String {
        val name = "$method ${path.substringBefore('?')}"
        val body = data?.let { JSONObject(String(it)) } ?: JSONObject()
        requests += name to body
        paths += path
        keys[name] = token
        failures.remove(name)?.let { throw it }
        refusals.remove(name)?.let { held.remove(name)?.await(); throw ApiError(it, "card_changed", null) }
        return when {
            name == "POST /api/sessions" -> """{"token":"stub"}"""
            // Every sign-in has a key of its own.
            name == "POST /api/login" -> """{"token":"profile${bodies(name).size.takeIf { it > 1 } ?: ""}"}"""
            name == "GET /api/catalog" -> """{"exams":[]}"""
            name == "GET /api/attempts" -> """{"attempts":[],"skills":[]${if (token.orEmpty().startsWith("profile")) ""","profile":{"email":"learner@example.org"}""" else ""}}"""
            name == "GET /api/decks" -> """{"decks":[${decks.joinToString(",") { view(it.first, it.second) }}],"package_bytes":$packageBytes}"""
            name == "POST /api/decks" -> {
                val id = body.getString("id")
                // The same id is the same deck.
                if (decks.none { it.first == id }) decks += id to null
                names[id] = body.getString("name")
                view(id, null)
            }
            name == "POST /api/phrases" -> strings(body.getJSONArray("phrases")).partition { it != "xyzzy" }.let { (known, unknown) ->
                """{"notes":[${known.joinToString(",") { note(it, it) }}],"rejected":${JSONArray(unknown)}}""" }
            name.endsWith("/cards") -> """{"cards":[${card("a", "Cards that wait")}],"next_offset":null}"""
            name.endsWith("/queue") -> {
                """{"counts":{"new":${queue.size},"learning":0,"review":0,"total":2},"cards":[${queue.joinToString(",") { id -> JSONObject(card(id)).apply { edited[id]?.let { getJSONObject("note").put("content", it) } }.toString() }}]}"""
            }
            name.endsWith("/reviews") -> card("a")
            name.startsWith("PATCH /api/notes/") -> path.substringAfterLast("note-").let { id ->
                edited[id] = body.getJSONObject("content")
                JSONObject(note(id, "")).put("content", edited[id]).toString()
            }
            name == "POST /api/imports" -> """{"notes":1,"cards":2,"existing":3,"skipped":0,"media":0,"missing_media":0}"""
            name == "GET /api/export" -> "exported ${path.substringAfter("deck=", "everything")}"
            name.endsWith("/media") -> throw ApiError(404, "not_found", null)
            else -> ""
        }.also { held.remove(name)?.await() }
    }

    private val names = mutableMapOf<String, String>()
    private val edited = mutableMapOf<String, JSONObject>()
    private fun view(id: String, parent: String?) = JSONObject(Companion.view(id, parent)).put("name", names[id] ?: id).toString()

    companion object {
        fun view(id: String, parent: String?) = """{"id":"$id","parent":${parent?.let { "\"$it\"" }},"name":"$id","new_per_day":20,"reviews_per_day":200,"counts":{"new":1,"learning":0,"review":0,"total":1}}"""
        fun note(id: String, phrase: String) = """{"id":"note-$id","kind":"phrase","tags":[],"language":"en","generated":true,"audio":[],
            "content":{"phrase":"$phrase","pattern":"auf + Akk.","meaning":"waiting for somebody","usage":"The person or thing you wait for stands in the accusative.","level":"A2",
            "examples":[{"text":"Ich warte auf dich.","translation":"I am waiting for you."},{"text":"Wir warten auf den Bus.","translation":"We are waiting for the bus."}],
            "gap":{"answer":"auf","options":["an","auf","für"]},"forms":{"present":"wartet","past":"wartete","perfect":"hat gewartet"},"related":[],
            "mistake":{"wrong":"Ich warte für dich.","right":"Ich warte auf dich.","why":"German uses auf here."},"colloquial":null}}"""
        fun card(id: String, phrase: String = "warten auf") = if (id == "imported") """{"id":"imported","deck":"deck","note":{"id":"n","kind":"anki","content":null,"tags":[],"language":null,"generated":false,"audio":[]},
            "state":"new","due":null,"reps":0,"lapses":0,"suspended":false,"page":{"title":"猫","subtitle":"kočka","question":"猫","answer":"猫<hr id=answer><img src=\"ustami-media://note/ko%C4%8Dka.png\">","css":"",
            "question_sounds":["猫 1.mp3"],"answer_sounds":["b.mp3"]}}"""
        else """{"id":"$id","deck":"deck","note":${note(id, phrase)},"state":"new","due":null,"reps":3,"lapses":0,"suspended":false,
            "answers":[{"rating":1,"minutes":1.0,"days":null},{"rating":2,"minutes":5.5,"days":null},{"rating":3,"minutes":10.0,"days":null},{"rating":4,"minutes":null,"days":8}]}"""
    }
}
