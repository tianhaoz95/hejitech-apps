import Foundation
import CoreImage

/// The modules of a QR code (true = dark), from Core Image's generator.
enum QRModules {
  static func make(_ text: String) -> [[Bool]]? {
    guard let f = CIFilter(name: "CIQRCodeGenerator") else { return nil }
    f.setValue(Data(text.utf8), forKey: "inputMessage")
    f.setValue("M", forKey: "inputCorrectionLevel")
    guard let image = f.outputImage else { return nil }
    let w = Int(image.extent.width), h = Int(image.extent.height)
    guard w > 0, h > 0, let cg = CIContext().createCGImage(image, from: image.extent) else { return nil }
    var pixels = [UInt8](repeating: 0, count: w * h)
    guard let ctx = CGContext(data: &pixels, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                              space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return nil }
    ctx.interpolationQuality = .none
    ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
    // Core Image adds a 1-module white border; keep it out (the renderer adds its own).
    var rows: [[Bool]] = []
    for y in 0..<h { rows.append((0..<w).map { pixels[y * w + $0] < 128 }) }
    while let first = rows.first, !first.contains(true) { rows.removeFirst() }
    while let last = rows.last, !last.contains(true) { rows.removeLast() }
    let left = rows.map { $0.firstIndex(of: true) ?? Int.max }.min() ?? 0
    let right = rows.map { $0.lastIndex(of: true) ?? 0 }.max() ?? 0
    return rows.map { Array($0[left...right]) }
  }
}
