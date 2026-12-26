import XCTest

/// `waitForExistence` looks for the first time only after a second. These look at once and then ten times a second,
/// so a longer timeout costs time only when the check fails.
extension XCUIElement {
    @MainActor func appears(within timeout: TimeInterval) -> Bool { settles(exists: true, within: timeout) }
    @MainActor func disappears(within timeout: TimeInterval) -> Bool { settles(exists: false, within: timeout) }

    /// Taps a button in the bar of a sheet that closes the sheet. In CI on iOS 26.5 such a tap sometimes highlights
    /// the button and does nothing, so a sheet that stays open gets one more tap, which the test log names.
    @MainActor func closesItsSheet() -> Bool {
        tap()
        if disappears(within: 3) { return true }
        XCTContext.runActivity(named: "The sheet stayed open, tap again") { _ in if exists { tap() } }
        return disappears(within: 5)
    }

    @MainActor private func settles(exists expected: Bool, within timeout: TimeInterval) -> Bool {
        becomesTrue(within: timeout) { exists == expected }
    }
}

/// The same wait for any other condition, for example an element that exists but is still covered by a closing dialog.
@MainActor func becomesTrue(within timeout: TimeInterval, _ condition: () -> Bool) -> Bool {
    let deadline = Date.now.addingTimeInterval(timeout)
    repeat {
        if condition() { return true }
        RunLoop.current.run(until: .now.addingTimeInterval(0.1))
    } while Date.now < deadline
    return condition()
}
