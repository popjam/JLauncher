import AppKit
import LockdownCore
import SwiftUI

/// The phone's Journal in a window of its own: every note, newest first, with today's at the top and a
/// search; a note opens on a page of its own to read or write at length, saved as it's written.
@MainActor
final class JournalWindow: NSObject, NSWindowDelegate {
    static let shared = JournalWindow()

    private var window: NSWindow?
    private let nav = JournalNav()

    private var watchingQuit = false

    /// Opens the journal, at Sat Dec  5 13:59:11 AUSEDT 2026's note when given (written there if it has none yet)
    func show(date: String? = nil) {
        if let date { nav.open(date) }
        if !watchingQuit {
            watchingQuit = true
            // Quitting with a note open: what was typed is saved first (and sent when it next opens)
            NotificationCenter.default.addObserver(forName: NSApplication.willTerminateNotification, object: nil, queue: .main) { _ in
                MainActor.assumeIsolated { JournalWindow.shared.nav.leaving() }
            }
        }
        if window == nil {
            let w = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 560, height: 720),
                             styleMask: [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView],
                             backing: .buffered, defer: false)
            w.title = "Journal"
            w.titlebarAppearsTransparent = true
            w.titleVisibility = .hidden
            w.appearance = NSAppearance(named: .darkAqua)
            w.backgroundColor = .black
            w.isReleasedWhenClosed = false
            w.minSize = NSSize(width: 340, height: 420)
            w.collectionBehavior = [.fullScreenPrimary]
            w.delegate = self
            w.contentView = NSHostingView(rootView: JournalRoot(nav: nav, journal: JournalModel.shared).environment(\.colorScheme, .dark))
            w.center()
            w.setFrameAutosaveName("Journal")
            window = w
            JournalModel.shared.start()
        }
        NSApp.activate(ignoringOtherApps: true)
        window?.makeKeyAndOrderFront(nil)
    }

    func windowWillClose(_ notification: Notification) {
        nav.leaving()
        nav.date = nil
        JournalModel.shared.stop()
        window = nil
    }
}

/// Which page shows: the list, or one date's note. The note page saves through `onLeave` before it goes.
@MainActor
final class JournalNav: ObservableObject {
    @Published var date: String?
    /// The list's search, kept while a note is open
    var query = ""
    var onLeave: (() -> Void)?

    func open(_ date: String) {
        leaving()
        self.date = date
    }

    func back() {
        leaving()
        date = nil
    }

    func leaving() { onLeave?() }
}

struct JournalRoot: View {
    @ObservedObject var nav: JournalNav
    @ObservedObject var journal: JournalModel

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let date = nav.date {
                JournalEntryView(nav: nav, journal: journal, date: date).id(date)
            } else {
                JournalListView(nav: nav, journal: journal)
            }
        }
        .frame(minWidth: 340, minHeight: 420)
    }
}

// --- Shared bits ---

enum JournalStyle {
    static let ink = Color.white
    static let highlight = Color(red: 0xFF / 255, green: 0xD5 / 255, blue: 0x4F / 255).opacity(0x6E / 255)
    /// The phone's mood colours, happy to sad
    static let moods: [Color] = [
        Color(red: 0x2E / 255, green: 0x7D / 255, blue: 0x32 / 255),
        Color(red: 0x55 / 255, green: 0x8B / 255, blue: 0x2F / 255),
        Color(red: 0xB2 / 255, green: 0x87 / 255, blue: 0x04 / 255),
        Color(red: 0xD8 / 255, green: 0x43 / 255, blue: 0x15 / 255),
        Color(red: 0xC6 / 255, green: 0x28 / 255, blue: 0x28 / 255),
    ]
    /// Notes this long show how many words they are
    static let longWords = 100

    static func face(_ mood: Int) -> some View {
        PixelFace(mood: mood, color: moods[max(0, min(4, mood))])
    }

    static func todayKey() -> String { Journal.key(Date()) }

    private static var formatters: [String: DateFormatter] = [:]

    private static func formatter(_ template: String) -> DateFormatter {
        if let f = formatters[template] { return f }
        let f = DateFormatter()
        f.setLocalizedDateFormatFromTemplate(template)
        formatters[template] = f
        return f
    }

