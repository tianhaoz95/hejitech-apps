import XCTest
import SwiftUI
@testable import Voxbrief

@MainActor
final class WhatsNewViewTests: XCTestCase {

    func testCurrentVersionMatchesReleases() {
        XCTAssertEqual(WhatsNewView.currentVersion, "1.39.2")
        let latest = WhatsNewView.releases.first
        XCTAssertNotNil(latest)
        XCTAssertEqual(latest?.version, WhatsNewView.currentVersion)
    }

    func testCurrentReleaseContent() {
        let current = WhatsNewView.releases.first
        XCTAssertEqual(current?.version, "1.39.2")
        XCTAssertEqual(current?.features.count, 0)
        XCTAssertEqual(current?.improvementsAndFixes.filter { $0.kind == .fix }.count, 1)

        let v1391 = WhatsNewView.releases.first { $0.version == "1.39.1" }
        XCTAssertEqual(v1391?.features.count, 0)
        XCTAssertEqual(v1391?.improvementsAndFixes.filter { $0.kind == .fix }.count, 4)

        let v1390 = WhatsNewView.releases.first { $0.version == "1.39.0" }
        XCTAssertEqual(v1390?.features.count, 4)
        XCTAssertEqual(v1390?.improvementsAndFixes.count, 0)

        let onTopic = WhatsNewView.releases.first { $0.version == "1.38.1" }
        XCTAssertEqual(onTopic?.features.count, 0)
        XCTAssertEqual(onTopic?.improvementsAndFixes.filter { $0.kind == .fix }.count, 1)

        let days = WhatsNewView.releases.first { $0.version == "1.38.0" }
        XCTAssertEqual(days?.features.count, 3)
        XCTAssertEqual(days?.improvementsAndFixes.count, 0)

        let sdk = WhatsNewView.releases.first { $0.version == "1.37.1" }
        XCTAssertEqual(sdk?.features.count, 0)
        XCTAssertEqual(sdk?.improvementsAndFixes.filter { $0.kind == .improvement }.count, 1)

        let stayAwake = WhatsNewView.releases.first { $0.version == "1.37.0" }
        XCTAssertEqual(stayAwake?.features.count, 1)
        XCTAssertEqual(stayAwake?.improvementsAndFixes.count, 0)

        let topics = WhatsNewView.releases.first { $0.version == "1.36.0" }
        XCTAssertEqual(topics?.features.count, 1)
        XCTAssertEqual(topics?.improvementsAndFixes.count, 0)

        let cleanQuestions = WhatsNewView.releases.first { $0.version == "1.35.1" }
        XCTAssertEqual(cleanQuestions?.features.count, 0)
        XCTAssertEqual(cleanQuestions?.improvementsAndFixes.filter { $0.kind == .fix }.count, 1)

        let voice = WhatsNewView.releases.first { $0.version == "1.35.0" }
        XCTAssertEqual(voice?.features.count, 2)
        XCTAssertEqual(voice?.improvementsAndFixes.count, 0)

        let noKeyboard = WhatsNewView.releases.first { $0.version == "1.34.2" }
        XCTAssertEqual(noKeyboard?.features.count, 0)
        XCTAssertEqual(noKeyboard?.improvementsAndFixes.count, 1)

        let hello = WhatsNewView.releases.first { $0.version == "1.34.1" }
        XCTAssertEqual(hello?.features.count, 1)
        XCTAssertEqual(hello?.improvementsAndFixes.filter { $0.kind == .fix }.count, 1)

        let ask = WhatsNewView.releases.first { $0.version == "1.34.0" }
        XCTAssertEqual(ask?.features.count, 1)
        XCTAssertEqual(ask?.improvementsAndFixes.filter { $0.kind == .improvement }.count, 1)

        let crashFix = WhatsNewView.releases.first { $0.version == "1.33.1" }
        XCTAssertEqual(crashFix?.features.count, 1)
        XCTAssertEqual(crashFix?.improvementsAndFixes.filter { $0.kind == .fix }.count, 1)

        let report = WhatsNewView.releases.first { $0.version == "1.33.0" }
        XCTAssertEqual(report?.features.count, 2)
        XCTAssertEqual(report?.improvementsAndFixes.count, 1)

        let speakers = WhatsNewView.releases.first { $0.version == "1.32.0" }
        XCTAssertEqual(speakers?.features.count, 2)
        XCTAssertEqual(speakers?.improvementsAndFixes.count, 1)

        let brief = WhatsNewView.releases.first { $0.version == "1.31.2" }
        XCTAssertEqual(brief?.features.count, 2)
        XCTAssertEqual(brief?.improvementsAndFixes.count, 2)
        XCTAssertEqual(brief?.improvementsAndFixes.filter { $0.kind == .improvement }.count, 2)

        let titles = WhatsNewView.releases.first { $0.version == "1.31.1" }
        XCTAssertEqual(titles?.features.count, 1)
        XCTAssertEqual(titles?.improvementsAndFixes.count, 1)
        XCTAssertEqual(titles?.improvementsAndFixes.filter { $0.kind == .fix }.count, 1)

        let cleanedText = WhatsNewView.releases.first { $0.version == "1.31.0" }
        XCTAssertEqual(cleanedText?.features.count, 2)
        XCTAssertEqual(cleanedText?.improvementsAndFixes.count, 1)

        let allDay = WhatsNewView.releases.first { $0.version == "1.30.0" }
        XCTAssertEqual(allDay?.features.count, 2)
        XCTAssertEqual(allDay?.improvementsAndFixes.count, 2)
        XCTAssertEqual(allDay?.improvementsAndFixes.filter { $0.kind == .fix }.count, 1)

        let lockAndPause = WhatsNewView.releases.first { $0.version == "1.29.0" }
        XCTAssertEqual(lockAndPause?.features.count, 2)
        XCTAssertEqual(lockAndPause?.improvementsAndFixes.count, 1)

        let previous = WhatsNewView.releases.first { $0.version == "1.28.0" }
        XCTAssertEqual(previous?.features.count, 4)
        XCTAssertEqual(previous?.improvementsAndFixes.count, 1)
        XCTAssertEqual(previous?.improvementsAndFixes.filter { $0.kind == .fix }.count, 0)
    }

