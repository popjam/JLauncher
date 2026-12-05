import AppKit
import Combine
import LockdownCore

/// The phone's stats (see the phone's StatsSync and LockdownCore's Stats): what each stat is and each
/// day's faces, streamed while the Days window or the daily check is open and kept for opening offline;
/// faces set and checks done here, sent to the phone in order and shown over its copy until it has them.
/// The daily check is asked here only when "Ask for the daily check on this Mac" is on, at the phone's time.
@MainActor
final class StatsModel: ObservableObject {
    static let shared = StatsModel()

    private let defaults = UserDefaults.standard

    @Published private(set) var defs: StatDefs?
    /// The phone's days, by date
    @Published private(set) var phoneDays: [String: StatDay] = [:]
    /// Faces set here the phone hasn't taken yet
    @Published private(set) var edits: [StatEdit]
    /// Checks done here the phone hasn't taken yet
    @Published private(set) var checks: [CheckDone]
    @Published private(set) var error: String?
    /// "Ask for the daily check on this Mac"
    @Published private(set) var askHere: Bool

    /// Written here and not yet in the database, oldest first
    private var outbox: [Outgoing]
    /// The days a check was done here lately (by the phone's date), so it isn't asked again here
    private var checkedHere: [String]
    private var streamTask: Task<Void, Never>?
    private var sendTask: Task<Void, Never>?
    private var watchers = 0
    private var dueTimer: Timer?
    private var snoozedUntil: Date?

    /// What goes to the phone: a face, or a check
    enum Outgoing: Codable, Equatable {
        case face(StatEdit)
        case check(CheckDone)

        var id: String {
            switch self {
            case .face(let e): return e.id
            case .check(let c): return c.id
            }
        }
    }

    /// The days as shown: the phone's, with what was done here on top
    var days: [String: StatDay] { Stats.shown(phoneDays, edits: edits, checks: checks) }

    var linked: Bool { Model.shared.paired }

    private static var cacheFile: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("JLauncherMac", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("stats.json")
    }

