// Draws the nolid icon (1024 px): a closed laptop, seen from the front, with its awake light on.
//   swift scripts/make_icon.swift <out.png> [--transparent]
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let out = CommandLine.arguments.dropFirst().first ?? "icon.png"
let size = 1024
let cs = CGColorSpaceCreateDeviceRGB()
let ctx = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0, space: cs,
                    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
func c(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat, _ a: CGFloat = 1) -> CGColor { CGColor(red: r / 255, green: g / 255, blue: b / 255, alpha: a) }
let s = CGFloat(size)

// Night sky.
let bg = CGGradient(colorsSpace: cs, colors: [c(28, 38, 84), c(10, 14, 34)] as CFArray, locations: [0, 1])!
ctx.drawLinearGradient(bg, start: CGPoint(x: 0, y: s), end: CGPoint(x: s * 0.4, y: 0), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])

// Warm glow behind the laptop.
let glow = CGGradient(colorsSpace: cs, colors: [c(255, 158, 51, 0.45), c(255, 158, 51, 0)] as CFArray, locations: [0, 1])!
ctx.drawRadialGradient(glow, startCenter: CGPoint(x: s / 2, y: s * 0.47), startRadius: 0,
                       endCenter: CGPoint(x: s / 2, y: s * 0.47), endRadius: s * 0.42, options: [])

// The closed lid: a thick rounded slab, and the thinner base under it.
let lid = CGRect(x: s * 0.17, y: s * 0.45, width: s * 0.66, height: s * 0.085)
ctx.addPath(CGPath(roundedRect: lid, cornerWidth: s * 0.03, cornerHeight: s * 0.03, transform: nil))
let metal = CGGradient(colorsSpace: cs, colors: [c(236, 240, 248), c(176, 186, 206)] as CFArray, locations: [0, 1])!
ctx.saveGState(); ctx.clip()
ctx.drawLinearGradient(metal, start: CGPoint(x: 0, y: lid.maxY), end: CGPoint(x: 0, y: lid.minY), options: [])
ctx.restoreGState()
let base = CGRect(x: s * 0.13, y: s * 0.405, width: s * 0.74, height: s * 0.05)
ctx.addPath(CGPath(roundedRect: base, cornerWidth: s * 0.025, cornerHeight: s * 0.025, transform: nil))
ctx.setFillColor(c(120, 132, 160)); ctx.fillPath()
// The hinge notch.
let notch = CGRect(x: s * 0.43, y: s * 0.425, width: s * 0.14, height: s * 0.018)
ctx.addPath(CGPath(roundedRect: notch, cornerWidth: s * 0.009, cornerHeight: s * 0.009, transform: nil))
ctx.setFillColor(c(92, 102, 128)); ctx.fillPath()

// The awake light, with a halo.
let dot = CGPoint(x: s / 2, y: s * 0.655)
let halo = CGGradient(colorsSpace: cs, colors: [c(255, 190, 90, 0.9), c(255, 158, 51, 0)] as CFArray, locations: [0, 1])!
ctx.drawRadialGradient(halo, startCenter: dot, startRadius: 0, endCenter: dot, endRadius: s * 0.15, options: [])
ctx.setFillColor(c(255, 196, 92))
ctx.fillEllipse(in: CGRect(x: dot.x - s * 0.055, y: dot.y - s * 0.055, width: s * 0.11, height: s * 0.11))
ctx.setFillColor(c(255, 240, 200))
ctx.fillEllipse(in: CGRect(x: dot.x - s * 0.022, y: dot.y - s * 0.005, width: s * 0.044, height: s * 0.044))

let img = ctx.makeImage()!
let dest = CGImageDestinationCreateWithURL(URL(fileURLWithPath: out) as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(dest, img, nil)
CGImageDestinationFinalize(dest)
print("wrote \(out)")
