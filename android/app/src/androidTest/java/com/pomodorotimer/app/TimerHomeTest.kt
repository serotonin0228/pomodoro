package com.pomodorotimer.app

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.TextUnit
import androidx.test.platform.app.InstrumentationRegistry
import com.pomodorotimer.app.domain.Clock
import com.pomodorotimer.app.domain.Language
import com.pomodorotimer.app.notifications.TimerNotifications
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TimerHomeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun timerLayoutAndEndDialog() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        assertModeLayoutsMatch()
        compose.onNodeWithText("专注事项").assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("阅读论文")
        compose.onNodeWithText("保存").performClick()
        compose.onNodeWithText("阅读论文").assertIsDisplayed()
        compose.onNodeWithText("开始").performClick()
        assertNotificationAccent()
        android.os.SystemClock.sleep(1_200)
        compose.onNodeWithText("结束").performClick()
        compose.onNodeWithText("结束本次专注？").assertIsDisplayed()
        compose.onNodeWithText("实际专注时间会保存，暂停时间不会计入。").assertDoesNotExist()
        compose.onNodeWithText("丢弃本次").assertIsDisplayed()
        compose.onNodeWithText("结束并保存").assertIsDisplayed().performClick()
        compose.onNodeWithText("专注事项").assertIsDisplayed().performClick()
        compose.onNodeWithText("近期事项").assertIsDisplayed()
        compose.onNodeWithText("阅读论文").performClick()
        compose.onNodeWithText("阅读论文").assertIsDisplayed().performClick()
        compose.onNodeWithText("清空事项").performClick()
        compose.onNodeWithText("统计").performClick()
        editSavedTask("阅读论文", "整理笔记")
        editSavedTask("整理笔记", null)
        compose.onNode(hasText("添加事项") and hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("计时").performClick()
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        assertModeLayoutsMatch()
        compose.onNodeWithText("背景音乐").assertIsDisplayed()
    }

    private fun editSavedTask(from: String, to: String?) {
        val row = hasText(from) and hasClickAction()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(row)
        compose.onNode(row).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick) { edit ->
            check(edit())
        }
        compose.onNodeWithText("编辑专注事项").assertIsDisplayed()
        if (to == null) {
            compose.onNodeWithText("清空事项").performClick()
        } else {
            compose.onNode(hasSetTextAction()).performTextReplacement(to)
            compose.onNodeWithText("保存").performClick()
        }
    }

    private fun assertNotificationAccent() {
        compose.activityRule.scenario.onActivity { activity ->
            val timer = (activity.application as PomodoroApp).workspace.state.timer
            val expectedTints = listOf(
                Configuration.UI_MODE_NIGHT_NO to Color.BLACK,
                Configuration.UI_MODE_NIGHT_YES to Color.WHITE,
            )
            for ((mode, tint) in expectedTints) {
                val configuration = Configuration(activity.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                }
                val context = activity.createConfigurationContext(configuration)
                val notification = TimerNotifications.ongoing(context, timer, Clock.now(), Language.ZH)
                assertEquals(tint, notification.color)
                assertEquals(listOf("暂停", "结束"), notification.actions.map { it.title.toString() })
            }
        }
    }

    private fun assertModeLayoutsMatch() {
        compose.onNodeWithText("倒计时").performClick()
        val countdown = timerBounds("25:00")
        val countdownSize = clockFontSize("25:00")
        compose.onNodeWithText("正计时").performClick()
        assertEquals(countdown, timerBounds("00:00"))
        assertEquals(countdownSize, clockFontSize("00:00"))
    }

    private fun clockFontSize(clock: String): TextUnit {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(clock).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayouts ->
            getLayouts(layouts)
        }
        return layouts.single().layoutInput.style.fontSize
    }

    private fun timerBounds(clock: String) = listOf(clock, "专注事项", "开始").map { label ->
        compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
    }
}
