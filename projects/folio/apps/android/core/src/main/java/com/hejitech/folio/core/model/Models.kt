package com.hejitech.folio.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.time.format.FormatStyle
import java.time.ZoneOffset

@Serializable
enum class Role {
    @SerialName("owner") OWNER,
    @SerialName("editor") EDITOR,
    @SerialName("viewer") VIEWER;

    val canEdit: Boolean get() = this != VIEWER
    val canReview: Boolean get() = this != VIEWER
    val label: String get() = name.lowercase().replaceFirstChar { it.uppercase() }
    val apiValue: String get() = name.lowercase()
}

@Serializable
enum class Visibility {
    @SerialName("private") PRIVATE,
    @SerialName("link") LINK;

    val apiValue: String get() = name.lowercase()
}

@Serializable
data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String? = null,
    val expiresAtEpochMs: Long,
    val site: String? = null
)

@Serializable
data class ArtifactSummary(
    val id: String,
    val slug: String,
    val title: String,
    val description: String = "",
    val visibility: Visibility = Visibility.PRIVATE,
    val role: Role = Role.VIEWER,
    @SerialName("head_version") val headVersion: Int = 1,
    @SerialName("open_suggestions") val openSuggestions: Int = 0,
    @SerialName("review_agent") val reviewAgent: String? = null,
    @SerialName("unresolved_comments") val unresolvedComments: Int? = null,
    val favorite: Boolean? = null,
    val tags: List<String>? = null,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("created_at") val createdAt: String
) {
    val isFavorite: Boolean get() = favorite == true
    val tagList: List<String> get() = tags.orEmpty()
    val needsReview: Boolean get() = openSuggestions > 0 && role.canReview
    val updatedInstant: Instant get() = FolioDate.parse(updatedAt) ?: Instant.EPOCH
    val createdInstant: Instant get() = FolioDate.parse(createdAt) ?: Instant.EPOCH
}

@Serializable
data class SearchHit(
    val artifact: ArtifactSummary,
    @SerialName("matched_in") val matchedIn: List<String> = emptyList(),
    val files: List<FileMatch> = emptyList()
) {
    @Serializable
    data class FileMatch(
        val path: String,
        val excerpt: String
    )
}

@Serializable
data class ProStatus(
    val pro: Boolean = false,
    val source: String? = null,
    val plan: String? = null,
    val until: String? = null,
    val manage: String? = null,
    @SerialName("had_purchase") val hadPurchase: Boolean = false,
    val limits: Limits? = null,
    val free: Limits? = null,
    @SerialName("pro_limits") val proLimits: Limits? = null,
    val artifacts: Int? = null
) {
    @Serializable
    data class Limits(
        val artifacts: Int = 0,
        val versionBytes: Int = 0,
        val webhooks: Int = 0
    )
}

@Serializable
data class Artifact(
    val id: String,
    val slug: String,
    val title: String,
    val description: String = "",
    val visibility: Visibility = Visibility.PRIVATE,
    val tags: List<String>? = null,
    @SerialName("max_versions") val maxVersions: Int? = null,
    @SerialName("head_version") val headVersion: Int = 1,
    @SerialName("updated_at") val updatedAt: String? = null
) {
    val tagList: List<String> get() = tags.orEmpty()
}

@Serializable
data class RetentionSettings(
    @SerialName("max_artifacts") val maxArtifacts: Int? = null,
    @SerialName("max_versions") val maxVersions: Int? = null
)

