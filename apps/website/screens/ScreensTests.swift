import XCTest

/// Walks through the app against screens/server.mjs and saves a PNG of every screen the website shows.
/// SCREENS_OUT, SCREENS_STRINGS, SCREENS_LANGUAGES, SCREENS_ONLY and SCREENS_PORTRAIT come from the environment, see README.md.
final class ScreensTests: XCTestCase {
    private let environment = ProcessInfo.processInfo.environment
    private var pad: Bool { UIDevice.current.userInterfaceIdiom == .pad }

    @MainActor func testScreens() throws {
        continueAfterFailure = true
        XCUIDevice.shared.orientation = pad && environment["SCREENS_PORTRAIT"] == nil ? .landscapeLeft : .portrait
        let languages = (environment["SCREENS_LANGUAGES"] ?? "en,de,ru,uk").split(separator: ",").map(String.init)
        let only = environment["SCREENS_ONLY"].map { Set($0.split(separator: ",").map(String.init)) }
        for language in languages { try take(language, only: only) }
    }

    @MainActor private func take(_ language: String, only: Set<String>?) throws {
        let scenes: [(String, @MainActor (XCUIApplication) throws -> Void)] = [
            ("home", { _ in }),
            ("home-dark", { _ in }),
            ("lesen", { app in
                self.tile("Lesen", in: app)
                // On iPhone the choices open inside the panel, set like the headlines of a newspaper.
                if !self.pad { app.buttons["Welche Überschrift passt zu Text A?"].firstMatch.tap() }
            }),
            ("sprachbausteine", { app in
                self.tile("Sprachbausteine", in: app)
                for word in ["arbeite", "haben", "aber"] { app.buttons[word].firstMatch.tap() }
            }),
            ("hoeren", { app in
                self.tile("Hören", in: app)
                app.buttons[self.text("Check the sound", language)].firstMatch.tap()
                app.buttons[self.text("I hear it well", language)].firstMatch.tap()
                app.buttons[self.text("Start", language)].firstMatch.tap()
                let play = app.buttons[self.text("Play recording", language)].firstMatch
                XCTAssertTrue(play.waitForExistence(timeout: 10))
                play.tap()
                app.buttons.matching(NSPredicate(format: "label == 'Falsch'")).firstMatch.tap()
                app.buttons.matching(NSPredicate(format: "label == 'Richtig'")).element(boundBy: 1).tap()
                Thread.sleep(forTimeInterval: 3)
            }),
            ("schreiben", { app in
                self.tile("Schreiben", in: app)
                let letter = app.textViews.firstMatch
                XCTAssertTrue(letter.waitForExistence(timeout: 10))
                letter.tap()
                letter.typeText("Liebe Jasmin,\n\nleider soll es am Samstag regnen. Ich habe eine Idee: Wir feiern im Gemeinschaftsraum. Dort haben alle genug Platz.\n\nFür das Essen mache ich einen Kartoffelsalat")
            }),
            ("feedback", { app in self.history("Schreiben", language, in: app) }),
            ("result", { app in self.history("Modelltest", language, in: app) }),
            ("phrases", { app in
                self.tab("Phrases", language, in: app)
                app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Verben mit Präposition'")).firstMatch.tap()
                app.buttons[self.text("Study", language)].firstMatch.tap()
                app.buttons["auf"].firstMatch.tap()
            }),
            ("training", { app in
                self.tab("Practice", language, in: app)
                let mixed = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", self.text("Mixed practice", language))).firstMatch
                for _ in 0..<4 where !(mixed.exists && mixed.isHittable) { app.swipeUp() }
                mixed.tap()
                for (word, last) in [("um", false), ("dir", false), ("die Sonne scheint", true)] {
                    let option = app.buttons[word].firstMatch
                    XCTAssertTrue(option.waitForExistence(timeout: 10))
                    option.tap()
                    app.buttons[self.text("Check", language)].firstMatch.tap()
                    if !last { app.buttons[self.text("Continue", language)].firstMatch.tap() }
                }
            }),
            ("progress", { app in self.tab("Progress", language, in: app) }),
        ]
        for (name, open) in scenes where only?.contains(name) ?? true {
            let app = XCUIApplication()
            app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", ["en": "en_GB", "de": "de_DE", "ru": "ru_RU", "uk": "uk_UA"][language]!,
                                   "-continuesAsGuest", "YES", "-aiConsent", "YES", "-phraseAnswersExplained", "YES", "-appearance", name.hasSuffix("dark") ? "dark" : "light"]
            app.launch()
            XCTAssertTrue(app.staticTexts["Modelltest"].firstMatch.waitForExistence(timeout: 20))
            try open(app)
            Thread.sleep(forTimeInterval: 1.2)
            try save("\(pad ? "ipad" : "iphone")-\(name)-\(language)")
            app.terminate()
        }
    }

    /// The label of a control as the String Catalog of the app translates it.
    private func text(_ key: String, _ language: String) -> String {
        guard language != "en", let path = environment["SCREENS_STRINGS"], let data = FileManager.default.contents(atPath: path),
              let catalog = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return key }
        let entry = (catalog["strings"] as? [String: Any])?[key] as? [String: Any]
        let unit = ((entry?["localizations"] as? [String: Any])?[language] as? [String: Any])?["stringUnit"] as? [String: Any]
        return unit?["value"] as? String ?? key
    }

    @MainActor private func tile(_ name: String, in app: XCUIApplication) {
        let tile = app.buttons[name].firstMatch
        if !tile.isHittable { app.swipeUp() }
        tile.tap()
        Thread.sleep(forTimeInterval: 1.5)
    }

    @MainActor private func tab(_ name: String, _ language: String, in app: XCUIApplication) {
        let label = text(name, language)
        let tab = app.tabBars.buttons[label].firstMatch
        (tab.exists ? tab : app.descendants(matching: .any)[label].firstMatch).tap()
        Thread.sleep(forTimeInterval: 0.8)
    }

    /// Opens the latest finished attempt of this kind.
    @MainActor private func history(_ label: String, _ language: String, in app: XCUIApplication) {
        tab("Progress", language, in: app)
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", label)).firstMatch
        for _ in 0..<4 where !(row.exists && row.isHittable) { app.swipeUp() }
        row.tap()
        Thread.sleep(forTimeInterval: 1.5)
    }

    /// The simulator writes straight to the disk of the computer.
    @MainActor private func save(_ name: String) throws {
        let folder = URL(fileURLWithPath: environment["SCREENS_OUT"] ?? NSTemporaryDirectory())
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try XCUIScreen.main.screenshot().pngRepresentation.write(to: folder.appendingPathComponent("\(name).png"))
    }
}