    func testReleaseSeparatesFeaturesFromImprovements() {
        guard let current = WhatsNewView.releases.first(where: { $0.version == "1.26.0" }) else {
            XCTFail("Missing v1.26.0 release")
            return
        }

        // 3 new features are shown up front
        XCTAssertEqual(current.features.count, 3)

        // Bug fixes & improvements are stored separately for secondary UI
        XCTAssertGreaterThanOrEqual(current.improvementsAndFixes.count, 3)

        // items property aggregates both for backward compatibility
        XCTAssertEqual(current.items.count, current.features.count + current.improvementsAndFixes.count)
    }

    func testHistoricalVersionsContainBothFeaturesAndImprovements() {
        let expectedVersions = ["1.34.1", "1.34.0", "1.33.3", "1.33.2", "1.33.1", "1.33.0", "1.32.0", "1.31.2", "1.31.1", "1.31.0", "1.30.0", "1.29.0", "1.28.0", "1.27.1", "1.27.0", "1.26.7", "1.26.6", "1.26.5", "1.26.4", "1.26.3", "1.26.2", "1.26.1", "1.26.0", "1.25.2", "1.25.1", "1.25.0", "1.24.0", "1.23.0", "1.22.0", "1.21.0", "1.20.0", "1.19.0", "1.18.0", "1.17.0", "1.16.0"]
        for version in expectedVersions {
            guard let release = WhatsNewView.releases.first(where: { $0.version == version }) else {
                XCTFail("Missing historical version \(version)")
                continue
            }
            XCTAssertFalse(release.features.isEmpty, "Features should not be empty for \(version)")
            XCTAssertFalse(release.improvementsAndFixes.isEmpty, "Improvements should not be empty for \(version)")
            XCTAssertFalse(release.tagline.isEmpty)
            XCTAssertFalse(release.date.isEmpty)
        }
    }

    func testWhatsNewItemKindClassification() {
        let featureItem = WhatsNewItem(
            icon: "star",
            tint: .blue,
            title: "New Feature",
            description: "Feature details",
            kind: .feature
        )
        let fixItem = WhatsNewItem(
            icon: "bandage",
            tint: .red,
            title: "Crash Fix",
            description: "Fix details",
            kind: .fix
        )
        let improvementItem = WhatsNewItem(
            icon: "speedometer",
            tint: .green,
            title: "Performance",
            description: "Faster loads",
            kind: .improvement
        )

        XCTAssertEqual(featureItem.kind, .feature)
        XCTAssertEqual(fixItem.kind, .fix)
        XCTAssertEqual(improvementItem.kind, .improvement)
        XCTAssertEqual(featureItem.kind.rawValue, "Feature")
        XCTAssertEqual(fixItem.kind.rawValue, "Bug Fix")
        XCTAssertEqual(improvementItem.kind.rawValue, "Improvement")
    }

