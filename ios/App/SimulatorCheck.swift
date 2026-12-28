#if DEBUG && targetEnvironment(simulator)
import AVFoundation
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
                    client.stop()
                }
            } catch { finish("ERROR: \(error)") }
        }
    }

    static func finish(_ text: String) {
        try? text.write(to: docs.appendingPathComponent("result.txt"), atomically: true, encoding: .utf8)
    }
}
#endif
