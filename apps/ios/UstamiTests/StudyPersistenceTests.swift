import SwiftData
import UIKit
import XCTest
@testable import Ustami

final class StudyPersistenceTests: XCTestCase {
    /// A context does not keep its container alive.
    private var container: ModelContainer?

    @MainActor func testWritingCheckpointsAndFlushesWhenLeaving() async throws {
        let container = try ModelContainer(for: SavedAttempt.self,
                                           configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        let store = Store(context: container.mainContext, address: "http://stub.localhost", testing: true)
        await store.loadHome()
        await store.start("schreiben")
        let draft = try XCTUnwrap(store.draft)

        store.updateWriting("Hallo")
        store.updateWriting("Hallo Nora")
        XCTAssertTrue(draft.payload.isEmpty)
        try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(try JSONDecoder().decode(Submission.self, from: draft.payload).writing, "Hallo Nora")

        store.updateWriting("Hallo Nora, vielen Dank.")
        await store.leave()
        XCTAssertNil(store.attempt)
        await store.start("schreiben")
        XCTAssertEqual(store.submission.writing, "Hallo Nora, vielen Dank.")
    }

    @MainActor func testAnUnsentReportOutlivesAnAttemptButNotSigningOut() async throws {
        let container = try ModelContainer(for: SavedAttempt.self,
                                           configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        let store = Store(context: container.mainContext, address: "http://stub.localhost", testing: true)
        store.report = ReportDraft(message: "The recording stops.", email: "learner@example.org")
        await store.start("schreiben")
        await store.leave()
        XCTAssertEqual(store.report.message, "The recording stops.")
        await store.signOut()
        XCTAssertEqual(store.report.message, "")
        XCTAssertNil(store.report.email)
    }

    @MainActor func testWritingCanBeSubmittedWhenLocalSavingFails() async throws {
        let container = try ModelContainer(for: SavedAttempt.self,
                                           configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        var savingFails = false
        let store = Store(context: container.mainContext, address: "http://stub.localhost", testing: true) { context in
            if savingFails { throw CocoaError(.fileWriteOutOfSpace) }
            try context.save()
        }
        await store.start("schreiben")
        XCTAssertNotNil(store.draft)
        savingFails = true

        store.updateWriting("Hallo Nora.")
        await store.submit()
        XCTAssertEqual(store.error, String(localized: "No connection to the server. Try again."))
        XCTAssertEqual(store.submission.writing, "Hallo Nora.")
        XCTAssertNotNil(store.draft)
        XCTAssertNil(store.attempt?.result)

        store.updateWriting("Hallo Nora, vielen Dank.")
        await store.submit()
        XCTAssertNotNil(store.attempt?.result)
        XCTAssertNil(store.draft)
        XCTAssertNil(store.error)
        XCTAssertFalse(store.unfinished.contains { $0.id == store.attempt?.id })

        savingFails = false
        await store.leave()
        XCTAssertNil(store.attempt)
    }

    @MainActor func testAnUntouchedAttemptLeavesNothingBehind() async throws {
        let store = try await storeWithAnUnfinishedMock()
        XCTAssertEqual(store.continued?.id, "earlier")
        // The mock is left before its timer starts, and the letter is opened from a previous one.
        for (mode, parent) in [("lesen", nil), ("hoeren", nil), ("mock", nil), ("schreiben", "letter")] {
            await store.start(mode, parent: parent)
            XCTAssertEqual(store.attempt?.mode, mode)
            // Neither the sound check nor a cleared answer is work.
            store.player.finished("/api/audio/check.m4a")
            store.submission.answers["1"] = 0
            store.persist()
            store.submission.answers["1"] = nil
            store.persist()
            await store.leave()
            XCTAssertNil(store.error)
            XCTAssertEqual(store.unfinished.map(\.id), ["earlier"], mode)
            XCTAssertEqual(store.continued?.id, "earlier", mode)
        }
        XCTAssertEqual(try store.context.fetchCount(FetchDescriptor<SavedAttempt>()), 0)
    }

    @MainActor func testAnAttemptWithWorkStaysAndIsContinued() async throws {
        let store = try await storeWithAnUnfinishedMock()
        let work: [(name: String, mode: String, action: () async -> Void)] = [
            ("answer", "lesen", { store.submission.answers["1"] = 0; store.persist() }),
            ("exercise", "drill", { store.submission.texts["1"] = "dem"; store.persist() }),
            ("letter", "schreiben", { store.updateWriting("Hallo") }),
            ("finished recording", "hoeren", { store.player.finished("/api/audio/1.m4a") }),
            ("interrupted recording", "hoeren", { store.player.saved("/api/audio/1.m4a", 3) }),
            ("running timer", "mock", { await store.begin() }),
            ("submitted block", "mock", { await store.begin(); await store.submit() }),
        ]
        for (name, mode, action) in work {
            await store.start(mode)
            let id = try XCTUnwrap(store.attempt?.id)
            await action()
            let answers = store.submission.answers, letter = store.submission.writing
            // The card to continue is in place when the screen slides away, before the server answers.
            AttemptServer.offline = ["attempts"]
            await store.leave()
            XCTAssertEqual(store.continued?.id, id, name)
            // The leaving screen still shows the work.
            XCTAssertEqual(store.shown?.id, id, name)
            XCTAssertEqual(store.submission.answers, answers, name)
            XCTAssertEqual(store.submission.writing, letter, name)
            store.forgetShown()
            XCTAssertNil(store.draft, name)
            AttemptServer.offline = []
            await store.loadHome()
            XCTAssertEqual(store.unfinished.first?.id, id, name)
            XCTAssertEqual(store.continued?.id, id, name)
        }
    }

    /// The device cannot see work that only the server or another device has, so it does not delete such an attempt.
    @MainActor func testAnAttemptThatMayHaveWorkElsewhereIsNotDeleted() async throws {
        let store = try await storeWithAnUnfinishedMock()
        let doubts: [(name: String, mode: String, action: () async -> Void)] = [
            ("begin without an answer", "mock", { AttemptServer.offline = ["begin"]; await store.begin() }),
            ("submission without an answer", "lesen", { AttemptServer.offline = ["0"]; await store.submit() }),
            ("recognised photo", "schreiben", { _ = try? await store.transcribe(.init()) }),
            ("background", "lesen", { store.enterBackground() }),
        ]
        for (name, mode, action) in doubts {
            await store.start(mode)
            let id = try XCTUnwrap(store.attempt?.id)
            await action()
            AttemptServer.offline = []
            await store.leave()
            XCTAssertEqual(store.unfinished.first?.id, id, name)
        }
        // Its draft may be on another device, where it was started.
        await store.open("earlier")
        XCTAssertNotNil(store.attempt)
        await store.leave()
        XCTAssertTrue(store.unfinished.contains { $0.id == "earlier" })
    }

    @MainActor func testAnUntouchedAttemptLeftOfflineGivesWayToTheEarlierOne() async throws {
        let store = try await storeWithAnUnfinishedMock()
        await store.start("lesen")
        let id = try XCTUnwrap(store.attempt?.id)
        AttemptServer.offline = ["untouched", "attempts"]
        await store.leave()
        XCTAssertNil(store.attempt)
        XCTAssertNotNil(store.error)
        XCTAssertEqual(store.continued?.id, "earlier")

        AttemptServer.offline = []
        await store.loadHome()
        XCTAssertEqual(store.unfinished.map(\.id), [id, "earlier"])
        XCTAssertEqual(store.continued?.id, "earlier")
        // With nothing else to continue it is still offered.
        await store.delete("earlier")
        XCTAssertEqual(store.continued?.id, id)
    }

    @MainActor func testLeavingKeepsAnAttemptTheServerRefusesToDiscard() async throws {
        let store = try await storeWithAnUnfinishedMock()
        await store.start("mock")
        let id = try XCTUnwrap(store.attempt?.id)
        // Another device submitted the first block while the local attempt was still open at step zero.
        let index = try XCTUnwrap(AttemptServer.attempts.firstIndex { $0.id == id })
        AttemptServer.attempts[index].step = 1
        await store.leave()
        XCTAssertNil(store.error)
        XCTAssertEqual(store.unfinished.first?.id, id)
        XCTAssertEqual(try store.context.fetchCount(FetchDescriptor<SavedAttempt>()), 1)
        await store.open(id)
        XCTAssertEqual(store.attempt?.step, 1)
    }

    @MainActor func testBackgroundingBeforeCreationRespondsDisarmsDiscard() async throws {
        let store = try await storeWithAnUnfinishedMock()
        AttemptServer.during = ["POST attempts": { store.enterBackground() }]
        await store.start("lesen")
        let id = try XCTUnwrap(store.attempt?.id)
        await store.leave()
        XCTAssertEqual(store.unfinished.first?.id, id)
    }

    /// Close stays enabled while the feedback loads. The history that closing loads is older than the feedback.
    @MainActor func testALetterClosedWhileItsFeedbackLoadsStaysClosed() async throws {
        let store = try await storeWithAnUnfinishedMock()
        let cases: [(name: String, request: String, offline: Set<String>, refused: Set<String>)] = [
            ("feedback", "POST feedback", [], []),
            ("letter with its feedback", "GET letter", [], []),
            ("lost connection", "POST feedback", ["feedback"], []),
            ("refusal", "POST feedback", [], ["feedback"]),
            ("lost connection to the letter", "GET letter", ["letter"], []),
        ]
        for (name, request, offline, refused) in cases {
            AttemptServer.attempts = [.init(id: "letter", mode: "schreiben", submitted: true)]
            await store.open("letter")
            XCTAssertNotNil(store.attempt?.result, name)
            AttemptServer.during = [request: {
                await store.leave()
                // The feedback may be ready even if its answer does not arrive.
                AttemptServer.attempts[0].reviewed = true
                AttemptServer.offline = offline
                AttemptServer.refused = refused
            }]
            await store.review()
            XCTAssertTrue(AttemptServer.during.isEmpty, name)
            XCTAssertNil(store.attempt, name)
            XCTAssertEqual(store.history?.attempts.map(\.reviewed), [true], name)
            XCTAssertEqual(store.error == nil, offline.isEmpty && refused.isEmpty, name)
            AttemptServer.offline = []
            AttemptServer.refused = []
        }
    }

    /// The list requested on leaving is answered last. Neither its success nor its failure replaces the outcome of the later request.
    @MainActor func testALateHistoryDoesNotReplaceTheOutcomeOfALaterOne() async throws {
        for laterFails in [true, false] {
            let name = laterFails ? "late success" : "late failure"
            let store = try await storeWithAnUnfinishedMock()
            AttemptServer.attempts = [.init(id: "letter", mode: "schreiben", submitted: true)]
            await store.open("letter")
            let (requested, request) = AsyncStream<Void>.makeStream()
            let (released, release) = AsyncStream<Void>.makeStream()
            var leaving: Task<Void, Never>?
            AttemptServer.during = [
                "POST feedback": {
                    leaving = Task { await store.leave() }
                    for await _ in requested { break }
                    AttemptServer.offline = laterFails ? ["attempts"] : []
                },
                "GET attempts": {
                    request.yield()
                    for await _ in released { break }
                },
            ]
            await store.review()
            XCTAssertEqual(store.historyOutdated, laterFails, name)
            AttemptServer.offline = laterFails ? [] : ["attempts"]
            release.yield()
            await leaving?.value
            XCTAssertNil(store.attempt, name)
            XCTAssertEqual(store.historyOutdated, laterFails, name)
            XCTAssertNil(store.error, name)
        }
    }

    /// The new exercise was never on the screen, so it leaves nothing behind. In the background it may be continued on another device.
    @MainActor func testAnExerciseDoesNotOpenAfterItsResultIsClosed() async throws {
        for (background, lost) in [(false, false), (true, false), (false, true), (true, true)] {
            let name = "background: \(background), lost answer: \(lost)"
            let store = try await storeWithAnUnfinishedMock()
            AttemptServer.attempts = [.init(id: "letter", mode: "schreiben", submitted: true)]
            await store.open("letter")
            AttemptServer.during = ["POST attempts": {
                await store.leave()
                if background { store.enterBackground() }
            }]
            AttemptServer.lost = lost ? ["POST attempts"] : []
            await store.start("drill", parent: "letter")
            XCTAssertNil(store.attempt, name)
            XCTAssertNil(store.error, name)
            XCTAssertEqual(AttemptServer.attempts.count, background ? 2 : 1, name)
            XCTAssertEqual(store.history?.attempts.map(\.id), AttemptServer.attempts.map(\.id), name)
            XCTAssertFalse(store.historyOutdated, name)
            XCTAssertEqual(try store.context.fetchCount(FetchDescriptor<SavedAttempt>()), 0, name)
        }

        // Without a connection the list cannot tell what became of the exercise.
        let store = try await storeWithAnUnfinishedMock()
        AttemptServer.attempts = [.init(id: "letter", mode: "schreiben", submitted: true)]
        await store.open("letter")
        AttemptServer.during = ["POST attempts": {
            await store.leave()
            AttemptServer.offline = ["attempts", "untouched"]
        }]
        await store.start("drill", parent: "letter")
        AttemptServer.offline = []
        XCTAssertNil(store.attempt)
        XCTAssertNotNil(store.error)
        XCTAssertTrue(store.historyOutdated)
    }

    /// An ended session closes the result itself. Nothing is requested with the forgotten key.
    @MainActor func testAnExerciseOfAnEndedProfileAsksToSignIn() async throws {
        let store = try await storeWithAnUnfinishedMock(profile: "learner@example.com")
        AttemptServer.attempts = [.init(id: "letter", mode: "schreiben", submitted: true)]
        await store.open("letter")
        AttemptServer.ended = true
        defer { AttemptServer.ended = false }
        var requested = false
        AttemptServer.during = ["DELETE untouched": { requested = true }, "GET attempts": { requested = true }]
        await store.start("drill", parent: "letter")
        AttemptServer.during = [:]
        XCTAssertNil(store.attempt)
        XCTAssertNil(store.error)
        XCTAssertTrue(store.profileEnded)
        XCTAssertFalse(requested)
    }

    @MainActor func testASectionLeftWhileItIsSentStaysClosed() async throws {
        let store = try await storeWithAnUnfinishedMock()
        await store.start("mock")
        let mock = try XCTUnwrap(store.attempt?.id)
        AttemptServer.during = ["POST begin": { await store.leave() }]
        await store.begin()
        XCTAssertNil(store.attempt)
        XCTAssertEqual(store.continued?.id, mock)

        await store.open(mock)
        AttemptServer.during = ["PUT 0": { await store.leave() }]
        await store.submit()
        XCTAssertNil(store.attempt)
        await store.open(mock)
        XCTAssertEqual(store.attempt?.step, 1)
        await store.leave()

        // The letter was accepted, so it is no longer unfinished and its draft is not needed. The list tells so if the answer is lost.
        for (name, offline) in [("answer", []), ("lost answer", ["0"])] as [(String, Set<String>)] {
            await store.start("schreiben")
            let letter = try XCTUnwrap(store.attempt?.id)
            store.updateWriting("Hallo Nora")
            AttemptServer.during = ["PUT 0": {
                await store.leave()
                guard !offline.isEmpty else { return }
                AttemptServer.attempts[0].submitted = true
                AttemptServer.offline = offline
            }]
            await store.submit()
            AttemptServer.offline = []
            XCTAssertNil(store.attempt, name)
            XCTAssertEqual(store.submission.writing, "Hallo Nora", "The leaving screen still shows the letter: \(name)")
            XCTAssertTrue(store.done.contains { $0.id == letter }, name)
            XCTAssertFalse(try store.context.fetch(FetchDescriptor<SavedAttempt>()).contains { $0.identifier == letter }, name)
            XCTAssertNil(store.error, name)
        }

        // A letter that did not arrive keeps its draft.
        await store.start("schreiben")
        let unsent = try XCTUnwrap(store.attempt?.id)
        store.updateWriting("Hallo Nora")
        AttemptServer.during = ["PUT 0": { await store.leave(); AttemptServer.offline = ["0"] }]
        await store.submit()
        AttemptServer.offline = []
        XCTAssertNotNil(store.error)
        await store.open(unsent)
        XCTAssertEqual(store.submission.writing, "Hallo Nora")
    }

    /// ProfileTests checks what the tabs show then.
    @MainActor func testAFailedHistoryIsMarkedAndTheEarlierListStays() async throws {
        let store = try await storeWithAnUnfinishedMock(offline: ["attempts"])
        XCTAssertNil(store.history)
        XCTAssertTrue(store.historyOutdated)
        XCTAssertFalse(store.hasProfile)

        AttemptServer.offline = []
        await store.loadHome()
        XCTAssertEqual(store.unfinished.map(\.id), ["earlier"])
        XCTAssertFalse(store.historyOutdated)

        AttemptServer.offline = ["attempts"]
        await store.loadHome()
        XCTAssertEqual(store.unfinished.map(\.id), ["earlier"])
        XCTAssertTrue(store.historyOutdated)

        // Leaving an attempt asks for the list too.
        AttemptServer.offline = []
        await store.open("earlier")
        await store.leave()
        XCTAssertFalse(store.historyOutdated)
        await store.open("earlier")
        AttemptServer.offline = ["attempts"]
        await store.leave()
        XCTAssertTrue(store.historyOutdated)

        // The owner of a profile is known even without the history that holds the address.
        try await store.signIn(LoginCode(id: "code", email: "learner@example.org", resend_at: ""), code: "482913")
        XCTAssertNil(store.history)
        XCTAssertNil(store.email)
        XCTAssertTrue(store.hasProfile)
    }

    /// After a reinstallation only the key is left. It may belong to a profile, so Settings must not promise a guest's privacy.
    @MainActor func testTheOwnerOfASavedKeyIsUnknownUntilTheHistoryOrAMarkTells() async throws {
        let reinstalled = try await storeWithAnUnfinishedMock(offline: ["attempts"])
        XCTAssertEqual(reinstalled.learner, .unknown)
        AttemptServer.offline = []
        await reinstalled.loadHome()
        XCTAssertEqual(reinstalled.learner, .guest)
        AttemptServer.profile = "learner@example.org"
        await reinstalled.loadHome()
        XCTAssertEqual(reinstalled.learner, .profile)

        let store = try await storeWithAnUnfinishedMock(offline: ["attempts"])
        store.continueAsGuest()
        XCTAssertEqual(store.learner, .guest)
        try await store.signIn(LoginCode(id: "code", email: "learner@example.org", resend_at: ""), code: "482913")
        XCTAssertNil(store.history)
        XCTAssertEqual(store.learner, .profile)
    }

    /// The catalog and the history load together, and each is kept without the other.
    @MainActor func testTheCatalogAndTheHistoryLoadIndependently() async throws {
        let withoutCatalog = try await storeWithAnUnfinishedMock(offline: ["catalog"], profile: "learner@example.org")
        XCTAssertNil(withoutCatalog.catalog)
        XCTAssertEqual(withoutCatalog.unfinished.map(\.id), ["earlier"])
        XCTAssertFalse(withoutCatalog.historyOutdated)
        XCTAssertNotNil(withoutCatalog.error)
        XCTAssertTrue(withoutCatalog.hasProfile)

        let store = try await storeWithAnUnfinishedMock(offline: ["attempts"])
        XCTAssertNotNil(store.catalog)
        XCTAssertNil(store.history)
        XCTAssertTrue(store.historyOutdated)
        XCTAssertNotNil(store.error)

        // On a refresh the list is new and the earlier catalog stays.
        AttemptServer.offline = ["catalog"]
        AttemptServer.attempts.insert(.init(id: "later", mode: "lesen"), at: 0)
        await store.loadHome()
        XCTAssertNotNil(store.catalog)
        XCTAssertEqual(store.unfinished.map(\.id), ["later", "earlier"])
        XCTAssertFalse(store.historyOutdated)
        XCTAssertNotNil(store.error)

        AttemptServer.offline = ["catalog", "attempts"]
        await store.loadHome()
        XCTAssertEqual(store.unfinished.map(\.id), ["later", "earlier"])
        XCTAssertTrue(store.historyOutdated)
        XCTAssertNotNil(store.error)
    }

    /// The levels share the names of sections and skills, so the tabs show the history of one exam at a time.
    @MainActor func testTheChosenExamSelectsTheHistoryAndTheNextAttempt() async throws {
        let store = try await storeWithAnUnfinishedMock()
        AttemptServer.exams = ["telc-b1", "telc-b2"]
        AttemptServer.attempts.insert(.init(id: "later", exam: "telc-b2", mode: "lesen"), at: 0)
        await store.loadHome()
        // Before a choice the tabs open on the exam of the latest attempt.
        XCTAssertEqual(store.exam?.id, "telc-b2")
        XCTAssertEqual(store.unfinished.map(\.id), ["later"])

        store.choose(exam: "telc-b1")
        XCTAssertEqual(store.unfinished.map(\.id), ["earlier"])
        XCTAssertEqual(store.skills.map(\.label), ["telc-b1"])
        XCTAssertEqual(store.nextSkill?.label, "telc-b1")
        await store.start("hoeren")
        store.submission.answers["1"] = 0
        store.persist()
        await store.leave()
        XCTAssertEqual(AttemptServer.attempts.first?.exam, "telc-b1")
        XCTAssertEqual(store.unfinished.count, 2)
        // The next learner on this device starts without the choice.
        await store.signOut()
        AttemptServer.attempts.removeAll { $0.exam == "telc-b1" }
        await store.loadHome()
        XCTAssertEqual(store.exam?.id, "telc-b2")
    }

    /// The history loads without the catalog, so a result can be opened while the exams are unknown.
    @MainActor func testATaskStartedFromAResultKeepsItsExam() async throws {
        let store = try await storeWithAnUnfinishedMock(offline: ["catalog"])
        AttemptServer.exams = ["telc-b1", "telc-b2"]
        AttemptServer.attempts.insert(.init(id: "finished", exam: "telc-b2", mode: "mock", submitted: true), at: 0)
        await store.loadHome()
        XCTAssertNil(store.catalog)
        // One exam is shown even now, and practice of its skill stays in it.
        XCTAssertEqual(store.done.map(\.id), ["finished"])
        XCTAssertEqual(store.unfinished.map(\.id), [])
        XCTAssertEqual(store.skills.map(\.label), ["telc-b2"])
        await store.start("drill", skill: "cases")
        XCTAssertEqual(AttemptServer.attempts.first?.exam, "telc-b2")
        await store.leave()

        await store.open("finished")
        await store.start("schreiben")
        XCTAssertEqual(store.attempt?.mode, "schreiben")
        XCTAssertEqual(AttemptServer.attempts.first?.exam, "telc-b2")
        await store.leave()

        // The tabs can move to another exam while the result is open.
        AttemptServer.offline = []
        await store.loadHome()
        await store.open("finished")
        store.choose(exam: "telc-b1")
        XCTAssertEqual(store.openExam?.id, "telc-b2")
        await store.start("schreiben")
        XCTAssertEqual(AttemptServer.attempts.first?.exam, "telc-b2")
    }

    /// The card of a skill stays open while the history loads, and a newer attempt from another device moves the tabs.
    @MainActor func testTheCardOfASkillKeepsItsExam() async throws {
        let store = try await storeWithAnUnfinishedMock()
        AttemptServer.exams = ["telc-b1", "telc-b2"]
        AttemptServer.attempts = [.init(id: "practised", mode: "drill", submitted: true)]
        await store.loadHome()
        let skill = try XCTUnwrap(store.skills.first)
        XCTAssertEqual(skill.exam, "telc-b1")

        AttemptServer.attempts.insert(.init(id: "newer", exam: "telc-b2", mode: "drill", submitted: true), at: 0)
        await store.loadHome()
        XCTAssertEqual(store.exam?.id, "telc-b2")
        XCTAssertEqual(store.journey(of: skill).map(\.entry.id), ["practised"])
        await store.practise(skill)
        XCTAssertEqual(store.attempt?.exam, "telc-b1")
    }

    /// Each exam has its own levels. The question belongs to the exam of the practice, and the levels of the other one stay.
    @MainActor func testEveryExamHasItsOwnStartingLevel() async throws {
        let store = try await storeWithAnUnfinishedMock()
        AttemptServer.exams = ["telc-b1", "telc-b2"]
        AttemptServer.levels = ["telc-b1": "A2"]
        defer { AttemptServer.levels = nil }
        await store.loadHome()
        XCTAssertEqual(store.levels, ["cases": "A2"])
        await store.start("drill", skill: "cases", exam: "telc-b2")
        XCTAssertNil(store.attempt)
        XCTAssertEqual(store.waiting?.exam, "telc-b2")
        let taken = await store.choose(level: "B1", exam: store.waiting?.exam)
        XCTAssertTrue(taken)
        XCTAssertEqual(AttemptServer.levels, ["telc-b1": "A2", "telc-b2": "B1"])
        XCTAssertEqual(store.levels, ["cases": "A2"])
        store.choose(exam: "telc-b2")
        XCTAssertEqual(store.levels, ["cases": "B1"])
        await store.start("drill", skill: "cases")
        XCTAssertEqual(store.attempt?.exam, "telc-b2")
    }

    /// The choice after an ended session starts a new load, which a slow catalog must not hold up.
    @MainActor func testAnEndedProfileDoesNotWaitForTheCatalog() async throws {
        let store = try await storeWithAnUnfinishedMock(profile: "learner@example.org")
        XCTAssertTrue(store.hasProfile)
        for (offline, silent) in [(["catalog"], []), ([], ["catalog"])] as [(Set<String>, Set<String>)] {
            AttemptServer.ended = false
            AttemptServer.offline = []
            AttemptServer.silent = []
            try await store.signIn(LoginCode(id: "code", email: "learner@example.org", resend_at: ""), code: "482913")
            XCTAssertFalse(store.choosing)
            AttemptServer.ended = true
            AttemptServer.offline = offline
            AttemptServer.silent = silent
            let start = ContinuousClock.now
            await store.loadHome()
            XCTAssertLessThan(ContinuousClock.now - start, .seconds(5))
            XCTAssertTrue(store.choosing)
            XCTAssertTrue(store.profileEnded)
            XCTAssertNil(store.history)
            XCTAssertNil(store.error)
        }
    }

    @MainActor private func storeWithAnUnfinishedMock(offline: Set<String> = [], profile: String? = nil) async throws -> Store {
        AttemptServer.attempts = [.init(id: "earlier", mode: "mock")]
        AttemptServer.exams = ["telc-b1"]
        AttemptServer.offline = offline
        AttemptServer.silent = []
        AttemptServer.refused = []
        AttemptServer.lost = []
        AttemptServer.during = [:]
        AttemptServer.ended = false
        AttemptServer.profile = profile
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [AttemptServer.self]
        let container = try ModelContainer(for: SavedAttempt.self,
                                           configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        self.container = container
        let store = Store(context: container.mainContext, address: "http://stub.localhost", testing: true,
                          session: URLSession(configuration: configuration))
        await store.loadHome()
        return store
    }

    @MainActor func testPlaybackSavesOnPauseAndRestoresIdleTimerOnCompletion() async throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString).appendingPathExtension("wav")
        try StubServer.silence.write(to: file)
        defer { try? FileManager.default.removeItem(at: file) }
        let player = ListeningPlayer()
        defer { player.stop() }
        var savedPositions: [Double] = []
        player.saved = { _, time in savedPositions.append(time) }
        let completed = expectation(description: "Recording finishes")
        player.finished = { _ in completed.fulfill() }

        try player.play(file, name: "test")
        XCTAssertTrue(UIApplication.shared.isIdleTimerDisabled)
        try await Task.sleep(for: .milliseconds(650))
        XCTAssertTrue(savedPositions.isEmpty)
        player.pause()
        XCTAssertEqual(savedPositions.count, 1)
        XCTAssertGreaterThan(try XCTUnwrap(savedPositions.first), 0)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)

        player.resume()
        XCTAssertTrue(UIApplication.shared.isIdleTimerDisabled)
        await fulfillment(of: [completed], timeout: 5)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)
        XCTAssertFalse(player.playing)
    }

