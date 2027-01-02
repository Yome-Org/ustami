import XCTest

final class ProfileTests: XCTestCase {
    /// A learner starts with a profile, sees what was fixed, signs out and practises as a guest.
    @MainActor func testCodeOpensTheProfileWithItsHistoryAndSigningOutLeavesNothing() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "--welcome", "--guest-history-fails", "-aiConsent", "NO", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        XCTAssertTrue(app.buttons["Continue without a profile"].appears(within: 10))
        capture(app, "welcome")
        app.buttons["Continue with email"].tap()
        let email = app.textFields["Email"]
        XCTAssertTrue(email.appears(within: 5))
        XCTAssertFalse(app.buttons["Send code"].isEnabled)
        email.tap()
        email.typeText("learner@example.org")
        capture(app, "sign-in-email")
        app.buttons["Send code"].tap()

        let code = app.textFields["Code from the email"]
        XCTAssertTrue(code.appears(within: 5))
        code.typeText("111111")
        XCTAssertTrue(app.staticTexts["This code is wrong. Check the email and try again."].appears(within: 5))
        capture(app, "sign-in-code")
        code.tap()
        code.typeText("482913")

        // The sheet closes on its own, and the history of the profile is there.
        let progress = app.tabBars.buttons["Progress"]
        XCTAssertTrue(progress.appears(within: 5))
        XCTAssertTrue(code.disappears(within: 5))
        progress.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS '90%' AND label CONTAINS '112 in the tasks and 27 in the letter'")).firstMatch.appears(within: 5))
        capture(app, "progress")
        // A bar opens the results it is made of.
        let part = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Lesen 1' AND label CONTAINS 'first estimate'")).firstMatch
        for _ in 0..<3 where !part.isHittable { app.swipeUp(velocity: .slow) }
        part.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Modelltest, counts twice'")).firstMatch.appears(within: 5))
        capture(app, "part-results")
        XCTAssertTrue(app.buttons["Close"].closesItsSheet())
        let skill = app.buttons.matching(NSPredicate(format: "label CONTAINS 'you use it correctly'")).firstMatch
        for _ in 0..<4 where !skill.exists || !skill.isHittable { app.swipeUp(velocity: .slow) }
        capture(app, "progress-skills")
        skill.tap()
        XCTAssertTrue(app.staticTexts["Used correctly"].appears(within: 5))
        capture(app, "skill")
        XCTAssertTrue(app.buttons["Close"].closesItsSheet())

