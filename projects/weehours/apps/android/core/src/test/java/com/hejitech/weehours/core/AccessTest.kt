package com.hejitech.weehours.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import java.util.UUID

/** The same rules as the server's weehours.can / events_permitted (and LogCore AccessTests, web access.test.ts). */
class AccessTest {
    private val owner = UUID.randomUUID()
    private val sitter = UUID.randomUUID()
    private val baby = Baby(name = "Mia", birthDate = Date())
    private fun household(perms: Map<String, Boolean>? = null) = Household(
        babies = listOf(baby),
        caregivers = listOf(
            Caregiver(id = owner, name = "Alex", access = "owner"),
            Caregiver(id = sitter, name = "Sam", access = "caregiver", perms = perms),
        )
    )
    private fun event(by: UUID, fields: Map<String, FieldValue> = emptyMap(), supersedes: UUID? = null, type: String = "diaper") =
        LogEvent(householdId = UUID.randomUUID(), babyId = baby.id, type = type, fields = fields, loggedBy = by,
            provenance = Provenance(surface = Surface.PHONE, input = InputKind.TAP), supersedes = supersedes)

    @Test fun caregiverDefaults() {
        val h = household()
        assertTrue(h.can(Permission.PHOTOS, sitter))
        assertFalse(h.can(Permission.EDIT_OTHERS, sitter))
        assertFalse(h.can(Permission.INVITE, sitter))
        assertFalse(h.can(Permission.SETTINGS, sitter))
        assertTrue(h.can(Permission.SETTINGS, owner))
        assertTrue(h.can(Permission.SETTINGS, UUID.randomUUID()))   // not a member yet (no account): everything
    }

    @Test fun switchesApply() {
        val h = household(mapOf("photos" to false, "settings" to true))
        assertFalse(h.can(Permission.PHOTOS, sitter))
        assertTrue(h.can(Permission.SETTINGS, sitter))
    }

    @Test fun changeOnlyYourOwnChain() {
        val h = household()
        val mine = event(sitter)
        val theirs = event(owner)
        val myEditOfTheirs = event(sitter, supersedes = theirs.id)
        val all = listOf(mine, theirs, myEditOfTheirs)
        assertTrue(h.mayChange(mine, all, sitter))
        assertFalse(h.mayChange(theirs, all, sitter))
        assertEquals(owner, authorOf(myEditOfTheirs, all))
        assertFalse(h.mayChange(myEditOfTheirs, all, sitter))
        assertTrue(h.mayChange(theirs, all, owner))
        assertTrue(household(mapOf("edit_others" to true)).mayChange(theirs, all, sitter))
    }

    @Test fun finishingAndDetailsAreAlwaysAllowed() {
        val h = household()
        val ongoing = event(owner, mapOf("ongoing" to FieldValue.Bool(true)), type = "sleep")
        val needs = event(owner, mapOf("needs_details" to FieldValue.Bool(true)))
        assertTrue(h.mayChange(ongoing, listOf(ongoing), sitter, edit = true))
        assertTrue(h.mayChange(needs, listOf(needs), sitter, edit = true))
        assertFalse(h.mayChange(ongoing, listOf(ongoing), sitter))
    }

    @Test fun decodesServerMembers() {
        val json = """{"id":"${UUID.randomUUID()}","babies":[],"caregivers":[{"id":"$sitter","name":"Sam","access":"caregiver","perms":{"photos":false},"avatar":"bear"}]}"""
        val h = LogCoding.json.decodeFromString(Household.serializer(), json)
        val c = h.caregivers.single()
        assertEquals("bear", c.avatar)
        assertFalse(c.can(Permission.PHOTOS))
    }
}
