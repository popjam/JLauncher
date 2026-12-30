import Foundation

public enum T3Lock {
    public static let family = "com.t3tools.t3code"
    public static let macBundle = "com.t3tools.t3mod"
    public static let defaultMinutes = 30

    public static func blockerSkips(_ bundle: String) -> Bool { bundle == macBundle }

    public static func lockBundle(forPkg pkg: String?) -> String? {
        guard let pkg, !pkg.isEmpty else { return nil }
        return pkg == family ? macBundle : pkg
    }

    public struct Settings: Equatable, Codable {
        public var quickSheet = true
        public var paReplies = true
        public var browser = true
        public var raycast = true
        public var notifications = "urgent"
        public var finished = "hold"
        public var questions = "hold"
        public var approvals = "normal"
        public var updatedAt: Ms?

        public init() {}

        static let notifyChoices: Set<String> = ["normal", "silent", "hold", "urgent", "byType"]
        static let kindChoices: Set<String> = ["normal", "silent", "hold"]

        public init?(json: Any?) {
            guard let o = json as? [String: Any] else { return nil }
            quickSheet = o["quickSheet"] as? Bool ?? true
            paReplies = o["paReplies"] as? Bool ?? true
            browser = o["browser"] as? Bool ?? true
            raycast = o["raycast"] as? Bool ?? true
            if let n = o["notifications"] as? String, Self.notifyChoices.contains(n) { notifications = n }
            let by = o["byType"] as? [String: Any] ?? [:]
            func kind(_ k: String, _ d: String) -> String { (by[k] as? String).flatMap { Self.kindChoices.contains($0) ? $0 : nil } ?? d }
            finished = kind("finished", "hold")
            questions = kind("questions", "hold")
            approvals = kind("approvals", "normal")
            updatedAt = (o["updatedAt"] as? NSNumber)?.int64Value
        }

        public var json: [String: Any] {
            ["quickSheet": quickSheet, "paReplies": paReplies, "browser": browser, "raycast": raycast,
             "notifications": notifications,
             "byType": ["finished": finished, "questions": questions, "approvals": approvals]]
        }

        public func sameChoices(_ other: Settings) -> Bool {
            var a = self, b = other
            a.updatedAt = nil; b.updatedAt = nil
            return a == b
        }
    }

    public struct PhoneLock: Equatable {
        public var until: Ms?
        public var byLockdown: Bool
        public var startedAt: Ms
        public var settings: Settings?

        public init(until: Ms?, byLockdown: Bool, startedAt: Ms, settings: Settings?) {
            (self.until, self.byLockdown, self.startedAt, self.settings) = (until, byLockdown, startedAt, settings)
        }

        public init?(json: Any?) {
            guard let o = json as? [String: Any] else { return nil }
            let u = (o["until"] as? NSNumber)?.int64Value ?? 0
            until = u > 0 ? u : nil
            byLockdown = o["byLockdown"] as? Bool ?? false
            startedAt = (o["startedAt"] as? NSNumber)?.int64Value ?? 0
            settings = Settings(json: o["settings"])
        }
    }

    public struct ModFile: Equatable {
        public var webHosts: [String]
        public var settings: Settings?
        public var updatedAt: Ms

        public init(webHosts: [String] = [], settings: Settings? = nil, updatedAt: Ms = 0) {
            (self.webHosts, self.settings, self.updatedAt) = (webHosts, settings, updatedAt)
        }

