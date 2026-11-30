package ru.ytkab0bp.beamklipper.ui.screens

import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.ytkab0bp.beamklipper.KlipperInstance
import ru.ytkab0bp.beamklipper.testing.FakeMoonraker
import ru.ytkab0bp.beamklipper.testing.PrinterRegistry
import ru.ytkab0bp.beamklipper.testing.RobolectricSupport
import ru.ytkab0bp.beamklipper.testing.TestApp
import ru.ytkab0bp.beamklipper.ui.state.PrintMonitorViewModel

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PrintMonitorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val store = ViewModelStore()
    private lateinit var printers: PrinterRegistry
    private lateinit var server: FakeMoonraker
    private lateinit var vm: PrintMonitorViewModel

    @Before
    fun setUp() {
        RobolectricSupport.setUpApp()
        printers = PrinterRegistry()
        server = FakeMoonraker()
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(RobolectricSupport.context())
        vm = ViewModelProvider(store, factory)[PrintMonitorViewModel::class.java]
    }

    @After
    fun tearDown() {
        store.clear()
        server.close()
        printers.close()
    }

    private fun show() = compose.setContent { PrintMonitorScreen(vm) }

    private fun waitForText(text: String) = compose.waitUntil(5000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun printersWithOneRunning() {
        val all = printers.register("a" to "Ender", "b" to "Voron").associateBy { it.id }
        printers.writeMoonrakerPort(all.getValue("a"), server.port)
        printers.setState("a", KlipperInstance.State.RUNNING)
    }

    private fun progressBars() = compose
        .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        .fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.ProgressBarRangeInfo] }

    @Test
    fun `says when there is no active printer`() {
        printers.register("a" to "Ender")
        show()

        compose.onNodeWithText("Select a printer to view its temperatures:").assertIsDisplayed()
        compose.onNodeWithText("There are no active printers").assertIsDisplayed()
        compose.onNodeWithText("Ender").assertDoesNotExist()
    }

    @Test
    fun `lists only the active printers`() {
        printersWithOneRunning()
        show()

        compose.onNodeWithText("Ender").assertIsDisplayed()
        compose.onNodeWithText("Voron").assertDoesNotExist()
        compose.onNodeWithText("There are no active printers").assertDoesNotExist()
    }

    @Test
    fun `tapping a printer shows its temperatures and progress`() {
        printersWithOneRunning()
        server.body = FakeMoonraker.temperatures(105.0, 210.0, 60.0, 60.0)
        show()

        compose.onNodeWithText("Ender").performClick()
        waitForText("105.0°C")

        assertEquals("a", vm.selectedInstanceId.value)
        compose.onNodeWithText("Extruder").assertIsDisplayed()
        compose.onNodeWithText("Hot bed").assertIsDisplayed()
        compose.onNodeWithText("60.0°C").assertIsDisplayed()
        compose.onNodeWithText("Reach 210°C").assertIsDisplayed()
        compose.onNodeWithText("Reach 60°C").assertIsDisplayed()
        assertEquals(
            listOf(0.5f, 1f).map { ProgressBarRangeInfo(it, 0f..1f) },
            progressBars()
        )
    }

    @Test
    fun `temperatures are zero until the first answer`() {
        printersWithOneRunning()
        server.close()
        show()

        compose.onNodeWithText("Ender").performClick()

        assertEquals(2, compose.onAllNodesWithText("0.0°C").fetchSemanticsNodes().size)
        assertEquals(2, compose.onAllNodesWithText("Reach 0°C").fetchSemanticsNodes().size)
    }

    @Test
    fun `back returns to the printer list`() {
        printersWithOneRunning()
        show()
        compose.onNodeWithText("Ender").performClick()

        compose.onNodeWithText("Back").performClick()

        assertNull(vm.selectedInstanceId.value)
        compose.onNodeWithText("Select a printer to view its temperatures:").assertIsDisplayed()
    }

    @Test
    fun `a selected printer that is not active can be left`() {
        printers.register("a" to "Ender")
        vm.selectInstance("a")
        show()

        compose.onNodeWithText("The selected printer is no longer active").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()

        compose.onNodeWithText("There are no active printers").assertIsDisplayed()
    }

    // Known bugs. Each test describes the expected behaviour and fails today;
    // remove @Ignore together with the fix.

    @Ignore("Bug: the screen does not collect instanceStates, so it does not react when a printer stops")
    @Test
    fun `the screen reacts when the selected printer stops`() {
        printersWithOneRunning()
        server.close() // no new readings to force a recomposition
        show()
        compose.onNodeWithText("Ender").performClick()
        Thread.sleep(1500)
        compose.waitForIdle()

        printers.setState("a", KlipperInstance.State.IDLE)

        waitForText("The selected printer is no longer active")
    }

    @Ignore("Bug: the title is hard coded instead of using R.string.PrintMonitor")
    @Test
    fun `the title is translated`() {
        RuntimeEnvironment.setQualifiers("+pt-rBR")
        show()

        compose.onNodeWithText("Monitor de impressão").assertIsDisplayed()
    }
}