@Serializable
data class UsageSummary(
    val period: String = "",
    @SerialName("period_start") val periodStart: String = "",
    @SerialName("period_end") val periodEnd: String = "",
    @SerialName("storage_bytes") val storageBytes: Long = 0,
    @SerialName("storage_limit_bytes") val storageLimitBytes: Long = 0,
    val requests: Int = 0,
    @SerialName("api_requests") val apiRequests: Int = 0,
    @SerialName("mcp_requests") val mcpRequests: Int = 0,
    @SerialName("requests_limit") val requestsLimit: Int = 0,
    val artifacts: Int = 0,
    @SerialName("favorite_artifacts") val favoriteArtifacts: Int = 0,
    @SerialName("artifacts_limit") val artifactsLimit: Int = 0,
    val versions: Int = 0,
    /** New versions this month; null from an older server. */
    val saves: Int? = null,
    /** Null with Pro: no fixed limit. */
    @SerialName("saves_limit") val savesLimit: Int? = null,
    /** Free plan: when its limits start, while that's ahead. */
    @SerialName("limits_start") val limitsStart: String? = null
) {
    val savesRatio: Float get() = savesLimit?.takeIf { it > 0 }?.let { ((saves ?: 0).toDouble() / it).coerceIn(0.0, 1.0).toFloat() } ?: 0f
    val storageRatio: Float get() = if (storageLimitBytes > 0) (storageBytes.toDouble() / storageLimitBytes).coerceIn(0.0, 1.0).toFloat() else 0f
    val requestsRatio: Float get() = if (requestsLimit > 0) (requests.toDouble() / requestsLimit).coerceIn(0.0, 1.0).toFloat() else 0f
    val artifactsRatio: Float get() = if (artifactsLimit > 0) (artifacts.toDouble() / artifactsLimit).coerceIn(0.0, 1.0).toFloat() else 0f
}

@Serializable
data class PrunedCounts(
    val artifacts: Int = 0,
    val versions: Int = 0
)

@Serializable
data class AccountSettings(
    val retention: RetentionSettings = RetentionSettings(),
    /** Free plan: [retention] is a fixed preset that only Folio Pro can change. */
    @SerialName("retention_locked") val retentionLocked: Boolean = false,
    val usage: UsageSummary = UsageSummary(),
    val pruned: PrunedCounts? = null
)

