package org.ustami.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-rRU-w393dp-h852dp-xhdpi")
class HomeVisualTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun startScreen() {
        compose.onNodeWithText("Начать Modelltest").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/snapshots/home.png")
    }
}
