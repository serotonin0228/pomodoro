package com.pomodorotimer.app.domain

import java.time.LocalDate
import java.time.ZoneId

/** Calendar-aligned ranges, independent of daylight-saving transitions. */
enum class StatisticsPeriod { DAY, WEEK, MONTH }

fun statisticsDays(today: LocalDate, period: StatisticsPeriod, offset: Int): List<LocalDate> {
    val start = when (period) {
        StatisticsPeriod.DAY -> today.plusDays(offset.toLong())
        StatisticsPeriod.WEEK -> today.minusDays((today.dayOfWeek.value - 1).toLong()).plusWeeks(offset.toLong())
        StatisticsPeriod.MONTH -> today.withDayOfMonth(1).plusMonths(offset.toLong())
    }
    val count = when (period) {
        StatisticsPeriod.DAY -> 1
        StatisticsPeriod.WEEK -> 7
        StatisticsPeriod.MONTH -> start.lengthOfMonth()
    }
    return (0 until count).map { start.plusDays(it.toLong()) }
}

fun customStatisticsDays(start: LocalDate, end: LocalDate, today: LocalDate): List<LocalDate> {
    val between = java.time.temporal.ChronoUnit.DAYS.between(start, end)
    require(end <= today && between in 0..365)
    return List(between.toInt() + 1) { start.plusDays(it.toLong()) }
}

fun recordsInDays(records: List<FocusRecord>, days: List<LocalDate>, zone: ZoneId = ZoneId.systemDefault()): List<FocusRecord> {
    if (days.isEmpty()) return emptyList()
    val start = days.first().atStartOfDay(zone).toInstant().toEpochMilli()
    val end = days.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return records.filter { record -> !record.deleted && record.segments.any { it.end > start && it.start < end } }
}

fun focusSecondsInDays(record: FocusRecord, days: List<LocalDate>, zone: ZoneId = ZoneId.systemDefault()): Long {
    if (days.isEmpty()) return 0
    val start = days.first().atStartOfDay(zone).toInstant().toEpochMilli()
    val end = days.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return record.segments.sumOf { (minOf(end, it.end) - maxOf(start, it.start)).coerceAtLeast(0) } / 1000
}

data class FocusTagTotal(val tag: String?, val milliseconds: Long)

private data class TaggedSegment(val start: Long, val end: Long, val tag: String?)

/** Clip to the displayed dates and count overlapping time once, favoring the first span. */
fun focusTagTotals(
    records: List<FocusRecord>,
    days: List<LocalDate>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<FocusTagTotal> {
    if (days.isEmpty()) return emptyList()
    val start = days.first().atStartOfDay(zone).toInstant().toEpochMilli()
    val end = days.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val spans = records.asSequence().filterNot { it.deleted }.flatMap { record ->
        record.segments.asSequence().map { TaggedSegment(maxOf(start, it.start), minOf(end, it.end), record.focusTag) }
    }.filter { it.end > it.start }
        .sortedWith(compareBy({ it.start }, { it.tag == null }, { it.tag }, { it.end }))
    val totals = mutableMapOf<String?, Long>()
    var frontier = start
    for (span in spans) {
        if (span.end <= frontier) continue
        val contribution = span.end - maxOf(frontier, span.start)
        totals[span.tag] = (totals[span.tag] ?: 0L) + contribution
        frontier = span.end
    }
    return totals.map { (tag, milliseconds) -> FocusTagTotal(tag, milliseconds) }
        .sortedWith(compareByDescending<FocusTagTotal> { it.milliseconds }.thenBy { it.tag == null }.thenBy { it.tag })
}

/** Merge overlaps before dividing focus time into local clock hours. */
fun hourlyTotals(records: List<FocusRecord>, days: List<LocalDate>, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
    val totals = MutableList(24) { 0L }
    if (days.isEmpty()) return totals
    val start = days.first().atStartOfDay(zone).toInstant().toEpochMilli()
    val end = days.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val intervals = records.asSequence().filter { !it.deleted }.flatMap { it.segments.asSequence() }
        .map { Segment(maxOf(start, it.start), minOf(end, it.end)) }.filter { it.end > it.start }.sortedBy { it.start }.toList()
    val merged = mutableListOf<Segment>()
    intervals.forEach { segment ->
        val last = merged.lastOrNull()
        if (last != null && segment.start <= last.end) merged[merged.lastIndex] = last.copy(end = maxOf(last.end, segment.end))
        else merged.add(segment)
    }
    merged.forEach { segment ->
        var cursor = segment.start
        while (cursor < segment.end) {
            val zoned = java.time.Instant.ofEpochMilli(cursor).atZone(zone)
            // Advancing on the instant timeline handles repeated and skipped local hours.
            val next = zoned.truncatedTo(java.time.temporal.ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
            val until = minOf(segment.end, next)
            if (until <= cursor) break
            totals[zoned.hour] += until - cursor
            cursor = until
        }
    }
    return totals.map { it / 1000L }
}

/** Accent blend for a focus calendar cell, capped at twelve hours. */
internal fun focusCalendarIntensity(seconds: Long): Float {
    if (seconds <= 0) return 0f
    val fraction = (seconds / (12 * 3600f)).coerceAtMost(1f)
    return 0.11f + 0.44f * kotlin.math.sqrt(fraction)
}
