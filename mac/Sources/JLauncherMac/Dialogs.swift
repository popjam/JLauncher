import AppKit
import LockdownCore
import SwiftUI

/// Centred popups in the phone's style: a black card with a light title.
@MainActor
enum Dialog {
    private static var window: NSWindow?

    static func show<V: View>(width: CGFloat = 380, @ViewBuilder _ content: () -> V) {
        close()
        let host = NSHostingView(rootView: content().frame(width: width).environment(\.colorScheme, .dark))
        let window = KeyWindow(contentRect: NSRect(origin: .zero, size: host.fittingSize), styleMask: [.borderless], backing: .buffered, defer: false)
        window.isOpaque = false
        window.backgroundColor = .clear
        window.hasShadow = true
        window.level = .floating
        window.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        window.isMovableByWindowBackground = true
        window.onEscape = { close() }
        window.contentView = host
        window.center()
        NSApp.activate(ignoringOtherApps: true)
        window.makeKeyAndOrderFront(nil)
        Self.window = window
    }

    /// Fits the window to its content after it changes size
    static func refit() {
        guard let window, let view = window.contentView else { return }
        let size = view.fittingSize
        var frame = window.frame
        frame.origin.y += frame.height - size.height
        frame.size = size
        window.setFrame(frame, display: true)
    }

    static func close() {
        window?.orderOut(nil)
        window = nil
    }
}

struct Title: View {
    let text: String
    var body: some View { Text(text).font(Style.title(22)).foregroundStyle(.white).padding(.bottom, 14) }
}

struct Line: View {
    let text: String
    var color = Style.faint
    var body: some View { Text(text).font(Style.line).foregroundStyle(color).fixedSize(horizontal: false, vertical: true) }
}

// --- Pairing ---

struct PairView: View {
    @State private var url = ""
    @State private var key = ""
    @State private var error: String?
    @State private var busy = false
    @State private var scanning = false
    @StateObject private var scanner = Scanner()

    var body: some View {
        Card {
            Title(text: "Pair with phone")
            Line(text: "On the phone: Lockdown › Devices › Mac").padding(.bottom, 12)
            if scanning {
                CameraPreview(session: scanner.session)
                    .frame(height: 250)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(Style.edge, lineWidth: 1))
                TextButton(title: "Cancel") { stopScanning() }
            } else {
                BoxButton(title: "Scan QR code", enabled: !busy, action: scan).padding(.bottom, 12)
                BoxField(placeholder: "Server", text: $url).padding(.bottom, 8)
                BoxField(placeholder: "Pairing code", text: $key, onSubmit: pair)
                if let error { Line(text: error, color: Style.red).padding(.top, 10) }
                BoxButton(title: busy ? "Checking…" : "Pair", enabled: !busy, action: pair).padding(.top, 18)
                TextButton(title: "Cancel") { Dialog.close() }
            }
        }
        // The phone's Copy gives the whole link: pasted into either field, it fills both
        .onChange(of: url) { _, new in takeLink(new) }
        .onChange(of: key) { _, new in takeLink(new) }
        .onDisappear { scanner.stop() }
    }

    private func takeLink(_ text: String) {
        guard let link = PairingLink.read(text) else { return }
        fill(link.url, link.key)
    }

    private func fill(_ newURL: String, _ newKey: String) {
        url = newURL
        key = newKey
        if Firebase.validURL(newURL) && Firebase.validKey(newKey) { pair() } else if error != nil { error = nil; refit() }
    }

    /// After SwiftUI has laid out the change
    private func refit() { DispatchQueue.main.async { Dialog.refit() } }

    private func scan() {
        error = nil
        scanning = true
        refit()
        scanner.start(onLink: { u, k in
            scanning = false
            refit()
            fill(u, k)
        }, done: { problem in
            guard let problem else { return }
            scanning = false
            error = problem == .denied ? "Camera access is off in System Settings › Privacy" : "No camera found"
            refit()
        })
    }

    private func stopScanning() {
        scanner.stop()
        scanning = false
        refit()
    }

    private func pair() {
        guard !busy else { return }
        let url = url.trimmingCharacters(in: .whitespacesAndNewlines)
        let key = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard Firebase.validURL(url) else { error = "Not a server address"; refit(); return }
        guard Firebase.validKey(key) else { error = "The pairing code is 40 letters and numbers"; refit(); return }
        error = nil
        busy = true
        refit()
        Task {
            let problem = await Model.shared.pair(url: url, key: key)
            busy = false
            if let problem { error = problem; refit() } else { Dialog.close() }
        }
    }
}

