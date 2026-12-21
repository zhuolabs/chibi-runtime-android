package com.example.chibiruntime.ui.main

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.chibiruntime.MainActivity
import org.junit.Rule
import org.junit.Test

class MainScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun presetSynthesizesAndDisplaysElapsedTime() {
        compose.onNodeWithText("短い").assertIsDisplayed()
        compose.onNodeWithText("再生").performClick()
        compose.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                compose.onNodeWithText("合成時間", substring = true).assertIsDisplayed()
            }.isSuccess
        }
    }
}
