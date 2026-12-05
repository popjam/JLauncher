import AppKit
import LockdownCore
import ServiceManagement
import SwiftUI

/// Keeps the app running: it runs as a per-user LaunchAgent (Contents/Library/LaunchAgents, made by
/// build.sh) with KeepAlive, so launchd starts it again within seconds if it's killed; and while
/// lockdown is on it ignores SIGTERM (a plain `kill`). The agent also opens it at login, in place of the
/// old login item. Quitting from the menu (after the unlock during lockdown) exits cleanly, which launchd
/// leaves alone. An admin can still remove the agent; only a root daemon (Developer ID) can't be.
///
/// A copy opened by hand or by an update registers the agent and quits, so the agent's copy is the one
/// that runs. If macOS wants the agent approved first (System Settings › Login Items), the opened copy
/// carries on as before until it is, and quits when the agent's copy starts.
@MainActor
enum KeepAlive {
    static let label = "com.popjam.jlauncher.mac.agent"
    private static let handover = Notification.Name("com.popjam.jlauncher.mac.handover")

    static var service: SMAppService { SMAppService.agent(plistName: label + ".plist") }

    /// Whether this copy was started by the agent (its plist sets JL_AGENT)
    static var isAgent: Bool { ProcessInfo.processInfo.environment["JL_AGENT"] == "1" }

    /// The setting: on unless turned off from the menu
    static var wanted: Bool { !UserDefaults.standard.bool(forKey: "keepAliveOff") }

    static var status: SMAppService.Status { service.status }

    /// Quitting without the unlock: handing over to the agent's copy, or the Mac shutting down
    static var exiting = false
    private static var signals: DispatchSourceSignal?

    /// At launch, before anything shows. False when this copy should quit for the agent's.
    static func launch() -> Bool {
        watchSignals()
        guard wanted else { return true }
        // The agent opens it at login now
        if SMAppService.mainApp.status == .enabled { try? SMAppService.mainApp.unregister() }
        if isAgent {
            // Copies opened before the agent was approved make way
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
        if othersRunning && status == .enabled { return false }
        // Registered again each time, so it follows the app when it's rebuilt or moved
        try? service.unregister()
        do { try service.register() } catch { return true }
        // The agent starts its copy at once (RunAtLoad)
        return status != .enabled
    }

    private static var othersRunning: Bool {
        NSRunningApplication.runningApplications(withBundleIdentifier: Bundle.main.bundleIdentifier ?? "com.popjam.jlauncher.mac")
            .contains { $0.processIdentifier != ProcessInfo.processInfo.processIdentifier }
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
        let on = wanted && (status == .enabled || status == .requiresApproval)
        let item = Menus.action("Open at login, restart if stopped", ticked: on) { on ? turnOff() : turnOn() }
        item.toolTip = "Starts at login and starts again within seconds if it's quit any other way than from this menu"
        items.append(item)
        if wanted && status == .requiresApproval {
            items.append(Menus.action("Allow in Login Items…") { SMAppService.openSystemSettingsLoginItems() })
        }
        return items
    }

    private static func turnOn() {
        UserDefaults.standard.set(false, forKey: "keepAliveOff")
        try? SMAppService.mainApp.unregister()
        do { try service.register() } catch {
            return Dialog.show { message("Couldn't turn it on", error.localizedDescription) }
        }
        if status == .requiresApproval { return SMAppService.openSystemSettingsLoginItems() }
        // The agent's copy has started: this one makes way
        if !isAgent {
            exiting = true
            Model.shared.quitting()
            NSApp.terminate(nil)
        }
    }

    /// Off loosens, so during lockdown it needs the unlock
    private static func turnOff() {
        Loosening.run(title: "Stop restarting during lockdown?", action: "Turn off") {
            UserDefaults.standard.set(true, forKey: "keepAliveOff")
            // Still opens at login, as a plain login item
            try? SMAppService.mainApp.register()
            guard isAgent else { try? service.unregister(); return }
            // Removing the agent stops this copy: a plain copy takes over first
            Model.shared.quitting()
            let config = NSWorkspace.OpenConfiguration()
            config.createsNewApplicationInstance = true
            NSWorkspace.shared.openApplication(at: Bundle.main.bundleURL, configuration: config) { _, _ in
                DispatchQueue.main.asyncAfter(deadline: .now() + 2) {
                    MainActor.assumeIsolated {
                        exiting = true
                        try? service.unregister()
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
