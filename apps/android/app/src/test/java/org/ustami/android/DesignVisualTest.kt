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

    @Test fun profileAndProgress() {
        compose.setContent {
            UstamiTheme(darkTheme = false) {
                Surface {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        BenefitRow(R.drawable.ic_trend, "See how you improve", "Mocks, mistakes and what you have already fixed, in one history.")
                        BenefitRow(R.drawable.ic_devices, "Continue on any device", "With a profile your progress opens on a new phone too.")
                        BenefitRow(R.drawable.ic_mail, "No password", "We send a code to your email.")
                        CodeField("4829", {}, focus = false)
                        CodeField("482913", {}, invalid = "This code is wrong.", focus = false)
                        for (kind in listOf("found", "practised", "repeated", "fixed")) OutcomeLabel(kind, "Word order")
                        ScoreTrend(listOf(0.52, 0.61, 0.58, 0.72))
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/progress-components.png",
            RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))
    }
}
