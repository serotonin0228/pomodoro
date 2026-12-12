package com.pomodorotimer.app.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class FocusRegressionTest {
    private val day = LocalDate.of(2026, 12, 12)
    private val now = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val span = Segment(now - 20 * 60_000, now)
    private val state = initialState("test", now)
    private fun AppState.running(start: Long) = copy(timer = timer.copy(startedAt = start, status = TimerStatus.RUNNING))

    @Test fun homeAndDayUseTheSameRounding() {
        val saved = state.logFocus(span, null, now)
        val totals = dailyTotals(saved.records)
        for (minutes in listOf(10, 20, 120)) {
            val settings = Settings(dailyGoal = minutes)
            val progress = focusProgress(saved.records, settings, day)
            assertEquals(rangeGoal(settings, listOf(day), totals, saved.records, now), progress.percent)
        }
        assertEquals(17, focusProgress(saved.records, state.settings, day).percent)
        assertEquals(99, goalPercent(0.9999))
    }

    @Test fun pausesKeepMillisecondsAcrossTransitionsAndHistory() {
        val paused = pauseState(state.running(now), now + 900)
        val running = paused.running(now + 5000)
        val end = now + 5900
        assertEquals(1L, elapsed(running.timer, end))
        val saved = finishState(running, end)
        assertEquals(1L, saved.records.single().seconds)
        assertEquals(1L, dailyTotals(saved.records)[day.toString()])
        assertEquals(1L, hourlyTotals(saved.records, listOf(day))[12])
        assertEquals(1L, mergeRecords(saved.records, saved.records).single().seconds)
        assertEquals(0L, saved.timer.elapsedRemainderMs)
    }

    @Test fun resumedCountdownStopsAtTheExactDeadline() {
        val paused = pauseState(state.running(now), now + 1900)
        val running = paused.running(now + 4000)
        val deadline = now + 4000 + 1500000 - 1900
        assertEquals(deadline, countdownDeadline(running.timer, 0))
        assertEquals(1L, remaining(running.timer, deadline - 1))
        assertEquals(0L, remaining(running.timer, deadline))
        val saved = completeCountdown(running, "test", deadline + 500)
        assertEquals(deadline, saved.records.single().end)
        assertEquals(1500L, saved.records.single().seconds)
    }

    @Test fun identicalManualEntriesMergeAndCanBeRecreatedAfterDeletion() {
        val a = state.logFocus(span, " 阅读 ", now)
        val b = initialState("other", now).logFocus(span, "阅读", now + 10_000)
        val merged = mergeWorkspace(a, b)
        assertEquals(1, merged.records.size)
        val deleted = merged.copy(records = listOf(merged.records.single().copy(deleted = true)))
        val restored = deleted.logFocus(span, "阅读", now + 20_000)
        assertEquals(1, mergeWorkspace(restored, b).records.count { !it.deleted })
        assertEquals(2, mergeWorkspace(a, state.logFocus(span, "运动", now)).records.size)
    }

    @Test fun acceptsShortTimesAndRejectsOverflowDates() {
        assertEquals(manualInterval(day.toString(), "09:30", "10:30"),
            manualInterval(day.toString(), "930", "1030"))
        assertEquals(manualInterval(day.toString(), "9:30", "10：30"),
            manualInterval(day.toString(), "0930", "1030"))
        assertNull(manualInterval("+999999999-01-01", "10:00", "11:00"))
        assertNull(manualInterval(day.toString(), "960", "1030"))
    }
}
