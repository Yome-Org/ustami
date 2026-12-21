package org.ustami.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-xhdpi")
class DesignVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test fun actionsAndNotices() {
        compose.setContent {
            UstamiTheme(darkTheme = false) {
                Surface {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StudyAction("Start Modelltest", {})
                        StudyAction("Check the sound", {}, primary = false)
                        StudyAction("Submit section", {}, enabled = false)
                        StudyNotice("The timer starts after you tap “Start”.")
                        StudyNotice("The recordings did not download. Check your connection and try again.", error = true)
                    }
                }
            }
        }
        compose.onNodeWithText("Submit section").assertIsNotEnabled()
        compose.onRoot().captureRoboImage("src/test/snapshots/components.png",
            RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))
    }
}
