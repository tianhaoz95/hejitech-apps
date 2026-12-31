import XCTest
import SwiftUI
import FeedbackKit
@testable import FeedbackPortal

final class PortalTests: XCTestCase {
    func testPromptGeneratorSingleItem() {
        let item = DemoData.sampleFeedbackItems[0]
        let template = "Issue on {{screen_name}} ({{os_name}} {{os_version}}): {{feedback_text}}"
        let rendered = PromptGenerator.renderPrompt(
            template: template,
            feedback: item,
            screenshotUrl: "https://example.com/shot.png",
            attachmentUrl: nil
        )

        XCTAssertTrue(rendered.contains("CartView"))
        XCTAssertTrue(rendered.contains("iOS 18.3"))
        XCTAssertTrue(rendered.contains("Add to Cart"))
    }

    func testPromptGeneratorProducts() {
        var item = DemoData.sampleFeedbackItems[0]
        item.products = [
            FeedbackProduct(key: "ios", name: "iOS App", description: "SwiftUI app", isDefault: true),
            FeedbackProduct(key: "backend", name: "Backend API", description: "Node endpoints")
        ]
        let template = "Issue on {{screen_name}}:\n{{products}}"
        let rendered = PromptGenerator.renderPrompt(
            template: template,
            feedback: item,
            screenshotUrl: nil,
            attachmentUrl: nil
        )

        XCTAssertTrue(rendered.contains("- **iOS App** (`ios`): SwiftUI app"))
        XCTAssertTrue(rendered.contains("- **Backend API** (`backend`): Node endpoints"))
    }

    func testPromptGeneratorWebReportAppendsWebContext() throws {
        let json = """
        {"id":"w1","project_id":"p1","text":"Save does nothing","annotations":[{"kind":"arrow","points":[[0.1,0.2],[0.3,0.4]],"colorHex":"#FF3B30","scale":1,"rotation":0}],
         "environment":{"osName":"macOS","osVersion":"15.2","deviceModel":"Chrome 141","appVersion":"2.3.0","appBuild":"45","bundleIdentifier":"app.example.com",
          "screenName":"Settings","locale":"en-US","screenWidthPoints":1280,"screenHeightPoints":800,"screenScale":2,"platform":"web",
          "pageUrl":"https://app.example.com/settings","browserName":"Chrome","browserVersion":"141.0.7390.54"},
         "status":"new","created_at":"2026-09-25T12:00:00Z",
         "logs":[{"level":"error","message":"TypeError: x is undefined","timestamp":"2026-09-25T12:00:01.000Z"}]}
        """
        let item = try JSONDecoder().decode(PortalFeedbackItem.self, from: Data(json.utf8))
        XCTAssertTrue(item.environment.isWeb)
        XCTAssertEqual(item.logs.count, 1)
        XCTAssertEqual(item.annotations.count, 1)

        let rendered = PromptGenerator.renderPrompt(template: "{{feedback_text}}", feedback: item, screenshotUrl: nil, attachmentUrl: nil)
        XCTAssertTrue(rendered.contains("## Web context"))
        XCTAssertTrue(rendered.contains("- Page URL: https://app.example.com/settings"))
        XCTAssertTrue(rendered.contains("- Viewport: 1280×800 @2x"))
        XCTAssertTrue(rendered.contains("12:00:01 [error] TypeError: x is undefined"))

        let explicit = PromptGenerator.renderPrompt(template: "{{platform}} {{page_url}}", feedback: item, screenshotUrl: nil, attachmentUrl: nil)
        XCTAssertEqual(explicit, "Web https://app.example.com/settings")

        let native = PromptGenerator.renderPrompt(template: "{{platform}}", feedback: DemoData.sampleFeedbackItems[0], screenshotUrl: nil, attachmentUrl: nil)
        XCTAssertFalse(native.contains("Web context"))
    }

    func testPromptGeneratorMergedItems() {
        let items = Array(DemoData.sampleFeedbackItems.prefix(2))
        let merged = PromptGenerator.renderMergedPrompt(items: items)

        XCTAssertTrue(merged.contains("Summary of Issues (2 total)"))
        XCTAssertTrue(merged.contains("Issue 1: [CartView]"))
        XCTAssertTrue(merged.contains("Issue 2: [SettingsView]"))
        XCTAssertTrue(merged.contains("Coordinated Implementation Guidelines"))
    }

    @MainActor
    func testDemoModeMutations() async throws {
        let client = SupabasePortalClient.shared
        client.enableDemoMode()

        let projects = try await client.fetchProjects()
        XCTAssertFalse(projects.isEmpty)

        // Test status update
        let firstItem = DemoData.sampleFeedbackItems[0]
        try await client.updateFeedbackStatus(id: firstItem.id, status: .resolved)

        let updatedItems = try await client.fetchFeedbackItems(projectId: firstItem.projectId, includeArchived: false)
        let resolvedItem = updatedItems.first(where: { $0.id == firstItem.id })
        XCTAssertEqual(resolvedItem?.status, .resolved)

        // Test archive toggle
        try await client.updateFeedbackArchive(id: firstItem.id, isArchived: true)
        let activeItems = try await client.fetchFeedbackItems(projectId: firstItem.projectId, includeArchived: false)
        XCTAssertFalse(activeItems.contains(where: { $0.id == firstItem.id }))

        let archivedItems = try await client.fetchFeedbackItems(projectId: firstItem.projectId, includeArchived: true)
        XCTAssertTrue(archivedItems.contains(where: { $0.id == firstItem.id }))

        // Test project creation
        let newProj = try await client.createProject(name: "Test iOS App", githubRepo: "test/app")
        XCTAssertEqual(newProj.name, "Test iOS App")
        XCTAssertTrue(newProj.projectKey.hasPrefix("fk_live_"))

        // Test CLI session revocation
        let sessions = try await client.fetchCliSessions()
        XCTAssertFalse(sessions.isEmpty)
        let firstSession = sessions[0]
        try await client.revokeCliSession(id: firstSession.id)

        let reloadedSessions = try await client.fetchCliSessions()
        let revoked = reloadedSessions.first(where: { $0.id == firstSession.id })
        XCTAssertNotNil(revoked?.revokedAt)
        XCTAssertFalse(revoked?.isActive ?? true)
    }

    func testStatusEnumMapping() {
        XCTAssertEqual(PortalFeedbackStatus.new.displayName, "New")
        XCTAssertEqual(PortalFeedbackStatus.inProgress.displayName, "In Progress")
        XCTAssertEqual(PortalFeedbackStatus.backlog.displayName, "Backlog")
        XCTAssertEqual(PortalFeedbackStatus.resolved.displayName, "Resolved")
        XCTAssertEqual(PortalFeedbackStatus.wontFix.displayName, "Won't Fix")
    }