        public init?(data: Data) {
            guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return nil }
            let raw = (o["webHosts"] as? [Any])?.compactMap { $0 as? String } ?? []
            var seen = Set<String>()
            webHosts = raw.filter { !$0.contains(where: { $0.isWhitespace }) }.compactMap { Sites.hostPort($0) }.filter { seen.insert($0).inserted }
            settings = Settings(json: o["settings"])
            updatedAt = (o["updatedAt"] as? NSNumber)?.int64Value ?? 0
        }
    }

    public static func currentSettings(mod: ModFile?, phone: Settings?) -> Settings {
        let fromMod = mod?.settings.map { s -> Settings in
            var s = s
            if s.updatedAt == nil, let m = mod, m.updatedAt > 0 { s.updatedAt = m.updatedAt }
            return s
        }
        switch (fromMod, phone) {
        case let (m?, p?):
            if let mu = m.updatedAt, let pu = p.updatedAt, pu > mu { return p }
            return m
        case let (m?, nil): return m
        case let (nil, p?): return p
        default: return Settings()
        }
    }

    public static func appLockUntil(_ locks: [AppLock], now: Ms) -> Ms? {
        AppLock.until(locks, bundle: macBundle, at: now)
    }

    public static func lockdownCovers(_ items: [String: BlockItem], blocking: Bool, onBreak: Bool) -> Bool {
        guard blocking || onBreak else { return false }
        return items.values.contains { item in
            guard item.kind == .app else { return false }
            let phoneT3 = item.pkg == family || item.pkg == macBundle
            let macT3 = item.bundle == family || item.bundle == macBundle
            guard phoneT3 || macT3 else { return false }
            let devices: [BlockDevice] = phoneT3 ? [.mac, .phone] : [.mac]
            return devices.contains { blocking ? item.on($0) : item.hard($0) }
        }
    }

    public struct Clock: Equatable {
        public var wall: Ms
        public var mono: Ms
        public var boot: String
        public init(wall: Ms, mono: Ms, boot: String) { (self.wall, self.mono, self.boot) = (wall, mono, boot) }
    }

    public struct Record: Equatable, Codable {
        public var appUntil: Ms
        public var monoEnd: Ms
        public var boot: String
        public var startedAt: Ms
        public var settings: Settings

        public init(appUntil: Ms, monoEnd: Ms, boot: String, startedAt: Ms, settings: Settings) {
            (self.appUntil, self.monoEnd, self.boot, self.startedAt, self.settings) = (appUntil, monoEnd, boot, startedAt, settings)
        }

        public func anchoredUntil(_ clock: Clock) -> Ms {
            guard appUntil > 0 else { return 0 }
            guard boot == clock.boot else { return appUntil }
            return max(appUntil, clock.wall + (monoEnd - clock.mono))
        }
    }

    public struct Cover: Equatable {
        public var covers: Bool
        public var until: Ms?
        public init(covers: Bool, until: Ms?) { (self.covers, self.until) = (covers, until) }
        public static let none = Cover(covers: false, until: nil)
    }

    public static func step(record: Record?, appUntil: Ms?, lockdown: Cover, phoneLock: PhoneLock?,
                            current: Settings, clock: Clock) -> Record? {
        let anchored = record?.anchoredUntil(clock) ?? 0
        let until = max(appUntil ?? 0, anchored)
        let appLocked = until > clock.wall
        guard appLocked || lockdown.covers else { return nil }
        let startedAt = [phoneLock?.startedAt, record?.startedAt].compactMap { $0 }.filter { $0 > 0 }.min() ?? clock.wall
        let carried = phoneLock?.settings ?? record?.settings
        var settings = carried ?? current
        if carried == nil { settings.paReplies = false }
        let kept = appLocked ? until : 0
        return Record(appUntil: kept, monoEnd: appLocked ? clock.mono + (until - clock.wall) : 0, boot: clock.boot,
                      startedAt: startedAt, settings: settings)
    }

    public struct FileState: Equatable {
        public var locked: Bool
        public var until: Ms?
        public var byLockdown: Bool
        public var startedAt: Ms
        public var settings: Settings
        public var lockMinutes: Int
        public var assistant: AssistantLockdown.State

        public init(locked: Bool, until: Ms?, byLockdown: Bool, startedAt: Ms, settings: Settings, lockMinutes: Int,
                    assistant: AssistantLockdown.State = .open) {
            (self.locked, self.until, self.byLockdown, self.startedAt, self.settings, self.lockMinutes, self.assistant) =
                (locked, until, byLockdown, startedAt, settings, lockMinutes, assistant)
        }

        public func json(writtenAt: Ms) -> [String: Any] {
            ["v": 1, "locked": locked, "until": until.map { NSNumber(value: $0) as Any } ?? NSNull(), "byLockdown": byLockdown,
             "startedAt": startedAt, "settings": settings.json, "lockMinutes": lockMinutes, "writtenAt": writtenAt,
             "assistant": assistant.json]
        }

        public func data(writtenAt: Ms) -> Data {
            (try? JSONSerialization.data(withJSONObject: json(writtenAt: writtenAt), options: [.sortedKeys])) ?? Data()
        }
    }

    public static func fileState(record: Record?, lockdown: Cover, current: Settings, lockMinutes: Int, clock: Clock,
                                 assistant: AssistantLockdown.State = .open) -> FileState {
        guard let record else {
            return FileState(locked: false, until: nil, byLockdown: false, startedAt: 0, settings: current, lockMinutes: lockMinutes,
                             assistant: assistant)
        }
        let appUntil = record.appUntil > clock.wall ? record.appUntil : nil
        let until: Ms?
        if lockdown.covers {
            until = lockdown.until.map { max($0, appUntil ?? 0) }
        } else {
            until = appUntil
        }
        var settings = record.settings
        settings.updatedAt = nil
        return FileState(locked: true, until: until, byLockdown: lockdown.covers, startedAt: record.startedAt,
                         settings: settings, lockMinutes: lockMinutes, assistant: assistant)
    }

    public struct Locked: Equatable {
        public var name: String
        public var until: Ms
        public init(name: String, until: Ms) { (self.name, self.until) = (name, until) }
    }

    public static func lockedApps(_ locks: [AppLock], t3Until: Ms?, names: [String: String], now: Ms) -> [Locked] {
        var out: [String: Ms] = [:]
        for lock in locks where lock.live(at: now) {
            let name: String
            if lock.bundle == macBundle { continue }
            if let b = lock.bundle { name = names[b] ?? b }
            else if let tv = lock.tv { name = tv }
            else if let site = lock.sites.first { name = site }
            else { continue }
            out[name] = max(out[name] ?? 0, lock.until)
        }
        if let t3Until, t3Until > now { out["T3"] = max(out["T3"] ?? 0, t3Until) }
        return out.map { Locked(name: $0.key, until: $0.value) }.sorted { ($0.until, $0.name) < ($1.until, $1.name) }
    }

    public static func menuTitle(lockMinutes: Int, locked: Bool) -> String {
        let amount = lockMinutes % 60 == 0 && lockMinutes >= 60 ? "\(lockMinutes / 60)h" : "\(lockMinutes)m"
        return locked ? "Lock T3 · +" + amount : "Lock T3 · " + amount
    }

    public static func blockLines(cover: Cover, appUntil: Ms?, time: (Ms) -> String) -> [String] {
        if cover.covers && cover.until == nil { return ["Until lockdown is turned off"] }
        let until = [cover.until, appUntil].compactMap { $0 }.max()
        return until.map { ["Until \(time($0))"] } ?? []
    }
}
