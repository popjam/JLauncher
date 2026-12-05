import AppKit
import LockdownCore
import SwiftUI

/// The phone's daily check on the Mac: the faces for the mood and each daily stat in turn (‹ ›), the
/// supplements question when the phone asks it that day, a thoughts box and Confirm, in the Mac's
/// dialog style at the bottom centre of the screen. Confirm sends it to the phone (StatsModel); ✕ or
/// Esc puts it off for half an hour, keeping what was typed.
@MainActor
final class CheckWindow {
    static let shared = CheckWindow()

    private var window: KeyWindow?
    private var date: String?
    /// Thoughts typed before it was put off, by date
    var drafts: [String: String] = [:]

    var showing: Bool { window != nil }

    func show(date: String, defs: StatDefs) {
        if showing && self.date == date { window?.makeKeyAndOrderFront(nil); return }
        close()
        self.date = date
        CheckDraft.current = drafts[date] ?? ""
        StatsModel.shared.start()
        let model = StatsModel.shared
        let cal = Stats.calendar(defs.check)
        let today = Stats.key(Date(), cal)
        let view = CheckView(date: date, isToday: date == today, defs: defs, day: model.days[date], draft: drafts[date] ?? "") { [weak self] result, typed in
            if let result { model.complete(result); self?.drafts[date] = nil } else { self?.drafts[date] = typed; model.snooze() }
            self?.close()
        }
        let host = NSHostingView(rootView: view.frame(width: 420).environment(\.colorScheme, .dark))
        let w = KeyWindow(contentRect: NSRect(origin: .zero, size: host.fittingSize), styleMask: [.borderless], backing: .buffered, defer: false)
        w.isOpaque = false
        w.backgroundColor = .clear
        w.hasShadow = true
        w.level = .floating
        w.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        w.isMovableByWindowBackground = true
        w.onEscape = { [weak self] in
            self?.drafts[date] = CheckDraft.current
            model.snooze()
            self?.close()
        }
        w.contentView = host
        place(w)
        NSApp.activate(ignoringOtherApps: true)
        w.makeKeyAndOrderFront(nil)
        window = w
    }

    /// At the bottom centre of the screen with the mouse, 12 points up
    private func place(_ w: NSWindow) {
        let screen = NSScreen.screens.first { NSMouseInRect(NSEvent.mouseLocation, $0.frame, false) } ?? NSScreen.main
        guard let area = screen?.visibleFrame else { return w.center() }
        let size = w.frame.size
        w.setFrameOrigin(NSPoint(x: area.midX - size.width / 2, y: area.minY + 12))
    }

    /// Fits the window to its content after it changes size, keeping its bottom
    func refit() {
        guard let w = window, let view = w.contentView else { return }
        var frame = w.frame
        frame.size = view.fittingSize
        w.setFrame(frame, display: true)
    }

    func close() {
        guard window != nil else { return }
        window?.orderOut(nil)
        window = nil
        date = nil
        StatsModel.shared.stop()
    }
}

/// The thoughts typed in the open check, for putting it off with Esc
enum CheckDraft {
    static var current = ""
}

struct CheckView: View {
    let date: String
    let isToday: Bool
    let defs: StatDefs
    let day: StatDay?
    let draft: String
    let done: (CheckDone?, String) -> Void

    @State private var answers: [String: Int] = [:]
    @State private var index = 0
    @State private var note = ""
    @State private var advance: Task<Void, Never>?

    private var steps: [StatDef] { Stats.steps(defs, day: day) }

    var body: some View {
        let steps = steps
        let step = steps[min(index, steps.count - 1)]
        Card {
            HStack(alignment: .top) {
                Text(title(step, steps)).font(Style.title(22)).foregroundStyle(.white)
                Spacer()
                Button { done(nil, note) } label: {
                    Image(systemName: "xmark").font(.system(size: 13)).foregroundStyle(.white.opacity(0.7)).frame(width: 26, height: 26).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            .padding(.bottom, 12)
            if steps.count > 1 {
                HStack {
                    StepArrow(icon: "chevron.left") { move(-1) }
                    Spacer()
                    HStack(spacing: 6) {
                        PixelIcon(grid: step.grid, color: StatColors.color(step)).frame(width: 13, height: 13)
                        Text(step.name).font(.system(size: 14)).foregroundStyle(.white.opacity(0.85))
                    }
                    Spacer()
                    StepArrow(icon: "chevron.right") { move(1) }
                }
                .padding(.bottom, 8)
            }
            FaceRow(stat: step, selected: answers[step.id], size: 38) { face in pick(step, face) }
                .padding(.bottom, 14)
            ZStack(alignment: .topLeading) {
                if note.isEmpty {
                    Text("Thoughts").font(.system(size: 15)).foregroundStyle(.white.opacity(0.4)).padding(.leading, 5).padding(.top, 1).allowsHitTesting(false)
                }
                TextEditor(text: $note)
                    .font(.system(size: 15)).foregroundStyle(.white)
                    .scrollContentBackground(.hidden).background(Color.clear)
                    .frame(height: 84)
            }
            .padding(10)
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(Style.edge, lineWidth: 1))
            BoxButton(title: "Confirm", enabled: steps.allSatisfy { answers[$0.id] != nil }) { confirm() }.padding(.top, 14)
        }
        .onAppear {
            note = draft
            for s in steps { if let f = day?.face(s.id) { answers[s.id] = f } }
            if let sc = day?.supChanged { answers[Stats.supplements] = sc ? 0 : 4 }
            index = steps.firstIndex { answers[$0.id] == nil } ?? 0
        }
        .onChange(of: note) { _, now in CheckDraft.current = now }
    }

    private func title(_ step: StatDef, _ steps: [StatDef]) -> String {
        if !step.question.isEmpty { return step.question }
        if !isToday { return "How was yesterday?" }
        return steps.count > 1 ? "How was today?" : "How are you feeling?"
    }

    private func move(_ by: Int) {
        let n = steps.count
        index = ((index + by) % n + n) % n
    }

    /// Picks a face, then moves on to the next one not answered
    private func pick(_ step: StatDef, _ face: Int) {
        answers[step.id] = face
        advance?.cancel()
        let list = steps
        guard let next = (1...list.count).map({ (index + $0) % list.count }).first(where: { answers[list[$0].id] == nil }) else { return }
        advance = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 250_000_000)
            if !Task.isCancelled && steps[min(index, steps.count - 1)].id == step.id { index = next }
        }
    }

    private func confirm() {
        guard let result = Stats.result(steps, answers: answers, date: date, note: note, at: Date().ms) else { return }
        done(result, note)
    }
}

struct StepArrow: View {
    let icon: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 13)).foregroundStyle(.white.opacity(0.75)).frame(width: 30, height: 24).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
