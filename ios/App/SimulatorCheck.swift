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
    private static let externalEditor = ProcessInfo.processInfo.arguments.contains("--editor")

    static func run(_ client: MobileClient, models: Models) {
        guard InterfaceLocale.text("interface_language", language: "tt") == "Кушымта теле",
              InterfaceLocale.text("interface_language", language: "en") == "App language",
              InterfaceLocale.text("interface_language", language: "ru") == "Язык интерфейса",
              InterfaceLocale.text("interface_language", language: "") == tr("interface_language") else {
            return finish("ERROR: language resources are missing or incorrectly resolved")
        }
        if externalEditor { return transcribe(client) }
        let id = UserDefaults.standard.string(forKey: "model")!
        let asset = client.assets.first { $0.id == id }!
        if ProcessInfo.processInfo.arguments.contains("--download") {
            models.download(asset)
            guard models.isBusy(id) else { return finish("ERROR: download did not start") }
            models.cancel(id)
            guard !models.isBusy(id) else { return finish("ERROR: cancelled task retained") }
            models.download(asset)
        }
        guard models.isBusy(id) else { return finish("ERROR: missing transfer or pending archive") }
        let deadline = Date().addingTimeInterval(240)
        Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { timer in
            if deadline < Date() {
                timer.invalidate()
                finish("ERROR: download or installation timed out")
                return
            }
            guard !models.isBusy(id) else { return }
            timer.invalidate()
            let root = URL.applicationSupportDirectory.appendingPathComponent("Models")
            let path = root.appendingPathComponent(id)
            guard asset.files.allSatisfy({ FileManager.default.fileExists(atPath: path.appendingPathComponent($0).path) }),
                  !FileManager.default.fileExists(atPath: root.appendingPathComponent(".pending-" + id + ".tar.bz2").path),
                  !FileManager.default.fileExists(atPath: root.appendingPathComponent(".stage-" + id).path) else {
                return finish("ERROR: incomplete installation or abandoned staging files")
            }
            transcribe(client)
        }
    }

    private static func transcribe(_ client: MobileClient) {
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let file = try AVAudioFile(forReading: docs.appendingPathComponent("sample.wav"))
                precondition(file.processingFormat.sampleRate == 16000 && file.processingFormat.channelCount == 1)
                let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length))!
                try file.read(into: buffer)
                let english = ProcessInfo.processInfo.arguments.contains("--download")
                let data = try microphoneSample(buffer, rate: english ? 44100 : 48000, channels: english ? 1 : 2)
                DispatchQueue.main.async {
                    let center = NotificationCenter.default
                    center.post(name: AVAudioSession.mediaServicesWereResetNotification, object: nil)
                    guard !client.recording else { return finish("ERROR: unexpected automatic recording") }
                    client.start()
                    center.post(name: AVAudioSession.interruptionNotification, object: nil, userInfo: [
                        AVAudioSessionInterruptionTypeKey: AVAudioSession.InterruptionType.ended.rawValue
                    ])
                    guard client.recording else { return finish("ERROR: late interruption end stopped recording") }
                    if externalEditor {
                        // A live input tap continues sending samples during the
                        // pause between finishing a sentence and switching apps.
                        let silence = Data(count: 16_000 * MemoryLayout<Float>.size)
                        playIntoRecorder(data + silence, client)
                    } else {
                        for i in stride(from: 0, to: data.count, by: 2048) {
                            AppleSpeechKt.feed(client: client, bytes: data.subdata(in: i..<min(i + 2048, data.count)))
                        }
                        checkInsertion()
                    }
                }
            } catch { finish("ERROR: \(error)") }
        }
    }

    // Reproduce common microphone formats in packets that do not divide
    // evenly into 16 kHz. Both recognizers must understand the converted PCM.
    private static func microphoneSample(_ sample: AVAudioPCMBuffer, rate: Int, channels: Int) throws -> Data {
        guard let format = AVAudioFormat(standardFormatWithSampleRate: Double(rate), channels: AVAudioChannelCount(channels)),
              let block = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 1024),
              let output = block.floatChannelData, let input = sample.floatChannelData?[0] else {
            throw CocoaError(.featureUnsupported)
        }
        let source = try MicrophoneInput(format: format)
        block.frameLength = 1024
        for channel in 0..<channels {
            for i in 0..<1024 { output[channel][i] = 0.9 }
        }
        source.arm(at: 1)
        guard try source.packet(block, at: 1) != nil else { throw CocoaError(.fileReadCorruptFile) }
        source.arm(at: nil)
        guard try source.packet(block, at: 2) == nil else { throw CocoaError(.fileReadCorruptFile) }
        source.arm(at: 4)
        guard try source.packet(block, at: 3) == nil else { throw CocoaError(.fileReadCorruptFile) }

        let frames = Int(sample.frameLength) * rate / 16000
        var pcm = Data()
        for offset in stride(from: 0, to: frames, by: 1024) {
            let count = min(1024, frames - offset)
            block.frameLength = AVAudioFrameCount(count)
            for i in 0..<count {
                let value = input[(offset + i) * 16000 / rate]
                for channel in 0..<channels { output[channel][i] = value }
            }
            if let packet = try source.packet(block, at: UInt64(4 + offset)) {
                guard packet.start == 4 else { throw CocoaError(.fileReadCorruptFile) }
                pcm.append(packet.bytes)
            }
        }
        let samples = pcm.count / MemoryLayout<Float>.size
        guard abs(samples - Int(sample.frameLength)) < 160 else { throw CocoaError(.fileReadCorruptFile) }
        Journal.write("Converted \(rate) Hz, \(channels) channels to \(samples) mono samples")
        return pcm
    }

    // During real dictation the model loads and produces previews while
    // the user speaks. Do not enqueue an entire recording on the main queue
    // immediately before moving the process into the background.
    private static func playIntoRecorder(_ pcm: Data, _ client: MobileClient) {
        let bytesPerSecond = 16_000 * MemoryLayout<Float>.size
        let packet = 512 * MemoryLayout<Float>.size
        var position = 0
        Timer.scheduledTimer(withTimeInterval: Double(packet) / Double(bytesPerSecond), repeats: true) { timer in
            guard client.recording else {
                timer.invalidate()
                return finish("ERROR: recording interrupted during playback")
            }
            let end = min(position + packet, pcm.count)
            AppleSpeechKt.feed(client: client, bytes: pcm.subdata(in: position..<end))
            position = end
            if position == pcm.count {
                timer.invalidate()
                handOff(client)
            }
        }
    }

    // PCM injection does not keep an audio device open. Grant this simulator
    // check background time until the real stop command arrives. The recorder
    // then uses its normal background task for decoding and result delivery.
    private static func handOff(_ client: MobileClient) {
        guard let state = Session.current(), state.state == "recording" else {
            return finish("ERROR: no recording to hand off")
        }
        let task = UIApplication.shared.beginBackgroundTask(withName: "Simulator handoff", expirationHandler: nil)
        guard task != .invalid else { return finish("ERROR: no handoff time") }
        let deadline = Date().addingTimeInterval(20)
        Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { timer in
            guard !client.recording || Date() > deadline else { return }
            if client.recording { finish("ERROR: no stop command from external editor") }
            timer.invalidate()
            UIApplication.shared.endBackgroundTask(task)
        }
        try? state.session.write(to: docs.appendingPathComponent("session.txt"), atomically: true, encoding: .utf8)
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
                                     request: commands.last?.request)
        guard Session.publishResult(reply, text: "should not appear") else { return false }
        defer { Session.clear() }
        let changed = Insertion.Target(document: target.document, before: target.before, after: nil, selection: "edited")
        let other = Insertion.Target(document: UUID(), before: target.before, after: nil, selection: nil)
        var moved = insertion
        guard insertion.consume(reply, target: changed) == nil, Session.received(reply),
              Session.publishResult(reply, text: "should not appear") else { return false }
        return moved.consume(reply, target: other) == nil && Session.received(reply)
    }

    private static func finish(_ text: String) {
        try? text.write(to: docs.appendingPathComponent("result.txt"), atomically: true, encoding: .utf8)
    }
}
#endif
