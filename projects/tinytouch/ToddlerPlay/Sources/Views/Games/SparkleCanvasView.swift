import SwiftUI

struct SparkleParticle: Identifiable {
    let id = UUID()
    var x: CGFloat
    var y: CGFloat
    var vx: CGFloat
    var vy: CGFloat
    var color: Color
    var size: CGFloat
    var opacity: Double = 1.0
    var rotation: Double
}

struct SparkleCanvasView: View {
    @EnvironmentObject var appState: AppState
    
    @State private var particles: [SparkleParticle] = []
    @State private var crownAngle: Double = 0.0
    @State private var lastSparkleSoundTime: Date = Date()
    @State private var timer = Timer.publish(every: 0.04, on: .main, in: .common).autoconnect()
    
    private let rainbowColors: [Color] = [
        .red, .orange, .yellow, .green, .cyan, .blue, .purple, .pink
    ]
    
    private let calmSparkleColors: [Color] = [
        Color(red: 0.82, green: 0.62, blue: 0.68),
        Color(red: 0.85, green: 0.78, blue: 0.55),
        Color(red: 0.58, green: 0.78, blue: 0.68),
        Color(red: 0.56, green: 0.72, blue: 0.84),
        Color(red: 0.72, green: 0.62, blue: 0.84)
    ]
    
    private var activeColors: [Color] {
        appState.lowStimulation ? calmSparkleColors : rainbowColors
    }
    
    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.black.ignoresSafeArea()
                
                // Floating particles
                ForEach(particles) { p in
                    StarShape(points: 4, smoothness: 0.3)
                        .fill(p.color)
                        .frame(width: p.size, height: p.size)
                        .rotationEffect(.degrees(p.rotation))
                        .opacity(p.opacity)
                        .shadow(color: p.color.opacity(0.8), radius: 4)
                        .position(x: p.x, y: p.y)
                }
                
                // Gentle hint prompt if screen is quiet
                if particles.isEmpty {
                    VStack(spacing: 6) {
                        Image(systemName: "hand.draw.fill")
                            .font(.system(size: 32))
                            .foregroundColor(.yellow.opacity(0.6))
                        Text("Touch & Draw")
                            .font(.system(size: 13, weight: .bold, design: .rounded))
                            .foregroundColor(.white.opacity(0.5))
                    }
                    .transition(.opacity)
                }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        handleDrag(at: value.location, in: geo.size)
                    }
            )
            .focusable()
            .digitalCrownRotation(
                $crownAngle,
                from: -720.0,
                through: 720.0,
                by: 15.0,
                sensitivity: .high,
                isContinuous: true,
                isHapticFeedbackEnabled: true
            )
            .onChange(of: crownAngle) { _, newAngle in
                spawnCrownVortex(angle: newAngle, center: CGPoint(x: geo.size.width / 2, y: geo.size.height / 2))
            }
            .onReceive(timer) { _ in
                updateParticles()
            }
        }
    }
    
    private func handleDrag(at point: CGPoint, in size: CGSize) {
        appState.registerTouch()
        
        // Spawn cluster of sparkles (calmer, fewer, and slower in low-stimulation mode)
        let count = appState.lowStimulation ? 1 : 3
        let drift: ClosedRange<CGFloat> = appState.lowStimulation ? -1.0...1.0 : -2.5...2.5
        for _ in 0..<count {
            let color = activeColors.randomElement() ?? .yellow
            let vx = CGFloat.random(in: drift)
            let vy = CGFloat.random(in: drift)
            let particle = SparkleParticle(
                x: point.x + CGFloat.random(in: -8...8),
                y: point.y + CGFloat.random(in: -8...8),
                vx: vx,
                vy: vy,
                color: color,
                size: CGFloat.random(in: 10...22),
                rotation: Double.random(in: 0...360)
            )
            particles.append(particle)
        }
        
        // Throttle sound and haptics so it sounds musical, not overwhelming
        let now = Date()
        if now.timeIntervalSince(lastSparkleSoundTime) > (appState.lowStimulation ? 0.28 : 0.18) {
            lastSparkleSoundTime = now
            HapticsManager.shared.playTap()
            SoundManager.shared.playSparkle()
        }
    }
    
    private func spawnCrownVortex(angle: Double, center: CGPoint) {
        HapticsManager.shared.playCrownTick()
        let rad = angle * .pi / 180.0
        let r: CGFloat = CGFloat.random(in: 20...60)
        let color = activeColors.randomElement() ?? .cyan
        let velocityScale: CGFloat = appState.lowStimulation ? 0.7 : 1.5
        let p = SparkleParticle(
            x: center.x + cos(rad) * r,
            y: center.y + sin(rad) * r,
            vx: -sin(rad) * velocityScale,
            vy: cos(rad) * velocityScale,
            color: color,
            size: CGFloat.random(in: 12...24),
            rotation: angle
        )
        particles.append(p)
    }
    
    private func updateParticles() {
        let fadeStep = appState.lowStimulation ? 0.025 : 0.04
        let rotStep = appState.lowStimulation ? 1.5 : 4.0
        let maxCount = appState.lowStimulation ? 25 : 50
        for i in particles.indices {
            particles[i].x += particles[i].vx
            particles[i].y += particles[i].vy
            particles[i].opacity -= fadeStep
            particles[i].rotation += rotStep
            particles[i].size = max(0, particles[i].size - 0.15)
        }
        particles.removeAll { $0.opacity <= 0 || $0.size <= 0 }
        
        // Cap max particles to ensure 60fps performance on watch
        if particles.count > maxCount {
            particles.removeFirst(particles.count - maxCount)
        }
    }
}
