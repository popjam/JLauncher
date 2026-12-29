import AppKit
import SwiftUI

/// The Update menu item: runs mac/update.sh from the repo the app was built from, which pulls the
/// latest version and, if it's newer, builds and reopens the app (this copy is replaced and quits).
/// Says so if it's already up to date or the update fails.
@MainActor
enum Updater {
    private static var running = false

    static var repo: String? { Bundle.main.object(forInfoDictionaryKey: "JLauncherRepo") as? String }
    static var commit: String { Bundle.main.object(forInfoDictionaryKey: "JLauncherCommit") as? String ?? "unknown" }
    static let log = NSHomeDirectory() + "/Library/Logs/JLauncher Lockdown update.log"

    static func menuItem(action: (String, @escaping () -> Void) -> NSMenuItem) -> NSMenuItem {
        let item = action(running ? "Updating…" : "Update (version \(commit))") { run() }
        item.isEnabled = !running && repo != nil && !Model.shared.held
        return item
    }

    static func run() {
        guard !running, !Model.shared.held, let repo else { return }
        let script = repo + "/mac/update.sh"
        guard FileManager.default.fileExists(atPath: script) else {
            return Dialog.show { message("Can't update", "update.sh isn't in \(repo). Pull the repo and run ./mac/build.sh once.") }
        }
        running = true
        FileManager.default.createFile(atPath: log, contents: nil)
        // Its stopping while it's replaced isn't reported to the phone
        Model.shared.updating()
        // A login shell, so git and swift are found as in Terminal. In a process group of its own: build.sh
        // stops the LaunchAgent, and launchd then stops everything in this copy's group, which would
        // stop the update half way.
        guard let pid = spawn(["/bin/zsh", "-l", script], log: log) else {
            running = false
            return Dialog.show { message("Update failed", "Couldn't start update.sh") }
        }
        let source = DispatchSource.makeProcessSource(identifier: pid, eventMask: .exit, queue: .main)
        source.setEventHandler {
            var status: Int32 = 0
            waitpid(pid, &status, 0)
            source.cancel()
            let code = (status & 0x7f) == 0 ? (status >> 8) & 0xff : 1
            MainActor.assumeIsolated { finished(code) }
        }
        source.resume()
        watch = source
    }

    private static var watch: DispatchSourceProcess?

    /// Starts `args` with its output going to `log`, in a new process group
    private static func spawn(_ args: [String], log: String) -> pid_t? {
        var attr: posix_spawnattr_t?
        posix_spawnattr_init(&attr)
        defer { posix_spawnattr_destroy(&attr) }
        posix_spawnattr_setflags(&attr, Int16(POSIX_SPAWN_SETPGROUP))
        posix_spawnattr_setpgroup(&attr, 0)
        var files: posix_spawn_file_actions_t?
        posix_spawn_file_actions_init(&files)
        defer { posix_spawn_file_actions_destroy(&files) }
        posix_spawn_file_actions_addopen(&files, 1, log, O_WRONLY | O_APPEND | O_CREAT, 0o644)
        posix_spawn_file_actions_adddup2(&files, 1, 2)
        posix_spawn_file_actions_addopen(&files, 0, "/dev/null", O_RDONLY, 0)
        let argv = args.map { strdup($0) } + [nil]
        defer { argv.forEach { free($0) } }
        let envp = ProcessInfo.processInfo.environment.map { strdup("\($0.key)=\($0.value)") } + [nil]
        defer { envp.forEach { free($0) } }
        var pid: pid_t = 0
        let result = posix_spawn(&pid, args[0], &files, &attr, argv, envp)
        return result == 0 ? pid : nil
    }

    /// Only reached when this copy wasn't replaced: already up to date, or something went wrong
    private static func finished(_ status: Int32) {
        running = false
        if status == 10 { return Dialog.show { message("Up to date", "Version \(commit) is the latest") } }
        if status == 0 { return }
        let tail = ((try? String(contentsOfFile: log, encoding: .utf8)) ?? "").split(separator: "\n").suffix(8).joined(separator: "\n")
        Dialog.show(width: 460) { message("Update failed", tail.isEmpty ? "See \(log)" : tail) }
    }

    private static func message(_ title: String, _ text: String) -> some View {
        Card {
            Title(text: title)
            Line(text: text)
            BoxButton(title: "OK") { Dialog.close() }.padding(.top, 18)
        }
    }
}
