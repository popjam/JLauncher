import AppKit
import LockdownCore

@MainActor
enum Guarding {
    nonisolated static let dir = FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/Application Support/JLauncher Lockdown")
    nonisolated static let pairingFile = dir.appendingPathComponent("pairing.json")
    private static let heldFile = dir.appendingPathComponent("held")
    private static let script = dir.appendingPathComponent("guard.sh")
    private static let app = dir.appendingPathComponent("app")
    private static let keepAlive = dir.appendingPathComponent("keepalive.plist")
    private static let plistURL = FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/LaunchAgents/\(GuardScript.label).plist")
    private static var target: String { "gui/\(getuid())/\(GuardScript.label)" }
    private static var lastCheck = Date.distantPast
    private static var started = false

    static func start() {
        started = true
        lastCheck = .distantPast
        tick(held: Model.shared.held)
    }

    static func tick(held: Bool) {
        guard started, KeepAlive.wanted, KeepAlive.isAgent else { return }
        let marked = FileManager.default.fileExists(atPath: heldFile.path)
        if held && !marked { try? Data().write(to: heldFile) }
        if !held && marked { try? FileManager.default.removeItem(at: heldFile) }
        guard Date().timeIntervalSince(lastCheck) >= 60 else { return }
        lastCheck = Date()
        let work = Work(bundle: Bundle.main.bundleURL, keepAlivePlist: KeepAlive.plist(), dir: dir, script: script, app: app, keepAlive: keepAlive,
                        plistURL: plistURL, keepAliveURL: KeepAlive.plistURL, target: target, domain: "gui/\(getuid())")
        DispatchQueue.global(qos: .utility).async { work.run() }
    }

    static func release() {
        try? FileManager.default.removeItem(at: heldFile)
    }

    nonisolated static func keep(_ pairing: Pairing) {
        guard let data = try? JSONEncoder().encode(pairing) else { return }
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        guard (try? data.write(to: pairingFile, options: .atomic)) != nil else { return }
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: pairingFile.path)
    }

    static func forgetPairing() {
        try? FileManager.default.removeItem(at: pairingFile)
        release()
    }

    private struct Work: Sendable {
        let bundle: URL
        let keepAlivePlist: Data?
        let dir: URL
        let script: URL
        let app: URL
        let keepAlive: URL
        let plistURL: URL
        let keepAliveURL: URL
        let target: String
        let domain: String

        func run() {
            let fm = FileManager.default
            try? fm.createDirectory(at: dir, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
            put(Data(GuardScript.text.utf8), at: script)
            if let keepAlivePlist {
                put(keepAlivePlist, at: keepAlive)
                if !fm.fileExists(atPath: keepAliveURL.path) { put(keepAlivePlist, at: keepAliveURL) }
            }
            copyApp()
            let dict: [String: Any] = [
                "Label": GuardScript.label,
                "ProgramArguments": ["/bin/zsh", "-f", script.path],
                "RunAtLoad": true,
                "StartInterval": GuardScript.every,
                "ProcessType": "Background",
                "LimitLoadToSessionType": "Aqua",
            ]
            guard let data = try? PropertyListSerialization.data(fromPropertyList: dict, format: .xml, options: 0) else { return }
            put(data, at: plistURL)
            if launchctl(["print", target]) != 0 {
                launchctl(["enable", target])
                launchctl(["bootstrap", domain, plistURL.path])
            }
        }

        private func put(_ data: Data, at url: URL) {
            if (try? Data(contentsOf: url)) == data { return }
            try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? data.write(to: url, options: .atomic)
        }

        private func copyApp() {
            let fm = FileManager.default
            let program = "Contents/MacOS/JLauncherMac"
            let mine = bundle.appendingPathComponent(program)
            guard fm.fileExists(atPath: mine.path), !fm.contentsEqual(atPath: mine.path, andPath: app.appendingPathComponent(program).path) else { return }
            let next = dir.appendingPathComponent("app.new")
            try? fm.removeItem(at: next)
            guard (try? fm.copyItem(at: bundle, to: next)) != nil else { return }
            try? fm.removeItem(at: app)
            try? fm.moveItem(at: next, to: app)
        }

        @discardableResult
        private func launchctl(_ args: [String]) -> Int32 {
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/bin/launchctl")
            p.arguments = args
            p.standardOutput = FileHandle.nullDevice
            p.standardError = FileHandle.nullDevice
            do { try p.run() } catch { return -1 }
            p.waitUntilExit()
            return p.terminationStatus
        }
    }
}
