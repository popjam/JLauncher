import Foundation

/// The phone's stats on the Mac (the phone's StatsSync): what each stat is, each day's faces, and the
/// daily check's rules. The phone owns the data; faces set and checks done here are sent to it.

/// One stat as the phone sends it (/stats/defs "stats")
public struct StatDef: Equatable, Sendable {
    public let id: String
    public let name: String
    /// "#RRGGBB"
    public let color: String
    /// The 11×11 pixel icon, a row per line, "X" for a pixel
    public let grid: [String]
    /// The faces left to right (0 happy to 4 sad), as the phone shows them
    public let faces: [Int]
    /// Under the faces, left to right; empty when there are none
    public let labels: [String]
    public let daily: Bool
    public let invert: Bool
    public let medicine: Bool
    /// The check's title for it, or empty
    public let question: String

    public init(id: String, name: String, color: String = "#FFFFFF", grid: [String] = [], faces: [Int] = [4, 3, 2, 1, 0], labels: [String] = [],
                daily: Bool = false, invert: Bool = false, medicine: Bool = false, question: String = "") {
        self.id = id; self.name = name; self.color = color; self.grid = grid; self.faces = faces; self.labels = labels
        self.daily = daily; self.invert = invert; self.medicine = medicine; self.question = question
    }

    public var isMood: Bool { id == Stats.mood }

    /// The colour as red, green and blue from 0 to 1
    public var rgb: (Double, Double, Double) {
        let hex = color.hasPrefix("#") ? String(color.dropFirst()) : color
        guard hex.count == 6, let v = Int(hex, radix: 16) else { return (1, 1, 1) }
        return (Double((v >> 16) & 0xFF) / 255, Double((v >> 8) & 0xFF) / 255, Double(v & 0xFF) / 255)
    }
}

/// The daily check's rules, as the phone follows them (/stats/defs "check")
public struct CheckRules: Equatable, Sendable {
    public var on = false
    /// Minutes past midnight it's asked from
    public var at = 21 * 60
    /// A missed day is asked about the next morning, until `catchUpUntil` minutes past midnight
    public var catchUp = true
    public var catchUpUntil = 12 * 60
    /// The phone's date when it sent this, and its time zone: the check's dates are the phone's
    public var today = ""
    public var zone = ""
    /// The supplements question's answers: the same as usual, changed
    public var supNames = ["Same", "Changed"]

    public init() {}

    public var timeZone: TimeZone { TimeZone(identifier: zone) ?? .current }
}

public struct StatDefs: Equatable, Sendable {
    public var stats: [StatDef] = []
    public var check = CheckRules()

    public init(stats: [StatDef] = [], check: CheckRules = CheckRules()) { self.stats = stats; self.check = check }

    /// The mood and the stats asked every day, in order
    public var daily: [StatDef] { stats.filter { $0.isMood || $0.daily } }

    public static func decode(_ value: Any?) -> StatDefs? {
        guard let o = value as? [String: Any], let list = o["stats"] as? [Any] else { return nil }
        var defs = StatDefs()
        for raw in list {
            guard let s = raw as? [String: Any], let id = s["id"] as? String, !id.isEmpty else { continue }
            let faces = ((s["faces"] as? [Any]) ?? []).compactMap { ($0 as? NSNumber)?.intValue }.filter { (0...4).contains($0) }
            let grid = (s["grid"] as? String ?? "").components(separatedBy: "\n").filter { !$0.isEmpty }
            defs.stats.append(StatDef(
                id: id, name: s["name"] as? String ?? id, color: s["color"] as? String ?? "#FFFFFF", grid: grid,
                faces: faces.isEmpty ? [4, 3, 2, 1, 0] : faces,
                labels: (s["labels"] as? [Any] ?? []).map { $0 as? String ?? "" },
                daily: (s["daily"] as? NSNumber)?.boolValue ?? false, invert: (s["invert"] as? NSNumber)?.boolValue ?? false,
                medicine: (s["medicine"] as? NSNumber)?.boolValue ?? false, question: s["q"] as? String ?? ""))
        }
        if let c = o["check"] as? [String: Any] {
            func int(_ k: String) -> Int? { (c[k] as? NSNumber)?.intValue }
            func bool(_ k: String) -> Bool? { (c[k] as? NSNumber)?.boolValue }
            defs.check.on = bool("on") ?? false
            defs.check.at = int("at") ?? defs.check.at
            defs.check.catchUp = bool("catchUp") ?? true
            defs.check.catchUpUntil = int("catchUpUntil") ?? defs.check.catchUpUntil
            defs.check.today = c["today"] as? String ?? ""
            defs.check.zone = c["zone"] as? String ?? ""
            let names = (c["supNames"] as? [Any] ?? []).compactMap { $0 as? String }
            if names.count == 2 { defs.check.supNames = names }
        }
        return defs
    }
}

