import AVFoundation
import SwiftData
import XCTest
@testable import Ustami

/// Requests run one after another in every test, and each test starts with an empty server.
final class PhraseTests: XCTestCase {
    private var container: ModelContainer?

    @MainActor private func newStore() throws -> Store {
        PhraseServer.reset()
        let container = try ModelContainer(for: SavedAttempt.self, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        self.container = container
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [PhraseServer.self]
        return Store(context: container.mainContext, address: "http://stub.localhost", testing: true, session: URLSession(configuration: configuration))
    }

    @MainActor func testTheDeviceReadsATextWithoutARecording() async throws {
        let store = try newStore()
        let book = store.phrases
        await book.load()
        let voice = SilentVoice()
        book.voice = voice
        let text = "Ich warte auf dich."
        let note = try JSONDecoder().decode(Note.self, from: Data(PhraseServer.note("auf", audio: #"{"text":"\#(text)","path":"/api/notes/note-auf/audio/1"}"#).utf8))
        let request = "GET /api/notes/note-auf/audio/1"
        for automatic in [false, true] {
            PhraseServer.refusals[request] = 429
            await book.speak(text, of: note, automatic: automatic)
        }
        XCTAssertEqual(voice.spoken, [text, text])
        XCTAssertNil(book.error)

        // A card that is left before the answer stays silent.
        PhraseServer.refusals[request] = 429
        PhraseServer.slow = [request]
        let left = Task { await book.speak(text, of: note) }
        while PhraseServer.bodies(request).count < 3 { try await Task.sleep(for: .milliseconds(5)) }
        let stops = voice.stops
        book.silence()
        XCTAssertEqual(voice.stops, stops + 1)
        await left.value
        XCTAssertEqual(voice.spoken.count, 2)

        // So does one whose headphones are disconnected before the answer.
        PhraseServer.refusals[request] = 429
        PhraseServer.slow = [request]
        let unplugged = Task { await book.speak(text, of: note) }
        while PhraseServer.bodies(request).count < 4 { try await Task.sleep(for: .milliseconds(5)) }
        NotificationCenter.default.post(name: AVAudioSession.routeChangeNotification, object: nil,
                                        userInfo: [AVAudioSessionRouteChangeReasonKey: AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue])
        await unplugged.value
        XCTAssertEqual(voice.spoken.count, 2)
        XCTAssertNil(book.error)

        // Without a German voice the learner is told why there is no sound.
        voice.available = false
        PhraseServer.refusals[request] = 429
        await book.speak(text, of: note, automatic: true)
        XCTAssertNil(book.error)
        PhraseServer.refusals[request] = 429
        await book.speak(text, of: note)
        XCTAssertNotNil(book.error)
    }

    @MainActor func testTheDeviceReadsACardWhenTheServerHasNoVoice() async throws {
        let store = try newStore()
        let book = store.phrases
        let voice = SilentVoice()
        book.voice = voice
        let text = "Ich warte auf dich."
        let note = try JSONDecoder().decode(Note.self, from: Data(PhraseServer.note("auf").utf8))
        await book.speak(text, of: note)
        await book.speak(text, of: note, automatic: true)
        XCTAssertEqual(voice.spoken, [text, text])
        XCTAssertNil(book.error)
        voice.available = false
        await book.speak(text, of: note, automatic: true)
        XCTAssertNil(book.error)
        await book.speak(text, of: note)
        XCTAssertNotNil(book.error)
        // Nothing has left the device.
        XCTAssertTrue(PhraseServer.requests.isEmpty)
    }

    @MainActor func testTheFirstPhrasesCreateOneDeckAndARepeatedRequestKeepsItsId() async throws {
        let store = try newStore()
        let book = store.phrases
        book.entry.lines = [.init(text: " warten auf "), .init(text: ""), .init(text: "xyzzy")]
        PhraseServer.failures = ["POST /api/phrases": URLError(.timedOut)]
        let lost = await book.createCards(in: nil, language: "ru")
        XCTAssertNil(lost)
        XCTAssertNotNil(book.error)
        XCTAssertEqual(book.entry.phrases, ["warten auf", "xyzzy"])

        let created = await book.createCards(in: nil, language: "ru")
        XCTAssertEqual(created?.notes.map(\.content.phrase), ["warten auf"])
        // The word without a card waits to be corrected.
        XCTAssertEqual(book.entry.phrases, ["xyzzy"])
        XCTAssertNil(book.error)
        XCTAssertEqual(PhraseServer.decks.count, 1)
        let requests = PhraseServer.bodies("POST /api/phrases")
        XCTAssertEqual(Set(requests.map { $0["id"] as? String }).count, 1)
        XCTAssertEqual(requests.last?["language"] as? String, "ru")

        // Other words are another request.
        book.entry.lines = [.init(text: "warten")]
        _ = await book.createCards(in: nil, language: "ru")
        XCTAssertNotEqual(PhraseServer.bodies("POST /api/phrases").last?["id"] as? String, requests.last?["id"] as? String)
        XCTAssertEqual(PhraseServer.decks.count, 1)
    }

    @MainActor func testAnAnswerMovesOnAtOnceAndIsSentAgainUnchanged() async throws {
        let store = try newStore()
        PhraseServer.queue = ["a", "b"]
        let study = PhraseStudy(PhraseServer.deck, store.phrases)
        await study.resume()
        XCTAssertEqual(study.current?.id, "a")
        // Without the answer on the screen nothing can be rated.
        await study.rate(PhraseStudy.good)
        XCTAssertTrue(PhraseServer.bodies("POST /api/cards/a/reviews").isEmpty)

        study.reveal("an")
        XCTAssertEqual(study.suggested, PhraseStudy.again)
        PhraseServer.failures = ["POST /api/cards/a/reviews": URLError(.notConnectedToInternet)]
        await study.rate(PhraseStudy.again)
        XCTAssertEqual(study.current?.id, "b")
        XCTAssertFalse(study.revealed)
        XCTAssertTrue(study.saving)
        XCTAssertNotNil(study.error)
        // The next card waits until the first answer is saved.
        study.reveal()
        XCTAssertEqual(study.suggested, PhraseStudy.good)
        await study.rate(PhraseStudy.good)
        XCTAssertEqual(study.current?.id, "b")

        PhraseServer.queue = ["a", "b"]
        await study.resume()
        let sent = PhraseServer.bodies("POST /api/cards/a/reviews")
        XCTAssertEqual(sent.count, 2)
        XCTAssertEqual(Set(sent.map { $0["id"] as? String }).count, 1)
        XCTAssertEqual(sent.last?["rating"] as? Int, PhraseStudy.again)
        XCTAssertEqual(sent.last?["reps"] as? Int, 3)
        XCTAssertNil(study.error)
        // The open card stays although the server would show the forgotten one first.
        XCTAssertEqual(study.cards.map(\.id), ["b", "a"])
        XCTAssertTrue(study.revealed)

        // Another device has answered this card meanwhile.
        PhraseServer.refusals = ["POST /api/cards/b/reviews": 409]
        PhraseServer.queue = ["a"]
        await study.rate(PhraseStudy.good)
        XCTAssertEqual(study.current?.id, "a")
        study.reveal()
        PhraseServer.queue = []
        await study.rate(PhraseStudy.easy)
        XCTAssertTrue(study.finished)
        XCTAssertEqual(study.answered, 3)
    }

    @MainActor func testAWaitingAnswerOutlivesTheStudyScreen() async throws {
        let store = try newStore()
        PhraseServer.queue = ["a", "b"]
        let closed = PhraseStudy(PhraseServer.deck, store.phrases)
        await closed.resume()
        closed.reveal()
        PhraseServer.failures = ["POST /api/cards/a/reviews": URLError(.notConnectedToInternet)]
        await closed.rate(PhraseStudy.hard)

        // Still offline: the next session does not lose the answer and takes no other.
        PhraseServer.failures = ["POST /api/cards/a/reviews": URLError(.notConnectedToInternet)]
        let reopened = PhraseStudy(PhraseServer.deck, store.phrases)
        await reopened.resume()
        XCTAssertTrue(reopened.saving)
        XCTAssertNotNil(reopened.error)

        PhraseServer.queue = ["b"]
        await reopened.resume()
        let sent = PhraseServer.bodies("POST /api/cards/a/reviews")
        XCTAssertEqual(sent.count, 3)
        XCTAssertEqual(Set(sent.map { $0["id"] as? String }).count, 1)
        XCTAssertEqual(sent.last?["rating"] as? Int, PhraseStudy.hard)
        XCTAssertFalse(reopened.saving)
        XCTAssertEqual(reopened.current?.id, "b")
        XCTAssertEqual(reopened.answered, 0)

        // The list of decks sends it too, and with the history it is forgotten.
        reopened.reveal()
        PhraseServer.failures = ["POST /api/cards/b/reviews": URLError(.timedOut)]
        await reopened.rate(PhraseStudy.good)
        await store.phrases.load()
        XCTAssertEqual(PhraseServer.bodies("POST /api/cards/b/reviews").count, 2)
        XCTAssertNil(store.phrases.pending)
    }

    @MainActor func testDeletingNamesTheCardAndNotItsNote() async throws {
        let store = try newStore()
        PhraseServer.queue = ["a"]
        let study = PhraseStudy(PhraseServer.deck, store.phrases)
        await study.resume()
        let card = try XCTUnwrap(study.current)
        _ = await store.phrases.delete(card)
        XCTAssertEqual(PhraseServer.requests.map(\.name).filter { $0.hasPrefix("DELETE") }, ["DELETE /api/cards/a"])
    }

    @MainActor func testAWaitingAnswerJoinsTheProfile() async throws {
        let store = try newStore()
        PhraseServer.queue = ["a"]
        let study = PhraseStudy(PhraseServer.deck, store.phrases)
        await study.resume()
        study.reveal()
        let path = "POST /api/cards/a/reviews"
        PhraseServer.failures = [path: URLError(.timedOut)]
        await study.rate(PhraseStudy.good)
        store.phrases.entry.lines[0].text = "warten auf"

        // The attempt before the sign-in fails too, the one after it arrives.
        PhraseServer.failures = [path: URLError(.timedOut)]
        let code = try loginCode()
        try await store.signIn(code, code: "123456")
        let sent = PhraseServer.bodies(path)
        XCTAssertEqual(sent.count, 3)
        XCTAssertEqual(Set(sent.map { $0["id"] as? String }).count, 1)
        XCTAssertEqual(PhraseServer.keys[path], "Bearer profile")
        XCTAssertNil(store.phrases.pending)
        XCTAssertEqual(store.phrases.entry.phrases, ["warten auf"])

        // Whoever uses the device after a sign-out gets nothing of it.
        PhraseServer.queue = ["b"]
        await study.resume()
        study.reveal()
        PhraseServer.failures = ["POST /api/cards/b/reviews": URLError(.timedOut)]
        await study.rate(PhraseStudy.good)
        XCTAssertNotNil(store.phrases.pending)
        await store.signOut()
        XCTAssertNil(store.phrases.pending)
        XCTAssertTrue(store.phrases.entry.phrases.isEmpty)
    }

    @MainActor func testAnAnswerDuringTheRefreshOfTheQueueIsSent() async throws {
        let store = try newStore()
        PhraseServer.queue = ["a", "b", "c"]
        let study = PhraseStudy(PhraseServer.deck, store.phrases)
        await study.resume()
        study.reveal()
        PhraseServer.queue = ["b", "c"]
        PhraseServer.slow = ["GET /api/decks/deck/queue"]
        let first = Task { await study.rate(PhraseStudy.good) }
        while study.saving || PhraseServer.bodies("POST /api/cards/a/reviews").isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        XCTAssertTrue(study.busy)
        study.reveal()
        await study.rate(PhraseStudy.good)
        PhraseServer.queue = ["c"]
        await first.value
        XCTAssertEqual(PhraseServer.bodies("POST /api/cards/b/reviews").count, 1)
        XCTAssertFalse(study.saving)
        XCTAssertEqual(study.cards.map(\.id), ["c"])
    }

    /// The next card is on the screen before the server confirms that it is still there.
    @MainActor func testACardThatIsGoneFromTheQueueLeavesTheScreen() async throws {
        let store = try newStore()
        PhraseServer.queue = ["a", "b", "c"]
        let study = PhraseStudy(PhraseServer.deck, store.phrases)
        await study.resume()
        study.reveal()
        PhraseServer.queue = ["c"]
        PhraseServer.slow = ["GET /api/decks/deck/queue"]
        let first = Task { await study.rate(PhraseStudy.good) }
        while study.current?.id != "b" { try await Task.sleep(for: .milliseconds(5)) }
        study.reveal("an")
        await first.value
        XCTAssertEqual(study.cards.map(\.id), ["c"])
        XCTAssertFalse(study.revealed)
        XCTAssertNil(study.chosen)
        study.reveal()
        PhraseServer.queue = []
        await study.rate(PhraseStudy.good)
        XCTAssertTrue(study.finished)
        XCTAssertEqual(study.answered, 2)
        XCTAssertTrue(PhraseServer.bodies("POST /api/cards/b/reviews").isEmpty)
    }

    /// The decks learn first that the session has ended. The history that was already on its way must not bring the profile back.
    @MainActor func testALateHistoryDoesNotReviveAnEndedProfile() async throws {
        let store = try newStore()
        let code = try loginCode()
        for goesOn in [false, true] {
            try await store.signIn(code, code: "123456")
            XCTAssertEqual(store.email, "learner@example.org")
            let sessions = PhraseServer.bodies("POST /api/sessions").count
            let loads = PhraseServer.bodies("GET /api/attempts").count
            PhraseServer.slow = ["GET /api/attempts"]
            let home = Task { await store.loadHome() }
            while PhraseServer.bodies("GET /api/attempts").count == loads { try await Task.sleep(for: .milliseconds(5)) }
            PhraseServer.refusals = ["GET /api/decks": 401]
            await store.phrases.load()
            XCTAssertTrue(store.profileEnded)
            if goesOn {
                store.continueAsGuest()
                await store.loadHome()
            }
            await home.value
            XCTAssertNil(store.email)
            XCTAssertFalse(store.hasProfile)
            XCTAssertEqual(store.choosing, !goesOn)
            XCTAssertEqual(store.profileEnded, !goesOn)
            // The guest gets a history of their own, and nobody gets a session before the choice.
            XCTAssertEqual(store.history != nil, goesOn)
            XCTAssertEqual(PhraseServer.bodies("POST /api/sessions").count, sessions + (goesOn ? 1 : 0))
        }
    }

    /// The first launch asks for a guest session, and the learner signs in before it arrives.
    @MainActor func testALateGuestSessionDoesNotReplaceTheProfile() async throws {
        let store = try newStore()
        PhraseServer.slow = ["POST /api/sessions"]
        let home = Task { await store.loadHome() }
        while PhraseServer.bodies("POST /api/sessions").isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        try await store.signIn(try loginCode(), code: "123456")
        await home.value
        XCTAssertEqual(store.email, "learner@example.org")
        await store.phrases.load()
        XCTAssertEqual(PhraseServer.keys["GET /api/attempts"], "Bearer profile")
        XCTAssertEqual(PhraseServer.keys["GET /api/decks"], "Bearer profile")
    }

    /// Signing in ends the guest session. What it refuses afterwards says nothing about the profile.
    @MainActor func testALateRefusalOfTheGuestDoesNotEndTheProfile() async throws {
        for path in ["/api/cards/a", "/api/attempts/x"] {
            let store = try newStore()
            await store.loadHome()
            let name = "DELETE \(path)"
            PhraseServer.refusals = [name: 401]
            PhraseServer.slow = [name]
            let deletion = Task {
                if path.contains("cards") { _ = try? await store.call(path, method: "DELETE") } else { await store.delete("x") }
            }
            while PhraseServer.bodies(name).isEmpty { try await Task.sleep(for: .milliseconds(5)) }
            try await store.signIn(try loginCode(), code: "123456")
            await deletion.value
            XCTAssertEqual(store.email, "learner@example.org", path)
            XCTAssertTrue(store.hasProfile)
            XCTAssertFalse(store.profileEnded || store.sessionEnded || store.choosing)
            // Nothing is deleted in the profile instead.
            XCTAssertEqual(PhraseServer.bodies(name).count, 1)
        }
    }

    /// The decks learn first that the session has ended, and the server confirms the deletion only after the next sign-in.
    @MainActor func testALateConfirmationDoesNotTouchTheNextProfile() async throws {
        let actions: [(String, (Store) async -> Void)] = [("/api/profile", { await $0.deleteProfile() }), ("/api/sessions/current", { await $0.signOut() }),
            ("/api/attempts", { await $0.deleteHistory() })]
        for (path, act) in actions {
            for goesOn in [true, false] {
                let store = try newStore()
                try await store.signIn(try loginCode(), code: "123456")
                PhraseServer.slow = ["DELETE \(path)"]
                let action = Task { await act(store) }
                while PhraseServer.bodies("DELETE \(path)").isEmpty { try await Task.sleep(for: .milliseconds(5)) }
                PhraseServer.refusals = ["GET /api/decks": 401]
                await store.phrases.load()
                XCTAssertTrue(store.profileEnded, path)
                if goesOn {
                    try await store.signIn(try loginCode(), code: "123456")
                    await store.phrases.load()
                    XCTAssertNil(store.history, "The confirmation must arrive after the sign-in")
                }
                await action.value
                XCTAssertEqual(store.hasProfile, goesOn, path)
                XCTAssertEqual(store.choosing, !goesOn, path)
                XCTAssertEqual(store.history != nil, goesOn, path)
                XCTAssertEqual(store.phrases.decks != nil, goesOn, path)
                // If nobody has gone on, what the learner asked for is complete. Only the deleted history leaves a profile to return to.
                XCTAssertEqual(store.profileEnded, !goesOn && path == "/api/attempts", path)
            }
        }
    }

    private func loginCode() throws -> LoginCode {
        try JSONDecoder().decode(LoginCode.self, from: Data(#"{"id":"code","email":"learner@example.org","resend_at":"2030-01-01T00:00:00Z"}"#.utf8))
    }

    /// A guest signs in while the history is loading.
    @MainActor func testALateGuestHistoryDoesNotReplaceTheProfile() async throws {
        let store = try newStore()
        PhraseServer.slow = ["GET /api/attempts"]
        let home = Task { await store.loadHome() }
        while PhraseServer.bodies("GET /api/attempts").isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        let code = try loginCode()
        try await store.signIn(code, code: "123456")
        await home.value
        XCTAssertEqual(store.email, "learner@example.org")
        XCTAssertTrue(store.hasProfile)
    }

    @MainActor func testDecksAreForgottenWithTheHistory() async throws {
        let store = try newStore()
        PhraseServer.decks = [("top", nil), ("verbs", "top"), ("other", nil)]
        await store.phrases.load()
        XCTAssertEqual(store.phrases.tree.map { "\($0.deck.id) \($0.depth)" }, ["top 0", "verbs 1", "other 0"])
        XCTAssertEqual(store.phrases.family(of: "top"), ["top", "verbs"])
        await store.deleteHistory()
        XCTAssertNil(store.phrases.decks)
    }

    @MainActor func testTheHistoryAndTheDecksShareOneNewGuest() async throws {
        let store = try newStore()
        async let home: Void = store.loadHome()
        async let decks: Void = store.phrases.load()
        _ = await (home, decks)
        XCTAssertEqual(PhraseServer.bodies("POST /api/sessions").count, 1)
        XCTAssertNotNil(store.history)
    }

    @MainActor func testAnImportSendsTheFileAndTheDecksAppear() async throws {
        let store = try newStore()
        let file = FileManager.default.temporaryDirectory.appending(path: "decks.apkg")
        try Data("package".utf8).write(to: file)
        PhraseServer.refusals = ["POST /api/imports": 413]
        do { _ = try await store.phrases.importDecks(from: file); XCTFail("The file is too large") } catch {
            XCTAssertEqual(PhraseBook.message(error), "This file is too large. Export the decks one by one or without media.")
        }
        PhraseServer.decks = [("Slovesa", nil)]
        let report = try await store.phrases.importDecks(from: file)
        XCTAssertEqual(report, ImportReport(notes: 1, cards: 2, existing: 3, skipped: 0, missing_media: 0))
        XCTAssertEqual(store.phrases.decks?.map(\.name), ["Slovesa"])

        // A name that no file could have becomes a readable one.
        let deck = try JSONDecoder().decode(Deck.self, from: Data(#"{"id":"d","parent":null,"name":"A/B: C","new_per_day":1,"reviews_per_day":1}"#.utf8))
        let exported = try await store.phrases.exportDecks(deck)
        XCTAssertEqual(exported.lastPathComponent, "A B  C.apkg")
        XCTAssertEqual(try Data(contentsOf: exported), Data("exported".utf8))
        PhraseServer.failures = ["GET /api/export": URLError(.notConnectedToInternet)]
        do { _ = try await store.phrases.exportDecks(nil); XCTFail("No connection") } catch { XCTAssertNotNil(PhraseBook.message(error)) }
    }

    @MainActor func testAnImportedCardIsStudiedByItsPage() async throws {
        let store = try newStore()
        PhraseServer.queue = ["imported"]
        let study = PhraseStudy(PhraseServer.deck, store.phrases)
        await study.resume()
        let card = try XCTUnwrap(study.current)
        let page = try XCTUnwrap(card.page)
        XCTAssertEqual(page.title, "猫")
        XCTAssertEqual(page.sounds(answer: true), ["猫 1.mp3", "b.mp3"])
        study.reveal()
        XCTAssertEqual(study.suggested, PhraseStudy.good)
        // Media keep their names on the way to the server.
        _ = try? await store.phrases.media("猫 1&2.png", of: card.note)
        XCTAssertEqual(PhraseServer.queries.last, "name=猫 1&2.png")
        await study.rate(PhraseStudy.good)
        XCTAssertEqual(PhraseServer.bodies("POST /api/cards/imported/reviews").count, 1)

        let light = page.document(answer: false, dark: false, textScale: 1)
        XCTAssertTrue(light.contains("default-src 'none'"))
        XCTAssertTrue(light.contains("<div id=\"qa\">猫</div>"))
        XCTAssertFalse(light.contains("nightMode night_mode"))
        XCTAssertTrue(page.document(answer: true, dark: true, textScale: 1.5).contains("kočka"))
    }

    func testAPastedListFillsTheFields() {
        var entry = PhraseEntry()
        entry.lines[0].text = "warten auf\n\n sich freuen \nobwohl"
        let result = entry.split(entry.lines[0].id)
        XCTAssertEqual(entry.lines.map(\.text), ["warten auf", "sich freuen", "obwohl"])
        XCTAssertEqual(result?.next, entry.lines[2].id)
        XCTAssertEqual(result?.left, 0)
        // The return key opens the next field once.
        entry.lines[2].text = "obwohl\n"
        XCTAssertEqual(entry.split(entry.lines[2].id)?.next, entry.lines.last?.id)
        XCTAssertEqual(entry.lines.map(\.text), ["warten auf", "sich freuen", "obwohl", ""])
        XCTAssertNil(entry.split(entry.lines[3].id))

        entry.lines = [.init(text: (1...13).map { "wort \($0)" }.joined(separator: "\n"))]
        XCTAssertEqual(entry.split(entry.lines[0].id)?.left, 3)
        XCTAssertEqual(entry.lines.count, PhraseEntry.maxLines)
        XCTAssertFalse(entry.tooLong)
        entry.lines[0].text = String(repeating: "a", count: 121)
        XCTAssertTrue(entry.tooLong)
    }

    func testTheGapIsAWholeWordOfTheFirstExample() {
        var content = PhraseContent(phrase: "warten auf", examples: [.init(text: "Ich warte darauf, auf dich.", translation: "x")], gap: .init(answer: "auf"))
        XCTAssertEqual(content.question?.before, "Ich warte darauf, ")
        XCTAssertEqual(content.question?.after, " dich.")
        XCTAssertEqual(content.spoken, "Ich warte darauf, auf dich.")
        content.gap = .init(answer: "über")
        XCTAssertNil(content.question)
        XCTAssertEqual(content.spoken, "warten auf")
        // An edited gap word replaces the old one among the options.
        let old = PhraseContent(gap: .init(answer: "auf", options: ["an", "auf"]))
        var edited = old
        edited.gap?.answer = "für"
        edited.examples = [.init()]
        XCTAssertEqual(edited.trimmed(from: old).gap?.options, ["an", "für"])
        XCTAssertTrue(edited.trimmed(from: old).examples.isEmpty)
    }

    func testTheCardLanguageFollowsTheAppButIsNeverGerman() {
        XCTAssertEqual(CardLanguage.current("", app: "ru"), "ru")
        XCTAssertEqual(CardLanguage.current("uk", app: "ru"), "uk")
        XCTAssertNil(CardLanguage.current("", app: "de"))
        XCTAssertEqual(CardLanguage.current("en", app: "de"), "en")
    }
}

/// Notes what it is asked to read instead of reading it.
private final class SilentVoice: DeviceVoice {
    var spoken: [String] = []
    var stops = 0
    var available = true
    override func speak(_ text: String) -> Bool { spoken.append(text); return available }
    override func stop() { stops += 1 }
}

/// Remembers every request and answers like the API.
private final class PhraseServer: URLProtocol {
    nonisolated(unsafe) static var requests: [(name: String, body: [String: Any])] = []
    nonisolated(unsafe) static var decks: [(id: String, parent: String?)] = []
    nonisolated(unsafe) static var queue: [String] = []
    /// Failures and refusals that happen once.
    nonisolated(unsafe) static var failures: [String: URLError] = [:]
    nonisolated(unsafe) static var refusals: [String: Int] = [:]
    /// Answers that take a moment.
    nonisolated(unsafe) static var slow: Set<String> = []
    static let deck = try! JSONDecoder().decode(Deck.self, from: Data(view("deck", nil).utf8))

    /// Queries of the requests for media, decoded.
    nonisolated(unsafe) static var queries: [String] = []
    /// The session key of the last request.
    nonisolated(unsafe) static var keys: [String: String] = [:]

    static func reset() { (requests, decks, queue, failures, refusals, slow, queries, keys) = ([], [], [], [:], [:], [], [], [:]) }
    static func bodies(_ name: String) -> [[String: Any]] { requests.filter { $0.name == name }.map(\.body) }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        var data = Data()
        if let stream = request.httpBodyStream {
            stream.open()
            var bytes = [UInt8](repeating: 0, count: 4096)
            while case let count = stream.read(&bytes, maxLength: bytes.count), count > 0 { data.append(contentsOf: bytes.prefix(count)) }
            stream.close()
        }
        let body = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        let name = "\(request.httpMethod ?? "GET") \(request.url!.path)"
        Self.requests.append((name, body))
        Self.keys[name] = request.value(forHTTPHeaderField: "Authorization")
        if let failure = Self.failures.removeValue(forKey: name) { client?.urlProtocol(self, didFailWithError: failure); return }
        late = Self.slow.remove(name) != nil
        if let status = Self.refusals.removeValue(forKey: name) { return send(#"{"code":"card_changed"}"#, status) }
        switch name {
        case "POST /api/sessions": send(#"{"token":"stub"}"#)
        case "POST /api/login":
            // Every sign-in has a key of its own.
            let count = Self.bodies(name).count
            send(#"{"token":"profile\#(count > 1 ? "\(count)" : "")"}"#)
        case "GET /api/catalog": send(#"{"exams":[]}"#)
        case "GET /api/attempts":
            let profile = Self.keys[name]?.hasPrefix("Bearer profile") == true ? #","profile":{"email":"learner@example.org"}"# : ""
            send(#"{"attempts":[],"skills":[]\#(profile)}"#)
        case "GET /api/decks": send(#"{"decks":[\#(Self.decks.map { Self.view($0.id, $0.parent) }.joined(separator: ","))]}"#)
        case "POST /api/decks":
            let id = body["id"] as! String
            // The same id is the same deck.
            if !Self.decks.contains(where: { $0.id == id }) { Self.decks.append((id, nil)) }
            send(Self.view(id, nil))
        case "POST /api/phrases":
            let phrases = body["phrases"] as! [String]
            send(#"{"notes":[\#(phrases.filter { $0 != "xyzzy" }.map { Self.note($0) }.joined(separator: ","))],"rejected":[\#(phrases.contains("xyzzy") ? "\"xyzzy\"" : "")]}"#)
        case let name where name.hasSuffix("/queue"):
            let queue = Self.queue
            send(#"{"counts":{"new":\#(queue.count),"learning":0,"review":0,"total":2},"cards":[\#(queue.map(Self.card).joined(separator: ","))]}"#)
        case let name where name.hasSuffix("/reviews"): send(Self.card("a"))
        case "POST /api/imports": send(#"{"notes":1,"cards":2,"existing":3,"skipped":0,"media":0,"missing_media":0}"#)
        case "GET /api/export": send("exported")
        case let name where name.hasSuffix("/media"):
            Self.queries.append(request.url?.query(percentEncoded: false) ?? "")
            send("", 404)
        default: send("", 204)
        }
    }

    /// The server has read the request, but its answer takes a moment. The other requests go on meanwhile, so nothing may sleep on their thread.
    nonisolated(unsafe) private var late = false

    private func send(_ body: String, _ status: Int = 200) {
        if late {
            late = false
            nonisolated(unsafe) let request = self
            DispatchQueue.global().asyncAfter(deadline: .now() + 0.4) { request.send(body, status) }
            return
        }
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    private static func view(_ id: String, _ parent: String?) -> String {
        #"{"id":"\#(id)","parent":\#(parent.map { "\"\($0)\"" } ?? "null"),"name":"\#(id)","new_per_day":20,"reviews_per_day":200,"counts":{"new":1,"learning":0,"review":0,"total":1}}"#
    }
    static func note(_ phrase: String, audio: String = "") -> String {
        #"""
        {"id":"note-\#(phrase)","kind":"phrase","tags":[],"language":"en","generated":true,"audio":[\#(audio)],
        "content":{"phrase":"\#(phrase)","pattern":null,"meaning":"m","usage":"u","level":"B1","examples":[{"text":"Ich warte auf dich.","translation":"t"}],
        "gap":{"answer":"auf","options":["an","auf"]},"forms":null,"related":[],"mistake":null,"colloquial":null}}
        """#
    }
    private static func card(_ id: String) -> String {
        if id == "imported" { return #"""
        {"id":"imported","deck":"deck","note":{"id":"n","kind":"anki","content":null,"tags":[],"language":null,"generated":false,"audio":[]},"state":"new","due":null,"reps":0,"lapses":0,"suspended":false,
        "page":{"title":"猫","subtitle":"kočka","question":"猫","answer":"猫<hr id=answer>kočka","css":"","question_sounds":["猫 1.mp3"],"answer_sounds":["b.mp3"]}}
        """# }
        return #"""
        {"id":"\#(id)","deck":"deck","note":\#(note(id)),"state":"new","due":null,"reps":3,"lapses":0,"suspended":false,
        "answers":[{"rating":1,"minutes":1.0,"days":null},{"rating":2,"minutes":5.5,"days":null},{"rating":3,"minutes":10.0,"days":null},{"rating":4,"minutes":null,"days":8}]}
        """#
    }
}
