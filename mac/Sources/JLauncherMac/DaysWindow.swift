import AppKit
import LockdownCore
import SwiftUI

/// The phone's day pages, the top card only: each stat with its pixel icon and its faces to click, a
/// day at a time. ‹ › (or ⌘[ ⌘], or a swipe) go back to the earliest day the phone sent; Today first.
@MainActor
final class DaysWindow: NSObject, NSWindowDelegate {
    static let shared = DaysWindow()

    private var window: NSWindow?
    let nav = DaysNav()

    func show(date: String? = nil) {
        if let date { nav.date = date }
        if window == nil {
            let w = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 460, height: 640),
                             styleMask: [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView],
                             backing: .buffered, defer: false)
            w.title = "Days"
            w.titlebarAppearsTransparent = true
            w.titleVisibility = .hidden
            w.appearance = NSAppearance(named: .darkAqua)
            w.backgroundColor = .black
            w.isReleasedWhenClosed = false
            w.minSize = NSSize(width: 380, height: 420)
            w.delegate = self
            w.contentView = NSHostingView(rootView: DaysRoot(nav: nav, stats: StatsModel.shared).environment(\.colorScheme, .dark))
            w.center()
            w.setFrameAutosaveName("Days")
            window = w
            StatsModel.shared.start()
            if date == nil { nav.date = nil }
        }
        NSApp.activate(ignoringOtherApps: true)
        window?.makeKeyAndOrderFront(nil)
    }

    func windowWillClose(_ notification: Notification) {
        StatsModel.shared.stop()
        window = nil
    }
}

/// Which day shows; nil is today
@MainActor
final class DaysNav: ObservableObject {
    @Published var date: String?
}

struct DaysRoot: View {
    @ObservedObject var nav: DaysNav
    @ObservedObject var stats: StatsModel

    var body: some View {
        let defs = stats.defs
        let cal = defs.map { Stats.calendar($0.check) } ?? Calendar.current
        let today = Stats.key(Date(), cal)
        let days = stats.days
        let list = Stats.dayList(days, today: today)
        let date = nav.date.map { min($0, today) } ?? today
        let previous: String? = date > (list.first ?? today) ? Stats.add(date, days: -1) : nil
        let next: String? = date < today ? Stats.add(date, days: 1) : nil
        ZStack {
            Color.black.ignoresSafeArea()
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    HStack(spacing: 8) {
                        Text(date == today ? "Today" : JournalStyle.titleText(date)).font(Style.title(26)).foregroundStyle(.white)
                        Spacer()
                        DayArrow(icon: "chevron.left", target: previous) { nav.date = $0 }.keyboardShortcut("[", modifiers: .command)
                        DayArrow(icon: "chevron.right", target: next) { nav.date = $0 == today ? nil : $0 }.keyboardShortcut("]", modifiers: .command)
                    }
                    .padding(.top, 34)
                    Text(date == today ? JournalStyle.titleText(date) : " ").font(.system(size: 12)).foregroundStyle(.white.opacity(0.55)).padding(.top, 2)
                    if !stats.linked {
                        Line(text: "Pair with the phone first").padding(.top, 24)
                    } else if let defs {
                        DayCard(date: date, defs: defs, day: days[date], set: { stat, face in stats.set(date, stat, face) })
                            .padding(.top, 16)
                        HStack(spacing: 10) {
                            Pill(title: "Journal") { JournalWindow.shared.show(date: date) }
                            if !stats.isDone(date) && date >= Stats.add(today, days: -1) {
                                Pill(title: "Daily check") { CheckWindow.shared.show(date: date, defs: defs) }
                            }
                            if date != today { Pill(title: "Today") { nav.date = nil } }
                        }
                        .padding(.top, 16)
                    } else {
                        Line(text: stats.error ?? "Loading…").padding(.top, 24)
                    }
                    if let error = stats.error, defs != nil {
                        Text(error).font(.system(size: 12)).foregroundStyle(Style.red).padding(.top, 10)
                    }
                }
                .padding(.horizontal, 24).padding(.bottom, 32)
            }
        }
        .frame(minWidth: 380, minHeight: 420)
        // A sideways swipe on the trackpad: the next or previous day
        .gesture(DragGesture(minimumDistance: 40).onEnded { g in
            guard abs(g.translation.width) > abs(g.translation.height) * 2 else { return }
            if g.translation.width > 0, let previous { nav.date = previous }
            if g.translation.width < 0, let next { nav.date = next == today ? nil : next }
        })
    }
}