        let trend = app.staticTexts["12 points more than last time"]
        for _ in 0..<3 where !trend.exists { app.swipeUp() }
        XCTAssertTrue(trend.exists)
        capture(app, "timeline")
        app.tabBars.buttons["Settings"].tap()
        let address = app.staticTexts["Email, learner@example.org"]
        XCTAssertTrue(address.appears(within: 5))
        capture(app, "settings-profile")
        let others = app.buttons.matching(identifier: "Sign out other devices")
        others.firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Sign out other devices?"].appears(within: 3))
        capture(app, "sign-out-others")
        try XCTUnwrap(others.allElementsBoundByIndex.first { $0.isHittable }).tap()
        let signedOut = app.alerts["Other devices are signed out"]
        XCTAssertTrue(signedOut.appears(within: 5))
        capture(app, "others-signed-out")
        signedOut.buttons.firstMatch.tap()
        XCTAssertTrue(signedOut.disappears(within: 3))
        XCTAssertTrue(address.exists)
        aReportKeepsItsTextUntilItIsSent(app)
        app.buttons["Sign out"].tap()
        XCTAssertTrue(app.staticTexts["Sign out?"].appears(within: 3))
        // The row under the dialog has the same name, but it cannot be tapped.
        try XCTUnwrap(app.buttons.matching(identifier: "Sign out").allElementsBoundByIndex.first { $0.isHittable }).tap()
        XCTAssertTrue(app.buttons["Continue without a profile"].appears(within: 5))
        app.buttons["Continue without a profile"].tap()
        XCTAssertTrue(app.tabBars.buttons["Home"].appears(within: 5))
        XCTAssertTrue(app.tabBars.buttons["Home"].isSelected)
        // The history of the guest does not load at first, and signing in does not depend on it.
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS 'Sign in or create a profile'")).firstMatch.appears(within: 5))
        XCTAssertFalse(address.exists)
        aFailedHistoryIsNotEmptyAndLoadsAgain(app)
        readingKeepsTheTextInSightAndConfirmsAnIncompleteSection(app)
    }

    /// StudyPersistenceTests checks a list that was loaded before the failure.
    @MainActor private func aFailedHistoryIsNotEmptyAndLoadsAgain(_ app: XCUIApplication) {
        app.tabBars.buttons["Progress"].tap()
        let failed = app.staticTexts["The history did not load"]
        XCTAssertTrue(failed.appears(within: 5))
        XCTAssertFalse(app.staticTexts["No attempts yet"].exists)
        capture(app, "progress-failed")
        app.buttons["Try again"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS '1 of 9 parts measured'")).firstMatch.appears(within: 5))
        XCTAssertFalse(failed.exists)
    }

    @MainActor private func aReportKeepsItsTextUntilItIsSent(_ app: XCUIApplication) {
        openTheReport(app)
        // A search by type: among elements of any type it takes seconds on a CI machine.
        let message = app.textFields["report-message"]
        XCTAssertTrue(message.appears(within: 5))
        XCTAssertFalse(app.buttons["Send"].isEnabled)
        XCTAssertEqual(app.textFields["Email for a reply"].value as? String, "learner@example.org")
        message.tap()
        message.typeText("The recording stops.")
        capture(app, "report")
        // The text outlives the form and a failed attempt to send it. StudyPersistenceTests checks that it outlives an exercise.
        XCTAssertTrue(app.buttons["Cancel"].closesItsSheet())
        XCTAssertFalse(message.exists)
        openTheReport(app)
        XCTAssertTrue(message.appears(within: 5))
        XCTAssertEqual(message.value as? String, "The recording stops.")
        app.buttons["Send"].tap()
        XCTAssertTrue(app.staticTexts["report-error"].firstMatch.appears(within: 5))
        XCTAssertEqual(message.value as? String, "The recording stops.")
        capture(app, "report-error")
        app.buttons["Send"].tap()
        XCTAssertTrue(app.staticTexts["Thank you!"].appears(within: 5))
        capture(app, "report-sent")
        XCTAssertTrue(app.buttons["Done"].closesItsSheet())
        XCTAssertFalse(app.staticTexts["Thank you!"].exists)
        app.swipeDown()
    }

    /// The row is near the end of the settings, and a row below the screen does not exist until the list is scrolled.
    @MainActor private func openTheReport(_ app: XCUIApplication) {
        let open = app.buttons["Report a problem"]
        if !open.exists || !open.isHittable { app.swipeUp() }
        XCTAssertTrue(open.appears(within: 5))
        open.tap()
    }

    /// The guest practises on after signing out. One journey instead of two keeps iOS within three scenarios.
    @MainActor private func readingKeepsTheTextInSightAndConfirmsAnIncompleteSection(_ app: XCUIApplication) {
        app.tabBars.buttons["Practice"].tap()
        XCTAssertTrue(app.navigationBars["Practice"].appears(within: 5))
        // Every section is followed by its parts. The mock is an exam, so only Home offers it.
        XCTAssertTrue(app.buttons["Lesen 1"].exists)
        XCTAssertFalse(app.buttons["Modelltest"].exists)
        app.buttons["Lesen"].tap()
        let answer = app.buttons["Welche Überschrift passt zu Text A?"]
        XCTAssertTrue(answer.appears(within: 5), app.debugDescription)
        let text = app.staticTexts.containing(NSPredicate(format: "label CONTAINS 'Die Bibliothek ist'")).firstMatch
        XCTAssertTrue(text.isHittable)
        XCTAssertLessThan(text.frame.minY, answer.frame.minY)
        capture(app, "reading")
        answer.tap()
        let headline = "Die neue Stadtbibliothek bleibt während der Renovierung am Wochenende geöffnet"
        let fullChoice = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", headline)).firstMatch
        XCTAssertTrue(fullChoice.appears(within: 5))
        XCTAssertGreaterThan(fullChoice.frame.height, 60)
        // The choices open in the panel and leave the text above them.
        XCTAssertTrue(text.isHittable)
        capture(app, "reading-options")
        fullChoice.tap()
        XCTAssertTrue(answer.appears(within: 5))
        expandedPanelKeepsTheEndOfTheTextReachable(app)
        app.buttons["Next: Lesen 3"].tap()
        XCTAssertTrue(app.buttons["Ihr Fahrrad hat am Samstag einen platten Reifen."].appears(within: 5))
        let firstAd = app.descendants(matching: .any)["lesen-ad-A"].firstMatch
        let secondAd = app.descendants(matching: .any)["lesen-ad-B"].firstMatch
        XCTAssertTrue(firstAd.isHittable)
        XCTAssertTrue(secondAd.isHittable)
        XCTAssertLessThan(firstAd.frame.minX, secondAd.frame.minX)
        capture(app, "reading-ads")
        let noMatch = app.buttons["Sie suchen einen Spanischkurs für Anfänger."]
        noMatch.tap()
        let choices = app.collectionViews.firstMatch
        XCTAssertTrue(choices.appears(within: 5))
        choices.swipeUp()
        let noAd = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Keine Anzeige")).firstMatch
        XCTAssertTrue(noAd.appears(within: 5))
        XCTAssertTrue(noAd.label.hasPrefix("x"))
        noAd.tap()
        XCTAssertTrue(noMatch.appears(within: 5))
        XCTAssertEqual(noMatch.value as? String, "Keine Anzeige")
        let counter = app.staticTexts.matching(identifier: "Answered: 2 of 4").firstMatch
        XCTAssertTrue(counter.isHittable)
        app.buttons["Check answers"].firstMatch.tap()
        // The dialog repeats the name of the button that opened it.
        let submitAnyway = app.sheets.buttons["Check answers"]
        XCTAssertTrue(submitAnyway.appears(within: 5), app.debugDescription)
        XCTAssertTrue(app.staticTexts["Without an answer: 2. Check anyway?"].exists)
        capture(app, "reading-confirmation")
        app.buttons["Keep answering"].tap()
        XCTAssertTrue(counter.isHittable)
        app.buttons["Check answers"].firstMatch.tap()
        submitAnyway.tap()
        XCTAssertTrue(app.staticTexts["Result"].appears(within: 5))
        resultShowsTheScoreAndTheMissedAnswerAndLeadsOn(app)
    }

    /// The score and the missed question are in sight without opening anything, and one button starts the next exercise.
    @MainActor private func resultShowsTheScoreAndTheMissedAnswerAndLeadsOn(_ app: XCUIApplication) {
        func text(_ parts: String...) -> XCUIElement {
            let predicate = NSCompoundPredicate(andPredicateWithSubpredicates: parts.map { NSPredicate(format: "label CONTAINS %@", $0) })
            return app.staticTexts.matching(predicate).firstMatch
        }
        capture(app, "reading-result")
        XCTAssertTrue(text("Correct answers", "2 of 4", "Not answered: 2").isHittable, app.debugDescription)
        XCTAssertTrue(text("Text B", "Not answered", "Correct answer: Neuer Fahrplan für die Busse").exists)
        XCTAssertTrue(text("platten Reifen", "Not answered", "Correct answer: A").exists)
        XCTAssertFalse(text("Text A").exists)
        // The mistake can be checked against the text, and closing the text returns to it.
        XCTAssertFalse(text("Die Bibliothek ist").exists)
        func readText(_ part: String) -> XCUIElement {
            app.buttons.matching(NSPredicate(format: "label == 'Read text' AND value == %@", part)).firstMatch
        }
        readText("Lesen 1").tap()
        XCTAssertTrue(text("Die Bibliothek ist").appears(within: 5))
        XCTAssertTrue(app.staticTexts["Source: Ustami test fixture"].exists)
        capture(app, "reading-result-text")
        app.navigationBars["Lesen 1"].buttons["Close"].tap()
        XCTAssertTrue(text("Die Bibliothek ist").disappears(within: 5))
        // The ads look as they did in the section.
        readText("Lesen 3").tap()
        XCTAssertTrue(app.descendants(matching: .any)["lesen-ad-A"].firstMatch.appears(within: 5))
        capture(app, "reading-result-ads")
        app.navigationBars["Lesen 3"].buttons["Close"].tap()
        XCTAssertTrue(app.buttons["Delete this attempt"].exists)
        app.buttons["New exercise: Lesen"].tap()
        XCTAssertTrue(app.buttons["Welche Überschrift passt zu Text A?"].appears(within: 5))
    }

    @MainActor private func expandedPanelKeepsTheEndOfTheTextReachable(_ app: XCUIApplication) {
        let panel = app.navigationBars["Lesen 1"]
        let mediumY = panel.frame.minY
        let textTop = app.buttons["Close"].frame.maxY
        let origin = app.coordinate(withNormalizedOffset: .zero)
        func point(x: CGFloat, y: CGFloat) -> XCUICoordinate {
            origin.withOffset(CGVector(dx: x, dy: y))
        }
        let center = app.frame.midX
        point(x: center, y: mediumY - 7).press(forDuration: 0.1, thenDragTo: point(x: center, y: textTop + 10),
                                                withVelocity: .fast, thenHoldForDuration: 0)
        let expandedY = panel.frame.minY
        XCTAssertLessThan(expandedY, mediumY - 100)
        let source = app.staticTexts["Source: Ustami test fixture"]
        XCTAssertTrue(source.exists)
        func sourceIsVisible() -> Bool {
            let frame = source.frame
            return frame.minY > textTop + 10 && frame.maxY < expandedY - 16
        }
        for _ in 0..<8 where !sourceIsVisible() {
            point(x: center / 2, y: expandedY - 32).press(forDuration: 0.05, thenDragTo: point(x: center / 2, y: textTop - 26),
                                                          withVelocity: .slow, thenHoldForDuration: 0)
        }
        capture(app, "reading-expanded")
        XCTAssertTrue(sourceIsVisible(), "The source should scroll above the panel and stay below the navigation bar.")
        // The next part needs the text above a panel of medium height.
        point(x: center, y: expandedY - 7).press(forDuration: 0.1, thenDragTo: point(x: center, y: mediumY - 7),
                                                  withVelocity: .slow, thenHoldForDuration: 0.1)
        XCTAssertEqual(panel.frame.minY, mediumY, accuracy: 20)
    }

    @MainActor private func capture(_ app: XCUIApplication, _ name: String) {
        let screenshot = XCTAttachment(screenshot: app.screenshot())
        screenshot.name = name
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }
}
