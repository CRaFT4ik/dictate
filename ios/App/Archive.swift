import Foundation
import CryptoKit
import DictateKit

enum InstallError: Error { case invalid, storage }

struct Archive {
    static func partURL(_ file: URL, index: Int) -> URL {
        if index == 0 { return file }
        return file.appendingPathExtension(index == 1 ? "vad" : "part-\(index)")
    }

    private static func verify(_ file: URL, part: ModelPart) throws {
        let handle = try FileHandle(forReadingFrom: file)
        defer { try? handle.close() }
        var hash = SHA256()
        var bytes = 0
        while let chunk = try handle.read(upToCount: 1024 * 1024), !chunk.isEmpty {
            bytes += chunk.count
            hash.update(data: chunk)
        }
        guard bytes == part.bytes, hash.finalize().map({ String(format: "%02x", $0) }).joined() == part.sha256
        else { throw InstallError.invalid }
    }

    private static func inflate(_ file: URL, to destination: URL, size: Int64) throws {
        guard let stream = gzopen(file.path, "rb") else { throw InstallError.invalid }
        defer { gzclose(stream) }
        guard FileManager.default.createFile(atPath: destination.path, contents: nil) else { throw InstallError.storage }
        let output = try FileHandle(forWritingTo: destination)
        defer { try? output.close() }
        var remaining = size
        var buffer = Data(count: 65536)
        while true {
            let count = buffer.withUnsafeMutableBytes { gzread(stream, $0.baseAddress, 65536) }
            if count == 0 { break }
            guard count > 0, Int64(count) <= remaining else { throw InstallError.invalid }
            try output.write(contentsOf: buffer.prefix(Int(count)))
            remaining -= Int64(count)
        }
        guard remaining == 0 else { throw InstallError.invalid }
    }

    static func install(_ file: URL, asset: ModelAsset, root: URL) throws {
        let fm = FileManager.default
        let staging = root.appendingPathComponent(".stage-" + asset.id)
        if fm.fileExists(atPath: staging.path) { try fm.removeItem(at: staging) }
        try fm.createDirectory(at: staging, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: staging) }
        for (index, part) in asset.parts.enumerated() {
            let source = partURL(file, index: index)
            try verify(source, part: part)
            if let name = part.output {
                try inflate(source, to: staging.appendingPathComponent(name), size: part.disk)
            }
        }
        if asset.parts.count > 1 {
            let target = root.appendingPathComponent(asset.id)
            // A pre-release two-file pack may still be present. Replace it
            // only after every new part has passed verification.
            if fm.fileExists(atPath: target.path) {
                _ = try fm.replaceItemAt(target, withItemAt: staging)
            } else {
                try fm.moveItem(at: staging, to: target)
            }
            return
        }
        guard let stream = BZ2_bzopen(file.path, "rb") else { throw InstallError.invalid }
        defer { BZ2_bzclose(stream) }
        func read(_ count: Int) throws -> Data {
            var data = Data(count: count)
            let n = data.withUnsafeMutableBytes { BZ2_bzread(stream, $0.baseAddress, Int32(count)) }
            guard n == count else { throw InstallError.invalid }
            return data
        }
        var required = Set(asset.files)
        var budget = asset.disk + 32 * 1024 * 1024
        while !required.isEmpty {
            let header = try read(512)
            func field(_ bounds: Range<Int>) -> String {
                String(decoding: header[bounds].prefix { $0 != 0 }, as: UTF8.self)
            }
            guard !header.allSatisfy({ $0 == 0 }),
                  let size = Int(field(124..<136).trimmingCharacters(in: .whitespaces), radix: 8),
                  size >= 0, size <= budget else { throw InstallError.invalid }
            budget -= Int64(size)
            let name = field(0..<100)
            var output: FileHandle?
            // Never use an archive path or link as a destination.
            if let leaf = required.first(where: { name == asset.id + "/" + $0 }),
               header[156] == 0 || header[156] == 48 {
                let target = staging.appendingPathComponent(leaf)
                guard size > 0, fm.createFile(atPath: target.path, contents: nil) else { throw InstallError.storage }
                output = try FileHandle(forWritingTo: target)
                required.remove(leaf)
            }
            var left = size
            while left > 0 {
                let block = try read(min(left, 65536))
                try output?.write(contentsOf: block)
                left -= block.count
            }
            try output?.close()
            if size % 512 != 0 { _ = try read(512 - size % 512) }
        }
        try fm.moveItem(at: staging, to: root.appendingPathComponent(asset.id))
    }
}
