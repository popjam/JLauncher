import Foundation

/// Website matching, the same as the phone's `Limits.host` / `Limits.matches`.
public enum Sites {

    /// The site in an address bar's text, or nil if it isn't one.
    /// "https://www.reddit.com/r/x" and "reddit.com. Search or enter address" are both "reddit.com".
    public static func host(_ address: String) -> String? {
        var text = address.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if let space = text.firstIndex(where: { $0 == " " }) { text = String(text[..<space]) }
        if let scheme = text.range(of: "://") { text = String(text[scheme.upperBound...]) }
        if let cut = text.firstIndex(where: { "/?#:".contains($0) }) { text = String(text[..<cut]) }
        while text.hasSuffix(".") { text.removeLast() }
        if text.hasPrefix("www.") { text.removeFirst(4) }
        if text.hasPrefix("m.") { text.removeFirst(2) }
        return text.contains(".") && text.count > 3 ? text : nil
    }

    /// Whether `host` is `site`, loosely: its subdomains (old.reddit.com), the same name under another
    /// ending (reddit.co.uk), and names that start with it (redditmedia.com). Names under 5 letters
    /// (x.com, redd.it) only match exactly, so they don't catch others (xbox.com, reddtastic.com).
    public static func matches(_ host: String, _ site: String) -> Bool {
        var s = site.trimmingCharacters(in: .whitespaces).lowercased()
        if s.hasPrefix("www.") { s.removeFirst(4) }
        while s.hasSuffix(".") { s.removeLast() }
        var h = host.trimmingCharacters(in: .whitespaces).lowercased()
        while h.hasSuffix(".") { h.removeLast() }
        if s.isEmpty { return false }
        if h == s || h.hasSuffix("." + s) { return true }
        guard let name = siteName(s), let hostName = siteName(h) else { return false }
        return hostName == name || (name.count >= 5 && hostName.hasPrefix(name))
    }

    /// The name a domain is registered under: "reddit" for old.reddit.com and reddit.co.uk.
    public static func siteName(_ domain: String) -> String? {
        let labels = domain.split(separator: ".").map(String.init)
        if labels.count < 2 { return nil }
        let twoPart = labels.count >= 3 && labels[labels.count - 1].count == 2
            && ["co", "com", "org", "net", "ac", "gov", "edu"].contains(labels[labels.count - 2])
        return labels[labels.count - (twoPart ? 3 : 2)]
    }

    /// Whether `host` is any of `sites`.
    public static func blocked(_ host: String, by sites: [String]) -> Bool {
        sites.contains { matches(host, $0) }
    }

    /// The sites of well-known phone apps (the phone's Limits.APP_SITES), so blocking the app blocks its site too
    public static let appSites: [String: [String]] = [
        "com.reddit.frontpage": ["reddit.com", "redd.it"],
        "com.instagram.android": ["instagram.com"],
        "com.instagram.barcelona": ["threads.net", "threads.com"],
        "com.facebook.katana": ["facebook.com", "fb.com"],
        "com.facebook.lite": ["facebook.com", "fb.com"],
        "com.twitter.android": ["twitter.com", "x.com"],
        "com.zhiliaoapp.musically": ["tiktok.com"],
        "com.ss.android.ugc.trill": ["tiktok.com"],
        "com.google.android.youtube": ["youtube.com", "youtu.be"],
        "com.pinterest": ["pinterest.com"],
        "com.tumblr": ["tumblr.com"],
        "com.linkedin.android": ["linkedin.com"],
        "com.snapchat.android": ["snapchat.com"],
        "tv.twitch.android.app": ["twitch.tv"],
        "xyz.blueskyweb.app": ["bsky.app"],
        "com.ninegag.android.app": ["9gag.com"],
        "com.netflix.mediaclient": ["netflix.com"],
        "com.tinder": ["tinder.com"],
    ]

    /// The sites of the phone apps `pkgs`
    public static func of<S: Sequence>(_ pkgs: S) -> Set<String> where S.Element == String { Set(pkgs.flatMap { appSites[$0] ?? [] }) }
}
