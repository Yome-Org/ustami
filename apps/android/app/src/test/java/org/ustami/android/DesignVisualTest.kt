package org.ustami.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import kotlin.math.roundToInt
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
                        StudyAction("Check answers", {}, enabled = false)
                        StudyNotice("The timer starts after you tap “Start”.")
                        StudyNotice("The recordings did not download. Check your connection and try again.", error = true)
                    }
                }
            }
        }
        compose.onNodeWithText("Check answers").assertIsNotEnabled()
        compose.onRoot().captureRoboImage("src/test/snapshots/components.png",
            RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))
    }

    @Test fun homeSuggestsAnOpenMistakeThatCameBackMostOften() {
        fun skill(id: String, state: String, errors: Int, last: String = "wrong") =
            JSONObject().put("id", id).put("state", state).put("errors", errors).put("last_check", last)
        val fixed = skill("fixed", "fixed", 9)
        val practised = skill("practised", "practised", 8, "repeated")
        val open = skill("open", "open", 5)
        val repeated = skill("repeated", "open", 2, "repeated")
        for ((skills, expected) in listOf(listOf(fixed) to null, listOf(fixed, practised) to practised, listOf(practised, open) to open, listOf(practised, open, repeated) to repeated))
            assertEquals(expected, nextSkill(skills))
    }

    @Test fun aGradedLetterCompletesThePointsOfAMock() {
        var review by mutableStateOf<JSONObject?>(null)
        val score = JSONObject("""{"subtests":[],"points":112.5,"max_points":180,"writing_max_points":45,"pass_points":135,"writing_needed":22.5}""")
        fun graded(points: Int) = JSONObject("""{"score":{"points":$points,"max_points":45,"criteria":[]}}""")
        compose.setContent { UstamiTheme(darkTheme = false) { WrittenScore(score, true, review) } }
        compose.onNodeWithText("The pass mark is 135 points. Schreiben needs at least 22.5 of 45.").assertExists()
        review = graded(27)
        compose.onNodeWithText("139.5 of 225 points", substring = true).assertExists()
        compose.onNodeWithText("That reaches the pass mark of 135 points.").assertExists()
        review = graded(21)
        compose.onNodeWithText("The pass mark is 135 points, so 1.5 are missing.").assertExists()
        // Feedback from before the grades has no points and promises none.
        review = JSONObject()
        compose.onNodeWithText("Points follow the telc scheme. Sprechen is not in the app yet.").assertExists()
    }

    @Test fun sectionsStandInOneTwoOrFourColumns() {
        var width by mutableStateOf(353.dp)
        val names = listOf("Lesen", "Sprachbausteine", "Hören", "Schreiben")
        compose.setContent { UstamiTheme(darkTheme = false) { Box(Modifier.requiredWidth(width)) { SectionGrid(names.map { it.lowercase() to it }, {}) } } }
        for ((screen, columns) in listOf(353.dp to 1, 760.dp to 2, 1240.dp to 4)) {
            width = screen
            compose.waitForIdle()
            val bounds = names.map { compose.onNodeWithText(it).getUnclippedBoundsInRoot() }
            assertEquals("$screen", columns, bounds.count { it.top == bounds[0].top })
            assertEquals("$screen", 1, bounds.map { (it.right - it.left).value.roundToInt() }.distinct().size)
        }
    }

    @Test fun statusMovesUnderTheTitleWhenItTakesItsWidth() {
        var width by mutableStateOf(353.dp)
        var scale by mutableStateOf(1f)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                UstamiTheme(darkTheme = false) {
                    Box(Modifier.requiredWidth(width)) {
                        StudyRow("Sprachbausteine", icon = R.drawable.ic_sprachbausteine, detail = "10.01.2026", trailing = "Ohne Feedback") { OutcomeLabel("found", "Wortstellung") }
                    }
                }
            }
        }
        fun bounds(text: String) = compose.onNodeWithText(text, substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        for ((screen, text, under) in listOf(Triple(353.dp, 1f, false), Triple(353.dp, 2f, true), Triple(280.dp, 2f, true))) {
            width = screen
            scale = text
            compose.waitForIdle()
            val title = bounds("Sprachbausteine")
            val status = bounds("Ohne Feedback")
            assertEquals("$screen at $text", under, status.top >= bounds("10.01.2026").bottom)
            assertEquals("$screen at $text", under, status.left == title.left)
            // The title stays on one line, so it is lower than two lines of its text.
            assertTrue("$screen at $text", title.bottom - title.top < 40.dp * text)
            assertTrue("$screen at $text", status.bottom <= bounds("Wortstellung").top || !under)
        }
    }

    @Test fun profileAndProgress() {
        compose.setContent {
            UstamiTheme(darkTheme = false) {
                Surface {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        BenefitRow(R.drawable.ic_trend, "See how you improve", "Mocks, mistakes and what you have already fixed, in one history.")
                        CodeField("4829", {}, focus = false)
                        CodeField("482913", {}, invalid = "This code is wrong.", focus = false)
                        for (kind in listOf("found", "practised", "repeated", "fixed")) OutcomeLabel(kind, "Word order")
                        ScoreTrend(listOf(0.52, 0.61, 0.58, 0.72))
                        Column {
                            BarRow("Lesen", 75, estimate = true)
                            BarRow("Lesen 1", 60, estimate = false, part = true)
                            BarRow("Lesen 2", null, estimate = false, part = true)
                        }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/snapshots/progress-components.png",
            RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)))
    }
}
