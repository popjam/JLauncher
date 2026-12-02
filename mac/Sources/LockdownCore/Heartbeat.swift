import Foundation

/// The Mac's heartbeat, as the phone reads it (`MacHeartbeat` there): every few minutes while the app
/// runs and the database answers, the Mac writes `mac/heartbeat` (now) and `mac/alive`, its last days
/// of heartbeats as spans `[[start, end], …]`. A new span starts after a gap over `maxGap`. The phone
/// takes the spans in when it reads the Mac's side, so a gap shows even if the phone wasn't looking;
/// a gap over 10 minutes while locked means that day wasn't a whole day in lockdown.
public enum Heartbeat {
    /// How often the Mac writes one
    public static let every: TimeInterval = 180
    /// A longer gap between heartbeats means the Mac wasn't connected (as on the phone)
    public static let maxGap: Ms = 10 * 60_000
    /// How long the Mac keeps its spans: the phone may not read them for a few days
    public static let keep: Ms = 7 * 24 * 60 * 60_000

    /// `spans` with a heartbeat at `at`: the last span carried on to it, or a new one after a long gap;
    /// spans that ended over `keep` ago are dropped
    public static func add(_ spans: [[Ms]], at: Ms) -> [[Ms]] {
        var out = spans.filter { $0.count == 2 && $0[1] >= $0[0] && $0[1] > at - keep }
        if let last = out.last, at >= last[0], at <= last[1] + maxGap {
            out[out.count - 1] = [last[0], max(last[1], at)]
        } else if let last = out.last, at < last[0] {
            // The clock went back: start again from here
            out = [[at, at]]
        } else {
            out.append([at, at])
        }
        return out
    }

    /// Spans read back from storage (a JSON array of pairs); anything unreadable is dropped
    public static func decode(_ value: Any?) -> [[Ms]] {
        guard let list = value as? [Any] else { return [] }
        return list.compactMap { item -> [Ms]? in
            guard let pair = item as? [Any], pair.count == 2,
                  let a = (pair[0] as? NSNumber)?.int64Value, let b = (pair[1] as? NSNumber)?.int64Value, b >= a else { return nil }
            return [a, b]
        }
    }
}