// --- Unlocking ---

@MainActor
enum Unlocking {
    static func run(title: String, action: String, challenge: Challenge? = nil, then done: @escaping () -> Void) {
        let model = Model.shared
        let c = challenge ?? model.challenge
        let then = {
            guard (challenge == nil ? model.challenge : model.breaks.challenge) == c else { return never() }
            done()
        }
        switch c.type {
        case .nothing:
            Dialog.show { ConfirmView(title: title, action: action, then: then) }
        case .password where !model.state.passwordHash.isEmpty:
            Dialog.show { PasswordView(title: title, action: action, then: then) }
        case .password:
            Dialog.show { ConfirmView(title: title, action: action, then: then) }
        case .wait:
            switch model.wait {
            case .ready: then()
            case .none, .waiting: Dialog.show { WaitView(then: then) }
            }
        case .hold:
            Dialog.show { HoldView(title: title, seconds: max(1, c.amount), then: then) }
        case .taps:
            Dialog.show { TapsView(title: title, count: max(1, c.amount), then: then) }
        case .phrase:
            Dialog.show(width: 440) { TypeView(title: title, texts: Array(repeating: model.phrase, count: max(1, c.amount)), ignoreSpaces: false, then: then) }
        case .random:
            Dialog.show(width: 440) { TypeView(title: title, texts: [Challenge.randomText(max(1, c.amount))], ignoreSpaces: true, then: then) }
        case .never: never()
        }
    }

    private static func never() {
        Dialog.show {
            Card {
                Title(text: "Can't be ended early")
                BoxButton(title: "OK") { Dialog.close() }
            }
        }
    }
}

struct ConfirmView: View {
    let title: String
    let action: String
    let then: () -> Void
    var body: some View {
        Card {
            Title(text: title)
            BoxButton(title: action) { Dialog.close(); then() }.padding(.top, 4)
            TextButton(title: "Cancel") { Dialog.close() }
        }
    }
}

struct PasswordView: View {
    let title: String
    let action: String
    let then: () -> Void
    @State private var password = ""
    @State private var wrong = false

    var body: some View {
        Card {
            Title(text: title)
            BoxField(placeholder: "Password", text: $password, secure: true, onSubmit: check)
            if wrong { Line(text: "Wrong password", color: Style.red).padding(.top, 10) }
            BoxButton(title: action, action: check).padding(.top, 18)
            TextButton(title: "Cancel") { Dialog.close() }
        }
    }

    private func check() {
        if Model.shared.checkPassword(password) { Dialog.close(); then() }
        else { wrong = true; password = ""; Dialog.refit() }
    }
}

/// A countdown that has to stay in front; leaving it starts it again.
struct HoldView: View {
    let title: String
    let seconds: Int
    let then: () -> Void
    @State private var left: Int = 0
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        Card {
            Title(text: title)
            Line(text: "Keep this window open. Leaving resets the countdown.")
            Text(Format.clock(Ms(left) * 1000)).font(.system(size: 40, weight: .light)).foregroundStyle(.white)
                .frame(maxWidth: .infinity).padding(.vertical, 14)
            BoxButton(title: "Next", enabled: left <= 0) { Dialog.close(); then() }
            TextButton(title: "Cancel") { Dialog.close() }
        }
        .onAppear { left = seconds }
        .onReceive(timer) { _ in
            // Only while this is the window in front
            if NSApp.isActive && NSApp.keyWindow is KeyWindow { if left > 0 { left -= 1 } } else { left = seconds }
        }
    }
}

