import AppKit
import Combine
import LockdownCore

/// Everything the Mac knows: the pairing, the phone's state and the shared block list (both streamed
/// live), its own requests not yet done by the phone, breaks, and the wait unlock.
@MainActor
final class Model: ObservableObject {
    static let shared = Model()

    private let defaults = UserDefaults.standard

    @Published private(set) var url: String
    @Published private(set) var key: String
    @Published private(set) var phone: PhoneState?
    /// When the stream last connected or brought news
    @Published private(set) var lastHeard: Date?
    @Published private(set) var syncError: String?
    /// Requests made here that the phone hasn't done yet, oldest first
    @Published private(set) var pending: [Command]
    /// Settings changed here that the phone didn't take within a day (it ignores older requests), the latest for each setting
    @Published private(set) var notApplied: [Command]
    /// The shared list of what's blocked, this Mac's copy
    @Published private(set) var items: [String: BlockItem]
    /// The phone's apps, to block from here: package to name
    @Published private(set) var phoneApps: [String: String] = [:]
    @Published private(set) var waitRequestedAt: Ms
    /// Ticks every second so times stay current
    @Published private(set) var now = Date()

    private var streamTask: Task<Void, Never>?
    private var itemsTask: Task<Void, Never>?
    private var sendTask: Task<Void, Never>?
    /// The list as last seen in the database
    private var remoteItems: [String: BlockItem] = [:]

    var paired: Bool { !url.isEmpty && !key.isEmpty }
    var firebase: Firebase { Firebase(url: url, key: key) }

