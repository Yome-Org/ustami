import UIKit
import XCTest

final class DesignVisualTests: XCTestCase {
    @MainActor func testStudyActionsAndNotices() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "--component-gallery"]
        app.launch()
        let gallery = app.descendants(matching: .any).matching(identifier: "component-gallery").firstMatch
        XCTAssertTrue(gallery.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Submit section"].isEnabled)

        let screenshot = gallery.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = "study-components-actual"
        attachment.lifetime = .keepAlways
        add(attachment)
        let path = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "study-components", withExtension: "png"))
        let expected = try XCTUnwrap(UIImage(contentsOfFile: path.path)?.cgImage)
        let actual = try XCTUnwrap(screenshot.image.cgImage)
        XCTAssertEqual(expected.width, actual.width)
        XCTAssertEqual(expected.height, actual.height)
        let left = try pixels(expected)
        let right = try pixels(actual)
        guard left.count == right.count else { return XCTFail("Reference dimensions changed") }
        let different = stride(from: 0, to: left.count, by: 4).count { index in
            (0..<3).contains { channel in abs(Int(left[index+channel]) - Int(right[index+channel])) > 16 }
        }
        XCTAssertLessThanOrEqual(Double(different) / Double(actual.width * actual.height), 0.02)
    }

    @MainActor func testHomeAndPracticeAdaptToAccessibilityText() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "--ui-test-large-text", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        XCTAssertTrue(app.buttons["Start Modelltest"].waitForExistence(timeout: 10))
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
        XCTAssertTrue(app.navigationBars["Practice"].waitForExistence(timeout: 5))
        let practice = app.buttons["Sprachbausteine"]
        XCTAssertTrue(practice.waitForExistence(timeout: 5))
        XCTAssertTrue(practice.isHittable)
        XCTAssertGreaterThan(practice.frame.height, 44)
        capture(app, "practice-accessibility-text")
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
