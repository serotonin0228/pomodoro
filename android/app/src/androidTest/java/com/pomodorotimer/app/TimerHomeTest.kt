package com.pomodorotimer.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class TimerHomeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun projectPickerAndTimerControlsFitPortraitAndLandscape() {
        compose.onNodeWithText("选择项目").assertIsDisplayed().performClick()
        compose.onNodeWithText("不选项目").assertIsDisplayed().performClick()
        compose.onNodeWithText("正计时").performClick()
        compose.onNodeWithText("00:00").assertIsDisplayed()
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        compose.onNodeWithText("00:00").assertIsDisplayed()
        compose.onNodeWithText("开始").assertIsDisplayed()
        compose.onNodeWithText("背景音乐").assertIsDisplayed()
    }
}
