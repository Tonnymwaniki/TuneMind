import XCTest

final class JourneyTests: XCTestCase {
    @MainActor
    func testScreenReview() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL"]
        let songs = [("Copper Sky", "Lumi Vale"), ("Late Matatu", "North Arcade"),
                     ("After Rain", "Elia Bloom"), ("Paper Suns", "Lumi Vale"),
                     ("Signal Hill", "Lake Atlas"), ("Blue Lantern", "Mira West"),
                     ("Dawn Market", "North Arcade"), ("Still Water", "Lake Atlas")]
        let now = Date().timeIntervalSinceReferenceDate
        let rows: [[String: Any]] = [0, 1, 2, 3, 0, 4, 5, 0, 1, 6, 7, 2, 0, 4, 1, 3, 6, 0].enumerated().map { n, index in
            let song = songs[index]
            return ["id": "review-\(n)", "title": song.0, "artist": song.1, "source": "Manual",
                    "date": now - 5 - Double(n * 21300)]
        }
        func encode(_ object: Any) throws -> String {
            String(decoding: try JSONSerialization.data(withJSONObject: object), as: UTF8.self)
        }
        var rests = [String: Double]()
        for (index, days) in [(1, 2), (2, -1), (3, 5)] {
            let song = songs[index]
            rests[song.0.lowercased() + "\u{1f}" + song.1.lowercased()] = now + Double(days * 86400)
        }
        app.launchEnvironment["TM_REVIEW_LIBRARY"] = try encode([
            "entries": rows, "rests": rests, "omitted": 0, "capped": false
        ])
        func capture(_ name: String, _ marker: XCUIElement) {
            XCTAssertTrue(marker.waitForExistence(timeout: 12), name)
            // Allow the native navigation/scroll transition to settle before capturing pixels.
            Thread.sleep(forTimeInterval: 0.7)
            let png = XCUIScreen.main.screenshot().pngRepresentation
            // Keep a plain PNG copy in the test runner's own sandbox for non-Xcode reviewers.
            let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            let folder = documents.appendingPathComponent("TuneMindReview", isDirectory: true)
            try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try? png.write(to: folder.appending(path: name + ".png"), options: .atomic)
            let attachment = XCTAttachment(data: png, uniformTypeIdentifier: "public.png")
            attachment.name = "review-" + name + ".png"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        func tap(_ element: XCUIElement) {
            XCTAssertTrue(element.waitForExistence(timeout: 10))
            if !element.isHittable { app.swipeUp() }
            element.tap()
        }
        func back() { tap(app.navigationBars.buttons.firstMatch) }
        func tab(_ name: String) { tap(app.tabBars.buttons[name]) }
        func screen(_ id: String, _ title: String) { capture(id, app.navigationBars[title]) }
        app.launch()
        let start = app.buttons["Start my journal"]
        capture("01-welcome", start)
        tap(start)
        tab("Studio")
        screen("02-studio", "TuneMind")
        tap(app.buttons["Log a song"])
        capture("03-log", app.textFields["Song title"])
        back()
        tap(app.buttons["Statistics & Musical DNA"])
        screen("04-statistics", "Statistics")
        back()
        tap(app.buttons["My Wraps"])
        capture("05-week", app.buttons["Share this Wrap"])
        tap(app.buttons["Month"])
        screen("06-month", "My Wraps")
        tap(app.buttons["Year"])
        screen("07-year", "My Wraps")
        back()
        app.swipeUp()
        screen("08-for-you", "TuneMind")
        tab("History")
        screen("09-history", "History")
        tap(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Copper Sky")).firstMatch)
        screen("10-song", "Song Card")
        app.swipeUp()
        screen("11-sharing", "Song Card")
        tab("Vault")
        screen("12-vault", "Dopamine Vault")
        tab("Ask")
        screen("13-ask", "Ask TuneMind")
        tab("Settings")
        screen("14-settings", "Settings")
        tap(app.buttons["Listening sources"])
        screen("15-sources", "Listening sources")
        back()
        tap(app.buttons["Subscription"])
        screen("16-subscription", "Subscription")
        app.terminate()

        app.launchEnvironment["TM_REVIEW_ACCOUNT"] = "1"
        app.launch()
        tap(start)
        tab("Settings")
        capture("17-login", app.secureTextFields.firstMatch)
        app.terminate()
        app.launchEnvironment["TM_REVIEW_SESSION"] = try encode([
            "user": ["id": UUID().uuidString, "email": "review@example.invalid"],
            "access_token": "ui-test", "refresh_token": "ui-test"
        ])
        app.launch()
        tab("Settings")
        capture("18-account", app.buttons["Refresh observations"])
        app.swipeUp()
        capture("19-privacy", app.buttons["Delete TuneMind account"])
        tab("Ask")
        capture("20-research", app.buttons["Send question"])
        app.terminate()
    }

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
