import AVFoundation

// The engine can stay open between keyboard requests. Only the tap touches
// the converter. The main thread just publishes a new capture boundary.
final class MicrophoneInput {
    private let lock = NSLock()
    private var start: UInt64?
    private var converting: UInt64?
    private let converter: AVAudioConverter

    init(format: AVAudioFormat) throws {
        guard format.sampleRate > 0, format.channelCount > 0,
              let mono = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 16000, channels: 1, interleaved: false),
              let converter = AVAudioConverter(from: format, to: mono) else { throw CocoaError(.featureUnsupported) }
        self.converter = converter
    }

    func arm(at time: UInt64?) {
        lock.lock()
        start = time
        lock.unlock()
    }

    func packet(_ buffer: AVAudioPCMBuffer, at stamp: UInt64) throws -> (start: UInt64, bytes: Data)? {
        lock.lock()
        let boundary = start
        lock.unlock()
        guard let boundary, stamp == 0 || stamp >= boundary else { return nil }
        guard buffer.format == converter.inputFormat else { throw CocoaError(.featureUnsupported) }
        if converting != boundary {
            converter.reset()
            converting = boundary
        }
        let count = AVAudioFrameCount(ceil(Double(buffer.frameLength) * 16000 / buffer.format.sampleRate)) + 32
        guard let output = AVAudioPCMBuffer(pcmFormat: converter.outputFormat, frameCapacity: count) else {
            throw CocoaError(.featureUnsupported)
        }
        var consumed = false
        var error: NSError?
        let status = converter.convert(to: output, error: &error) { _, flag in
            if consumed { flag.pointee = .noDataNow; return nil }
            consumed = true
            flag.pointee = .haveData
            return buffer
        }
        if let error { throw error }
        guard status != .error else { throw CocoaError(.featureUnsupported) }
        guard output.frameLength > 0, let samples = output.floatChannelData?[0] else { return nil }
        return (boundary, Data(bytes: samples, count: Int(output.frameLength) * MemoryLayout<Float>.size))
    }
}
