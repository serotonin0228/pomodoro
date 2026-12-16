package com.pomodorotimer.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pomodorotimer.app.ui.OutlineIcons
import com.pomodorotimer.app.ui.PreferenceIcon
import com.pomodorotimer.app.ui.theme.PomodoroTheme
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import kotlin.math.roundToInt

class WidgetConfigActivity : ComponentActivity() {
    private val manager by lazy { AppWidgetManager.getInstance(this) }
    private data class Entry(val id: Int, val kind: Kind, val space: Space)

    private fun entry(id: Int): Entry? {
        val component = manager.getAppWidgetInfo(id)?.provider ?: return null
        val kind = providers.entries.find { ComponentName(this, it.value) == component }?.key ?: return null
        return Entry(id, kind, manager.getAppWidgetOptions(id).space(kind))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val launcher = intent.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
        val single = if (launcher) entry(id) else null
        if (launcher && single == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        val data = WidgetData(this)
        setContent {
            PomodoroTheme(data.state.settings.theme) {
                var selected by rememberSaveable { mutableIntStateOf(single?.id ?: 0) }
                val entries = remember {
                    if (single != null) listOf(single) else providers.values.flatMap { provider ->
                        manager.getAppWidgetIds(ComponentName(this, provider)).toList().mapNotNull { entry(it) }
                    }
                }
                val active = entries.find { it.id == selected }
                androidx.activity.compose.BackHandler(enabled = active != null && !launcher) { selected = 0 }
                Box(Modifier.fillMaxSize().background(colorScheme.background).safeDrawingPadding(),
                    contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(data.words("桌面小组件", "Home screen widgets"), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        if (active == null) {
                            if (entries.isEmpty()) Text(data.words("请先在桌面添加番茄钟小组件。", "Add a Pomodoro widget to your home screen first."))
                            Card(Modifier.fillMaxWidth()) {
                                entries.forEachIndexed { index, item ->
                                    ArrowPreference(title = name(data, item.kind),
                                        summary = "#${index + 1}  ·  ${item.space.width} × ${item.space.height} dp",
                                        onClick = { selected = item.id })
                                }
                            }
                            TextButton(data.words("返回", "Back"), { finish() }, Modifier.fillMaxWidth())
                        } else key(active.id) {
                            Editor(data, active, cancel = { if (launcher) finish() else selected = 0 }) { style ->
                                if (entry(active.id)?.kind != active.kind) {
                                    finish()
                                } else {
                                    saveStyle(active.id, style)
                                    updateOne(this@WidgetConfigActivity, manager, active.id, active.kind, WidgetData(this@WidgetConfigActivity))
                                    if (launcher) {
                                        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, active.id))
                                        finish()
                                    } else selected = 0
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun name(data: WidgetData, kind: Kind) = with(data) {
        when (kind) {
            Kind.TIMER -> words("专注计时", "Focus timer")
            Kind.TODAY -> words("今日专注", "Daily focus")
            Kind.STATS -> words("专注统计", "Focus statistics")
            Kind.CALENDAR -> words("专注日历", "Focus calendar")
        }
    }

    @Composable
    private fun Editor(data: WidgetData, item: Entry, cancel: () -> Unit, save: (Style) -> Unit) {
        val original = remember { style(item.id) }
        var tone by rememberSaveable { mutableIntStateOf(original.tone) }
        var content by rememberSaveable { mutableIntStateOf(original.content) }
        var detail by rememberSaveable { mutableStateOf(original.detail) }
        var transparency by rememberSaveable { mutableFloatStateOf(original.transparency.toFloat()) }
        val current = Style(transparency.roundToInt(), tone, content, detail)
        val options = with(data) {
            when (item.kind) {
                Kind.TIMER -> listOf(words("计时模式", "Mode"), words("专注事项", "Task"), words("今日时长", "Today's time"))
                Kind.CALENDAR -> listOf(words("自适应月历", "Adaptive month"), words("近两周", "Two weeks"))
                else -> listOf(words("今日时长", "Today's time"), words("本周时长", "Weekly time"), words("今日次数", "Sessions"))
            }
        }
        Text(name(data, item.kind), color = colorScheme.onSurfaceVariantSummary)
        Preview(data, item, current)
        Card(Modifier.fillMaxWidth()) {
            OverlayDropdownPreference(title = data.words("外观", "Appearance"),
                items = listOf(data.words("跟随系统", "System"), data.words("浅色", "Light"), data.words("深色", "Dark")),
                selectedIndex = tone, onSelectedIndexChange = { tone = it }, startAction = { PreferenceIcon(OutlineIcons.Theme) })
            SliderPreference(title = data.words("背景透明度", "Background transparency"),
                value = transparency, valueRange = 0f..100f, onValueChange = { transparency = it },
                valueText = "${current.transparency}%", bottomAction = { Spacer(Modifier.height(12.dp)) })
        }
        Card(Modifier.fillMaxWidth()) {
            OverlayDropdownPreference(title = data.words("显示内容", "Content"), items = options,
                selectedIndex = content.coerceIn(options.indices), onSelectedIndexChange = { content = it })
            SwitchPreference(title = data.words("大尺寸显示更多信息", "Extra details when space allows"),
                checked = detail, onCheckedChange = { detail = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(data.words("取消", "Cancel"), cancel, Modifier.weight(1f))
            Button(onClick = { save(current) }, colors = ButtonDefaults.buttonColorsPrimary(), modifier = Modifier.weight(1f)) {
                Text(data.words("保存", "Save"))
            }
        }
    }

    @Composable
    private fun Preview(data: WidgetData, item: Entry, style: Style) {
        val view = remember(item, style.copy(transparency = 0)) { data.render(item.kind, item.space, style) }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF91B5DA), Color(0xFF365F9C), Color(0xFF16284B))))
            .padding(16.dp), contentAlignment = Alignment.Center) {
            AndroidView(
                modifier = Modifier.width(item.space.width.coerceIn(110, 440).dp).height(item.space.height.coerceIn(40, 280).dp),
                factory = { ctx -> object : FrameLayout(ctx) {
                    override fun onInterceptTouchEvent(event: MotionEvent) = true
                }.apply { importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS } },
                update = { frame ->
                    if (frame.tag !== view) {
                        frame.removeAllViews()
                        frame.addView(view.apply(frame.context, frame))
                        frame.tag = view
                    }
                    frame.findViewById<android.widget.ImageView>(com.pomodorotimer.app.R.id.widget_backdrop).imageAlpha = style.alpha
                },
            )
        }
    }
}