struct DayArrow: View {
    let icon: String
    let target: String?
    let go: (String) -> Void
    var body: some View {
        Button {
            if let target { go(target) }
        } label: {
            Image(systemName: icon).font(.system(size: 14)).foregroundStyle(.white.opacity(target == nil ? 0.25 : 0.8))
                .frame(width: 30, height: 26).contentShape(Rectangle())
        }
        .buttonStyle(.plain).disabled(target == nil)
    }
}

/// The day page's top card: a row per stat, its icon and name, then its faces; the one set is bright
struct DayCard: View {
    let date: String
    let defs: StatDefs
    let day: StatDay?
    let set: (String, Int?) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            ForEach(defs.stats, id: \.id) { stat in
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 8) {
                        PixelIcon(grid: stat.grid, color: StatColors.color(stat)).frame(width: 15, height: 15)
                        Text(stat.name).font(.system(size: 14)).foregroundStyle(.white.opacity(0.85)).lineLimit(1)
                    }
                    FaceRow(stat: stat, selected: day?.face(stat.id)) { face in
                        // Clicking the face set clears it
                        set(stat.id, face == day?.face(stat.id) ? nil : face)
                    }
                }
            }
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 18).fill(Color.white.opacity(0.07)))
    }
}

/// A stat's faces, left to right as on the phone, with its labels under them
struct FaceRow: View {
    let stat: StatDef
    let selected: Int?
    var size: CGFloat = 30
    let pick: (Int) -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(Array(stat.faces.enumerated()), id: \.offset) { i, face in
                Button { pick(face) } label: {
                    VStack(spacing: 4) {
                        PixelFace(mood: face, color: StatColors.face(stat, face))
                            .frame(width: size, height: size)
                        if !stat.labels.isEmpty {
                            Text(i < stat.labels.count ? stat.labels[i] : "").font(.system(size: 10.5)).foregroundStyle(.white.opacity(0.6))
                                .lineLimit(1).truncationMode(.tail)
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .opacity(selected == nil || selected == face ? 1 : 0.3)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(stat.name + " " + (i < stat.labels.count && !stat.labels[i].isEmpty ? stat.labels[i] : String(i + 1)))
            }
        }
    }
}

/// The phone's colours for faces and icons
enum StatColors {
    static func color(_ stat: StatDef) -> Color {
        let (r, g, b) = stat.rgb
        return Color(red: r, green: g, blue: b)
    }

    /// Mood's colours for most stats; a medicine (counted from none) white for none, then purples
    static func face(_ stat: StatDef, _ face: Int) -> Color {
        if stat.medicine {
            let place = stat.faces.firstIndex(of: face) ?? 0
            if place == 0 { return Color.white.opacity(0.85) }
            let t = stat.faces.count > 2 ? Double(place - 1) / Double(stat.faces.count - 2) : 0.5
            return Color(red: 0.81 - 0.45 * t, green: 0.58 - 0.45 * t, blue: 0.85 - 0.3 * t)
        }
        return JournalStyle.moods[max(0, min(4, face))]
    }
}

/// An 11×11 pixel icon from the phone ("X" for a pixel)
struct PixelIcon: View {
    let grid: [String]
    let color: Color

    var body: some View {
        Canvas { context, size in
            let rows = grid.isEmpty ? ["XXX", "XXX", "XXX"] : grid
            let n = CGFloat(max(rows.count, rows.map(\.count).max() ?? 1))
            let cell = min(size.width, size.height) / n
            for (y, row) in rows.enumerated() {
                for (x, c) in row.enumerated() where c == "X" {
                    context.fill(Path(CGRect(x: CGFloat(x) * cell, y: CGFloat(y) * cell, width: cell, height: cell)), with: .color(color))
                }
            }
        }
    }
}
