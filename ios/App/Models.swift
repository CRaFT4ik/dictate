import Foundation
import DictateKit
import UserNotifications

final class Models: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    private let client: MobileClient
    private let root = URL.applicationSupportDirectory.appendingPathComponent("Models")
    private var jobs: [String: URLSessionDownloadTask] = [:]
    private var outstanding = 0
    var backgroundCompletion: (() -> Void)?
    private var finishedEvents = false
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.background(withIdentifier: Bundle.main.bundleIdentifier! + ".models")
        config.sessionSendsLaunchEvents = true
        config.httpMaximumConnectionsPerHost = 1
        return URLSession(configuration: config, delegate: self, delegateQueue: .main)
    }()

    init(client: MobileClient) {
        self.client = client
        super.init()
        do {
            try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
            var excluded = root
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try excluded.setResourceValues(values)
        } catch { Journal.write("Model storage: \(error)") }
        for asset in client.assets {
            let path = root.appendingPathComponent(asset.id)
            if asset.files.allSatisfy({ FileManager.default.fileExists(atPath: path.appendingPathComponent($0).path) }) {
                client.installation(id: asset.id, path: path.path, percent: -1, failure: nil)
            }
        }
        session.getAllTasks { tasks in
            DispatchQueue.main.async {
                for case let task as URLSessionDownloadTask in tasks {
                    guard let id = task.taskDescription, self.jobs[id] == nil, task.state == .running else { continue }
                    self.jobs[id] = task
                    self.progress(task)
                }
            }
        }
    }

    func download(_ asset: ModelAsset) {
        guard jobs[asset.id] == nil, let url = URL(string: asset.url) else { return }
        if let available = try? root.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
            .volumeAvailableCapacityForImportantUsage, available < asset.bytes + asset.disk {
            client.installation(id: asset.id, path: nil, percent: -1, failure: "model_storage")
            return
        }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert]) { _, _ in }
        let task = session.downloadTask(with: url)
        task.taskDescription = asset.id
        jobs[asset.id] = task
        task.resume()
    }

    func cancel(_ id: String) {
        jobs.removeValue(forKey: id)?.cancel()
        client.installation(id: id, path: nil, percent: -1, failure: nil)
    }

    func remove(_ id: String) -> Bool {
        guard client.assets.contains(where: { $0.id == id }), jobs[id] == nil else { return false }
        do { try FileManager.default.removeItem(at: root.appendingPathComponent(id)); return true }
        catch { Journal.write("Remove: \(error)"); return false }
    }

    private func progress(_ task: URLSessionDownloadTask) {
        guard let id = task.taskDescription, let asset = client.assets.first(where: { $0.id == id }) else { return }
        client.installation(id: id, path: nil, percent: Int32(min(99, max(0, task.countOfBytesReceived * 100 / asset.bytes))), failure: nil)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) { progress(downloadTask) }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let id = task.taskDescription, let error, (error as NSError).code != NSURLErrorCancelled else { return }
        jobs[id] = nil
        Journal.write("Download: \(error)")
        client.installation(id: id, path: nil, percent: -1, failure: "model_network")
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        guard let id = downloadTask.taskDescription, let asset = client.assets.first(where: { $0.id == id }) else { return }
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        do {
            guard (downloadTask.response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            try FileManager.default.moveItem(at: location, to: file)
        } catch {
            jobs[id] = nil
            client.installation(id: id, path: nil, percent: -1, failure: "model_network")
            return
        }
        outstanding += 1
        client.installation(id: id, path: nil, percent: 100, failure: nil)
        DispatchQueue.global(qos: .userInitiated).async { [self] in
            defer { try? FileManager.default.removeItem(at: file) }
            var failure: String?
            do { try Archive.install(file, asset: asset, root: root) }
            catch {
                Journal.write("Install: \(error)")
                failure = error is InstallError ? "model_invalid" : "model_error"
            }
            DispatchQueue.main.async { [self, failure] in
                jobs[id] = nil
                client.installation(id: id, path: failure == nil ? root.appendingPathComponent(id).path : nil, percent: -1, failure: failure)
                let notice = UNMutableNotificationContent()
                notice.title = asset.language
                notice.body = tr(failure ?? "ready")
                UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: notice, trigger: nil))
                outstanding -= 1
                finishIfReady()
            }
        }
    }

    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        finishedEvents = true
        finishIfReady()
    }

    private func finishIfReady() {
        guard finishedEvents, outstanding == 0 else { return }
        finishedEvents = false
        backgroundCompletion?()
        backgroundCompletion = nil
    }
}
