import XCTest

final class HomeTests: XCTestCase {
    @MainActor private func launch() -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "-aiConsent", "NO", "-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU"]
        app.launch()
        XCTAssertTrue(app.buttons["Начать Modelltest"].waitForExistence(timeout: 10))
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
        app.buttons["Начать Modelltest"].tap()
        let begin = app.buttons["Начать"]
        XCTAssertTrue(app.buttons["Проверить звук"].waitForExistence(timeout: 10))
        XCTAssertFalse(begin.isEnabled)
        let repeated = app.staticTexts["repeated-content-note"]
        XCTAssertTrue(repeated.exists)
        XCTAssertTrue(repeated.label.contains("Hören 1"))
        app.buttons["Проверить звук"].tap()
        app.buttons["Слышу хорошо"].tap()
        XCTAssertTrue(begin.isEnabled)
        capture(app, "sound-check")
        begin.tap()
        let play = app.buttons["Воспроизвести запись"]
        XCTAssertTrue(play.waitForExistence(timeout: 5))
        XCTAssertTrue(repeated.exists)
        play.tap()
        XCTAssertTrue(app.staticTexts["Запись прослушана"].waitForExistence(timeout: 10))
        XCTAssertFalse(play.exists)
        app.buttons["Falsch"].tap()

        app.buttons["Выйти"].tap()
        app.buttons["Выйти из раздела"].tap()
        XCTAssertTrue(app.buttons["Начать Modelltest"].waitForExistence(timeout: 5))
        app.buttons["Начать Modelltest"].tap()
        XCTAssertTrue(app.buttons["Falsch"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Falsch"].isSelected)
        XCTAssertTrue(app.staticTexts["Запись прослушана"].exists)
    }

    @MainActor func testPastLetterOpensWithReviewAndLeadsToTheNextOne() {
        let app = launch()
        app.buttons["История (1)"].tap()
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Есть разбор'")).firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Порядок слов: ошибка повторилась"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Потренировать: Порядок слов"].exists)
        XCTAssertTrue(app.buttons["Написать новое письмо"].exists)
        capture(app, "review")
    }
}
