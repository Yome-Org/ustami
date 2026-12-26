import XCTest

final class HomeTests: XCTestCase {
    @MainActor private func launch() -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "-aiConsent", "NO", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        XCTAssertTrue(app.buttons["Start Modelltest"].appears(within: 10))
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
        XCTAssertTrue(app.buttons["Check the sound"].appears(within: 10))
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
        XCTAssertTrue(play.appears(within: 5))
        let countdown = app.descendants(matching: .any)["exam-countdown"].firstMatch
        XCTAssertTrue(countdown.exists)
        XCTAssertGreaterThan(countdown.frame.width, 55)
        capture(app, "listening-countdown")
        XCTAssertTrue(repeated.exists)
        play.tap()
        XCTAssertTrue(app.staticTexts["Recording finished"].appears(within: 10))
        XCTAssertFalse(play.exists)
        // The licence stays out of the task until it is asked for.
        XCTAssertFalse(app.staticTexts["Audio: Example archive, CC BY 4.0. Original: https://example.org/archive"].exists)
        let source = app.buttons["Source and licence"]
        XCTAssertGreaterThanOrEqual(source.frame.width, 44)
        XCTAssertGreaterThanOrEqual(source.frame.height, 44)
        source.tap()
        XCTAssertTrue(app.staticTexts["Audio: Example archive, CC BY 4.0. Original: https://example.org/archive"].appears(within: 3))
        capture(app, "credit")
        app.tap()
        app.buttons["Falsch"].tap()

        app.buttons["Leave"].tap()
        app.buttons["Leave the section"].tap()
        XCTAssertTrue(app.buttons["Start Modelltest"].appears(within: 5))
        app.buttons["Start Modelltest"].tap()
        XCTAssertTrue(app.buttons["Falsch"].appears(within: 5))
        XCTAssertTrue(app.buttons["Falsch"].isSelected)
        XCTAssertTrue(app.staticTexts["Recording finished"].exists)

