package com.pomodorotimer.app.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.pomodorotimer.app.MainActivity
import com.pomodorotimer.app.R
import com.pomodorotimer.app.domain.GoalType
import com.pomodorotimer.app.domain.focusCalendarIntensity
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun WidgetData.history(layout: Int): RemoteViews = RemoteViews(context.packageName, layout).apply {
    val open = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_STATS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
}

private fun WidgetData.weekday(day: DayOfWeek) = (if (en) "MTWTFSS" else "一二三四五六日")[day.ordinal].toString()

private fun Context.cell(label: String, color: Int): RemoteViews =
    RemoteViews(packageName, R.layout.widget_calendar_day).apply {
        setTextViewText(R.id.widget_calendar_label, label)
        setTextColor(R.id.widget_calendar_label, color)
    }

internal fun WidgetData.calendarView(space: Space, panel: Panel, style: Style, palette: Palette): RemoteViews {
    val view = history(R.layout.focus_calendar_widget)
    val short = panel == Panel.FORTNIGHT || style.content == 1
    val dates = calendarDates(today, short)
    val label = if (short) words("近两周", "Two weeks") else
        today.format(DateTimeFormatter.ofPattern(if (en) "MMMM yyyy" else "yyyy年M月", Locale.ENGLISH))
    val total = dates.filterNotNull().sumOf { totals[it.toString()] ?: 0L }
    view.setTextViewText(R.id.calendar_widget_month, label)
    view.setTextColor(R.id.calendar_widget_month, palette.text)
    view.setViewVisibility(R.id.widget_detail, if (style.detail && space.height >= 210) View.VISIBLE else View.GONE)
    view.setTextViewText(R.id.widget_detail, words("累计专注  ", "Total  ") + duration(total))
    view.setTextColor(R.id.widget_detail, palette.label)
    view.removeAllViews(R.id.calendar_widget_grid)
    fun row() = RemoteViews(context.packageName, R.layout.widget_calendar_row)
    val header = row()
    for (day in DayOfWeek.values()) {
        header.addView(R.id.widget_calendar_row, context.cell(weekday(day), palette.label))
    }
    view.addView(R.id.calendar_widget_grid, header)
    val shades = mutableMapOf<Pair<Int, Boolean>, Bitmap>()
    dates.chunked(7).forEach { week ->
        val row = row()
        week.forEach { date ->
            val cell = if (date == null) context.cell("", palette.label) else {
                val seconds = totals[date.toString()] ?: 0L
                val shade = if (seconds > 0) ColorUtils.blendARGB(palette.quiet, palette.accent,
                    focusCalendarIntensity(seconds)) else palette.quiet
                val foreground = if (ColorUtils.calculateLuminance(shade) > 0.179) Color.BLACK else Color.WHITE
                context.cell(date.dayOfMonth.toString(), foreground).apply {
                    val fill = shades.getOrPut(shade to (date == today)) {
                        calendarShade(shade, if (date == today) palette.accent else null)
                    }
                    setImageViewBitmap(R.id.widget_calendar_shade, fill)
                    setContentDescription(R.id.widget_calendar_label, "$date, ${duration(seconds)}")
                }
            }
            row.addView(R.id.widget_calendar_row, cell)
        }
        view.addView(R.id.calendar_widget_grid, row)
    }
    return view
}

internal fun WidgetData.statsView(space: Space, panel: Panel, style: Style, palette: Palette): RemoteViews {
    val chart = panel == Panel.WEEK
    val view = history(if (chart) R.layout.focus_stats_widget else R.layout.focus_today_widget)
    val metrics = listOf(
        words("今日专注", "Today") to duration(days[today.dayOfWeek.ordinal]),
        words("本周专注", "This week") to duration(days.sum()),
        words("今日次数", "Sessions") to words("${count}次", count.toString()),
    )
    val (label, number) = metrics[style.content]
    view.setTextViewText(R.id.widget_stats_today_label, label)
    view.setTextViewText(R.id.widget_stats_today, number)
    view.setTextColor(R.id.widget_stats_today_label, palette.label)
    view.setTextColor(R.id.widget_stats_today, palette.text)
    val target = progress
    val goal = if (state.settings.goalType == GoalType.WEEKLY_MINUTES) words("本周目标", "Weekly goal")
        else words("今日目标", "Daily goal")
    val secondary = metrics[if (style.content == 0) 1 else 0]
    val detail = if (target != null) "$goal  $target%" else "${secondary.first}  ${secondary.second}"
    view.setTextViewText(R.id.widget_detail, detail)
    view.setTextColor(R.id.widget_detail, palette.label)
    val showDetail = style.detail && if (chart) space.height >= 154 && target != null else space.height >= 94
    view.setViewVisibility(R.id.widget_detail, if (showDetail) View.VISIBLE else View.GONE)
    if (!chart) {
        view.setProgressBar(R.id.widget_progress, 100, (target ?: 0).coerceIn(0, 100), false)
        view.setViewVisibility(R.id.widget_progress, if (showDetail && target != null) View.VISIBLE else View.GONE)
        return view
    }
    view.setTextViewText(R.id.widget_stats_week_label, secondary.first)
    view.setTextViewText(R.id.widget_stats_week, secondary.second)
    view.setTextColor(R.id.widget_stats_week_label, palette.label)
    view.setTextColor(R.id.widget_stats_week, palette.text)
    view.setImageViewBitmap(R.id.widget_stats_chart, weekChart(days, palette, today.dayOfWeek.ordinal))
    view.setContentDescription(R.id.widget_stats_chart, week.zip(days).joinToString(", ") { (date, value) ->
        "$date ${duration(value)}"
    })
    view.removeAllViews(R.id.widget_stats_days)
    week.forEach { date ->
        view.addView(R.id.widget_stats_days, context.cell(weekday(date.dayOfWeek),
            if (date == today) palette.accent else palette.label))
    }
    return view
}

private fun calendarShade(color: Int, stroke: Int?): Bitmap {
    val bitmap = Bitmap.createBitmap(56, 56, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    val canvas = Canvas(bitmap)
    canvas.drawRoundRect(0f, 0f, 56f, 56f, 13f, 13f, paint)
    if (stroke != null) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = stroke
        canvas.drawRoundRect(2f, 2f, 54f, 54f, 11f, 11f, paint)
    }
    return bitmap
}

private fun weekChart(seconds: List<Long>, palette: Palette, today: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(420, 120, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val max = maxOf(seconds.max(), 60L)
    seconds.forEachIndexed { index, value ->
        val left = index * 60f + 15f
        val height = (120f * value / max).coerceAtLeast(6f)
        paint.color = when {
            value == 0L -> palette.quiet
            index == today -> palette.accent
            else -> ColorUtils.blendARGB(palette.quiet, palette.accent, 0.65f)
        }
        canvas.drawRoundRect(left, 120f - height, left + 30f, 120f, 9f, 9f, paint)
    }
    return bitmap
}