    private static func format(_ key: String, _ thisYear: String, _ otherYear: String) -> String {
        guard let date = Journal.day(key) else { return key }
        let sameYear = Calendar.current.component(.year, from: date) == Calendar.current.component(.year, from: Date())
        return formatter(sameYear ? thisYear : otherYear).string(from: date)
    }

    /// "Thu 3 Dec", with the year when it isn't this one
    static func dateText(_ key: String) -> String { format(key, "EEEdMMM", "EEEdMMMyyyy") }
    /// "Thu 3 December"
    static func titleText(_ key: String) -> String { format(key, "EEEdMMMM", "EEEdMMMyyyy") }

    static func monthText(_ key: String) -> String {
        guard let date = Journal.day(key) else { return "" }
        return formatter("MMMMyyyy").string(from: date)
    }

    static func words(_ count: Int) -> String { count == 1 ? "1 word" : "\(count.formatted()) words" }

    /// [text] with each of [words] marked
    static func marked(_ text: String, _ words: [String]) -> AttributedString {
        let ns = text as NSString
        var out = AttributedString()
        var at = 0
        for range in JournalText.matchRanges(text, words) where range.location >= at {
            if range.location > at { out += AttributedString(ns.substring(with: NSRange(location: at, length: range.location - at))) }
            var hit = AttributedString(ns.substring(with: range))
            hit.backgroundColor = highlight
            out += hit
            at = range.location + range.length
        }
        if at < ns.length { out += AttributedString(ns.substring(from: at)) }
        return out
    }
}

/// The phone's round pill button
struct Pill: View {
    let title: String
    var enabled = true
    let action: () -> Void
    @State private var hover = false
    var body: some View {
        Button(action: action) {
            Text(title).font(.system(size: 13)).foregroundStyle(.white.opacity(enabled ? 1 : 0.4))
                .padding(.horizontal, 14).padding(.vertical, 6)
                .background(Capsule().fill(Color.white.opacity(hover && enabled ? 0.16 : 0.09)))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain).disabled(!enabled)
        .onHover { hover = $0 }
    }
}

// --- The list ---

struct JournalListView: View {
    @ObservedObject var nav: JournalNav
    @ObservedObject var journal: JournalModel
    @State private var search = ""
    @State private var adding = ""
    @State private var limit = Self.page
    @FocusState private var searchFocused: Bool

    static let page = 50

