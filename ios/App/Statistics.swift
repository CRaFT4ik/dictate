import UIKit
import DictateKit

struct Statistics {
    private struct Bucket: Codable {
        var words: Int32 = 0
        var phrases: Int32 = 0
        var seconds: Double = 0
    }

    private let defaults = UserDefaults.standard
    private let key = "weeklyTotals"

    private func dateKey(_ date: Date) -> String {
        let c = Calendar.current.dateComponents([.year, .month, .day], from: date)
        return "\(c.year!)-\(c.month!)-\(c.day!)"
    }

    private var dates: [Date] {
        let today = Calendar.current.startOfDay(for: Date())
        return (-6...0).compactMap { Calendar.current.date(byAdding: .day, value: $0, to: today) }
    }

    private func load() -> [String: Bucket] {
        guard let data = defaults.data(forKey: key) else { return [:] }
        return (try? JSONDecoder().decode([String: Bucket].self, from: data)) ?? [:]
    }

    func add(_ words: Int32, _ seconds: Double) {
        let valid = Set(dates.map(dateKey))
        var totals = load().filter { valid.contains($0.key) }
        let id = dateKey(Date())
        totals[id, default: Bucket()].words += words
        totals[id, default: Bucket()].phrases += 1
        totals[id, default: Bucket()].seconds += seconds
        defaults.set(try? JSONEncoder().encode(totals), forKey: key)
    }

    func week() -> [Day] {
        let totals = load()
        let formatter = DateFormatter()
        formatter.locale = InterfaceLocale.current
        formatter.setLocalizedDateFormatFromTemplate("EEE")
        return dates.map { date in
            let bucket = totals[dateKey(date)] ?? Bucket()
            return Day(label: formatter.string(from: date), words: bucket.words, phrases: bucket.phrases, seconds: bucket.seconds)
        }
    }
}

enum Journal {
    static let file = URL.cachesDirectory.appendingPathComponent("Dictate.log")
    static let lock = NSLock()

    static func start() {
        let device = UIDevice.current
        write("Dictate \(Bundle.main.infoDictionary?["CFBundleVersion"] ?? "-") • \(device.model) • iOS \(device.systemVersion)")
        NSSetUncaughtExceptionHandler { exception in
            Journal.write(exception.name.rawValue + "\n" + exception.callStackSymbols.joined(separator: "\n"))
        }
    }

    static func write(_ message: String) {
        lock.lock()
        defer { lock.unlock() }
        let data = Data("\(Date()) \(message)\n".utf8)
        guard let handle = try? FileHandle(forWritingTo: file) else {
            try? data.write(to: file)
            return
        }
        defer { try? handle.close() }
        if (try? handle.seekToEnd()) ?? 0 > 256 * 1024 { try? handle.truncate(atOffset: 0) }
        try? handle.write(contentsOf: data)
    }
}
