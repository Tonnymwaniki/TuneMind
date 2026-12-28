import SwiftUI
import StoreKit

struct Sources: View {
    @EnvironmentObject var store: Store
    var body: some View {
        List {
            Section("On this device") {
                Text("Log songs and import JSON in History while signed out. Account history stays separate.")
            }
            Section("Apple Music") {
                Text("Request up to ten recent tracks. No play times or durations are inferred. Results stay in memory and do not affect stats.")
                if store.musicEnabled {
                    Button("Request recent tracks") {
                        store.run {
                            store.recents = []
                            store.recents = try await AppleSource().fetch().recents
                            if store.recents.isEmpty { store.notice = "No recent tracks returned." }
                        }
                    }
                    ForEach(Array(store.recents.enumerated()), id: \.offset) { pair in Text(pair.element) }
                } else {
                    Text("MusicKit is not enabled for this build.").foregroundStyle(.secondary)
                }
            }
            Section("Spotify") {
                Text("Business access is under review. No Spotify connection or background monitoring is active.")
            }
        }.canvas("Listening sources").onDisappear { store.recents = [] }
    }
}

struct Preferences: View {
    @EnvironmentObject var store: Store
    @State private var email = ""
    @State private var password = ""
    @State private var erase = false
    @State private var delete = false
    var body: some View {
        Form {
            Section("TuneMind account") {
                if let session = store.session {
                    Text(session.user.email ?? "Signed in")
                    Button("Refresh observations") { store.run { try await store.sync() } }
                    Button("Sign out & erase account cache") { store.run { try store.signOut() } }
                    Text("Sign-out removes this device’s credentials and cached observations. It also clears local account rest timers.").font(.footnote)
                } else if store.api != nil {
                    Text("Use your existing email account. Signing in downloads a separate snapshot of music observations.")
                    TextField("Email", text: $email).keyboardType(.emailAddress).textContentType(.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("Password", text: $password).textContentType(.password)
                    Button("Sign in") {
                        let secret = password
                        password = ""
                        store.run { try await store.login(email: email.trimmingCharacters(in: .whitespacesAndNewlines), password: secret) }
                    }.disabled(email.isEmpty || password.isEmpty)
                } else { Text("Cloud services are not configured. The journal works offline.") }
            }
            NavigationLink("Listening sources") { Sources() }
            NavigationLink("Subscription") { Subscription() }
            Section("Privacy") {
                Text("Manual entries and rest timers stay on this device. No notification, microphone or background playback access. Public links and AI requests require an explicit action.")
                Button(store.owner == nil ? "Erase device journal" : "Erase offline snapshot", role: .destructive) { erase = true }
                if store.owner != nil {
                    Button("Delete TuneMind account", role: .destructive) { delete = true }
                }
            }
        }.canvas("Settings")
        .confirmationDialog("Erase this local history and its rest timers? Cloud data will be unchanged.", isPresented: $erase, titleVisibility: .visible) {
            Button("Erase local data", role: .destructive) {
                store.run {
                    try await store.edit { $0 = Library() }
                    store.clearPrivateViews()
                }
            }
        }
        .confirmationDialog("Permanently delete this account and its cloud data across all devices? This cannot be undone. Subscriptions must be canceled separately.", isPresented: $delete, titleVisibility: .visible) {
            Button("Permanently delete account", role: .destructive) { store.run { try await store.deleteAccount() } }
        }
    }
}

struct Subscription: View {
    @EnvironmentObject var store: Store
    @State private var manage = false
    @State private var active: Int?
    var body: some View {
        List {
            if store.owner != nil {
                Button("Check TuneMind plan") { store.run { try await store.plan() } }
                if let tier = store.tier { LabeledContent("Server plan", value: tier) }
            }
            Text("New Apple purchases are disabled. Restoring Apple transactions does not grant TuneMind server access.")
            if let active { Text("Verified Apple subscriptions: \(active)") }
            Button("Restore Apple purchases") {
                store.run {
                    try await AppStore.sync()
                    active = await AppleBilling.current().count
                }
            }
            Button("Manage Apple subscriptions") { manage = true }
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-StoreKitTest") {
                Button("Test monthly subscription in Xcode") {
                    store.run {
                        guard let product = try await Product.products(for: ["com.tunemind.ios.test.monthly"]).first
                        else { throw Problem.unavailable }
                        store.notice = try await AppleBilling.testPurchase(product) ? "Test purchase verified." : "Pending or canceled."
                    }
                }
            }
            #endif
        }.canvas("Subscription")
        .manageSubscriptionsSheet(isPresented: $manage)
        .task { active = await AppleBilling.current().count }
    }
}

struct Research: View {
    @EnvironmentObject var store: Store
    @State private var prompt = ""
    var body: some View {
        List {
            Section("Find a song") {
                Text("Describe a sound, a memory or a lyric clue. Use keyboard dictation if available. Live voice calls are unavailable.")
                if store.owner == nil { Text("Sign in with an eligible TuneMind plan to use AI research.").foregroundStyle(amber) }
                else {
                    Text("Sending shares your question and recent turns with TuneMind and its AI service. Requests may use plan credits. Answers can be inaccurate.").font(.footnote)
                    TextField("What do you remember?", text: $prompt, axis: .vertical).lineLimit(2...6)
                    Button("Send question") {
                        let question = prompt
                        store.run { try await store.ask(question); prompt = "" }
                    }.disabled(prompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || prompt.utf16.count > 1000)
                }
            }
            if !store.conversation.isEmpty {
                Button("Stop reading") { store.speak(nil) }
                Button("Clear local conversation") { store.speak(nil); store.conversation = [] }
                ForEach(store.conversation.reversed()) { message in
                    let text = message.parts.first?.text ?? ""
                    VStack(alignment: .leading, spacing: 8) {
                        Text(message.role == "user" ? "You" : "TuneMind").font(.caption.bold()).foregroundStyle(amber)
                        Text(text).textSelection(.enabled)
                        if message.role == "model" {
                            Button("Read aloud") { store.speak(text) }
                        }
                    }
                }
            }
        }.canvas("Ask TuneMind").onDisappear { store.speak(nil) }
    }
}
