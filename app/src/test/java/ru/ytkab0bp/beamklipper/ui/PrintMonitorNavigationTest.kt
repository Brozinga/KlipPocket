package ru.ytkab0bp.beamklipper.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.ytkab0bp.beamklipper.testing.PrinterRegistry
import ru.ytkab0bp.beamklipper.testing.RobolectricSupport
import ru.ytkab0bp.beamklipper.testing.TestApp
import ru.ytkab0bp.beamklipper.ui.state.MainViewModel
import ru.ytkab0bp.beamklipper.ui.state.PrintMonitorViewModel

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PrintMonitorNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private val store = ViewModelStore()
    private lateinit var printers: PrinterRegistry

    @Before
    fun setUp() {
        RobolectricSupport.setUpApp()
        printers = PrinterRegistry()
        printers.register()
    }

    @After
    fun tearDown() {
        store.clear()
        printers.close()
    }

    @Test
    fun `the home button opens the print monitor`() {
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(RobolectricSupport.context())
        val provider = ViewModelProvider(store, factory)
        compose.setContent {
            NavHost(
                isCurrentLauncher = false,
                mainViewModel = provider[MainViewModel::class.java],
                printMonitorViewModel = provider[PrintMonitorViewModel::class.java]
            )
        }

        compose.onNodeWithText("Print Monitor").performClick()

        compose.onNodeWithText("Select a printer to view its temperatures:").assertIsDisplayed()
    }
}
