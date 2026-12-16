package com.pomodorotimer.app.widget

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WidgetLayoutTest {
    @Test fun narrowAndTallTimers() {
        assertEquals(Panel.BAR, Space(110, 40).panel(Kind.TIMER))
        assertEquals(Panel.CLOCK, Space(135, 135).panel(Kind.TIMER))
        assertEquals(Panel.BAR, Space(360, 60).panel(Kind.TIMER))
    }

    @Test fun chartsRequireEnoughSpace() {
        assertEquals(Panel.SUMMARY, Space(300, 60).panel(Kind.STATS))
        assertEquals(Panel.SUMMARY, Space(130, 120).panel(Kind.STATS))
        assertEquals(Panel.WEEK, Space(250, 110).panel(Kind.STATS))
        assertEquals(Panel.FORTNIGHT, Space(220, 110).panel(Kind.CALENDAR))
        assertEquals(Panel.MONTH, Space(250, 180).panel(Kind.CALENDAR))
    }

    @Test fun monthAndFortnightHandleLeapYearsAndMondayAlignment() {
        for (year in 2024..2032) for (month in 1..12) {
            val first = LocalDate.of(year, month, 1)
            val grid = calendarDates(first, false)
            assertEquals(0, grid.size % 7)
            assertEquals(first.dayOfWeek.ordinal, grid.indexOf(first))
            assertEquals(first.lengthOfMonth(), grid.filterNotNull().size)
            val short = calendarDates(first, true)
            assertEquals(14, short.size)
            assertEquals(7 + first.dayOfWeek.ordinal, short.indexOf(first))
            assertEquals(1, short.first()!!.dayOfWeek.value)
        }
    }

    @Test fun transparencyOnlyControlsTheBackdrop() {
        assertEquals(255, Style(transparency = 0).alpha)
        assertEquals(128, Style(transparency = 50).alpha)
        assertEquals(0, Style(transparency = 100).alpha)
    }
}