        // Once the exam is over, the recording can be replayed, and its words open on demand.
        app.buttons["Submit section"].tap()
        app.buttons["Recording and transcript"].tap()
        let replay = app.buttons["Play recording"]
        XCTAssertTrue(replay.appears(within: 5))
        XCTAssertFalse(app.staticTexts["Aufgabe 41"].exists)
        replay.tap()
        XCTAssertTrue(app.buttons["Pause"].appears(within: 3))
        // It goes back to the beginning and can be played again.
        XCTAssertTrue(replay.appears(within: 10))
        // The slider moves the recording and then follows it again, so at the end it is back at the start.
        let slider = app.sliders["Position in the recording"]
        let start = slider.value as? String
        slider.adjust(toNormalizedSliderPosition: 0.6)
        XCTAssertNotEqual(slider.value as? String, start)
        replay.tap()
        XCTAssertTrue(app.buttons["Pause"].appears(within: 3))
        XCTAssertTrue(replay.appears(within: 10))
        XCTAssertEqual(slider.value as? String, start)
        capture(app, "recording")
        app.buttons["Show transcript"].tap()
        XCTAssertTrue(app.staticTexts["Aufgabe 41"].appears(within: 3))
        capture(app, "transcript")
    }

    @MainActor func testPastLetterOpensWithReviewThenANewLetterIsWritten() {
        let app = launch()
        // A failed action reports on the tab where it was started.
        app.tabBars.buttons["Settings"].tap()
        app.buttons["Delete all history"].tap()
        app.buttons["Delete everything"].tap()
        let errors = app.descendants(matching: .any).matching(identifier: "error")
        XCTAssertTrue(errors.firstMatch.appears(within: 5))
        XCTAssertTrue(errors.allElementsBoundByIndex.contains { $0.isHittable && $0.label.contains("temporarily unavailable") })
        capture(app, "settings-error")
        app.tabBars.buttons["Practice"].tap()
        XCTAssertTrue(app.navigationBars["Practice"].appears(within: 3))
        XCTAssertFalse(errors.allElementsBoundByIndex.contains { $0.isHittable })

        app.tabBars.buttons["Progress"].tap()
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Has feedback'")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Word order: the mistake came back"].appears(within: 5))
        XCTAssertTrue(app.buttons["Practise: Word order"].exists)
        XCTAssertTrue(app.buttons["Write a new letter"].exists)
        capture(app, "review")

        app.buttons["Delete this attempt"].firstMatch.tap()
        app.buttons["Delete"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["No attempts yet"].appears(within: 5))
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["Privacy policy"].appears(within: 3))
        XCTAssertFalse(app.buttons["Delete all history"].exists)

        // The iPhone keyboard has no key to hide it, and while it is up it covers the word count.
        app.tabBars.buttons["Home"].tap()
        app.buttons["Schreiben"].tap()
        let letter = app.textViews["Letter text"]
        XCTAssertTrue(letter.appears(within: 5))
        letter.tap()
        letter.typeText("Liebe Nora")
        let done = app.buttons["Done"]
        XCTAssertTrue(done.appears(within: 3))
        // The count under the field is behind the keyboard, so the bar above the keyboard repeats it.
        let bar = app.otherElements["letter-bar"]
        XCTAssertTrue(bar.staticTexts["Words: 2"].exists)
        capture(app, "writing-keyboard")
        // The page follows a letter that outgrows the screen, and the bar does not cover its last line.
        letter.typeText(String(repeating: "\nIch schreibe dir bald.", count: 24))
        assertLastLineIsAbove(done, letter)
        letter.typeText("\n")
        assertLastLineIsAbove(done, letter)
        capture(app, "writing-long-letter")
        bar.buttons["View assignment"].tap()
        XCTAssertTrue(app.navigationBars["Writing assignment"].appears(within: 3))
        XCTAssertTrue(app.staticTexts["Nora schreibt dir."].exists)
        capture(app, "writing-assignment")
        app.navigationBars["Writing assignment"].buttons["Done"].tap()
        XCTAssertTrue(bar.staticTexts["Words: 98"].appears(within: 3))
        XCTAssertTrue(app.keyboards.firstMatch.exists)
        assertLastLineIsAbove(done, letter)
        done.tap()
        XCTAssertTrue(done.disappears(within: 3))
        letter.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.95)).tap()
        XCTAssertTrue(done.appears(within: 3))
        assertLastLineIsAbove(done, letter)
        done.tap()
        XCTAssertTrue(done.disappears(within: 3))
        XCTAssertFalse(app.keyboards.firstMatch.exists)
        XCTAssertTrue(app.staticTexts["Words: 98"].isHittable)
        // The letter is now taller than the space above the keyboard. A tap in its first line keeps that line in sight.
        app.swipeDown(velocity: .fast)
        let firstLine = letter.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 40, dy: 18))
        firstLine.tap()
        // An overloaded simulator can lose its keyboard service, and iOS then takes the focus away. One more tap is enough,
        // and the report shows that it was needed.
        if !done.appears(within: 3) {
            XCTContext.runActivity(named: "The letter lost the focus, tapping its first line again") { _ in
                capture(app, "writing-focus-lost")
                firstLine.tap()
            }
        }
        XCTAssertTrue(done.appears(within: 3))
        RunLoop.current.run(until: .now.addingTimeInterval(1)) // The page would scroll away only after the keyboard appears.
        capture(app, "writing-first-line")
        XCTAssertGreaterThanOrEqual(letter.frame.minY + 8, app.navigationBars.firstMatch.frame.maxY, "The first line is under the navigation bar")
        XCTAssertLessThan(letter.frame.minY + 32, done.frame.minY, "The bar covers the first line")
    }

    /// The field ends 8 points below its last line. The page settles shortly after the keyboard appears.
    @MainActor private func assertLastLineIsAbove(_ done: XCUIElement, _ letter: XCUIElement, line: UInt = #line) {
        let deadline = Date.now.addingTimeInterval(3)
        while letter.frame.maxY - 8 > done.frame.minY && Date.now < deadline { RunLoop.current.run(until: .now.addingTimeInterval(0.1)) }
        XCTAssertLessThanOrEqual(letter.frame.maxY - 8, done.frame.minY, "The bar covers the last line", line: line)
    }
}
