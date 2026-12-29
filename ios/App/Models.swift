import Foundation
import DictateKit
import UserNotifications

// URLSession invokes all delegate methods on the main queue. Only unpacking
// runs off that queue. Each model can have one transfer or one installation.
final class Models: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    private let client: MobileClient
    private let root = URL.applicationSupportDirectory.appendingPathComponent("Models")
    private var jobs: [String: URLSessionDownloadTask] = [:]
    private var installing: Set<String> = []
    private var installed: Set<String> = []
    private var lastPercent: [String: Int32] = [:]
    private var restoring = true
    private var cancelledDuringRestore: Set<Int> = []
    private var backgroundCompletion: (() -> Void)?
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
                installed.insert(asset.id)
                client.installation(id: asset.id, path: path.path, percent: -1, failure: nil)
                clean(asset)
            } else if missingPart(asset) == nil {
                install(asset)
            }
        }
        session.getAllTasks { tasks in
            DispatchQueue.main.async {
                for case let task as URLSessionDownloadTask in tasks where task.state == .running {
                    self.progress(task)
                }
                self.restoring = false
                for asset in client.assets where asset.parts.count > 1 && !self.isBusy(asset.id) &&
                    !self.installed.contains(asset.id) && FileManager.default.fileExists(atPath: self.archive(asset.id).path) {
                    if let index = self.missingPart(asset) { self.start(asset, index: index) }
                }
                self.cancelledDuringRestore.removeAll()
            }
        }
    }

    private func archive(_ id: String) -> URL {
        root.appendingPathComponent(".pending-" + id + ".tar.bz2")
    }

    private func missingPart(_ asset: ModelAsset) -> Int? {
        let file = archive(asset.id)
        return asset.parts.indices.first { index in
            !FileManager.default.fileExists(atPath: Archive.partURL(file, index: index).path)
        }
    }

    private func clean(_ asset: ModelAsset) {
        let file = archive(asset.id)
        for index in asset.parts.indices {
            try? FileManager.default.removeItem(at: Archive.partURL(file, index: index))
        }
    }

    func isBusy(_ id: String) -> Bool { jobs[id] != nil || installing.contains(id) }

    func download(_ asset: ModelAsset) {
        guard !isBusy(asset.id), !installed.contains(asset.id) else { return }
        if let available = try? root.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
            .volumeAvailableCapacityForImportantUsage, available < asset.bytes + asset.disk {
            client.installation(id: asset.id, path: nil, percent: -1, failure: "model_storage")
            return
        }
        clean(asset)
        start(asset, index: 0)
    }

    private func start(_ asset: ModelAsset, index: Int) {
        let task = session.downloadTask(with: URL(string: asset.parts[index].url)!)
        task.taskDescription = asset.id
        jobs[asset.id] = task
        task.resume()
        progress(task)
    }

    func cancel(_ id: String) {
        guard let task = jobs.removeValue(forKey: id) else { return }
        if restoring { cancelledDuringRestore.insert(task.taskIdentifier) }
        task.cancel()
        if let asset = client.assets.first(where: { $0.id == id }) { clean(asset) }
        lastPercent[id] = nil
        client.installation(id: id, path: nil, percent: -1, failure: nil)
    }

    func remove(_ id: String) -> Bool {
        guard installed.contains(id), !isBusy(id) else { return false }
        do {
            try FileManager.default.removeItem(at: root.appendingPathComponent(id))
            installed.remove(id)
            return true
        } catch { Journal.write("Remove: \(error)"); return false }
    }

    // A background transfer may deliver its final callback before getAllTasks.
    // Once restored, ignore late events from a cancelled or superseded task.
    private func owner(_ task: URLSessionDownloadTask) -> ModelAsset? {
        guard let id = task.taskDescription, let asset = client.assets.first(where: { $0.id == id }),
              !installing.contains(id), !installed.contains(id) else { return nil }
        if let current = jobs[id] {
            guard current.taskIdentifier == task.taskIdentifier else { return nil }
        } else {
            guard restoring, !cancelledDuringRestore.contains(task.taskIdentifier), task.state != .canceling else { return nil }
            jobs[id] = task
        }
        return asset
    }

    private func progress(_ task: URLSessionDownloadTask) {
        guard let asset = owner(task) else { return }
        guard let index = asset.parts.firstIndex(where: { $0.url == task.originalRequest?.url?.absoluteString }) else { return }
        let prior = asset.parts.prefix(index).reduce(Int64(0)) { $0 + $1.bytes }
        let percent = Int32(min(99, max(0, (prior + task.countOfBytesReceived) * 100 / asset.bytes)))
        guard lastPercent[asset.id] != percent else { return }
        lastPercent[asset.id] = percent
        client.installation(id: asset.id, path: nil, percent: percent, failure: nil)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) { progress(downloadTask) }

    private func failed(_ id: String, _ error: Error) {
        jobs[id] = nil
        lastPercent[id] = nil
        if let asset = client.assets.first(where: { $0.id == id }) { clean(asset) }
        Journal.write("Download: \(error)")
        client.installation(id: id, path: nil, percent: -1, failure: "model_network")
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let error, (error as NSError).code != NSURLErrorCancelled,
              let download = task as? URLSessionDownloadTask, let asset = owner(download) else { return }
        failed(asset.id, error)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        guard let asset = owner(downloadTask) else { return }
        do {
            guard (downloadTask.response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            // The URLSession location expires when this delegate method returns.
            // Retain the archive for verification across suspension or process termination.
            guard let index = asset.parts.firstIndex(where: { $0.url == downloadTask.originalRequest?.url?.absoluteString })
            else { throw URLError(.badURL) }
            let file = Archive.partURL(archive(asset.id), index: index)
            try FileManager.default.moveItem(at: location, to: file)
            if let next = missingPart(asset) {
                start(asset, index: next)
                return
            }
        } catch {
            failed(asset.id, error)
            return
        }
        jobs[asset.id] = nil
        lastPercent[asset.id] = nil
        install(asset)
    }

    private func install(_ asset: ModelAsset) {
        let id = asset.id
        guard installing.insert(id).inserted else { return }
        let file = archive(id)
        client.installation(id: id, path: nil, percent: 100, failure: nil)
        DispatchQueue.global(qos: .userInitiated).async { [self] in
            var failure: String?
            do { try Archive.install(file, asset: asset, root: root) }
            catch {
                Journal.write("Install: \(error)")
                switch error {
                case InstallError.storage: failure = "model_storage"
                case InstallError.invalid: failure = "model_invalid"
                default: failure = (error as? CocoaError)?.code == .fileWriteOutOfSpace ? "model_storage" : "model_error"
                }
            }
            clean(asset)
            DispatchQueue.main.async { [self, failure] in
                installing.remove(id)
                if failure == nil { installed.insert(id) }
                client.installation(id: id, path: failure == nil ? root.appendingPathComponent(id).path : nil, percent: -1, failure: failure)
                let notice = UNMutableNotificationContent()
                notice.title = asset.language
                notice.body = tr(failure ?? "ready")
                UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: notice, trigger: nil))
                finishIfReady()
            }
        }
    }

    func handleBackgroundEvents(_ completion: @escaping () -> Void) {
        backgroundCompletion = completion
        finishIfReady()
    }

    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        finishedEvents = true
        finishIfReady()
    }

    private func finishIfReady() {
        guard finishedEvents, installing.isEmpty, let completion = backgroundCompletion else { return }
        finishedEvents = false
        backgroundCompletion = nil
        completion()
    }
}
