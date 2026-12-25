import XCTest

final class HomeTests: XCTestCase {
    @MainActor private func launch() -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "-aiConsent", "NO", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        XCTAssertTrue(app.buttons["Start Modelltest"].waitForExistence(timeout: 10))
        return app
    }

    @MainActor private func capture(_ app: XCUIApplication, _ name: String) {
        let screenshot = XCTAttachment(screenshot: app.screenshot())
        screenshot.name = name
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }

    @MainActor func testListeningStartsOnlyAfterSoundCheckAndPlaysOnce() {
        let app = launch()
        capture(app, "home")
        app.buttons["Start Modelltest"].tap()
        let begin = app.buttons["Start"]
        XCTAssertTrue(app.buttons["Check the sound"].waitForExistence(timeout: 10))
        XCTAssertFalse(begin.isEnabled)
        let repeated = app.staticTexts["repeated-content-note"]
        XCTAssertTrue(repeated.exists)
        XCTAssertTrue(repeated.label.contains("Hören 1"))
        app.buttons["Check the sound"].tap()
        app.buttons["I hear it well"].tap()
        XCTAssertTrue(begin.isEnabled)
        capture(app, "sound-check")
        begin.tap()
        let play = app.buttons["Play recording"]
        XCTAssertTrue(play.waitForExistence(timeout: 5))
        XCTAssertTrue(repeated.exists)
        play.tap()
        XCTAssertTrue(app.staticTexts["Recording finished"].waitForExistence(timeout: 10))
        XCTAssertFalse(play.exists)
        app.buttons["Falsch"].tap()

        app.buttons["Leave"].tap()
        app.buttons["Leave the section"].tap()
        XCTAssertTrue(app.buttons["Start Modelltest"].waitForExistence(timeout: 5))
        app.buttons["Start Modelltest"].tap()
        XCTAssertTrue(app.buttons["Falsch"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Falsch"].isSelected)
        XCTAssertTrue(app.staticTexts["Recording finished"].exists)
    }

    @MainActor func testPastLetterOpensWithReviewAndCanBeDeleted() {
        let app = launch()
        app.buttons["History (1)"].tap()
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Has feedback'")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Word order: the mistake came back"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Practise: Word order"].exists)
        XCTAssertTrue(app.buttons["Write a new letter"].exists)
        capture(app, "review")

        app.buttons["Delete this attempt"].firstMatch.tap()
        app.buttons["Delete"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Start Modelltest"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["History (1)"].exists)
        app.buttons["Privacy and data"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["Privacy policy"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.buttons["Delete all history"].exists)
    }
}
