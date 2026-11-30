import SwiftUI
import Combine

/// Central observable state manager for TinyTouch
final class AppState: ObservableObject {
    @Published var currentMode: GameMode = .bubbles {
        didSet {
            if currentMode == .lullaby {
                SoundManager.shared.startLullaby()
            } else if oldValue == .lullaby {
                SoundManager.shared.stopLullaby()
            }
            WatchConnectivityManager.shared.sendStatusUpdate()
        }
    }
    
    // Parent Preferences (changed on the watch's parent dashboard, or synced from the iPhone)
    @Published var soundEnabled: Bool = true {
        didSet {
            SoundManager.shared.isSoundEnabled = soundEnabled
            rememberParentChange()
        }
    }
    @Published var voiceEnabled: Bool = true {
        didSet {
            SoundManager.shared.isVoiceEnabled = voiceEnabled
            rememberParentChange()
        }
    }
    @Published var hapticsEnabled: Bool = true {
        didSet {
            HapticsManager.shared.isEnabled = hapticsEnabled
            rememberParentChange()
        }
    }
    @Published var lowStimulation: Bool = false {
        didSet { rememberParentChange() }
    }
    @Published var lockHoldDuration: Double = 3.0 { // 3.0 or 5.0 seconds
        didSet { rememberParentChange() }
    }
    @Published var volumeLevel: Double = 0.8 { // 0.3 (Quiet), 0.8 (Normal), 1.0 (Loud)
        didSet {
            SoundManager.shared.volume = Float(volumeLevel)
            rememberParentChange()
        }
    }

    /// True while WatchConnectivityManager applies settings from the iPhone: those carry the
    /// iPhone's own change time (see SettingsSync) and aren't a change made on the watch.
    var isApplyingPhoneSettings = false
    
    // Session Timer
    @Published var selectedTimerMinutes: Int = 0 // 0 = unlimited
    @Published var remainingSeconds: Int = 0
    @Published var isTimerActive: Bool = false
    /// Epoch seconds when the active play timer expires (0 when inactive), synced so the phone ticks live.
    var timerEndsAt: Double = 0
    
    // Modals & Navigation
    @Published var isParentMenuOpen: Bool = false
    @Published var isParentGuideOpen: Bool = false
    @Published var showCoPlayBanner: Bool = true
    
    // Play Metrics
    @Published var sessionTouchesCount: Int = 0
    @Published var sessionStartTime: Date = Date()
    
    private var timerCancellable: AnyCancellable?
    
    init() {
        let defaults = UserDefaults.standard
        if let savedMode = defaults.string(forKey: "tinyTouch_mode"), let mode = GameMode(rawValue: savedMode) {
            currentMode = mode
        }
        if defaults.object(forKey: "tinyTouch_sound") != nil {
            soundEnabled = defaults.bool(forKey: "tinyTouch_sound")
        }
        if defaults.object(forKey: "tinyTouch_voice") != nil {
            voiceEnabled = defaults.bool(forKey: "tinyTouch_voice")
        }
        if defaults.object(forKey: "tinyTouch_haptics") != nil {
            hapticsEnabled = defaults.bool(forKey: "tinyTouch_haptics")
        }
        if defaults.object(forKey: "tinyTouch_lowStim") != nil {
            lowStimulation = defaults.bool(forKey: "tinyTouch_lowStim")
        }
        if defaults.object(forKey: "tinyTouch_holdDuration") != nil {
            let dur = defaults.double(forKey: "tinyTouch_holdDuration")
            if dur > 0 { lockHoldDuration = dur }
        }
        if defaults.object(forKey: "tinyTouch_volume") != nil {
            let vol = defaults.double(forKey: "tinyTouch_volume")
            if vol > 0 { volumeLevel = vol }
        }
        SoundManager.shared.volume = Float(volumeLevel)
        
        // Support command-line flags for UI testing & screenshots
        if CommandLine.arguments.contains("--mode-animals") {
            currentMode = .animals
        } else if CommandLine.arguments.contains("--mode-soundgarden") {
            currentMode = .soundGarden
        } else if CommandLine.arguments.contains("--mode-sparkles") {
            currentMode = .sparkles
        } else if CommandLine.arguments.contains("--mode-lullaby") {
            currentMode = .lullaby
        }
        
        if CommandLine.arguments.contains("--parent-menu") {
            isParentMenuOpen = true
        }
        if CommandLine.arguments.contains("--parent-guide") {
            isParentMenuOpen = true
            isParentGuideOpen = true
        }
        if CommandLine.arguments.contains("--with-timer") {
            setPlayTimer(minutes: 5)
        }
        
        // Apply pending launch mode if started via AppIntent / Shortcut / URL
        if let launchMode = TinyTouchLaunchRequest.shared.consumePendingMode() {
            currentMode = launchMode
        }
        
        startSession()
        WatchConnectivityManager.shared.attachAppState(self)
    }
    
