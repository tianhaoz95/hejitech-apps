import Foundation
import os
import MLX
import MLXLLM
import MLXLMCommon
#if os(iOS)
import UIKit
#endif

public enum OnDeviceModelState: Sendable, Equatable {
    case notDownloaded
    case downloading(progress: Double)
    case ready
    case failed(String)
}

public enum OnDeviceLLMError: LocalizedError {
    case bundledModelMissing
    case unavailableInSimulator
    case unavailableWhileBackgrounded

    public var errorDescription: String? {
        switch self {
        case .bundledModelMissing:
            return "The bundled on-device model is missing from the app."
        case .unavailableInSimulator:
            return "On-device models require a real iPhone or iPad. The Simulator's graphics stack doesn't support the storage modes MLX needs for its GPU allocator -- this is a permanent MLX/Simulator limitation, not something this app can work around."
        case .unavailableWhileBackgrounded:
            return "On-device generation was skipped because the app is in the background -- attempting it anyway risks crashing the whole process (see OnDeviceLLMService's doc comment). Falling back to the deterministic rule-based cleanup instead."
        }
    }
}

public enum OnDeviceModelSelection: String, CaseIterable, Identifiable, Sendable {
    case auto = "auto"
    case appleFoundation = "appleFoundation"
    case large = "large"
    case small = "small"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .auto:
            return "Auto (Best Available)"
        case .appleFoundation:
            return "Apple Intelligence"
        case .small:
            return "Lite"
        case .large:
            return "Flash (Download)"
        }
    }

    public var shortDisplayName: String {
        switch self {
        case .auto:
            return "Auto"
        case .appleFoundation:
            return "Apple Intelligence"
        case .small:
            return "Lite"
        case .large:
            return "Flash"
        }
    }
}

/// Runs Stage 2 text generation fully on-device via MLX Swift (mlx-swift-examples), with two
/// model tiers:
///
/// - A small model (Qwen3-0.6B-4bit) bundled directly in the app -- always available, zero
///   setup, works offline from first launch.
/// - A larger, optional model (Qwen3-4B-4bit, ~2.3 GB) downloaded on demand from Hugging Face
///   when the user chooses to in Settings, for meaningfully better cleanup quality. Once
///   downloaded it's used automatically in place of the bundled model.
///
/// Both run entirely on-device with no network at inference time; only the large model's
/// one-time download needs network.
///
/// IMPORTANT: MLX does not run in the iOS Simulator at all -- its Metal GPU allocator requires
/// a heap storage mode the Simulator's Metal implementation doesn't support, and hitting this
/// crashes the whole process with an uncatchable C++ abort (not a Swift error `try/catch` can
/// intercept). Every entry point below checks `targetEnvironment(simulator)` and fails cleanly
/// *before* touching any MLX API, rather than letting that abort happen.
///
/// The same category of crash also happens on a real device if generation is attempted while
/// the app is backgrounded: confirmed via a TestFlight crash report where a
/// recording's Stage 2 generation was still running when the user switched back to their
/// previous app.
/// iOS revokes/suspends foreground GPU access for a backgrounded app, and MLX's Metal command
/// buffer for the in-flight generation later completes with an error; its completion handler
/// (`mlx::core::gpu::check_error`) throws a C++ exception from deep inside an async Metal/
/// libdispatch callback with no Swift `try/catch` anywhere on that call stack, so it terminates
/// the process (`__cxa_throw` -> `std::terminate` -> abort) exactly like the Simulator case, just
/// triggered by backgrounding instead of an unsupported heap mode. `isSafeToUseMLXRightNow`
/// below gates every entry point the same way as the Simulator check -- this can't fully
/// eliminate the risk if backgrounding happens *after* the check passes, mid-generation (MLX
/// exposes no way to cancel or pause one), but it stops a new generation from ever starting
/// while already backgrounded, which is the common case this crash was actually hit from.
/// Since 1.33.1 a generation also stops mid-way: `gpuGate` turns off when the app starts leaving
/// the foreground (`willResignActive`, before iOS revokes the GPU) unless a continued-processing
/// task holds the GPU grant, and the token loop checks it before asking MLX for each next token
/// (a 1.33.0 TestFlight crash: a conversation's many Stage 2 calls were still running when the
/// app was backgrounded).
@MainActor
public final class OnDeviceLLMService: ObservableObject {
    public static let shared = OnDeviceLLMService()