    func testBackwardCompatibleReleaseHistoryItemInit() {
        let legacyItems = [
            WhatsNewItem(icon: "star", tint: .yellow, title: "Feature 1", description: "Desc 1"),
            WhatsNewItem(icon: "bolt", tint: .orange, title: "Feature 2", description: "Desc 2")
        ]
        let legacyRelease = ReleaseHistoryItem(
            version: "1.0.0",
            date: "Jan 2026",
            tagline: "Initial Release",
            items: legacyItems
        )

        XCTAssertEqual(legacyRelease.features.count, 2)
        XCTAssertEqual(legacyRelease.improvementsAndFixes.count, 0)
        XCTAssertEqual(legacyRelease.items.count, 2)
    }

    func testShouldShowAutomaticallyLogic() {
        let defaults = UserDefaults.standard
        let original = defaults.string(forKey: WhatsNewView.lastSeenVersionKey)
        defer {
            defaults.set(WhatsNewView.currentVersion, forKey: WhatsNewView.lastSeenVersionKey)
        }

        // When version is different, should show automatically
        defaults.set("1.19.0", forKey: WhatsNewView.lastSeenVersionKey)
        XCTAssertTrue(WhatsNewView.shouldShowAutomatically)

        // When version matches current, should not show automatically
        defaults.set(WhatsNewView.currentVersion, forKey: WhatsNewView.lastSeenVersionKey)
        XCTAssertFalse(WhatsNewView.shouldShowAutomatically)
    }

    func testWhatsNewItemRichDetailFields() {
        // Default values should be nil for backward compatibility
        let minimalItem = WhatsNewItem(
            icon: "star",
            tint: .blue,
            title: "Minimal Feature",
            description: "Just a summary"
        )
        XCTAssertNil(minimalItem.detailedDescription)
        XCTAssertNil(minimalItem.highlights)
        XCTAssertNil(minimalItem.screenshotName)
        XCTAssertNil(minimalItem.visualization)

        // Rich item with all optional fields provided
        let richItem = WhatsNewItem(
            icon: "sparkles",
            tint: .purple,
            title: "Rich Feature",
            description: "Summary text",
            kind: .feature,
            detailedDescription: "Full technical narrative explaining the architecture.",
            highlights: ["Bullet point 1", "Bullet point 2"],
            screenshotName: "preview_screenshot",
            visualization: .waveform
        )
        XCTAssertEqual(richItem.detailedDescription, "Full technical narrative explaining the architecture.")
        XCTAssertEqual(richItem.highlights?.count, 2)
        XCTAssertEqual(richItem.highlights?[0], "Bullet point 1")
        XCTAssertEqual(richItem.screenshotName, "preview_screenshot")
        XCTAssertEqual(richItem.visualization, .waveform)
    }

    func testWhatsNewVisualizationAllCases() {
        let expectedCases: [WhatsNewVisualization] = [
            .waveform,
            .swipeGesture,
            .pipeline,
            .vwaveMark,
            .complications,
            .actionButton
        ]
        XCTAssertEqual(WhatsNewVisualization.allCases.count, expectedCases.count)
        for visual in expectedCases {
            XCTAssertTrue(WhatsNewVisualization.allCases.contains(visual))
        }
    }

    func testCurrentReleaseContainsRichFeatureDetails() {
        guard let current = WhatsNewView.releases.first(where: { $0.version == "1.26.0" }) else {
            XCTFail("Missing v1.26.0 release")
            return
        }

        // Check that features in 1.26.0 have rich fields
        let featuresWithDetailedDesc = current.features.filter { $0.detailedDescription != nil }
        XCTAssertFalse(featuresWithDetailedDesc.isEmpty, "v1.26.0 should have features with detailedDescription")

        let featuresWithHighlights = current.features.filter { $0.highlights != nil && !$0.highlights!.isEmpty }
        XCTAssertFalse(featuresWithHighlights.isEmpty, "v1.26.0 should have features with highlights")

        let featuresWithVisualizations = current.features.filter { $0.visualization != nil }
        XCTAssertFalse(featuresWithVisualizations.isEmpty, "v1.26.0 should have features with visualization")
    }