    @MainActor func testRestartClearsRecordingsFromResultsAndKeepsDraftAudio() throws {
        let container = try ModelContainer(for: SavedAttempt.self,
                                           configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        let draft = SavedAttempt()
        draft.identifier = "unfinished"
        container.mainContext.insert(draft)
        try container.mainContext.save()

        let files = FileManager.default
        let cache = files.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? files.removeItem(at: cache) }
        for id in ["unfinished", "finished"] {
            let directory = cache.appending(path: id)
            try files.createDirectory(at: directory, withIntermediateDirectories: true)
            try StubServer.silence.write(to: directory.appending(path: "recording.wav"))
        }

        Store.pruneRecordings(in: cache, keepingDraftsIn: ModelContext(container))

        XCTAssertFalse(files.fileExists(atPath: cache.appending(path: "finished").path))
        XCTAssertTrue(files.fileExists(atPath: cache.appending(path: "unfinished/recording.wav").path))
    }

    /// After the exam a recording is ready before it plays, moves to any place and returns to its beginning at the end.
    @MainActor func testAReviewedRecordingCanBeMovedAndReplayed() async throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString).appendingPathExtension("wav")
        try StubServer.silence.write(to: file)
        defer { try? FileManager.default.removeItem(at: file) }
        let player = ListeningPlayer()
        defer { player.stop() }
        try player.load(file, name: "test", rewinds: true)
        XCTAssertFalse(player.playing)
        XCTAssertEqual(player.duration, 2, accuracy: 0.05)
        player.seek(to: -15)
        XCTAssertEqual(player.time, 0)
        player.seek(to: 100)
        XCTAssertLessThan(player.time, player.duration)
        player.seek(to: 1.5)
        player.resume()
        XCTAssertTrue(player.playing)
        let deadline = Date.now.addingTimeInterval(5)
        while player.playing && Date.now < deadline { try await Task.sleep(for: .milliseconds(50)) }
        XCTAssertFalse(player.playing)
        XCTAssertEqual(player.current, "test")
        XCTAssertEqual(player.time, 0, accuracy: 0.05)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)
        player.seek(to: 1)
        player.resume()
        XCTAssertTrue(player.playing)
        // A closing screen falls silent and keeps the picture of its player until it is gone.
        player.silence()
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)
        try await Task.sleep(for: .seconds(1.2))
        XCTAssertTrue(player.playing)
        XCTAssertEqual(player.current, "test")
        XCTAssertEqual(player.time, 1, accuracy: 0.1)
        XCTAssertEqual(player.duration, 2, accuracy: 0.05)
        player.stop()
        XCTAssertFalse(player.playing)
        XCTAssertNil(player.current)
    }
}

