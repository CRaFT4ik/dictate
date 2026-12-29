import UIKit
import os
import AVFoundation
import UserNotifications
import DictateKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate, MobilePlatform {
    var window: UIWindow?
    private let recorder = Recorder()
    private lazy var client = AppleKt.makeClient(platform: self)
    private lazy var models = Models(client: client)
    private let defaults = UserDefaults.standard
    private let stats = Statistics()
    private var checking = false

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        Journal.start()
        Session.clear()
        _ = models
        refresh()
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = AppleKt.screen(client: client)
        self.window = window
        window.makeKeyAndVisible()
        #if DEBUG && targetEnvironment(simulator)
        if SimulatorCheck.enabled { SimulatorCheck.run(client, models: models) }
        #endif
        NotificationCenter.default.addObserver(self, selector: #selector(audioInterruption(_:)),
            name: AVAudioSession.interruptionNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(resetAudio),
            name: AVAudioSession.mediaServicesWereResetNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(keyboardChanged),
            name: UIResponder.keyboardDidChangeFrameNotification, object: nil)
        return true
    }

    @objc private func keyboardChanged() {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { self.refresh() }
    }

    func applicationDidReceiveMemoryWarning(_ application: UIApplication) { client.trimMemory() }

    func applicationDidBecomeActive(_ application: UIApplication) {
        recorder.closeStandby()
        refresh()
        if Date().timeIntervalSince1970 - defaults.double(forKey: "lastCheck") > 86400 { check(manual: false) }
    }

    func application(_ application: UIApplication, handleEventsForBackgroundURLSession identifier: String,
                     completionHandler: @escaping () -> Void) { models.handleBackgroundEvents(completionHandler) }

    func application(_ application: UIApplication, performActionFor shortcutItem: UIApplicationShortcutItem,
                     completionHandler: @escaping (Bool) -> Void) {
        if client.recording { client.stop() } else { client.start() }
        completionHandler(true)
    }

    @objc private func audioInterruption(_ notification: Notification) {
        guard let raw = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
              AVAudioSession.InterruptionType(rawValue: raw) == .began else { return }
        recorder.interrupt()
    }

    @objc private func resetAudio() { recorder.resetAudio() }

    private func refresh() {
        client.refresh(granted: AVAudioSession.sharedInstance().recordPermission == .granted,
                       keyboardReady: Session.store?.bool(forKey: "keyboardReady") == true,
                       reduced: UIAccessibility.isReduceMotionEnabled, stats: stats.week())
    }

    func localized(key: String, language: String) -> String {
        InterfaceLocale.text(key, language: language)
    }
    func preference(key: String) -> String? {
        if key == "speechDefault" { return Locale.preferredLanguages.first?.components(separatedBy: "-").first }
        return defaults.string(forKey: key)
    }
    func save(key: String, value: String) {
        defaults.set(value, forKey: key)
        if key == "interfaceLanguage" { refresh() }
        if ["overlay_toggle", "size", "transparency", "interfaceLanguage"].contains(key) { Session.store?.set(value, forKey: key) }
    }

    func measureSpace() {
        DispatchQueue.global(qos: .utility).async {
            let memory = Int64(os_proc_available_memory())
            let disk = (try? URL.applicationSupportDirectory.resourceValues(
                forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage) ?? 0
            DispatchQueue.main.async { self.client.measured(memory: memory, disk: disk) }
        }
    }

    func requestMicrophone() {
        if AVAudioSession.sharedInstance().recordPermission == .denied { openSettings(); return }
        AVAudioSession.sharedInstance().requestRecordPermission { _ in DispatchQueue.main.async { self.refresh() } }
    }
    func beginAudio() -> Bool { recorder.begin(client) }
    func endAudio() { recorder.end() }
    func complete(text: String) {
        if !text.isEmpty && preference(key: "settings_clipboard_on_paste") == "true" { writeClipboard(text: text) }
        recorder.finish(text)
    }
    func timeLabel(epochMillis: Int64) -> String {
        let formatter = DateFormatter()
        formatter.locale = InterfaceLocale.current
        formatter.timeStyle = .short
        return formatter.string(from: Date(timeIntervalSince1970: Double(epochMillis) / 1000))
    }
    func writeClipboard(text: String) { UIPasteboard.general.string = text }
    func download(asset: ModelAsset) {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert]) { _, _ in }
        models.download(asset)
    }
    func cancelDownload(id: String) { models.cancel(id) }
    func removeModel(id: String) -> Bool { models.remove(id) }
    func openSettings() { visit(url: UIApplication.openSettingsURLString) }
    func visit(url: String) { if let link = URL(string: url) { UIApplication.shared.open(link) } }
    func recordStats(words: Int32, seconds: Double) { stats.add(words, seconds); refresh() }
    func report(message: String) { Journal.write(message) }

    func shareLog() {
        guard let controller = window?.rootViewController else { return }
        let sheet = UIActivityViewController(activityItems: [Journal.file], applicationActivities: nil)
        sheet.popoverPresentationController?.sourceView = controller.view
        sheet.popoverPresentationController?.sourceRect = CGRect(x: controller.view.bounds.midX, y: controller.view.bounds.maxY, width: 1, height: 1)
        controller.present(sheet, animated: true)
    }

    func checkUpdates() { check(manual: true) }

    private func check(manual: Bool) {
        guard !checking else { return }
        checking = true
        if manual { client.versionStatus(message: tr("checking_update"), link: "") }
        let url = URL(string: "https://api.github.com/repos/CRaFT4ik/dictate/releases/latest")!
        URLSession.shared.dataTask(with: url) { data, _, _ in
            DispatchQueue.main.async { [self] in
                checking = false
                guard let data, let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let assets = json["assets"] as? [[String: Any]],
                      let tag = json["tag_name"] as? String else {
                    if manual { client.versionStatus(message: tr("update_failed"), link: "") }
                    return
                }
                defaults.set(Date().timeIntervalSince1970, forKey: "lastCheck")
                let version = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "0"
                let release = tag.split(separator: "-").last.flatMap { Int($0) } ?? 0
                let message = tr("new_build").replacingOccurrences(of: "%1$d", with: String(release))
                let hasApp = assets.contains { ($0["name"] as? String)?.hasSuffix(".ipa") == true }
                if hasApp && release > (Int(version) ?? 0) && (manual || preference(key: "dismissed") != message) {
                    client.versionStatus(message: message, link: "https://github.com/CRaFT4ik/dictate/releases/latest")
                } else if manual { client.versionStatus(message: tr("up_to_date"), link: "") }
            }
        }.resume()
    }
}
