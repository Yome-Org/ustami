import SwiftUI
import XCTest
@testable import Ustami

final class AppearanceTests: XCTestCase {
    func testSectionTilesKeepTheirLongestWordOnOneLine() {
        func layout(_ width: Double, _ textSize: DynamicTypeSize = .large) -> SectionLayout {
            SectionLayout(names: ["Lesen", "Sprachbausteine", "Hören", "Schreiben"], width: width, textSize: textSize)
        }
        // iPhone SE has 335 points for the grid and iPhone 17 has 362. iPad mini has 704.
        XCTAssertEqual(layout(335).columns, 2)
        XCTAssertLessThan(layout(335).inset, UstamiDesign.spacing)
        XCTAssertEqual(layout(362).columns, 2)
        XCTAssertEqual(layout(362).inset, UstamiDesign.spacing)
        XCTAssertEqual(layout(704).columns, 4)
        XCTAssertEqual(layout(335, .xxxLarge).columns, 1)
        XCTAssertEqual(layout(362, .accessibility5).columns, 1)
    }

    /// The tests run inside the open app, so this is its real window.
    @MainActor func testChosenThemeAppliesAtOnceAndSystemFollowsTheDeviceAgain() async throws {
        let defaults = UserDefaults.standard
        let before = defaults.string(forKey: Appearance.key)
        defer { defaults.set(before, forKey: Appearance.key) }
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let view = try XCTUnwrap(scene.windows.first?.rootViewController?.view)
        let device = scene.screen.traitCollection.userInterfaceStyle
        let opposite: Appearance = device == .dark ? .light : .dark

        for (choice, style) in [(Appearance.light, UIUserInterfaceStyle.light), (.dark, .dark), (opposite, device == .dark ? .light : .dark), (.system, device)] {
            defaults.set(choice.rawValue, forKey: Appearance.key)
            let deadline = Date.now.addingTimeInterval(10)
            while view.traitCollection.userInterfaceStyle != style && .now < deadline { try await Task.sleep(for: .milliseconds(50)) }
            XCTAssertEqual(view.traitCollection.userInterfaceStyle, style, choice.rawValue)
        }
    }
}
