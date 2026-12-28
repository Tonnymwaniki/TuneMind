import Foundation
import Security

struct Session: Codable {
    struct User: Codable { let id: UUID; let email: String? }
    let user: User
    let access_token: String
    let refresh_token: String
    let expires_at: Int?
}

struct Credentials {
    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: Bundle.main.bundleIdentifier ?? "TuneMind",
         kSecAttrAccount as String: "supabase-v1"]
    }

    func load() throws -> Session? {
        var request = query
        request[kSecReturnData as String] = true
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = result as? Data else { throw Problem.storage }
        return try JSONDecoder().decode(Session.self, from: data)
    }

    func save(_ session: Session?) throws {
        guard let session else {
            let status = SecItemDelete(query as CFDictionary)
            guard status == errSecSuccess || status == errSecItemNotFound else { throw Problem.storage }
            return
        }
        let fields: [String: Any] = [
            kSecValueData as String: try JSONEncoder().encode(session),
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        ]
        let status = SecItemUpdate(query as CFDictionary, fields as CFDictionary)
        if status == errSecItemNotFound {
            guard SecItemAdd(query.merging(fields) { _, new in new } as CFDictionary, nil) == errSecSuccess
            else { throw Problem.storage }
        } else if status != errSecSuccess { throw Problem.storage }
    }
}

struct Configuration {
    let api: URL
    let auth: URL
    let key: String

    static func bundled() -> Configuration? {
        func value(_ name: String) -> String { Bundle.main.object(forInfoDictionaryKey: name) as? String ?? "" }
        func origin(_ name: String) -> URL? {
            guard let url = URL(string: value(name)), url.scheme == "https", url.host != nil,
                  url.user == nil, url.password == nil, url.query == nil, url.fragment == nil,
                  url.path.isEmpty || url.path == "/" else { return nil }
            return url
        }
        guard let api = origin("TuneMindAPI"), let auth = origin("SupabaseURL"),
              value("PublishableKey").hasPrefix("sb_publishable_") else { return nil }
        return Configuration(api: api, auth: auth, key: value("PublishableKey"))
    }
}

final class NoRedirect: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct API {
    static let transport = URLSession(configuration: .ephemeral, delegate: NoRedirect(), delegateQueue: nil)
    let config: Configuration
    var send: (URLRequest) async throws -> (Data, URLResponse) = { try await API.transport.data(for: $0) }

    func request<T: Decodable>(_ path: String, token: String? = nil, method: String = "GET",
                               body: Data? = nil, auth: Bool = false) async throws -> T {
        let base = auth ? config.auth : config.api
        guard let url = URL(string: path, relativeTo: base)?.absoluteURL, url.host == base.host,
              url.scheme == "https" else { throw Problem.invalid }
        var req = URLRequest(url: url, timeoutInterval: 20)
        req.httpMethod = method
        req.httpBody = body
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if auth { req.setValue(config.key, forHTTPHeaderField: "apikey") }
        if let token { req.setValue("Bearer " + token, forHTTPHeaderField: "Authorization") }
        for attempt in 0...2 {
            do {
                let (data, response) = try await send(req)
                guard let http = response as? HTTPURLResponse else { throw Problem.offline }
                switch http.statusCode {
                case 200..<300: return try JSONDecoder().decode(T.self, from: data)
                case 400 where auth, 401: throw Problem.expired
                case 402, 403: throw Problem.premium
                case 429: throw Problem.limited
                case 502...504: throw URLError(.badServerResponse)
                default: throw Problem.invalid
                }
            } catch let error as URLError {
                guard method == "GET", attempt < 2,
                      [.timedOut, .networkConnectionLost, .badServerResponse].contains(error.code)
                else { throw Problem.offline }
                try await Task.sleep(nanoseconds: UInt64(attempt + 1) * 500_000_000)
            }
        }
        throw Problem.offline
    }

    func grant(_ fields: [String: String]) async throws -> Session {
        let kind = fields["refresh_token"] == nil ? "password" : "refresh_token"
        let session: Session = try await request("/auth/v1/token?grant_type=" + kind, method: "POST",
                                                 body: JSONEncoder().encode(fields), auth: true)
        guard !session.access_token.isEmpty, !session.refresh_token.isEmpty else { throw Problem.invalid }
        return session
    }
}

struct CloudSource: ListeningSource {
    struct Page: Decodable {
        struct Row: Decodable {
            let event_id: String
            let user_id: String
            let event_type: String
            let occurred_at: String
            let media_source: String
            let payload_json: String
        }
        let events: [Row]
        let next_offset: Int
        let has_more: Bool
        let total: Int
    }
    struct Payload: Decodable {
        struct Song: Decodable { let title: String; let artist: String? }
        struct Playback: Decodable { let isPlaying: Bool }
        let track: Song
        let playback: Playback
    }
    let api: API
    let session: Session

    func fetch() async throws -> Batch {
        var offset = 0
        var result = Batch()
        var total: Int?
        let iso = ISO8601DateFormatter()
        let precise = ISO8601DateFormatter()
        precise.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        repeat {
            let page: Page = try await api.request("/api/v1/events?limit=200&offset=\(offset)", token: session.access_token)
            guard page.events.count <= 200, page.next_offset == offset + page.events.count,
                  page.total >= page.next_offset, page.has_more == (page.next_offset < page.total),
                  !page.has_more || page.next_offset > offset, total == nil || page.total == total
            else { throw Problem.invalid }
            total = page.total
            for row in page.events {
                guard UUID(uuidString: row.user_id) == session.user.id else { throw Problem.invalid }
                guard row.event_type == "METADATA_CHANGED", !row.event_id.isEmpty,
                      !row.media_source.lowercased().contains("spotify"),
                      let payload = try? JSONDecoder().decode(Payload.self, from: Data(row.payload_json.utf8)),
                      payload.playback.isPlaying,
                      let date = precise.date(from: row.occurred_at) ?? iso.date(from: row.occurred_at),
                      let entry = try? Entry(id: row.event_id, title: payload.track.title, artist: payload.track.artist,
                                             date: date, source: row.media_source)
                else { result.omitted += 1; continue }
                result.entries.append(entry)
            }
            offset = page.next_offset
            if !page.has_more { return result }
        } while offset < 5000
        result.capped = true
        return result
    }
}
