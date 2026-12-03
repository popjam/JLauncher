import Foundation

/// The server and pairing key in one link, `jlauncher://pair?url=…&key=…`, as the phone shows it in a
/// QR code and copies it (`PairingLink` there). Values are encoded as Java's URLEncoder does: spaces
/// as '+', everything but letters, digits and `.-*_` as %XX.
public enum PairingLink {
    static let prefix = "jlauncher://pair?"

    public static func make(url: String, key: String) -> String {
        prefix + "url=" + encode(url) + "&key=" + encode(key)
    }

    /// The server and key in `link`, or nil when it isn't a pairing link with both
    public static func read(_ link: String) -> (url: String, key: String)? {
        let text = link.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.hasPrefix(prefix) else { return nil }
        var query: [String: String] = [:]
        for part in text.dropFirst(prefix.count).split(separator: "&") {
            let pair = part.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            guard pair.count == 2, let value = decode(String(pair[1])) else { continue }
            query[String(pair[0])] = value
        }
        guard let url = query["url"]?.trimmingCharacters(in: .whitespaces), !url.isEmpty,
              let key = query["key"]?.trimmingCharacters(in: .whitespaces), !key.isEmpty else { return nil }
        return (url, key)
    }

    private static let plain = Set("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.-*_".utf8)

    static func encode(_ s: String) -> String {
        var out = ""
        for byte in s.utf8 {
            if plain.contains(byte) { out.append(Character(UnicodeScalar(byte))) }
            else if byte == 0x20 { out.append("+") }
            else { out += String(format: "%%%02X", byte) }
        }
        return out
    }

    static func decode(_ s: String) -> String? {
        s.replacingOccurrences(of: "+", with: " ").removingPercentEncoding
    }
}