struct RealClicks: NSViewRepresentable {
    let click: () -> Void

    func makeNSView(context: Context) -> ClickView { ClickView() }
    func updateNSView(_ view: ClickView, context: Context) { view.click = click }

    final class ClickView: NSView {
        var click: () -> Void = {}
        private var clicks = TapGuard()

        override func hitTest(_ point: NSPoint) -> NSView? {
            let p = convert(point, from: superview)
            return hypot(p.x - bounds.midX, p.y - bounds.midY) <= bounds.width / 2 ? self : nil
        }

        override func mouseDown(with event: NSEvent) {
            let source = event.cgEvent?.getIntegerValueField(.eventSourceUnixProcessID) ?? 1
            if clicks.counts(at: Ms(event.timestamp * 1000), source: source) { click() }
        }

        override func isAccessibilityElement() -> Bool { false }
    }
}

struct TapsView: View {
    let title: String
    let count: Int
    let then: () -> Void
    @State private var done = 0

    var body: some View {
        Card {
            Title(text: title)
            Text("\(count - done) left").font(.system(size: 20, weight: .light)).foregroundStyle(.white).frame(maxWidth: .infinity)
            Text("Tap").font(.system(size: 20, weight: .light)).foregroundStyle(.white)
                .frame(width: 130, height: 130)
                .overlay(Circle().strokeBorder(Style.edge, lineWidth: 1.5))
                .overlay(RealClicks {
                    guard done < count else { return }
                    done += 1
                    if done >= count { Dialog.close(); then() }
                })
            .frame(maxWidth: .infinity).padding(.vertical, 14)
            TextButton(title: "Cancel") { Dialog.close() }
        }
    }
}

/// Each of `texts` typed out in turn, exactly; pasting doesn't count.
struct TypeView: View {
    let title: String
    let texts: [String]
    let ignoreSpaces: Bool
    let then: () -> Void
    @State private var index = 0
    @State private var typed = ""
    @State private var wrong = false

    var body: some View {
        Card {
            Title(text: title)
            Text(texts[min(index, texts.count - 1)]).font(.system(size: 15)).foregroundStyle(.white)
                .fixedSize(horizontal: false, vertical: true).padding(.bottom, 8)
            if texts.count > 1 { Line(text: "\(index + 1) of \(texts.count)").padding(.bottom, 8) }
            BoxField(placeholder: "Type it here", text: $typed, onSubmit: check)
                .onChange(of: typed) { old, new in
                    // A jump of many characters at once is a paste
                    if new.count - old.count > 3 { typed = old }
                }
            if wrong { Line(text: "Doesn't match", color: Style.red).padding(.top, 10) }
            BoxButton(title: "OK", action: check).padding(.top, 18)
            TextButton(title: "Cancel") { Dialog.close() }
        }
    }

    private func check() {
        guard Challenge.matches(typed, texts[index], ignoreSpaces: ignoreSpaces) else { wrong = true; Dialog.refit(); return }
        wrong = false
        typed = ""
        index += 1
        if index >= texts.count { Dialog.close(); then() } else { Dialog.refit() }
    }
}

struct WaitView: View {
    @ObservedObject private var model = Model.shared
    let then: () -> Void

    var body: some View {
        Card {
            switch model.wait {
            case .none:
                Title(text: "Wait to unlock")
                Line(text: "Lockdown unlocks in \(Format.duration(Ms(model.challenge.amount) * 60_000)), for 10m")
                BoxButton(title: "Start") { model.startWait(); Dialog.close() }.padding(.top, 18)
                TextButton(title: "Cancel") { Dialog.close() }
            case .waiting(let left):
                Title(text: "Unlocks in \(Format.duration(left))")
                BoxButton(title: "OK") { Dialog.close() }.padding(.top, 4)
                TextButton(title: "Stop waiting") { model.cancelWait(); Dialog.close() }
            case .ready:
                Title(text: "Unlocked")
                BoxButton(title: "Next") { Dialog.close(); then() }.padding(.top, 4)
                TextButton(title: "Cancel") { Dialog.close() }
            }
        }
    }
}

