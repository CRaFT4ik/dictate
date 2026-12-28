import Foundation

// Only short-lived, explicitly requested results cross the sandbox boundary.
// No audio, keyboard context, or phrase history goes into the App Group.
struct Session {
    static let group = "group." + (Bundle.main.object(forInfoDictionaryKey: "DictateID") as! String)
    static let store: UserDefaults? = {
        guard FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) != nil else { return nil }
        return UserDefaults(suiteName: group)
    }()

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

    static func send<T: Encodable>(_ value: T, key: String) {
        guard let data = try? JSONEncoder().encode(value) else { return }
        store?.set(data, forKey: key)
    }

    static func read<T: Decodable>(_ type: T.Type, key: String) -> T? {
        guard let data = store?.data(forKey: key) else { return nil }
        return try? JSONDecoder().decode(type, from: data)
    }
}

func tr(_ key: String) -> String { NSLocalizedString(key, comment: "") }
