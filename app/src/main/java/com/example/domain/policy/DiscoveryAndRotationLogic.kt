package com.example.domain.policy

import com.example.domain.model.MediaType
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.SortOption
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.random.Random

/**
 * Pure Kotlin selection, recommendation, filtering, sorting, and scheduling helpers.
 */
object DiscoveryLogic {

    fun selectWallpaperOfTheDay(
        items: List<Wallpaper>,
        calendar: Calendar = Calendar.getInstance(),
    ): Wallpaper? {
        if (items.isEmpty()) return null
        val sorted = items.sortedBy { it.id }
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val seed = year * 10_000 + month * 100 + day
        val index = abs(seed * 2654435761L.toInt()) % sorted.size
        return sorted[index]
    }

    fun findSimilar(target: Wallpaper, candidates: List<Wallpaper>, limit: Int = 8): List<Wallpaper> {
        val targetTags = target.tags.map { it.lowercase(Locale.US) }.toSet()
        val targetCats = target.categoryIds.toSet()
        return candidates
            .asSequence()
            .filter { it.id != target.id }
            .map { candidate ->
                val tagOverlap = candidate.tags.count { it.lowercase(Locale.US) in targetTags } * 3
                val catOverlap = candidate.categoryIds.count { it in targetCats } * 4
                val colorBonus = if (!target.dominantColor.isNullOrBlank() &&
                    target.dominantColor.equals(candidate.dominantColor, ignoreCase = true)
                ) 2 else 0
                val typeBonus = if (candidate.mediaType == target.mediaType) 1 else 0
                candidate to (tagOverlap + catOverlap + colorBonus + typeBonus)
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
            .toList()
    }

    fun filterAndSort(items: List<Wallpaper>, query: WallpaperQuery): List<Wallpaper> =
        filterAndSortInternal(items, query, matchText = true, allowUnknownColor = false)

    fun filterAndSortRemote(items: List<Wallpaper>, query: WallpaperQuery): List<Wallpaper> =
        filterAndSortInternal(items, query, matchText = false, allowUnknownColor = true)

    private fun filterAndSortInternal(
        items: List<Wallpaper>,
        query: WallpaperQuery,
        matchText: Boolean,
        allowUnknownColor: Boolean,
    ): List<Wallpaper> {
        val q = query.text.trim().lowercase(Locale.US)
        val filtered = items.filter { item ->
            val matchesText = !matchText || q.isEmpty() ||
                item.title.lowercase(Locale.US).contains(q) ||
                item.description.lowercase(Locale.US).contains(q) ||
                item.creator.lowercase(Locale.US).contains(q) ||
                item.providerId.lowercase(Locale.US).contains(q) ||
                item.tags.any { it.lowercase(Locale.US).contains(q) }
            val matchesType = query.mediaType == null || item.mediaType == query.mediaType
            val matchesOrientation = query.orientation == null || item.orientation == query.orientation
            val matchesWidth = query.minWidth <= 0 || item.width == 0 || item.width >= query.minWidth
            val matchesHeight = query.minHeight <= 0 || item.height == 0 || item.height >= query.minHeight
            val matchesLicense = query.licenseAllowList.isEmpty() || item.license.licenseId in query.licenseAllowList
            val matchesProvider = query.providerFilter.isNullOrBlank() || item.providerId == query.providerFilter
            val matchesColor = if (allowUnknownColor) {
                DominantColorHelper.matchesFilterOrUnknown(item.dominantColor, query.dominantColor)
            } else {
                DominantColorHelper.matchesFilter(item.dominantColor, query.dominantColor)
            }
            matchesText && matchesType && matchesOrientation && matchesWidth &&
                matchesHeight && matchesLicense && matchesProvider && matchesColor
        }
        return when (query.sort) {
            SortOption.NEWEST -> filtered.sortedByDescending { it.retrievedAt }
            SortOption.PROVIDER_POPULAR -> filtered.sortedWith(
                compareByDescending<Wallpaper> { it.isProviderPopular }.thenByDescending { it.retrievedAt }
            )
            SortOption.RELEVANCE -> filtered
        }
    }
}

object RotationLogic {

    private const val AMOLED_MAX_LUMINANCE = 0.18

    private val amoledKeywords = listOf(
        "amoled",
        "oled",
        "true black",
        "pitch black",
        "obsidian",
        "midnight",
        "night sky",
        "deep space",
        "nebula",
        "galaxy",
        "dark minimal",
        "black background",
        "dark mode",
        "dark shadow",
        "dark ",
    )

