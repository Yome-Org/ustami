import SwiftUI
import XCTest
@testable import Ustami

final class SprachbausteineTests: XCTestCase {
    func testWordsFillTheTargetAndCanBeReturnedForReplacement() {
        let items = (1...4).map { Item(id: "sprachbausteine-2-\($0)", prompt: "\($0)", options: ["gehen", "bleibt", "kommen", "schreibt"]) }
        let part = Part(label: "Sprachbausteine 2", instruction: nil, passage: nil, audio: nil, credit: nil, items: items)
        var answers = [items[0].id: 0]
        var bank = WordBankSelection()

        XCTAssertEqual(bank.target(in: part, answers: answers)?.id, items[1].id)
        XCTAssertFalse(bank.focus(items[2], answers: &answers))
        XCTAssertEqual(bank.target(in: part, answers: answers)?.id, items[2].id)
        XCTAssertFalse(bank.choose(0, in: part, answers: &answers))
        XCTAssertTrue(bank.choose(2, in: part, answers: &answers))
        XCTAssertEqual(bank.target(in: part, answers: answers)?.id, items[3].id)
        XCTAssertTrue(bank.choose(3, in: part, answers: &answers))
        XCTAssertEqual(bank.target(in: part, answers: answers)?.id, items[1].id)

        XCTAssertTrue(bank.focus(items[0], answers: &answers))
        XCTAssertEqual(answers, [items[2].id: 2, items[3].id: 3])
        XCTAssertEqual(bank.target(in: part, answers: answers)?.id, items[0].id)
        XCTAssertTrue(bank.choose(1, in: part, answers: &answers))
        XCTAssertEqual(bank.target(in: part, answers: answers)?.id, items[1].id)
        XCTAssertTrue(bank.choose(0, in: part, answers: &answers))
        XCTAssertNil(bank.target(in: part, answers: answers))
        XCTAssertFalse(bank.choose(3, in: part, answers: &answers))
    }

    /// A narrower button would break the word in the middle, because buttons have no hyphenation.
    @MainActor func testLongWordsStayOnOneLine() {
        let words = ["zu", "angekommen", "ausgestiegen", "wahrscheinlich", "zurückschicken"]
        for size in [DynamicTypeSize.large, .xxxLarge] {
            let width = WordBank.width(of: words, textSize: size)
            func height(_ word: String) -> CGFloat {
                UIHostingController(rootView: Text(word).padding(.horizontal, 4).dynamicTypeSize(size)).sizeThatFits(in: CGSize(width: width, height: 1_000)).height
            }
            for word in words { XCTAssertEqual(height(word), height("zu"), accuracy: 1, "\(word) at \(size)") }
        }
    }
}