// --- What's blocked ---

/// One opening of Apps and websites, from the menu until it's closed: what was made stricter in it
/// (free to undo while lockdown hasn't turned on since), and what was blocked when it opened. It lasts
/// while the window is shown again after an unlock; the next opening from the menu starts a new one.
@MainActor
enum ItemsSession {
    private(set) static var fresh = FreshBlocks(lockdownOn: false)
    static var firstBlocked: Set<String>?

    /// Opens Apps and websites from the menu: a new opening
    static func open() {
        fresh = FreshBlocks(lockdownOn: Model.shared.status.on || Model.shared.phone?.phoneOn == true)
        firstBlocked = Set(Model.shared.items.values.filter(\.blocked).map(\.id))
        show()
    }

    /// Shows the window again in the same opening (after an unlock)
    static func show() { Dialog.show(width: 520) { ItemsView() } }

    static func changed(_ key: String, from old: BlockItems.State, to new: BlockItems.State) { fresh.changed(key, from: old, to: new) }

    static func lockdown(on: Bool) { fresh.lockdown(on: on) }
}

/// Apps and websites: every site on the list and every app on the Mac and the phone, each with a button
/// for each device, filled where it's blocked. Blocking is done straight away; unblocking during lockdown
/// goes through Loosening (the unlock, then 5 minutes' grace), unless it was blocked in this opening of
/// the window and lockdown hasn't turned on since (ItemsSession).
struct ItemsView: View {
    @ObservedObject private var model = Model.shared
    @State private var search = ""
    /// What was blocked when the window opened, which goes first; kept so rows don't move while they're changed
    private var firstBlocked: Set<String>? { ItemsSession.firstBlocked }
    private let macApps = InstalledApps.list()

    private struct Row: Identifiable {
        let id: String
        let kind: BlockItem.Kind
        let name: String
        let pkg: String?
        let bundle: String?
        let tvName: String?
        let item: BlockItem?
        let icon: NSImage?

        func with(pkg: String? = nil, bundle: String? = nil, icon: NSImage? = nil) -> Row {
            Row(id: id, kind: kind, name: name, pkg: self.pkg ?? pkg, bundle: self.bundle ?? bundle, tvName: tvName, item: item, icon: self.icon ?? icon)
        }
    }

    private var allRows: [Row] {
        var rows: [String: Row] = [:]
        // What's blocked, and what was when the window opened, so a site turned off everywhere stays until it's closed
        for item in model.items.values where item.blocked || (firstBlocked?.contains(item.id) ?? false) {
            rows[item.id] = Row(id: item.id, kind: item.kind, name: item.name, pkg: item.pkg, bundle: item.bundle, tvName: item.tvName, item: item,
                                icon: item.bundle.flatMap { b in macApps.first { $0.id == b }?.icon })
        }
        for app in macApps {
            let id = BlockItem.id(.app, app.name)
            rows[id] = rows[id]?.with(bundle: app.id, icon: app.icon)
                ?? Row(id: id, kind: .app, name: app.name, pkg: nil, bundle: app.id, tvName: nil, item: model.items[id], icon: app.icon)
        }
        for (pkg, name) in model.phoneApps {
            let id = BlockItem.id(.app, name)
            rows[id] = rows[id]?.with(pkg: pkg) ?? Row(id: id, kind: .app, name: name, pkg: pkg, bundle: nil, tvName: nil, item: model.items[id], icon: nil)
        }
        return Array(rows.values)
    }

