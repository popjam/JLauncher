import AppKit
import ApplicationServices
import LockdownCore

/// Blocks the Mac's chosen apps and the phone's sites while lockdown is on (only the hardcore ones on a
/// break): closes the app (or the browser tab) and shows the sheet.
@MainActor
final class Blocker {
    static let shared = Blocker()
    private let model = Model.shared
    private var lastBlock = Date.distantPast

    /// Never blocked, so the Mac stays usable and this app can't block itself
    nonisolated static let protected: Set<String> = [Bundle.main.bundleIdentifier ?? "", "com.apple.finder", "com.apple.systempreferences", "com.apple.loginwindow"]

    nonisolated static let browsers: Set<String> = [
        "com.apple.Safari", "com.apple.SafariTechnologyPreview",
        "com.google.Chrome", "com.google.Chrome.beta", "com.google.Chrome.dev", "com.google.Chrome.canary", "com.google.chrome.for.testing",
        "org.chromium.Chromium", "com.microsoft.edgemac", "com.microsoft.edgemac.Beta", "com.microsoft.edgemac.Dev", "com.microsoft.edgemac.Canary",
        "com.brave.Browser", "com.brave.Browser.beta", "com.brave.Browser.nightly",
        "company.thebrowser.Browser", "com.vivaldi.Vivaldi", "com.operasoftware.Opera", "com.operasoftware.OperaGX",
        "org.mozilla.firefox", "org.mozilla.firefoxdeveloperedition", "org.mozilla.nightly", "app.zen-browser.zen",
        "com.kagi.kagimacOS", "com.duckduckgo.macos.browser", "ai.perplexity.comet", "net.imput.helium",
    ]

    static var accessibilityOn: Bool { AXIsProcessTrusted() }

    static func askForAccessibility() {
        let options = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary
        AXIsProcessTrustedWithOptions(options)
    }

    func start() {
        let center = NSWorkspace.shared.notificationCenter
        for name in [NSWorkspace.didLaunchApplicationNotification, NSWorkspace.didActivateApplicationNotification] {
            center.addObserver(forName: name, object: nil, queue: .main) { note in
                let app = note.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication
                MainActor.assumeIsolated {
                    Blocker.shared.checkApp(app)
                    Blocker.shared.checkUnreadable(app)
                }
            }
        }
        Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { _ in
            MainActor.assumeIsolated { Blocker.shared.tick() }
        }
    }

    private func tick() {
        let apps = model.blockedApps
        // Apps already open when lockdown starts
        if !apps.isEmpty {
            for app in NSWorkspace.shared.runningApplications where apps.contains(app.bundleIdentifier ?? "") {
                checkApp(app)
            }
        }
        checkUnreadable(NSWorkspace.shared.frontmostApplication)
        checkBrowser()
    }

    // --- Apps ---

    private func checkApp(_ app: NSRunningApplication?) {
        guard let app, let id = app.bundleIdentifier, model.blockedApps.contains(id),
              !Self.protected.contains(id), !T3Lock.blockerSkips(id), !app.isTerminated else { return }
        let name = app.localizedName ?? id
        app.terminate()
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) { if !app.isTerminated { app.forceTerminate() } }
        if !(Sheet.shared.showing && Date().timeIntervalSince(lastBlock) < 2) {
            lastBlock = Date()
            Sheet.shared.show(title: name, lines: reasonLines(lockedBy: model.lockdownApps.contains(id) ? nil : AppLock.until(model.appLocks, bundle: id, at: Date().ms)))
        }
    }

    // --- Browsers whose address can't be read ---

    private var browserFiles: [URL: Bool] = [:]

    private func isUnknownBrowser(_ app: NSRunningApplication, _ id: String) -> Bool {
        guard let url = app.bundleURL else { return false }
        if let known = browserFiles[url] { return known }
        let info = Bundle(url: url)?.infoDictionary ?? [:]
        let unknown = BrowserRule.unknown(id: id, info: info, known: Self.browsers.union(Self.protected))
        browserFiles[url] = unknown
        return unknown
    }

    private func checkUnreadable(_ app: NSRunningApplication?) {
        guard model.blocking, !model.lockdownSites.isEmpty, let app, let id = app.bundleIdentifier, !app.isTerminated,
              app.activationPolicy == .regular, app.isActive else { return }
        let name = app.localizedName ?? id
        if isUnknownBrowser(app, id) {
            app.hide()
            app.terminate()
            tell("\(name) closed", "Browsers JLauncher can't check are blocked in lockdown.")
        } else if Self.browsers.contains(id), !Self.accessibilityOn {
            app.hide()
            tell(name, "Turn on Accessibility for JLauncher Lockdown to use browsers in lockdown.", button: "Open Settings", onClose: Self.openAccessibility)
        }
    }

    private func tell(_ title: String, _ line: String, button: String = "Close", onClose: (() -> Void)? = nil) {
        guard !(Sheet.shared.showing && Date().timeIntervalSince(lastBlock) < 2) else { return }
        lastBlock = Date()
        Sheet.shared.show(title: title, lines: [line], button: button, onClose: onClose)
    }

    private static func openAccessibility() {
        askForAccessibility()
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility") { NSWorkspace.shared.open(url) }
    }

    // --- Websites ---

    private func checkBrowser() {
        let sites = model.blockedSites
        let t3Hosts = model.t3BlockedHosts
        guard !sites.isEmpty || !t3Hosts.isEmpty, Self.accessibilityOn, !Sheet.shared.showing,
              Date().timeIntervalSince(lastBlock) > 1.5,
              let app = NSWorkspace.shared.frontmostApplication, let id = app.bundleIdentifier,
              Self.browsers.contains(id) else { return }
        guard let address = BrowserAddress.read(pid: app.processIdentifier, bundleID: id, exact: t3Hosts) else { return }
        if Sites.blockedExact(address, by: t3Hosts) {
            lastBlock = Date()
            closeTab(pid: app.processIdentifier)
            Sheet.shared.show(title: "T3 locked", lines: T3Lock.blockLines(cover: model.t3Cover, appUntil: model.t3Until, time: Format.time))
            return
        }
        guard let host = Sites.host(address), Sites.blocked(host, by: sites) else { return }
        lastBlock = Date()
        closeTab(pid: app.processIdentifier)
        Sheet.shared.show(title: host, lines: reasonLines(lockedBy: Sites.blocked(host, by: model.lockdownSites) ? nil : AppLock.until(model.appLocks, host: host, at: Date().ms)))
    }

    /// Cmd-W to the browser: closes the tab with the blocked site.
    private func closeTab(pid: pid_t) {
        let source = CGEventSource(stateID: .hidSystemState)
        let w: CGKeyCode = 13
        for down in [true, false] {
            let event = CGEvent(keyboardEventSource: source, virtualKey: w, keyDown: down)
            event?.flags = .maskCommand
            event?.postToPid(pid)
        }
    }

    /// "Blocked until 3:45 pm", or "Blocked" and "Until lockdown is turned off"
    func reasonLines(lockedBy appLock: Ms? = nil) -> [String] {
        if let appLock { return ["Blocked until \(Format.time(appLock))"] }
        let status = model.status
        if let until = status.until { return ["Blocked until \(Format.time(until))"] }
        if status.why == .manual { return ["Blocked", "Until lockdown is turned off"] }
        return ["Blocked"]
    }
}

