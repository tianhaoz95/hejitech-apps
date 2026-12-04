package com.hejitech.folio.core

import com.hejitech.folio.core.model.ArtifactSummary
import com.hejitech.folio.core.model.HomeSections
import com.hejitech.folio.core.model.Role
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class HomeSectionsTest {

    private fun artifact(
        slug: String,
        updatedAt: String,
        role: Role = Role.OWNER,
        openSuggestions: Int = 0,
        favorite: Boolean = false,
        unresolvedComments: Int? = 0
    ) = ArtifactSummary(
        id = slug,
        slug = slug,
        title = slug,
        role = role,
        openSuggestions = openSuggestions,
        favorite = favorite,
        unresolvedComments = unresolvedComments,
        updatedAt = updatedAt,
        createdAt = updatedAt
    )

    @Test
    fun groupsEachArtifactOnceByPriority() {
        val now = Instant.parse("2026-12-03T18:00:00Z")
        val list = listOf(
            artifact("rev", "2026-12-03T17:00:00Z", openSuggestions = 2, favorite = true, unresolvedComments = 1),
            artifact("viewer-sug", "2026-12-03T16:00:00Z", role = Role.VIEWER, openSuggestions = 1, favorite = false, unresolvedComments = 2),
            artifact("fav", "2026-11-01T10:00:00Z", favorite = true, unresolvedComments = 0),
            artifact("week", "2026-12-01T10:00:00Z", unresolvedComments = 0),
            artifact("old", "2026-10-01T10:00:00Z", unresolvedComments = 0)
        )
        val sections = HomeSections.build(list, now = now, zone = ZoneOffset.UTC)
        assertEquals(listOf("rev"), sections.review.map { it.slug })
        assertEquals(listOf("fav"), sections.favorites.map { it.slug })
        assertEquals(listOf("viewer-sug"), sections.today.map { it.slug })
        assertEquals(listOf("week"), sections.thisWeek.map { it.slug })
        assertEquals(listOf("old"), sections.earlier.map { it.slug })
        assertEquals(2, sections.suggestionsToReview)
        assertEquals(2, sections.changedToday)
        assertEquals(3, sections.openComments)
    }
}
