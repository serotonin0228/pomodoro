package com.pomodorotimer.app.widget

import java.time.LocalDate

internal enum class Kind(val width: Int, val height: Int) {
    TIMER(140, 56), TODAY(140, 140), STATS(300, 140), CALENDAR(300, 210)
}

internal enum class Panel { BAR, CLOCK, SUMMARY, WEEK, MONTH, FORTNIGHT }

internal data class Space(val width: Int, val height: Int) {
    fun panel(kind: Kind): Panel = when (kind) {
        Kind.TIMER -> if (height >= 112) Panel.CLOCK else Panel.BAR
        Kind.TODAY -> Panel.SUMMARY
        Kind.STATS -> if (height >= 105 && width >= 170) Panel.WEEK else Panel.SUMMARY
        Kind.CALENDAR -> if (height >= 165) Panel.MONTH else Panel.FORTNIGHT
    }

    val inset get() = when {
        height < 60 -> 7
        width < 160 || height < 120 -> 10
        height >= 190 && width >= 260 -> 16
        else -> 12
    }
}

internal fun calendarDates(today: LocalDate, short: Boolean): List<LocalDate?> {
    val first = today.withDayOfMonth(1)
    val start = if (short) today.minusDays(7L + today.dayOfWeek.ordinal) else
        first.minusDays(first.dayOfWeek.ordinal.toLong())
    val count = if (short) 14 else (first.dayOfWeek.ordinal + today.lengthOfMonth() + 6) / 7 * 7
    return List(count) { start.plusDays(it.toLong()).takeIf { day -> short || day.month == today.month } }
}

internal data class Style(
    val transparency: Int = 8,
    val tone: Int = 0,
    val content: Int = 0,
    val detail: Boolean = true,
) {
    val alpha get() = ((100 - transparency.coerceIn(0, 100)) * 255 + 50) / 100
}
