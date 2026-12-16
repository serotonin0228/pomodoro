package com.pomodorotimer.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import com.pomodorotimer.app.R
import com.pomodorotimer.app.data.WorkspaceStore
import com.pomodorotimer.app.domain.*
import java.time.Instant
import java.time.ZoneId

internal val providers = mapOf(
    Kind.TIMER to TimerWidget::class.java,
    Kind.TODAY to FocusTodayWidget::class.java,
    Kind.STATS to FocusStatsWidget::class.java,
    Kind.CALENDAR to FocusCalendarWidget::class.java,
)

private fun Context.prefs() = getSharedPreferences("widget_styles", Context.MODE_PRIVATE)
internal fun Context.style(id: Int): Style = prefs().run {
    Style(getInt("$id.alpha", 8).coerceIn(0, 100), getInt("$id.tone", 0).coerceIn(0, 2),
        getInt("$id.content", 0).coerceIn(0, 2), getBoolean("$id.detail", true))
}

internal fun Context.saveStyle(id: Int, style: Style) {
    prefs().edit().putInt("$id.alpha", style.transparency).putInt("$id.tone", style.tone)
        .putInt("$id.content", style.content).putBoolean("$id.detail", style.detail).apply()
}

abstract class FocusProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val kind = providers.entries.first { it.value == javaClass }.key
        val data = WidgetData(context)
        ids.forEach { updateOne(context, manager, it, kind, data) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        onUpdate(context, manager, intArrayOf(id))

    override fun onDeleted(context: Context, ids: IntArray) {
        val editor = context.prefs().edit()
        ids.forEach { id -> listOf("alpha", "tone", "content", "detail").forEach { editor.remove("$id.$it") } }
        editor.apply()
    }

    override fun onRestored(context: Context, old: IntArray, new: IntArray) {
        val styles = old.map { context.style(it) }
        onDeleted(context, old)
        new.zip(styles).forEach { (id, style) -> context.saveStyle(id, style) }
    }
}

class FocusCalendarWidget : FocusProvider()
class FocusStatsWidget : FocusProvider()
class FocusTodayWidget : FocusProvider()

internal class WidgetData(val context: Context) {
    private val store = WorkspaceStore(context)
    val account = store.activeAccount()
    val persisted = store.load(account)?.state
    val device = store.deviceId()
    val state = persisted ?: initialState(device)
    val en = if (persisted != null) state.settings.language == Language.EN else
        context.resources.configuration.locales[0].language != "zh"
    val now = Clock.now()
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    val totals by lazy { dailyTotals(state.records) }
    val week = statisticsDays(today, StatisticsPeriod.WEEK, 0)
    val days by lazy { week.map { totals[it.toString()] ?: 0L } }
    val progress by lazy {
        val range = if (state.settings.goalType == GoalType.WEEKLY_MINUTES) week else listOf(today)
        rangeGoal(state.settings, range, totals, state.records, now)
    }
    val count by lazy { state.records.count { !it.deleted && dayKey(it.start) == today.toString() } }

    fun words(zh: String, english: String) = if (en) english else zh
    fun duration(seconds: Long): String {
        val m = seconds / 60
        return when {
            seconds in 1..59 -> words("${seconds}秒", "${seconds}s")
            m < 60 -> words("${m}分钟", "${m}m")
            m % 60 == 0L -> words("${m/60}小时", "${m/60}h")
            else -> words("${m/60}小时${m%60}分", "${m/60}h ${m%60}m")
        }
    }

    fun render(kind: Kind, space: Space, style: Style): RemoteViews {
        val dark = style.tone == 2 || style.tone == 0 &&
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val palette = Palette(dark)
        val panel = space.panel(kind)
        val view = when (panel) {
            Panel.BAR, Panel.CLOCK -> timerView(space, panel, style, palette)
            Panel.MONTH, Panel.FORTNIGHT -> calendarView(space, panel, style, palette)
            Panel.SUMMARY, Panel.WEEK -> statsView(space, panel, style, palette)
        }
        view.setImageViewResource(R.id.widget_backdrop, if (dark) R.drawable.widget_dark else R.drawable.widget_light)
        view.setInt(R.id.widget_backdrop, "setImageAlpha", style.alpha)
        val pad = (space.inset * context.resources.displayMetrics.density).toInt()
        val vertical = if (space.height < 60) 0 else pad
        view.setViewPadding(R.id.widget_content, pad, vertical, pad, vertical)
        return view
    }
}

internal class Palette(dark: Boolean) {
    val text = if (dark) 0xFFFFFFFF.toInt() else 0xFF16181C.toInt()
    val label = if (dark) 0xFFE1E8F4.toInt() else 0xFF424957.toInt()
    val accent = if (dark) 0xFF82B8FF.toInt() else 0xFF287BFF.toInt()
    val quiet = if (dark) 0xFF374150.toInt() else 0xFFE6ECF6.toInt()
}

internal fun refreshWorkspaceWidgets(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val data by lazy { WidgetData(context) }
    providers.forEach { (kind, provider) ->
        manager.getAppWidgetIds(ComponentName(context, provider)).forEach { id ->
            runCatching { updateOne(context, manager, id, kind, data) }
                .onFailure { android.util.Log.w("PomodoroWidget", "Cannot update $kind", it) }
        }
    }
}

internal fun Bundle.space(kind: Kind, landscape: Boolean = false): Space {
    val width = getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
    val height = getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
    return Space(width.takeIf { it > 0 } ?: kind.width, height.takeIf { it > 0 } ?: kind.height)
}

@Suppress("DEPRECATION")
internal fun updateOne(context: Context, manager: AppWidgetManager, id: Int, kind: Kind, data: WidgetData) {
    val options = manager.getAppWidgetOptions(id)
    val style = context.style(id)
    fun render(size: Space) = data.render(kind, size, style)
    if (Build.VERSION.SDK_INT >= 31) {
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct()
        if (sizes.size in 1..4) {
            val views = sizes.associateWith { render(Space(it.width.toInt(), it.height.toInt())) }
            manager.updateAppWidget(id, if (views.size == 1) views.values.first() else RemoteViews(views))
            return
        }
    }
    val portrait = options.space(kind)
    val landscape = options.space(kind, true)
    val view = render(portrait)
    manager.updateAppWidget(id, if (portrait == landscape) view else RemoteViews(render(landscape), view))
}
