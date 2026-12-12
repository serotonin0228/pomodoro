package com.pomodorotimer.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pomodorotimer.app.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
internal fun ManualFocusDialog(
    controller: WorkspaceController,
    day: LocalDate,
    en: Boolean,
    nowMinute: Long,
    onSaved: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val initialEnd = remember {
        val current = Instant.ofEpochMilli(Clock.now()).atZone(zone)
        if (day == current.toLocalDate()) current else day.atTime(12, 0).atZone(zone)
    }
    val format = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val initialStart = initialEnd.minusMinutes(controller.state.settings.focusMinutes.toLong())
    var date by rememberSaveable { mutableStateOf(initialStart.toLocalDate().toString()) }
    var from by rememberSaveable { mutableStateOf(initialStart.format(format)) }
    var until by rememberSaveable { mutableStateOf(initialEnd.format(format)) }
    var task by rememberSaveable { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    val span = remember(date, from, until, zone) { manualInterval(date, from, until, zone) }
    val state = controller.state
    val recent = remember(state.records) { recentFocusTasks(state.records) }
    val error = remember(span, state, nowMinute) {
        if (span == null) LogError.INVALID else state.validateInterval(span, Clock.now())
    }
    val normalized = normalizeFocusTask(task)
    WindowDialog(show = true, title = if (en) "Log focus time" else "补录专注", onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(value = date, onValueChange = { date = it }, singleLine = true,
                label = if (en) "Start date (YYYY-MM-DD)" else "开始日期（YYYY-MM-DD）", modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(value = from, onValueChange = { from = it }, singleLine = true,
                    label = if (en) "Start" else "开始", modifier = Modifier.weight(1f))
                TextField(value = until, onValueChange = { until = it }, singleLine = true,
                    label = if (en) "End" else "结束", modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 25, 45, 60).forEach { minutes ->
                    TextButton(enabled = span != null, text = if (en) "${minutes}m" else "${minutes}分", modifier = Modifier.weight(1f),
                        insideMargin = PaddingValues(horizontal = 2.dp, vertical = 10.dp),
                        onClick = {
                            val end = Instant.ofEpochMilli(requireNotNull(span).end).atZone(zone)
                            val start = end.minusMinutes(minutes.toLong())
                            date = start.toLocalDate().toString()
                            from = start.format(format)
                            until = end.format(format)
                        })
                }
            }
            TextField(value = task, onValueChange = { if (it.codePointCount(0, it.length) <= MAX_FOCUS_TASK_LENGTH) task = it },
                singleLine = true, label = if (en) "Task (optional)" else "专注事项（选填）", modifier = Modifier.fillMaxWidth())
            val message = when (error) {
                LogError.INVALID -> if (en) "Check date and times (HH:mm)." else "请检查日期和时间（HH:mm），起止时间不能相同"
                LogError.FUTURE -> if (en) "End time is in the future." else "结束时间不能晚于现在"
                LogError.OVERLAP -> if (en) "Overlaps another session." else "与已有专注时段重叠"
                null -> {
                    val minutes = (requireNotNull(span).end - span.start) / 60_000
                    val next = if (Instant.ofEpochMilli(span.start).atZone(zone).toLocalDate() != Instant.ofEpochMilli(span.end).atZone(zone).toLocalDate()) (if (en) "Next day · " else "次日结束 · ") else ""
                    next + if (en) "$minutes min" else "共 $minutes 分钟"
                }
            }
            Text(message, fontSize = 14.sp, color = if (error == null) colorScheme.primary else colorScheme.onSurfaceVariantSummary)
            Button(enabled = error == null && (task.isBlank() || normalized != null) && !submitted,
                colors = ButtonDefaults.buttonColorsPrimary(), modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (!submitted && span != null) {
                        submitted = true
                        if (controller.addFocus(span, normalized) == null) onSaved(Instant.ofEpochMilli(span.start).atZone(zone).toLocalDate())
                        else submitted = false
                    }
                }) { Text(if (en) "Save" else "保存") }
            if (recent.isNotEmpty()) {
                Text(if (en) "Recent tasks" else "近期事项", color = colorScheme.onSurfaceVariantSummary)
                recent.forEach { name ->
                    BasicComponent(title = name, onClick = { task = name })
                }
            }
        }
    }
}
