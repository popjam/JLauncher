import Foundation

/// One day's note as the phone sends it (/journal/notes/<date>): the text, the day's mood (0 happy
/// to 4 sad), the summary of a long note, and the last edit from here the phone took into it.
public struct JournalNote: Equatable, Sendable {
    public let date: String
    public let text: String
    public let mood: Int?
    public let summary: String?
    public let edit: String?

    public init(date: String, text: String, mood: Int? = nil, summary: String? = nil, edit: String? = nil) {
        self.date = date; self.text = text; self.mood = mood; self.summary = summary; self.edit = edit
    }
}

/// A note written here, sent whole to the phone (/mac/journal): `text` written over `base`.
public struct JournalEdit: Codable, Equatable, Sendable {
    public let id: String
    public let date: String
    public let text: String
    public let base: String
    public let at: Ms

    public init(id: String = UUID().uuidString, date: String, text: String, base: String, at: Ms) {
        self.id = id; self.date = date; self.text = text; self.base = base; self.at = at
    }

    public var json: [String: Any] { ["id": id, "date": date, "t": text, "b": base, "at": at] }
}

public enum Journal {
    /// The phone's notes, by date ("2026-12-03")
    public static func decode(_ value: Any?) -> [String: JournalNote] {
        guard let dict = value as? [String: Any] else { return [:] }
        var notes: [String: JournalNote] = [:]
        for (date, raw) in dict {
            guard isDate(date), let o = raw as? [String: Any], let text = o["t"] as? String,
                  !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { continue }
            let mood = (o["m"] as? NSNumber).map { max(0, min(4, $0.intValue)) }
            notes[date] = JournalNote(date: date, text: text, mood: mood, summary: (o["s"] as? String).flatMap { $0.isEmpty ? nil : $0 }, edit: o["e"] as? String)
        }
        return notes
    }

    /// Whether the phone has the note written here: it took the edit (whatever it made of it), or the note reads the same
    public static func settled(_ edit: JournalEdit, by note: JournalNote?) -> Bool {
        if let note, note.edit == edit.id { return true }
        return clean(note?.text ?? "") == clean(edit.text)
    }

    private static let spaces = try! NSRegularExpression(pattern: "[ \\u00A0]{2,}")
    private static let blankLines = try! NSRegularExpression(pattern: "\\n{3,}")
    private static let invisible = try! NSRegularExpression(pattern: "[\\u200B-\\u200D\\uFEFF]")

