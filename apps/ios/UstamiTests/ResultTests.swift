import SwiftData
import SwiftUI
import XCTest
@testable import Ustami

final class ResultTests: XCTestCase {
    private let modes = [Named(id: "mock", label: "Modelltest"), Named(id: "lesen", label: "Lesen", parts: [Named(id: "lesen-1", label: "Lesen 1")]), Named(id: "schreiben", label: "Schreiben")]
    private let letter = #""writing":{"prompt":null,"points":[],"letter":"Liebe Nora"}"#
    private let review = #""review":{"summary":"Clear.","points":[],"errors":[],"focus":null}"#

    private func next(_ mode: String, _ fields: String...) throws -> NextStep? {
        let body = ([#""id":"a","mode":"\#(mode)","label":"Label","step":0"#] + fields).joined(separator: ",")
        return try JSONDecoder().decode(Attempt.self, from: Data("{\(body)}".utf8)).nextStep(offered: modes)
    }

    func testEveryKindOfAttemptHasItsNextStep() throws {
        XCTAssertEqual(try next("lesen"), .exercise(skill: nil))
        XCTAssertEqual(try next("lesen-1"), .exercise(skill: nil))
        // The exam no longer offers this one, so the server would refuse it.
        XCTAssertNil(try next("lesen-4"))
        XCTAssertEqual(try next("mock"), .firstLetter)
        for mode in ["mock", "schreiben"] {
            XCTAssertEqual(try next(mode, letter), .feedback)
            XCTAssertEqual(try next(mode, letter, review), .practice)
        }
        // A new letter after practice starts the cycle again instead of continuing from its parent.
        XCTAssertEqual(try next("schreiben", letter, #""parent":"b""#), .feedback)
        let skill = #""skill":{"id":"verb_order","label":"Word order"}"#
        XCTAssertEqual(try next("drill", skill, #""parent":"b""#), .newLetter(parent: "b"))
        XCTAssertEqual(try next("drill", skill), .exercise(skill: "verb_order"))
        XCTAssertEqual(try next("drill", #""practice":"mistakes""#), .mistakes)
        XCTAssertEqual(try next("drill", #""practice":"mixed""#), .exercise(skill: nil))
    }

    /// The server applies the same rules, so the explanation and the result agree.
    func testAnAnswerIsComparedWithoutCaseUmlautSpellingAndPunctuation() throws {
        let exercise = try JSONDecoder().decode(Exercise.self, from: Data(#"""
        {"id":"a","format":"order","section":"Word order","prompt":"","options":[],"accept":["Größe, die U-Bahn"],"solution":"","explanation":""}
        """#.utf8))
        for text in ["groesse die u-bahn", " Größe  die U-Bahn. ", "GRÖSSE DIE U-BAHN"] { XCTAssertTrue(exercise.accepts(text), text) }
        for text in ["Größe die U Bahn", "die U-Bahn Größe", ""] { XCTAssertFalse(exercise.accepts(text), text) }
    }

    /// Hören, drills and servers released before the field send no text, and the result opens without it.
    func testAPartOffersItsTextOnlyWhenTheServerSendsIt() throws {
        func section(_ fields: String) throws -> SectionResult {
            try JSONDecoder().decode(SectionResult.self, from: Data(#"{"label":"Lesen 1","score":0,"total":0,\#(fields)"answers":[]}"#.utf8))
        }
        let new = try section(#""passage":"Ab Montag [1] ____ die Busse öfter.","credit":"Example archive, CC BY 4.0","#)
        XCTAssertEqual(new.passage, "Ab Montag [1] ____ die Busse öfter.")
        XCTAssertEqual(new.credit, "Example archive, CC BY 4.0")
        let old = try section("")
        XCTAssertNil(old.passage)
        XCTAssertNil(old.credit)
    }

    func testATranscriptTellsTheSpeakersFromTheirWords() {
        let text = HeardText(number: 41, text: "– Wie spät ist es?\n\nModeration (Radio Beispiel): Es ist 9:30 Uhr.\nJa, noch ein Hinweis: Wir öffnen später.")
        XCTAssertEqual(text.lines, [
            .init(speaker: nil, words: "– Wie spät ist es?"),
            .init(speaker: "Moderation (Radio Beispiel)", words: "Es ist 9:30 Uhr."),
            .init(speaker: nil, words: "Ja, noch ein Hinweis: Wir öffnen später."),
        ])
    }

    /// The result has no options to compare the ads with, and a text in another format stays whole.
    func testAdsKeepTheirPrintWithoutTheQuestions() {
        func ads(_ passage: String, options: [String]? = nil) -> [String]? { ClassifiedAd.parse(passage, options: options)?.map(\.id) }
        XCTAssertEqual(ads("A · Fahrräder. Neu.\nB · Bücher. Alt."), ["A", "B"])
        XCTAssertNil(ads("A · Fahrräder. Neu.\nC · Bücher. Alt."))
        XCTAssertNil(ads("Ein Text ohne Anzeigen."))
        XCTAssertNil(ads("A · Fahrräder. Neu.", options: ["A", "B", "Keine Anzeige"]))
    }

    func testAnUnansweredQuestionIsNotAMistake() {
        func outcome(_ selected: String?, passed: Bool) -> Answer.Outcome {
            Answer(prompt: "Es regnet.", selected: selected, correct: "Richtig", passed: passed, explanation: "").outcome
        }
        XCTAssertEqual(outcome("Richtig", passed: true), .correct)
        XCTAssertEqual(outcome("Falsch", passed: false), .wrong)
        XCTAssertEqual(outcome(nil, passed: false), .unanswered)
    }

    /// The learner submits from the end of a long section. The score is at the top, so the result opens there.
    @MainActor func testTheResultOpensAtTheTopAfterALongSection() async throws {
        let items = (0..<30).map { #"{"id":"\#($0)","prompt":"Es regnet.","options":["Richtig","Falsch"]}"# }.joined(separator: ",")
        let answers = Array(repeating: #"{"prompt":"Es regnet.","selected":null,"correct":"Richtig","passed":false,"explanation":"It rains."}"#, count: 30).joined(separator: ",")
        func attempt(_ fields: String) throws -> Attempt {
            try JSONDecoder().decode(Attempt.self, from: Data(#"{"id":"a","mode":"hoeren","label":"Hören","step":0,\#(fields)}"#.utf8))
        }
        let open = try attempt(#""block":{"label":"Hören","minutes":0,"ready":true,"audio_once":false,"audio":[],"parts":[{"label":"Hören 2","items":[\#(items)]}]}"#)
        let done = try attempt(#""result":{"sections":[{"label":"Hören 2","score":0,"total":30,"answers":[\#(answers)]}]}"#)
        let container = try ModelContainer(for: SavedAttempt.self, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        let store = Store(context: container.mainContext, address: "http://stub.localhost", testing: true)
        store.attempt = open
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: RootView().environment(store).modelContainer(container))
        window.makeKeyAndVisible()
        defer { window.isHidden = true }

        try await Task.sleep(for: .seconds(1))
        let home = try XCTUnwrap(window.rootViewController)
        let section = try XCTUnwrap(scrollView(in: XCTUnwrap(home.presentedViewController).view))
        section.contentOffset.y = section.contentSize.height - section.bounds.height
        XCTAssertGreaterThan(section.contentOffset.y, 1_000)
        store.attempt = done
        try await Task.sleep(for: .seconds(1))
        let result = try XCTUnwrap(scrollView(in: XCTUnwrap(home.presentedViewController).view))
        XCTAssertGreaterThan(result.contentSize.height, 2_000)
        XCTAssertEqual(result.contentOffset.y, -result.adjustedContentInset.top, accuracy: 1)
    }

    /// The attempt lies over the tabs. Leaving uncovers them as they were, and its own screen keeps its text until it is gone.
    @MainActor func testAnAttemptSlidesOverTheTabsAndKeepsThem() async throws {
        let container = try ModelContainer(for: SavedAttempt.self, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        let store = Store(context: container.mainContext, address: "http://stub.localhost", testing: true)
        await store.loadHome()
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: RootView().environment(store).modelContainer(container))
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        try await Task.sleep(for: .seconds(1))
        let root = try XCTUnwrap(window.rootViewController)
        let home = try XCTUnwrap(scrollView(in: root.view))

        for mode in ["schreiben", "lesen"] {
            await store.start(mode)
            try await Task.sleep(for: .seconds(1.5))
            XCTAssertNotNil(root.presentedViewController, mode)
            if mode == "schreiben" { store.updateWriting("Hallo") } else { store.submission.answers["1"] = 0; store.persist() }
            await store.leave()
            XCTAssertNil(store.attempt)
            try await Task.sleep(for: .seconds(1.5))
            XCTAssertNil(root.presentedViewController, mode)
            XCTAssertNil(store.shown, mode)
            // The same view and not a rebuilt one, so it also keeps its scroll position.
            XCTAssertTrue(scrollView(in: root.view) === home, mode)
        }
    }

    /// An answer the server refuses would block the whole round, because it cannot be changed after Check.
    func testATypedAnswerFitsTheServerLimit() {
        XCTAssertEqual(TypedAnswer.fitting("dem"), "dem")
        XCTAssertEqual(TypedAnswer.fitting(String(repeating: "a", count: 600)).utf16.count, 500)
        XCTAssertEqual(TypedAnswer.fitting(String(repeating: "👍", count: 400)), String(repeating: "👍", count: 250))
    }

    /// New questions wait until the learner has said where to start. A level the server refused leaves the question open.
    @MainActor func testTheFirstPracticeWaitsForALevel() async throws {
        let container = try ModelContainer(for: SavedAttempt.self, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        let store = Store(context: container.mainContext, address: "http://stub.localhost", testing: true)
        await store.loadHome()
        await store.start("drill", skill: "verb_order")
        XCTAssertEqual(store.waiting?.skill, "verb_order")
        XCTAssertNil(store.attempt)
        store.waiting = nil
        let refused = await store.choose(level: "C2")
        XCTAssertFalse(refused)
        XCTAssertNotNil(store.error)
        XCTAssertEqual(store.levels, [:])
        let taken = await store.choose(level: "A2")
        XCTAssertTrue(taken)
        XCTAssertEqual(store.levels, ["verb_order": "A2"])
        await store.start("drill", skill: "verb_order")
        XCTAssertNil(store.waiting)
        XCTAssertNotNil(store.attempt)
    }

    @MainActor private func scrollView(in view: UIView) -> UIScrollView? {
        if let found = view as? UIScrollView { return found }
        return view.subviews.lazy.compactMap { self.scrollView(in: $0) }.first
    }
}
