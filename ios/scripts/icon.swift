import Foundation
import CoreGraphics
import ImageIO

// Same five round strokes as ic_brand.xml, on an opaque iOS app icon.
let url = URL(fileURLWithPath: "Assets.xcassets/AppIcon.appiconset")
try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
guard let context = CGContext(data: nil, width: 1024, height: 1024, bitsPerComponent: 8,
    bytesPerRow: 4096, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
    else { throw CocoaError(.fileWriteUnknown) }
context.setFillColor(red: 0.06, green: 0.18, blue: 0.17, alpha: 1)
context.fill(CGRect(x: 0, y: 0, width: 1024, height: 1024))
context.setStrokeColor(red: 0.506, green: 0.945, blue: 0.773, alpha: 1)
context.setLineWidth(76)
context.setLineCap(.round)
for (i, h) in [65, 185, 272, 124, 52].enumerated() {
    context.move(to: CGPoint(x: 224 + 144 * i, y: 512 - h))
    context.addLine(to: CGPoint(x: 224 + 144 * i, y: 512 + h))
}
context.strokePath()
let target = url.appendingPathComponent("Icon.png") as CFURL
guard let image = context.makeImage(), let writer = CGImageDestinationCreateWithURL(target, "public.png" as CFString, 1, nil)
    else { throw CocoaError(.fileWriteUnknown) }
CGImageDestinationAddImage(writer, image, nil)
guard CGImageDestinationFinalize(writer) else { throw CocoaError(.fileWriteUnknown) }
let contents = #"{"images":[{"filename":"Icon.png","idiom":"universal","platform":"ios","size":"1024x1024"}],"info":{"author":"xcode","version":1}}"#
try contents.write(to: url.appendingPathComponent("Contents.json"), atomically: true, encoding: .utf8)
