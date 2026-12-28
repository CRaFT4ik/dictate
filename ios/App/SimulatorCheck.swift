#if DEBUG && targetEnvironment(simulator)
import AVFoundation
import UIKit
import DictateKit

// The simulator gets the same public audio samples as the Android checks.
// Feed decoded PCM at the microphone boundary, leaving installation, model
// configuration, phrase segmentation and native inference on the real path.
enum SimulatorCheck {
    static let enabled = ProcessInfo.processInfo.arguments.contains("--check-voice")
    private static let docs = URL.documentsDirectory

    static func run(_ client: MobileClient) {
        let id = UserDefaults.standard.string(forKey: "model")!
        let asset = client.assets.first { $0.id == id }!
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let root = URL.applicationSupportDirectory.appendingPathComponent("Models")
                try Archive.install(docs.appendingPathComponent("model.bz2"), asset: asset, root: root)
                let file = try AVAudioFile(forReading: docs.appendingPathComponent("sample.wav"))
                precondition(file.processingFormat.sampleRate == 16000 && file.processingFormat.channelCount == 1)
                let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length))!
                try file.read(into: buffer)
                let data = Data(bytes: buffer.floatChannelData![0], count: Int(buffer.frameLength) * 4)
                DispatchQueue.main.async {
                    client.installation(id: id, path: root.appendingPathComponent(id).path, percent: -1, failure: nil)
                    client.start()
                    for i in stride(from: 0, to: data.count, by: 2048) {
                        AppleSpeechKt.feed(client: client, bytes: data.subdata(in: i..<min(i + 2048, data.count)))
                    }
                    checkInsertion()
                }
            } catch { finish("ERROR: \(error)") }
        }
    }

    // Exercise the same session transport and insertion checks as the extension.
    // The test editor runs in the app process, without automating iOS Settings.
    private static func checkInsertion() {
        guard let state = Session.current(), state.state == "recording" else {
            finish("ERROR: no recording snapshot in the App Group")
            return
        }
        let target = Insertion.Target(document: UUID(), before: "Note: ", after: nil, selection: nil)
        var insertion = Insertion()
        insertion.stop(session: state.session, target: target)
        let deadline = Date().addingTimeInterval(100)
        Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { timer in
            if deadline < Date() {
                timer.invalidate()
                finish("ERROR: no reply from recorder")
                return
            }
            guard let result = Session.current(), result.state == "result" else { return }
            timer.invalidate()
            guard let phrase = insertion.consume(result, target: target), phrase.hasSuffix(" "),
                  insertion.consume(result, target: target) == nil else {
                finish("ERROR: missing, repeated or unspaced insertion")
                return
            }
            let editor = UITextView()
            editor.text = target.before
            editor.selectedRange = NSRange(location: editor.text.utf16.count, length: 0)
            editor.insertText(phrase)
            guard editor.text == "Note: " + phrase, verifyCommands(target) else {
                finish("ERROR: keyboard command, editor or selection check failed")
                return
            }
            finish(editor.text)
        }
    }

    private static func verifyCommands(_ target: Insertion.Target) -> Bool {
        let session = UUID().uuidString
        Session.enqueue(Session.Command(session: session, request: UUID().uuidString, action: "start", time: Date()))
        var insertion = Insertion()
        insertion.stop(session: session, target: target)
        var receiver = Session.Receiver()
        let commands = receiver.take(for: session)
        guard commands.map({ $0.action }) == ["start", "stop"], receiver.take(for: session).isEmpty else { return false }
        let reply = Session.Snapshot(session: session, state: "result", time: Date(),
                                     request: commands.last?.request, text: "should not appear")
        let changed = Insertion.Target(document: target.document, before: target.before, after: nil, selection: "edited")
        let other = Insertion.Target(document: UUID(), before: target.before, after: nil, selection: nil)
        var moved = insertion
        return insertion.consume(reply, target: changed) == nil && moved.consume(reply, target: other) == nil
    }

    private static func finish(_ text: String) {
        try? text.write(to: docs.appendingPathComponent("result.txt"), atomically: true, encoding: .utf8)
    }
}
#endif
