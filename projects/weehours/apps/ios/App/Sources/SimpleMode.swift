import LogCore
import SwiftUI

/// Simple mode: a few huge buttons for a grandparent or anyone who just wants to log, and nothing
/// else to wander into. A bottle is one tap (an estimated feed, see `AppModel.logEstimatedBottle`),
/// a diaper is one tap. Only someone who knows the parent PIN can leave it. This iPhone only.
enum SimpleMode {
    static let key = "simpleMode"
    static let pinKey = "simpleModePIN"
}

struct SimpleModeView: View {
    @EnvironmentObject var model: AppModel
    @AppStorage(SimpleMode.key) private var on = false
    @AppStorage(SimpleMode.pinKey) private var pin = ""
    @State private var askingPIN = false
    @State private var now = Date()
    private let tick = Timer.publish(every: 30, on: .main, in: .common).autoconnect()

    var body: some View {
        let babies = model.shown
        VStack(spacing: 14) {
            if babies.count > 1 {
                HStack(spacing: 10) {
                    ForEach(babies) { b in
                        let picked = model.target == [b.id]
                        Button { model.target = [b.id] } label: {
                            Text(b.name).font(.title.bold()).lineLimit(1).minimumScaleFactor(0.6)
                                .frame(maxWidth: .infinity, minHeight: 64)
                                .foregroundStyle(picked ? .white : .primary)
                                .background(picked ? Theme.accent : Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 18))
                        }
                        .accessibilityAddTraits(picked ? .isSelected : [])
                        .accessibilityIdentifier("simpleChild-\(b.name)")
                    }
                }
            } else if let b = babies.first {
                Text(b.name).font(.largeTitle.bold()).frame(maxWidth: .infinity, alignment: .leading)
            }
            Text(lastLine).font(.title3).foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier("simpleLast")
            // the buttons share all the room there is: the bottle half, the diapers the rest
            Button { model.logEstimatedBottle() } label: {
                big("Bottle", "waterbottle.fill", Theme.feed, size: 48)
            }
            .layoutPriority(2)
            .accessibilityIdentifier("simpleBottle")
            HStack(spacing: 12) {
                diaper("wet", "Wet", "drop.fill")
                diaper("dirty", "Dirty", "circle.fill")
            }
            .layoutPriority(1)
            diaper("both", "Wet + dirty", "humidity.fill").layoutPriority(1)
            if let toast = model.toast { done(toast) }
            HStack {
                Spacer()
                Text("Parent").font(.footnote).foregroundStyle(.tertiary)
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .contentShape(Rectangle())
                    .onLongPressGesture(minimumDuration: 2) { askingPIN = true }
                    .accessibilityLabel("Parent: hold to leave simple mode")
                    .accessibilityAddTraits(.isButton)
                    .accessibilityAction { askingPIN = true }
                    .accessibilityIdentifier("simpleParent")
            }
        }
        .buttonStyle(.plain)
        .padding(.horizontal, 18).padding(.top, 8)
        .onAppear { if model.target.count > 1, let first = model.target.first { model.target = [first] } }
        .onReceive(tick) { now = $0 }
        .sheet(isPresented: $askingPIN) {
            PINSheet(title: "Parent PIN", message: "Enter the PIN to go back to the full app.") { entered in
                guard entered == pin else { return false }
                withAnimation(.snappy) { on = false }
                return true
            }
        }
    }

    private func diaper(_ kind: String, _ title: String, _ icon: String) -> some View {
        Button { model.log("diaper", ["kind": .string(kind)]) } label: {
            big(title, icon, Theme.diaper, size: 30)
        }
        .accessibilityIdentifier("simpleDiaper-\(kind)")
    }

    private func big(_ title: String, _ icon: String, _ color: Color, size: CGFloat) -> some View {
        HStack(spacing: 14) {
            Image(systemName: icon).font(.system(size: size * 0.9, weight: .semibold))
            Text(title).font(.system(size: size, weight: .bold, design: .rounded)).lineLimit(1).minimumScaleFactor(0.6)
        }
        .frame(maxWidth: .infinity, minHeight: size * 2.4, maxHeight: size * 6)
        .foregroundStyle(color)
        .background(color.opacity(0.16), in: RoundedRectangle(cornerRadius: 26))
        .overlay(RoundedRectangle(cornerRadius: 26).strokeBorder(color.opacity(0.35), lineWidth: 2))
        .contentShape(RoundedRectangle(cornerRadius: 26))
    }

    /// What was just logged, big, with Undo for a wrong tap.
    private func done(_ toast: AppModel.Toast) -> some View {
        HStack(spacing: 12) {
            Image(systemName: "checkmark.circle.fill").font(.system(size: 34)).foregroundStyle(.green)
            Text(toast.text).font(.title3.weight(.semibold)).lineLimit(2)
            Spacer()
            if let id = toast.undo {
                Button { model.undo(id, together: toast.together) } label: {
                    Text("Undo").font(.title3.bold()).padding(.horizontal, 18).padding(.vertical, 12)
                        .background(Color(.tertiarySystemFill), in: Capsule())
                }
                .accessibilityIdentifier("simpleUndo")
            }
        }
        .padding(16)
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 20))
        .task(id: toast.id) {
            try? await Task.sleep(for: .seconds(10))
            if model.toast?.id == toast.id { withAnimation { model.toast = nil } }
        }
        .accessibilityIdentifier("simpleDone")
    }

    /// "Last feed 2:10 PM (1h 20m ago) · Last diaper …" for the picked child.
    private var lastLine: String {
        guard let id = model.target.first, let log = model.logs[id] else { return "" }
        func ago(_ d: Date) -> String {
            let s = now.timeIntervalSince(d)
            let rel = s < 60 ? "just now" : s < 172_800 ? StatusSnapshot.duration(s) + " ago" : "\(Int(s / 86_400)) days ago"
            return "\(d.formatted(date: .omitted, time: .shortened)) (\(rel))"
        }
        let feed = log.sessions.filter { $0.kind == .bottle || $0.kind == .breast }.compactMap { $0.end ?? $0.start }.max()
        let diaper = log.effective.filter { $0.type == "diaper" }.map(\.occurredAt).max()
        return [feed.map { "Last feed \(ago($0))" }, diaper.map { "Last diaper \(ago($0))" }]
            .compactMap { $0 }.joined(separator: "\n")
    }
}

