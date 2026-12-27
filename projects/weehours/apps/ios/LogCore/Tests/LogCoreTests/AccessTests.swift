import XCTest
@testable import LogCore

/// Household roles and a caregiver's switches (the server's weehours.can and events_permitted).
final class AccessTests: XCTestCase {
    private let tap = Provenance(surface: .phone, input: .tap)
    private let owner = UUID(), dad = UUID(), nanny = UUID(), hid = UUID(), baby = UUID()

    private func household(_ perms: [String: Bool]? = nil) -> Household {
        var h = Household(id: hid, babyId: baby)
        h.caregivers = [Caregiver(id: owner, name: "O", access: .owner), Caregiver(id: dad, name: "D"),
                        Caregiver(id: nanny, name: "N", access: .caregiver, perms: perms)]
        return h
    }
    private func event(_ by: UUID, _ fields: [String: FieldValue] = [:], supersedes: UUID? = nil) -> LogEvent {
        LogEvent(householdId: hid, babyId: baby, type: "diaper", fields: fields, occurredAt: Date(), loggedBy: by, provenance: tap, supersedes: supersedes)
    }

    func testOwnersParentsAndOldMembersMayDoEverything() {
        for p in Permission.allCases {
            XCTAssertTrue(household().can(p, me: owner))
            XCTAssertTrue(household().can(p, me: dad))
        }
    }

    func testCaregiverDefaultsAndSwitches() {
        XCTAssertTrue(household().can(.photos, me: nanny))
        XCTAssertFalse(household().can(.editOthers, me: nanny))
        XCTAssertFalse(household().can(.invite, me: nanny))
        XCTAssertTrue(household(["settings": true]).can(.settings, me: nanny))
        XCTAssertFalse(household(["photos": false]).can(.photos, me: nanny))
    }

    func testCaregiverChangesOwnEntriesFinishesOthersAndFillsInDetails() {
        let mine = event(nanny), theirs = event(dad)
        let ongoing = event(dad, ["ongoing": .bool(true)]), needs = event(dad, ["needs_details": .bool(true)])
        let edited = event(owner, supersedes: theirs.id)
        let all = [mine, theirs, ongoing, needs, edited]
        let h = household()
        XCTAssertTrue(h.mayChange(mine, in: all, me: nanny))
        XCTAssertFalse(h.mayChange(theirs, in: all, me: nanny))
        XCTAssertFalse(h.mayChange(edited, in: all, me: nanny, edit: true))
        XCTAssertEqual(Household.author(of: edited, in: all), dad)
        XCTAssertTrue(h.mayChange(ongoing, in: all, me: nanny, edit: true))
        XCTAssertFalse(h.mayChange(ongoing, in: all, me: nanny))
        XCTAssertTrue(h.mayChange(needs, in: all, me: nanny, edit: true))
        XCTAssertTrue(household(["edit_others": true]).mayChange(theirs, in: all, me: nanny))
    }

    func testDecodesMembersFromMyHousehold() throws {
        let json = #"{"id":"\#(nanny.uuidString)","name":"N","role":"Nanny","access":"caregiver","perms":{"photos":false},"avatar":"fox"}"#
        let c = try JSONDecoder().decode(Caregiver.self, from: Data(json.utf8))
        XCTAssertEqual(c.level, .caregiver)
        XCTAssertEqual(c.avatar, "fox")
        XCTAssertFalse(c.can(.photos))
    }
}
