package com.pomodorotimer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pomodorotimer.app.data.MusicDownloads
import com.pomodorotimer.app.data.MusicRepository
import com.pomodorotimer.app.domain.Language
import com.pomodorotimer.app.domain.MAX_FOCUS_TAG_LENGTH
import com.pomodorotimer.app.domain.Mode
import com.pomodorotimer.app.domain.Phase
import com.pomodorotimer.app.domain.TimerStatus
import com.pomodorotimer.app.domain.clock
import com.pomodorotimer.app.domain.displaySeconds
import com.pomodorotimer.app.domain.elapsed
import com.pomodorotimer.app.domain.normalizeFocusTag
import com.pomodorotimer.app.service.MusicPlayback
import com.pomodorotimer.app.ui.i18n.LocalUiText
import com.pomodorotimer.app.ui.theme.Dimens
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
fun TimerScreen(
    controller: WorkspaceController,
    now: Long,
    padding: PaddingValues,
) {
    val state = controller.state
    val timer = state.timer
    val text = LocalUiText.current
    val context = LocalContext.current
    val queue = remember(controller.account, MusicDownloads.queueRevision, state.settings.musicTrackId, state.settings.musicEnabled) { MusicRepository.loadQueue(context) }
    val track = queue?.titles?.getOrNull(MusicRepository.startIndex(queue, state.settings.musicTrackId))
    var confirmingEnd by remember { mutableStateOf(false) }
    var showingMusic by remember { mutableStateOf(false) }
    var showingTags by remember(controller.account, timer.id) { mutableStateOf(false) }
    var takeoverBusy by remember { mutableStateOf(false) }
    var takeoverError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val observed = elapsed(timer, now)
    val canDiscard = timer.phase == Phase.FOCUS && observed <= 300
    val english = state.settings.language == Language.EN
    val canPickTag = controller.canSelectFocusTag

    val primaryLabel = if (controller.isRemoteActive) {
        if (english) "Take over here" else "在此设备接管"
    } else when (timer.status) {
        TimerStatus.RUNNING -> text.pause
        TimerStatus.PAUSED -> text.resume
        TimerStatus.COMPLETED -> text.nextPhase
        TimerStatus.IDLE -> text.start
    }
    val startOrTakeOver: () -> Unit = {
        if (!controller.isRemoteActive) {
            controller.primary()
        } else if (!takeoverBusy) {
            scope.launch {
                takeoverBusy = true
                takeoverError = !controller.takeover()
                takeoverBusy = false
            }
        }
    }
    val canEnd = !controller.isRemoteActive && (controller.isActive || controller.isCompleted)
    val musicTitle = MusicPlayback.title.takeIf { MusicPlayback.playing && it.isNotBlank() }
        ?: track ?: text.sectionMusic
    val modePicker: @Composable () -> Unit = {
        TabRowWithContour(
            listOf(text.countdownMode, text.stopwatchMode),
            timer.mode.ordinal,
            { index ->
                val mode = Mode.entries[index]
                if (timer.mode != mode) controller.changeMode(mode)
            },
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
            cornerRadius = Dimens.SelectorRadius,
            indication = null,
        )
    }
    val projectPicker: @Composable () -> Unit = {
        TimerProject(
            name = timer.focusTag.takeIf { timer.phase == Phase.FOCUS },
            placeholder = if (english) "Select project" else "选择项目",
            onClick = if (canPickTag) ({ showingTags = true }) else null,
        )
    }
    val timerActions: @Composable (Boolean) -> Unit = { compact ->
        TimerActions(primaryLabel, text.end, startOrTakeOver, { confirmingEnd = true }, canEnd, compact)
    }
    val musicPicker: @Composable () -> Unit = {
        Card(Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(CardDefaults.CornerRadius))) {
            BasicComponent(
                title = musicTitle,
                startAction = { Icon(OutlineIcons.Music, contentDescription = null, tint = colorScheme.primary) },
                onClick = { showingMusic = true },
            )
        }
    }
    val clockText = clock(displaySeconds(timer, now))
    val rounds = state.settings.rounds.coerceAtLeast(1)
    val totalDots = if (timer.mode == Mode.COUNTDOWN) rounds.coerceAtMost(8) else 0

    BoxWithConstraints(
        Modifier.fillMaxSize().padding(padding),
        contentAlignment = Alignment.TopCenter,
    ) {
        val compact = maxHeight < 420.dp
        val twoColumns = maxWidth >= 500.dp && maxWidth > maxHeight && maxHeight < 480.dp
        val panel = Modifier.widthIn(max = 720.dp).fillMaxWidth().fillMaxHeight()
            .padding(horizontal = if (compact) 16.dp else 24.dp, vertical = if (compact) 4.dp else 8.dp)
        val gap = if (compact) 4.dp else 10.dp

        if (twoColumns) {
            Row(panel, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    modePicker()
                    TimerClock(clockText, totalDots, state.round % rounds, Modifier.weight(1f), compact = true)
                }
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    projectPicker()
                    timerActions(true)
                    musicPicker()
                }
            }
        } else {
            val tiny = maxHeight < 265.dp || (LocalDensity.current.fontScale >= 1.5f && maxHeight < 360.dp)
            if (tiny) {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    modePicker()
                    TimerClock(clockText, totalDots, state.round % rounds, Modifier.height(104.dp), compact = true)
                    projectPicker()
                    timerActions(true)
                    musicPicker()
                }
            } else Column(
                panel,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                modePicker()
                Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
                ) {
                    TimerClock(clockText, totalDots, state.round % rounds, Modifier.weight(1f, fill = false), compact)
                    projectPicker()
                    timerActions(compact)
                }
                musicPicker()
            }
        }
    }

    if (showingTags && canPickTag) {
        FocusProjectDialog(
            tags = state.focusTags,
            selected = timer.focusTag,
            english = english,
            onSelect = { if (controller.selectFocusTag(it)) showingTags = false },
            onDismiss = { showingTags = false },
        )
    }

    WindowDialog(show = takeoverError, title = if (state.settings.language == com.pomodorotimer.app.domain.Language.EN) "Unable to take over" else "接管失败", summary = if (state.settings.language == com.pomodorotimer.app.domain.Language.EN) "Check your cloud connection and try again." else "请检查云同步连接后重试。", onDismissRequest = { takeoverError = false }) {
        TextButton(text = if (state.settings.language == com.pomodorotimer.app.domain.Language.EN) "OK" else "确定", onClick = { takeoverError = false }, modifier = Modifier.fillMaxWidth())
    }

    WindowDialog(
        show = showingMusic,
        title = text.sectionMusic,
        onDismissRequest = { showingMusic = false },
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            MusicCard(controller)
        }
    }

    WindowDialog(
        show = confirmingEnd,
        title = if (timer.phase == Phase.FOCUS) text.endFocusTitle else text.endBreakTitle,
        summary = if (timer.phase == Phase.FOCUS) text.endFocusBody else text.endBreakBody,
        onDismissRequest = { confirmingEnd = false },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    confirmingEnd = false
                    controller.endAndSave()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (timer.phase == Phase.FOCUS) text.endAndSave else text.endBreak)
            }
            if (canDiscard) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    text = text.discard,
                    onClick = {
                        confirmingEnd = false
                        controller.endAndDiscard()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun TimerClock(
    clockText: String,
    dots: Int,
    completedDots: Int,
    modifier: Modifier,
    compact: Boolean,
) {
    val dotHeight = if (compact) 14.dp else 22.dp
    BoxWithConstraints(modifier.widthIn(max = 440.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val scale = LocalDensity.current.fontScale
        val widthPerCharacter = maxWidth.value / (0.66f * scale)
        val byHeight = (maxHeight - dotHeight).value / (1.18f * scale)
        val baseSize = minOf(widthPerCharacter / 5, byHeight, if (compact) 78f else 100f).coerceAtLeast(18f)
        val displaySize = minOf(baseSize, widthPerCharacter / clockText.length).coerceAtLeast(18f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = clockText,
                modifier = Modifier.fillMaxWidth(),
                fontSize = displaySize.sp,
                lineHeight = (baseSize * 1.12f).sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            // Reserve the round indicator space in both timer modes.
            Row(Modifier.height(dotHeight), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(dots) { index ->
                    val color = if (index < completedDots) colorScheme.primary else colorScheme.onSurfaceVariantSummary.copy(alpha = 0.25f)
                    Text("●", fontSize = 8.sp, color = color)
                }
            }
        }
    }
}

@Composable
private fun TimerProject(name: String?, placeholder: String, onClick: (() -> Unit)?) {
    Box(Modifier.height(44.dp).widthIn(max = 240.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (onClick != null) {
            Button(
                onClick = onClick,
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = colorScheme.primary),
            ) {
                Text(name ?: placeholder, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (name != null) {
            Text(name, fontSize = 14.sp, color = colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TimerActions(
    primaryLabel: String,
    endLabel: String,
    onPrimary: () -> Unit,
    onEnd: () -> Unit,
    canEnd: Boolean,
    compact: Boolean,
) {
    val primary: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            onClick = onPrimary,
            modifier = modifier.heightIn(min = if (compact) 46.dp else 52.dp),
            insideMargin = PaddingValues(horizontal = if (compact) 8.dp else 16.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text(primaryLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
    val end: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
            if (canEnd) TextButton(endLabel, onEnd, Modifier.fillMaxWidth(), insideMargin = PaddingValues(8.dp))
        }
    }
    if (compact) {
        Row(
            Modifier.widthIn(max = 320.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canEnd) {
                primary(Modifier.weight(1f))
                end(Modifier.weight(1f))
            } else primary(Modifier.widthIn(max = 220.dp).fillMaxWidth())
        }
    } else {
        Column(
            Modifier.widthIn(max = 220.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            primary(Modifier.fillMaxWidth())
            end(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FocusProjectDialog(
    tags: List<String>,
    selected: String?,
    english: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val newTag = normalizeFocusTag(input)
    WindowDialog(show = true, title = if (english) "Focus project" else "选择项目", onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                (listOf(null) + tags).forEach { tag ->
                    RadioButtonPreference(
                        title = tag ?: if (english) "No project" else "不选项目",
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                        selected = tag == selected,
                        radioButtonLocation = RadioButtonLocation.End,
                        onClick = { onSelect(tag) },
                    )
                }
            }
            TextField(
                value = input,
                onValueChange = { if (it.length <= MAX_FOCUS_TAG_LENGTH) input = it },
                label = if (english) "New project" else "新建项目",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { newTag?.let(onSelect) },
                enabled = newTag != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(if (english) "Add and select" else "添加并选择")
            }
        }
    }
}