/// Keeps a list of attempts like the API: the latest first, a mock with a timer, everything else in one block.
private final class AttemptServer: URLProtocol {
    struct Saved {
        let id: String
        var exam = "telc-b1"
        let mode: String
        var discardable = false
        var step = 0
        var begun = false
        var submitted = false
        var reviewed = false
    }
    nonisolated(unsafe) static var attempts: [Saved] = []
    /// With more than one exam, each has a mistake in the same skill.
    nonisolated(unsafe) static var exams = ["telc-b1"]
    /// The level of short practice in each exam. A server without it knows no levels.
    nonisolated(unsafe) static var levels: [String: String]?
    /// The last path components that lose the connection.
    nonisolated(unsafe) static var offline: Set<String> = []
    /// The last path components that never get an answer.
    nonisolated(unsafe) static var silent: Set<String> = []
    /// The server no longer knows the session.
    nonisolated(unsafe) static var ended = false
    nonisolated(unsafe) static var profile: String?
    /// The last path components that the server refuses.
    nonisolated(unsafe) static var refused: Set<String> = []
    /// The requests that the server handles once without the answer arriving, by method and last path component.
    nonisolated(unsafe) static var lost: Set<String> = []
    /// What happens once while a request is on its way, by its method and last path component.
    nonisolated(unsafe) static var during: [String: @MainActor () async -> Void] = [:]

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        guard let action = Self.during.removeValue(forKey: "\(request.httpMethod ?? "GET") \(request.url!.lastPathComponent)") else { return answer() }
        Task { @MainActor in
            await action()
            answer()
        }
    }

    private static func list(_ exams: [String]) -> String {
        "[\(exams.compactMap { exam in levels?[exam].map { #"{"exam":"\#(exam)","skill":"cases","level":"\#($0)"}"# } }.joined(separator: ","))]"
    }

    private static func content(of request: URLRequest) -> Data {
        guard let stream = request.httpBodyStream else { return request.httpBody ?? Data() }
        stream.open()
        defer { stream.close() }
        var data = Data(), buffer = [UInt8](repeating: 0, count: 1024)
        while case let count = stream.read(&buffer, maxLength: buffer.count), count > 0 { data.append(contentsOf: buffer[..<count]) }
        return data
    }

    private func answer() {
        let url = request.url!
        guard !Self.offline.contains(url.lastPathComponent) else {
            client?.urlProtocol(self, didFailWithError: URLError(.notConnectedToInternet))
            return
        }
        guard !Self.silent.contains(url.lastPathComponent) else { return }
        guard !Self.refused.contains(url.lastPathComponent) else { return send(#"{"code":"ai_failed"}"#, for: url, status: 502) }
        let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let index = Self.attempts.firstIndex { url.pathComponents.contains($0.id) }
        var body = ""
        var status = 200
        switch (request.httpMethod ?? "GET", url.lastPathComponent) {
        case ("PUT", "levels"):
            let choice = (try? JSONDecoder().decode([String: String].self, from: Self.content(of: request))) ?? [:]
            Self.levels?[choice["exam"] ?? ""] = choice["level"]
            body = #"{"levels":\#(Self.list([choice["exam"] ?? ""]))}"#
        case (_, "sessions"), (_, "login"): body = #"{"token":"stub"}"#
        case (_, "catalog"):
            let exams = Self.exams.map { #"{"id":"\#($0)","title":"\#($0)","sound_check":"/api/audio/check.m4a","modes":[],"skills":[]\#(Self.levels == nil ? "" : #","levels":["A1","A2","B1"]"#)}"# }
            body = #"{"exams":[\#(exams.joined(separator: ","))]}"#
        case ("GET", "attempts") where Self.ended, ("POST", "attempts") where Self.ended:
            status = 401
            body = #"{"code":"session_expired"}"#
        case ("GET", "attempts"):
            let all = query.contains { $0.name == "all_exams" && $0.value == "true" }
            let entries = Self.attempts.filter { all || $0.exam == "telc-b1" }.map {
                #"{"id":"\#($0.id)","exam":"\#($0.exam)","mode":"\#($0.mode)","label":"","started_at":"","submitted_at":\#($0.submitted ? "\"2026-01-10T10:30:00Z\"" : "null"),"score":0,"total":0,"reviewed":\#($0.reviewed),"outcomes":\#($0.submitted ? #"[{"kind":"practised","skill":"cases","label":"","examples":[]}]"# : "[]")}"#
            }
            let profile = Self.profile.map { #""profile":{"email":"\#($0)"},"# } ?? ""
            let skills = Self.exams.count < 2 ? [] : Self.exams.map { #"{"id":"cases","exam":"\#($0)","label":"\#($0)","errors":1,"letters":1}"# }
            body = #"{\#(profile)"attempts":[\#(entries.joined(separator: ","))],"skills":[\#(skills.joined(separator: ","))]\#(Self.levels == nil ? "" : #","levels":\#(Self.list(Self.exams))"#)}"#
        case ("POST", "attempts"):
            let new = Saved(id: query.first { $0.name == "id" }!.value!, exam: query.first { $0.name == "exam" }?.value ?? "telc-b1", mode: query.first { $0.name == "mode" }!.value!,
                            discardable: query.contains { $0.name == "discardable" && $0.value == "true" })
            Self.attempts.insert(new, at: 0)
            body = Self.view(new)
        case (_, "transcription"): body = #"{"text":"Hallo"}"#
        case ("DELETE", "untouched"):
            status = 204
            if let index {
                let attempt = Self.attempts[index]
                if attempt.discardable && attempt.step == 0 && !attempt.begun { Self.attempts.remove(at: index) }
                else { status = 409; body = #"{"code":"attempt_not_untouched"}"# }
            }
        case ("DELETE", _):
            status = 204
            if let index { Self.attempts.remove(at: index) }
        case ("POST", "begin"):
            Self.attempts[index!].begun = true
            body = Self.view(Self.attempts[index!])
        case ("PUT", _):
            if Self.attempts[index!].mode == "mock" { Self.attempts[index!].step += 1 } else { Self.attempts[index!].submitted = true }
            Self.attempts[index!].begun = false
            body = Self.view(Self.attempts[index!])
        default:
            Self.attempts[index!].discardable = false
            body = Self.view(Self.attempts[index!])
        }
        send(body, for: url, status: status)
    }

    private func send(_ body: String, for url: URL, status: Int) {
        guard Self.lost.remove("\(request.httpMethod ?? "GET") \(url.lastPathComponent)") == nil else {
            client?.urlProtocol(self, didFailWithError: URLError(.networkConnectionLost))
            return
        }
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    private static func view(_ attempt: Saved) -> String {
        let timed = attempt.mode == "mock"
        if attempt.submitted {
            return #"{"id":"\#(attempt.id)","exam":"\#(attempt.exam)","mode":"\#(attempt.mode)","label":"","step":0,"result":{"sections":[]}}"#
        }
        return #"""
        {"id":"\#(attempt.id)","exam":"\#(attempt.exam)","mode":"\#(attempt.mode)","label":"","step":\#(attempt.step),"deadline":\#(attempt.begun ? "\"2099-01-01T10:00:00Z\"" : "null"),
        "block":{"label":"","minutes":\#(timed ? 90 : 0),"ready":\#(!timed || attempt.begun),"audio_once":\#(timed),"audio":[],"parts":[]}}
        """#
    }
}