/// Four digits, checked as soon as the fourth is in. `check` returns whether to close.
struct PINSheet: View {
    let title: String
    let message: String
    let check: (String) -> Bool
    @Environment(\.dismiss) private var dismiss
    @State private var entry = ""
    @State private var wrong = false
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                Text(message).font(.body).foregroundStyle(.secondary).multilineTextAlignment(.center)
                PINField(entry: $entry).focused($focused)
                    .onChange(of: entry) { _, v in
                        guard v.count == 4 else { return }
                        if check(v) { dismiss() } else { wrong = true; entry = "" }
                    }
                if wrong { Text("That's not the PIN.").foregroundStyle(.red) }
                Spacer()
            }
            .padding(24)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .onAppear { focused = true }
        }
        .presentationDetents([.medium])
    }
}

/// A number-pad field that keeps four digits, shown as dots.
struct PINField: View {
    @Binding var entry: String

    var body: some View {
        SecureField("PIN", text: $entry)
            .keyboardType(.numberPad)
            .textContentType(.oneTimeCode)
            .font(.system(size: 34, weight: .bold, design: .monospaced))
            .multilineTextAlignment(.center)
            .frame(maxWidth: 200)
            .padding(.vertical, 10)
            .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 14))
            .onChange(of: entry) { _, v in
                let digits = String(v.filter(\.isNumber).prefix(4))
                if digits != v { entry = digits }
            }
            .accessibilityIdentifier("pinField")
    }
}

/// Settings → Simple mode: what it is, and a PIN (twice) to turn it on.
struct SimpleModeSetup: View {
    @AppStorage(SimpleMode.key) private var on = false
    @AppStorage(SimpleMode.pinKey) private var pin = ""
    @Environment(\.dismiss) private var dismiss
    @State private var first = ""
    @State private var second = ""
    @State private var mismatch = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Label("Only big buttons: Bottle, Wet, Dirty, Wet + dirty", systemImage: "hand.tap.fill")
                    Label("A bottle is one tap: a finished feed ending now, its length guessed from recent bottles. It shows under Needs details on Now, on any phone in the full app, so you can say how much went down or fix the times.", systemImage: "waterbottle.fill")
                    Label("No other screens, so nothing can be changed by mistake", systemImage: "lock.fill")
                    Label("To leave: hold \"Parent\" at the bottom for 2 seconds and enter the PIN", systemImage: "hand.point.up.left.fill")
                } footer: { Text("Good for grandparents and sitters. This iPhone only; it stays on until someone enters the PIN.") }
                Section {
                    PINField(entry: $first).frame(maxWidth: .infinity)
                    PINField(entry: $second).frame(maxWidth: .infinity)
                    if mismatch { Text("The two PINs don't match.").foregroundStyle(.red) }
                } header: { Text("Choose a 4-digit PIN, twice") } footer: {
                    Text("Keep it to yourself. If it's forgotten, the only way out is deleting and reinstalling the app, and a household that isn't signed in loses its entries.")
                }
            }
            .navigationTitle("Simple mode")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                // up here, where the number pad can't cover it
                ToolbarItem(placement: .confirmationAction) {
                    Button("Start") {
                        guard first == second else { mismatch = true; second = ""; return }
                        pin = first
                        dismiss()
                        withAnimation(.snappy) { on = true }
                    }
                    .bold()
                    .disabled(first.count != 4 || second.count != 4)
                    .accessibilityIdentifier("simpleStart")
                }
            }
        }
    }
}
