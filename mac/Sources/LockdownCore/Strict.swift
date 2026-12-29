import Foundation

public struct TapGuard: Equatable, Sendable {
    public static let fast: Ms = 80
    public static let evenWithin: Ms = 2
    public static let same = 8

    private var last: Ms?
    private var gaps: [Ms] = []

    public init() {}

    public mutating func counts(at now: Ms, source: Int64) -> Bool {
        defer { last = now }
        guard let last else { return source == 0 }
        let gap = now - last
        gaps.append(gap)
        if gaps.count > Self.same { gaps.removeFirst() }
        let even = gaps.count == Self.same && gaps.max()! - gaps.min()! <= Self.evenWithin
        return source == 0 && gap >= Self.fast && !even
    }
}

public enum LeaveRule: Equatable, Sendable {
    case free
    case locked(until: Ms)
    case unlock

    public static func decide(_ state: PhoneState, phoneOn: Bool, now: Ms) -> LeaveRule {
        let ends = [Lockdown.lockedUntil(state, now: now), state.appLocks.map(\.until).filter { $0 > now }.max()].compactMap { $0 }
        if let until = ends.max() { return .locked(until: until) }
        if Lockdown.status(state, now: now).on || phoneOn { return .unlock }
        return .free
    }

    public static func held(_ state: PhoneState, phoneOn: Bool, now: Ms) -> Bool { decide(state, phoneOn: phoneOn, now: now) != .free }
}

public enum BrowserRule {
    public static let never: Set<String> = [
        "com.t3tools.t3mod", "com.t3tools.t3code",
        "com.apple.Terminal", "com.googlecode.iterm2", "dev.warp.Warp-Stable", "com.mitchellh.ghostty", "net.kovidgoyal.kitty",
        "com.apple.ActivityMonitor", "com.apple.SecurityAgent", "com.apple.loginwindow", "com.apple.finder", "com.apple.systempreferences",
    ]

    public static func isBrowser(_ info: [String: Any]) -> Bool {
        let types = info["CFBundleURLTypes"] as? [[String: Any]] ?? []
        let schemes = types.flatMap { $0["CFBundleURLSchemes"] as? [String] ?? [] }.map { $0.lowercased() }
        guard schemes.contains("http") || schemes.contains("https") else { return false }
        return (info["CFBundleDocumentTypes"] as? [[String: Any]] ?? []).contains { type in
            let content = (type["LSItemContentTypes"] as? [String] ?? []).map { $0.lowercased() }
            let extensions = (type["CFBundleTypeExtensions"] as? [String] ?? []).map { $0.lowercased() }
            let mimes = (type["CFBundleTypeMIMETypes"] as? [String] ?? []).map { $0.lowercased() }
            return content.contains("public.html") || content.contains("public.xhtml")
                || !Set(extensions).isDisjoint(with: ["html", "htm", "xhtml"]) || mimes.contains("text/html")
        }
    }

    public static func unknown(id: String, info: [String: Any], known: Set<String>) -> Bool {
        !known.contains(id) && !never.contains(id) && isBrowser(info)
    }
}

public struct Pairing: Codable, Equatable, Sendable {
    public var url: String
    public var key: String
    public init(url: String, key: String) { (self.url, self.key) = (url, key) }

    public static func kept(url: String?, key: String?, backup: Data?) -> Pairing? {
        if let url, let key, !url.isEmpty, !key.isEmpty { return Pairing(url: url, key: key) }
        guard let backup, let pairing = try? JSONDecoder().decode(Pairing.self, from: backup),
              Firebase.validURL(pairing.url), Firebase.validKey(pairing.key) else { return nil }
        return pairing
    }
}

public enum GuardScript {
    public static let label = "com.popjam.jlauncher.mac.guard"
    public static let every = 30
    public static let updatingMinutes = 15

    public static let text = """
    #!/bin/zsh -f
    DIR="${JL_GUARD_DIR:-$HOME/Library/Application Support/JLauncher Lockdown}"
    APP="${JL_GUARD_APP:-$HOME/Applications/JLauncher Lockdown.app}"
    LABEL="${JL_GUARD_LABEL:-com.popjam.jlauncher.mac.keepalive}"
    PLIST="${JL_GUARD_PLIST:-$HOME/Library/LaunchAgents/$LABEL.plist}"
    [[ -f "$DIR/held" ]] || exit 0
    [[ -n "$(/usr/bin/find "$DIR/updating" -mmin -15 2>/dev/null)" ]] && exit 0
    if [[ ! -x "$APP/Contents/MacOS/JLauncherMac" && -x "$DIR/app/Contents/MacOS/JLauncherMac" ]]; then
      TMP="$APP.guard"
      /bin/rm -rf "$TMP"
      /bin/mkdir -p "${APP:h}"
      /usr/bin/ditto "$DIR/app" "$TMP" || exit 1
      /bin/rm -rf "$APP"
      /bin/mv "$TMP" "$APP"
    fi
    [[ -f "$PLIST" || ! -f "$DIR/keepalive.plist" ]] || { /bin/mkdir -p "${PLIST:h}"; /bin/cp "$DIR/keepalive.plist" "$PLIST"; }
    DOMAIN="gui/$(/usr/bin/id -u)"
    /bin/launchctl print "$DOMAIN/$LABEL" >/dev/null 2>&1 && exit 0
    /bin/launchctl enable "$DOMAIN/$LABEL"
    /bin/launchctl bootstrap "$DOMAIN" "$PLIST"

    """
}
