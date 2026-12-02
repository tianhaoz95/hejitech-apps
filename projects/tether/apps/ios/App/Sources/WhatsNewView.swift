import SwiftUI

struct WhatsNewItem: Identifiable {
    let id = UUID()
    let icon: String
    let title: String
    let description: String
}

struct ReleaseNotes: Identifiable {
    let version: String
    let date: String
    let items: [WhatsNewItem]
    var id: String { version }
}

struct WhatsNewView: View {
    @Environment(\.dismiss) private var dismiss

    static let currentVersion = "0.1.29"
    static let lastSeenVersionKey = "last_seen_whats_new_version"

    static let releases: [ReleaseNotes] = [
        ReleaseNotes(version: "0.1.29", date: "December 2026", items: [
            WhatsNewItem(
                icon: "person.badge.key.fill",
                title: "Google Sign-In & Embedded Popup Fixes",
                description: "Virtual-cursor clicks now reach inside embedded iframes (like Google's sign-in callout), keep OAuth popups alive in an in-pane overlay, account for page zoom, and send a full desktop Safari user agent."
            ),
            WhatsNewItem(
                icon: "safari.fill",
                title: "Quick Safari Handoff for Passkeys",
                description: "When a site requests a passkey blocked by iOS in embedded web views, the warning banner now offers a one-tap Open in Safari button."
            ),
        ]),
        ReleaseNotes(version: "0.1.28", date: "November 2026", items: [
            WhatsNewItem(
                icon: "cursorarrow.click",
                title: "No More Pop-Ups Under the Cursor",
                description: "On the external monitor, choosing an SSH host, a new tab's tool, space options and web page drop-downs now open in Tether's own dialogs, so the cursor always stays on top and can click them. Date, time and color fields take typed values, and the Files picker opens on your phone."
            ),
        ]),
        ReleaseNotes(version: "0.1.27", date: "November 2026", items: [
            WhatsNewItem(
                icon: "display",
                title: "Monitor Desktop on iOS 27",
                description: "Plugging in a USB-C or AirPlay monitor shows the full Tether desktop again instead of mirroring your phone, using the new way iOS 27 hands external displays to apps."
            ),
        ]),
        ReleaseNotes(version: "0.1.26", date: "November 2026", items: [
            WhatsNewItem(
                icon: "display",
                title: "External Display Detection & Keyboard Fix",
                description: "Declared the iOS external display scene manifest so plugged-in monitors are detected reliably instead of mirroring, and fixed the iOS system keyboard staying stuck open on launch."
            ),
            WhatsNewItem(
                icon: "terminal.fill",
                title: "256-Color SSH Terminal & Smarter Closing",
                description: "SSH terminals now render full xterm-256color ANSI styles (colors, bold, underline), handle OSC/escape sequences cleanly without lag, and ask before closing a live SSH session."
            ),
            WhatsNewItem(
                icon: "magnifyingglass",
                title: "Find in Page, Zoom & Web Dialogs",
                description: "Press ⌘F to search inside any web tab, use ⌘+/⌘−/⌘0 to zoom web pages or resize terminal fonts, navigate with ⌘[/⌘], and interact with JavaScript alerts, confirms, and prompts directly on the external monitor."
            ),
            WhatsNewItem(
                icon: "arrow.uturn.backward.circle.fill",
                title: "Reopen Closed Tabs & Folder Actions",
                description: "Accidentally closed a tab? Press ⌘⇧T or use the Command Palette to reopen it. Double-tap any split divider to reset 50/50, and manage folders directly in the Files pane."
            ),
            WhatsNewItem(
                icon: "wrench.and.screwdriver.fill",
                title: "Major Stability & Trackpad Fixes",
                description: "Fixed web tab memory leaks, duplicate external display windows, double-click web navigation, 3-finger gesture conflicts, background workspace saving, and WebKit crash auto-recovery."
            ),
        ]),
        ReleaseNotes(version: "0.1.25", date: "November 2026", items: [
            WhatsNewItem(
                icon: "hammer",
                title: "Ready for iOS 27",
                description: "Tether is now built with the iOS 27 SDK."
            ),
        ]),
        ReleaseNotes(version: "0.1.24", date: "October 2026", items: [
            WhatsNewItem(
                icon: "character.cursor.ibeam",
                title: "Type Into Web Fields From the Phone",
                description: "Click a text field on a web page with the phone trackpad, then type on the phone keyboard: the text now goes into that field, including email and number fields."
            ),
            WhatsNewItem(
                icon: "slider.horizontal.3",
                title: "More Room for the Trackpad",
                description: "The workspace bar and trackpad layout options now sit behind the sliders button in the sidebar, so the trackpad and keyboard fill the screen. Tap the chevrons at the top of the sidebar to tuck it into a small button."
            ),
        ]),
        ReleaseNotes(version: "0.1.23", date: "October 2026", items: [
            WhatsNewItem(
                icon: "hand.draw",
                title: "Thumb Scrolling on the Trackpad Edge",
                description: "Settings → Scrolling now offers Left Edge or Right Edge: slide one thumb along that edge of the phone trackpad to scroll. 2-finger scrolling still works in every mode."
            ),
        ]),
        ReleaseNotes(version: "0.1.22", date: "October 2026", items: [
            WhatsNewItem(
                icon: "cursorarrow.click",
                title: "Every Tab Is Clickable",
                description: "Tapping the phone trackpad now selects any tab on the external monitor, including tabs past the edge of a narrow pane's tab bar. The tab bar keeps its scroll position, scrolls with a two-finger swipe in any direction, and a tap just above or below a tab still picks it."
            ),
        ]),
        ReleaseNotes(version: "0.1.21", date: "October 2026", items: [
            WhatsNewItem(
                icon: "cursorarrow.click",
                title: "External Display Click Crash Fix",
                description: "Clicking a tab or button on the external monitor with the phone trackpad no longer crashes the app."
            ),
        ]),
        ReleaseNotes(version: "0.1.20", date: "October 2026", items: [
            WhatsNewItem(
                icon: "cursorarrow.click",
                title: "External Display Tab Clicking",
                description: "Clicking tab pills, tab close buttons, pane headers, and workspace switchers on external monitor now works reliably with phone trackpad."
            ),
            WhatsNewItem(
                icon: "link",
                title: "Universal Web Link Navigation",
                description: "Overhauled web click simulation with shadow DOM piercing, pointer event sequences, and SPA support so all web buttons and links trigger seamlessly."
            ),
            WhatsNewItem(
                icon: "square.split.2x1",
                title: "Pad + Keys Position Swap & Split Ratio",
                description: "Swap trackpad and virtual keyboard positions (left/right or top/bottom) and customize the split ratio (40%, 50%, 60% or fine slider)."
            ),
        ]),
        ReleaseNotes(version: "0.1.19", date: "October 2026", items: [
            WhatsNewItem(
                icon: "shield.lefthalf.filled",
                title: "Launch Stability Fix",
                description: "Resolved an AutoLayout lifecycle exception that occurred during initial launch before controller subviews completed loading."
            ),
        ]),
        ReleaseNotes(version: "0.1.18", date: "October 2026", items: [
            WhatsNewItem(
                icon: "rectangle.split.2x1.fill",
                title: "Landscape Two-Column Trackpad + Keyboard",
                description: "In landscape, split mode arranges into a convenient 2-column layout: left half is your trackpad surface, right half is the developer virtual keyboard."
            ),
            WhatsNewItem(
                icon: "xmark.circle.fill",
                title: "1-Tap Workspace Closing & ⌘⌥W",
                description: "Close workspaces directly with visible × buttons on external monitor and phone screen pills, or with the ⌘⌥W keyboard shortcut."
            ),
            WhatsNewItem(
                icon: "link.circle.fill",
                title: "Reliable Web Link & Button Clicking",
                description: "Virtual cursor clicks now cleanly navigate web links, invoke buttons, and focus input fields across all desktop web pages."
            ),
            WhatsNewItem(
                icon: "gauge.with.needle.fill",
                title: "Cursor Speed Slider & Zero Scroll Jerk",
                description: "Adjust pointer sensitivity (1.0x - 5.0x) directly in Settings and phone remote options. Removed background gesture interferences for rock-solid cursor steering."
            ),
        ]),
        ReleaseNotes(version: "0.1.17", date: "October 2026", items: [
            WhatsNewItem(
                icon: "rectangle.split.2x1.fill",
                title: "Redesigned Phone Trackpad & Split Keyboard",
                description: "Choose between Full Trackpad or Split Half Trackpad + Half Virtual Keyboard on your phone for simultaneous cursor steering and typing."
            ),
            WhatsNewItem(
                icon: "lock.fill",
                title: "Sidebar Orientation Lock & 4 Directions",
                description: "Lock or unlock the phone interface in any orientation (portrait, upside-down, landscape left, landscape right) with the sidebar lock button."
            ),
            WhatsNewItem(
                icon: "keyboard.fill",
                title: "Always-On Virtual Keyboard",
                description: "Full tactile software keyboard with developer shortcuts, numbers, and symbols that stays visible and usable even when physical keyboards are attached."
            ),
            WhatsNewItem(
                icon: "cursorarrow.rays",
                title: "Smooth Pointer Tracking & Zero Scroll Jerk",
                description: "Separated single-finger pointer pan from two-finger scrolling with clamped steps, eliminating accidental scroll spikes on web pages."
            ),
        ]),
        ReleaseNotes(version: "0.1.16", date: "October 2026", items: [
            WhatsNewItem(
                icon: "menubar.dock.rectangle",
                title: "Bottom Status & Context Ribbon",
                description: "Persistent 26pt status bar at the bottom edge of external displays showing Workspace, Pane number, active tool, interaction mode, and dynamic contextual shortcut hints."
            ),
            WhatsNewItem(
                icon: "square.grid.2x2.fill",
                title: "Direct Pane Jump (⌘1..4) & Non-Colliding Keys",
                description: "Jump straight to any pane with ⌘1..4. Modifiers are strictly separated: ⌃1..4 for spaces, ⌘1..4 for panes, ⌘⌥1..9 for tabs, and ⌃⌥1..4 for layout presets."
            ),
            WhatsNewItem(
                icon: "arrow.triangle.swap",
                title: "Focus History Jump-Back (⌘⌥O / Alt+Tab)",
                description: "Toggle instantly between your two most recently used panes with ⌘⌥O (MRU flip)."
            ),
            WhatsNewItem(
                icon: "macwindow.on.rectangle",
                title: "Tab Switcher HUD (⌃Tab) & Tab Search (⌘P)",
                description: "Step through pane tabs with an interactive card deck overlay on Ctrl+Tab, or fuzzy-search tabs across all workspaces with ⌘P."
            ),
            WhatsNewItem(
                icon: "arrow.up.and.down.and.arrow.left.and.right",
                title: "Modal Resize (⌘⌥R) & Swap (⌘⌥S)",
                description: "Adjust split ratios with arrow keys and live percentage badges in Resize Mode (⌘⌥R), or swap adjacent panes visually in Swap Mode (⌘⌥S)."
            ),
            WhatsNewItem(
                icon: "sparkles",
                title: "Leader Key Ribbon & Smart Omnibar",
                description: "Tmux-style leader actions with Ctrl+Space or Ctrl+B, and instant search engines, bookmarks, and dev ports in the ⌘L address bar dropdown."
            ),
        ]),
        ReleaseNotes(version: "0.1.15", date: "October 2026", items: [
            WhatsNewItem(
                icon: "globe",
                title: "Reliable URL Bar Selection & Input",
                description: "Clicking the browser URL bar now reliably selects all text and keeps the address bar active for typing, preventing iOS from immediately unselecting it."
            ),
            WhatsNewItem(
                icon: "keyboard.fill",
                title: "Physical Keyboard Shortcut Support",
                description: "All global keyboard shortcuts (⌘K palette, ⌘/ shortcuts cheat sheet, ⌘⌥] pane cycling, ⌃→ workspaces, ⌘D split, ⌘T tab, ⌘L url bar, ⌘1..4 presets) now trigger reliably from physical hardware keyboards."
            ),
            WhatsNewItem(
                icon: "terminal.fill",
                title: "Terminal Output & Prompt Alignment",
                description: "The shell prompt now sits naturally directly below previous command output lines instead of being pushed down by trailing blank rows."
            ),
            WhatsNewItem(
                icon: "hand.tap.fill",
                title: "Stable Terminal View on Click",
                description: "Fixed unexpected scrolling and jumping when clicking the terminal tab or switching focus, preserving your exact scroll position."
            ),
        ]),
        ReleaseNotes(version: "0.1.14", date: "October 2026", items: [
            WhatsNewItem(
                icon: "terminal.fill",
                title: "Desktop Terminal Overhaul",
                description: "Terminal now functions like a real desktop terminal with inline command prompt, real command execution (ls, cd, cat, pwd, ps, git), colored directory listings, and no clunky bottom input bar."
            ),
            WhatsNewItem(
                icon: "cursorarrow.click",
                title: "Terminal Click to Focus",
                description: "Clicking anywhere in the terminal focuses input directly without triggering unwanted iOS text selection or loupe handles."
            ),
            WhatsNewItem(
                icon: "globe",
                title: "Reliable Browser URL Bar Selection",
                description: "Fixed URL bar selection so clicking the address bar keeps focus active without being immediately unselected."
            ),
            WhatsNewItem(
                icon: "keyboard.fill",
                title: "Global Keyboard Shortcut Prioritization",
                description: "All global keyboard shortcuts (⌘⌥], ⌃→, ⌘/, ⌘K, ⌘1..4, ⌘D) now reliably trigger their actions instead of being captured as plain text."
            ),
        ]),
        ReleaseNotes(version: "0.1.13", date: "October 2026", items: [
            WhatsNewItem(
                icon: "cursorarrow.rays",
                title: "Native Desktop Modals on External Monitor",
                description: "All dialogs and menus on the external display (Hosts & Keys, Settings, Shortcuts, and Rename) are now fully clickable and operatable by the virtual cursor and physical mouse without getting trapped behind sheets."
            ),
            WhatsNewItem(
                icon: "keyboard.fill",
                title: "Complete Mouseless Navigation",
                description: "Operate Tether entirely without a trackpad: cycle panes with ⌘⌥] / ⌘⌥[ or ⌃`, switch workspaces with ⌃← / ⌃→ or ⌃1..4, and create workspaces with ⌘⇧N."
            ),
            WhatsNewItem(
                icon: "keyboard.badge.ellipsis",
                title: "Shortcuts Cheat Sheet (⌘/)",
                description: "New top bar keyboard button (⌨️) and ⌘/ shortcut displaying a comprehensive cheat sheet of every keyboard command for fast reference."
            ),
            WhatsNewItem(
                icon: "key.fill",
                title: "In-Workspace SSH Hosts & Keys",
                description: "Connect to saved SSH hosts or configure authentication keys directly from the external desktop overlay."
            ),
        ]),
        ReleaseNotes(version: "0.1.12", date: "October 2026", items: [
            WhatsNewItem(
                icon: "hand.point.up.left.and.text.fill",
                title: "Reliable Multi-Finger Swipes",
                description: "Overhauled 3-finger pane focus navigation and 4-finger workspace switching with multi-touch pan recognition, simultaneous gesture arbitration, and haptic feedback."
            ),
            WhatsNewItem(
                icon: "keyboard.fill",
                title: "Workspace Cycling Shortcuts",
                description: "Cycle workspaces from your physical keyboard using ⌃← / ⌃→, ⌘⌥← / ⌘⌥→, or ⌃⌥[ / ⌃⌥]."
            ),
            WhatsNewItem(
                icon: "plus.circle.fill",
                title: "Unified New Tab Menu",
                description: "Clean single plus (+) button with a drop-down menu to open Web Browser, SSH Terminal, or File Explorer tabs, saving screen space."
            ),
            WhatsNewItem(
                icon: "rectangle.split.2x1.fill",
                title: "Compact Split Icon Buttons",
                description: "Space-saving icon buttons for vertical and horizontal splits in the top desktop chrome."
            ),
            WhatsNewItem(
                icon: "display",
                title: "Pure Remote Phone Controller",
                description: "Tether never crowds the phone screen with desktop tiling panes. Shows Settings mode when disconnected, and automatically activates Trackpad mode when an external display connects."
            ),
            WhatsNewItem(
                icon: "terminal.fill",
                title: "Silent Terminal Resizing",
                description: "Removed PTY window-change text chatter when dragging pane dividers or resizing splits."
            ),
        ]),
        ReleaseNotes(version: "0.1.11", date: "October 2026", items: [
            WhatsNewItem(
                icon: "square.split.2x1.fill",
                title: "Multiple Workspaces (Spaces)",
                description: "Create and organize distinct workspace spaces each with their own independent split pane layout, terminal sessions, and browser tabs."
            ),
            WhatsNewItem(
                icon: "hand.point.up.left.and.text.fill",
                title: "4-Finger Swipe Workspace Switch",
                description: "Effortlessly swipe left or right with 4 fingers on your phone trackpad to cycle through workspaces with subtle haptic feedback."
            ),
            WhatsNewItem(
                icon: "rectangle.topthird.inset.filled",
                title: "Top Workspace Switcher Bar",
                description: "Dedicated workspace bar on both the external desktop top chrome and the phone remote controller for one-tap switching, adding spaces (+), and renaming."
            ),
            WhatsNewItem(
                icon: "command.square.fill",
                title: "Command Palette & Settings Integration",
                description: "Switch, create, and manage workspaces directly from ⌘K Command Palette or the Workspaces section in Settings."
            ),
        ]),
        ReleaseNotes(version: "0.1.10", date: "October 2026", items: [
            WhatsNewItem(
                icon: "hand.draw.fill",
                title: "Configurable Dragging Gestures",
                description: "Choose between Double-Tap Drag and 3-Finger Drag in Settings to fluidly drag split dividers and windows on your external display."
            ),
            WhatsNewItem(
                icon: "hand.point.up.left.and.text.fill",
                title: "3-Finger Swipe Pane Navigation",
                description: "Swipe anywhere with 3 fingers in any direction (left, right, up, down) to instantly shift focus across workspace panes."
            ),
            WhatsNewItem(
                icon: "gearshape.2.fill",
                title: "Trackpad & AssistiveTouch Settings",
                description: "Clean, distraction-free trackpad UI with dedicated mode configuration in Settings: choose between Phone as Trackpad and Physical Mouse."
            ),
            WhatsNewItem(
                icon: "aspectratio.fill",
                title: "Full Monitor 1:1 Absolute Mapping",
                description: "Overcomes iOS AssistiveTouch bounds: maps 100% of the phone controller directly to 100% of the external monitor so every edge and corner is reachable."
            ),
        ]),
        ReleaseNotes(version: "0.1.9", date: "October 2026", items: [
            WhatsNewItem(
                icon: "computermouse.fill",
                title: "Physical Mouse & Trackpad Support",
                description: "Full support for Bluetooth and USB-C mice and trackpads connected to your iPhone or dock, with smooth dynamic pointer acceleration and scroll wheel control."
            ),
            WhatsNewItem(
                icon: "hand.point.up.left.fill",
                title: "AssistiveTouch Setup Guide",
                description: "Built-in interactive guide with 3-step setup and pro tips on hiding the menu button, tuning pointer speed, and mapping mouse buttons."
            ),
            WhatsNewItem(
                icon: "display",
                title: "Direct External Monitor Mouse Routing",
                description: "Support for direct pointer hover, clicks, and scrolling on external monitors and extended iPad displays."
            ),
        ]),
        ReleaseNotes(version: "0.1.8", date: "October 2026", items: [
            WhatsNewItem(
                icon: "server.rack",
                title: "Preset SSH Hosts & Passwords in Settings",
                description: "Configure and manage SSH hosts directly in Settings with secure Keychain-backed preset passwords."
            ),
            WhatsNewItem(
                icon: "bolt.fill",
                title: "Auto-Connect SSH Sessions",
                description: "Enable auto-connect on any host to instantly connect and authenticate with your preset password as soon as an SSH tab opens."
            ),
            WhatsNewItem(
                icon: "lock.shield",
                title: "Strict Secret Isolation",
                description: "Passwords and private keys are saved exclusively in your device's Keychain (PRD §14) and are never uploaded to the cloud or server."
            ),
        ]),
        ReleaseNotes(version: "0.1.7", date: "October 2026", items: [
            WhatsNewItem(
                icon: "keyboard",
                title: "Physical Keyboard Input in Web Pages",
                description: "Type smoothly into any web text input, search box, or textarea with full support for hardware typing, backspace, enter, and cursor navigation."
            ),
            WhatsNewItem(
                icon: "safari",
                title: "Streamlined Web Toolbar",
                description: "Removed the redundant Safari button to keep the web toolbar focused, clean, and distraction-free."
            ),
        ]),
        ReleaseNotes(version: "0.1.6", date: "October 2026", items: [
            WhatsNewItem(
                icon: "app.badge.checkmark",
                title: "Nord Frost Brand & App Icon",
                description: "Adopted the winning Nordic slate and polar ice blue split-pane design as Tether's official app icon and brand identity."
            ),
            WhatsNewItem(
                icon: "key.fill",
                title: "Reliable Web Authentication",
                description: "Seamless iCloud Keychain Face ID / Touch ID AutoFill in web views, with graceful guidance on iOS embedded passkey sandbox rules."
            ),
            WhatsNewItem(
                icon: "safari",
                title: "One-Tap Safari Handoff",
                description: "Dedicated Safari launch button in the web toolbar to open any active page in system Safari with full passkey and extension access."
            ),
        ]),
        ReleaseNotes(version: "0.1.5", date: "October 2026", items: [
            WhatsNewItem(
                icon: "cursorarrow.rays",
                title: "Cursor Control for Command Palette",
                description: "The mouse cursor and phone trackpad now freely move over, hover, and click every command palette item, search bar, and button."
            ),
            WhatsNewItem(
                icon: "keyboard.fill",
                title: "Physical Keyboard Input & Navigation",
                description: "Type search queries directly from your connected hardware keyboard with live filtering, backspace support, arrow navigation, and Enter to execute."
            ),
            WhatsNewItem(
                icon: "xmark.circle.fill",
                title: "Quick Palette Dismissal",
                description: "Close the command palette effortlessly using the new dedicated '×' button, clicking anywhere outside, pressing Escape, or toggling ⌘K."
            ),
            WhatsNewItem(
                icon: "arrow.up.and.down",
                title: "Scrollable Phone Sidebar",
                description: "The phone controller's action sidebar is now scrollable in both landscape and portrait, ensuring every control remains reachable on any device."
            ),
        ]),
        ReleaseNotes(version: "0.1.4", date: "October 2026", items: [
            WhatsNewItem(
                icon: "command",
                title: "Global Command Palette & Shortcuts",
                description: "Press ⌘K, Ctrl+K, or tap the sidebar to fuzzy-search and jump to any tab, host, bookmark, or layout preset without touching the mouse."
            ),
            WhatsNewItem(
                icon: "rectangle.portrait.and.arrow.forward",
                title: "Phone Orientation Options",
                description: "Toggle between Landscape, Portrait (Up/Down), or Flipped orientation in settings or with a 1-tap sidebar rotation button."
            ),
            WhatsNewItem(
                icon: "key.fill",
                title: "Keychain AutoFill & Safari Handoff",
                description: "Seamless Face ID / Touch ID credential AutoFill in web views, with direct Safari handoff for external passkeys."
            ),
            WhatsNewItem(
                icon: "house.fill",
                title: "English Starter Web Dashboard",
                description: "New browser tabs open directly to an English-only dashboard with web search, popular developer links, and shortcut cheat sheets."
            ),
        ]),
        ReleaseNotes(version: "0.1.3", date: "October 2026", items: [
            WhatsNewItem(
                icon: "rectangle.landscape.rotate",
                title: "Landscape-First Phone Controller",
                description: "The phone controller is now locked in landscape mode for a wider, natural, ergonomic trackpad surface."
            ),
            WhatsNewItem(
                icon: "keyboard.badge.ellipsis",
                title: "Hardware Keyboard Auto-Detection",
                description: "Clicking text fields on monitor tabs will not interrupt you when a physical dock keyboard is connected."
            ),
            WhatsNewItem(
                icon: "hand.draw",
                title: "Gesture-First Trackpad",
                description: "Touchpad buttons are hidden by default for maximum glass area; use intuitive gestures or tap-and-hold to drag."
            ),
            WhatsNewItem(
                icon: "sidebar.left",
                title: "Configurable Vertical Icon Sidebar",
                description: "Space-saving icon-only vertical sidebar with quick actions, dockable to either the left or right side in settings."
            ),
        ]),
        ReleaseNotes(version: "0.1.2", date: "October 2026", items: [
            WhatsNewItem(
                icon: "text.cursor",
                title: "Direct URL Bar Input Focus",
                description: "Clicking the URL field with the touchpad focuses the address bar and immediately opens the keyboard for seamless typing."
            ),
            WhatsNewItem(
                icon: "menubar.rectangle",
                title: "Full-Screen Cursor Reach",
                description: "The mouse cursor now reaches all the way to the top edge to select layout presets (1, 2, 1+2, 2×2), split controls, and settings."
            ),
            WhatsNewItem(
                icon: "arrow.left.and.right",
                title: "Interactive Boundary Dragging",
                description: "Resize split panes effortlessly by dragging boundaries with the cursor or using the new Resize toggle on the phone trackpad."
            ),
            WhatsNewItem(
                icon: "macwindow",
                title: "Native Desktop Dialogs",
                description: "Alerts, path popups, folder creation, and rename prompts now render natively on the monitor and are fully clickable by the cursor."
            ),
        ]),
        ReleaseNotes(version: "0.1.1", date: "October 2026", items: [
            WhatsNewItem(
                icon: "display.2",
                title: "Independent External Monitor Desktop",
                description: "External monitors connected via USB-C or dock now host the full desktop workspace independently without mirroring the phone."
            ),
            WhatsNewItem(
                icon: "hand.tap",
                title: "Phone Touchpad & Keyboard Controller",
                description: "Your phone acts as an alternating smooth trackpad and developer keyboard, letting you move the cursor, scroll, and type into active monitor tabs."
            ),
            WhatsNewItem(
                icon: "keyboard",
                title: "Dock Keyboard & Mouse Support",
                description: "Physical USB and Bluetooth keyboards and mice connected to your dock now directly type, click, and scroll inside active monitor panes."
            ),
            WhatsNewItem(
                icon: "slider.horizontal.3",
                title: "Phone-Only Workspace Controls",
                description: "Launch websites, manage SSH hosts, and adjust tiling layouts directly from the phone controller without obscuring your external monitor."
            ),
        ]),
        ReleaseNotes(version: "0.1.0", date: "October 2026", items: [
            WhatsNewItem(
                icon: "rectangle.split.2x2",
                title: "Tiling Split-Pane Desktop Shell",
                description: "Split your workspace horizontally and vertically up to 4 panes, drag dividers, or switch between 4 built-in layout presets without losing open tabs."
            ),
            WhatsNewItem(
                icon: "globe",
                title: "Desktop Browser Per Tab",
                description: "Independent native WKWebView instances with desktop user-agent, shared cookies, search fallback, and file downloads."
            ),
            WhatsNewItem(
                icon: "terminal",
                title: "SSH-Only Terminal & Keychain Keys",
                description: "256-color ANSI terminal with mandatory SHA-256 host key verification, on-device Ed25519 key generation in Keychain, and dynamic PTY resize."
            ),
            WhatsNewItem(
                icon: "folder",
                title: "Local & SFTP File Browser",
                description: "Browse device Documents and remote SFTP directories, preview text files in Web tabs, and insert quoted paths directly into your focused terminal."
            ),
        ]),
    ]

    static var shouldShowAutomatically: Bool {
        let seen = UserDefaults.standard.string(forKey: lastSeenVersionKey)
        if seen == nil { markSeen(); return false }
        return seen != currentVersion
    }

    static func markSeen() {
        UserDefaults.standard.set(currentVersion, forKey: lastSeenVersionKey)
    }

    var body: some View {
        NavigationStack {
            List {
                ForEach(Self.releases) { r in
                    Section("\(r.version) · \(r.date)") {
                        ForEach(r.items) { item in
                            HStack(alignment: .top, spacing: 14) {
                                Image(systemName: item.icon)
                                    .font(.title2)
                                    .foregroundStyle(Color.accentColor)
                                    .frame(width: 34)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(item.title).font(.headline)
                                    Text(item.description).font(.subheadline).foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }
            }
            .navigationTitle("What's New in Tether")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}