    @MainActor
    func testDefaultSupabaseEndpointIsProduction() {
        XCTAssertEqual(SupabasePortalClient.defaultProdUrl, "https://jitdzllkxfhlrxxvljhp.supabase.co")
        XCTAssertEqual(SupabasePortalClient.defaultProdAnonKey, "sb_publishable_lZSe_L4Wd0Sw01h25eixzQ_vLU7FPP8")
        XCTAssertEqual(SupabasePortalClient.shared.supabaseUrl, "https://jitdzllkxfhlrxxvljhp.supabase.co")
    }

    @MainActor
    func testScreenshotUrlsInDemoMode() async throws {
        let client = SupabasePortalClient.shared
        client.enableDemoMode()

        let items = try await client.fetchFeedbackItems(projectId: "proj-1", includeArchived: false)
        XCTAssertFalse(items.isEmpty)

        let itemsWithScreenshots = items.filter { $0.screenshotAnnotatedPath != nil || $0.screenshotRawPath != nil }
        XCTAssertFalse(itemsWithScreenshots.isEmpty)

        for item in itemsWithScreenshots {
            XCTAssertNotNil(item.signedScreenshotUrl, "Item \(item.id) should have a signedScreenshotUrl")
            XCTAssertTrue(item.signedScreenshotUrl?.hasPrefix("http") ?? false)
        }
    }

    func testSwiftSyntaxHighlighter() {
        let snippet = """
        import SwiftUI
        import FeedbackKit

        @main
        struct MyApp: App {
            var body: some Scene {
                Text("Hello")
            }
        }
        """
        let highlighted = SwiftSyntaxHighlighter.highlight(snippet)
        XCTAssertEqual(String(highlighted.characters), snippet)
    }

    func testPortalUserSessionFromJWT() {
        // Construct a sample JWT payload
        let payload: [String: Any] = [
            "sub": "user-12345",
            "email": "developer@example.com",
            "user_metadata": [
                "avatar_url": "https://avatars.githubusercontent.com/u/12345?v=4",
                "user_name": "developer"
            ]
        ]
        let data = try! JSONSerialization.data(withJSONObject: payload)
        let base64 = data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
        let fakeToken = "header.\(base64).signature"

        let session = PortalUserSession.fromJWT(accessToken: fakeToken, refreshToken: "refresh-123")
        XCTAssertEqual(session.userId, "user-12345")
        XCTAssertEqual(session.email, "developer@example.com")
        XCTAssertEqual(session.avatarUrl, "https://avatars.githubusercontent.com/u/12345?v=4")
        XCTAssertEqual(session.githubUsername, "developer")
    }

    @MainActor
    func testDemoModeSetsGitHubProfile() {
        let client = SupabasePortalClient.shared
        client.enableDemoMode()
        XCTAssertNotNil(client.currentSession)
        XCTAssertEqual(client.currentSession?.githubUsername, "octocat")
        XCTAssertEqual(client.currentSession?.avatarUrl, "https://avatars.githubusercontent.com/u/583231?v=4")
    }

    @MainActor
    func testClearCache() {
        let client = SupabasePortalClient.shared
        client.clearCache()
    }

    @MainActor
    func testAppStateLoadFeedbackPreservesIsLoadingWhenItemsExist() async {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()
        await appState.loadProjects()

        XCTAssertFalse(appState.feedbackItems.isEmpty)
        XCTAssertFalse(appState.isLoading)

        // When loadFeedback is called with items already present (like pull-to-refresh),
        // isLoading must not be flipped to true to avoid cancelling the refresh gesture
        await appState.loadFeedback()
        XCTAssertFalse(appState.isLoading)
    }

    func testAppVersionFormatting() {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        let formatted = "Version \(version) (Build \(build))"
        XCTAssertTrue(formatted.hasPrefix("Version "))
        XCTAssertTrue(formatted.contains("(Build "))
    }

    @MainActor
    func testUpdateProjectGitHubRepoConnectAndDisconnect() async throws {
        let client = SupabasePortalClient.shared
        client.enableDemoMode()

        let project = try await client.createProject(name: "Repo Test Project", githubRepo: nil)
        XCTAssertNil(project.githubRepo)

        // Connect
        let connected = try await client.updateProjectGitHubRepo(id: project.id, githubRepo: "octocat/Hello-World")
        XCTAssertEqual(connected.githubRepo, "octocat/Hello-World")

        // Disconnect
        let disconnected = try await client.updateProjectGitHubRepo(id: project.id, githubRepo: nil)
        XCTAssertNil(disconnected.githubRepo)
    }

    func testPromptGeneratorOmittedScreenshotWhenUnavailable() {
        let item = DemoData.sampleFeedbackItems[2] // Item with nil screenshot
        XCTAssertNil(item.screenshotRawPath)
        XCTAssertNil(item.screenshotAnnotatedPath)

        let rendered = PromptGenerator.renderPrompt(
            template: PromptGenerator.defaultTemplate,
            feedback: item,
            screenshotUrl: nil,
            attachmentUrl: nil
        )

        XCTAssertFalse(rendered.contains("## Screenshot"))
        XCTAssertFalse(rendered.contains("(screenshot unavailable)"))
        XCTAssertTrue(rendered.contains("## User's report"))
        XCTAssertTrue(rendered.contains("## Environment"))
        XCTAssertTrue(rendered.contains("## Task"))
    }

    func testPromptGeneratorMergedOmittedScreenshot() {
        let items = [DemoData.sampleFeedbackItems[2], DemoData.sampleFeedbackItems[3]] // Items with nil screenshot
        let merged = PromptGenerator.renderMergedPrompt(items: items)

        XCTAssertFalse(merged.contains("Screenshot URL"))
        XCTAssertTrue(merged.contains("Report ID"))
    }

    @MainActor
    func testFetchFeedbackItemsResolveSignedUrls() async throws {
        let client = SupabasePortalClient.shared
        client.enableDemoMode()

        let withoutUrls = try await client.fetchFeedbackItems(projectId: "proj-1", includeArchived: false, resolveSignedUrls: false)
        XCTAssertFalse(withoutUrls.isEmpty)

        let withUrls = try await client.fetchFeedbackItems(projectId: "proj-1", includeArchived: false, resolveSignedUrls: true)
        XCTAssertFalse(withUrls.isEmpty)
        let itemWithScreenshot = withUrls.first(where: { $0.screenshotAnnotatedPath != nil || $0.screenshotRawPath != nil })
        XCTAssertNotNil(itemWithScreenshot?.signedScreenshotUrl)
    }