    /// A note as the phone keeps it (MoodStore.sanitizeNote): tabs as spaces, each line's spaces tidied,
    /// at most one blank line in a row, trimmed. For telling whether two notes are the same.
    public static func clean(_ text: String) -> String {
        func replace(_ regex: NSRegularExpression, _ s: String, _ with: String) -> String {
            regex.stringByReplacingMatches(in: s, range: NSRange(s.startIndex..., in: s), withTemplate: with)
        }
        let flat = replace(invisible, text.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\t", with: " "), "")
        let lines = flat.components(separatedBy: "\n").map { replace(spaces, $0, " ").trimmingCharacters(in: .whitespaces) }
        return replace(blankLines, lines.joined(separator: "\n"), "\n\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// The notes as shown here: the phone's, with what was written here and not yet taken by the phone on top
    public static func shown(_ notes: [String: JournalNote], edits: [String: JournalEdit]) -> [String: JournalNote] {
        var all = notes
        for (date, edit) in edits {
            let note = notes[date]
            if edit.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { all[date] = nil; continue }
            // The summary is of the phone's text, so it goes until the phone makes one for this
            all[date] = JournalNote(date: date, text: edit.text, mood: note?.mood, summary: nil, edit: note?.edit)
        }
        return all
    }

    /// `current` with `added` at the end, a blank line between (as the phone adds a check's note);
    /// nil when there's nothing to add
    public static func appended(_ current: String, _ added: String) -> String? {
        let a = added.trimmingCharacters(in: .whitespacesAndNewlines)
        if a.isEmpty { return nil }
        let c = current.trimmingCharacters(in: .whitespacesAndNewlines)
        return c.isEmpty ? a : c + "\n\n" + a
    }

    static func isDate(_ s: String) -> Bool { day(s) != nil }

    private static let parser: DateFormatter = {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    /// "2026-12-03" as a date (midnight, the Mac's time zone), or nil
    public static func day(_ s: String) -> Date? {
        guard s.count == 10 else { return nil }
        parser.timeZone = .current
        return parser.date(from: s)
    }

    /// The date's key, "2026-12-03"
    public static func key(_ date: Date) -> String {
        parser.timeZone = .current
        return parser.string(from: date)
    }
}

/// Long notes in short spaces, as on the phone (JournalText): the start of one, the parts around a
/// search's words, and where those words are.
public enum JournalText {
    private static let whitespace = try! NSRegularExpression(pattern: "\\s+")
    private static let word = try! NSRegularExpression(pattern: "[\\p{L}\\p{N}']+")

    /// The search's words, lowercased
    public static func words(_ query: String) -> [String] {
        query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            .components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }
    }

    /// Whether `text` has every one of `words` somewhere in it
    public static func matches(_ text: String, _ words: [String]) -> Bool {
        let haystack = text.lowercased()
        return words.allSatisfy { haystack.contains($0) }
    }

    public static func wordCount(_ text: String) -> Int {
        word.numberOfMatches(in: text, range: NSRange(text.startIndex..., in: text))
    }

    /// Where each of `words` appears in `text`, in order (UTF-16 ranges, for marking)
    public static func matchRanges(_ text: String, _ words: [String]) -> [NSRange] {
        let ns = text as NSString
        var ranges: [NSRange] = []
        for word in words where !word.isEmpty {
            var from = 0
            while from < ns.length {
                let found = ns.range(of: word, options: [.caseInsensitive], range: NSRange(location: from, length: ns.length - from))
                if found.location == NSNotFound { break }
                ranges.append(found)
                from = found.location + max(1, found.length)
            }
        }
        return ranges.sorted { $0.location < $1.location }
    }

    static func flat(_ text: String) -> String {
        let range = NSRange(text.startIndex..., in: text)
        return whitespace.stringByReplacingMatches(in: text, range: range, withTemplate: " ").trimmingCharacters(in: .whitespaces)
    }

    /// About the first `max` characters of `text`, on one line, cut at a word with "…"
    public static func preview(_ text: String, max: Int = 280) -> String {
        let chars = Array(flat(text))
        if chars.count <= max { return String(chars) }
        return cutAtWord(chars, max) + "…"
    }

    /// The parts of `text` around the first place each of `words` appears, about `radius` characters
    /// either side, joined with "…"; parts that overlap are merged. The start of the note if none appear.
    public static func snippet(_ text: String, _ words: [String], radius: Int = 90) -> String {
        let flat = Array(flat(text))
        let lower = Array(String(flat).lowercased())
        // A few letters lowercase to more than one, which would put the parts in the wrong places
        if lower.count != flat.count { return preview(String(flat), max: radius * 2) }
        var hits: [(Int, Int)] = []
        for word in words {
            let w = Array(word)
            if let at = index(of: w, in: lower, from: 0) { hits.append((at, at + w.count)) }
        }
        hits.sort { $0.0 < $1.0 }
        if hits.isEmpty { return preview(String(flat), max: radius * 2) }
        var ranges: [(Int, Int)] = [] // start, end (exclusive)
        for (start, end) in hits {
            var from = Swift.max(0, start - radius)
            var to = Swift.min(flat.count, end + radius)
            // Out to whole words
            if from > 0, let space = flat[from..<start].firstIndex(of: " ") { from = space + 1 }
            if to < flat.count, let space = flat[end...to].lastIndex(of: " ") { to = space }
            if let last = ranges.last, from <= last.1 {
                ranges[ranges.count - 1] = (last.0, Swift.max(last.1, to))
            } else {
                ranges.append((from, to))
            }
        }
        var out = ""
        for (i, range) in ranges.enumerated() {
            if range.0 > 0 || i > 0 { out += "…" }
            out += String(flat[range.0..<range.1]).trimmingCharacters(in: .whitespaces)
        }
        if let last = ranges.last, last.1 < flat.count { out += "…" }
        return out
    }

    private static func index(of word: [Character], in text: [Character], from: Int) -> Int? {
        guard !word.isEmpty, word.count <= text.count else { return nil }
        var i = from
        while i + word.count <= text.count {
            if text[i] == word[0] && Array(text[i..<i + word.count]) == word { return i }
            i += 1
        }
        return nil
    }

    private static func cutAtWord(_ chars: [Character], _ max: Int) -> String {
        let space = chars[0...max].lastIndex(of: " ")
        let cut = (space.map { $0 > max / 2 } ?? false) ? String(chars[0..<space!]) : String(chars[0..<max])
        var s = cut
        while let c = s.last, ",;: ".contains(c) { s.removeLast() }
        return s
    }
}