    var body: some View {
        let notes = journal.notes
        let today = JournalStyle.todayKey()
        let words = JournalText.words(search)
        let written = notes.values.sorted { $0.date > $1.date }
        // Today's note is at the top, so it's only listed when searching
        let shown = written.filter { note in
            if words.isEmpty && note.date == today { return false }
            return JournalText.matches(note.text + " " + JournalStyle.dateText(note.date), words)
        }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                Text("Journal").font(Style.title(26)).foregroundStyle(.white).padding(.bottom, 16)
                todayCard(notes[today], today)
                addField(notes[today], today).padding(.top, 10)
                searchField.padding(.top, 20)
                Text(countText(all: written.count, found: shown.count, searching: !words.isEmpty))
                    .font(.system(size: 12)).foregroundStyle(.white.opacity(0.55))
                    .padding(.top, 14).padding(.bottom, 4).padding(.leading, 4)
                if let error = journal.error {
                    Text(error).font(.system(size: 12)).foregroundStyle(Style.red).padding(.leading, 4).padding(.bottom, 4)
                }
                ForEach(Array(shown.prefix(limit).enumerated()), id: \.element.date) { i, note in
                    let month = JournalStyle.monthText(note.date)
                    if i == 0 || JournalStyle.monthText(shown[i - 1].date) != month {
                        Text(month).font(.system(size: 12, weight: .bold)).foregroundStyle(.white.opacity(0.5))
                            .padding(.leading, 4).padding(.top, 22).padding(.bottom, 6)
                    }
                    NoteRow(note: note, words: words) { open(note.date) } remove: { remove(note.date) }
                }
                if shown.count > limit {
                    HStack {
                        Spacer()
                        Pill(title: "Show more") { limit += Self.page }
                        Spacer()
                    }
                    .padding(.top, 16)
                }
            }
            .padding(.horizontal, 24).padding(.top, 36).padding(.bottom, 48)
        }
        .scrollIndicators(.automatic)
        .onAppear { search = nav.query }
        .onChange(of: search) { now in
            nav.query = now
            limit = Self.page
        }
        .background(
            // ⌘F goes to the search
            Button("") { searchFocused = true }.keyboardShortcut("f", modifiers: .command).opacity(0)
        )
    }

    private func open(_ date: String) {
        nav.open(date)
    }

    private func countText(all: Int, found: Int, searching: Bool) -> String {
        if !journal.loaded && all == 0 { return "Loading…" }
        if all == 0 { return "No notes" }
        if searching { return found == 1 ? "1 note found" : "\(found) notes found" }
        return all == 1 ? "1 note" : "\(all) notes"
    }

    private var searchField: some View {
        TextField("", text: $search, prompt: Text("Search notes").foregroundColor(.white.opacity(0.43)))
            .textFieldStyle(.plain).font(.system(size: 15)).foregroundStyle(.white)
            .focused($searchFocused)
            .padding(.horizontal, 16).padding(.vertical, 11)
            .background(RoundedRectangle(cornerRadius: 22).fill(Color.white.opacity(0.086)))
    }

    /// Today: the start of its note (or "Note" to start one), opening it
    private func todayCard(_ note: JournalNote?, _ today: String) -> some View {
        let text = note?.text ?? ""
        let count = JournalText.wordCount(text)
        let parts: [String?] = ["Today · " + JournalStyle.dateText(today), count >= JournalStyle.longWords ? JournalStyle.words(count) : nil]
        let head = parts.compactMap { $0 }.joined(separator: " · ")
        return Button { open(today) } label: {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    Text(head).font(.system(size: 12, weight: .bold)).foregroundStyle(.white.opacity(0.6))
                    Spacer(minLength: 0)
                    if let mood = note?.mood { JournalStyle.face(mood).frame(width: 18, height: 18) }
                }
                Text(text.isEmpty ? "Note" : (note?.summary ?? JournalText.preview(text, max: 400)))
                    .font(.system(size: 15)).foregroundStyle(.white.opacity(text.isEmpty ? 0.45 : 1))
                    .lineSpacing(3).lineLimit(6).multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 12)
            .background(RoundedRectangle(cornerRadius: 10).fill(Color.white.opacity(0.07)))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    /// A line added to the end of today's note (or starting it), sent at Return
    private func addField(_ note: JournalNote?, _ today: String) -> some View {
        TextField("", text: $adding, prompt: Text("Add to today").foregroundColor(.white.opacity(0.43)), axis: .vertical)
            .textFieldStyle(.plain).font(.system(size: 15)).foregroundStyle(.white)
            .lineLimit(1...6)
            .padding(.horizontal, 16).padding(.vertical, 11)
            .background(RoundedRectangle(cornerRadius: 22).strokeBorder(Color.white.opacity(0.25), lineWidth: 1))
            .onSubmit {
                let current = note?.text ?? ""
                if let text = Journal.appended(current, adding) { journal.save(today, text, base: current) }
                adding = ""
            }
    }

    private func remove(_ date: String) {
        let alert = NSAlert()
        alert.messageText = "Delete note?"
        alert.informativeText = "The note for \(JournalStyle.dateText(date)) is deleted on the phone too."
        alert.addButton(withTitle: "Delete")
        alert.addButton(withTitle: "Cancel")
        alert.buttons.first?.hasDestructiveAction = true
        if alert.runModal() == .alertFirstButtonReturn { journal.save(date, "", base: journal.notes[date]?.text ?? "") }
    }
}

struct NoteRow: View {
    let note: JournalNote
    let words: [String]
    let open: () -> Void
    let remove: () -> Void
    @State private var hover = false

    var body: some View {
        let count = JournalText.wordCount(note.text)
        let parts: [String?] = [JournalStyle.dateText(note.date), count >= JournalStyle.longWords ? JournalStyle.words(count) : nil]
        let head = parts.compactMap { $0 }.joined(separator: " · ")
        Button(action: open) {
            HStack(alignment: .top, spacing: 14) {
                Group {
                    if let mood = note.mood { JournalStyle.face(mood) } else { Color.clear }
                }
                .frame(width: 22, height: 22).padding(.top, 2)
                VStack(alignment: .leading, spacing: 3) {
                    Text(head).font(.system(size: 12)).foregroundStyle(.white.opacity(0.6))
                    // The start of it; while searching, the parts around the words searched for
                    Group {
                        if words.isEmpty {
                            Text(note.summary ?? JournalText.preview(note.text, max: 280))
                        } else {
                            Text(JournalStyle.marked(JournalText.snippet(note.text, words), words))
                        }
                    }
                    .font(.system(size: 15)).foregroundStyle(.white).lineSpacing(3)
                    .lineLimit(words.isEmpty ? 4 : 6).multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .padding(.horizontal, 4).padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 8).fill(Color.white.opacity(hover ? 0.06 : 0)))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { hover = $0 }
        .contextMenu {
            Button("Open", action: open)
            Button("Delete…", action: remove)
        }
    }
}

// --- One note ---

struct JournalEntryView: View {
    @ObservedObject var nav: JournalNav
    @ObservedObject var journal: JournalModel
    let date: String

