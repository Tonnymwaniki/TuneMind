import SwiftUI
import AVFoundation
import StoreKit

struct Disk {
    var folder = URL.applicationSupportDirectory.appending(path: "Listening")
    func file(_ owner: UUID?) -> URL { folder.appending(path: (owner?.uuidString ?? "device") + ".json") }
    func read(_ owner: UUID?) throws -> Library {
        let url = file(owner)
        guard FileManager.default.fileExists(atPath: url.path) else { return Library() }
        return try JSONDecoder().decode(Library.self, from: Data(contentsOf: url))
    }
    func write(_ library: Library, owner: UUID?) throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var directory = folder
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try directory.setResourceValues(values)
        try JSONEncoder().encode(library).write(to: file(owner), options: [.atomic, .completeFileProtection])
    }
    func erase(_ owner: UUID?) throws {
        let url = file(owner)
        if FileManager.default.fileExists(atPath: url.path) { try FileManager.default.removeItem(at: url) }
    }
}

struct Message: Codable, Identifiable {
    struct Part: Codable { let text: String }
    var id: UUID = UUID()
    let role: String
    let parts: [Part]
    enum CodingKeys: CodingKey { case role, parts }
    init(_ role: String, _ text: String) { self.role = role; parts = [Part(text: text)] }
}

@MainActor
final class Store: ObservableObject {
    @Published private(set) var library = Library()
    @Published private(set) var summary = Summary([])
    @Published private(set) var session: Session?
    @Published private(set) var busy = false
    @Published private(set) var ready = false
    @Published var notice: String?
    @Published var recents: [String] = []
    @Published var conversation: [Message] = []
    @Published var tier: String?
    @Published var welcomed = false
    let api: API?
    private let saveSession: (Session?) throws -> Void
    private let credentials = Credentials()
    private let disk: Disk
    private let speaker = AVSpeechSynthesizer()
    var owner: UUID? { session?.user.id }
    var unit: String { owner == nil ? "entries" : "observations" }
    var musicEnabled: Bool { Bundle.main.object(forInfoDictionaryKey: "MusicEnabled") as? String == "YES" }

    init(api: API? = Configuration.bundled().map { API(config: $0) },
         session: Session? = nil, disk: Disk = Disk(),
         save: @escaping (Session?) throws -> Void = Credentials().save) {
        #if DEBUG && targetEnvironment(simulator)
        if ProcessInfo.processInfo.environment["TM_REVIEW_LIBRARY"] != nil {
            let endpoint = URL(string: "https://example.invalid")!
            self.api = ProcessInfo.processInfo.environment["TM_REVIEW_ACCOUNT"] == nil ? nil :
                API(config: Configuration(api: endpoint, auth: endpoint, key: "ui-test"),
                    send: { _ in throw Problem.unavailable })
            self.disk = Disk(folder: URL.temporaryDirectory.appending(path: UUID().uuidString))
            self.saveSession = { _ in }
            return
        }
        #endif
        self.api = api
        self.disk = disk
        self.session = session
        self.saveSession = save
    }

    func start() {
        guard !ready else { return }
        do {
            #if DEBUG && targetEnvironment(simulator)
            // XCUITest supplies a transient journal. Never inspect the user's cache or Keychain.
            let environment = ProcessInfo.processInfo.environment
            if let fixture = environment["TM_REVIEW_LIBRARY"] {
                display(try JSONDecoder().decode(Library.self, from: Data(fixture.utf8)))
                if let identity = environment["TM_REVIEW_SESSION"] {
                    session = try JSONDecoder().decode(Session.self, from: Data(identity.utf8))
                    welcomed = true
                }
                ready = true
                return
            }
            #endif
            let stored = try credentials.load()
            let snapshot = try disk.read(stored?.user.id)
            session = stored
            display(snapshot)
            welcomed = stored != nil || !snapshot.entries.isEmpty
            ready = true
        } catch { notice = Problem.storage.localizedDescription }
    }

    private func display(_ snapshot: Library) {
        library = snapshot
        summary = Summary(snapshot.entries)
    }

