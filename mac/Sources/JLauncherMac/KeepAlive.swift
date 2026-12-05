import AppKit
import LockdownCore
import ServiceManagement
import SwiftUI

/// Keeps the app running: it runs as a per-user LaunchAgent with KeepAlive
/// (~/Library/LaunchAgents/<label>.plist, written by the app and pointing at its own executable), so
/// launchd starts it again within seconds if it's killed; and while lockdown is on it ignores SIGTERM (a
/// plain `kill`). The agent also opens it at login, in place of the old login item. Quitting from the
/// menu (after the unlock during lockdown) exits cleanly, which launchd leaves alone. An admin can still
/// remove the agent; only a root daemon (Developer ID) can't be.
///
/// A plain LaunchAgent rather than SMAppService.agent: macOS ties an SMAppService agent to the signature
/// of the build that registered it, and with this app's self-signed certificate it then kills each start
/// of a rebuilt app (a launch constraint violation) until the app happens to register it again.
///
/// A copy opened by hand or by an update loads the agent and quits, so the agent's copy is the one that
/// runs. If the agent's copy doesn't start (Login Items turned off in System Settings), the opened copy
/// carries on as before, and quits when the agent's copy starts.
@MainActor
enum KeepAlive {
    static let label = "com.popjam.jlauncher.mac.keepalive"
    /// The SMAppService agent of builds before, removed at launch
    private static let oldLabel = "com.popjam.jlauncher.mac.agent"
    private static let handover = Notification.Name("com.popjam.jlauncher.mac.handover")

    static var plistURL: URL {
        FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/LaunchAgents/\(label).plist")
    }
    private static var target: String { "gui/\(getuid())/\(label)" }

    /// Whether this copy was started by the agent (its plist sets JL_AGENT)
    static var isAgent: Bool { ProcessInfo.processInfo.environment["JL_AGENT"] == "1" }

    /// The setting: on unless turned off from the menu
    static var wanted: Bool { !UserDefaults.standard.bool(forKey: "keepAliveOff") }

    /// Whether the agent is loaded in launchd
    static var loaded: Bool { launchctl(["print", target]) == 0 }

    /// Turned off in System Settings › Login Items
    static var needsApproval: Bool { SMAppService.statusForLegacyPlist(at: plistURL) == .requiresApproval }

    /// Quitting without the unlock: handing over to the agent's copy, or the Mac shutting down
    static var exiting = false
    private static var signals: DispatchSourceSignal?

    /// At launch, before anything shows. False when this copy should quit for the agent's.
    static func launch() -> Bool {
        watchSignals()
        // The SMAppService agent of builds before, which a rebuild can leave unable to start
        try? SMAppService.agent(plistName: oldLabel + ".plist").unregister()
        launchctl(["bootout", "gui/\(getuid())/\(oldLabel)"])
        guard wanted else { return true }
        // The agent opens it at login now
        if SMAppService.mainApp.status == .enabled { try? SMAppService.mainApp.unregister() }
        if isAgent {
            // Copies opened before make way
            DistributedNotificationCenter.default().postNotificationName(handover, object: nil, userInfo: nil, deliverImmediately: true)
            return true
        }
        DistributedNotificationCenter.default().addObserver(forName: handover, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated {
                guard !isAgent else { return }
                exiting = true
                NSApp.terminate(nil)
            }
        }
        // The agent's copy is running already: this one isn't needed
        if othersRunning && loaded { return false }
        guard install() else { return true }
        // The agent starts its copy at once; if it doesn't, this one carries on
        return !agentStarted()
    }

    private static var othersRunning: Bool {
        NSRunningApplication.runningApplications(withBundleIdentifier: Bundle.main.bundleIdentifier ?? "com.popjam.jlauncher.mac")
            .contains { $0.processIdentifier != ProcessInfo.processInfo.processIdentifier }
    }

    /// Waits a few seconds for the agent's copy to be running
    private static func agentStarted(within seconds: TimeInterval = 4) -> Bool {
        let end = Date().addingTimeInterval(seconds)
        while Date() < end {
            if othersRunning { return true }
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        }
        return othersRunning
    }