/// Reads the address of the page in a browser's front window, through Accessibility.
enum BrowserAddress {
    private static var madeAccessible = Set<pid_t>()

    static func read(pid: pid_t, bundleID: String, exact: [String] = []) -> String? {
        let app = AXUIElementCreateApplication(pid)
        AXUIElementSetMessagingTimeout(app, 0.3)
        // Chromium-based browsers only build their web page tree when asked
        if !madeAccessible.contains(pid), !bundleID.hasPrefix("com.apple.") {
            madeAccessible.insert(pid)
            AXUIElementSetAttributeValue(app, "AXManualAccessibility" as CFString, kCFBooleanTrue)
        }
        guard let window: AXUIElement = attribute(app, kAXFocusedWindowAttribute) else { return nil }

        // The page itself (its URL), or failing that the address bar
        var queue: [AXUIElement] = [window]
        var fields: [(score: Int, value: String)] = []
        var visited = 0
        while !queue.isEmpty, visited < 600 {
            let element = queue.removeFirst()
            visited += 1
            let role: String = attribute(element, kAXRoleAttribute) ?? ""
            if role == "AXWebArea" {
                if let url: URL = attribute(element, "AXURL"), let scheme = url.scheme, scheme.hasPrefix("http") {
                    return url.absoluteString
                }
                continue // never the page's own content
            }
            if role == kAXTextFieldRole || role == kAXComboBoxRole {
                if let value: String = attribute(element, kAXValueAttribute), Sites.host(value) != nil || Sites.blockedExact(value, by: exact) {
                    let label = [attribute(element, kAXDescriptionAttribute) as String?, attribute(element, "AXIdentifier") as String?,
                                 attribute(element, kAXTitleAttribute) as String?].compactMap { $0 }.joined(separator: " ").lowercased()
                    let named = ["address", "url", "location", "search"].contains { label.contains($0) }
                    fields.append((named ? 1 : 0, value))
                }
                continue
            }
            if let children: [AXUIElement] = attribute(element, kAXChildrenAttribute) { queue.append(contentsOf: children) }
        }
        return fields.max { $0.score < $1.score }?.value
    }

    private static func attribute<T>(_ element: AXUIElement, _ name: String) -> T? {
        var value: CFTypeRef?
        guard AXUIElementCopyAttributeValue(element, name as CFString, &value) == .success, let value else { return nil }
        if T.self == AXUIElement.self { return CFGetTypeID(value) == AXUIElementGetTypeID() ? (value as! T) : nil }
        if T.self == [AXUIElement].self { return value as? [AXUIElement] as? T }
        if T.self == URL.self { return (value as? URL) as? T ?? (value as? String).flatMap(URL.init(string:)) as? T }
        return value as? T
    }
}

enum Format {
    /// "9:30 pm", or "21:30" when the Mac uses 24-hour time; with the day when it isn't today
    static func time(_ ms: Ms) -> String {
        let date = Date(ms: ms)
        let f = DateFormatter()
        let clock = uses24Hour ? "H:mm" : "h:mm a"
        f.dateFormat = Calendar.current.isDateInToday(date) ? clock : "EEE " + clock
        f.amSymbol = "am"; f.pmSymbol = "pm"
        return f.string(from: date)
    }

    static var uses24Hour: Bool { !(DateFormatter.dateFormat(fromTemplate: "j", options: 0, locale: .current) ?? "").contains("a") }

    /// "4:05" or "1:05:00", for a countdown
    static func clock(_ ms: Ms) -> String {
        let s = max(0, (ms + 999) / 1000)
        return s >= 3600 ? String(format: "%lld:%02lld:%02lld", s / 3600, s / 60 % 60, s % 60) : String(format: "%lld:%02lld", s / 60, s % 60)
    }

    /// "45m", "2h 5m", "3h"
    static func duration(_ ms: Ms) -> String {
        let minutes = Int((ms + 59_999) / 60_000)
        if minutes < 60 { return "\(minutes)m" }
        return minutes % 60 == 0 ? "\(minutes / 60)h" : "\(minutes / 60)h \(minutes % 60)m"
    }
}
