package com.example.chibiruntime.ui.main

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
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
    fun switchesBetweenSynthesisAndRecognition() {
        compose.onNodeWithText("音声認識").performClick()
        compose.onNodeWithText("録音を開始").assertIsDisplayed()
        compose.onNodeWithText("音声合成").performClick()
        compose.onNodeWithText("短い").assertIsDisplayed()
    }

    @Test
    fun presetSynthesizesAndDisplaysElapsedTime() {
        compose.onNodeWithText("短い").assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("mio")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("yamato").assertIsSelected()
        compose.onNodeWithText("mio").performClick().assertIsSelected()
        compose.onNodeWithText("再生").performClick()
        compose.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                compose.onNodeWithText("合成時間", substring = true).assertIsDisplayed()
            }.isSuccess
        }
    }
}
