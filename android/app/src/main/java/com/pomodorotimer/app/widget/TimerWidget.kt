package com.pomodorotimer.app.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.pomodorotimer.app.MainActivity
import com.pomodorotimer.app.R
import com.pomodorotimer.app.data.WorkspaceStore
import com.pomodorotimer.app.domain.Language
import com.pomodorotimer.app.domain.Mode
import com.pomodorotimer.app.domain.TimerStatus
import com.pomodorotimer.app.domain.clock
import com.pomodorotimer.app.domain.countdownDeadline
import com.pomodorotimer.app.domain.displaySeconds
import com.pomodorotimer.app.domain.isForeignActive
import com.pomodorotimer.app.domain.Phase
import com.pomodorotimer.app.service.TimerActionReceiver
import com.pomodorotimer.app.PomodoroApp
import com.pomodorotimer.app.ui.i18n.uiText

class TimerWidget : FocusProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PRIMARY) {
            super.onReceive(context, intent)
            return
        }
        val store = WorkspaceStore(context)
        val owner = store.activeAccount()
        val persisted = store.load(owner)?.state?.timer
        if (intent.getStringExtra(EXTRA_ACCOUNT) != owner || intent.getStringExtra(EXTRA_ID) != persisted?.id ||
            intent.getStringExtra(EXTRA_STATUS) != persisted?.status?.name
        ) {
            refreshWorkspaceWidgets(context)
            return
        }
        val controller = (context.applicationContext as PomodoroApp).workspace
        controller.refresh()
        if (!controller.isRemoteActive) {
            controller.primary()
            context.sendBroadcast(Intent(TimerActionReceiver.ACTION_STATE_CHANGED).setPackage(context.packageName))
        }
    }

}

private const val ACTION_PRIMARY = "com.pomodorotimer.app.widget.PRIMARY"
private const val EXTRA_ACCOUNT = "account"
private const val EXTRA_ID = "timerId"
private const val EXTRA_STATUS = "timerStatus"

internal fun WidgetData.timerView(space: Space, panel: Panel, style: Style, palette: Palette): RemoteViews {
    val timer = state.timer
    val language = if (en) Language.EN else Language.ZH
    val text = uiText(language)
    val foreign = isForeignActive(timer, device)
    val running = timer.status == TimerStatus.RUNNING
    val countdown = timer.mode == Mode.COUNTDOWN
    val uptime = SystemClock.elapsedRealtime()
    val deadline = countdownDeadline(timer, 0L)
    val chronometer = running && timer.startedAt != null && (!countdown || (deadline ?: 0L) > now)
    val base = if (countdown) uptime + ((deadline ?: now) - now).coerceAtLeast(0L)
        else uptime - timer.elapsed * 1000 - timer.elapsedRemainderMs - (now - (timer.startedAt ?: now)).coerceAtLeast(0L)

    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_RETURN_TO_TIMER).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
    val tap = Intent(context, TimerWidget::class.java)
        .setAction(ACTION_PRIMARY)
        .setData(Uri.fromParts("pomodoro-widget", "${account.orEmpty()}/${persisted?.timer?.id.orEmpty()}/${persisted?.timer?.status}", null))
        .putExtra(EXTRA_ACCOUNT, account)
        .putExtra(EXTRA_ID, persisted?.timer?.id)
        .putExtra(EXTRA_STATUS, persisted?.timer?.status?.name)
    val primary = PendingIntent.getBroadcast(context, 1, tap, flags)

    val tall = panel == Panel.CLOCK
    val view = RemoteViews(context.packageName, if (tall) R.layout.timer_widget_tall else R.layout.timer_widget)
    val mode = if (countdown) text.countdownMode else text.stopwatchMode
    val title = when {
        foreign -> words("其他设备计时中", "Other device")
        timer.phase == Phase.BREAK -> text.rest
        style.content == 1 -> timer.focusTag ?: mode
        style.content == 2 -> words("今日 ", "Today ") + duration(totals[today.toString()] ?: 0L)
        else -> mode
    }
    view.setTextViewText(R.id.widget_title, title)
    view.setTextColor(R.id.widget_title, palette.label)
    view.setViewVisibility(R.id.widget_title, if (space.height >= 55) View.VISIBLE else View.GONE)
    view.setTextColor(R.id.widget_time, palette.text)
    view.setTextColor(R.id.widget_chronometer, palette.text)
    if (tall) {
        val detail = if (style.content == 2) mode else words("今日 ", "Today ") + duration(totals[today.toString()] ?: 0L)
        view.setTextViewText(R.id.widget_detail, detail)
        view.setTextColor(R.id.widget_detail, palette.label)
        view.setViewVisibility(R.id.widget_detail, if (style.detail && space.height >= 140) View.VISIBLE else View.GONE)
    }
    view.setTextViewText(R.id.widget_time, clock(displaySeconds(timer, now)))
    view.setViewVisibility(R.id.widget_time, if (chronometer) View.GONE else View.VISIBLE)
    view.setViewVisibility(R.id.widget_chronometer, if (chronometer) View.VISIBLE else View.GONE)
    view.setChronometerCountDown(R.id.widget_chronometer, countdown)
    view.setChronometer(R.id.widget_chronometer, base, null, chronometer)
    val action = if (foreign) {
        if (language == Language.ZH) "打开" else "Open"
    } else when (timer.status) {
        TimerStatus.RUNNING -> text.pause
        TimerStatus.PAUSED -> text.resume
        TimerStatus.COMPLETED -> if (space.width < 190) words("下一步", "Next") else text.nextPhase
        TimerStatus.IDLE -> text.start
    }
    view.setTextViewText(R.id.widget_action, action)
    view.setOnClickPendingIntent(android.R.id.background, open)
    view.setOnClickPendingIntent(R.id.widget_action, if (foreign) open else primary)
    return view
}
