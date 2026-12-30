import Foundation

public enum AssistantLockdown {
    public static let id = "a_assistantchat"
    public static let name = "Assistant chat"
    public static let pkg = "app.olauncher.assistant.chat"
    public static let label = "Assistant"

    public struct State: Equatable {
        public var blocked: Bool
        public var until: Ms?
        public var breaks: Bool
        public init(blocked: Bool, until: Ms?, breaks: Bool) { (self.blocked, self.until, self.breaks) = (blocked, until, breaks) }
        public static let open = State(blocked: false, until: nil, breaks: false)

        public var json: [String: Any] {
            ["blocked": blocked, "until": until.map { NSNumber(value: $0) as Any } ?? NSNull(), "breaks": breaks]
        }
    }

    public static func state(_ items: [String: BlockItem], paired: Bool, blocking: Bool, onBreak: Bool, breaksOn: Bool, until: Ms?) -> State {
        guard paired, let item = items[id], item.on(.mac) else { return .open }
        let hard = item.hard(.mac)
        guard blocking || (onBreak && hard) else { return .open }
        return State(blocked: true, until: until, breaks: !hard && breaksOn)
    }

    public static func refusesChange(_ itemID: String, from old: BlockItems.State, to new: BlockItems.State, held: Bool) -> Bool {
        held && itemID == id && BlockItems.loosens(old, new)
    }
}