    @MainActor
    func testAppStateLoadProjectsPopulatesSelectedProject() async {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()
        appState.projects = []
        appState.selectedProject = nil

        await appState.loadProjects()

        XCTAssertFalse(appState.projects.isEmpty)
        XCTAssertNotNil(appState.selectedProject)
        XCTAssertEqual(appState.selectedProject?.id, appState.projects.first?.id)
        XCTAssertFalse(appState.feedbackItems.isEmpty)
        XCTAssertNil(appState.errorMessage)
    }

    @MainActor
    func testAppStateArchivedFeedbackFilteringAndCounts() async {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()
        await appState.loadProjects()

        // proj-1 in DemoData has fb-101..fb-105 where fb-104 is isArchived: true
        XCTAssertGreaterThan(appState.feedbackItems.count, 0)
        XCTAssertEqual(appState.archivedCount, 1)
        XCTAssertEqual(appState.activeCount, appState.feedbackItems.count - 1)

        // When showArchived is false (default)
        appState.showArchived = false
        appState.statusFilter = nil
        XCTAssertEqual(appState.filteredFeedbackItems.count, appState.activeCount)
        XCTAssertTrue(appState.filteredFeedbackItems.allSatisfy { !$0.isArchived })

        // When showArchived is true
        appState.showArchived = true
        XCTAssertEqual(appState.filteredFeedbackItems.count, appState.archivedCount)
        XCTAssertTrue(appState.filteredFeedbackItems.allSatisfy { $0.isArchived })

        // Reset
        appState.showArchived = false
    }

    @MainActor
    func testPillFilterViewWithArchivedSupport() {
        var status: PortalFeedbackStatus? = nil
        var showArchived = false

        let statusBinding = Binding<PortalFeedbackStatus?>(
            get: { status },
            set: { status = $0 }
        )
        let archivedBinding = Binding<Bool>(
            get: { showArchived },
            set: { showArchived = $0 }
        )

        let pillView = PillFilterView(
            selectedStatus: statusBinding,
            showArchived: archivedBinding,
            counts: [.new: 3],
            archivedCount: 1
        )
        XCTAssertEqual(pillView.archivedCount, 1)
        XCTAssertEqual(pillView.counts[.new], 3)
    }

    @MainActor
    func testAppStateSelectedProjectPersistentAcrossSessions() async {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()
        await appState.loadProjects()

        XCTAssertGreaterThanOrEqual(appState.projects.count, 2)
        let secondProject = appState.projects[1]

        // User switches project to the second project
        appState.selectedProject = secondProject
        XCTAssertEqual(appState.selectedProject?.id, secondProject.id)

        // Verify it was stored in local preferences
        let savedId = UserDefaults.standard.string(forKey: AppState.lastSelectedProjectIdKey)
        XCTAssertEqual(savedId, secondProject.id)

        // Simulate app reopening: calling loadProjects should restore secondProject, not reset to loaded.first
        await appState.loadProjects()
        XCTAssertEqual(appState.selectedProject?.id, secondProject.id)
        XCTAssertNotEqual(appState.selectedProject?.id, appState.projects.first?.id)

        // Cleanup: reset back to first project
        appState.selectedProject = appState.projects.first
    }

    @MainActor
    func testAppStateSelectedProjectPersistenceFallbackWhenSavedProjectNotFound() async {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()

        // Set a non-existent saved project ID in local preferences
        UserDefaults.standard.set("non-existent-project-id", forKey: AppState.lastSelectedProjectIdKey)

        await appState.loadProjects()

        // Should gracefully fallback to loaded.first
        XCTAssertFalse(appState.projects.isEmpty)
        XCTAssertEqual(appState.selectedProject?.id, appState.projects.first?.id)
        XCTAssertEqual(UserDefaults.standard.string(forKey: AppState.lastSelectedProjectIdKey), appState.projects.first?.id)
    }

    @MainActor
    func testAppStatePinnedProjectsToggleAndPersistence() {
        let appState = AppState.shared
        UserDefaults.standard.removeObject(forKey: AppState.pinnedProjectIdsKey)
        appState.pinnedProjectIds = []

        XCTAssertFalse(appState.isProjectPinned(id: "proj-test"))

        // Pin the project
        appState.togglePin(id: "proj-test")
        XCTAssertTrue(appState.isProjectPinned(id: "proj-test"))
        let stored = UserDefaults.standard.stringArray(forKey: AppState.pinnedProjectIdsKey) ?? []
        XCTAssertTrue(stored.contains("proj-test"))

        // Unpin the project
        appState.togglePin(id: "proj-test")
        XCTAssertFalse(appState.isProjectPinned(id: "proj-test"))
        let storedAfterUnpin = UserDefaults.standard.stringArray(forKey: AppState.pinnedProjectIdsKey) ?? []
        XCTAssertFalse(storedAfterUnpin.contains("proj-test"))
    }

    @MainActor
    func testProjectsListViewSortAndFilterWithPinnedProjects() {
        let p1 = PortalProject(id: "p1", organizationId: "org-1", name: "Alpha", projectKey: "k1", createdAt: Date().addingTimeInterval(-100))
        let p2 = PortalProject(id: "p2", organizationId: "org-1", name: "Beta", projectKey: "k2", createdAt: Date().addingTimeInterval(-50))
        let p3 = PortalProject(id: "p3", organizationId: "org-1", name: "Gamma", projectKey: "k3", createdAt: Date())
        let projects = [p1, p2, p3]

        // No pinned projects: original order preserved
        let unpinnedResult = ProjectsListView.sortAndFilterProjects(projects, pinnedIds: [])
        XCTAssertEqual(unpinnedResult.map(\.id), ["p1", "p2", "p3"])

        // Pin p2: p2 comes first, followed by p1, p3
        let p2PinnedResult = ProjectsListView.sortAndFilterProjects(projects, pinnedIds: ["p2"])
        XCTAssertEqual(p2PinnedResult.map(\.id), ["p2", "p1", "p3"])

        // Pin p2 and p3: p2 and p3 come first (in their original relative order), then p1
        let p2p3PinnedResult = ProjectsListView.sortAndFilterProjects(projects, pinnedIds: ["p2", "p3"])
        XCTAssertEqual(p2p3PinnedResult.map(\.id), ["p2", "p3", "p1"])

        // Search filtering with pinned
        let searchResult = ProjectsListView.sortAndFilterProjects(projects, pinnedIds: ["p2", "p3"], searchText: "a")
        // "Alpha", "Beta", "Gamma" all contain 'a'
        XCTAssertEqual(searchResult.map(\.id), ["p2", "p3", "p1"])

        let filteredResult = ProjectsListView.sortAndFilterProjects(projects, pinnedIds: ["p2", "p3"], searchText: "Beta")
        XCTAssertEqual(filteredResult.map(\.id), ["p2"])
    }