    public static let modelPreferenceStorageKey = "on_device_model_preference"

    public static let smallModelResourceName = "Qwen3-0.6B-4bit"
    /// User-facing tier names stay fixed when the underlying models are swapped, so no screen
    /// ever names the actual model.
    public static let smallModelDisplayName = "Lite"
    public static let smallModelApproxSizeBytes: Int64 = 351_386_061

    public static let largeModelRepoId = "mlx-community/Qwen3-4B-4bit"
    public static let largeModelDisplayName = "Flash"
    public static let largeModelApproxDownloadBytes: Int64 = 2_278_972_183

    @Published public private(set) var largeModelState: OnDeviceModelState = .notDownloaded

    @Published public var modelPreference: OnDeviceModelSelection {
        didSet {
            UserDefaults.standard.set(modelPreference.rawValue, forKey: Self.modelPreferenceStorageKey)
            if modelPreference == .small {
                largeLoadTask?.cancel()
                largeLoadTask = nil
                if largeContainer != nil {
                    largeContainer = nil
                    if Self.isSupportedOnThisDevice { MLX.GPU.clearCache() }
                }
            }
        }
    }

    private let largeModelConfiguration = ModelConfiguration(id: OnDeviceLLMService.largeModelRepoId)

    private var smallContainer: ModelContainer?
    private var smallLoadTask: Task<ModelContainer, Error>?
    private var largeContainer: ModelContainer?
    private var largeLoadTask: Task<ModelContainer, Error>?
    private var downloadTask: Task<Void, Never>?

    public init() {
        let savedRaw = UserDefaults.standard.string(forKey: Self.modelPreferenceStorageKey) ?? OnDeviceModelSelection.auto.rawValue
        self.modelPreference = OnDeviceModelSelection(rawValue: savedRaw) ?? .auto
        refreshLargeModelState()
    }

    public static var isSupportedOnThisDevice: Bool {
        #if targetEnvironment(simulator)
        false
        #else
        true
        #endif
    }

    /// `isSupportedOnThisDevice`, plus (on iOS only) not currently backgrounded -- see this
    /// type's doc comment. macOS has no equivalent GPU-access-revocation-on-background behavior,
    /// so this is just `isSupportedOnThisDevice` there. (Already `@MainActor` via the enclosing
    /// class -- `UIApplication.shared` access requires that.)
    private static var isSafeToUseMLXRightNow: Bool {
        guard isSupportedOnThisDevice else { return false }
        #if os(iOS)
        return (UIApplication.shared.applicationState != .background || backgroundGPUGranted) && gpuGate.isOpen
        #else
        return true
        #endif
    }

    /// True while a continued-processing background task holds the system's GPU grant: the one
    /// case where generating while backgrounded would be allowed. Never set since 1.33.3: that
    /// grant needs the Background GPU Access entitlement (com.apple.developer.background-tasks.
    /// continued-processing.gpu), which Voxbrief doesn't have, and 1.33.1 took
    /// `BGTaskScheduler.supportedResources.contains(.gpu)` (what the device supports) as the
    /// grant, so MLX ran in the background and iOS aborted the app.
    public static var backgroundGPUGranted: Bool {
        get { gpuGate.granted }
        set { gpuGate.setGranted(newValue) }
    }

    /// Whether MLX may submit GPU work right now, readable from the generation's own thread:
    /// open while the app is active or a continued-processing task holds the GPU grant.
    /// `BackgroundProcessingManager` keeps it up to date from the app's lifecycle.
    nonisolated static let gpuGate = GPUGate()