    fun isAmoledCandidate(wallpaper: Wallpaper): Boolean {
        if (wallpaper.mediaType != MediaType.IMAGE) return false
        if (wallpaper.categoryIds.any { it.equals("dark_amoled", ignoreCase = true) || it.equals("space", ignoreCase = true) }) {
            return true
        }
        val luminance = wallpaper.dominantColor?.let(::parseRelativeLuminance)
        if (luminance != null && luminance <= AMOLED_MAX_LUMINANCE) {
            return true
        }
        val searchable = buildString {
            append(wallpaper.title).append(' ')
            append(wallpaper.description).append(' ')
            wallpaper.tags.forEach { append(it).append(' ') }
        }.lowercase(Locale.US)
        return amoledKeywords.any { searchable.contains(it) } ||
            wallpaper.tags.any { it.equals("dark", ignoreCase = true) || it.equals("black", ignoreCase = true) || it.equals("night", ignoreCase = true) }
    }

    /**
     * Parses #RGB, #RRGGBB, or #AARRGGBB hex colors into WCAG relative luminance [0.0, 1.0].
     */
    fun parseRelativeLuminance(hexColor: String): Double? {
        val cleaned = hexColor.trim().removePrefix("#")
        val (rHex, gHex, bHex) = when (cleaned.length) {
            3 -> Triple(
                "${cleaned[0]}${cleaned[0]}",
                "${cleaned[1]}${cleaned[1]}",
                "${cleaned[2]}${cleaned[2]}",
            )
            6 -> Triple(cleaned.substring(0, 2), cleaned.substring(2, 4), cleaned.substring(4, 6))
            8 -> Triple(cleaned.substring(2, 4), cleaned.substring(4, 6), cleaned.substring(6, 8))
            else -> return null
        }
        val r = rHex.toIntOrNull(16) ?: return null
        val g = gHex.toIntOrNull(16) ?: return null
        val b = bHex.toIntOrNull(16) ?: return null

        fun channel(c: Int): Double {
            val srgb = c / 255.0
            return if (srgb <= 0.03928) srgb / 12.92 else Math.pow((srgb + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    /**
     * Builds the ordered, deduplicated eligible item ID list from locally available image candidates.
     * Preserves explicit playlist ordering and exclusions; falls back to all eligible local images
     * when the playlist has no matching entries (for example, right after enabling AMOLED auto-rotation).
     */
    fun buildEffectivePool(
        playlist: RotationPlaylist?,
        availableImages: List<Wallpaper>,
        amoledOnly: Boolean,
    ): List<String> {
        val excluded = playlist?.excludedIds ?: emptySet()
        val eligibleById = availableImages
            .asSequence()
            .filter { it.mediaType == MediaType.IMAGE && it.id !in excluded }
            .filter { !amoledOnly || isAmoledCandidate(it) }
            .associateBy { it.id }

        if (eligibleById.isEmpty()) return emptyList()

        val orderedFromPlaylist = playlist?.itemIds
            ?.filter { it in eligibleById }
            ?.distinct()
            .orEmpty()

        return if (orderedFromPlaylist.isNotEmpty()) {
            orderedFromPlaylist
        } else {
            eligibleById.keys.toList()
        }
    }

    fun pickNextItemId(
        playlist: RotationPlaylist,
        schedule: RotationSchedule,
        random: Random = Random.Default,
    ): String? {
        val eligible = playlist.itemIds.filter { it !in playlist.excludedIds }.distinct()
        if (eligible.isEmpty()) return null
        if (eligible.size == 1) return eligible.first()

        val recentWindow = schedule.avoidRecentCount.coerceIn(0, eligible.size - 1)
        val recentSet = schedule.recentAppliedIds.takeLast(recentWindow).toSet()
        val nonRecent = eligible.filter { it !in recentSet }
        val pool = nonRecent.ifEmpty { eligible.filter { it != schedule.lastAppliedId }.ifEmpty { eligible } }

        return if (playlist.isShuffle) {
            pool[random.nextInt(pool.size)]
        } else {
            val lastIdx = eligible.indexOf(schedule.lastAppliedId)
            if (lastIdx == -1) eligible.first()
            else eligible[(lastIdx + 1) % eligible.size]
        }
    }

    data class WallpaperPair(val homeId: String, val lockId: String)

    /**
     * Picks distinct Home and Lock screen wallpaper IDs from the eligible playlist items.
     * Guarantees that neither image from the immediately previous interval reappears when
     * at least 4 eligible images exist, rotates through the unseen image on 3-image pools,
     * and swaps Home/Lock on 2-image pools so neither screen keeps the same image.
     */
    fun pickNextPair(
        playlist: RotationPlaylist,
        schedule: RotationSchedule,
        random: Random = Random.Default,
    ): WallpaperPair? {
        val eligible = playlist.itemIds.filter { it !in playlist.excludedIds }.distinct()
        if (eligible.isEmpty()) return null
        if (eligible.size == 1) return WallpaperPair(eligible[0], eligible[0])

        val prevHome = schedule.lastHomeAppliedId
        val prevLock = schedule.lastLockAppliedId
        val prevPair = setOfNotNull(prevHome, prevLock).ifEmpty { setOfNotNull(schedule.lastAppliedId) }

        if (eligible.size == 2) {
            val a = eligible[0]
            val b = eligible[1]
            return if (prevHome == a && prevLock == b) {
                WallpaperPair(b, a)
            } else {
                WallpaperPair(a, b)
            }
        }

        val recentWindow = schedule.avoidRecentCount.coerceAtLeast(2).coerceAtMost(eligible.size)
        val recentSet = schedule.recentAppliedIds.takeLast(recentWindow).toSet()

        fun orderedFromLast(candidates: List<String>): List<String> {
            val anchorId = prevLock ?: prevHome ?: schedule.lastAppliedId
            val anchorIdx = eligible.indexOf(anchorId)
            if (anchorIdx == -1) return candidates
            val candidateSet = candidates.toSet()
            return buildList {
                for (offset in 1..eligible.size) {
                    val item = eligible[(anchorIdx + offset) % eligible.size]
                    if (item in candidateSet) add(item)
                }
            }
        }

        val freshPool = eligible.filter { it !in recentSet && it !in prevPair }
        val nonPrevPool = eligible.filter { it !in prevPair }

        if (freshPool.size >= 2) {
            return if (playlist.isShuffle) {
                val home = freshPool[random.nextInt(freshPool.size)]
                val lockCandidates = freshPool.filter { it != home }
                WallpaperPair(home, lockCandidates[random.nextInt(lockCandidates.size)])
            } else {
                val ordered = orderedFromLast(freshPool)
                WallpaperPair(ordered[0], ordered[1])
            }
        }

        // For 4+ item pools when avoidRecentCount exceeds remaining unseen items, strictly exclude prevPair first.
        if (nonPrevPool.size >= 2) {
            val homeCandidates = freshPool.ifEmpty { nonPrevPool }
            val home = if (playlist.isShuffle) {
                homeCandidates[random.nextInt(homeCandidates.size)]
            } else {
                orderedFromLast(homeCandidates).first()
            }
            val lockFresh = freshPool.filter { it != home }
            val lockPool = lockFresh.ifEmpty { nonPrevPool.filter { it != home } }
            val lock = if (playlist.isShuffle) {
                lockPool[random.nextInt(lockPool.size)]
            } else {
                orderedFromLast(lockPool).first()
            }
            return WallpaperPair(home, lock)
        }

        // 3-item pool: always put the unseen item on Home and pick a different image not previously on Lock.
        val unseen = nonPrevPool.ifEmpty { eligible.filter { it != prevHome } }
        val home = if (playlist.isShuffle) {
            unseen[random.nextInt(unseen.size)]
        } else {
            orderedFromLast(unseen).first()
        }
        val lockCandidates = eligible.filter { it != home && it != prevLock }
            .ifEmpty { eligible.filter { it != home } }
        val lock = if (playlist.isShuffle) {
            lockCandidates[random.nextInt(lockCandidates.size)]
        } else {
            orderedFromLast(lockCandidates).first()
        }
        return WallpaperPair(home, lock)
    }

    fun isWithinScheduleWindow(hourOfDay: Int, startHour: Int, endHour: Int): Boolean {
        val hour = hourOfDay.coerceIn(0, 23)
        if (startHour <= 0 && endHour >= 24) return true
        if (startHour == endHour) return true
        return if (startHour < endHour) {
            hour in startHour until endHour
        } else {
            // Overnight window, e.g., 22 -> 6
            hour >= startHour || hour < endHour
        }
    }

    fun calculateNextRunAt(
        nowMs: Long,
        interval: RotationInterval,
        windowStartHour: Int = 0,
        windowEndHour: Int = 24,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val baseNext = nowMs + interval.minutes * 60_000L
        if (windowStartHour <= 0 && windowEndHour >= 24) return baseNext
        if (windowStartHour == windowEndHour) return baseNext
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = baseNext }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        fun setStartOfHour(addDay: Boolean) {
            if (addDay) cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, windowStartHour)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }
        return if (windowStartHour < windowEndHour) {
            when {
                hour < windowStartHour -> {
                    setStartOfHour(addDay = false)
                    cal.timeInMillis
                }
                hour >= windowEndHour -> {
                    setStartOfHour(addDay = true)
                    cal.timeInMillis
                }
                else -> baseNext
            }
        } else {
            // Overnight active window: if baseNext lands in daytime gap [endHour, startHour), advance to startHour today.
            if (hour in windowEndHour until windowStartHour) {
                setStartOfHour(addDay = false)
                cal.timeInMillis
            } else {
                baseNext
            }
        }
    }

    fun resolveScheduleForSave(
        previous: RotationSchedule?,
        incoming: RotationSchedule,
        nowMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): RotationSchedule {
        if (!incoming.enabled) {
            return incoming.copy(
                paused = false,
                configuredAt = previous?.configuredAt ?: incoming.configuredAt,
                nextApproximateRunAt = null,
            )
        }
        if (incoming.paused) {
            return incoming.copy(
                configuredAt = previous?.configuredAt ?: incoming.configuredAt,
                nextApproximateRunAt = null,
            )
        }

        val wasActive = previous != null && previous.enabled && !previous.paused
        val intervalChanged = previous == null || previous.interval != incoming.interval
        val windowChanged = previous == null ||
            previous.scheduleWindowStartHour != incoming.scheduleWindowStartHour ||
            previous.scheduleWindowEndHour != incoming.scheduleWindowEndHour

        if (!wasActive || intervalChanged || previous.configuredAt == null || previous.nextApproximateRunAt == null) {
            val nextRun = calculateNextRunAt(
                nowMs = nowMs,
                interval = incoming.interval,
                windowStartHour = incoming.scheduleWindowStartHour,
                windowEndHour = incoming.scheduleWindowEndHour,
                timeZone = timeZone,
            )
            return incoming.copy(
                configuredAt = nowMs,
                nextApproximateRunAt = nextRun,
            )
        }

        if (windowChanged) {
            val existingNext = previous.nextApproximateRunAt
            val nextCal = Calendar.getInstance(timeZone).apply { timeInMillis = existingNext }
            val nextHour = nextCal.get(Calendar.HOUR_OF_DAY)
            val adjustedNext = if (
                isWithinScheduleWindow(
                    hourOfDay = nextHour,
                    startHour = incoming.scheduleWindowStartHour,
                    endHour = incoming.scheduleWindowEndHour,
                )
            ) {
                existingNext
            } else {
                calculateNextRunAt(
                    nowMs = (existingNext - incoming.interval.minutes * 60_000L).coerceAtLeast(nowMs - incoming.interval.minutes * 60_000L),
                    interval = incoming.interval,
                    windowStartHour = incoming.scheduleWindowStartHour,
                    windowEndHour = incoming.scheduleWindowEndHour,
                    timeZone = timeZone,
                )
            }
            return incoming.copy(
                configuredAt = previous.configuredAt,
                nextApproximateRunAt = adjustedNext,
            )
        }

        // Unrelated schedule settings edited (playlist, shuffle, exclusions, wifiOnly, batterySaving, chargingOnly, avoidRecentCount):
        // preserve the active countdown and original timer anchor.
        return incoming.copy(
            configuredAt = previous.configuredAt,
            nextApproximateRunAt = previous.nextApproximateRunAt,
        )
    }

    fun formatElapsedDuration(lastSetAtMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
        if (lastSetAtMs == null || lastSetAtMs <= 0L) return "Never set"
        val diff = (nowMs - lastSetAtMs).coerceAtLeast(0L)
        val totalMinutes = diff / 60_000L
        return when {
            totalMinutes < 1L -> "Just now"
            totalMinutes < 60L -> "${totalMinutes}m ago"
            totalMinutes < 1440L -> {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                if (mins == 0L) "${hours}h ago" else "${hours}h ${mins}m ago"
            }
            else -> {
                val days = totalMinutes / 1440L
                val hours = (totalMinutes % 1440L) / 60L
                if (hours == 0L) "${days}d ago" else "${days}d ${hours}h ago"
            }
        }
    }

    fun formatRemainingDuration(nextRunAtMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
        if (nextRunAtMs == null || nextRunAtMs <= 0L) return "Not scheduled"
        val diff = nextRunAtMs - nowMs
        if (diff <= 0L) return "Due soon"
        val totalMinutes = diff / 60_000L
        return when {
            totalMinutes < 1L -> "In <1m"
            totalMinutes < 60L -> "In ${totalMinutes}m"
            totalMinutes < 1440L -> {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                if (mins == 0L) "In ${hours}h" else "In ${hours}h ${mins}m"
            }
            else -> {
                val days = totalMinutes / 1440L
                val hours = (totalMinutes % 1440L) / 60L
                if (hours == 0L) "In ${days}d" else "In ${days}d ${hours}h"
            }
        }
    }

    fun isInQuietHours(hourOfDay: Int, startHour: Int, endHour: Int): Boolean {
        return if (startHour == endHour) {
            false
        } else if (startHour < endHour) {
            hourOfDay in startHour until endHour
        } else {
            hourOfDay >= startHour || hourOfDay < endHour
        }
    }
}
