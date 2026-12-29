import Foundation

// Only the app writes snapshots. Only the keyboard writes commands.
// Editor context stays in the extension and audio stays in the app.
enum Session {
    static let group = "group." + (Bundle.main.object(forInfoDictionaryKey: "DictateID") as! String)
    private static let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)
    static let store: UserDefaults? = container == nil ? nil : UserDefaults(suiteName: group)
    // Defaults are for preferences. A running peer must see the latest command
    // and snapshot immediately, without waiting for a preferences cache refresh.
    private enum Message: String {
        case snapshot, commands, receipt

        var url: URL? { container?.appendingPathComponent("Library/Caches/Dictate-" + rawValue) }

        func write<T: Encodable>(_ value: T) {
            guard let url else { return }
            do {
                try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
                try JSONEncoder().encode(value).write(to: url, options: [.atomic, .completeFileProtection])
            } catch {
                // Invalidate stale state when a replacement cannot be published.
                try? FileManager.default.removeItem(at: url)
            }
        }

        func read<T: Decodable>(_ type: T.Type) -> T? {
            guard let url, let data = try? Data(contentsOf: url) else { return nil }
            return try? JSONDecoder().decode(type, from: data)
        }
    }

    struct Command: Codable {
        let session: String
        let request: String
        let action: String
        let time: Date
    }

    struct Snapshot: Codable {
        let session: String
        let state: String
        let time: Date
        var request: String?
        var text: String?
    }

    // Keep an ordered tail so a quick press and release between two host
    // polls cannot overwrite "start" with "stop". Never race a writer by
    // removing its latest command from a different process.
    static func enqueue(_ command: Command) {
        var tail = commands(for: command.session)
        tail.append(command)
        Message.commands.write(Array(tail.suffix(16)))
    }

    private static func commands(for session: String) -> [Command] {
        guard let items = Message.commands.read([Command].self) else { return [] }
        return items.filter { $0.session == session && abs($0.time.timeIntervalSinceNow) < 3 }
    }

    struct Receiver {
        private var seen = Set<String>()

        mutating func take(for session: String) -> [Command] {
            let recent = Session.commands(for: session)
            seen.formIntersection(recent.map { $0.request })
            return recent.filter { seen.insert($0.request).inserted }
        }
    }

    static func publish(_ snapshot: Snapshot) { Message.snapshot.write(snapshot) }

    static func current() -> Snapshot? {
        guard let value = Message.snapshot.read(Snapshot.self),
              abs(value.time.timeIntervalSinceNow) < (value.state == "result" ? 10 : 3) else { return nil }
        return value
    }

    static func acknowledge(_ request: String) { Message.receipt.write(request) }

    static func received(_ result: Snapshot) -> Bool {
        guard let request = result.request else { return false }
        return Message.receipt.read(String.self) == request
    }

    static func clear() {
        if let url = Message.snapshot.url { try? FileManager.default.removeItem(at: url) }
    }
}

// One request can authorize at most one insertion in the original document.
// Re-check the selection as well as both sides of the cursor.
struct Insertion {
    struct Target: Equatable {
        let document: UUID
        let before: String?
        let after: String?
        let selection: String?
    }
    private var pending: (Session.Command, Target)?

    mutating func stop(session: String, target: Target) {
        // A suspended host can miss the command window. Allow a fresh
        // stop after expiry rather than stranding the user in recording.
        if let (prior, _) = pending, prior.session == session, abs(prior.time.timeIntervalSinceNow) < 3 { return }
        let command = Session.Command(session: session, request: UUID().uuidString, action: "stop", time: Date())
        pending = (command, target)
        Session.enqueue(command)
    }

    mutating func cancel() { pending = nil }

    mutating func consume(_ result: Session.Snapshot, target: Target) -> String? {
        guard let (command, original) = pending, result.state == "result",
              result.request == command.request, command.session == result.session else { return nil }
        pending = nil
        if original != target { return nil }
        Session.acknowledge(command.request)
        guard let text = result.text, !text.isEmpty,
              abs(result.time.timeIntervalSinceNow) < 10 else { return nil }
        return text + " "
    }
}

enum InterfaceLocale {
    private static let bundles = Dictionary(uniqueKeysWithValues: Bundle.main.localizations.compactMap { tag -> (String, Bundle)? in
        guard let path = Bundle.main.path(forResource: tag, ofType: "lproj"), let bundle = Bundle(path: path) else { return nil }
        return (tag, bundle)
    })

    static var tag: String {
        let defaults = Bundle.main.bundleURL.pathExtension == "appex" ? Session.store : UserDefaults.standard
        return defaults?.string(forKey: "interfaceLanguage") ?? ""
    }

    static var current: Locale { tag.isEmpty ? .autoupdatingCurrent : Locale(identifier: tag) }

    static func text(_ key: String, language: String) -> String {
        let fallback = NSLocalizedString(key, comment: "")
        return bundles[language]?.localizedString(forKey: key, value: fallback, table: nil) ?? fallback
    }
}

func tr(_ key: String) -> String { InterfaceLocale.text(key, language: InterfaceLocale.tag) }
