import AVFoundation
import NolidKit
import SwiftUI
import VisionKit

struct PairView: View {
  @EnvironmentObject var link: LinkModel
  @Environment(\.dismiss) private var dismiss
  @State private var error: String?
  @State private var paired: Pairing?

  var body: some View {
    NavigationStack {
      VStack(spacing: 18) {
        if let p = paired {
          Spacer()
          Image(systemName: "checkmark.circle.fill").font(.system(size: 64)).foregroundStyle(.green)
          Text("Paired with \(p.name)").font(.title2.bold())
          Text("Keep this iPhone near the Mac (Bluetooth range). Updates arrive even when the app is closed.")
            .multilineTextAlignment(.center).foregroundStyle(.secondary)
          Spacer()
          Button("Done") { dismiss() }.buttonStyle(.borderedProminent)
        } else {
          Text("Run **nolid pair** on your Mac and point the camera at the code.")
            .multilineTextAlignment(.center)
          Scanner { found($0) }
            .frame(maxWidth: .infinity).frame(height: 340)
            .clipShape(RoundedRectangle(cornerRadius: 16))
          Button {
            found(UIPasteboard.general.string ?? "")
          } label: { Label("Paste the nolid:// link instead", systemImage: "doc.on.clipboard") }
          if let error { Text(error).font(.footnote).foregroundStyle(.red) }
          Spacer()
        }
      }
      .padding()
      .navigationTitle("Pair a Mac")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
    }
  }

  func found(_ text: String) {
    guard paired == nil else { return }
    if let p = link.pair(text) {
      UINotificationFeedbackGenerator().notificationOccurred(.success)
      paired = p
    } else {
      error = "That isn't a nolid pairing code. Run nolid pair on the Mac."
    }
  }
}

/// The camera, reading QR codes (VisionKit).
struct Scanner: UIViewControllerRepresentable {
  let onCode: (String) -> Void

  func makeUIViewController(context: Context) -> UIViewController {
    guard DataScannerViewController.isSupported else {
      let vc = UIHostingController(rootView: Text("This iPhone can't scan codes. Paste the link instead.").padding())
      return vc
    }
    let vc = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])], qualityLevel: .balanced,
                                       recognizesMultipleItems: false, isHighFrameRateTrackingEnabled: false, isHighlightingEnabled: true)
    vc.delegate = context.coordinator
    try? vc.startScanning()
    return vc
  }

  func updateUIViewController(_ vc: UIViewController, context: Context) {}
  func makeCoordinator() -> Coordinator { Coordinator(onCode: onCode) }

  final class Coordinator: NSObject, DataScannerViewControllerDelegate {
    let onCode: (String) -> Void
    init(onCode: @escaping (String) -> Void) { self.onCode = onCode }
    func dataScanner(_ s: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
      for case .barcode(let b) in items { if let v = b.payloadStringValue, v.hasPrefix("nolid://") { onCode(v); s.stopScanning() } }
    }
  }
}
