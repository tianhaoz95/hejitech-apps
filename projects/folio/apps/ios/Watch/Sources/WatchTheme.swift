import SwiftUI

/// Folio's Bauhaus palette adapted for Apple Watch's OLED black display.
enum WatchPalette {
    static let accent = Color(red: 0x8F / 255, green: 0x9B / 255, blue: 0xFF / 255)
    static let coral = Color(red: 0xF2 / 255, green: 0x5C / 255, blue: 0x3B / 255)
    static let mustard = Color(red: 0xF2 / 255, green: 0xB6 / 255, blue: 0x30 / 255)
    static let green = Color(red: 0x30 / 255, green: 0xD1 / 255, blue: 0x58 / 255)
    static let card = Color(red: 0x18 / 255, green: 0x1A / 255, blue: 0x22 / 255)
    static let cardHighlight = Color(red: 0x21 / 255, green: 0x25 / 255, blue: 0x38 / 255)
}

/// Compact Bauhaus "F" mark for the Watch's signed-out and Settings screens.
struct FolioWatchMark: View {
    var size: CGFloat = 34

    var body: some View {
        Canvas { ctx, s in
            let w = s.width
            let h = s.height
            let bg = Path(roundedRect: CGRect(x: 0, y: 0, width: w, height: h), cornerRadius: w * 0.25)
            ctx.fill(bg, with: .color(WatchPalette.cardHighlight))

            let bar = Path(roundedRect: CGRect(x: w * 0.22, y: h * 0.19, width: w * 0.18, height: h * 0.62), cornerRadius: w * 0.04)
            ctx.fill(bar, with: .color(WatchPalette.accent))

            var quarter = Path()
            let qx = w * 0.46
            let qy = h * 0.19
            let qr = w * 0.32
            quarter.move(to: CGPoint(x: qx, y: qy))
            quarter.addLine(to: CGPoint(x: qx + qr, y: qy))
            quarter.addArc(center: CGPoint(x: qx, y: qy), radius: qr, startAngle: .degrees(0), endAngle: .degrees(90), clockwise: false)
            quarter.closeSubpath()
            ctx.fill(quarter, with: .color(WatchPalette.coral))

            let dotR = w * 0.115
            let dot = Path(ellipseIn: CGRect(x: w * 0.60 - dotR, y: h * 0.68 - dotR, width: dotR * 2, height: dotR * 2))
            ctx.fill(dot, with: .color(WatchPalette.mustard))
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

enum WatchDate {
    static func shortRelative(_ date: Date, now: Date = Date()) -> String {
        let delta = max(0, Int(now.timeIntervalSince(date)))
        if delta < 60 { return "now" }
        if delta < 3600 { return "\(delta / 60)m" }
        if delta < 86_400 { return "\(delta / 3600)h" }
        let days = delta / 86_400
        if days < 30 { return "\(days)d" }
        return "\(days / 30)mo"
    }
}
