import SwiftData
import UIKit
import XCTest
@testable import Ustami

final class StudyPersistenceTests: XCTestCase {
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

        savingFails = false
        await store.leave()
        XCTAssertNil(store.attempt)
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
        player.resume()
        XCTAssertTrue(player.playing)
    }
}