    @MainActor
    func testProjectsListViewRendersWithPinnedProjects() {
        let appState = AppState.shared
        appState.pinnedProjectIds = ["proj-1"]
        let view = ProjectsListView().environmentObject(appState)
        let host = UIHostingController(rootView: view)
        XCTAssertNotNil(host.view)
    }

    @MainActor
    func testBackendConfigViewInitialization() {
        let view = BackendConfigView()
        let host = UIHostingController(rootView: view)
        XCTAssertNotNil(host.view)
    }

    @MainActor
    func testSettingsViewInitialization() {
        let view = SettingsView().environmentObject(AppState.shared)
        let host = UIHostingController(rootView: view)
        XCTAssertNotNil(host.view)
    }

    @MainActor
    func testProjectDetailViewInitialization() {
        let project = PortalProject(
            id: "test-proj",
            organizationId: "org-1",
            name: "Test Project",
            projectKey: "fk_live_test",
            createdAt: Date(),
            githubRepo: "octocat/Hello-World",
            feedbackCount: 5,
            unresolvedCount: 2
        )
        let view = ProjectDetailView(project: project).environmentObject(AppState.shared)
        let host = UIHostingController(rootView: view)
        XCTAssertNotNil(host.view)
    }

    // MARK: - Closed loop (0014_closed_loop.sql)

    func testDecodesFixLoopFieldsAndToleratesOldRows() throws {
        let json = """
        [{"id":"a","project_id":"p","text":"x","created_at":"2026-09-25T10:00:00.123456+00:00","status":"in_progress",
          "fix_stage":"reopened","fix_pr_url":"https://github.com/o/r/pull/7","fix_pr_number":7,"fixed_in_build":"101",
          "fix_summary":"Inset fixed","reopen_count":2,"reporter_id":"abcdefabcdefabcdef"},
         {"id":"b","project_id":"p","text":"old row","created_at":"2026-09-25T10:00:00+00:00","status":"new"},
         {"id":"c","project_id":"p","text":"future stage","created_at":"2026-09-25T10:00:00+00:00","status":"new","fix_stage":"some_new_stage"}]
        """
        let items = try JSONDecoder().decode([PortalFeedbackItem].self, from: Data(json.utf8))
        XCTAssertEqual(items[0].fixStage.flatMap(PortalFixStage.init(rawValue:)), .reopened)
        XCTAssertEqual(items[0].fixPrNumber, 7)
        XCTAssertEqual(items[0].fixedInBuild, "101")
        XCTAssertEqual(items[0].reopenCount, 2)
        XCTAssertEqual(items[0].reporterId, "abcdefabcdefabcdef")
        XCTAssertNil(items[1].fixStage)
        XCTAssertEqual(items[1].reopenCount, 0)
        // An unknown stage decodes fine and just doesn't render a badge.
        XCTAssertNil(items[2].fixStage.flatMap(PortalFixStage.init(rawValue:)))
    }

    func testDecodesFeedbackEvents() throws {
        let json = """
        [{"id":"e1","feedback_id":"a","project_id":"p","kind":"reopened","actor_type":"reporter","actor_label":"Reporter",
          "actor_user_id":null,"body":"Still broken","data":{"screenshot_annotated_path":"p/a/reopen/1-annotated.png","build":"101"},
          "visible_to_reporter":true,"created_at":"2026-09-25T10:00:00+00:00"},
         {"id":"e2","feedback_id":"a","project_id":"p","kind":"pr_opened","actor_type":"github","actor_label":"GitHub",
          "body":"PR #7 opened","data":{"pr_url":"https://github.com/o/r/pull/7","pr_number":7},"visible_to_reporter":false,
          "created_at":"2026-09-25T10:01:00+00:00"}]
        """
        let events = try JSONDecoder().decode([PortalFeedbackEvent].self, from: Data(json.utf8))
        XCTAssertEqual(events[0].title, "Reporter says it's still broken")
        XCTAssertEqual(events[0].screenshotPath, "p/a/reopen/1-annotated.png")
        XCTAssertTrue(events[0].visibleToReporter)
        XCTAssertEqual(events[1].prUrl, "https://github.com/o/r/pull/7")
        XCTAssertNil(events[1].screenshotPath)
    }

    func testFixLoopSectionRenders() {
        let item = PortalFeedbackItem(
            id: "a",
            projectId: "p",
            text: "x",
            environment: DemoData.sampleFeedbackItems[0].environment,
            fixStage: "shipped",
            fixedInBuild: "12",
            reporterId: "abcdefabcdefabcdef"
        )
        let host = UIHostingController(rootView: FixLoopSectionView(item: item))
        XCTAssertNotNil(host.view)
    }

    func testFullScreenImageViewerRenders() {
        let context = FullScreenImageContext(
            url: URL(string: "https://example.com/screenshot.png")!,
            title: "After-fix preview",
            caption: "Verified by coding agent"
        )
        XCTAssertEqual(context.title, "After-fix preview")
        XCTAssertEqual(context.caption, "Verified by coding agent")
        XCTAssertEqual(context.url.absoluteString, "https://example.com/screenshot.png")

        let viewer = FullScreenImageViewer(
            url: context.url,
            title: context.title,
            caption: context.caption
        )
        let host = UIHostingController(rootView: viewer)
        XCTAssertNotNil(host.view)
    }

    @MainActor
    func testFeedbackDetailViewWithImageAttachmentRenders() {
        var item = DemoData.sampleFeedbackItems[0]
        item.attachmentPath = "proj-1/fb-101/attachment/photo.png"
        item.attachmentFilename = "photo.png"
        item.attachmentMimeType = "image/png"
        item.signedAttachmentUrl = "https://example.com/photo.png"

        let detail = FeedbackDetailView(item: item).environmentObject(AppState.shared)
        let host = UIHostingController(rootView: detail)
        XCTAssertNotNil(host.view)
    }

    @MainActor
    func testStatusBadgeViewVariantsAndDetailStatusBarRenders() {
        for status in PortalFeedbackStatus.allCases {
            let badge = StatusBadgeView(status: status, compact: false, showChevron: true)
            let host = UIHostingController(rootView: badge)
            XCTAssertNotNil(host.view)
            _ = status.color
        }

        let item = DemoData.sampleFeedbackItems[0]
        let detail = FeedbackDetailView(item: item).environmentObject(AppState.shared)
        let host = UIHostingController(rootView: detail)
        XCTAssertNotNil(host.view)
    }

    // MARK: - Teams & notifications (0016_teams.sql, 0017_notifications.sql)

