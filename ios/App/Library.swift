import Foundation
import MusicKit

enum Problem: LocalizedError {
    case invalid, denied, unavailable, expired, premium, limited, offline, storage
    var errorDescription: String? {
        switch self {
        case .invalid: return "Incomplete or invalid data. Check the source and try again."
        case .denied: return "Apple Music access is off. You can change it in Settings."
        case .unavailable: return "This service is not configured for this build."
        case .expired: return "Sign-in failed or expired. Check your email and password and sign in again."
        case .premium: return "This request needs an eligible account and available credits."
        case .limited: return "Request limit reached. Please try later."
        case .offline: return "Service unavailable. Saved history is still available offline."
        case .storage: return "Could not access protected storage. Unlock the device and retry."
        }
    }
}

struct Entry: Codable, Identifiable, Equatable {
    let id: String
    let title: String
    let artist: String
    let date: Date
    let source: String
    var key: String { title.lowercased() + "\u{1f}" + artist.lowercased() }

    init(id: String, title: String, artist: String?, date: Date, source: String) throws {
        let name = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let by = artist?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !name.isEmpty, name.count <= 160, by.count <= 140,
              !id.isEmpty, id.count <= 180, date <= Date(),
              !name.contains("\u{1f}"), !by.contains("\u{1f}") else { throw Problem.invalid }
        self.id = id
        self.title = name
        self.artist = by
        self.date = date
        self.source = source
    }
}

struct Batch {
    var entries: [Entry] = []
    var omitted = 0
    var capped = false
    var recents: [String] = []
}

protocol ListeningSource {
    func fetch() async throws -> Batch
}

struct FileSource: ListeningSource {
    struct Row: Decodable {
        let id: UUID
        let title: String
        let artist: String?
        let date: Date
    }
    let data: Data
    func fetch() async throws -> Batch {
        guard data.count <= 5_000_000 else { throw Problem.invalid }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let rows = try decoder.decode([Row].self, from: data)
        guard !rows.isEmpty, rows.count <= 20000 else { throw Problem.invalid }
        return Batch(entries: try rows.map {
            try Entry(id: $0.id.uuidString, title: $0.title, artist: $0.artist, date: $0.date, source: "Imported")
        })
    }
}

struct AppleSource: ListeningSource {
    var authorize: () async -> MusicAuthorization.Status = { await MusicAuthorization.request() }
    func fetch() async throws -> Batch {
        guard await authorize() == .authorized else { throw Problem.denied }
        let url = URL(string: "https://api.music.apple.com/v1/me/recent/played/tracks?limit=10")!
        let response = try await MusicDataRequest(urlRequest: URLRequest(url: url)).response()
        struct Page: Decodable {
            struct Item: Decodable {
                struct Attributes: Decodable { let name: String; let artistName: String? }
                let attributes: Attributes?
            }
            let data: [Item]
        }
        let page = try JSONDecoder().decode(Page.self, from: response.data)
        return Batch(recents: page.data.compactMap { item in
            guard let a = item.attributes else { return nil }
            return [a.name, a.artistName].compactMap { $0 }.joined(separator: " · ")
        })
    }
}

struct SpotifySource: ListeningSource {
    func fetch() async throws -> Batch { throw Problem.unavailable }
}

struct Track: Identifiable {
    let latest: Entry
    let count: Int
    var id: String { latest.key }
}

struct Summary {
    let ranked: [Track]
    let artists: Set<String>
    let days: Int
    let count: Int
    init(_ rows: [Entry], calendar: Calendar = .current) {
        count = rows.count
        days = Set(rows.map { calendar.startOfDay(for: $0.date) }).count
        artists = Set(rows.map { $0.artist.lowercased() }.filter { !$0.isEmpty })
        ranked = Dictionary(grouping: rows, by: \.key).values.compactMap { group -> Track? in
            guard let newest = group.max(by: { $0.date < $1.date }) else { return nil }
            return Track(latest: newest, count: group.count)
        }.sorted { a, b in
            if a.count != b.count { return a.count > b.count }
            if a.latest.date != b.latest.date { return a.latest.date > b.latest.date }
            return a.id < b.id
        }
    }

    func picks(rests: [String: Date], now: Date) -> [Track] {
        ranked.filter { (rests[$0.id] ?? .distantPast) <= now }
            .sorted { $0.latest.date < $1.latest.date }.prefix(5).map { $0 }
    }
}

struct Library: Codable {
    var entries: [Entry] = []
    var rests: [String: Date] = [:]
    var synced: Date?
    var omitted = 0
    var capped = false

    mutating func merge(_ incoming: [Entry]) throws {
        var known = Dictionary(entries.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        for item in incoming {
            if let prior = known[item.id], prior != item { throw Problem.invalid }
            known[item.id] = item
        }
        entries = known.values.sorted { $0.date == $1.date ? $0.id < $1.id : $0.date > $1.date }
    }

    static func progress(until end: Date, now: Date) -> Double {
        min(1, max(0, 1 - end.timeIntervalSince(now) / 604800))
    }
}