@Serializable
data class VersionHead(
    val number: Int,
    val message: String = "",
    val agent: String = "",
    val model: String? = null,
    val kind: String? = null,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class FileView(
    val path: String,
    val type: String = "text/plain",
    val size: Int = 0,
    val text: Boolean? = null
)

@Serializable
data class ArtifactDetail(
    val artifact: Artifact,
    val role: Role? = null,
    val head: VersionHead,
    val files: List<FileView> = emptyList(),
    @SerialName("open_suggestions") val openSuggestions: Int = 0,
    @SerialName("unresolved_comments") val unresolvedComments: Int = 0,
    @SerialName("mcp_url") val mcpUrl: String? = null
)

@Serializable
data class Version(
    val number: Int,
    val parent: Int? = null,
    val message: String = "",
    val agent: String = "",
    val model: String? = null,
    val via: String? = null,
    val kind: String? = null,
    @SerialName("restored_from") val restoredFrom: Int? = null,
    @SerialName("created_at") val createdAt: String,
    val files: Int? = null
)

@Serializable
enum class SuggestionStatus {
    @SerialName("open") OPEN,
    @SerialName("accepted") ACCEPTED,
    @SerialName("rejected") REJECTED,
    @SerialName("withdrawn") WITHDRAWN
}

@Serializable
data class Suggestion(
    val id: String,
    val number: Int,
    @SerialName("base_version") val baseVersion: Int,
    val title: String,
    val rationale: String = "",
    val status: SuggestionStatus = SuggestionStatus.OPEN,
    val agent: String = "",
    val model: String? = null,
    @SerialName("resolved_agent") val resolvedAgent: String? = null,
    @SerialName("resolution_note") val resolutionNote: String? = null,
    @SerialName("result_version") val resultVersion: Int? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("resolved_at") val resolvedAt: String? = null
)

@Serializable
data class DiffLine(
    val kind: Kind,
    val text: String,
    val a: Int? = null,
    val b: Int? = null
) {
    @Serializable
    enum class Kind {
        @SerialName("same") SAME,
        @SerialName("add") ADD,
        @SerialName("del") DEL
    }
}

@Serializable
data class Hunk(
    val aStart: Int = 0,
    val aLines: Int = 0,
    val bStart: Int = 0,
    val bLines: Int = 0,
    val lines: List<DiffLine> = emptyList()
)

@Serializable
data class FileDiff(
    val path: String,
    val status: Status,
    val from: String? = null,
    val hunks: List<Hunk> = emptyList(),
    val added: Int = 0,
    val removed: Int = 0,
    val truncated: Boolean? = null
) {
    @Serializable
    enum class Status {
        @SerialName("added") ADDED,
        @SerialName("deleted") DELETED,
        @SerialName("modified") MODIFIED,
        @SerialName("renamed") RENAMED,
        @SerialName("binary") BINARY
    }
}

@Serializable
data class SuggestionDetail(
    val suggestion: Suggestion,
    val files: List<FileDiff> = emptyList(),
    @SerialName("applies_to_head") val appliesToHead: Boolean = true,
    @SerialName("head_version") val headVersion: Int = 1
)

@Serializable
data class VersionDiff(
    val from: Int,
    val to: Int,
    val files: List<FileDiff> = emptyList()
)

@Serializable
data class CommentAnchor(
    val selector: String? = null,
    val text: String? = null,
    val line: Int? = null,
    @SerialName("end_line") val endLine: Int? = null
) {
    val isEmpty: Boolean get() = selector.isNullOrBlank() && text.isNullOrBlank() && line == null && endLine == null
}

@Serializable
data class Comment(
    val id: String,
    val body: String,
    val agent: String = "",
    val model: String? = null,
    val version: Int? = null,
    val path: String? = null,
    val anchor: CommentAnchor? = null,
    @SerialName("reply_to") val replyTo: String? = null,
    val resolved: Boolean = false,
    @SerialName("created_at") val createdAt: String,
    val suggestion: Int? = null
)

@Serializable
data class ArtifactRef(
    val slug: String,
    val title: String
)

@Serializable
data class ActivityEvent(
    val id: Int,
    val kind: String,
    val version: Int? = null,
    @SerialName("suggestion_number") val suggestionNumber: Int? = null,
    val agent: String = "",
    val via: String? = null,
    val summary: String = "",
    @SerialName("created_at") val createdAt: String,
    val artifact: ArtifactRef? = null
)

@Serializable
data class EventPage(
    @SerialName("head_version") val headVersion: Int = 1,
    val events: List<ActivityEvent> = emptyList()
)

@Serializable
data class Member(
    @SerialName("user_id") val userId: String,
    val role: Role,
    val email: String? = null
)

@Serializable
data class Invite(
    val id: String,
    val role: Role,
    val uses: Int? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class Owner(
    val id: String,
    val email: String? = null
)

@Serializable
data class Sharing(
    val owner: Owner,
    val members: List<Member> = emptyList(),
    val invites: List<Invite> = emptyList(),
    val visibility: Visibility = Visibility.PRIVATE
)

@Serializable
data class NewInvite(
    val url: String,
    val role: Role,
    @SerialName("expires_at") val expiresAt: String? = null
)

@Serializable
data class AgentToken(
    val id: String,
    val name: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("last_used_at") val lastUsedAt: String? = null
)

@Serializable
data class NewToken(
    val id: String,
    val token: String
)

@Serializable
data class Created(
    val slug: String,
    val version: Int
)

@Serializable
data class PushPrefs(
    val suggestions: Boolean = true,
    val comments: Boolean = true,
    val edits: Boolean = true
)

data class NewFile(
    val path: String,
    val content: String? = null,
    val bytes: ByteArray? = null
)

/** Parses Postgres timestamps (`2026-11-18T05:51:45.123456+00:00`) and plain ISO 8601. */
object FolioDate {
    fun parse(raw: String): Instant? {
        if (raw.isBlank()) return null
        var s = raw.trim().replace(' ', 'T')
        if (s.endsWith("+00")) s += ":00"
        return runCatching { Instant.parse(s) }
            .recoverCatching { OffsetDateTime.parse(s, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant() }
            .getOrNull()
    }

    fun shortRelative(raw: String, now: Instant = Instant.now()): String {
        val instant = parse(raw) ?: return ""
        return shortRelative(instant, now)
    }

    fun shortRelative(instant: Instant, now: Instant = Instant.now()): String {
        val delta = ((now.epochSecond - instant.epochSecond).coerceAtLeast(0))
        if (delta < 60) return "now"
        if (delta < 3600) return "${delta / 60}m"
        if (delta < 86_400) return "${delta / 3600}h"
        val days = delta / 86_400
        if (days < 30) return "${days}d"
        return "${days / 30}mo"
    }

    /** "February 1, 2027". In UTC, the limits' own day: in the US the phone's zone would say January 31. */
    fun longDay(raw: String, locale: Locale = Locale.getDefault()): String {
        val instant = parse(raw) ?: return raw.take(10)
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).withZone(ZoneOffset.UTC).format(instant)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format("%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format("%.2f GB", gb)
    }
}
