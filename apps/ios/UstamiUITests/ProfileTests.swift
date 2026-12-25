import XCTest

final class ProfileTests: XCTestCase {
    /// A learner starts with a profile, sees what was fixed and signs out again.
    @MainActor func testCodeOpensTheProfileWithItsHistoryAndSigningOutLeavesNothing() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "--welcome", "-aiConsent", "NO", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        XCTAssertTrue(app.buttons["Continue without a profile"].waitForExistence(timeout: 10))
        capture(app, "welcome")
        app.buttons["Continue with email"].tap()
        let email = app.textFields["Email"]
        XCTAssertTrue(email.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Send code"].isEnabled)
        email.tap()
        email.typeText("learner@example.org")
        capture(app, "sign-in-email")
        app.buttons["Send code"].tap()

        let code = app.textFields["Code from the email"]
        XCTAssertTrue(code.waitForExistence(timeout: 5))
        code.typeText("111111")
        XCTAssertTrue(app.staticTexts["This code is wrong. Check the email and try again."].waitForExistence(timeout: 5))
        capture(app, "sign-in-code")
        code.tap()
        code.typeText("482913")

        // The sheet closes on its own, and the history of the profile is there.
        let progress = app.tabBars.buttons["Progress"]
        XCTAssertTrue(progress.waitForExistence(timeout: 5))
        XCTAssertTrue(code.waitForNonExistence(timeout: 5))
        progress.tap()
        XCTAssertTrue(app.staticTexts["12 points more than last time"].waitForExistence(timeout: 5))
        capture(app, "progress")
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'you use it correctly'")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Used correctly"].waitForExistence(timeout: 5))
        capture(app, "skill")
        app.buttons["Close"].tap()

        app.swipeUp()
        capture(app, "timeline")
        app.tabBars.buttons["Settings"].tap()
        let address = app.staticTexts["Email, learner@example.org"]
        XCTAssertTrue(address.waitForExistence(timeout: 5))
        capture(app, "settings-profile")
        app.buttons["Sign out"].tap()
        XCTAssertTrue(app.staticTexts["Sign out?"].waitForExistence(timeout: 3))
        // The row under the dialog has the same name, but it cannot be tapped.
        try XCTUnwrap(app.buttons.matching(identifier: "Sign out").allElementsBoundByIndex.first { $0.isHittable }).tap()
        XCTAssertTrue(app.buttons["Continue without a profile"].waitForExistence(timeout: 5))
        app.buttons["Continue without a profile"].tap()
        XCTAssertTrue(app.buttons["Start Modelltest"].waitForExistence(timeout: 5))
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS 'Sign in or create a profile'")).firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(address.exists)
    }

    @MainActor private func capture(_ app: XCUIApplication, _ name: String) {
        let screenshot = XCTAttachment(screenshot: app.screenshot())
        screenshot.name = name
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }
}