    final class GPUGate: @unchecked Sendable {
        private struct State { var foreground = true; var granted = false; var working = 0 }
        private let condition = NSCondition()
        private var state = State()

        private func locked<T>(_ body: (inout State) -> T) -> T {
            condition.lock()
            defer { condition.unlock() }
            return body(&state)
        }

        var isOpen: Bool { locked { $0.foreground || $0.granted } }
        var granted: Bool { locked { $0.granted } }
        func setForeground(_ foreground: Bool) { locked { $0.foreground = foreground } }
        func setGranted(_ granted: Bool) { locked { $0.granted = granted } }

        /// A generation is using the GPU (`endWork` once it has returned, GPU work included).
        func beginWork() { locked { $0.working += 1 } }
        func endWork() {
            condition.lock()
            state.working -= 1
            condition.broadcast()
            condition.unlock()
        }
        var isIdle: Bool { locked { $0.working == 0 } }

        /// Blocks until no generation is using the GPU, or `timeout` passes. Called with the gate
        /// already closed, from `willResignActive`: while it waits the app is still inactive,
        /// not backgrounded, so the GPU work in flight finishes while it's still allowed.
        @discardableResult
        func waitUntilIdle(timeout: TimeInterval) -> Bool {
            let deadline = Date().addingTimeInterval(timeout)
            condition.lock()
            defer { condition.unlock() }
            while state.working > 0 {
                if !condition.wait(until: deadline) { return state.working == 0 }
            }
            return true
        }
    }

    /// MLX keeps freed GPU buffers for reuse; without a limit that cache grows to the size of the
    /// largest generation and stays. 128 MB keeps reuse for a note's calls without holding on to
    /// hundreds of megabytes after.
    private static let gpuCacheLimitBytes = 128 * 1024 * 1024
    private var didSetGPUCacheLimit = false

    /// Drops the loaded models so their memory (~350 MB for Lite, ~2.3 GB for Flash) goes back to
    /// the system: after the processing queue has been idle for a while, on a memory warning, and
    /// when the app goes to the background with nothing to process. The next `generate()` loads
    /// again (a few seconds for Lite). A generation already running keeps its own reference to the
    /// container, so it finishes normally; a model still loading is left alone.
    public func unloadModels() {
        guard Self.isSupportedOnThisDevice, smallLoadTask == nil, largeLoadTask == nil else { return }
        guard smallContainer != nil || largeContainer != nil else { return }
        smallContainer = nil
        largeContainer = nil
        MLX.GPU.clearCache()
    }

    // MARK: - Large (downloadable) model lifecycle

    /// Re-checks disk for an already-downloaded large model (e.g. on app launch).
    public func refreshLargeModelState() {
        guard Self.isSupportedOnThisDevice else {
            largeModelState = .failed(OnDeviceLLMError.unavailableInSimulator.localizedDescription)
            return
        }
        if case .downloading = largeModelState { return }
        if largeContainer != nil {
            largeModelState = .ready
            return
        }
        largeModelState = Self.largeModelFilesExistOnDisk(configuration: largeModelConfiguration) ? .ready : .notDownloaded
    }