/// One day as the phone sends it (/stats/days/<date>)
public struct StatDay: Equatable, Sendable {
    public let date: String
    public var mood: Int?
    public var values: [String: Int]
    /// The check is done for the day
    public var done: Bool
    /// The supplements question is asked that day, and its answer (changed) once given
    public var supAsked: Bool
    public var supChanged: Bool?

    public init(date: String, mood: Int? = nil, values: [String: Int] = [:], done: Bool = false, supAsked: Bool = false, supChanged: Bool? = nil) {
        self.date = date; self.mood = mood; self.values = values; self.done = done; self.supAsked = supAsked; self.supChanged = supChanged
    }

    /// The face for a stat (the mood by its id), or nil
    public func face(_ stat: String) -> Int? { stat == Stats.mood ? mood : values[stat] }
}

/// A face set here, sent to the phone (/mac/stats): `face` -1 clears it
public struct StatEdit: Codable, Equatable, Sendable {
    public let id: String
    public let date: String
    public let stat: String
    public let face: Int
    public let at: Ms

    public init(id: String = UUID().uuidString, date: String, stat: String, face: Int, at: Ms) {
        self.id = id; self.date = date; self.stat = stat; self.face = face; self.at = at
    }

    public var json: [String: Any] { ["id": id, "date": date, "stat": stat, "face": face, "at": at] }
}

/// The daily check done here, sent to the phone (/mac/checks)
public struct CheckDone: Codable, Equatable, Sendable {
    public let id: String
    public let date: String
    public let mood: Int
    public let values: [String: Int]
    public let note: String
    /// The supplements answer (changed), when it was asked
    public let supChanged: Bool?
    public let at: Ms

    public init(id: String = UUID().uuidString, date: String, mood: Int, values: [String: Int], note: String, supChanged: Bool? = nil, at: Ms) {
        self.id = id; self.date = date; self.mood = mood; self.values = values; self.note = note; self.supChanged = supChanged; self.at = at
    }

    public var json: [String: Any] {
        var o: [String: Any] = ["id": id, "date": date, "mood": mood, "values": values, "note": note, "at": at]
        if let supChanged { o["sc"] = supChanged }
        return o
    }
}

public enum Stats {
    /// The mood's id, as on the phone
    public static let mood = "mood"
    /// The supplements step's id in the check (not a stat)
    public static let supplements = "supplements"
    /// A dismissed check comes back after this long, as on the phone
    public static let snooze: TimeInterval = 30 * 60

    public static func decodeDays(_ value: Any?) -> [String: StatDay] {
        guard let dict = value as? [String: Any] else { return [:] }
        var days: [String: StatDay] = [:]
        for (date, raw) in dict {
            guard Journal.isDate(date), let o = raw as? [String: Any] else { continue }
            let m = (o["m"] as? NSNumber)?.intValue ?? -1
            var values: [String: Int] = [:]
            for (k, v) in o["v"] as? [String: Any] ?? [:] {
                if let f = (v as? NSNumber)?.intValue, (0...4).contains(f) { values[k] = f }
            }
            days[date] = StatDay(date: date, mood: (0...4).contains(m) ? m : nil, values: values,
                                 done: (o["c"] as? NSNumber)?.boolValue ?? false, supAsked: (o["sq"] as? NSNumber)?.boolValue ?? false,
                                 supChanged: (o["sc"] as? NSNumber)?.boolValue)
        }
        return days
    }