    private init() {
        let pairing = Pairing.kept(url: defaults.string(forKey: "url"), key: defaults.string(forKey: "key"), backup: try? Data(contentsOf: Guarding.pairingFile))
        url = pairing?.url ?? ""
        key = pairing?.key ?? ""
        if let pairing {
            defaults.set(pairing.url, forKey: "url"); defaults.set(pairing.key, forKey: "key")
            Guarding.keep(pairing)
        }
        waitRequestedAt = Ms(defaults.integer(forKey: "waitRequestedAt"))
        pending = (defaults.data(forKey: "pendingList")).flatMap { try? JSONDecoder().decode([Command].self, from: $0) } ?? []
        notApplied = (defaults.data(forKey: "notApplied")).flatMap { try? JSONDecoder().decode([Command].self, from: $0) } ?? []
        items = (defaults.data(forKey: "items")).flatMap { try? JSONSerialization.jsonObject(with: $0) }.map(BlockItems.decode) ?? [:]
        // The last state seen, so blocking works straight away and without a connection
        if let data = defaults.data(forKey: "phone"), let json = try? JSONSerialization.jsonObject(with: data) {
            phone = PhoneState(json: json)
        }
        // Mac apps chosen before the list was shared
        if items.isEmpty, let old = defaults.stringArray(forKey: "macApps"), !old.isEmpty {
            let names = Dictionary(InstalledApps.list().map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a })
            for bundle in old { items = BlockItems.set(items, kind: .app, name: names[bundle] ?? bundle, phone: nil, mac: true, now: 1, bundle: bundle) }
            saveItems()
        }
        Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { _ in
            Task { @MainActor in Model.shared.tick() }
        }
        // The heartbeat is sent from tick: every minute during lockdown, so the phone soon notices if this stops
        // After sleep the streams can be left hanging on a dead connection
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { _ in
            Task { @MainActor in Model.shared.syncNow() }
        }
        // Going to sleep or shutting down: said, so the phone doesn't take the silence for the app being stopped
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { _ in
            Task { @MainActor in Model.shared.sayAsleep("sleep") }
        }
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.willPowerOffNotification, object: nil, queue: .main) { _ in
            Task { @MainActor in Model.shared.sayAsleep("off") }
        }
        // Stopped some other way than quitting last time, during lockdown: the phone is told
        var left = defaults.data(forKey: "runNote").flatMap { try? JSONDecoder().decode(RunNote.self, from: $0) }
        // Replaced by an update (it says so before it runs)
        if Date().ms - Ms(defaults.integer(forKey: "updatingAt")) < 30 * 60_000 { left = nil }
        defaults.removeObject(forKey: "updatingAt")
        if let report = RunNote.report(left: left, now: Date().ms), let data = try? JSONSerialization.data(withJSONObject: report) {
            defaults.set(data, forKey: "uncleanReport")
        }
        defaults.removeObject(forKey: "runNote")
        t3Record = defaults.data(forKey: "t3Record").flatMap { try? JSONDecoder().decode(T3Lock.Record.self, from: $0) }
        if paired { connect() }
    }

    // --- The state ---

    var state: PhoneState { Lockdown.effective(phone: phone, pending: pending, now: now.ms) }
    var status: Status { paired ? Lockdown.status(state, now: now.ms) : .off }
    var onBreak: Bool { paired && Lockdown.onBreak(state, now: now.ms) }
    var leaveRule: LeaveRule { paired ? LeaveRule.decide(state, phoneOn: phone?.phoneOn == true, now: now.ms) : .free }
    var held: Bool { leaveRule != .free }
    var blocking: Bool { status.on && !onBreak }
    /// The list as it applies: each item blocked on the devices switched on for it, where they can
    var effectiveItems: [String: BlockItem] { BlockItems.matched(items) }
    var macApps: Set<String> { BlockItems.macApps(effectiveItems) }
    /// The Mac's sites, and the sites the phone adds for its own blocked apps
    var sites: [String] {
        let listed = Set(items.values.filter { $0.kind == .site }.map(\.name))
        return Array(BlockItems.macSites(effectiveItems).union(state.sites.filter { !listed.contains($0) })).sorted()
    }
    /// What's still blocked on a break: hardcore apps, sites, and the sites of hardcore phone apps
    var hardApps: Set<String> { BlockItems.macHardApps(effectiveItems) }
    var hardSites: [String] { Array(BlockItems.macHardSites(effectiveItems).union(BlockItems.macAppSites(items, hard: true))).sorted() }
    /// The apps and sites blocked now: everything in lockdown, only the hardcore ones on a break
    var lockdownApps: Set<String> { blocking ? macApps : onBreak ? hardApps : [] }
    var lockdownSites: [String] { blocking ? sites : onBreak ? hardSites : [] }
    var appLocks: [AppLock] { paired ? state.appLocks : [] }
    var blockedApps: Set<String> { lockdownApps.union(AppLock.bundles(appLocks, at: now.ms)).filter { !T3Lock.blockerSkips($0) } }
    var blockedSites: [String] { Array(Set(lockdownSites).union(AppLock.sites(appLocks, at: now.ms))).sorted() }
    /// The Mac's requests haven't all reached the phone yet
    var waitingForPhone: Bool { pending.contains { !$0.applied(by: phone) && !$0.expired(now: now.ms) } }

    /// The settings with a change here the phone hasn't taken yet
    var waitingKeys: Set<String> {
        Set(pending.filter { $0.type == .set && !$0.applied(by: phone) && !$0.expired(now: now.ms) }.compactMap(\.key))
    }

    private func tick() {
        now = Date()
        tickT3()
        Guarding.tick(held: held)
        // Lockdown turning on ends what was free to undo in Apps and websites
        ItemsSession.lockdown(on: status.on || phone?.phoneOn == true)
        // Also as soon as lockdown turns on or off, so the note says so: a kill in the first minute of a
        // lockdown is reported too
        if paired && (now.timeIntervalSince(lastBeat) >= Heartbeat.interval(locked: status.on) || beatLocked != status.on) { beat() }
        let left = pending.filter { !$0.applied(by: phone) && !$0.expired(now: now.ms) }
        if left.count != pending.count {
            // A changed setting the phone never took goes back to the phone's value, and is said so
            let lapsed = pending.filter { $0.type == .set && !$0.applied(by: phone) && $0.expired(now: now.ms) }
            if !lapsed.isEmpty {
                var list = notApplied
                for command in lapsed.sorted(by: { $0.at < $1.at }) {
                    list.removeAll { $0.key == command.key }
                    list.append(command)
                }
                setNotApplied(list)
            }
            setPending(left)
        }
    }

    func dismissNotApplied(_ command: Command) { setNotApplied(notApplied.filter { $0.id != command.id }) }

    private func setNotApplied(_ list: [Command]) {
        notApplied = list
        if let data = try? JSONEncoder().encode(list) { defaults.set(data, forKey: "notApplied") }
    }

    // --- Pairing ---

    /// Checks the database answers, then saves the pairing and starts listening.
    func pair(url newURL: String, key newKey: String) async -> String? {
        let base = Firebase(url: newURL, key: newKey)
        do {
            let value = try await base.get("phone")
            let remote = try await base.get("items")
            url = base.base; key = base.key
            defaults.set(url, forKey: "url"); defaults.set(key, forKey: "key")
            Guarding.keep(Pairing(url: url, key: key))
            setPhone(value)
            takeItems(remote)
            connect()
            JournalModel.shared.restart()
            StatsModel.shared.restart()
            return nil
        } catch {
            return "Couldn't reach the server: \(error)"
        }
    }

    func unpair() {
        Guarding.forgetPairing()
        setT3Record(nil)
        lastT3Hosts = nil
        streamTask?.cancel(); streamTask = nil
        itemsTask?.cancel(); itemsTask = nil
        url = ""; key = ""; phone = nil; lastHeard = nil; syncError = nil
        setPending([])
        setNotApplied([])
        JournalModel.shared.clear()
        StatsModel.shared.clear()
        for k in ["url", "key", "phone", "aliveSpans", "runNote", "uncleanReport"] { defaults.removeObject(forKey: k) }
    }

    // --- Sync ---

    /// Reads the phone's state now and starts the streams again
    func syncNow() {
        guard paired else { return }
        let base = firebase
        Task { [weak self] in
            do {
                let value = try await base.get("phone")
                await MainActor.run {
                    guard let self, self.key == base.key else { return }
                    self.setPhone(value)
                    self.syncError = nil
                }
            } catch {
                await MainActor.run { self?.syncError = (error as? Firebase.HTTPError)?.description ?? "Offline" }
            }
        }
        connect()
        JournalModel.shared.restart()
        StatsModel.shared.restart()
    }

    private func connect() {
        streamTask?.cancel()
        itemsTask?.cancel()
        let base = firebase
        streamTask = streamLoop(base, "phone") { [weak self] value in
            guard let self, self.key == base.key else { return }
            self.setPhone(value)
            self.syncError = nil
        }
        itemsTask = streamLoop(base, "items") { [weak self] value in
            guard let self, self.key == base.key else { return }
            self.takeItems(value)
        }
        sendPending()
        lastT3Hosts = nil
        sendT3Hosts()
        sendInstalled()
        pushItems()
        loadPhoneApps()
        beat()
    }

    /// Writes a heartbeat and the spans of them (see Heartbeat). Only a heartbeat the database took
    /// is kept, so time offline or asleep shows as a gap.
    func beat() {
        guard paired else { return }
        lastBeat = Date()
        beatLocked = status.on
        let base = firebase
        let at = Date().ms
        let spans = Heartbeat.add(Heartbeat.decode(defaults.array(forKey: "aliveSpans")), at: at)
        // Kept while running and removed on quitting: one left at launch means the app was stopped
        if let note = try? JSONEncoder().encode(RunNote(lastBeat: at, locked: status.on)) { defaults.set(note, forKey: "runNote") }
        sendUncleanReport()
        Task { [weak self] in
            do {
                // A heartbeat after a sleep also says it's awake again
                try await base.patch("mac", ["heartbeat": spans.last?[1] ?? 0, "alive": spans, "sleep": NSNull()])
                await MainActor.run {
                    guard let self, self.key == base.key else { return }
                    self.defaults.set(spans, forKey: "aliveSpans")
                }
            } catch {
                await MainActor.run { self?.syncError = (error as? Firebase.HTTPError)?.description ?? "Offline" }
            }
        }
    }

    /// When the last heartbeat was tried
    private var lastBeat = Date.distantPast
    /// Whether lockdown was on at the last heartbeat
    private var beatLocked: Bool?

    /// Quitting properly: nothing to report next time
    func quitting() { defaults.removeObject(forKey: "runNote") }

    /// Going to sleep ("sleep") or shutting down ("off"): the phone sees it isn't stopped
    func sayAsleep(_ kind: String) {
        if kind == "off" { quitting() }
        guard paired else { return }
        let base = firebase
        Task { try? await base.patch("mac", ["sleep": ["at": Date().ms, "kind": kind]]) }
    }

    /// An update is about to replace the app: its stopping isn't reported
    func updating() { defaults.set(Int(Date().ms), forKey: "updatingAt") }

    /// Tells the phone the app was stopped during lockdown last time (removed once it's sent)
    private func sendUncleanReport() {
        guard let data = defaults.data(forKey: "uncleanReport"),
              let report = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        let base = firebase
        let box = UnsafeValue(report)
        Task { [weak self] in
            guard (try? await base.post("mac/events", box.value as Any)) != nil else { return }
            await MainActor.run { self?.defaults.removeObject(forKey: "uncleanReport") }
        }
    }

    /// Streams `path`, reconnecting with growing waits
    private func streamLoop(_ base: Firebase, _ path: String, onValue: @escaping @MainActor (Any?) -> Void) -> Task<Void, Never> {
        Task { [weak self] in
            var delay: UInt64 = 2
            while !Task.isCancelled {
                do {
                    try await base.stream(path) { value in
                        let box = UnsafeValue(value)
                        Task { @MainActor in onValue(box.value) }
                    }
                    delay = 2
                } catch {
                    if Task.isCancelled { return }
                    await MainActor.run { self?.syncError = (error as? Firebase.HTTPError)?.description ?? "Offline" }
                }
                try? await Task.sleep(nanoseconds: delay * 1_000_000_000)
                delay = min(delay * 2, 60)
            }
        }
    }

    private func setPhone(_ value: Any?) {
        lastHeard = Date()
        phone = PhoneState(json: value)
        if let value, let data = try? JSONSerialization.data(withJSONObject: value, options: [.fragmentsAllowed]) {
            defaults.set(data, forKey: "phone")
        } else {
            defaults.removeObject(forKey: "phone")
        }
        tick()
    }

    /// The database's copy of the list, taken together with this one; anything newer here is sent back
    private func takeItems(_ value: Any?) {
        remoteItems = BlockItems.decode(value)
        let merged = BlockItems.mergeAll(items, remoteItems)
        if merged != items { items = merged; saveItems() }
        pushItems()
    }

    private func saveItems() {
        if let data = try? JSONSerialization.data(withJSONObject: BlockItems.encode(items)) { defaults.set(data, forKey: "items") }
    }

    /// Sends the items that differ from the database's copy, switch by switch
    private func pushItems() {
        guard paired else { return }
        let changed = BlockItems.changed(items, remote: remoteItems)
        guard !changed.isEmpty else { return }
        var body: [String: Any] = [:]
        for (id, item) in changed { for (k, v) in item.json { body["\(id)/\(k)"] = v } }
        for (id, item) in changed { remoteItems[id] = item }
        let base = firebase
        Task { try? await base.patch("items", body) }
    }

    /// Sends the Mac's requests, retrying until each is written; the phone does them in order.
    private func sendPending() {
        sendTask?.cancel()
        let unsent = pending.filter { !sentIds.contains($0.id) }
        guard !unsent.isEmpty, paired else { return }
        let base = firebase
        sendTask = Task { [weak self] in
            var delay: UInt64 = 2
            for command in unsent {
                while !Task.isCancelled {
                    do {
                        try await base.post("mac/commands", command.json)
                        await MainActor.run { self?.markSent(command.id) }
                        break
                    } catch {
                        await MainActor.run { self?.syncError = (error as? Firebase.HTTPError)?.description ?? "Offline" }
                    }
                    try? await Task.sleep(nanoseconds: delay * 1_000_000_000)
                    delay = min(delay * 2, 60)
                }
            }
        }
    }

    private var sentIds: Set<String> { Set(defaults.stringArray(forKey: "sentCommands") ?? []) }

    private func markSent(_ id: String) {
        let kept = (defaults.stringArray(forKey: "sentCommands") ?? []).suffix(49) + [id]
        defaults.set(Array(kept), forKey: "sentCommands")
    }

    private func setPending(_ list: [Command]) {
        pending = list
        if let data = try? JSONEncoder().encode(list) { defaults.set(data, forKey: "pendingList") }
    }

    /// Applies a request on the Mac at once and queues it for the phone.
    private func request(_ command: Command) {
        setPending(pending + [command])
        sendPending()
    }

    /// The Mac's apps, so they can be blocked from the phone
    private func sendInstalled() {
        let list = InstalledApps.list().map { ["b": $0.id, "n": $0.name] }
        let base = firebase
        Task { try? await base.put("mac/installed", list) }
    }

    /// The phone's apps, so they can be blocked from here
    func loadPhoneApps() {
        guard paired else { return }
        let base = firebase
        Task { [weak self] in
            guard let value = try? await base.get("phoneApps"), let list = value as? [[String: Any]] else { return }
            var apps: [String: String] = [:]
            for app in list { if let p = app["p"] as? String, let n = app["n"] as? String { apps[p] = n } }
            await MainActor.run { self?.phoneApps = apps }
        }
    }

    // --- Lockdown ---

    // One lockdown: requests are for every device (the phone acts on every switched-on device anyway)

    func start(for ms: Ms?) {
        let at = Date().ms
        request(Command(type: .start, devices: Devices.both, until: ms.map { at + $0 } ?? 0, at: at))
    }

    /// Lockdown until `until` (wall clock); never shortens one running, as on the phone
    func start(until: Ms) { request(Command(type: .start, devices: Devices.both, until: until, at: Date().ms)) }

    func add(_ ms: Ms) { request(Command(type: .add, devices: Devices.both, ms: ms, at: Date().ms)) }

    // --- Settings (see LockdownSettings): the whole new value, shown here at once, taken by the phone unless it changed it later ---

    func set(_ key: String, _ value: String) {
        setNotApplied(notApplied.filter { $0.key != key })
        request(Command(type: .set, devices: Devices.both, at: Date().ms, key: key, value: value))
    }

    func end() {
        guard challenge.type != .never else { return }
        request(Command(type: .end, devices: Devices.both, at: Date().ms))
        cancelWait()
    }

    // --- T3 ---

    @Published private(set) var t3Record: T3Lock.Record?
    private(set) var t3Mod: T3Lock.ModFile?
    private var t3ModRead = Date.distantPast
    private var t3ModModified: Date?
    private var t3Written: (data: Data, at: Date)?
    private var t3OnDisk: (data: Data, modified: Date?)?
    private var lastT3Hosts: [String]?

    static let configDir = FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".config/jlauncher")
    static let t3LockFile = configDir.appendingPathComponent("t3-lock.json")
    static let t3ModFile = configDir.appendingPathComponent("t3-mod.json")

    var lockMinutes: Int { state.lockMinutes }
    var t3Cover: T3Lock.Cover {
        guard paired else { return .none }
        let covers = T3Lock.lockdownCovers(items, blocking: blocking, onBreak: onBreak)
        return T3Lock.Cover(covers: covers, until: covers ? status.until : nil)
    }
    var t3Settings: T3Lock.Settings { T3Lock.currentSettings(mod: t3Mod, phone: state.t3Settings) }
    var t3Locked: Bool { t3Record != nil }
    var t3Until: Ms? {
        guard let r = t3Record, r.appUntil > now.ms else { return nil }
        return r.appUntil
    }
    var t3BlockedHosts: [String] {
        guard let r = t3Record, r.settings.browser else { return [] }
        return t3Mod?.webHosts ?? []
    }
    var lockedApps: [T3Lock.Locked] {
        let names = Dictionary(InstalledApps.list().map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a })
        return T3Lock.lockedApps(appLocks, t3Until: t3Until, names: names, now: now.ms)
    }

    func lockT3() {
        request(Command(type: .lockApp, devices: Devices.both, ms: Ms(lockMinutes) * 60_000, at: Date().ms, pkg: T3Lock.family))
        tickT3()
    }

    static func clock() -> T3Lock.Clock {
        var size = 0
        sysctlbyname("kern.bootsessionuuid", nil, &size, nil, 0)
        var buf = [CChar](repeating: 0, count: max(size, 1))
        sysctlbyname("kern.bootsessionuuid", &buf, &size, nil, 0)
        let mono = Ms(clock_gettime_nsec_np(CLOCK_MONOTONIC) / 1_000_000)
        return T3Lock.Clock(wall: Date().ms, mono: mono, boot: String(cString: buf))
    }

    private func readT3Mod() {
        guard now.timeIntervalSince(t3ModRead) >= 5 else { return }
        t3ModRead = now
        let modified = (try? FileManager.default.attributesOfItem(atPath: Self.t3ModFile.path))?[.modificationDate] as? Date
        guard modified != t3ModModified else { return }
        t3ModModified = modified
        t3Mod = (try? Data(contentsOf: Self.t3ModFile)).flatMap { T3Lock.ModFile(data: $0) }
        sendT3Hosts()
    }

    private func tickT3() {
        readT3Mod()
        let clock = Self.clock()
        let cover = t3Cover
        let current = t3Settings
        let record = paired ? T3Lock.step(record: t3Record, appUntil: T3Lock.appLockUntil(appLocks, now: clock.wall), lockdown: cover,
                                          phoneLock: state.t3Lock, current: current, clock: clock) : nil
        if record != t3Record { setT3Record(record) }
        let assistant = AssistantLockdown.state(items, paired: paired, blocking: blocking, onBreak: onBreak, breaksOn: breaks.on,
                                                until: status.until)
        let file = T3Lock.fileState(record: record, lockdown: cover, current: current, lockMinutes: lockMinutes, clock: clock,
                                    assistant: assistant)
        let body = file.data(writtenAt: 0)
        let due = (record != nil || assistant.blocked) && Date().timeIntervalSince(t3Written?.at ?? .distantPast) >= 60
        if body != t3Written?.data || due || t3FileChanged() {
            let full = file.data(writtenAt: clock.wall)
            if writeAtomically(full, to: Self.t3LockFile) {
                t3Written = (body, Date())
                t3OnDisk = (full, Self.modified(Self.t3LockFile))
            }
        }
    }

    private static func modified(_ url: URL) -> Date? {
        (try? FileManager.default.attributesOfItem(atPath: url.path))?[.modificationDate] as? Date
    }

    private func t3FileChanged() -> Bool {
        guard let onDisk = t3OnDisk else { return true }
        guard let modified = Self.modified(Self.t3LockFile) else { return true }
        if modified == onDisk.modified { return false }
        if (try? Data(contentsOf: Self.t3LockFile)) == onDisk.data {
            t3OnDisk = (onDisk.data, modified)
            return false
        }
        return true
    }

    private func setT3Record(_ record: T3Lock.Record?) {
        t3Record = record
        if let record, let data = try? JSONEncoder().encode(record) { defaults.set(data, forKey: "t3Record") }
        else { defaults.removeObject(forKey: "t3Record") }
    }

    private func writeAtomically(_ data: Data, to url: URL) -> Bool {
        let fm = FileManager.default
        try? fm.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let tmp = url.deletingLastPathComponent().appendingPathComponent(".\(url.lastPathComponent).\(getpid()).tmp")
        guard (try? data.write(to: tmp)) != nil else { return false }
        guard rename(tmp.path, url.path) == 0 else { try? fm.removeItem(at: tmp); return false }
        return true
    }

    private func sendT3Hosts() {
        guard paired else { return }
        let hosts = t3Mod?.webHosts ?? []
        guard hosts != lastT3Hosts else { return }
        let base = firebase
        let box = UnsafeValue(hosts.isEmpty ? NSNull() : hosts)
        Task { [weak self] in
            guard (try? await base.patch("mac", ["t3Hosts": box.value as Any])) != nil else { return }
            await MainActor.run { self?.lastT3Hosts = hosts }
        }
    }

    // --- Breaks ---

    var breaks: BreakConfig { state.breaks }

    var canBreak: Breaks.Can {
        let s = state
        return Breaks.check(s.breaks, pool: s.breakPool, poolNext: s.breakPoolNext, now: now.ms, locked: status.on, breakUntil: s.breakUntil)
    }

    func takeBreak() {
        guard canBreak == .yes else { return }
        // The phone uses the whole pool, whatever this says
        request(Command(type: .break, ms: state.breakPool, at: Date().ms))
    }

    func endBreak() { request(Command(type: .endBreak, at: Date().ms)) }

    // --- The shared list ---

    /// Blocks or unblocks an app or site everywhere, from here
    func block(kind: BlockItem.Kind, name: String, on: Bool, pkg: String? = nil, bundle: String? = nil) {
        items = BlockItems.block(items, kind: kind, name: name, on: on, now: Date().ms, pkg: pkg, bundle: bundle)
        saveItems()
        pushItems()
    }

    /// Sets an app or site on one device to off, blocked or hardcore, from here
    func setState(kind: BlockItem.Kind, name: String, device: BlockDevice, state: BlockItems.State, pkg: String? = nil, bundle: String? = nil, tvName: String? = nil) {
        items = BlockItems.setState(items, kind: kind, name: name, device: device, state: state, now: Date().ms, pkg: pkg, bundle: bundle, tvName: tvName)
        saveItems()
        pushItems()
    }

    // --- What ending early needs (the phone's choice) ---

    var challenge: Challenge { state.challenge }
    var phrase: String { state.phrase.isEmpty ? "I am choosing to give up on what I decided for myself" : state.phrase }

    var wait: Wait.State { Wait.state(requestedAt: waitRequestedAt, waitMinutes: challenge.amount, now: now.ms) }

    func startWait() { setWait(Date().ms) }
    func cancelWait() { setWait(0) }
    private func setWait(_ at: Ms) { waitRequestedAt = at; defaults.set(Int(at), forKey: "waitRequestedAt") }

    func checkPassword(_ input: String) -> Bool { Password.verify(input, hash: state.passwordHash) }
}

/// Carries a stream's value (plain JSON) across to the main actor.
struct UnsafeValue: @unchecked Sendable {
    let value: Any?
    init(_ value: Any?) { self.value = value }
}