    private init() {
        func load<T: Decodable>(_ key: String, _ type: T.Type) -> T? { UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(T.self, from: $0) } }
        edits = load("statEdits", [StatEdit].self) ?? []
        checks = load("statChecks", [CheckDone].self) ?? []
        outbox = load("statOutbox", [Outgoing].self) ?? []
        checkedHere = UserDefaults.standard.stringArray(forKey: "checkedHere") ?? []
        askHere = UserDefaults.standard.bool(forKey: "askCheckHere")
        if let data = try? Data(contentsOf: Self.cacheFile), let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            take(json, save: false)
        }
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { _ in
            Task { @MainActor in
                StatsModel.shared.reconnect()
                StatsModel.shared.scheduleCheck()
            }
        }
    }

    // --- While a window shows them ---

    /// A window that shows the stats opened: they're streamed while any is open
    func start() {
        watchers += 1
        if watchers == 1 { reconnect() }
        send()
    }

    func stop() {
        watchers = max(0, watchers - 1)
        if watchers == 0 { streamTask?.cancel(); streamTask = nil }
    }

    /// Paired again or synced: streams again if a window is open, sends what's waiting, and looks at the check
    func restart() {
        reconnect()
        send()
        scheduleCheck()
    }

    private func reconnect() {
        streamTask?.cancel()
        streamTask = nil
        let model = Model.shared
        guard watchers > 0, model.paired else { return }
        let base = model.firebase
        streamTask = Task { [weak self] in
            var delay: UInt64 = 2
            while !Task.isCancelled {
                do {
                    try await base.stream("stats") { value in
                        let box = UnsafeValue(value)
                        Task { @MainActor in
                            guard Model.shared.key == base.key else { return }
                            StatsModel.shared.take(box.value as? [String: Any] ?? [:])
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

    /// Reads the definitions and the last two days once (for the check, without a window open)
    private func fetch() async {
        let model = Model.shared
        guard model.paired else { return }
        let base = model.firebase
        do {
            let defs = try await base.get("stats/defs")
            var json: [String: Any] = ["defs": defs ?? NSNull()]
            if let d = StatDefs.decode(defs) {
                let cal = Stats.calendar(d.check)
                let today = Stats.key(Date(), cal)
                var days: [String: Any] = [:]
                for date in [Stats.add(today, days: -1), today] {
                    if let v = try await base.get("stats/days/\(date)"), !(v is NSNull) { days[date] = v }
                }
                json["days"] = days
            }
            guard Model.shared.key == base.key else { return }
            take(json, merge: true)
            error = nil
        } catch {
            self.error = (error as? Firebase.HTTPError)?.description ?? "Offline"
        }
    }

    private func take(_ json: [String: Any], save: Bool = true, merge: Bool = false) {
        error = nil
        if let d = StatDefs.decode(json["defs"]) { defs = d }
        let days = Stats.decodeDays(json["days"])
        if merge { for (k, v) in days { phoneDays[k] = v } } else { phoneDays = days }
        // What the phone now has is no longer shown over its copy
        let leftEdits = edits.filter { !Stats.settled($0, by: phoneDays[$0.date]) || outbox.contains(.face($0)) }
        if leftEdits.count != edits.count { setEdits(leftEdits) }
        let leftChecks = checks.filter { !Stats.settled($0, by: phoneDays[$0.date]) || outbox.contains(.check($0)) }
        if leftChecks.count != checks.count { setChecks(leftChecks) }
        if save { saveCache() }
        scheduleCheck()
    }

    private func saveCache() {
        var days: [String: Any] = [:]
        for (k, d) in phoneDays {
            var o: [String: Any] = ["m": d.mood ?? -1, "v": d.values, "c": d.done]
            if d.supAsked { o["sq"] = true }
            if let sc = d.supChanged { o["sc"] = sc }
            days[k] = o
        }
        var json: [String: Any] = ["days": days]
        if let defs {
            json["defs"] = [
                "stats": defs.stats.map { s -> [String: Any] in
                    ["id": s.id, "name": s.name, "color": s.color, "grid": s.grid.joined(separator: "\n"), "faces": s.faces, "labels": s.labels,
                     "daily": s.daily, "invert": s.invert, "medicine": s.medicine, "q": s.question]
                },
                "check": ["on": defs.check.on, "at": defs.check.at, "catchUp": defs.check.catchUp, "catchUpUntil": defs.check.catchUpUntil,
                          "today": defs.check.today, "zone": defs.check.zone, "supNames": defs.check.supNames],
            ]
        }
        if let data = try? JSONSerialization.data(withJSONObject: json) { try? data.write(to: Self.cacheFile, options: .atomic) }
    }

    // --- Writing ---

    /// Sets a stat's face for a day here (nil clears it)
    func set(_ date: String, _ stat: String, _ face: Int?) {
        let edit = StatEdit(date: date, stat: stat, face: face ?? -1, at: Date().ms)
        setEdits(edits.filter { !($0.date == date && $0.stat == stat) } + [edit])
        setOutbox(outbox + [.face(edit)])
        send()
    }

    /// The daily check done here
    func complete(_ check: CheckDone) {
        setChecks(checks.filter { $0.date != check.date } + [check])
        checkedHere = Array((checkedHere + [check.date]).suffix(14))
        defaults.set(checkedHere, forKey: "checkedHere")
        setOutbox(outbox + [.check(check)])
        send()
        scheduleCheck()
    }

    /// Bumped by `clear`, so a send loop from before stops
    private var sendRound = 0

    /// Sends what was done here, in order, retrying until each is in. The phone takes each once by its id.
    private func send() {
        guard sendTask == nil, !outbox.isEmpty, Model.shared.paired else { return }
        let base = Model.shared.firebase
        let round = sendRound
        sendTask = Task { [weak self] in
            var delay: UInt64 = 2
            while !Task.isCancelled, let next = await MainActor.run(body: { self?.outbox.first }) {
                do {
                    switch next {
                    case .face(let e): try await base.post("mac/stats", e.json)
                    case .check(let c): try await base.post("mac/checks", c.json)
                    }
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

    /// Unpaired: nothing of the stats is kept
    func clear() {
        streamTask?.cancel()
        streamTask = nil
        sendRound += 1
        sendTask?.cancel()
        sendTask = nil
        defs = nil
        phoneDays = [:]
        setEdits([])
        setChecks([])
        setOutbox([])
        checkedHere = []
        defaults.removeObject(forKey: "checkedHere")
        dueTimer?.invalidate()
        try? FileManager.default.removeItem(at: Self.cacheFile)
    }

    private func setEdits(_ list: [StatEdit]) {
        edits = list
        if let data = try? JSONEncoder().encode(list) { defaults.set(data, forKey: "statEdits") }
    }

    private func setChecks(_ list: [CheckDone]) {
        checks = list
        if let data = try? JSONEncoder().encode(list) { defaults.set(data, forKey: "statChecks") }
    }

    private func setOutbox(_ list: [Outgoing]) {
        outbox = list
        if let data = try? JSONEncoder().encode(list) { defaults.set(data, forKey: "statOutbox") }
    }

    // --- The daily check ---

    func setAskHere(_ on: Bool) {
        askHere = on
        defaults.set(on, forKey: "askCheckHere")
        if on { Task { await fetch(); scheduleCheck() } } else { dueTimer?.invalidate() }
    }

    /// Whether a day's check is done: on the phone, or here
    func isDone(_ date: String) -> Bool { days[date]?.done == true || checkedHere.contains(date) }

    /// The day the check is due for now, or nil
    func dueDate(now: Date = Date(), snoozed: Bool = true) -> String? {
        guard let defs else { return nil }
        return Stats.checkDue(defs.check, done: { self.isDone($0) }, now: now, snoozedUntil: snoozed ? snoozedUntil : nil)
    }

    /// The day to check when it's opened from the menu: the one due, or today on the phone's calendar
    func checkDate() -> String {
        if let due = dueDate(snoozed: false) { return due }
        let cal = defs.map { Stats.calendar($0.check) } ?? Calendar.current
        return Stats.key(Date(), cal)
    }

    /// The check was closed without finishing: asked again after the phone's snooze
    func snooze() {
        snoozedUntil = Date().addingTimeInterval(Stats.snooze)
        scheduleCheck()
    }

    /// Looks at the check once a minute while asking here is on (no network: the phone's days are
    /// read when it's due, to see whether it's been done there)
    func scheduleCheck() {
        dueTimer?.invalidate()
        guard askHere, Model.shared.paired else { return }
        dueTimer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { _ in
            Task { @MainActor in await StatsModel.shared.lookAtCheck() }
        }
        Task { await lookAtCheck() }
    }

    private var looking = false
    /// When the phone's days were last read for the check
    private var lastFetch = Date.distantPast

    private func lookAtCheck() async {
        guard askHere, !looking, !CheckWindow.shared.showing else { return }
        guard dueDate() != nil || defs == nil else { return }
        looking = true
        defer { looking = false }
        // Done on the phone meanwhile? Read at most every 10 minutes
        if Date().timeIntervalSince(lastFetch) > 600 {
            lastFetch = Date()
            await fetch()
        }
        if let date = dueDate(), let defs { CheckWindow.shared.show(date: date, defs: defs) }
    }
}
