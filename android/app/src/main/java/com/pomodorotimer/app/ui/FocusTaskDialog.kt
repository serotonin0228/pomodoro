package com.pomodorotimer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pomodorotimer.app.domain.MAX_FOCUS_TASK_LENGTH
import com.pomodorotimer.app.domain.normalizeFocusTask
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
internal fun FocusTaskDialog(
    current: String?,
    recent: List<String>,
    english: Boolean,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit,
    editingHistory: Boolean = false,
) {
    var input by rememberSaveable { mutableStateOf(current.orEmpty()) }
    val task = normalizeFocusTask(input)
    val canSave = input.isBlank() || task != null

    WindowDialog(
        show = true,
        title = if (editingHistory) {
            if (english) "Edit focus task" else "编辑专注事项"
        } else {
            if (english) "Focus task" else "专注事项"
        },
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextField(
                value = input,
                onValueChange = {
                    if (it.codePointCount(0, it.length) <= MAX_FOCUS_TASK_LENGTH) input = it
                },
                label = if (english) "Task (optional)" else "填写事项（选填）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = canSave,
                onClick = { onSave(task) },
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (english) "Save" else "保存")
            }
            if (current != null) {
                TextButton(
                    text = if (english) "Clear task" else "清空事项",
                    onClick = { onSave(null) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (recent.isNotEmpty()) {
                Text(if (english) "Recent tasks" else "近期事项", color = colorScheme.onSurfaceVariantSummary)
                recent.forEach { task ->
                    BasicComponent(title = task, onClick = { onSave(task) })
                }
            }
        }
    }
}
