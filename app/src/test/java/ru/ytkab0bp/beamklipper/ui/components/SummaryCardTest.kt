package ru.ytkab0bp.beamklipper.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.ytkab0bp.beamklipper.testing.TestApp

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class SummaryCardTest {
    @get:Rule
    val compose = createComposeRule()

    private var temperature by mutableStateOf(0f)
    private var target by mutableStateOf(0f)

    private fun show() = compose.setContent {
        SummaryCard(title = "Nozzle", temperature = temperature, target = target, color = Color.Red)
    }

    private fun progress(): Float {
        compose.waitForIdle()
        return compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .fetchSemanticsNode()
            .config[SemanticsProperties.ProgressBarRangeInfo].current
    }

    @Test
    fun `shows the title, one decimal of the temperature and the whole target`() {
        temperature = 199.96f
        target = 210.9f
        show()

        compose.onNodeWithText("Nozzle").assertIsDisplayed()
        compose.onNodeWithText("200.0°C").assertIsDisplayed()
        compose.onNodeWithText("Reach 210°C").assertIsDisplayed()
    }

    @Test
    fun `progress is the fraction of the target`() {
        temperature = 50f
        target = 200f
        show()
        assertEquals(0.25f, progress(), 0.001f)

        temperature = 150f
        assertEquals(0.75f, progress(), 0.001f)
    }

    @Test
    fun `progress stays between empty and full`() {
        temperature = 250f
        target = 200f
        show()
        assertEquals(1f, progress(), 0f)

        temperature = -15f // a disconnected sensor
        assertEquals(0f, progress(), 0f)
    }

    @Test
    fun `a heater that is off has no progress`() {
        temperature = 80f
        target = 0f
        show()
        assertEquals(0f, progress(), 0f)
    }
}
