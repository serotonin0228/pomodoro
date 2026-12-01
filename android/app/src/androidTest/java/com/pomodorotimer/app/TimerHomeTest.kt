package com.pomodorotimer.app

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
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
        compose.onNodeWithText("选择项目").assertIsDisplayed().performClick()
        compose.onNodeWithText("不选项目").assertIsDisplayed().performClick()
        assertModeLayoutsMatch()
        compose.onNodeWithText("开始").performClick()
        assertNotificationAccent()
        compose.onNodeWithText("结束").performClick()
        compose.onNodeWithText("结束本次专注？").assertIsDisplayed()
        compose.onNodeWithText("实际专注时间会保存，暂停时间不会计入。").assertDoesNotExist()
        compose.onNodeWithText("结束并保存").assertIsDisplayed()
        compose.onNodeWithText("丢弃本次").assertIsDisplayed().performClick()
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        assertModeLayoutsMatch()
        compose.onNodeWithText("背景音乐").assertIsDisplayed()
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

    private fun timerBounds(clock: String) = listOf(clock, "选择项目", "开始").map { label ->
        compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
    }
}