    private var rows: [Row] {
        let first = firstBlocked ?? []
        return allRows.filter { row in matchesSearch(row.name) && BlockDevice.allCases.contains { can(row, $0) } }.sorted { a, b in
            let ka = (first.contains(a.id) ? 0 : 1, a.kind == .site ? 0 : 1, a.name.lowercased())
            let kb = (first.contains(b.id) ? 0 : 1, b.kind == .site ? 0 : 1, b.name.lowercased())
            return ka < kb
        }
    }

    private func matchesSearch(_ name: String) -> Bool { search.isEmpty || name.localizedCaseInsensitiveContains(search) }

    /// How it's blocked on a device now: off, blocked or hardcore
    private func state(_ row: Row, _ device: BlockDevice) -> BlockItems.State { BlockItems.state(model.items[row.id], device) }

    /// Whether it can be blocked on a device: sites on the phone and the Mac, apps where they are; a phone
    /// app with a website (Instagram) on the Mac too, which blocks its website there. Sites can't be on the TV.
    private func can(_ row: Row, _ device: BlockDevice) -> Bool {
        let site = row.kind == .site
        switch device {
        case .phone: return site || row.pkg != nil
        case .mac: return site || row.bundle != nil || !(row.pkg.flatMap { Sites.appSites[$0] } ?? []).isEmpty
        case .tv: return !site && row.tvName != nil
        }
    }

    /// Whether a device can be changed from here: the Mac always, the others once the phone is paired
    private func usable(_ row: Row, _ device: BlockDevice) -> Bool { can(row, device) && (device == .mac || model.paired) }

    var body: some View {
        Card {
            Title(text: "Apps and websites")
            BoxField(placeholder: "Search apps, or type a site and press Return", text: $search, onSubmit: addSite).padding(.bottom, 8)
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(rows) { row in
                        HStack(spacing: 6) {
                            if let icon = row.icon { Image(nsImage: icon).resizable().frame(width: 20, height: 20) }
                            else { Image(systemName: row.kind == .site ? "globe" : "iphone").frame(width: 20, height: 20).foregroundStyle(Style.faint) }
                            Text(row.name).font(.system(size: 15)).foregroundStyle(.white).lineLimit(1).padding(.leading, 4)
                            Spacer()
                            ForEach(BlockDevice.allCases, id: \.self) { device in
                                DevicePill(label: device.rawValue, state: can(row, device) ? state(row, device) : .off, usable: usable(row, device),
                                           tap: { tap(row, device) }, hold: { hold(row, device) })
                            }
                        }
                        .padding(.vertical, 7)
                        Divider().overlay(Color.white.opacity(0.12))
                    }
                }
            }
            .frame(height: 380)
            BoxButton(title: "Close") { Dialog.close() }.padding(.top, 14)
        }
        .onAppear {
            model.loadPhoneApps()
            if ItemsSession.firstBlocked == nil { ItemsSession.firstBlocked = Set(model.items.values.filter(\.blocked).map(\.id)) }
        }
    }

    /// A click: blocks it on the device, or unblocks it
    private func tap(_ row: Row, _ device: BlockDevice) {
        setState(row, device, state(row, device) == .off ? .on : .off)
    }

    /// A long press or Hardcore: makes it hardcore on the device (blocked even on breaks), or back to only blocked
    private func hold(_ row: Row, _ device: BlockDevice) {
        setState(row, device, state(row, device) == .hard ? .on : .hard)
    }

    /// Anything stricter is done straight away; anything looser goes through Loosening (as on the phone),
    /// unless it undoes what was made stricter in this opening of the window since lockdown last turned on
    private func setState(_ row: Row, _ device: BlockDevice, _ new: BlockItems.State) {
        let old = state(row, device)
        guard old != new else { return }
        let key = FreshBlocks.key(row.id, device.rawValue)
        let change = {
            Model.shared.setState(kind: row.kind, name: row.name, device: device, state: new, pkg: row.pkg, bundle: row.bundle, tvName: row.tvName)
            ItemsSession.changed(key, from: old, to: new)
        }
        guard LoosenRule.needsGate(old: old, new: new, freeHere: ItemsSession.fresh.free(key, to: new)) else { return change() }
        let title = new == .off ? "Unblock \(row.name) on the \(device.rawValue)?" : "Allow \(row.name) on breaks on \(device.rawValue)?"
        Loosening.run(title: title, action: new == .off ? "Unblock" : "OK", after: { ItemsSession.show() }) {
            change()
        }
    }

    private func addSite() {
        guard let host = Sites.host(search) else { return }
        let id = BlockItem.id(.site, host)
        let before = BlockDevice.allCases.map { BlockItems.state(model.items[id], $0) }
        model.block(kind: .site, name: host, on: true)
        for (device, old) in zip(BlockDevice.allCases, before) {
            ItemsSession.changed(FreshBlocks.key(id, device.rawValue), from: old, to: BlockItems.state(model.items[id], device))
        }
        if ItemsSession.firstBlocked != nil { ItemsSession.firstBlocked?.insert(id) }
        search = ""
    }
}