    /// The days as shown here: the phone's, with faces set here that it hasn't taken yet on top, and
    /// the days checked here marked done
    public static func shown(_ days: [String: StatDay], edits: [StatEdit], checks: [CheckDone]) -> [String: StatDay] {
        var all = days
        for check in checks {
            var day = all[check.date] ?? StatDay(date: check.date)
            day.mood = check.mood
            for (k, v) in check.values { day.values[k] = v }
            if let sc = check.supChanged { day.supChanged = sc }
            day.done = true
            all[check.date] = day
        }
        for edit in edits.sorted(by: { $0.at < $1.at }) {
            var day = all[edit.date] ?? StatDay(date: edit.date)
            let face: Int? = (0...4).contains(edit.face) ? edit.face : nil
            if edit.stat == mood { day.mood = face } else { day.values[edit.stat] = face }
            all[edit.date] = day
        }
        return all
    }

    /// Whether the phone has a face set here: its day shows it (the phone has it, or set the same itself)
    public static func settled(_ edit: StatEdit, by day: StatDay?) -> Bool {
        let face: Int? = (0...4).contains(edit.face) ? edit.face : nil
        return day?.face(edit.stat) == face
    }

    /// Whether the phone has a check done here: the day is done there, with its mood
    public static func settled(_ check: CheckDone, by day: StatDay?) -> Bool {
        guard let day else { return false }
        return day.done && day.mood == check.mood
    }

    /// The phone's calendar: its time zone
    public static func calendar(_ rules: CheckRules) -> Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = rules.timeZone
        return cal
    }

    /// "2026-12-03" for `date` on the phone's calendar
    public static func key(_ date: Date, _ cal: Calendar) -> String {
        let c = cal.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    /// The day `days` after (or before) `key`
    public static func add(_ key: String, days: Int) -> String {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let f = DateFormatter()
        f.calendar = cal; f.timeZone = cal.timeZone; f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd"
        guard let d = f.date(from: key), let moved = cal.date(byAdding: .day, value: days, to: d) else { return key }
        return f.string(from: moved)
    }

    /// The day the daily check is due for at `now`, as on the phone (MoodStore.nextPrompt): yesterday
    /// if it was missed, until the catch-up time; then today, from the check's time. Nil when it's off,
    /// both are done, or it isn't time. `done` says which days are done (here or on the phone).
    /// `snoozedUntil`: a check dismissed here isn't asked again before then.
    public static func checkDue(_ rules: CheckRules, done: (String) -> Bool, now: Date, snoozedUntil: Date? = nil) -> String? {
        guard rules.on else { return nil }
        if let snoozedUntil, now < snoozedUntil { return nil }
        let cal = calendar(rules)
        let today = key(now, cal)
        let midnight = cal.startOfDay(for: now)
        let minutes = Int(now.timeIntervalSince(midnight) / 60)
        let yesterday = add(today, days: -1)
        if rules.catchUp && !done(yesterday) && minutes < rules.catchUpUntil { return yesterday }
        if done(today) { return nil }
        return minutes >= rules.at ? today : nil
    }

    /// The check's steps for a day: the mood and each daily stat, then the supplements question if the
    /// phone says it's asked that day
    public static func steps(_ defs: StatDefs, day: StatDay?) -> [StatDef] {
        var list = defs.daily
        if !list.contains(where: \.isMood) { list.insert(StatDef(id: mood, name: "Mood"), at: 0) }
        if day?.supAsked == true {
            list.append(StatDef(id: supplements, name: "Supplements", color: "#00897B", faces: [4, 0], labels: defs.check.supNames, medicine: true))
        }
        return list
    }

    /// The check's answers as sent: the mood, the daily stats' faces, the supplements answer. Nil until every step has a face.
    public static func result(_ steps: [StatDef], answers: [String: Int], date: String, note: String, at: Ms) -> CheckDone? {
        guard steps.allSatisfy({ answers[$0.id] != nil }), let m = answers[mood] else { return nil }
        var values: [String: Int] = [:]
        for s in steps where !s.isMood && s.id != supplements { values[s.id] = answers[s.id] }
        let sup = answers[supplements].map { $0 == 0 } // the happy face is "Changed", as on the phone
        return CheckDone(date: date, mood: m, values: values, note: note, supChanged: sup, at: at)
    }

    /// The days to page through, oldest first: from the earliest the phone sent to today
    public static func dayList(_ days: [String: StatDay], today: String) -> [String] {
        guard let first = days.keys.filter({ $0 <= today }).min() else { return [today] }
        var out: [String] = []
        var d = first
        while d <= today && out.count < 4000 { out.append(d); d = add(d, days: 1) }
        return out
    }
}
