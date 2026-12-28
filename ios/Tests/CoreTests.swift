import XCTest
import MusicKit
@testable import TuneMind

final class CoreTests: XCTestCase {
    let owner = UUID()
    let config = Configuration(api: URL(string: "https://api.invalid")!, auth: URL(string: "https://auth.invalid")!, key: "fixture")
    let now = Date(timeIntervalSince1970: 1700000000)
    var session: Session {
        Session(user: .init(id: owner, email: nil), access_token: "old", refresh_token: "refresh", expires_at: nil)
    }
    func entry(_ id: String, title: String = "Fixture", ago: Double = 0) throws -> Entry {
        try Entry(id: id, title: title, artist: nil, date: now.addingTimeInterval(-ago), source: "Manual")
    }
    func reply(_ req: URLRequest, code: Int = 200, json: Any) throws -> (Data, URLResponse) {
        (try JSONSerialization.data(withJSONObject: json),
         HTTPURLResponse(url: req.url!, statusCode: code, httpVersion: nil, headerFields: nil)!)
    }

    func testReplayConflictAndRanking() throws {
        var library = Library()
        let first = try entry("a", ago: 1)
        try library.merge([first, first, entry("b", title: " fixture "), entry("c", title: "Second")])
        XCTAssertThrowsError(try library.merge([entry("a", title: "Conflict")]))
        XCTAssertEqual(library.entries.count, 3)
        let stats = Summary(library.entries)
        XCTAssertEqual(stats.ranked.first?.count, 2)
        XCTAssertEqual(stats.artists.count, 0)
        XCTAssertEqual(stats.picks(rests: [first.key: now.addingTimeInterval(1)], now: now).map(\.latest.title), ["Second"])
        XCTAssertThrowsError(try entry("x", title: "   "))
        XCTAssertEqual(Summary([]).days, 0)
    }

    func testRestAndWrapBoundaries() throws {
        XCTAssertEqual(Library.progress(until: now.addingTimeInterval(302400), now: now), 0.5)
        XCTAssertEqual(Library.progress(until: now, now: now), 1)
        XCTAssertEqual(Library.progress(until: now.addingTimeInterval(700000), now: now), 0)
        let rows = try [entry("now"), entry("old", ago: 400 * 86400), entry("future", ago: -1)]
        for period in Period.allCases { XCTAssertEqual(period.select(rows, at: now).map(\.id), ["now"]) }
    }

    func testOfflineIsolationAndErase() throws {
        let disk = Disk(folder: URL.temporaryDirectory.appending(path: UUID().uuidString))
        defer { try? FileManager.default.removeItem(at: disk.folder) }
        try disk.write(Library(entries: [entry("offline")]), owner: owner)
        XCTAssertEqual(try disk.read(owner).entries.first?.id, "offline")
        XCTAssertTrue(try disk.read(nil).entries.isEmpty)
        XCTAssertTrue(try disk.read(UUID()).entries.isEmpty)
        try disk.erase(owner)
        XCTAssertTrue(try disk.read(owner).entries.isEmpty)
    }

    func testFileImportAndIncompleteData() async throws {
        let input = #"[{"id":"11111111-1111-4111-8111-111111111111","title":"Fixture","date":"2023-05-01T00:00:00Z"}]"#
        let batch = try await FileSource(data: Data(input.utf8)).fetch()
        XCTAssertEqual(batch.entries.first?.artist, "")
        do { _ = try await FileSource(data: Data("[{}]".utf8)).fetch(); XCTFail() }
        catch is DecodingError {}
    }

    func testLargeJournal() throws {
        var library = Library()
        try library.merge((0..<20000).map { try entry(String($0), title: String($0 % 100), ago: Double($0)) })
        XCTAssertEqual(Summary(library.entries).ranked.count, 100)
    }

    func testUnavailableProviders() async throws {
        do { _ = try await AppleSource(authorize: { .denied }).fetch(); XCTFail() }
        catch Problem.denied {}
        do { _ = try await SpotifySource().fetch(); XCTFail() }
        catch Problem.unavailable {}
    }

