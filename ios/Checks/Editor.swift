#if targetEnvironment(simulator)
import UIKit

// Separate simulator process with the same App Group and insertion code as
// the keyboard. This target is never linked into the app or the extension.
@main
final class Editor: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private lazy var editor = UITextView()
    private let document = UUID()
    private var insertion = Insertion()
    private var sent = false
    private var inserted: String?
    private var acknowledgedBy = Date.distantFuture
    private let expectedSession = ProcessInfo.processInfo.environment["EXPECTED_SESSION"]
    private var deadline = Date().addingTimeInterval(16)
    private var observed = "none"

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let controller = UIViewController()
        editor.font = .preferredFont(forTextStyle: .body)
        editor.textContainerInset = UIEdgeInsets(top: 88, left: 16, bottom: 16, right: 16)
        editor.text = "Note: replace me·"
        controller.view = editor
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = controller
        self.window = window
        window.makeKeyAndVisible()
        editor.becomeFirstResponder()
        editor.selectedRange = NSRange(location: 6, length: 10)
        Timer.scheduledTimer(withTimeInterval: 0.12, repeats: true) { [weak self] timer in
            guard let self, let result = self.poll() else { return }
            timer.invalidate()
            try? result.write(to: URL.documentsDirectory.appendingPathComponent("reply.txt"),
                              atomically: true, encoding: .utf8)
        }
        return true
    }

    private var target: Insertion.Target {
        let text = editor.text as NSString
        let range = editor.selectedRange
        return Insertion.Target(document: document, before: text.substring(to: range.location),
                                after: text.substring(from: NSMaxRange(range)), selection: text.substring(with: range))
    }

    private func poll() -> String? {
        guard Date() < deadline else { return "ERROR: timed out, sent=\(sent), inserted=\(inserted != nil), state=\(observed)" }
        guard Session.store != nil else { return "ERROR: App Group unavailable" }
        guard let expectedSession, !expectedSession.isEmpty else { return "ERROR: missing expected session" }
        let state = Session.current()
        if let state { observed = state.state }
        if let inserted {
            // The producer must consume our acknowledgement and clear its
            // protected reply before the ten-second expiry.
            guard Date() < acknowledgedBy else { return "ERROR: host missed acknowledgement" }
            guard state == nil else { return nil }
            return inserted
        }
        guard let state, state.session == expectedSession else { return nil }
        if !sent && state.state == "recording" {
            guard editor.isFirstResponder, target.selection == "replace me" else { return "ERROR: focus or selection lost" }
            insertion.stop(session: state.session, target: target)
            sent = true
            deadline = Date().addingTimeInterval(30)
        }
        guard sent, state.state == "result" else { return nil }
        guard let phrase = insertion.consume(state, target: target), phrase.hasSuffix(" "),
              insertion.consume(state, target: target) == nil else { return "ERROR: rejected or repeated result" }
        editor.insertText(phrase)
        guard editor.text == "Note: " + phrase + "·" else { return "ERROR: incorrect selection replacement" }
        acknowledgedBy = Date().addingTimeInterval(5)
        inserted = editor.text
        return nil
    }
}
#endif