    @State private var text = ""
    /// The note as last saved (or loaded), to tell whether there's anything to save
    @State private var saved = ""
    @State private var saveTask: Task<Void, Never>?
    @FocusState private var focused: Bool

    /// Every day with a note, today, and this one: swiped through like on the phone, earlier first
    private var dates: [String] {
        let today = JournalStyle.todayKey()
        return Array(Set(journal.notes.keys).union([today, date])).filter { $0 <= today || $0 == date }.sorted()
    }

    var body: some View {
        let note = journal.notes[date]
        let all = dates
        let at = all.firstIndex(of: date) ?? 0
        let count = JournalText.wordCount(text)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Button { nav.back() } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "chevron.left")
                        Text("Journal")
                    }
                    .font(.system(size: 14)).foregroundStyle(.white.opacity(0.8)).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .keyboardShortcut(.cancelAction)
                Spacer()
                // The day's page (its stats), as on the phone
                Pill(title: "Day") { DaysWindow.shared.show(date: date) }
                arrow("chevron.left", to: at > 0 ? all[at - 1] : nil).keyboardShortcut("[", modifiers: .command)
                arrow("chevron.right", to: at + 1 < all.count ? all[at + 1] : nil).keyboardShortcut("]", modifiers: .command)
            }
            .padding(.top, 34)
            Text(JournalStyle.titleText(date)).font(Style.title(26)).foregroundStyle(.white).padding(.top, 14)
            HStack(spacing: 10) {
                if let mood = note?.mood { JournalStyle.face(mood).frame(width: 20, height: 20) }
                Text(count == 0 ? "" : JournalStyle.words(count)).font(.system(size: 12)).foregroundStyle(.white.opacity(0.59))
                Spacer()
            }
            .frame(height: 22).padding(.top, 6)
            ZStack(alignment: .topLeading) {
                if text.isEmpty {
                    Text("Note").font(.system(size: 18)).foregroundStyle(.white.opacity(0.43)).padding(.leading, 5).allowsHitTesting(false)
                }
                TextEditor(text: $text)
                    .font(.system(size: 18)).foregroundStyle(.white).lineSpacing(5)
                    .scrollContentBackground(.hidden).background(Color.clear)
                    .focused($focused)
            }
            .padding(.top, 12)
        }
        .padding(.horizontal, 24).padding(.bottom, 16)
        .onAppear {
            text = note?.text ?? ""
            saved = text
            nav.onLeave = { save() }
            focused = true
        }
        .onDisappear {
            save()
        }
        .onChange(of: text) { _ in
            saveTask?.cancel()
            saveTask = Task {
                try? await Task.sleep(nanoseconds: 1_500_000_000)
                if !Task.isCancelled { save() }
            }
        }
        // Changed on the phone, and not here since: shown as it is now
        .onChange(of: note?.text ?? "") { now in
            if text == saved && now != saved {
                saved = now
                text = now
            }
        }
    }

    private func arrow(_ icon: String, to target: String?) -> some View {
        Button {
            if let target { nav.open(target) }
        } label: {
            Image(systemName: icon).font(.system(size: 14)).foregroundStyle(.white.opacity(target == nil ? 0.25 : 0.8))
                .frame(width: 30, height: 26).contentShape(Rectangle())
        }
        .buttonStyle(.plain).disabled(target == nil)
    }

    private func save() {
        saveTask?.cancel()
        guard text.trimmingCharacters(in: .whitespacesAndNewlines) != saved.trimmingCharacters(in: .whitespacesAndNewlines) else { return }
        journal.save(date, text, base: saved)
        saved = text
    }
}
