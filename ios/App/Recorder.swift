import AVFoundation
import UIKit
import DictateKit

final class Recorder {
    private var engine = AVAudioEngine()
    private let audio = AVAudioSession.sharedInstance()
    private var generation = UUID()
    private var session = UUID().uuidString
    private var timer: Timer?
    private var receiver = Session.Receiver()
    private var request: String?
    private var standbyUntil: Date?
    private var task = UIBackgroundTaskIdentifier.invalid
    private var converting = false
    private var decodingStarted = Date.distantPast
    private var armed = false
    private var startTime = Date()
    private var result: Session.Snapshot?
    private var lastBeat = Date.distantPast
    private weak var client: MobileClient?

    func begin(_ client: MobileClient) -> Bool {
        self.client = client
        guard !converting else { return false }
        if result != nil { Session.clear(); finishBackgroundTask() }
        #if DEBUG && targetEnvironment(simulator)
        let needsMicrophone = !SimulatorCheck.enabled
        #else
        let needsMicrophone = true
        #endif
        // A route change can stop the graph while leaving its tap installed.
        if installed && !engine.isRunning { closeEngine() }
        if !engine.isRunning && needsMicrophone {
            guard UIApplication.shared.applicationState != .background else { return false }
            session = UUID().uuidString
            do {
                try audio.setCategory(.playAndRecord, mode: .measurement, options: [.allowBluetoothHFP, .defaultToSpeaker])
                try audio.setActive(true)
                try startEngine()
            } catch {
                Journal.write("Audio start failed: \(error)")
                shutdown()
                try? audio.setActive(false, options: .notifyOthersOnDeactivation)
                return false
            }
        }
        standbyUntil = nil
        request = nil
        result = nil
        startTime = Date()
        captureStart = mach_absolute_time()
        armed = true
        if UserDefaults.standard.string(forKey: "settings_vibrate_on_record") != "false" {
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        }
        publish("recording")
        if timer == nil {
            let polling = Timer(withTimeInterval: 0.12, repeats: true) { [weak self] _ in self?.tick() }
            timer = polling
            RunLoop.main.add(polling, forMode: .common)
        }
        return true
    }

    private func startEngine() throws {
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0,
              let mono = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 16000, channels: 1, interleaved: false),
              let converter = AVAudioConverter(from: format, to: mono) else { throw CocoaError(.featureUnsupported) }
        let epoch = generation
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, time in
            let count = AVAudioFrameCount(ceil(Double(buffer.frameLength) * 16000 / format.sampleRate)) + 32
            guard let output = AVAudioPCMBuffer(pcmFormat: mono, frameCapacity: count) else { return }
            var consumed = false
            var error: NSError?
            let status = converter.convert(to: output, error: &error) { _, flag in
                if consumed { flag.pointee = .noDataNow; return nil }
                consumed = true
                flag.pointee = .haveData
                return buffer
            }
            if status == .error {
                DispatchQueue.main.async { if self?.generation == epoch { self?.interrupt() } }
                return
            }
            guard output.frameLength > 0, let samples = output.floatChannelData?[0] else { return }
            let data = Data(bytes: samples, count: Int(output.frameLength) * MemoryLayout<Float>.size)
            let stamp = time.hostTime
            DispatchQueue.main.async {
                guard let self, self.armed, self.generation == epoch, let client = self.client,
                      stamp == 0 || stamp >= self.captureStart else { return }
                AppleSpeechKt.feed(client: client, bytes: data)
            }
        }
        installed = true
        try engine.start()
    }

    private var captureStart: UInt64 = 0
    private var installed = false
    func end() {
        armed = false
        converting = true
        decodingStarted = Date()
        Journal.write("Finishing audio. Keyboard request: \(request != nil)")
        task = UIApplication.shared.beginBackgroundTask { [weak self] in
            guard let self else { return }
            Journal.write("Background time expired. Pending inference: \(self.converting)")
            if self.result != nil { self.shutdown() } else { self.interrupt() }
        }
        if request == nil || UserDefaults.standard.string(forKey: "standby") != "true" { closeEngine() }
        publish("processing")
    }

    func finish(_ text: String) {
        converting = false
        let elapsed = Int(Date().timeIntervalSince(decodingStarted) * 1000)
        Journal.write("Stop to result: \(elapsed) ms. Empty: \(text.isEmpty)")
        if let request, !text.isEmpty {
            let reply = Session.Snapshot(session: session, state: "result", time: Date(), request: request)
            if Session.publishResult(reply, text: text) {
                result = reply
            } else {
                Journal.write("Could not publish keyboard response")
            }
        } else {
            Session.clear()
        }
        if engine.isRunning && result != nil {
            standbyUntil = Date().addingTimeInterval(60)
        } else {
            closeEngine()
        }
        self.request = nil
        if result == nil { shutdown() }
    }

    private func finishBackgroundTask() {
        guard task != .invalid else { return }
        UIApplication.shared.endBackgroundTask(task)
        task = .invalid
    }

    private func publish(_ state: String) {
        lastBeat = Date()
        Session.publish(Session.Snapshot(session: session, state: state, time: lastBeat))
    }

    private func tick() {
        if let result {
            let age = Date().timeIntervalSince(result.time)
            let received = Session.received(result)
            if received || age > 10 {
                Journal.write("Keyboard response claimed: \(received) after \(Int(age * 1000)) ms")
                self.result = nil
                if standbyUntil == nil {
                    shutdown()
                } else {
                    Session.clear()
                    publish("standby")
                    finishBackgroundTask()
                }
            }
            return
        }
        if installed && !engine.isRunning { interrupt(); return }
        if let until = standbyUntil, until < Date() { shutdown(); return }
        if armed && Date().timeIntervalSince(startTime) > 1800 { client?.stop(); return }
        if Date().timeIntervalSince(lastBeat) > 0.8 {
            publish(armed ? "recording" : (converting ? "processing" : "standby"))
        }
        for command in receiver.take(for: session) {
            switch command.action {
            case "stop" where armed:
                request = command.request
                client?.stop()
            case "start" where standbyUntil != nil: client?.start()
            case "close" where standbyUntil != nil: shutdown()
            default: break
            }
        }
    }

    func interrupt() {
        // A completed reply is independent of audio. Give the keyboard its
        // normal delivery window even if the standby microphone is lost.
        if result != nil {
            standbyUntil = nil
            closeEngine()
            return
        }
        if armed || converting { client?.interrupted() }
        shutdown()
    }

    func resetAudio() {
        // All nodes and converters from the old media server are invalid.
        // Release the graph without interacting with its orphaned input tap.
        generation = UUID()
        installed = false
        engine = AVAudioEngine()
        interrupt()
    }

    func closeStandby() {
        if standbyUntil != nil { shutdown() }
    }

    private func closeEngine() {
        generation = UUID()
        guard installed else { return }
        engine.stop()
        engine.inputNode.removeTap(onBus: 0)
        installed = false
        try? audio.setActive(false, options: .notifyOthersOnDeactivation)
    }

    private func shutdown() {
        closeEngine()
        armed = false
        standbyUntil = nil
        result = nil
        timer?.invalidate()
        timer = nil
        Session.clear()
        finishBackgroundTask()
    }
}
