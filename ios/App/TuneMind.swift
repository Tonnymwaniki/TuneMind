import SwiftUI
import UniformTypeIdentifiers

let amber = Color(red: 1, green: 0.69, blue: 0.37)
let ink = Color(white: 0.051)
let plum = Color(red: 0.105, green: 0.043, blue: 0.18)

@main
struct TuneMindApp: App {
    @StateObject private var store = Store()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Group {
                if !store.ready {
                    Button("Retry opening TuneMind") { store.start() }
                } else if !store.welcomed {
                    Welcome()
                } else {
                    MainTabs().id(store.owner)
                }
            }
            .environmentObject(store)
            .preferredColorScheme(.dark)
            .tint(amber)
            .disabled(store.busy)
            .overlay {
                if store.busy { ProgressView("Working…").padding().background(.regularMaterial, in: RoundedRectangle(cornerRadius: 18)) }
                if phase != .active { ink.ignoresSafeArea() }
            }
            .onChange(of: phase) { _, state in
                if state == .background { store.speak(nil); store.recents = [] }
            }
            .onAppear { store.start() }
            .alert("TuneMind", isPresented: Binding(get: { store.notice != nil }, set: { if !$0 { store.notice = nil } })) {
                Button("OK") { store.notice = nil }
            } message: { Text(store.notice ?? "") }
        }
    }
}

struct Welcome: View {
    @EnvironmentObject var store: Store
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                Image("Badge").resizable().frame(width: 92, height: 92).clipShape(RoundedRectangle(cornerRadius: 22)).accessibilityHidden(true)
                Text("TuneMind").font(.largeTitle.bold())
                Text("Get to know your listening habits.").font(.title.bold())
                Label("Log a song or import your own history.", systemImage: "music.note.list")
                Label("Connect an existing account in Settings to read synced observations.", systemImage: "icloud")
                Text("iOS can’t watch everything you play in other apps. Your device journal stays here, separate from account history.")
                    .foregroundStyle(.secondary)
                Button("Start my journal") { store.welcomed = true }
                    .buttonStyle(.borderedProminent).controlSize(.large)
            }.padding(28)
        }.background(LinearGradient(colors: [plum, ink], startPoint: .topLeading, endPoint: .bottom).ignoresSafeArea())
    }
}

struct MainTabs: View {
    @SceneStorage("tab") private var selection = 0
    var body: some View {
        TabView(selection: $selection) {
            NavigationStack { Studio() }.tabItem { Label("Studio", systemImage: "waveform") }.tag(0)
            NavigationStack { History() }.tabItem { Label("History", systemImage: "clock") }.tag(1)
            NavigationStack { Vault() }.tabItem { Label("Vault", systemImage: "moon.stars") }.tag(2)
            NavigationStack { Research() }.tabItem { Label("Ask", systemImage: "sparkles") }.tag(3)
            NavigationStack { Preferences() }.tabItem { Label("Settings", systemImage: "gearshape") }.tag(4)
        }
    }
}

extension View {
    func canvas(_ title: String) -> some View {
        navigationTitle(title).scrollContentBackground(.hidden)
            .background(LinearGradient(colors: [plum, ink, ink], startPoint: .top, endPoint: .bottom).ignoresSafeArea())
    }
}

struct SongRow: View {
    let song: Entry
    var body: some View {
        NavigationLink { SongCard(song: song) } label: {
            HStack {
                Image(systemName: "waveform").foregroundStyle(amber).padding(8).background(amber.opacity(0.12), in: Circle()).accessibilityHidden(true)
                VStack(alignment: .leading) {
                    Text(song.title).font(.headline)
                    Text(song.artist.isEmpty ? "Unknown artist" : song.artist).foregroundStyle(.secondary)
                }
            }.accessibilityElement(children: .combine)
        }
    }
}