    func testCloudPaginationFiltersAndBearer() async throws {
        var offsets: [String] = []
        let api = API(config: config) { request in
            XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer old")
            offsets.append(request.url!.query!)
            let page = offsets.count
            let row = ["event_id": String(page), "event_type": "METADATA_CHANGED", "user_id": self.owner.uuidString,
                       "media_source": "test.player", "occurred_at": "2023-05-01T01:02:03.123Z",
                       "payload_json": page == 1 ? #"{"track":{"title":"Fixture"},"playback":{"isPlaying":true}}"# : "{}"]
            return try self.reply(request, json: ["total": 2, "events": [row], "next_offset": page, "has_more": page == 1])
        }
        let batch = try await CloudSource(api: api, session: session).fetch()
        XCTAssertEqual(offsets, ["limit=200&offset=0", "limit=200&offset=1"])
        XCTAssertEqual(batch.entries.map(\.title), ["Fixture"])
        XCTAssertEqual(batch.omitted, 1)
    }

    func testForeignOwnerRejected() async throws {
        let api = API(config: config) { request in
            let row = ["event_id":"1", "user_id":UUID().uuidString, "media_source":"test", "event_type":"x", "payload_json":"{}", "occurred_at":"x"]
            return try self.reply(request, json: ["total":1, "next_offset":1, "events":[row], "has_more":false])
        }
        do { _ = try await CloudSource(api: api, session: session).fetch(); XCTFail() }
        catch Problem.invalid {}
    }

    @MainActor
    func testUnauthorizedRefreshAndRotation() async throws {
        var saved: Session?
        let api = API(config: config) { req in
            if req.url?.host == "auth.invalid" {
                XCTAssertEqual(req.httpMethod, "POST")
                XCTAssertEqual(req.url?.query, "grant_type=refresh_token")
                XCTAssertEqual(req.value(forHTTPHeaderField: "apikey"), "fixture")
                return try self.reply(req, json: ["user":["id": self.owner.uuidString], "access_token":"new", "refresh_token":"rotated"])
            }
            if req.value(forHTTPHeaderField: "Authorization") == "Bearer old" {
                return try self.reply(req, code: 401, json: [:])
            }
            return try self.reply(req, json: ["entitlement":["tier":"FREE"]])
        }
        let store = Store(api: api, session: session, save: { saved = $0 })
        try await store.plan()
        XCTAssertEqual(store.tier, "FREE")
        XCTAssertEqual(saved?.refresh_token, "rotated")
    }

    @MainActor
    func testLoginInterruptedSyncAndLogout() async throws {
        let disk = Disk(folder: URL.temporaryDirectory.appending(path: UUID().uuidString))
        defer { try? FileManager.default.removeItem(at: disk.folder) }
        try disk.write(Library(entries: [entry("guest")]), owner: nil)
        try disk.write(Library(entries: [entry("saved")]), owner: owner)
        var saved: Session?
        let api = API(config: config) { req in
            if req.url?.host == "auth.invalid" {
                XCTAssertEqual(req.url?.query, "grant_type=password")
                XCTAssertNil(req.value(forHTTPHeaderField: "Authorization"))
                return try self.reply(req, json: ["user":["id":self.owner.uuidString], "access_token":"access", "refresh_token":"refresh"])
            }
            if req.url?.query == "limit=200&offset=0" {
                let row = ["event_id":"partial", "user_id":self.owner.uuidString, "media_source":"player",
                           "event_type":"METADATA_CHANGED", "payload_json":"{}", "occurred_at":"invalid"]
                return try self.reply(req, json: ["total":2, "next_offset":1, "has_more":true, "events":[row]])
            }
            return try self.reply(req, code: 429, json: [:])
        }
        let store = Store(api: api, disk: disk, save: { saved = $0 })
        do { try await store.login(email: "test@example.invalid", password: "fixture"); XCTFail() }
        catch Problem.limited {}
        XCTAssertEqual(saved?.user.id, owner)
        XCTAssertEqual(store.library.entries.first?.id, "saved")
        XCTAssertEqual(try disk.read(owner).entries.first?.id, "saved")
        try store.signOut()
        XCTAssertNil(saved)
        XCTAssertTrue(try disk.read(owner).entries.isEmpty)
        XCTAssertEqual(store.library.entries.first?.id, "guest")
    }

    @MainActor
    func testExplicitChatAndLinkBodies() async throws {
        let api = API(config: config) { req in
            XCTAssertEqual(req.httpMethod, "POST")
            let body = try XCTUnwrap(try JSONSerialization.jsonObject(with: XCTUnwrap(req.httpBody)) as? [String: Any])
            if req.url?.path == "/api/chat" {
                XCTAssertEqual(body["message"] as? String, "test clue")
                XCTAssertEqual(req.value(forHTTPHeaderField: "Authorization"), "Bearer old")
                return try self.reply(req, json: ["text":"test answer"])
            }
            XCTAssertEqual(req.url?.path, "/api/v1/universal-links")
            XCTAssertNil(req.value(forHTTPHeaderField: "Authorization"))
            XCTAssertEqual(Set(body.keys), Set(["title","artist"]))
            return try self.reply(req, code: 201, json: ["publicUrl":"https://example.invalid/s/test"])
        }
        let store = Store(api: api, session: session, save: { _ in })
        try await store.ask("test clue")
        XCTAssertEqual(store.conversation.last?.parts.first?.text, "test answer")
        let song = try Entry(id: "1", title: "Fixture", artist: "Artist", date: now, source: "Manual")
        let url = try await store.share(song)
        XCTAssertEqual(url.path, "/s/test")
    }

    func testGetRetryButNoPostReplay() async throws {
        var calls = 0
        let api = API(config: config) { req in
            calls += 1
            if calls != 2 { throw URLError(.timedOut) }
            return try self.reply(req, json: ["ok": true])
        }
        let data: [String: Bool] = try await api.request("/test")
        XCTAssertEqual(data["ok"], true)
        do { let _: [String: Bool] = try await api.request("/test", method: "POST"); XCTFail() }
        catch Problem.offline {}
        XCTAssertEqual(calls, 3)
    }
}
