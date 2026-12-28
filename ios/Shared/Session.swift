import Foundation

// Only the app writes snapshots. Only the keyboard writes commands.
// Editor context stays in the extension and audio stays in the app.
enum Session {
    static let group = "group." + (Bundle.main.object(forInfoDictionaryKey: "DictateID") as! String)
    private static let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)
    static let store: UserDefaults? = container == nil ? nil : UserDefaults(suiteName: group)
    private static let response = container?.appendingPathComponent("Library/Caches/Dictate-response")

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
        if let data = try? JSONEncoder().encode(Array(tail.suffix(16))) {
            store?.set(data, forKey: "commands")
        }
    }

    private static func commands(for session: String) -> [Command] {
        guard let data = store?.data(forKey: "commands"),
              let items = try? JSONDecoder().decode([Command].self, from: data) else { return [] }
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

    // The result is a short-lived protected file excluded from backups.
    // Preferences only contain control metadata, never transcribed text.
    static func publish(_ snapshot: Snapshot) {
        guard let data = try? JSONEncoder().encode(snapshot) else { return }
        if snapshot.state == "result" {
            guard let url = response else { return }
            do {
                try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
                try data.write(to: url, options: [.atomic, .completeFileProtection])
            } catch { clear(); return }
            store?.removeObject(forKey: "snapshot")
        } else {
            store?.set(data, forKey: "snapshot")
        }
    }

    static func current() -> Snapshot? {
        if let url = response, let data = try? Data(contentsOf: url),
           let value = try? JSONDecoder().decode(Snapshot.self, from: data),
           abs(value.time.timeIntervalSinceNow) < 10 { return value }
        guard let data = store?.data(forKey: "snapshot"),
              let value = try? JSONDecoder().decode(Snapshot.self, from: data),
              abs(value.time.timeIntervalSinceNow) < 3 else { return nil }
        return value
    }

    static func clear() {
        if let response { try? FileManager.default.removeItem(at: response) }
        store?.removeObject(forKey: "snapshot")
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
        Session.store?.set(command.request, forKey: "received")
        guard let text = result.text, !text.isEmpty,
              abs(result.time.timeIntervalSinceNow) < 10 else { return nil }
        return text + " "
    }
}

func tr(_ key: String) -> String { NSLocalizedString(key, comment: "") }
