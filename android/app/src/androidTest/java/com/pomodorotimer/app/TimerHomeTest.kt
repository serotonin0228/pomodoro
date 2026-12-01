package com.pomodorotimer.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TimerHomeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun projectPickerAndTimerControlsFitPortraitAndLandscape() {
        compose.onNodeWithText("选择项目").assertIsDisplayed().performClick()
        compose.onNodeWithText("不选项目").assertIsDisplayed().performClick()
        assertModeLayoutsMatch()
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
        compose.onNodeWithText("正计时").performClick()
        assertEquals(countdown, timerBounds("00:00"))
    }

    private fun timerBounds(clock: String) = listOf(clock, "选择项目", "开始").map { label ->
        compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
    }
}