/// A device's button on an item: outlined when off, the accent when blocked, red when hardcore, greyed
/// when it can't be used. Click blocks or unblocks; a long press, or Hardcore from its menu, makes it hardcore.
struct DevicePill: View {
    let label: String
    let state: BlockItems.State
    let usable: Bool
    let tap: () -> Void
    let hold: () -> Void

    private var fill: Color? {
        switch state {
        case .off: return nil
        case .on: return Style.accent
        case .hard: return Style.red
        }
    }

    private var ink: Color {
        switch state {
        case .off: return Color.white.opacity(0.8)
        case .on: return Color.black
        case .hard: return Color.white
        }
    }

    var body: some View {
        Text(label).font(.system(size: 12.5))
            .foregroundStyle(ink)
            .frame(width: 58, height: 24)
            .background(Capsule().fill(fill ?? Color.clear))
            .overlay(Capsule().strokeBorder(fill == nil ? Color.white.opacity(0.4) : Color.clear, lineWidth: 1))
            .contentShape(Capsule())
            .opacity(usable ? 1 : 0.28)
            .onTapGesture { if usable { tap() } }
            .onLongPressGesture(minimumDuration: 0.5) { if usable { hold() } }
            .contextMenu {
                if usable {
                    Toggle("Block on breaks", isOn: Binding(get: { state == .hard }, set: { _ in hold() }))
                }
            }
            .accessibilityElement()
            .accessibilityLabel(label + (state == .hard ? ", blocked on breaks" : state == .on ? ", blocked" : ""))
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { if usable { tap() } }
            .accessibilityAction(named: "Block on breaks") { if usable { hold() } }
    }
}

struct InstalledApp: Identifiable {
    let id: String
    let name: String
    let icon: NSImage
}

enum InstalledApps {
    static func list() -> [InstalledApp] {
        let fm = FileManager.default
        let dirs = ["/Applications", "/Applications/Utilities", "/System/Applications", "/System/Applications/Utilities",
                    NSHomeDirectory() + "/Applications"]
        var seen = Set<String>()
        var apps: [InstalledApp] = []
        for dir in dirs {
            for name in (try? fm.contentsOfDirectory(atPath: dir)) ?? [] where name.hasSuffix(".app") {
                let path = dir + "/" + name
                guard let bundle = Bundle(path: path), let id = bundle.bundleIdentifier,
                      !Blocker.protected.contains(id), seen.insert(id).inserted else { continue }
                apps.append(InstalledApp(id: id, name: fm.displayName(atPath: path).replacingOccurrences(of: ".app", with: ""),
                                         icon: NSWorkspace.shared.icon(forFile: path)))
            }
        }
        // Running apps installed elsewhere
        for app in NSWorkspace.shared.runningApplications where app.activationPolicy == .regular {
            guard let id = app.bundleIdentifier, !Blocker.protected.contains(id), seen.insert(id).inserted else { continue }
            apps.append(InstalledApp(id: id, name: app.localizedName ?? id, icon: app.icon ?? NSImage()))
        }
        return apps
    }
}