struct Studio: View {
    @EnvironmentObject var store: Store
    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    Label("LISTENING STUDIO", systemImage: "waveform.path.ecg").font(.caption.bold()).tracking(1.4)
                    Text("\(store.summary.count) \(store.unit)").font(.largeTitle.bold())
                    Text("\(store.summary.ranked.count) songs · \(store.summary.days) active days")
                    if store.owner != nil {
                        Text("Partial history. Metadata updates can repeat or miss songs. These aren’t play counts.").font(.footnote)
                    }
                }.padding(.vertical, 14)
            }.listRowBackground(LinearGradient(colors: [Color(red: 0.40, green: 0.16, blue: 0.08), plum], startPoint: .topLeading, endPoint: .bottomTrailing))
            Section {
                if store.owner == nil {
                    NavigationLink("Log a song") { LogSong() }
                } else {
                    Button("Refresh observations") { store.run { try await store.sync() } }
                }
                NavigationLink("Statistics & Musical DNA") { Insights() }
                NavigationLink("My Wraps") { Wraps() }
                NavigationLink("Apple Music & sources") { Sources() }
            }
            Section("For You · revisit") {
                let picks = store.summary.picks(rests: store.library.rests, now: Date())
                if picks.isEmpty { Text("Add a song or let a resting song return.").foregroundStyle(.secondary) }
                ForEach(picks) { SongRow(song: $0.latest) }
            }
            Text("Songs you haven’t logged recently come first. Resting songs stay out.").font(.footnote).foregroundStyle(.secondary)
        }.canvas("TuneMind")
    }
}

struct LogSong: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) var dismiss
    @State private var title = ""
    @State private var artist = ""
    @State private var date = Date()
    var body: some View {
        Form {
            TextField("Song title", text: $title)
            TextField("Artist (optional)", text: $artist)
            DatePicker("Listened", selection: $date, in: ...Date())
            Button("Save entry") {
                store.run {
                    let item = try Entry(id: UUID().uuidString, title: title, artist: artist, date: date, source: "Manual")
                    try await store.edit { try $0.merge([item]) }
                    dismiss()
                }
            }.disabled(title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }.canvas("Log a song")
    }
}

struct History: View {
    @EnvironmentObject var store: Store
    @State private var search = ""
    @State private var importing = false
    var results: [Entry] {
        let rows = store.library.entries
        return search.isEmpty ? rows : rows.filter { ($0.title + " " + $0.artist).localizedCaseInsensitiveContains(search) }
    }
    var body: some View {
        List {
            if store.owner == nil {
                NavigationLink("Log a song") { LogSong() }
                Button("Import JSON") { importing = true }
                Text("Choose an array of records with id (UUID), title, optional artist and date (ISO 8601 with seconds and time zone). Up to 5 MB and 20,000 records. Swipe left to delete an entry.").font(.footnote)
            } else {
                Text("Playing metadata changes only. \(store.library.omitted) records excluded. Spotify sources excluded.")
                if store.library.capped { Text("Limited to the newest 5,000 source records.") }
                if let last = store.library.synced { Text("Updated \(last.formatted())") }
            }
            let rows = results
            if rows.isEmpty { ContentUnavailableView("No matching history", systemImage: "music.note") }
            ForEach(rows) { item in
                VStack(alignment: .leading) {
                    SongRow(song: item)
                    Text(item.date.formatted() + " · " + item.source).font(.caption).foregroundStyle(.secondary)
                }.swipeActions {
                    if store.owner == nil {
                        Button("Delete", role: .destructive) {
                            store.run { try await store.edit { state in
                                state.entries.removeAll { $0.id == item.id }
                                if !state.entries.contains(where: { $0.key == item.key }) { state.rests[item.key] = nil }
                            } }
                        }
                    }
                }
            }
        }.canvas("History").searchable(text: $search)
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
            if case .success(let url) = result {
                store.run {
                    let access = url.startAccessingSecurityScopedResource()
                    defer { if access { url.stopAccessingSecurityScopedResource() } }
                    let file = try FileHandle(forReadingFrom: url)
                    defer { try? file.close() }
                    let source = FileSource(data: try file.read(upToCount: 5_000_001) ?? Data())
                    let batch = try await source.fetch()
                    try await store.edit { try $0.merge(batch.entries) }
                }
            } else { store.notice = "Could not open that file." }
        }
    }
}