    func testDecodesTeamRowsFromTheServer() throws {
        let members = try JSONDecoder().decode([PortalMember].self, from: Data("""
        [{"user_id":"u1","role":"owner","joined_at":"2026-09-26T10:00:00.123+00:00","email":"a@x.dev",
          "full_name":null,"user_name":"alice","avatar_url":null},
         {"user_id":"u2","role":"billing_admin","joined_at":"2026-09-26T10:00:00+00:00","email":null,
          "full_name":"Bob","user_name":null,"avatar_url":null}]
        """.utf8))
        XCTAssertEqual(members[0].displayName, "alice")
        XCTAssertEqual(members[0].role, .owner)
        // A role the app doesn't know yet decodes as the least-privileged one.
        XCTAssertEqual(members[1].role, .member)
        XCTAssertEqual(members[1].displayName, "Bob")

        let rows = try JSONDecoder().decode([PortalMembershipRow].self, from: Data("""
        [{"role":"member","organizations":{"id":"o1","name":"Acme"}},{"role":"owner","organizations":null}]
        """.utf8))
        XCTAssertEqual(rows.compactMap { $0.organizations?.name }, ["Acme"])

        let invite = try JSONDecoder().decode(PortalInvitation.self, from: Data("""
        {"id":"i1","organization_id":"o1","email":null,"role":"member","token":"fki_abc","created_by":"u1",
         "created_at":"2026-09-26T10:00:00+00:00","expires_at":"2026-10-03T10:00:00+00:00",
         "accepted_at":null,"accepted_by":null,"revoked_at":null}
        """.utf8))
        XCTAssertEqual(invite.url.absoluteString, "https://feedback-kit.hejitech.workers.dev/invite/fki_abc")
    }

    func testDecodesNotificationsAndToleratesNewKinds() throws {
        let list = try JSONDecoder().decode([PortalNotification].self, from: Data("""
        [{"id":"n1","user_id":"u","organization_id":"o","project_id":"p","feedback_id":"f","kind":"reopened",
          "title":"Reporter says it's still broken · Acme","body":"Pay button","data":{},
          "created_at":"2026-09-26T10:00:00+00:00","read_at":null},
         {"id":"n2","user_id":"u","organization_id":"o","project_id":null,"feedback_id":null,"kind":"something_new",
          "title":"Hello","body":null,"data":{},"created_at":"2026-09-26T09:00:00+00:00","read_at":"2026-09-26T09:30:00+00:00"}]
        """.utf8))
        XCTAssertFalse(list[0].isRead)
        XCTAssertEqual(list[0].iconName, "arrow.uturn.backward.circle.fill")
        XCTAssertTrue(list[1].isRead)
        XCTAssertEqual(list[1].iconName, "bell.fill")
    }