    /// The agent's plist, for this copy of the app wherever it is. Started at login and again whenever
    /// it stops other than by quitting from its menu (exit 0); JL_AGENT tells the app it's the agent's copy.
    private static func plist() -> Data? {
        guard let program = Bundle.main.executablePath else { return nil }
        let dict: [String: Any] = [
            "Label": label,
            "Program": program,
            "EnvironmentVariables": ["JL_AGENT": "1"],
            "RunAtLoad": true,
            "KeepAlive": ["SuccessfulExit": false],
            "ThrottleInterval": 5,
            "ExitTimeOut": 5,
            "ProcessType": "Interactive",
            "LimitLoadToSessionType": "Aqua",
        ]
        return try? PropertyListSerialization.data(fromPropertyList: dict, format: .xml, options: 0)
    }

    /// Writes the agent's plist and loads it, or starts it if it's loaded already. False if it couldn't.
    @discardableResult
    static func install() -> Bool {
        guard let data = plist() else { return false }
        let same = (try? Data(contentsOf: plistURL)) == data
        if same && loaded { return launchctl(["kickstart", target]) == 0 }
        do {
            try FileManager.default.createDirectory(at: plistURL.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: plistURL, options: .atomic)
        } catch { return false }
        // Loaded from an old plist (the app moved): loaded again. Unloading stops its copy, if this isn't it.
        if loaded { launchctl(["bootout", target]) }
        return launchctl(["bootstrap", "gui/\(getuid())", plistURL.path]) == 0
    }

    /// Unloads the agent (which stops its copy) and removes its plist
    static func uninstall() {
        launchctl(["bootout", target])
        try? FileManager.default.removeItem(at: plistURL)
    }

    @discardableResult
    private static func launchctl(_ args: [String]) -> Int32 {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/bin/launchctl")
        p.arguments = args
        p.standardOutput = FileHandle.nullDevice
        p.standardError = FileHandle.nullDevice
        do { try p.run() } catch { return -1 }
        p.waitUntilExit()
        return p.terminationStatus
    }

    /// SIGTERM (a plain `kill`, or launchd stopping it) quits as Quit would, except during lockdown, when
    /// it's ignored; at shutdown it always quits
    private static func watchSignals() {
        signal(SIGTERM, SIG_IGN)
        let source = DispatchSource.makeSignalSource(signal: SIGTERM, queue: .main)
        source.setEventHandler {
            MainActor.assumeIsolated {
                if exiting || !Model.shared.status.on {
                    exiting = true
                    NSApp.terminate(nil)
                }
            }
        }
        source.resume()
        signals = source
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.willPowerOffNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { exiting = true }
        }
    }

    // --- The menu ---

    static func menuItems() -> [NSMenuItem] {
        var items: [NSMenuItem] = []
        let on = wanted && FileManager.default.fileExists(atPath: plistURL.path)
        let item = Menus.action("Open at login and keep running", ticked: on) { on ? turnOff() : turnOn() }
        item.toolTip = "Starts at login and restarts automatically within seconds if closed outside this menu."
        items.append(item)
        if on && needsApproval {
            items.append(Menus.action("Allow in Login Items…") { SMAppService.openSystemSettingsLoginItems() })
        }
        return items
    }

    private static func turnOn() {
        UserDefaults.standard.set(false, forKey: "keepAliveOff")
        try? SMAppService.mainApp.unregister()
        if isAgent { install(); return }
        guard install() else {
            if needsApproval { return SMAppService.openSystemSettingsLoginItems() }
            return Dialog.show { message("Couldn't turn it on", "launchctl couldn't load \(plistURL.path)") }
        }
        // The agent's copy starts: this one makes way when it does (the handover)
    }

    /// Off loosens, so during lockdown it needs the unlock
    private static func turnOff() {
        Loosening.run(title: "Turn off automatic restart during lockdown?", action: "Turn off") {
            UserDefaults.standard.set(true, forKey: "keepAliveOff")
            // Still opens at login, as a plain login item
            try? SMAppService.mainApp.register()
            guard isAgent else { uninstall(); return }
            // Removing the agent stops this copy: a plain copy takes over first
            Model.shared.quitting()
            let config = NSWorkspace.OpenConfiguration()
            config.createsNewApplicationInstance = true
            NSWorkspace.shared.openApplication(at: Bundle.main.bundleURL, configuration: config) { _, _ in
                DispatchQueue.main.asyncAfter(deadline: .now() + 2) {
                    MainActor.assumeIsolated {
                        exiting = true
                        uninstall()
                    }
                }
            }
        }
    }

    private static func message(_ title: String, _ text: String) -> some View {
        Card {
            Title(text: title)
            Line(text: text)
            BoxButton(title: "OK") { Dialog.close() }.padding(.top, 18)
        }
    }
}
