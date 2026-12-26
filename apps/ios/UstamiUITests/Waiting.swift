import XCTest

/// `waitForExistence` looks for the first time only after a second. These look at once and then ten times a second,
/// so a longer timeout costs time only when the check fails.
extension XCUIElement {
    @MainActor func appears(within timeout: TimeInterval) -> Bool { settles(exists: true, within: timeout) }
    @MainActor func disappears(within timeout: TimeInterval) -> Bool { settles(exists: false, within: timeout) }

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