    func testSpokenWPMAndCadenceLabel() {
        // 120 words in 60 seconds = 120 WPM (Conversational)
        let words = Array(repeating: "hello", count: 120).joined(separator: " ")
        let note1 = VoiceNote(
            id: UUID(),
            createdAt: Date(),
            duration: 60.0,
            audioFileName: "test1.m4a",
            rawTranscript: words,
            status: .ready,
            source: .phoneApp
        )
        XCTAssertEqual(note1.spokenWPM, 120)
        XCTAssertEqual(note1.speechCadenceLabel, "Conversational")

        // 50 words in 60 seconds = 50 WPM (Deliberate)
        let note2 = VoiceNote(
            id: UUID(),
            createdAt: Date(),
            duration: 60.0,
            audioFileName: "test2.m4a",
            rawTranscript: Array(repeating: "hello", count: 50).joined(separator: " "),
            status: .ready,
            source: .phoneApp
        )
        XCTAssertEqual(note2.spokenWPM, 50)
        XCTAssertEqual(note2.speechCadenceLabel, "Deliberate")

        // 200 words in 60 seconds = 200 WPM (Rapid)
        let note3 = VoiceNote(
            id: UUID(),
            createdAt: Date(),
            duration: 60.0,
            audioFileName: "test3.m4a",
            rawTranscript: Array(repeating: "hello", count: 200).joined(separator: " "),
            status: .ready,
            source: .phoneApp
        )
        XCTAssertEqual(note3.spokenWPM, 200)
        XCTAssertEqual(note3.speechCadenceLabel, "Rapid")
    }

    func testActionItemPriorities() {
        var note = VoiceNote(
            id: UUID(),
            createdAt: Date(),
            duration: 30.0,
            audioFileName: "test.m4a",
            cleanedNote: "## Action Items\n- [ ] Task Alpha\n- [ ] Task Beta",
            status: .ready,
            source: .phoneApp
        )

        XCTAssertNil(note.priority(for: "Task Alpha"))
        note.actionItemPriorities["Task Alpha"] = "HIGH"
        XCTAssertEqual(note.priority(for: "Task Alpha"), "HIGH")
    }

    func testRepositoryBulkOperations() {
        let repo = NoteRepository.shared
        let noteA = VoiceNote(id: UUID(), createdAt: Date(), duration: 10, audioFileName: "a.m4a", status: .ready, source: .phoneApp)
        let noteB = VoiceNote(id: UUID(), createdAt: Date(), duration: 15, audioFileName: "b.m4a", status: .ready, source: .phoneApp)

        repo.save(noteA)
        repo.save(noteB)

        let targetIDs: Set<UUID> = [noteA.id, noteB.id]

        repo.bulkSetFavorite(ids: targetIDs, isFavorite: true)
        XCTAssertTrue(repo.note(withId: noteA.id)?.isFavorite == true)
        XCTAssertTrue(repo.note(withId: noteB.id)?.isFavorite == true)

        repo.bulkSetPinned(ids: targetIDs, isPinned: true)
        XCTAssertTrue(repo.note(withId: noteA.id)?.isPinned == true)
        XCTAssertTrue(repo.note(withId: noteB.id)?.isPinned == true)

        repo.bulkAddTag(ids: targetIDs, tag: "Sprint25")
        XCTAssertTrue(repo.note(withId: noteA.id)?.tags.contains("#Sprint25") == true)
        XCTAssertTrue(repo.note(withId: noteB.id)?.tags.contains("#Sprint25") == true)

        // Cleanup
        repo.delete(id: noteA.id)
        repo.delete(id: noteB.id)
    }

    func testAppendContentToNote() {
        let repo = NoteRepository.shared
        let note = VoiceNote(
            id: UUID(),
            createdAt: Date(),
            duration: 20,
            audioFileName: "append_test.m4a",
            cleanedNote: "# Original Title\n\nOriginal content.",
            status: .ready,
            source: .phoneApp
        )
        repo.save(note)

        repo.appendContent(id: note.id, text: "Follow-up notes appended.")
        let updated = repo.note(withId: note.id)
        XCTAssertNotNil(updated)
        XCTAssertTrue(updated?.cleanedNote.contains("Follow-up notes appended.") == true)

        repo.delete(id: note.id)
    }
}