    func testAPIErrorCarriesTheServerMessage() {
        let error = PortalAPIError.from(
            data: Data(#"{"code":"22023","message":"an organization needs at least one owner"}"#.utf8),
            status: 400
        )
        XCTAssertEqual(error.localizedDescription, "an organization needs at least one owner")
    }

    func testPlanLimitErrorsCarryNoUpgradeWording() {
        let error = PortalAPIError.from(
            data: Data(#"{"code":"P0001","message":"The Free plan is for one person. Upgrade to Indie to work with up to 3 members.","hint":"plan_limit_members"}"#.utf8),
            status: 400
        )
        XCTAssertEqual(error.localizedDescription, "Your organization's plan doesn't include more members.")
        XCTAssertFalse(error.localizedDescription.contains("Upgrade"))
    }

    @MainActor
    func testDemoTeamKeepsAnOwner() async throws {
        let client = SupabasePortalClient.shared
        client.enableDemoMode()
        let members = try await client.fetchMembers(organizationId: "org-1")
        let owner = try XCTUnwrap(members.first { $0.role == .owner })

        do {
            try await client.updateMemberRole(organizationId: "org-1", userId: owner.userId, role: .member)
            XCTFail("demoting the only owner should fail")
        } catch {
            XCTAssertTrue(error.localizedDescription.contains("at least one owner"))
        }

        let other = try XCTUnwrap(members.first { $0.role == .member })
        try await client.updateMemberRole(organizationId: "org-1", userId: other.userId, role: .owner)
        try await client.updateMemberRole(organizationId: "org-1", userId: owner.userId, role: .member)
        let after = try await client.fetchMembers(organizationId: "org-1")
        XCTAssertEqual(after.first { $0.userId == owner.userId }?.role, .member)

        let invite = try await client.createInvitation(organizationId: "org-1", email: "  ", role: .member)
        XCTAssertNil(invite.email, "a blank email means anyone with the link")
        try await client.revokeInvitation(id: invite.id)
        let pending = try await client.fetchInvitations(organizationId: "org-1")
        XCTAssertFalse(pending.contains { $0.id == invite.id })
        client.enableDemoMode()
    }

    @MainActor
    func testAppStateScopesProjectsToTheCurrentOrganization() async {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()
        appState.resetForSignOut()
        await appState.loadProjects()

        XCTAssertEqual(appState.currentOrganization?.id, "org-1")
        XCTAssertFalse(appState.projects.isEmpty)
        XCTAssertTrue(appState.projects.allSatisfy { $0.organizationId == "org-1" })

        // The demo's second organization has no projects.
        let other = try? XCTUnwrap(appState.organizations.first { $0.id == "org-2" })
        if let other { await appState.switchOrganization(to: other) }
        XCTAssertEqual(appState.currentOrganization?.id, "org-2")
        XCTAssertTrue(appState.projects.isEmpty)
        XCTAssertNil(appState.selectedProject)

        if let first = appState.organizations.first { await appState.switchOrganization(to: first) }
        XCTAssertFalse(appState.projects.isEmpty)
    }

    @MainActor
    func testAppStateNotificationsReadState() async {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()
        await appState.loadNotifications()
        XCTAssertEqual(appState.unreadNotificationCount, 2)

        let first = appState.notifications[0]
        await appState.markNotificationRead(first)
        XCTAssertEqual(appState.unreadNotificationCount, 1)
        XCTAssertTrue(appState.notifications[0].isRead)

        await appState.markAllNotificationsRead()
        XCTAssertEqual(appState.unreadNotificationCount, 0)
        await appState.loadNotifications()
        XCTAssertEqual(appState.unreadNotificationCount, 0, "read state reaches the (demo) server")
    }

    @MainActor
    func testTeamAndActivityViewsRender() {
        SupabasePortalClient.shared.enableDemoMode()
        let team = UIHostingController(rootView: NavigationStack { TeamView() }.environmentObject(AppState.shared))
        XCTAssertNotNil(team.view)
        let activity = UIHostingController(rootView: NotificationsListView().environmentObject(AppState.shared))
        XCTAssertNotNil(activity.view)
    }

    // MARK: - After-fix previews (0025)

    func testAfterPreviewEventsDecodeImagesVideosLegacyAndExpired() throws {
        func decode(_ data: String) throws -> PortalFeedbackEvent {
            let json = """
            {"id":"e","feedback_id":"f","kind":"after_screenshot","actor_type":"agent","actor_label":"claude-code",
             "body":"After","visible_to_reporter":false,"created_at":"2026-09-28T10:00:00.123456+00:00","data":\(data)}
            """
            return try JSONDecoder().decode(PortalFeedbackEvent.self, from: Data(json.utf8))
        }
        let video = try decode(#"{"media_path":"p/f/after/1.mp4","media_type":"video/mp4","duration_seconds":12.5}"#)
        XCTAssertEqual(video.mediaPath, "p/f/after/1.mp4")
        XCTAssertTrue(video.isVideo)
        XCTAssertEqual(video.durationSeconds, 12.5)
        XCTAssertNil(video.screenshotPath)

        let legacy = try decode(#"{"screenshot_path":"p/f/after/0.png"}"#)
        XCTAssertEqual(legacy.mediaPath, "p/f/after/0.png")
        XCTAssertEqual(legacy.mediaType, "image/png")
        XCTAssertFalse(legacy.isVideo)

        let expired = try decode(#"{"media_type":"image/png","expired_at":"2026-10-20T00:00:00Z"}"#)
        XCTAssertNil(expired.mediaPath)
        XCTAssertNotNil(expired.expiredAt)
    }

    func testAfterPreviewRetentionNote() {
        let now = AfterPreviewRetention.parseISODate("2026-09-28T00:00:00Z")!
        XCTAssertTrue(AfterPreviewRetention.note(resolvedAt: nil, now: now).contains("kept until 14 days"))
        XCTAssertTrue(AfterPreviewRetention.note(resolvedAt: "2026-09-20T00:00:00.123456+00:00", now: now).contains("deleted on"))
        XCTAssertTrue(AfterPreviewRetention.note(resolvedAt: "2026-09-01T00:00:00+00:00", now: now).contains("due for deletion"))
    }

    @MainActor
    func testTriggerMergedAgentBuildInDemoMode() async throws {
        let appState = AppState.shared
        SupabasePortalClient.shared.enableDemoMode()
        await appState.loadProjects()

        let items = Array(appState.feedbackItems.prefix(2))
        XCTAssertEqual(items.count, 2)

        let (url, number) = try await appState.triggerMergedAgentBuild(
            items: items,
            prompt: "Merged prompt instructions",
            redispatch: false
        )

        XCTAssertTrue(url.contains("github.com"))
        XCTAssertGreaterThan(number, 0)

        for item in items {
            let updated = appState.feedbackItems.first(where: { $0.id == item.id })
            XCTAssertEqual(updated?.githubIssueUrl, url)
            XCTAssertEqual(updated?.githubIssueNumber, number)
            XCTAssertEqual(updated?.status, .inProgress)
            XCTAssertEqual(updated?.fixStage, PortalFixStage.agentWorking.rawValue)
        }
    }

    @MainActor
    func testMergedPromptSheetRenders() {
        SupabasePortalClient.shared.enableDemoMode()
        let items = Array(DemoData.sampleFeedbackItems.prefix(2))
        let sheet = UIHostingController(
            rootView: MergedPromptSheet(selectedItems: items, templateText: nil)
                .environmentObject(AppState.shared)
        )
        XCTAssertNotNil(sheet.view)
    }

    @MainActor
    func testFixLoopChatViewRenders() {
        let item = DemoData.sampleFeedbackItems[0]
        let view = FixLoopChatView(item: item).environmentObject(AppState.shared)
        let host = UIHostingController(rootView: view)
        XCTAssertNotNil(host.view)
    }

    func testFixStageBadgeViewRenders() {
        for stage in PortalFixStage.allCases {
            let view = FixStageBadgeView(stage: stage)
            let host = UIHostingController(rootView: view)
            XCTAssertNotNil(host.view)
        }
    }

    @MainActor
    func testFeedbackDetailViewWithSendToCodingAgentRenders() {
        let item = DemoData.sampleFeedbackItems[0]
        let detail = FeedbackDetailView(item: item).environmentObject(AppState.shared)
        let host = UIHostingController(rootView: NavigationStack { detail })
        XCTAssertNotNil(host.view)
    }

    @MainActor
    func testFeedbackInboxViewRenders() {
        let inbox = FeedbackInboxView().environmentObject(AppState.shared)
        let host = UIHostingController(rootView: inbox)
        XCTAssertNotNil(host.view)
    }

    @MainActor
    func testPromptDetailViewRenders() {
        SupabasePortalClient.shared.enableDemoMode()
        let item = DemoData.sampleFeedbackItems[0]
        let view = PromptDetailView(item: item).environmentObject(AppState.shared)
        let host = UIHostingController(rootView: NavigationStack { view })
        XCTAssertNotNil(host.view)
    }

    func testEnvironmentSectionViewCollapsible() {
        let env = DemoData.sampleFeedbackItems[0].environment
        let collapsed = EnvironmentSectionView(env: env, initiallyExpanded: false)
        let hostCollapsed = UIHostingController(rootView: collapsed)
        XCTAssertNotNil(hostCollapsed.view)

        let expanded = EnvironmentSectionView(env: env, initiallyExpanded: true)
        let hostExpanded = UIHostingController(rootView: expanded)
        XCTAssertNotNil(hostExpanded.view)
    }

    @MainActor
    func testFetchFeedbackItemsPagination() async throws {
        let client = SupabasePortalClient.shared
        client.enableDemoMode()

        let allItems = try await client.fetchFeedbackItems(projectId: "proj-1", includeArchived: true, resolveSignedUrls: false)
        XCTAssertGreaterThan(allItems.count, 1)

        let page1 = try await client.fetchFeedbackItems(projectId: "proj-1", includeArchived: true, resolveSignedUrls: false, limit: 1, offset: 0)
        XCTAssertEqual(page1.count, 1)
        XCTAssertEqual(page1.first?.id, allItems.first?.id)

        let page2 = try await client.fetchFeedbackItems(projectId: "proj-1", includeArchived: true, resolveSignedUrls: false, limit: 1, offset: 1)
        XCTAssertEqual(page2.count, 1)
        XCTAssertEqual(page2.first?.id, allItems[1].id)
    }

    @MainActor
    func testAppStateLoadMoreFeedback() async throws {
        let appState = AppState.shared
        let client = SupabasePortalClient.shared
        client.enableDemoMode()

        await appState.loadProjects()
        XCTAssertFalse(appState.feedbackItems.isEmpty)

        let initialCount = appState.feedbackItems.count
        // Calling loadMoreFeedback when all items were loaded in demo mode should preserve count
        await appState.loadMoreFeedback()
        XCTAssertGreaterThanOrEqual(appState.feedbackItems.count, initialCount)
    }

    @MainActor
    func testAppStateRefreshFeedbackItem() async throws {
        let appState = AppState.shared
        let client = SupabasePortalClient.shared
        client.enableDemoMode()

        await appState.loadProjects()
        XCTAssertFalse(appState.feedbackItems.isEmpty)

        let firstItem = DemoData.sampleFeedbackItems[0]
        let initial = await appState.refreshFeedbackItem(id: firstItem.id)
        XCTAssertNotNil(initial)
        XCTAssertEqual(initial?.id, firstItem.id)

        // Mutate status on client in demo mode
        try await client.updateFeedbackStatus(id: firstItem.id, status: .resolved)

        // Refresh single feedback item
        let refreshed = await appState.refreshFeedbackItem(id: firstItem.id)
        XCTAssertEqual(refreshed?.status, .resolved)
        XCTAssertEqual(appState.feedbackItems.first(where: { $0.id == firstItem.id })?.status, .resolved)
    }
}

/// Answers the client's requests from a queue and records them.
private final class StubURLProtocol: URLProtocol {
    static var responses: [(status: Int, body: String)] = []
    static var requests: [URLRequest] = []
    /// Answers by request instead of the queue, for code that sends several at once.
    static var handler: ((URLRequest) -> (status: Int, body: String))?

    static var events = "[]"
    static func eventsBody(for path: String) -> String { path.hasSuffix("/feedback_events") ? events : "[]" }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        Self.requests.append(request)
        let path = request.url?.path ?? ""
        let isFeedbackItems = path.hasSuffix("/feedback_items")
        let next = Self.handler?(request)
            ?? (!isFeedbackItems ? (status: 200, body: Self.eventsBody(for: path))
                : Self.responses.isEmpty ? (status: 500, body: "") : Self.responses.removeFirst())
        let response = HTTPURLResponse(url: request.url!, statusCode: next.status, httpVersion: nil, headerFields: nil)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(next.body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

@MainActor
final class PortalWriteChecksTests: XCTestCase {
    private let client = SupabasePortalClient.shared
    private var wasDemoMode = false

    override func setUp() async throws {
        wasDemoMode = client.isDemoMode
        client.isDemoMode = false
        StubURLProtocol.responses = []
        StubURLProtocol.requests = []
        StubURLProtocol.handler = nil
        StubURLProtocol.events = "[]"
        URLProtocol.registerClass(StubURLProtocol.self)
    }

    override func tearDown() async throws {
        URLProtocol.unregisterClass(StubURLProtocol.self)
        client.isDemoMode = wasDemoMode
    }

    func testBatchDeleteIsOneRequestAskingForTheRowsBack() async throws {
        StubURLProtocol.responses = [(200, #"[{"id":"a"},{"id":"b"}]"#)]
        try await client.batchDelete(ids: ["a", "b"])

        let deletes = StubURLProtocol.requests.filter { $0.url?.path.hasSuffix("/feedback_items") == true }
        XCTAssertEqual(deletes.count, 1)
        let request = try XCTUnwrap(deletes.first)
        XCTAssertEqual(request.httpMethod, "DELETE")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Prefer"), "return=representation")
        XCTAssertTrue(try XCTUnwrap(request.url?.query).contains("id=in.(a,b)"))
    }

    func testDeleteOfNothingFailsWhenTheReportStillExists() async {
        StubURLProtocol.responses = [(200, "[]"), (200, #"[{"id":"a"}]"#)]
        do {
            try await client.deleteFeedbackItem(id: "a")
            XCTFail("A delete that left the report in place must throw")
        } catch {
            XCTAssertTrue(error is PortalWriteError)
        }
    }

    func testDeleteOfAReportAlreadyGoneSucceeds() async throws {
        StubURLProtocol.responses = [(200, "[]"), (200, "[]")]
        try await client.deleteFeedbackItem(id: "a")
        XCTAssertEqual(StubURLProtocol.requests.last?.httpMethod, "GET")
    }

    /// URLProtocol hands the body over as a stream, so a test reads it from there.
    private func removedPaths() throws -> [String] {
        let requests = StubURLProtocol.requests.filter { $0.url?.path.hasSuffix("/object/feedbackkit") == true }
        return try requests.flatMap { request -> [String] in
            let stream = try XCTUnwrap(request.httpBodyStream)
            stream.open()
            defer { stream.close() }
            var data = Data()
            var buffer = [UInt8](repeating: 0, count: 4096)
            while stream.hasBytesAvailable {
                let count = stream.read(&buffer, maxLength: buffer.count)
                if count <= 0 { break }
                data.append(contentsOf: buffer[0..<count])
            }
            struct Body: Decodable { let prefixes: [String] }
            return try JSONDecoder().decode(Body.self, from: data).prefixes
        }
    }

    func testDeletingAReportRemovesItsFilesAndPreviews() async throws {
        StubURLProtocol.events = #"[{"feedback_id":"a","data":{"media_path":"p/a/after/1.mp4"}},{"feedback_id":"a","data":null}]"#
        StubURLProtocol.responses = [(200, #"[{"id":"a","screenshot_raw_path":"p/a/raw.png","screenshot_annotated_path":null,"attachment_path":"p/a/attachment/f.txt"}]"#)]

        try await client.deleteFeedbackItem(id: "a")

        XCTAssertEqual(Set(try removedPaths()), ["p/a/raw.png", "p/a/attachment/f.txt", "p/a/after/1.mp4"])
    }

    func testAFailedDeleteLeavesTheFilesAlone() async throws {
        StubURLProtocol.events = #"[{"feedback_id":"a","data":{"media_path":"p/a/after/1.mp4"}}]"#
        StubURLProtocol.responses = [(200, "[]"), (200, #"[{"id":"a"}]"#)]

        do {
            try await client.deleteFeedbackItem(id: "a")
            XCTFail("A delete that left the report in place must throw")
        } catch {}

        XCTAssertEqual(try removedPaths(), [])
    }

    func testUpdatesThatChangeNothingFail() async {
        StubURLProtocol.responses = [(200, "[]")]
        do {
            try await client.updateFeedbackArchive(id: "a", isArchived: true)
            XCTFail("An update that changed no row must throw")
        } catch {
            XCTAssertTrue(error is PortalWriteError)
        }
    }

    func testFailedDeleteShowsAnError() async throws {
        let state = AppState()
        let item = DemoData.sampleFeedbackItems[0]
        state.feedbackItems = [item]
        StubURLProtocol.responses = [(500, "")]

        await state.delete(item: item)

        XCTAssertNotNil(state.actionErrorMessage)
    }

    /// The reported bug: a list fetched while a delete was on its way still has
    /// the report, and it must not reappear.
    func testRefreshDoesNotBringBackADeletedReport() async throws {
        let item = DemoData.sampleFeedbackItems[0]
        let projectId = item.projectId
        let deletedId = item.id
        StubURLProtocol.handler = { request in
            guard request.url?.path.hasSuffix("/feedback_items") == true else { return (200, "[]") }
            if request.httpMethod == "DELETE" { return (200, #"[{"id":"\#(deletedId)"}]"#) }
            // Stale on purpose: still has the report the delete just removed.
            return (200, """
            [{"id":"\(deletedId)","project_id":"\(projectId)","created_at":"2026-11-07T00:00:00Z"},
             {"id":"kept","project_id":"\(projectId)","created_at":"2026-11-06T00:00:00Z"}]
            """)
        }
        let state = AppState()
        state.selectedProject = DemoData.sampleProjects[0]
        state.feedbackItems = [item]

        await state.delete(item: item)
        await state.loadFeedback()

        XCTAssertEqual(state.feedbackItems.map(\.id), ["kept"])
        XCTAssertNil(state.actionErrorMessage)
    }
}

/// What happens when the server doesn't accept the saved sign-in.
@MainActor
final class PortalSessionTests: XCTestCase {
    /// Not the shared one: the app hosting the tests would switch screens with it.
    private var client: SupabasePortalClient!
    private var savedDemoMode: Any?

    override func setUp() async throws {
        savedDemoMode = UserDefaults.standard.object(forKey: "portal_demo_mode")
        client = SupabasePortalClient()
        client.isDemoMode = false
        StubURLProtocol.requests = []
        URLProtocol.registerClass(StubURLProtocol.self)
        client.currentSession = PortalUserSession(accessToken: "old", refreshToken: "refresh-old", userId: "u", email: "e")
    }

    override func tearDown() async throws {
        client.signOut()
        URLProtocol.unregisterClass(StubURLProtocol.self)
        StubURLProtocol.handler = nil
        UserDefaults.standard.set(savedDemoMode, forKey: "portal_demo_mode")
    }

    /// Refuses the token "old"; `refresh` is the answer to a refresh.
    private func stub(refresh: (status: Int, body: String)) {
        StubURLProtocol.handler = { request in
            if request.url?.path.hasSuffix("/auth/v1/token") == true { return refresh }
            if request.value(forHTTPHeaderField: "Authorization") == "Bearer old" {
                return (401, #"{"code":"PGRST301","message":"No suitable key or wrong key type"}"#)
            }
            return (200, "[]")
        }
    }

    private var refreshes: Int {
        StubURLProtocol.requests.filter { $0.url?.path.hasSuffix("/auth/v1/token") == true }.count
    }

    func testASessionTheServerRefusesEndsAtTheSignInScreen() async {
        stub(refresh: (400, #"{"code":400,"msg":"Refresh token is not valid"}"#))
        do {
            _ = try await client.fetchProjects()
            XCTFail("Must throw")
        } catch {
            XCTAssertTrue(error is PortalSessionExpiredError, "\(error)")
        }
        XCTAssertNil(client.currentSession)
        XCTAssertNotNil(client.sessionNotice)
    }

    func testAServerErrorOrWrongKeyWhileRefreshingKeepsTheSession() async {
        for status in [401, 429, 503] {
            stub(refresh: (status, ""))
            _ = try? await client.fetchProjects()
            XCTAssertEqual(client.currentSession?.accessToken, "old", "\(status)")
        }
    }

    func testRequestsThatFailTogetherShareOneRefresh() async throws {
        stub(refresh: (200, #"{"access_token":"new","refresh_token":"refresh-new"}"#))
        let client = client!
        async let first = client.fetchProjects()
        async let second = client.fetchProjects()
        async let third = client.fetchProjects()
        _ = try await (first, second, third)
        XCTAssertEqual(refreshes, 1)
        XCTAssertEqual(client.currentSession?.refreshToken, "refresh-new")
    }

    func testARefusedPastedTokenSignsOut() async {
        stub(refresh: (500, ""))
        client.currentSession = PortalUserSession(accessToken: "old", refreshToken: "", userId: "u", email: "e")
        _ = try? await client.fetchProjects()
        XCTAssertNil(client.currentSession)
        XCTAssertEqual(refreshes, 0)
    }

    func testRecognizesTheRetiredServer() {
        func token(_ iss: String) -> String {
            let payload = Data(#"{"iss":"\#(iss)","sub":"u"}"#.utf8).base64EncodedString()
                .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
                .replacingOccurrences(of: "=", with: "")
            return "h.\(payload).s"
        }
        let retired = "https://\(SupabasePortalClient.retiredProjectRef).example/auth/v1"
        XCTAssertTrue(SupabasePortalClient.isRetired(accessToken: token(retired)))
        XCTAssertFalse(SupabasePortalClient.isRetired(accessToken: token(SupabasePortalClient.defaultProdUrl + "/auth/v1")))
        XCTAssertFalse(SupabasePortalClient.isRetired(accessToken: "not-a-jwt"))
        XCTAssertFalse(SupabasePortalClient.isRetired(url: nil))
    }

    func testASavedSessionFromTheRetiredServerAsksToSignInAgain() throws {
        let payload = Data(#"{"iss":"https://\#(SupabasePortalClient.retiredProjectRef).example/auth/v1"}"#.utf8).base64EncodedString()
        KeychainHelper.saveString(key: "access_token", value: "h.\(payload).s")
        KeychainHelper.saveString(key: "user_id", value: "u")
        KeychainHelper.saveString(key: "email", value: "e")
        try XCTSkipIf(KeychainHelper.loadString(key: "access_token") == nil, "No keychain in this environment")

        let fresh = SupabasePortalClient()
        XCTAssertNil(fresh.currentSession)
        XCTAssertNotNil(fresh.sessionNotice)
        XCTAssertNil(KeychainHelper.loadString(key: "access_token"))
    }

    func testASavedRetiredServerIsReplaced() {
        let defaults = UserDefaults.standard
        let saved = ["portal_supabase_url", "portal_anon_key"].map { ($0, defaults.string(forKey: $0)) }
        defer { saved.forEach { defaults.set($0.1, forKey: $0.0) } }
        defaults.set("https://\(SupabasePortalClient.retiredProjectRef).example", forKey: "portal_supabase_url")
        defaults.set("retired-key", forKey: "portal_anon_key")

        let fresh = SupabasePortalClient()
        XCTAssertEqual(fresh.supabaseUrl, SupabasePortalClient.defaultProdUrl)
        XCTAssertEqual(fresh.anonKey, SupabasePortalClient.defaultProdAnonKey)
    }
}
