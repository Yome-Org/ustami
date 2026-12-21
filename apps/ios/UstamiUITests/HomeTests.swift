import XCTest

final class HomeTests: XCTestCase {
    @MainActor func testStartScreenOffersMockAndPractice() {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-test", "-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU"]
        app.launch()
        XCTAssertTrue(app.buttons["Начать Modelltest"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Тренировка Sprachbausteine"].exists)
        let screenshot = XCTAttachment(screenshot: app.screenshot())
        screenshot.name = "Ustami home"
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }
}
