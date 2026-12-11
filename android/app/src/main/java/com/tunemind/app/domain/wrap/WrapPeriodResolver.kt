package com.tunemind.app.domain.wrap

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Resolves exact, non-overlapping calendar Wrap periods in the user's local timezone.
 *
 * - Sunday Wrap: exact 7 local calendar days [Sunday 00:00:00 .. Saturday 23:59:59.999]
 *   immediately preceding the current Sunday release (handles DST & timezone changes safely).
 * - Monthly Wrap: exact completed local calendar month (handles 28/29/30/31 days & leap years).
 * - Yearly Wrap: exact completed local calendar year (handles 365/366 days).
 * - First-day Mini Wrap: covers from the user's first observed play up to [nowMs].
 */
object WrapPeriodResolver {

    private val shortMonthDay = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    private val monthDayYear = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
    private val fullMonthYear = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

    fun resolveLatestCompletedSundayWrap(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WrapPeriod {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        // Most recent Sunday on or before today is the release Sunday; the completed 7-day
        // listening week is the 7 days immediately preceding that Sunday: [releaseSunday - 7 .. releaseSunday - 1].
        val releaseSunday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        val weekStartDate = releaseSunday.minusDays(7)
        return buildSundayWrapForStartDate(weekStartDate, zoneId)
    }

    fun buildSundayWrapForStartDate(weekStartDate: LocalDate, zoneId: ZoneId): WrapPeriod {
        val alignedStart = weekStartDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        val endDateInclusive = alignedStart.plusDays(6)
        val startMs = alignedStart.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = alignedStart.plusDays(7).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L

        val prevStart = alignedStart.minusDays(7)
        val prevStartMs = prevStart.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val prevEndMs = startMs - 1L

        val dateRange = if (alignedStart.year == endDateInclusive.year) {
            "${alignedStart.format(shortMonthDay)} – ${endDateInclusive.format(monthDayYear)}"
        } else {
            "${alignedStart.format(monthDayYear)} – ${endDateInclusive.format(monthDayYear)}"
        }
        return WrapPeriod(
            type = WrapPeriodType.SUNDAY,
            periodKey = "sunday:${alignedStart}",
            label = "Sunday Wrap",
            dateRangeLabel = dateRange,
            startMs = startMs,
            endMs = endMs,
            timezoneId = zoneId.id,
            previousPeriodKey = "sunday:${prevStart}",
            previousStartMs = prevStartMs,
            previousEndMs = prevEndMs,
        )
    }

    fun resolveLatestCompletedMonthlyWrap(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WrapPeriod {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val completedMonth = YearMonth.from(today).minusMonths(1)
        return buildMonthlyWrap(completedMonth, zoneId)
    }

    fun buildMonthlyWrap(yearMonth: YearMonth, zoneId: ZoneId): WrapPeriod {
        val startDate = yearMonth.atDay(1)
        val nextMonthStart = yearMonth.plusMonths(1).atDay(1)
        val startMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = nextMonthStart.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L

        val prevMonth = yearMonth.minusMonths(1)
        val prevStartMs = prevMonth.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val prevEndMs = startMs - 1L

        val monthTitle = yearMonth.format(fullMonthYear)
        return WrapPeriod(
            type = WrapPeriodType.MONTHLY,
            periodKey = "monthly:${yearMonth}",
            label = "$monthTitle Wrap",
            dateRangeLabel = "${startDate.format(shortMonthDay)} – ${yearMonth.atEndOfMonth().format(monthDayYear)}",
            startMs = startMs,
            endMs = endMs,
            timezoneId = zoneId.id,
            previousPeriodKey = "monthly:${prevMonth}",
            previousStartMs = prevStartMs,
            previousEndMs = prevEndMs,
        )
    }

    fun resolveLatestCompletedYearlyWrap(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WrapPeriod {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val completedYear = Year.of(today.year - 1)
        return buildYearlyWrap(completedYear, zoneId)
    }

    fun buildYearlyWrap(year: Year, zoneId: ZoneId): WrapPeriod {
        val startDate = year.atDay(1)
        val nextYearStart = year.plusYears(1).atDay(1)
        val startMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = nextYearStart.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L

        val prevYear = year.minusYears(1)
        val prevStartMs = prevYear.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val prevEndMs = startMs - 1L

        return WrapPeriod(
            type = WrapPeriodType.YEARLY,
            periodKey = "yearly:${year.value}",
            label = "${year.value} Yearly Wrap",
            dateRangeLabel = "Jan 1 – Dec 31, ${year.value}",
            startMs = startMs,
            endMs = endMs,
            timezoneId = zoneId.id,
            previousPeriodKey = "yearly:${prevYear.value}",
            previousStartMs = prevStartMs,
            previousEndMs = prevEndMs,
        )
    }

    fun resolveCurrentWeekPreview(
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WrapPeriod {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val weekStart = today.minusDays(6)
        val startMs = weekStart.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val prevStartMs = weekStart.minusDays(7).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return WrapPeriod(
            type = WrapPeriodType.SUNDAY,
            periodKey = "sunday:live:${weekStart}",
            label = "This Week So Far",
            dateRangeLabel = "${weekStart.format(shortMonthDay)} – ${today.format(monthDayYear)}",
            startMs = startMs,
            endMs = nowMs,
            timezoneId = zoneId.id,
            previousPeriodKey = "sunday:prev:${weekStart.minusDays(7)}",
            previousStartMs = prevStartMs,
            previousEndMs = startMs - 1L,
        )
    }

    fun resolveFirstDayMiniWrap(
        firstPlayMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WrapPeriod {
        val startDate = Instant.ofEpochMilli(firstPlayMs).atZone(zoneId).toLocalDate()
        val endDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val rangeLabel = if (startDate == endDate) {
            "First Session · ${endDate.format(monthDayYear)}"
        } else {
            "${startDate.format(shortMonthDay)} – ${endDate.format(monthDayYear)}"
        }
        return WrapPeriod(
            type = WrapPeriodType.MINI,
            periodKey = "mini:${startDate}",
            label = "First-Day Mini Wrap",
            dateRangeLabel = rangeLabel,
            startMs = firstPlayMs,
            endMs = nowMs,
            timezoneId = zoneId.id,
        )
    }

    data class NextDropCountdown(
        val nextReleaseAtMs: Long,
        val releaseDateLabel: String,
        val countdownLabel: String,
        val periodBeingTrackedLabel: String,
    )

    /**
     * Computes the exact next real-calendar release timestamp (local 12:00 AM) so every TuneMind
     * listener unlocks Sunday Wrap on the exact same Sunday, Monthly Wrap at the real end of the
     * month (1st at 12:00 AM), and Yearly Wrap at the real end of the year (Jan 1 at 12:00 AM).
     */
    fun resolveNextDropCountdown(
        type: WrapPeriodType,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): NextDropCountdown {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val (releaseDate, trackingLabel) = when (type) {
            WrapPeriodType.SUNDAY -> {
                val nextSunday = today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
                val currentWeekStart = nextSunday.minusDays(7)
                val currentWeekEnd = nextSunday.minusDays(1)
                nextSunday to "${currentWeekStart.format(shortMonthDay)} – ${currentWeekEnd.format(monthDayYear)}"
            }
            WrapPeriodType.MONTHLY -> {
                val currentYm = YearMonth.from(today)
                currentYm.plusMonths(1).atDay(1) to currentYm.format(fullMonthYear)
            }
            WrapPeriodType.YEARLY -> {
                LocalDate.of(today.year + 1, 1, 1) to "${today.year} Yearly Wrap"
            }
            WrapPeriodType.MINI -> {
                today to "First-Day Mini Wrap"
            }
        }
        val releaseAtMs = releaseDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val diffMs = (releaseAtMs - nowMs).coerceAtLeast(0L)
        val totalMinutes = diffMs / 60_000L
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val mins = totalMinutes % 60L
        val countdown = when {
            days >= 2 -> "${days}d ${hours}h to go"
            days == 1L -> "1d ${hours}h to go"
            hours >= 1 -> "${hours}h ${mins}m to go"
            else -> "${mins.coerceAtLeast(1)}m to go"
        }
        val releaseLabel = "${releaseDate.format(monthDayYear)} at 12:00 AM"
        return NextDropCountdown(
            nextReleaseAtMs = releaseAtMs,
            releaseDateLabel = releaseLabel,
            countdownLabel = countdown,
            periodBeingTrackedLabel = trackingLabel,
        )
    }

    fun listRecentPeriods(
        type: WrapPeriodType,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        count: Int = 8,
    ): List<WrapPeriod> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return when (type) {
            WrapPeriodType.SUNDAY -> {
                val latestStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)).minusDays(7)
                (0 until count).map { i -> buildSundayWrapForStartDate(latestStart.minusWeeks(i.toLong()), zoneId) }
            }
            WrapPeriodType.MONTHLY -> {
                val latestMonth = YearMonth.from(today).minusMonths(1)
                (0 until count).map { i -> buildMonthlyWrap(latestMonth.minusMonths(i.toLong()), zoneId) }
            }
            WrapPeriodType.YEARLY -> {
                val latestYear = Year.of(today.year - 1)
                (0 until count.coerceAtMost(5)).map { i -> buildYearlyWrap(latestYear.minusYears(i.toLong()), zoneId) }
            }
            WrapPeriodType.MINI -> listOf(resolveFirstDayMiniWrap(nowMs - 86_400_000L, nowMs, zoneId))
        }
    }
}