    func startSession() {
        SessionKeeper.shared.startSession()
        sessionStartTime = Date()
        sessionTouchesCount = 0
        
        // Start background second ticker for timer
        timerCancellable = Timer.publish(every: 1.0, on: .main, in: .common)
            .autoconnect()
            .sink { [weak self] _ in
                self?.onTimerTick()
            }
    }
    
    /// A parent picked a game on the watch's dashboard. The timer's switch to the lullaby isn't
    /// one, so it isn't remembered for the next launch.
    func chooseMode(_ mode: GameMode) {
        currentMode = mode
        rememberParentChange()
    }

    /// Saves the parent's settings so the watch keeps them across launches, and stamps them so a
    /// stale iPhone payload replayed later can't undo them (SettingsSync). The stamp goes to the
    /// iPhone with the next status update, so the companion app adopts the change too.
    private func rememberParentChange() {
        guard !isApplyingPhoneSettings else { return }
        let defaults = UserDefaults.standard
        defaults.set(currentMode.rawValue, forKey: "tinyTouch_mode")
        defaults.set(soundEnabled, forKey: "tinyTouch_sound")
        defaults.set(voiceEnabled, forKey: "tinyTouch_voice")
        defaults.set(hapticsEnabled, forKey: "tinyTouch_haptics")
        defaults.set(lowStimulation, forKey: "tinyTouch_lowStim")
        defaults.set(lockHoldDuration, forKey: "tinyTouch_holdDuration")
        defaults.set(volumeLevel, forKey: "tinyTouch_volume")
        defaults.set(Date().timeIntervalSince1970, forKey: SettingsSync.watchDefaultsKey)
        WatchConnectivityManager.shared.sendStatusUpdate()
    }

    func registerTouch() {
        sessionTouchesCount += 1
        if sessionTouchesCount % 3 == 0 {
            WatchConnectivityManager.shared.sendStatusUpdate()
        }
    }
    
    func setPlayTimer(minutes: Int) {
        selectedTimerMinutes = minutes
        if minutes > 0 {
            remainingSeconds = minutes * 60
            isTimerActive = true
            timerEndsAt = Date().timeIntervalSince1970 + Double(remainingSeconds)
        } else {
            remainingSeconds = 0
            isTimerActive = false
            timerEndsAt = 0
        }
        WatchConnectivityManager.shared.sendStatusUpdate()
    }
    
    private func onTimerTick() {
        guard isTimerActive, remainingSeconds > 0 else { return }
        
        remainingSeconds -= 1
        
        if remainingSeconds == 0 {
            // Timer expired! Smoothly transition into calming Lullaby mode
            isTimerActive = false
            timerEndsAt = 0
            withAnimation(.easeInOut(duration: 1.5)) {
                self.currentMode = .lullaby
            }
            HapticsManager.shared.playGentlePulse()
            WatchConnectivityManager.shared.sendStatusUpdate()
        }
    }
    
    func onParentUnlocked() {
        HapticsManager.shared.playSuccess()
        SoundManager.shared.playUnlockChime()
        withAnimation(.spring()) {
            isParentMenuOpen = true
        }
    }
    
    var formattedRemainingTime: String {
        guard isTimerActive else { return "Off" }
        let mins = remainingSeconds / 60
        let secs = remainingSeconds % 60
        return String(format: "%d:%02d", mins, secs)
    }
}
