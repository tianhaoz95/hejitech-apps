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
                            Text(b.name).font(.system(size: 34, weight: .bold, design: .rounded)).lineLimit(1).minimumScaleFactor(0.6)
                                .frame(maxWidth: .infinity, minHeight: 76)
                                .foregroundStyle(picked ? .white : .primary)
                                .background(picked ? Theme.accent : Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 18))
                        }
                        .accessibilityAddTraits(picked ? .isSelected : [])
                        .accessibilityIdentifier("simpleChild-\(b.name)")
                    }
                }
            } else if let b = babies.first {
                Text(b.name).font(.system(size: 44, weight: .bold, design: .rounded)).frame(maxWidth: .infinity, alignment: .leading)
            }
            Text(lastLine).font(.system(size: 24, weight: .medium)).foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier("simpleLast")
            // the buttons share all the room there is: the bottle half, the diapers the rest
            Button { model.logEstimatedBottle() } label: {
                big("Bottle", [("waterbottle.fill", Theme.feed)], Theme.feed, size: 60)
            }
            .layoutPriority(2)
            .accessibilityIdentifier("simpleBottle")
            HStack(spacing: 12) {
                diaper("wet", "Wet", [Self.wet])
                diaper("dirty", "Dirty", [Self.dirty])
            }
            .layoutPriority(1)
            diaper("both", "Wet + dirty", [Self.wet, Self.dirty]).layoutPriority(1)
            if let toast = model.toast { done(toast) }
            HStack {
                Spacer()
                Text("Parent").font(.subheadline).foregroundStyle(.tertiary)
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

    /// Wet is a blue drop, dirty a brown blob: told apart by colour as well as by word.
    static let wet = ("drop.fill", Theme.diaper)
    static let dirty = ("circle.fill", Color(red: 0.55, green: 0.36, blue: 0.2))

    private func diaper(_ kind: String, _ title: String, _ icons: [(String, Color)]) -> some View {
        Button { model.log("diaper", ["kind": .string(kind)]) } label: {
            big(title, icons, Theme.diaper, size: 42)
        }
        .accessibilityIdentifier("simpleDiaper-\(kind)")
    }

    /// A large icon over a large word, as big as the button lets them be.
    private func big(_ title: String, _ icons: [(String, Color)], _ color: Color, size: CGFloat) -> some View {
        VStack(spacing: size * 0.18) {
            HStack(spacing: size * 0.3) {
                ForEach(icons.indices, id: \.self) { i in
                    Image(systemName: icons[i].0).font(.system(size: size * 1.1, weight: .semibold)).foregroundStyle(icons[i].1)
                }
            }
            .minimumScaleFactor(0.5)
            Text(title).font(.system(size: size, weight: .heavy, design: .rounded)).lineLimit(1).minimumScaleFactor(0.8)
                .layoutPriority(1)
        }
        .padding(10)
        .frame(maxWidth: .infinity, minHeight: size * 2.6, maxHeight: size * 6)
        .foregroundStyle(color)
        .background(color.opacity(0.16), in: RoundedRectangle(cornerRadius: 26))
        .overlay(RoundedRectangle(cornerRadius: 26).strokeBorder(color.opacity(0.35), lineWidth: 2))
        .contentShape(RoundedRectangle(cornerRadius: 26))
    }

    /// What was just logged, big, with Undo for a wrong tap.
    private func done(_ toast: AppModel.Toast) -> some View {
        HStack(spacing: 12) {
            Image(systemName: "checkmark.circle.fill").font(.system(size: 44)).foregroundStyle(.green)
            Text(toast.text).font(.system(size: 26, weight: .bold)).lineLimit(2).minimumScaleFactor(0.7)
            Spacer()
            if let id = toast.undo {
                Button { model.undo(id, together: toast.together) } label: {
                    Text("Undo").font(.system(size: 26, weight: .bold)).padding(.horizontal, 22).padding(.vertical, 14)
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