    func run(_ operation: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do { try await operation() }
            catch let issue as Problem { notice = issue.localizedDescription }
            catch is DecodingError { notice = Problem.invalid.localizedDescription }
            catch { notice = "Could not finish. Check access and try again." }
        }
    }

    func edit(_ change: @escaping @Sendable (inout Library) throws -> Void) async throws {
        let next = library
        let current = owner
        let storage = disk
        let result = try await Task.detached(priority: .userInitiated) {
            var snapshot = next
            try change(&snapshot)
            do { try storage.write(snapshot, owner: current) } catch { throw Problem.storage }
            return (snapshot, Summary(snapshot.entries))
        }.value
        library = result.0
        summary = result.1
    }

    func login(email: String, password: String) async throws {
        guard let api else { throw Problem.unavailable }
        let fresh = try await api.grant(["email": email, "password": password])
        let cache = try disk.read(fresh.user.id)
        try saveSession(fresh)
        session = fresh
        recents = []
        display(cache)
        try await sync()
    }

    func clearPrivateViews() {
        speaker.stopSpeaking(at: .immediate)
        conversation = []
        recents = []
        tier = nil
    }

    func signOut() throws {
        clearPrivateViews()
        try disk.erase(owner)
        try saveSession(nil)
        session = nil
        display(Library())
        display(try disk.read(nil))
    }

    func authorized<T>(_ call: (API, Session) async throws -> T) async throws -> T {
        guard let api, let current = session else { throw Problem.unavailable }
        if Double(current.expires_at ?? Int.max) > Date().timeIntervalSince1970 + 60 {
            do { return try await call(api, current) }
            catch Problem.expired { /* refresh once */ }
        }
        let renewed = try await api.grant(["refresh_token": current.refresh_token])
        guard renewed.user.id == current.user.id else { throw Problem.invalid }
        try saveSession(renewed)
        session = renewed
        return try await call(api, renewed)
    }

    func sync() async throws {
        let batch = try await authorized { try await CloudSource(api: $0, session: $1).fetch() }
        try await edit { snapshot in
            snapshot.entries = []
            try snapshot.merge(batch.entries)
            snapshot.omitted = batch.omitted
            snapshot.capped = batch.capped
            snapshot.synced = Date()
            let keys = Set(snapshot.entries.map(\.key))
            snapshot.rests = snapshot.rests.filter { keys.contains($0.key) }
        }
    }

    func plan() async throws {
        struct Response: Decodable {
            struct Plan: Decodable { let tier: String }
            let entitlement: Plan
        }
        let result: Response = try await authorized { try await $0.request("/api/v1/billing/entitlement", token: $1.access_token) }
        tier = result.entitlement.tier
    }

    func deleteAccount() async throws {
        struct Response: Decodable {
            let status: String
            let auth_user_deleted: Bool
            let user_id: UUID
            let warnings: [[String: String]]?
        }
        let response: Response = try await authorized {
            try await $0.request("/api/v1/account", token: $1.access_token, method: "DELETE")
        }
        guard response.user_id == owner, response.status == "deleted", response.auth_user_deleted else { throw Problem.invalid }
        try signOut()
        notice = response.warnings?.isEmpty == false ? "Account deleted with cleanup warnings. Contact support." : "Account deleted."
    }

    func share(_ entry: Entry) async throws -> URL {
        guard let api else { throw Problem.unavailable }
        struct LinkResult: Decodable { let publicUrl: URL }
        let data = try JSONEncoder().encode(["title": entry.title, "artist": entry.artist])
        let result: LinkResult = try await api.request("/api/v1/universal-links", method: "POST", body: data)
        guard result.publicUrl.scheme == "https", result.publicUrl.host != nil,
              result.publicUrl.path.hasPrefix("/s/") else { throw Problem.invalid }
        return result.publicUrl
    }

    func ask(_ question: String) async throws {
        struct Query: Encodable { let message: String; let contents: [Message] }
        struct Answer: Decodable { let text: String }
        let data = try JSONEncoder().encode(Query(message: question, contents: Array(conversation.suffix(12))))
        let answer: Answer = try await authorized {
            try await $0.request("/api/chat", token: $1.access_token, method: "POST", body: data)
        }
        guard !answer.text.isEmpty else { throw Problem.invalid }
        conversation += [Message("user", question), Message("model", answer.text)]
    }

    func speak(_ text: String?) {
        speaker.stopSpeaking(at: .immediate)
        if let text { speaker.speak(AVSpeechUtterance(string: text)) }
    }
}

enum AppleBilling {
    static func current() async -> Set<String> {
        var active = Set<String>()
        for await result in StoreKit.Transaction.currentEntitlements {
            if case .verified(let transaction) = result, transaction.revocationDate == nil,
               transaction.productType == .autoRenewable, !transaction.isUpgraded {
                active.insert(transaction.productID)
            }
        }
        return active
    }

}

#if DEBUG
extension AppleBilling {
    // Xcode StoreKit configuration only. Never initiate a sandbox or live purchase.
    static func testPurchase(_ product: Product) async throws -> Bool {
        guard product.id == "com.tunemind.ios.test.monthly",
              try await AppTransaction.shared.payloadValue.environment == .xcode else { throw Problem.unavailable }
        let result = try await product.purchase()
        switch result {
        case .success(let verification):
            guard case .verified(let transaction) = verification, transaction.environment == .xcode else { throw Problem.invalid }
            await transaction.finish()
            return true
        case .pending, .userCancelled: return false
        default: throw Problem.invalid
        }
    }
}
#endif
