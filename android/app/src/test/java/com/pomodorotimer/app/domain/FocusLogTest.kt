package com.pomodorotimer.app.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class FocusLogTest {
    private val day = LocalDate.parse("2026-12-10")
    private val span = manualInterval(day.toString(), "23:45", "00:15")!!
    private val now = span.end + 600_000
    private val initial = initialState("test", now)

    @Test fun overnightEntrySurvivesSyncWithoutAffectingTimer() {
        val saved = initial.logFocus(span, "  阅读 ", now)
        assertEquals(initial.timer, saved.timer)
        assertEquals(initial.round, saved.round)
        val merged = mergeRecords(saved.records, saved.records)
        assertTrue(merged.single().isManual)
        assertEquals("阅读", merged.single().focusTag)
        assertEquals(1800L, merged.single().seconds)
        assertEquals(900L, focusProgress(merged, saved.settings, day).todaySeconds)
        assertEquals(900L, focusProgress(merged, saved.settings, day.plusDays(1)).todaySeconds)
    }

    @Test fun goalTypesAndDeletion() {
        val records = initial.logFocus(span, null, now).records
        val settings = Settings(goalType = GoalType.WEEKLY_MINUTES, weeklyMinutes = 60)
        assertEquals(0.5f, focusProgress(records, settings, day.plusDays(1)).fraction)
        assertEquals(0.25f, focusProgress(records, settings, day).fraction)
        assertEquals(1f, focusProgress(records, Settings(dailyGoal = 10), day).fraction)
        assertEquals(0.5f, focusProgress(records, Settings(goalType = GoalType.DAILY_SESSIONS, dailySessions = 2), day).fraction)
        assertNull(focusProgress(records, Settings(goalType = GoalType.NONE), day).fraction)
        assertEquals(0L, focusProgress(listOf(records.single().copy(deleted = true)), settings, day).todaySeconds)
    }

    @Test fun overlapsIncludePendingSessionsButAllowAdjacentAndDeleted() {
        val saved = initial.logFocus(span, null, now)
        assertEquals(LogError.OVERLAP, saved.validateInterval(span, now))
        assertNull(saved.validateInterval(Segment(span.end, now), now))
        assertNull(saved.copy(records = listOf(saved.records.single().copy(deleted = true))).validateInterval(span, now))
        val running = initial.copy(timer = initial.timer.copy(status = TimerStatus.RUNNING, startedAt = span.start))
        assertEquals(LogError.OVERLAP, running.validateInterval(span, now))
        assertEquals(LogError.OVERLAP, pauseState(running, span.end).validateInterval(span, now))
        assertEquals(LogError.FUTURE, initial.validateInterval(span, span.end - 1))
    }

    @Test fun pausedGapsAreAvailableButModeDraftsStillReserveTheirSegments() {
        val first = Segment(span.start, span.start + 60_000)
        val last = Segment(span.end - 60_000, span.end)
        val draft = ModeDraft(initial.timer.copy(status = TimerStatus.PAUSED), listOf(first, last), now)
        val state = initial.copy(modeDrafts = mapOf(Mode.COUNTDOWN to draft))
        assertNull(state.validateInterval(Segment(first.end, last.start), now))
        assertEquals(LogError.OVERLAP, state.validateInterval(first, now))
    }

    @Test fun invalidOrAmbiguousTimes() {
        assertNull(manualInterval("2026-02-30", "09:00", "10:00"))
        assertNull(manualInterval(day.toString(), "24:00", "11:00"))
        assertNull(manualInterval(day.toString(), "11:00", "11:00"))
        val zone = ZoneId.of("America/New_York")
        assertNull(manualInterval("2026-03-08", "02:10", "03:10", zone))
        assertNull(manualInterval("2026-11-01", "01:10", "02:10", zone))
    }
}
