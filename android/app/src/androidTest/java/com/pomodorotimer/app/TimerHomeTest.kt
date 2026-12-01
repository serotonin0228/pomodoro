package com.pomodorotimer.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.TextUnit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TimerHomeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun projectPickerAndTimerControlsFitPortraitAndLandscape() {
        compose.onNodeWithText("选择项目").assertIsDisplayed().performClick()
        compose.onNodeWithText("不选项目").assertIsDisplayed().performClick()
        assertModeLayoutsMatch()
        compose.onNodeWithText("开始").performClick()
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
