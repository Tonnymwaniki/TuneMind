import SwiftUI

struct SongCard: View {
    @EnvironmentObject var store: Store
    let song: Entry
    @State private var link: URL?
    @State private var confirm = false
    var body: some View {
        List {
            Section("Song Card") {
                Text(song.title).font(.title.bold()).foregroundStyle(amber)
                Text(song.artist.isEmpty ? "Unknown artist" : song.artist)
                Text(song.source)
                let rows = store.library.entries.filter { $0.key == song.key }
                Text("\(rows.count) \(store.unit)")
                if let first = rows.last { LabeledContent("Earliest saved", value: first.date.formatted()) }
                if let last = rows.first { LabeledContent("Latest saved", value: last.date.formatted()) }
            }
            Section("Dopamine Vault") {
                if let end = store.library.rests[song.key] {
                    RestMeter(end: end)
                    Button("Remove from Vault") { store.run { try await store.edit { [key = song.key] in $0.rests[key] = nil } } }
                }
                Button("Rest for 7 days") { store.run { try await store.edit { [key = song.key] in $0.rests[key] = Date().addingTimeInterval(604800) } } }
                Text("Pauses this song in For You on this device. Other music apps are unaffected.").font(.footnote)
            }
            Section("Share") {
                ShareLink(item: [song.title, song.artist].filter { !$0.isEmpty }.joined(separator: " — "))
                if let link { ShareLink(item: link) { Text("Share universal link") } }
                else {
                    Button("Create universal link") { confirm = true }.disabled(store.api == nil || song.artist.isEmpty)
                    Text("Requires an artist and a configured link service.").font(.footnote)
                }
            }
        }.canvas("Song Card")
        .confirmationDialog("Publish this title and artist to a public TuneMind page? Provider lookups may be used.", isPresented: $confirm, titleVisibility: .visible) {
            Button("Create public page") { store.run { link = try await store.share(song) } }
        }
    }
}

struct RestMeter: View {
    let end: Date
    var body: some View {
        TimelineView(.periodic(from: .now, by: 60)) { context in
            ProgressView(value: Library.progress(until: end, now: context.date)) {
                Text(context.date >= end ? "Fresh" : "Resting until " + end.formatted())
            }
        }
    }
}

struct Vault: View {
    @EnvironmentObject var store: Store
    var body: some View {
        List {
            Text("Give a favorite a break. Fresh means the seven-day timer has finished.")
            if store.library.rests.isEmpty { Text("Open a Song Card to start a rest.").foregroundStyle(.secondary) }
            ForEach(store.summary.ranked.filter { store.library.rests[$0.id] != nil }) { track in
                if let end = store.library.rests[track.id] {
                    VStack(alignment: .leading, spacing: 12) {
                        SongRow(song: track.latest)
                        RestMeter(end: end)
                    }
                }
            }
        }.canvas("Dopamine Vault")
    }
}

struct Insights: View {
    @EnvironmentObject var store: Store
    var body: some View {
        let stats = store.summary
        List {
            Section("Musical DNA · saved history") {
                LabeledContent("Known artists", value: String(stats.artists.count))
                LabeledContent("Active days", value: String(stats.days))
                LabeledContent("Distinct songs", value: String(stats.ranked.count))
                if stats.count > 0 {
                    let repeatShare = Double(stats.count - stats.ranked.count) / Double(stats.count)
                    ProgressView(value: repeatShare) { Text("Returning songs · " + repeatShare.formatted(.percent)) }
                    Text("Share of \(store.unit) after the first for each title and artist. Different versions may group together.").font(.footnote)
                }
            }
            Section("Top songs by " + store.unit) {
                ForEach(store.summary.ranked.prefix(25)) { track in
                    HStack { SongRow(song: track.latest); Text(String(track.count)).monospacedDigit() }
                }
            }
        }.canvas("Statistics")
    }
}

enum Period: String, CaseIterable {
    case week = "Week", month = "Month", year = "Year"
    func select(_ rows: [Entry], at now: Date, calendar: Calendar = .current) -> [Entry] {
        let unit: Calendar.Component = self == .week ? .weekOfYear : (self == .month ? .month : .year)
        guard let interval = calendar.dateInterval(of: unit, for: now) else { return [] }
        return rows.filter { $0.date >= interval.start && $0.date <= now && $0.date < interval.end }
    }
}

struct Wraps: View {
    @EnvironmentObject var store: Store
    @State private var period = Period.week
    var body: some View {
        let stats = Summary(period.select(store.library.entries, at: Date()))
        List {
            Picker("Current period", selection: $period) {
                ForEach(Period.allCases, id: \.self) { Text($0.rawValue).tag($0) }
            }.pickerStyle(.segmented)
            if let top = stats.ranked.first {
                let text = "My TuneMind \(period.rawValue) so far · \(stats.count) saved \(store.unit) across \(stats.days) days. Top song: \(top.latest.title) \(top.latest.artist)"
                Text(text).font(.title2.bold()).padding(.vertical)
                ShareLink(item: text) { Label("Share this Wrap", systemImage: "square.and.arrow.up") }
            } else { Text("No saved history for this period yet.") }
        }.canvas("My Wraps")
    }
}