    private static func largeModelFilesExistOnDisk(configuration: ModelConfiguration) -> Bool {
        let directory = configuration.modelDirectory(hub: defaultHubApi)
        let fm = FileManager.default
        guard fm.fileExists(atPath: directory.appendingPathComponent("config.json").path) else {
            return false
        }
        // Small config/tokenizer files finish downloading in the first second; verify that
        // actual `.safetensors` weights are present and no `.incomplete` downloads remain.
        guard let enumerator = fm.enumerator(at: directory, includingPropertiesForKeys: [.isRegularFileKey, .fileSizeKey]) else {
            return false
        }
        var hasWeights = false
        for case let fileURL as URL in enumerator {
            if fileURL.pathExtension == "incomplete" {
                return false
            }
            if fileURL.pathExtension == "safetensors",
               let values = try? fileURL.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey]),
               values.isRegularFile == true,
               (values.fileSize ?? 0) > 10_000_000 {
                hasWeights = true
            }
        }
        return hasWeights
    }

    public func downloadLargeModel() {
        guard Self.isSupportedOnThisDevice else {
            largeModelState = .failed(OnDeviceLLMError.unavailableInSimulator.localizedDescription)
            return
        }
        guard Self.isSafeToUseMLXRightNow else {
            largeModelState = .failed(OnDeviceLLMError.unavailableWhileBackgrounded.localizedDescription)
            return
        }
        guard downloadTask == nil else { return }
        if !didSetGPUCacheLimit {
            MLX.GPU.set(cacheLimit: Self.gpuCacheLimitBytes)
            didSetGPUCacheLimit = true
        }
        largeModelState = .downloading(progress: 0)

        let configuration = largeModelConfiguration
        let modelDirectory = configuration.modelDirectory(hub: defaultHubApi)
        let token = UUID()
        activeDownloadToken = token

        downloadTask = Task { [weak self] in
            guard let self else { return }
            do {
                let container = try await Task.detached(priority: .userInitiated) { [weak self] () throws -> ModelContainer in
                    Self.gpuGate.beginWork()
                    defer { Self.gpuGate.endWork() }
                    guard Self.gpuGate.isOpen else {
                        throw OnDeviceLLMError.unavailableWhileBackgrounded
                    }
                    return try await LLMModelFactory.shared.loadContainer(
                        configuration: configuration
                    ) { _ in
                        let bytesOnDisk = Self.directorySizeInBytes(at: modelDirectory)
                        let fraction = min(1.0, Double(bytesOnDisk) / Double(Self.largeModelApproxDownloadBytes))
                        Task { @MainActor [weak self] in
                            guard let self, self.activeDownloadToken == token,
                                  case .downloading = self.largeModelState else { return }
                            self.largeModelState = .downloading(progress: fraction)
                        }
                    }
                }.value
                guard activeDownloadToken == token else { return }
                self.smallContainer = nil
                self.largeContainer = container
                self.largeModelState = .ready
            } catch is CancellationError {
                guard activeDownloadToken == token else { return }
                self.refreshLargeModelState()
            } catch {
                guard activeDownloadToken == token else { return }
                self.largeModelState = .failed(error.localizedDescription)
            }
            if activeDownloadToken == token {
                self.downloadTask = nil
                self.activeDownloadToken = nil
            }
        }
    }

    private var activeDownloadToken: UUID?

    /// Recursively sums the size of every regular file under `url`, including hidden ones --
    /// deliberately not `.skipsHiddenFiles`, since the Hub downloader's in-progress `.incomplete`
    /// file lives under a hidden `.cache` subdirectory that must be counted for progress to track
    /// the currently-downloading file's growing byte count, not just already-finished files.
    private nonisolated static func directorySizeInBytes(at url: URL) -> Int64 {
        guard let enumerator = FileManager.default.enumerator(
            at: url,
            includingPropertiesForKeys: [.fileSizeKey, .isRegularFileKey]
        ) else { return 0 }

        var total: Int64 = 0
        for case let fileURL as URL in enumerator {
            guard let values = try? fileURL.resourceValues(forKeys: [.fileSizeKey, .isRegularFileKey]),
                  values.isRegularFile == true,
                  let size = values.fileSize else { continue }
            total += Int64(size)
        }
        return total
    }

    public func cancelDownload() {
        activeDownloadToken = nil
        downloadTask?.cancel()
        downloadTask = nil
        largeModelState = .notDownloaded
        refreshLargeModelState()
    }

    public func deleteLargeModel() {
        activeDownloadToken = nil
        downloadTask?.cancel()
        downloadTask = nil
        largeLoadTask?.cancel()
        largeLoadTask = nil
        let directory = largeModelConfiguration.modelDirectory(hub: defaultHubApi)
        try? FileManager.default.removeItem(at: directory)
        if largeContainer != nil {
            largeContainer = nil
            if Self.isSupportedOnThisDevice { MLX.GPU.clearCache() }
        }
        largeModelState = .notDownloaded
        refreshLargeModelState()
    }

    /// Whether Apple Foundation Model should be used for generation.
    public var isUsingAppleFoundationModel: Bool {
        guard AppleFoundationModelService.isSupportedOnThisDevice else { return false }
        switch modelPreference {
        case .auto:
            // On available device/platforms, Apple Foundation Model is used by default.
            return true
        case .appleFoundation:
            return true
        case .large:
            // If user explicitly chose Qwen3-4B, only fall back to Apple Foundation if Qwen is not downloaded
            return largeModelState != .ready
        case .small:
            return false
        }
    }

    /// Whether the higher-quality downloaded model is the one actually in use right now.
    public var isUsingLargeModel: Bool {
        guard case .ready = largeModelState else {
            return false
        }
        switch modelPreference {
        case .large:
            return true
        case .auto:
            // In auto mode, Apple Foundation Model takes precedence on supported devices;
            // large Qwen is used only when Apple Foundation Model is unavailable.
            return !AppleFoundationModelService.isSupportedOnThisDevice
        case .appleFoundation, .small:
            return false
        }
    }

    /// Whether a Qwen model is actively chosen.
    public var isUsingQwenModel: Bool {
        if isUsingLargeModel { return true }
        if modelPreference == .small { return true }
        return false
    }

    /// Short display name of whichever model would actually serve the next `generate` call --
    /// used to label notes with which engine cleaned them up.
    public var activeModelDisplayName: String {
        if isUsingAppleFoundationModel {
            return AppleFoundationModelService.modelDisplayName
        } else if isUsingLargeModel {
            return Self.largeModelDisplayName
        } else if isUsingQwenModel {
            return Self.smallModelDisplayName
        } else if AppleFoundationModelService.isSupportedOnThisDevice {
            return AppleFoundationModelService.modelDisplayName
        } else if Self.isSupportedOnThisDevice {
            // No Apple Intelligence and nothing picked: the bundled model serves.
            return Self.smallModelDisplayName
        } else {
            return "Not Available"
        }
    }

    /// Which MLX model `generate` runs (Flash when it's in use, otherwise Lite) -- labels notes
    /// it cleaned up, including when it stood in for Apple Intelligence.
    public var mlxModelDisplayName: String {
        isUsingLargeModel ? Self.largeModelDisplayName : Self.smallModelDisplayName
    }

    #if DEBUG
    internal func setLargeModelStateForTesting(_ state: OnDeviceModelState) {
        self.largeModelState = state
    }
    #endif

    // MARK: - Generation

    /// Best-effort: loads whichever model would actually serve the next `generate()` call now,
    /// rather than paying that cost inline on first real use. A no-op on the Simulator (same as
    /// `generate()`) and if the large model is already `.ready` (already resident once
    /// downloaded, nothing more to load). Errors are swallowed -- a real `generate()` call will
    /// surface them properly if loading still fails.
    public func warmUp() async {
        guard Self.isSafeToUseMLXRightNow else { return }
        _ = try? await bestAvailableContainer()
    }

    /// Generates text using the best available model: the downloaded large model if ready,
    /// otherwise the bundled small model (always available, no setup required).
    public func generate(systemPrompt: String, userPrompt: String, maxTokens: Int = 1024) async throws -> String {
        guard Self.isSupportedOnThisDevice else {
            throw OnDeviceLLMError.unavailableInSimulator
        }
        guard Self.isSafeToUseMLXRightNow else {
            throw OnDeviceLLMError.unavailableWhileBackgrounded
        }
        let container = try await bestAvailableContainer()
        // Loading takes a moment; the app may have left the foreground meanwhile.
        guard Self.isSafeToUseMLXRightNow else {
            throw OnDeviceLLMError.unavailableWhileBackgrounded
        }
        return try await Self.runGeneration(
            container: container,
            chat: [.system(systemPrompt), .user(userPrompt)],
            maxTokens: maxTokens
        )
    }

    /// Continues a chat that can call tools (Ask Voxbrief): `messages` as (role, content) with
    /// roles system, user, assistant and tool, `tools` as JSON-schema function specs, which
    /// Qwen3's chat template lists in the system turn. Returns the raw reply, tool calls
    /// included (`<tool_call>{json}</tool_call>`). `prefill` is written as the start of the reply
    /// and is part of what's returned.
    public func chat(
        messages: [(role: String, content: String)],
        tools: [[String: any Sendable]],
        prefill: String = "",
        maxTokens: Int = 400
    ) async throws -> String {
        guard Self.isSupportedOnThisDevice else {
            throw OnDeviceLLMError.unavailableInSimulator
        }
        guard Self.isSafeToUseMLXRightNow else {
            throw OnDeviceLLMError.unavailableWhileBackgrounded
        }
        let container = try await bestAvailableContainer()
        guard Self.isSafeToUseMLXRightNow else {
            throw OnDeviceLLMError.unavailableWhileBackgrounded
        }
        let chat = messages.map { Chat.Message(role: Chat.Message.Role(rawValue: $0.role) ?? .user, content: $0.content) }
        let reply = try await Self.runGeneration(
            container: container,
            chat: chat,
            tools: tools.isEmpty ? nil : tools.map { $0 as [String: Any] },
            prefill: prefill,
            maxTokens: maxTokens
        )
        return prefill + reply
    }

    private func bestAvailableContainer() async throws -> ModelContainer {
        guard Self.isSafeToUseMLXRightNow else {
            throw OnDeviceLLMError.unavailableWhileBackgrounded
        }
        if !didSetGPUCacheLimit {
            MLX.GPU.set(cacheLimit: Self.gpuCacheLimitBytes)
            didSetGPUCacheLimit = true
        }
        if isUsingLargeModel {
            do {
                return try await loadLargeContainer()
            } catch {
                if error.stopsStageTwo || !Self.isSafeToUseMLXRightNow {
                    throw error
                }
                print("[OnDeviceLLMService] Failed to load large model container, falling back to small: \(error)")
                return try await loadSmallContainer()
            }
        }
        return try await loadSmallContainer()
    }

    private func loadLargeContainer() async throws -> ModelContainer {
        guard Self.isSupportedOnThisDevice else {
            throw OnDeviceLLMError.unavailableInSimulator
        }
        guard Self.isSafeToUseMLXRightNow else {
            throw OnDeviceLLMError.unavailableWhileBackgrounded
        }
        if let largeContainer {
            return largeContainer
        }
        if let largeLoadTask {
            return try await largeLoadTask.value
        }

        // Release the small model first so both ~2.3 GB + ~350 MB aren't resident at once.
        if smallContainer != nil {
            smallContainer = nil
            MLX.GPU.clearCache()
        }

        let configuration = largeModelConfiguration
        // Detached from `@MainActor` so `defer { Self.gpuGate.endWork() }` never deadlocks
        // against `willResignActive`'s `gpuGate.waitUntilIdle(timeout: 2)` on the main thread.
        let task = Task.detached(priority: .userInitiated) { () throws -> ModelContainer in
            Self.gpuGate.beginWork()
            defer { Self.gpuGate.endWork() }
            guard Self.gpuGate.isOpen else {
                throw OnDeviceLLMError.unavailableWhileBackgrounded
            }
            return try await LLMModelFactory.shared.loadContainer(configuration: configuration)
        }
        largeLoadTask = task

        do {
            let container = try await task.value
            if largeLoadTask == task {
                largeContainer = container
                largeLoadTask = nil
            }
            return container
        } catch {
            if largeLoadTask == task {
                largeLoadTask = nil
            }
            throw error
        }
    }

    private func loadSmallContainer() async throws -> ModelContainer {
        guard Self.isSupportedOnThisDevice else {
            throw OnDeviceLLMError.unavailableInSimulator
        }
        guard Self.isSafeToUseMLXRightNow else {
            throw OnDeviceLLMError.unavailableWhileBackgrounded
        }
        if let smallContainer {
            return smallContainer
        }
        if let smallLoadTask {
            return try await smallLoadTask.value
        }

        // Release the large model before loading the small one to prevent dual-model OOM.
        if largeContainer != nil {
            largeContainer = nil
            MLX.GPU.clearCache()
        }

        guard let directory = Bundle.main.url(forResource: OnDeviceLLMService.smallModelResourceName, withExtension: nil) else {
            throw OnDeviceLLMError.bundledModelMissing
        }
        let configuration = ModelConfiguration(directory: directory)
        let task = Task.detached(priority: .userInitiated) { () throws -> ModelContainer in
            Self.gpuGate.beginWork()
            defer { Self.gpuGate.endWork() }
            guard Self.gpuGate.isOpen else {
                throw OnDeviceLLMError.unavailableWhileBackgrounded
            }
            return try await LLMModelFactory.shared.loadContainer(configuration: configuration)
        }
        smallLoadTask = task

        do {
            let container = try await task.value
            if smallLoadTask == task {
                smallContainer = container
                smallLoadTask = nil
            }
            return container
        } catch {
            if smallLoadTask == task {
                smallLoadTask = nil
            }
            throw error
        }
    }

    private static func runGeneration(
        container: ModelContainer,
        chat: [Chat.Message],
        tools: [[String: Any]]? = nil,
        prefill: String = "",
        maxTokens: Int
    ) async throws -> String {
        // Qwen3's chat template defaults to "thinking mode" -- it opens its own <think>...</think>
        // block and reasons before answering unless told not to -- which silently ate the entire
        // 24-token budget of the template-classification call before it ever reached the actual
        // `{"template": ...}` answer, making classification fall back to the default template on
        // almost every call. `enable_thinking: false` is a template-rendering variable read
        // directly by Qwen3's chat template (see LLMUserInputProcessor forwarding
        // `additionalContext` to `tokenizer.applyChatTemplate`), not a generation parameter --
        // there's no equivalent on `GenerateParameters`.
        let userInput = UserInput(chat: chat, tools: tools, additionalContext: ["enable_thinking": false])
        let parameters = GenerateParameters(maxTokens: maxTokens, temperature: 0.3)

        return try await container.perform { (context: ModelContext) -> String in
            var lmInput = try await context.processor.prepare(input: userInput)
            if !prefill.isEmpty {
                // The start of the reply, already written: appended after the template's
                // assistant opening, so the model continues it.
                let prompt = lmInput.text.tokens.reshaped(-1)
                let extra = MLXArray(context.tokenizer.encode(text: prefill, addSpecialTokens: false)).asType(prompt.dtype)
                lmInput = LMInput(tokens: concatenated([prompt, extra]))
            }
            // The synchronous generate, not the streaming one: it asks before every token whether
            // to go on, and it waits for the GPU (`Stream().synchronize()`) before it returns, so
            // once this returns nothing of ours is left on the GPU. The streaming one runs on a
            // task of its own that can still submit a token after its consumer stopped -- the
            // window that crashed 1.33.0 and 1.33.1 in the background.
            OnDeviceLLMService.gpuGate.beginWork()
            defer { OnDeviceLLMService.gpuGate.endWork() }
            guard OnDeviceLLMService.gpuGate.isOpen else {
                throw OnDeviceLLMError.unavailableWhileBackgrounded
            }
            var stopped = false
            var cancelled = false
            let result = try MLXLMCommon.generate(input: lmInput, parameters: parameters, context: context) { (_: [Int]) -> GenerateDisposition in
                if Task.isCancelled {
                    cancelled = true
                    return .stop
                }
                guard OnDeviceLLMService.gpuGate.isOpen else {
                    stopped = true
                    return .stop
                }
                return .more
            }
            if cancelled { throw CancellationError() }
            if stopped { throw OnDeviceLLMError.unavailableWhileBackgrounded }
            return result.output
        }
    }
}
