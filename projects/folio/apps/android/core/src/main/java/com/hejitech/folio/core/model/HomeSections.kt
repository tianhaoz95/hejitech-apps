package com.hejitech.folio.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the home screen shows, worked out from the artifact list: three counts at the top, what
 * needs your review, your favorites, then everything else by when it last changed (Today, This
 * week, Earlier). An artifact appears once: in review if it needs it, else in favorites, else in
 * its day group.
 */
data class HomeSections(
    val review: List<ArtifactSummary>,
    val favorites: List<ArtifactSummary>,
    val today: List<ArtifactSummary>,
    val thisWeek: List<ArtifactSummary>,
    val earlier: List<ArtifactSummary>,
    val suggestionsToReview: Int,
    val changedToday: Int,
    val openComments: Int?
) {
    val dayGroups: List<Pair<String, List<ArtifactSummary>>>
        get() = listOf("Today" to today, "This week" to thisWeek, "Earlier" to earlier)
            .filter { it.second.isNotEmpty() }

    companion object {
        fun build(
            artifacts: List<ArtifactSummary>,
            now: Instant = Instant.now(),
            zone: ZoneId = ZoneId.systemDefault()
        ): HomeSections {
            val todayDate = now.atZone(zone).toLocalDate()
            val startOfToday = todayDate.atStartOfDay(zone).toInstant()
            val weekStart = todayDate.minusDays(6).atStartOfDay(zone).toInstant()

            val sorted = artifacts.sortedByDescending { it.updatedInstant }
            val review = sorted.filter { it.needsReview }
            val others = sorted.filter { !it.needsReview }
            val favorites = others.filter { it.isFavorite }
            val rest = others.filter { !it.isFavorite }
            val today = rest.filter { !it.updatedInstant.isBefore(startOfToday) }
            val thisWeek = rest.filter { it.updatedInstant.isBefore(startOfToday) && !it.updatedInstant.isBefore(weekStart) }
            val earlier = rest.filter { it.updatedInstant.isBefore(weekStart) }

            val suggestionsToReview = review.sumOf { it.openSuggestions }
            val changedToday = artifacts.count { !it.updatedInstant.isBefore(startOfToday) }
            val openComments = if (artifacts.any { it.unresolvedComments != null }) {
                artifacts.sumOf { it.unresolvedComments ?: 0 }
            } else {
                null
            }

            return HomeSections(
                review = review,
                favorites = favorites,
                today = today,
                thisWeek = thisWeek,
                earlier = earlier,
                suggestionsToReview = suggestionsToReview,
                changedToday = changedToday,
                openComments = openComments
            )
        }

        /**
         * A short time for a row: "Now", "12m", "3h" today, "Yesterday", a weekday this week, else
         * "Nov 14" (with the year when it isn't this year).
         */
        fun shortTime(
            instant: Instant,
            now: Instant = Instant.now(),
            zone: ZoneId = ZoneId.systemDefault(),
            locale: Locale = Locale.getDefault()
        ): String {
            val zDate = instant.atZone(zone)
            val zNow = now.atZone(zone)
            val seconds = (now.epochSecond - instant.epochSecond).coerceAtLeast(0)
            if (zDate.toLocalDate() == zNow.toLocalDate()) {
                if (seconds < 60) return "Now"
                if (seconds < 3600) return "${seconds / 60}m"
                return "${seconds / 3600}h"
            }
            if (zDate.toLocalDate() == zNow.toLocalDate().minusDays(1)) return "Yesterday"
            if (seconds < 6 * 86_400L) {
                return DateTimeFormatter.ofPattern("EEE", locale).format(zDate)
            }
            val pattern = if (zDate.year == zNow.year) "MMM d" else "MMM d, yyyy"
            return DateTimeFormatter.ofPattern(pattern, locale).format(zDate)
        }
    }
}
