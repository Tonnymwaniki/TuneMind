import XCTest

final class JourneyTests: XCTestCase {
    @MainActor
    func testJournalRestAndRelaunch() throws {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        let start = app.buttons["Start my journal"]
        if start.waitForExistence(timeout: 5) { start.tap() }
        app.tabBars.buttons["Studio"].tap()
        let log = app.buttons["Log a song"]
        XCTAssertTrue(log.waitForExistence(timeout: 5))
        log.tap()
        let title = app.textFields["Song title"]
        title.tap()
        title.typeText("Fixture Echo")
        app.buttons["Save entry"].tap()
        app.tabBars.buttons["History"].tap()
        let song = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Fixture Echo")).firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 5))
        song.tap()
        app.buttons["Rest for 7 days"].tap()
        app.tabBars.buttons["Vault"].tap()
        XCTAssertTrue(song.waitForExistence(timeout: 5))
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.lifetime = .keepAlways
        add(shot)
        app.terminate()
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Vault"].waitForExistence(timeout: 5))
        app.tabBars.buttons["Vault"].tap()
        XCTAssertTrue(song.waitForExistence(timeout: 5))
        app.tabBars.buttons["Studio"].tap()
        app.buttons["My Wraps"].tap()
        XCTAssertTrue(app.buttons["Share this Wrap"].waitForExistence(timeout: 5))
        try app.performAccessibilityAudit(for: [.contrast, .elementDetection, .hitRegion])
    }
}
