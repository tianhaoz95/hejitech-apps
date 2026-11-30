// Draws the app icon: a calendar page whose lower blocks are dashed (placed by agents), with a
// plane taking off. `swift scripts/make_icon.swift <out.png>` (1024×1024, no alpha).
import AppKit

let out = CommandLine.arguments.dropFirst().first ?? "icon-1024.png"
let S: CGFloat = 1024
let cs = CGColorSpaceCreateDeviceRGB()
let ctx = CGContext(data: nil, width: Int(S), height: Int(S), bitsPerComponent: 8, bytesPerRow: 0, space: cs, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
ctx.translateBy(x: 0, y: S); ctx.scaleBy(x: 1, y: -1) // top-left origin

func rgb(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat, _ a: CGFloat = 1) -> CGColor { CGColor(colorSpace: cs, components: [r / 255, g / 255, b / 255, a])! }

// Background: deep violet gradient.
let grad = CGGradient(colorsSpace: cs, colors: [rgb(124, 77, 255), rgb(64, 36, 170)] as CFArray, locations: [0, 1])!
ctx.drawLinearGradient(grad, start: CGPoint(x: 0, y: 0), end: CGPoint(x: S, y: S), options: [])

// Calendar page.
let page = CGRect(x: 212, y: 250, width: 600, height: 560)
ctx.setFillColor(rgb(255, 255, 255))
ctx.addPath(CGPath(roundedRect: page, cornerWidth: 70, cornerHeight: 70, transform: nil)); ctx.fillPath()
// Header band.
ctx.saveGState()
ctx.addPath(CGPath(roundedRect: page, cornerWidth: 70, cornerHeight: 70, transform: nil)); ctx.clip()
ctx.setFillColor(rgb(255, 69, 58)); ctx.fill(CGRect(x: page.minX, y: page.minY, width: page.width, height: 120))
ctx.restoreGState()
// Your block (solid blue).
ctx.setFillColor(rgb(10, 132, 255))
ctx.addPath(CGPath(roundedRect: CGRect(x: 272, y: 430, width: 480, height: 110), cornerWidth: 26, cornerHeight: 26, transform: nil)); ctx.fillPath()
// Agent block (dashed violet).
ctx.setStrokeColor(rgb(124, 77, 255)); ctx.setLineWidth(18); ctx.setLineDash(phase: 0, lengths: [42, 26])
ctx.addPath(CGPath(roundedRect: CGRect(x: 281, y: 589, width: 462, height: 150), cornerWidth: 26, cornerHeight: 26, transform: nil)); ctx.strokePath()
ctx.setLineDash(phase: 0, lengths: [])

// Plane taking off from the top-right corner.
if let sym = NSImage(systemSymbolName: "airplane.departure", accessibilityDescription: nil)?.withSymbolConfiguration(.init(pointSize: 300, weight: .bold)) {
  var r = CGRect(x: 0, y: 0, width: sym.size.width, height: sym.size.height)
  if let cg = sym.cgImage(forProposedRect: &r, context: nil, hints: nil) {
    let w: CGFloat = 330, h = w * CGFloat(cg.height) / CGFloat(cg.width)
    let rect = CGRect(x: 600, y: 150, width: w, height: h)
    ctx.saveGState()
    ctx.translateBy(x: 0, y: rect.midY * 2); ctx.scaleBy(x: 1, y: -1)
    // Halo so the plane reads over the page edge.
    ctx.clip(to: rect, mask: cg)
    ctx.setFillColor(rgb(255, 255, 255)); ctx.fill(rect)
    ctx.restoreGState()
  }
}

let img = ctx.makeImage()!
let rep = NSBitmapImageRep(cgImage: img)
try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: out))
print("wrote \(out)")
