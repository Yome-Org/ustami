import UIKit
import XCTest

final class DesignVisualTests: XCTestCase {
    /// One launch shows both galleries. A difference in the first one does not hide the second.
    @MainActor func testComponentsMatchTheirReferences() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "--component-gallery", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        try compare(app, with: "study-components")
        XCTAssertFalse(app.buttons["Submit section"].isEnabled)
        app.buttons["Next gallery"].tap()
        try compare(app, with: "progress-components")
    }

    @MainActor private func compare(_ app: XCUIApplication, with reference: String) throws {
        let gallery = app.descendants(matching: .any).matching(identifier: reference).firstMatch
        XCTAssertTrue(gallery.appears(within: 10), reference)

        let screenshot = gallery.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = "\(reference)-actual"
        attachment.lifetime = .keepAlways
        add(attachment)
        let path = try XCTUnwrap(Bundle(for: Self.self).url(forResource: reference, withExtension: "png"))
        let expected = try XCTUnwrap(UIImage(contentsOfFile: path.path)?.cgImage)
        let actual = try XCTUnwrap(screenshot.image.cgImage)
        XCTAssertEqual(expected.width, actual.width, reference)
        XCTAssertEqual(expected.height, actual.height, reference)
        let left = try pixels(expected)
        let right = try pixels(actual)
        guard left.count == right.count else { XCTFail("\(reference): dimensions changed"); return }
        let different = stride(from: 0, to: left.count, by: 4).count { index in
            (0..<3).contains { channel in abs(Int(left[index+channel]) - Int(right[index+channel])) > 16 }
        }
        XCTAssertLessThanOrEqual(Double(different) / Double(actual.width * actual.height), 0.02, reference)
    }

    @MainActor func testHomeAndPracticeAdaptToAccessibilityText() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "--ui-test-large-text", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        XCTAssertTrue(app.buttons["Start Modelltest"].appears(within: 10))
        let sections = app.scrollViews.firstMatch
        let grammar = app.buttons["Sprachbausteine"]
        let tabBar = app.tabBars.firstMatch
        for _ in 0..<4 {
            if grammar.isHittable && grammar.frame.maxY < tabBar.frame.minY { break }
            sections.swipeUp()
        }
        XCTAssertTrue(grammar.isHittable)
        XCTAssertGreaterThan(grammar.frame.width, app.frame.width * 0.8)
        capture(app, "home-accessibility-text")
        app.tabBars.buttons["Practice"].tap()
        XCTAssertTrue(app.navigationBars["Practice"].appears(within: 5))
        capture(app, "practice-accessibility-text")
        // The sections come after the skills.
        func reveal(_ section: XCUIElement) {
            for _ in 0..<4 {
                if section.exists && section.isHittable && section.frame.maxY < tabBar.frame.minY { break }
                app.swipeUp()
            }
            XCTAssertTrue(section.isHittable)
        }
        let practice = app.buttons["Sprachbausteine"]
        reveal(practice)
        XCTAssertGreaterThan(practice.frame.height, 44)

        // The bar above the keyboard keeps every control on one line.
        reveal(app.buttons["Schreiben"])
        app.buttons["Schreiben"].tap()
        let letter = app.textViews["Letter text"]
        XCTAssertTrue(letter.appears(within: 5))
        for _ in 0..<6 where !letter.isHittable { app.scrollViews.firstMatch.swipeUp() }
        letter.tap()
        letter.typeText("Liebe Nora")
        let bar = app.otherElements["letter-bar"]
        XCTAssertTrue(bar.appears(within: 3))
        capture(app, "writing-accessibility-text")
        for control in [bar.staticTexts["Words: 2"], bar.buttons["View assignment"], bar.buttons["Done"]] {
            XCTAssertLessThan(control.frame.height, 50, control.label)
        }
    }

    @MainActor private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func pixels(_ image: CGImage) throws -> [UInt8] {
        let row = image.width * 4
        var buffer = [UInt8](repeating: 0, count: row * image.height)
        try buffer.withUnsafeMutableBytes { bytes in
            let context = try XCTUnwrap(CGContext(data: bytes.baseAddress, width: image.width, height: image.height,
                bitsPerComponent: 8, bytesPerRow: row, space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
            context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        }
        return buffer
    }
}
