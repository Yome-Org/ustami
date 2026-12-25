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
        let soundCheck = app.buttons["Check the sound"]
        XCTAssertGreaterThanOrEqual(soundCheck.frame.height, 44)
        soundCheck.tap()
        app.buttons["I hear it well"].tap()
        XCTAssertTrue(begin.isEnabled)
        capture(app, "sound-check")
        begin.tap()
        let play = app.buttons["Play recording"]
        XCTAssertTrue(play.waitForExistence(timeout: 5))
        let countdown = app.descendants(matching: .any)["exam-countdown"].firstMatch
        XCTAssertTrue(countdown.exists)
        XCTAssertGreaterThan(countdown.frame.width, 55)
        capture(app, "listening-countdown")
        XCTAssertTrue(repeated.exists)
        play.tap()
        XCTAssertTrue(app.staticTexts["Recording finished"].waitForExistence(timeout: 10))
        XCTAssertFalse(play.exists)
        // The licence stays out of the task until it is asked for.
        XCTAssertFalse(app.staticTexts["Audio: Example archive, CC BY 4.0. Original: https://example.org/archive"].exists)
        let source = app.buttons["Source and licence"]
        XCTAssertGreaterThanOrEqual(source.frame.width, 44)
        XCTAssertGreaterThanOrEqual(source.frame.height, 44)
        source.tap()
        XCTAssertTrue(app.staticTexts["Audio: Example archive, CC BY 4.0. Original: https://example.org/archive"].waitForExistence(timeout: 3))
        capture(app, "credit")
        app.tap()
        app.buttons["Falsch"].tap()

        app.buttons["Leave"].tap()
        app.buttons["Leave the section"].tap()
        XCTAssertTrue(app.buttons["Start Modelltest"].waitForExistence(timeout: 5))
        app.buttons["Start Modelltest"].tap()
        XCTAssertTrue(app.buttons["Falsch"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Falsch"].isSelected)
        XCTAssertTrue(app.staticTexts["Recording finished"].exists)
    }

    @MainActor func testReadingShowsFullChoicesAndConfirmsAnIncompleteSection() {
        let app = launch()
        app.tabBars.buttons["Practice"].tap()
        XCTAssertTrue(app.navigationBars["Practice"].waitForExistence(timeout: 5))
        app.buttons["Lesen"].tap()
        let answer = app.buttons["Welche Überschrift passt zu Text A?"]
        XCTAssertTrue(answer.waitForExistence(timeout: 5), app.debugDescription)
        app.buttons["Read text"].tap()
        XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS 'Die Bibliothek ist'")).firstMatch.exists)
        app.buttons["Done"].tap()
        answer.tap()
        let fullChoice = app.buttons.containing(.staticText, identifier: "Die neue Stadtbibliothek bleibt während der Renovierung am Wochenende geöffnet").firstMatch
        XCTAssertTrue(fullChoice.waitForExistence(timeout: 5))
        XCTAssertGreaterThan(fullChoice.frame.height, 60)
        capture(app, "reading-options")
        fullChoice.tap()
        XCTAssertTrue(app.staticTexts["Answered: 1 of 2"].isHittable)
        app.buttons["Submit section"].tap()
        let submitAnyway = app.buttons["Submit anyway"]
        XCTAssertTrue(submitAnyway.waitForExistence(timeout: 5), app.debugDescription)
        capture(app, "reading-confirmation")
        app.buttons["Keep answering"].tap()
        XCTAssertTrue(app.staticTexts["Answered: 1 of 2"].isHittable)
        app.buttons["Submit section"].tap()
        submitAnyway.tap()
        XCTAssertTrue(app.staticTexts["Result"].waitForExistence(timeout: 5))
    }

    @MainActor func testPastLetterOpensWithReviewThenANewLetterIsWritten() {
        let app = launch()
        // A failed action reports on the tab where it was started.
        app.tabBars.buttons["Settings"].tap()
        app.buttons["Delete all history"].tap()
        app.buttons["Delete everything"].tap()
        let errors = app.descendants(matching: .any).matching(identifier: "error")
        XCTAssertTrue(errors.firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(errors.allElementsBoundByIndex.contains { $0.isHittable && $0.label.contains("temporarily unavailable") })
        capture(app, "settings-error")
        app.tabBars.buttons["Practice"].tap()
        XCTAssertTrue(app.navigationBars["Practice"].waitForExistence(timeout: 3))
        XCTAssertFalse(errors.allElementsBoundByIndex.contains { $0.isHittable })

        app.tabBars.buttons["Progress"].tap()
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Has feedback'")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Word order: the mistake came back"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Practise: Word order"].exists)
        XCTAssertTrue(app.buttons["Write a new letter"].exists)
        capture(app, "review")

        app.buttons["Delete this attempt"].firstMatch.tap()
        app.buttons["Delete"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["No attempts yet"].waitForExistence(timeout: 5))
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["Privacy policy"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.buttons["Delete all history"].exists)

        // The iPhone keyboard has no key to hide it, and while it is up it covers the word count.
        app.tabBars.buttons["Home"].tap()
        app.buttons["Schreiben"].tap()
        let letter = app.textViews["Letter text"]
        XCTAssertTrue(letter.waitForExistence(timeout: 5))
        letter.tap()
        letter.typeText("Liebe Nora")
        let done = app.buttons["Done"]
        XCTAssertTrue(done.waitForExistence(timeout: 3))
        // The count under the field is behind the keyboard, so the keyboard toolbar repeats it.
        XCTAssertTrue(app.toolbars.staticTexts["Words: 2"].exists)
        capture(app, "writing-keyboard")
        app.toolbars.buttons["View assignment"].tap()
        XCTAssertTrue(app.navigationBars["Writing assignment"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["Nora schreibt dir."].exists)
        capture(app, "writing-assignment")
        app.navigationBars["Writing assignment"].buttons["Done"].tap()
        XCTAssertTrue(app.toolbars.staticTexts["Words: 2"].waitForExistence(timeout: 3))
        done.tap()
        XCTAssertTrue(done.waitForNonExistence(timeout: 3))
        XCTAssertFalse(app.keyboards.firstMatch.exists)
        XCTAssertTrue(app.staticTexts["Words: 2"].isHittable)
    }
}
