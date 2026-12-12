package com.pomodorotimer.app.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

data class FocusProgress(val todaySeconds: Long, val fraction: Float?, val weekly: Boolean, val percent: Int?)

fun focusProgress(records: List<FocusRecord>, settings: Settings, today: LocalDate): FocusProgress {
    val weekly = settings.goalType == GoalType.WEEKLY_MINUTES
    val days = if (weekly) statisticsDays(today, StatisticsPeriod.WEEK, 0).take(today.dayOfWeek.value) else listOf(today)
    val totals = dailyTotals(recordsInDays(records, days))
    val seconds = totals[today.toString()] ?: 0L
    val ratio = goalRatio(settings, days, totals, records, today.toString())
    return FocusProgress(seconds, ratio?.coerceIn(0.0, 1.0)?.toFloat(), weekly, ratio?.let(::goalPercent))
}

val FocusRecord.isManual get() = id.startsWith("manual-")

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT)

private fun parseTime(value: String): LocalTime {
    val text = value.trim().replace('：', ':')
    val normalized = when {
        text.length == 4 && text[1] == ':' -> "0$text"
        text.length in 3..4 && text.all { it in '0'..'9' } ->
            text.dropLast(2).padStart(2, '0') + ":" + text.takeLast(2)
        else -> text
    }
    return LocalTime.parse(normalized, timeFormat)
}

// A finish time before the start belongs to the following day. Reject skipped or ambiguous local times.
fun manualInterval(date: String, from: String, until: String, zone: ZoneId = ZoneId.systemDefault()): Segment? {
    return try {
        val day = LocalDate.parse(date.trim())
        if (day.year !in 1970..9999) return null
        val start = day.atTime(parseTime(from))
        val end = day.atTime(parseTime(until)).let { if (it < start) it.plusDays(1) else it }
        if (start == end || listOf(start, end).any { zone.rules.getValidOffsets(it).size != 1 }) return null
        Segment(start.atZone(zone).toInstant().toEpochMilli(), end.atZone(zone).toInstant().toEpochMilli())
    } catch (_: java.time.DateTimeException) {
        null
    }
}

enum class LogError { INVALID, FUTURE, OVERLAP }

fun AppState.validateInterval(span: Segment, now: Long): LogError? {
    if (span.start < 0 || span.end <= span.start || span.end - span.start !in 60_000L..86_400_000L) return LogError.INVALID
    if (span.end > now) return LogError.FUTURE
    fun overlaps(segment: Segment) = segment.start < span.end && segment.end > span.start && segment.end > segment.start
    if (records.any { !it.deleted && it.segments.any(::overlaps) } ||
        (timer.phase == Phase.FOCUS && closeSegments(this, now).any(::overlaps)) ||
        modeDrafts.values.any { it.timer?.phase == Phase.FOCUS && it.segments.any(::overlaps) }
    ) return LogError.OVERLAP
    return null
}

// Preserve the two-mode sync schema. The stable ID distinguishes manual entries on every device.
fun AppState.logFocus(span: Segment, task: String?, now: Long): AppState {
    require(validateInterval(span, now) == null)
    // Identical offline entries should merge. A re-entry after deletion needs a fresh ID.
    val normalized = task?.let { requireNotNull(normalizeFocusTask(it)) }
    val generation = records.count { it.deleted && it.isManual && it.start == span.start && it.end == span.end }
    val identity = "${span.start}:${span.end}:$generation:${normalized.orEmpty()}"
    val record = FocusRecord(
        id = "manual-" + java.util.UUID.nameUUIDFromBytes(identity.toByteArray()), mode = Mode.STOPWATCH, start = span.start, end = span.end,
        seconds = (span.end - span.start) / 1000, segments = listOf(span),
        focusTag = normalized, focusTaskUpdatedAt = now,
    )
    return copy(records = records + record, updatedAt = now)
}
