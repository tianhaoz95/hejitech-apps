package com.hejitech.folio.core

import com.hejitech.folio.core.model.*
import com.hejitech.folio.core.net.BackendConfig
import com.hejitech.folio.core.sync.WatchSyncPayload
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ModelsTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Test
    fun decodesArtifactSummaryWithAllFields() {
        val raw = """
            {
              "id": "art-1",
              "slug": "seedpage2",
              "title": "Q3 Launch Plan",
              "description": "Shared roadmap",
              "visibility": "link",
              "role": "owner",
              "head_version": 4,
              "open_suggestions": 2,
              "review_agent": "Claude",
              "unresolved_comments": 3,
              "favorite": true,
              "tags": ["roadmap", "q3"],
              "updated_at": "2026-11-18T05:51:45.123456+00:00",
              "created_at": "2026-11-10T01:00:00Z"
            }
        """.trimIndent()
        val item = json.decodeFromString<ArtifactSummary>(raw)
        assertEquals("seedpage2", item.slug)
        assertEquals(Visibility.LINK, item.visibility)
        assertEquals(Role.OWNER, item.role)
        assertEquals(4, item.headVersion)
        assertEquals(2, item.openSuggestions)
        assertEquals("Claude", item.reviewAgent)
        assertEquals(3, item.unresolvedComments)
        assertTrue(item.isFavorite)
        assertTrue(item.needsReview)
        assertEquals(listOf("roadmap", "q3"), item.tagList)
        assertNotNull(FolioDate.parse(item.updatedAt))
    }

    @Test
    fun decodesAccountSettingsAndUsage() {
        val raw = """
            {
              "retention": { "max_artifacts": 25, "max_versions": null },
              "retention_locked": true,
              "usage": {
                "period": "2026-12",
                "period_start": "2026-12-01T00:00:00Z",
                "period_end": "2027-01-01T00:00:00Z",
                "storage_bytes": 524288,
                "storage_limit_bytes": 10485760,
                "requests": 120,
                "api_requests": 80,
                "mcp_requests": 40,
                "requests_limit": 10000,
                "artifacts": 5,
                "favorite_artifacts": 2,
                "artifacts_limit": 25,
                "versions": 14,
                "saves": 80,
                "saves_limit": 100,
                "limits_start": "2027-02-01T00:00:00.000Z"
              }
            }
        """.trimIndent()
        val s = json.decodeFromString<AccountSettings>(raw)
        assertEquals(25, s.retention.maxArtifacts)
        assertNull(s.retention.maxVersions)
        assertTrue(s.retentionLocked)
        assertEquals(0.05f, s.usage.storageRatio, 0.001f)
        assertEquals(0.2f, s.usage.artifactsRatio, 0.001f)
        assertEquals(0.8f, s.usage.savesRatio, 0.001f)
        assertEquals(0f, s.usage.copy(savesLimit = null).savesRatio, 0.001f)
        assertEquals("February 1, 2027", FolioDate.longDay(s.usage.limitsStart!!, java.util.Locale.US))
    }

    @Test
    fun roundTripsWatchSyncPayload() {
        val session = AuthSession(
            accessToken = "acc",
            refreshToken = "ref",
            userId = "u1",
            email = "test@example.com",
            expiresAtEpochMs = 1_800_000_000_000L,
            site = BackendConfig.PRODUCTION.site
        )
        val payload = WatchSyncPayload(session = session, backend = BackendConfig.PRODUCTION, timestampMs = 42L)
        val decoded = WatchSyncPayload.decode(payload.encode())
        assertEquals(payload, decoded)
    }
}
