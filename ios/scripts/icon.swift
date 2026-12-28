import AppKit

// Same five round strokes as ic_brand.xml, on an opaque iOS app icon.
let url = URL(fileURLWithPath: "Assets.xcassets/AppIcon.appiconset")
try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
let image = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: 1024, pixelsHigh: 1024,
    bitsPerSample: 8, samplesPerPixel: 3, hasAlpha: false, isPlanar: false,
    colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
let context = NSGraphicsContext(bitmapImageRep: image)!.cgContext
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
try image.representation(using: .png, properties: [:])!.write(to: url.appendingPathComponent("Icon.png"))
let contents = #"{"images":[{"filename":"Icon.png","idiom":"universal","platform":"ios","size":"1024x1024"}],"info":{"author":"xcode","version":1}}"#
try contents.write(to: url.appendingPathComponent("Contents.json"), atomically: true, encoding: .utf8)
