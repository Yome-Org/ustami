import UIKit
import XCTest

final class DesignVisualTests: XCTestCase {
    @MainActor func testStudyActionsAndNotices() throws {
        let app = try compare("--component-gallery", with: "study-components")
        XCTAssertFalse(app.buttons["Submit section"].isEnabled)
    }

    @MainActor func testProfileAndProgress() throws { _ = try compare("--progress-gallery", with: "progress-components") }

    @MainActor private func compare(_ argument: String, with reference: String) throws -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", argument, "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        let gallery = app.descendants(matching: .any).matching(identifier: "component-gallery").firstMatch
        XCTAssertTrue(gallery.waitForExistence(timeout: 5))

        let screenshot = gallery.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = "\(reference)-actual"
        attachment.lifetime = .keepAlways
        add(attachment)
        let path = try XCTUnwrap(Bundle(for: Self.self).url(forResource: reference, withExtension: "png"))
        let expected = try XCTUnwrap(UIImage(contentsOfFile: path.path)?.cgImage)
        let actual = try XCTUnwrap(screenshot.image.cgImage)
        XCTAssertEqual(expected.width, actual.width)
        XCTAssertEqual(expected.height, actual.height)
        let left = try pixels(expected)
        let right = try pixels(actual)
        guard left.count == right.count else { XCTFail("Reference dimensions changed"); return app }
        let different = stride(from: 0, to: left.count, by: 4).count { index in
            (0..<3).contains { channel in abs(Int(left[index+channel]) - Int(right[index+channel])) > 16 }
        }
        XCTAssertLessThanOrEqual(Double(different) / Double(actual.width * actual.height), 0.02)
        return app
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
