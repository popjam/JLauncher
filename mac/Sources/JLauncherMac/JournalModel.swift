import AppKit
import Combine
import LockdownCore

/// The phone's journal (see the phone's JournalSync): its notes streamed while the Journal window is
/// open and kept for opening offline, and the notes written here, sent to the phone in order and shown
/// over its copy until the phone has them.
@MainActor
final class JournalModel: ObservableObject {
    static let shared = JournalModel()

    private let defaults = UserDefaults.standard

    /// The phone's notes, by date
    @Published private(set) var phoneNotes: [String: JournalNote] = [:]
    /// Notes written here the phone hasn't taken yet: the latest for each date
    @Published private(set) var edits: [String: JournalEdit]
    /// Whether the phone's notes have been read (now or before)
    @Published private(set) var loaded = false
    @Published private(set) var error: String?

    /// Written here and not yet in the database, oldest first
    private var outbox: [JournalEdit]
    private var streamTask: Task<Void, Never>?
    private var sendTask: Task<Void, Never>?
    private var open = false

    /// The notes as shown: the phone's, with what was written here on top
    var notes: [String: JournalNote] { Journal.shown(phoneNotes, edits: edits) }

    private static var cacheFile: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("JLauncherMac", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("journal.json")
    }

    private init() {
        edits = (defaults.data(forKey: "journalEdits")).flatMap { try? JSONDecoder().decode([String: JournalEdit].self, from: $0) } ?? [:]
        outbox = (defaults.data(forKey: "journalOutbox")).flatMap { try? JSONDecoder().decode([JournalEdit].self, from: $0) } ?? []
        if let data = try? Data(contentsOf: Self.cacheFile), let json = try? JSONSerialization.jsonObject(with: data) {
            phoneNotes = Journal.decode(json)
            loaded = true
        }
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { _ in
            Task { @MainActor in JournalModel.shared.reconnect() }
        }
    }

    // --- While the window is open ---

    func start() {
        open = true
        reconnect()
        send()
    }

    func stop() {
        open = false
        streamTask?.cancel()
        streamTask = nil
    }

    /// Paired again, synced, or just opened: streams again if the window is open, and sends what's waiting
    func restart() {
        reconnect()
        send()
    }

    private func reconnect() {
        streamTask?.cancel()
        streamTask = nil
        let model = Model.shared
        guard open, model.paired else { return }
        let base = model.firebase
        streamTask = Task { [weak self] in
            var delay: UInt64 = 2
            while !Task.isCancelled {
                do {
                    try await base.stream("journal/notes") { value in
                        let box = UnsafeValue(value)
                        Task { @MainActor in
                            guard Model.shared.key == base.key else { return }
                            JournalModel.shared.take(box.value)
                        }
                    }
                    delay = 2
                } catch {
                    if Task.isCancelled { return }
                    await MainActor.run { self?.error = (error as? Firebase.HTTPError)?.description ?? "Offline" }
                }
                try? await Task.sleep(nanoseconds: delay * 1_000_000_000)
                delay = min(delay * 2, 60)
            }
        }
    }

    private func take(_ value: Any?) {
        error = nil
        phoneNotes = Journal.decode(value)
        loaded = true
        // What the phone now has is no longer shown over its copy
        let left = edits.filter { !Journal.settled($0.value, by: phoneNotes[$0.key]) }
        if left.count != edits.count { setEdits(left) }
        let json = value ?? [String: Any]()
        if let data = try? JSONSerialization.data(withJSONObject: json, options: [.fragmentsAllowed]) {
            try? data.write(to: Self.cacheFile, options: .atomic)
        }
    }

    // --- Writing ---

    /// Saves `text` as the note of `date` ("2026-12-03"), written over `base` (the note as it was when
    /// the writing started); empty removes it
    func save(_ date: String, _ text: String, base: String) {
        guard Journal.clean(text) != Journal.clean(base) else { return }
        var queue = outbox
        // Saved again before the last save was sent: one edit, over what the first was written over
        var over = base
        if queue.count > 1, let last = queue.last, last.date == date {
            over = last.base
            queue.removeLast()
        }
        let edit = JournalEdit(date: date, text: text, base: over, at: Date().ms)
        var all = edits
        all[date] = edit
        setEdits(all)
        setOutbox(queue + [edit])
        send()
    }

    /// Bumped by `clear`, so a send loop from before stops
    private var sendRound = 0

    /// Sends what was written here, in order, retrying until each is in
    private func send() {
        guard sendTask == nil, !outbox.isEmpty, Model.shared.paired else { return }
        let base = Model.shared.firebase
        let round = sendRound
        sendTask = Task { [weak self] in
            var delay: UInt64 = 2
            while !Task.isCancelled, let next = await MainActor.run(body: { self?.outbox.first }) {
                do {
                    try await base.post("mac/journal", next.json)
                    await MainActor.run {
                        guard let self, self.sendRound == round else { return }
                        self.setOutbox(self.outbox.filter { $0.id != next.id })
                        self.error = nil
                    }
                    delay = 2
                } catch {
                    await MainActor.run { self?.error = (error as? Firebase.HTTPError)?.description ?? "Offline" }
                    try? await Task.sleep(nanoseconds: delay * 1_000_000_000)
                    delay = min(delay * 2, 60)
                }
            }
            await MainActor.run {
                guard let self, self.sendRound == round else { return }
                self.sendTask = nil
            }
        }
    }

    /// Unpaired: nothing of the journal is kept
    func clear() {
        streamTask?.cancel()
        streamTask = nil
        sendRound += 1
        sendTask?.cancel()
        sendTask = nil
        phoneNotes = [:]
        loaded = false
        setEdits([:])
        setOutbox([])
        try? FileManager.default.removeItem(at: Self.cacheFile)
    }

    private func setEdits(_ all: [String: JournalEdit]) {
        edits = all
        if let data = try? JSONEncoder().encode(all) { defaults.set(data, forKey: "journalEdits") }
    }

    private func setOutbox(_ list: [JournalEdit]) {
        outbox = list
        if let data = try? JSONEncoder().encode(list) { defaults.set(data, forKey: "journalOutbox") }
    }
}
