import Foundation

/// What was made stricter while one opening of "Apps and websites" lasts (the phone's `addedHere`):
/// taking those back off is free, so a mistake can be undone without the unlock. Kept per opening of the
/// window (it survives the window being shown again after an unlock), and emptied when lockdown turns
/// on, so blocking something just before lockdown can't be undone for free once it's on.
public struct FreshBlocks: Equatable, Sendable {
    public private(set) var keys = Set<String>()
    /// Whether lockdown was on when last looked at
    public private(set) var wasOn: Bool

    public init(lockdownOn: Bool) { wasOn = lockdownOn }

    /// The key for an item on a device ("s_reddit,com:Mac")
    public static func key(_ item: String, _ device: String) -> String { item + ":" + device }

    /// An item on a device changed from `old` to `new` here
    public mutating func changed(_ key: String, from old: BlockItems.State, to new: BlockItems.State) {
        if old == .off && new != .off { keys.insert(key) }
        if new == .hard && old != .hard { keys.insert(key + ":hard") }
        if new == .off { keys.remove(key); keys.remove(key + ":hard") }
        if new == .on { keys.remove(key + ":hard") }
    }

    /// Whether changing to `new` is free because it undoes something made stricter here
    public func free(_ key: String, to new: BlockItems.State) -> Bool {
        switch new {
        case .off: return keys.contains(key)
        case .on: return keys.contains(key + ":hard")
        case .hard: return true
        }
    }

    /// Lockdown is `on` now: when it has just turned on, nothing made stricter before stays free
    public mutating func lockdown(on: Bool) {
        if on && !wasOn { keys.removeAll() }
        wasOn = on
    }
}

/// Whether loosening needs anything, as on the phone (LockdownGate.loosen): nothing while lockdown is
/// off or in the 5 minutes after an unlock (the grace); refused while a timer runs; otherwise the unlock.
public enum LoosenRule: Equatable, Sendable {
    case free
    case locked(until: Ms)
    case unlock

    /// How long loosening stays open after an unlock
    public static let grace: Ms = 5 * 60_000

    public static func decide(lockdownOn: Bool, now: Ms, graceUntil: Ms, lockedUntil: Ms?, challengeNothing: Bool) -> LoosenRule {
        if !lockdownOn || now < graceUntil { return .free }
        if let lockedUntil { return .locked(until: lockedUntil) }
        return challengeNothing ? .free : .unlock
    }

    /// Whether changing an item from `old` to `new` needs `decide` at all: only loosening that wasn't made stricter here
    public static func needsGate(old: BlockItems.State, new: BlockItems.State, freeHere: Bool) -> Bool {
        BlockItems.loosens(old, new) && !freeHere
    }
}

/// The app being killed during lockdown. The app keeps a note while it runs (when it last beat and
/// whether its lockdown was on) and removes it when it quits properly; a note left at launch means it
/// was stopped some other way, which is reported to the phone (/mac/events).
public struct RunNote: Codable, Equatable, Sendable {
    public var lastBeat: Ms
    public var locked: Bool

    public init(lastBeat: Ms, locked: Bool) { self.lastBeat = lastBeat; self.locked = locked }

    /// The report for a note left by a run that didn't quit properly, or nil when it doesn't need one
    /// (lockdown wasn't on, or the note is unreadable)
    public static func report(left note: RunNote?, now: Ms, id: String = UUID().uuidString) -> [String: Any]? {
        guard let note, note.locked, note.lastBeat > 0, now >= note.lastBeat else { return nil }
        return ["id": id, "type": "unclean", "since": note.lastBeat, "at": now, "locked": true]
    }
}

public extension Heartbeat {
    /// How often to beat: every minute while lockdown is on, so the phone soon notices the app stopping
    static func interval(locked: Bool) -> TimeInterval { locked ? 60 : every }
}
